package com.agani.syncup.p2p

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.MediaStore
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.core.content.ContextCompat
import com.agani.syncup.downloads.FileKind
import com.agani.syncup.downloads.Files
import com.agani.syncup.quickshare.QuickShare
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** A picked file, read from anywhere in it: the other side asks for pieces in its own order (and again after a break). */
internal class P2pSource(private val context: Context, private val uri: Uri) {
    private var fd: ParcelFileDescriptor? = null
    private var channel: FileChannel? = null
    // Some apps (cloud drives) only hand out a stream: going back means starting it again.
    private var stream: InputStream? = null
    private var pos = 0L

    /** [n] bytes from [at] into [into]; throws when the file can't be read (any more). */
    fun read(at: Long, into: ByteArray, n: Int) {
        if (channel == null && stream == null) open()
        channel?.let { c ->
            val b = ByteBuffer.wrap(into, 0, n)
            var p = at
            while (b.hasRemaining()) {
                val r = c.read(b, p)
                if (r < 0) throw EOFException()
                p += r
            }
            return
        }
        if (at < pos || stream == null) { stream?.close(); stream = input(); pos = 0 }
        val s = stream!!
        while (pos < at) {
            val k = s.skip(at - pos)
            if (k > 0) pos += k else if (s.read() < 0) throw EOFException() else pos++
        }
        var got = 0
        while (got < n) {
            val r = s.read(into, got, n - got)
            if (r < 0) throw EOFException()
            got += r
        }
        pos += n
    }

    private fun input() = context.contentResolver.openInputStream(uri) ?: throw EOFException()

    private fun open() {
        val f = context.contentResolver.openFileDescriptor(uri, "r") ?: throw EOFException()
        val seeks = runCatching { Os.lseek(f.fileDescriptor, 0, OsConstants.SEEK_CUR) }.isSuccess
        if (seeks) { fd = f; channel = FileInputStream(f.fileDescriptor).channel } else { f.close(); stream = input(); pos = 0 }
    }

    fun close() {
        runCatching { channel?.close() }; runCatching { fd?.close() }; runCatching { stream?.close() }
        channel = null; fd = null; stream = null
    }

    companion object {
        /** A size the app that has it didn't tell. */
        fun size(context: Context, uri: Uri): Long =
            runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1
    }
}

/**
 * Where an arriving file goes: straight into Download/SyncUp as its pieces come (no second copy, so a 20 GB film needs
 * 20 GB, not 40). Hidden ("pending") until it's whole; taken away again when it's stopped.
 */
internal class P2pSink private constructor(
    private val context: Context, private val name: String, private val mime: String,
    private val uri: Uri?, private val part: File?, private val fd: ParcelFileDescriptor?, private val channel: FileChannel,
) {
    fun write(at: Long, data: ByteArray, n: Int) {
        val b = ByteBuffer.wrap(data, 0, n)
        var p = at
        while (b.hasRemaining()) p += channel.write(b, p)
    }

    /** It's whole: shown in Downloads. → (its name there, its address). */
    fun done(): Pair<String, String> {
        channel.close()
        runCatching { fd?.close() }
        if (uri != null) {
            val r = context.contentResolver
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            val real = r.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            return (real?.takeIf { it.isNotBlank() } ?: name) to uri.toString()
        }
        val to = QuickShare.unusedFile(part!!.parentFile!!, name)
        if (!part.renameTo(to)) error("can't rename")
        MediaScannerConnection.scanFile(context, arrayOf(to.absolutePath), arrayOf(mime), null)
        return to.name to to.absolutePath
    }

    fun abort() {
        runCatching { channel.close() }
        runCatching { fd?.close() }
        runCatching { if (uri != null) context.contentResolver.delete(uri, null, null) else part?.delete() }
    }

    class NoSpace : Exception()

    companion object {
        private const val SPARE = 200L * 1024 * 1024

        /** Android 9 and older ask before an app may save to Downloads. */
        fun allowed(context: Context) = Build.VERSION.SDK_INT > 28 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

        fun open(context: Context, fileName: String, type: String, size: Long): P2pSink {
            val name = Files.cleanName(fileName)
            val mime = Files.mimeFor(name, type)
            val folder = FileKind.of(name, mime).folder
            @Suppress("DEPRECATION")
            val free = runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(Long.MAX_VALUE)
            if (free < size + minOf(SPARE, size)) throw NoSpace()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val r = context.contentResolver
                val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/SyncUp/$folder")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }) ?: error("can't create the file")
                val fd = runCatching { r.openFileDescriptor(uri, "rw") }.getOrNull()
                if (fd == null) { r.delete(uri, null, null); error("can't open the file") }
                return P2pSink(context, name, mime, uri, null, fd, FileOutputStream(fd.fileDescriptor).channel)
            }
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SyncUp/$folder").apply { mkdirs() }
            val part = QuickShare.unusedFile(dir, ".$name.part")
            return P2pSink(context, name, mime, null, part, null, RandomAccessFile(part, "rw").channel)
        }

        /** The phone is full (in whatever way Android says it). */
        fun full(e: Throwable): Boolean = e is NoSpace || generateSequence(e) { it.cause }.any {
            (it as? ErrnoException)?.errno == OsConstants.ENOSPC || it.message?.contains("ENOSPC") == true
        }
    }
}
