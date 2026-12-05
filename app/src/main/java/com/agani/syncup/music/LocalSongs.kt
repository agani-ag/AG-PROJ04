package com.agani.syncup.music

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * One song: on the phone (from MediaStore — nothing about it leaves the device), or one of SyncUp's own songs
 * (Music → Online, [online]: [uri] is its play link on SyncUp's server, [cover] its picture).
 */
data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val uri: Uri,
    /** The folder it's in, from the storage's top ("Music/Tamil"); empty when the phone doesn't say. */
    val folder: String = "",
    /** When it was added to the phone, seconds since 1970 (the Sort menu's "Newest added"). */
    val addedSec: Long = 0L,
    /** One of SyncUp's own songs, streamed (see [OwnSongs]). */
    val online: Boolean = false,
    /** An online song's cover picture; null when it has none. */
    val cover: Uri? = null,
    /** An online song from the Demos set (not yet released); Music → Online shows these behind its Demos button. */
    val demo: Boolean = false,
    /** An online song's MP3 version (see [OwnSongs]): the copy kept on the phone is per version. */
    val version: String = "",
) {
    /** Where the player keeps an online song's copy: per version, so a replaced MP3 is fetched again. */
    val cacheKey: String get() = if (version.isBlank()) mediaId else "$mediaId@$version"

    /** Where the list, the player and its notification load the cover art from (see [Artwork]). */
    val artUri: Uri? get() = if (online) cover else Artwork.uriFor(uri, albumId)

    /** The player's id for it: the phone's songs and the online ones never mix up. */
    val mediaId: String get() = (if (online) OWN_ID else SONG_ID) + id
}

/** The phone's own songs, read from MediaStore. */
object LocalSongs {
    /** A song with no artist tag shows this (and sorts last under "Artist A–Z"). */
    const val UNKNOWN_ARTIST = "Unknown artist"

    /** Android 13+ asks for music only; older versions only have the storage permission. */
    val permission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun canRead(context: Context) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /**
     * Every song on the phone (internal storage and SD card), A–Z. MediaStore's music flag already
     * leaves out ringtones, alarms and notification sounds; clips under 20 s, WhatsApp voice notes
     * and call recordings are skipped too. Blocking — call it off the main thread.
     */
    fun load(context: Context): List<Song> {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val selection = buildString {
            append("${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 20000")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val path = MediaStore.Audio.Media.RELATIVE_PATH
                append(" AND ($path IS NULL OR ($path NOT LIKE '%Voice Notes%' AND $path NOT LIKE '%Call%record%'))")
            }
        }
        // The folder: Android 10+ gives it from the storage's top; older versions only the whole file path.
        @Suppress("DEPRECATION")
        val folderColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Audio.Media.RELATIVE_PATH else MediaStore.Audio.Media.DATA
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
            folderColumn,
        )
        val songs = ArrayList<Song>()
        context.contentResolver.query(collection, projection, selection, null, null)?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val album = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val duration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val folder = c.getColumnIndex(folderColumn)
            val added = c.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
            while (c.moveToNext()) {
                val songId = c.getLong(id)
                songs += Song(
                    id = songId,
                    title = c.getString(title).known() ?: "Unknown song",
                    artist = c.getString(artist).known() ?: UNKNOWN_ARTIST,
                    album = c.getString(album).known().orEmpty(),
                    albumId = c.getLong(albumId),
                    durationMs = c.getLong(duration),
                    uri = ContentUris.withAppendedId(collection, songId),
                    folder = if (folder < 0) "" else folderOf(c.getString(folder)),
                    addedSec = if (added < 0) 0L else c.getLong(added),
                )
            }
        }
        return songs.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    }

    /** "Music/Tamil/" (Android 10+) or "/storage/emulated/0/Music/Tamil/song.mp3" (older) → "Music/Tamil". */
    internal fun folderOf(value: String?): String {
        val v = value?.trim().orEmpty()
        if (v.isEmpty()) return ""
        val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) v else v.substringBeforeLast('/', "")
        return dir.removePrefix("/storage/emulated/0/").removePrefix("/sdcard/").trim('/')
    }

    // MediaStore fills missing tags with "<unknown>".
    private fun String?.known() = this?.trim()?.takeIf { it.isNotEmpty() && it != MediaStore.UNKNOWN_STRING }
}

/**
 * Cover art: the song file's own picture on Android 10+, its album's art before that; an online song's
 * cover from the web. Decoded pictures are kept in a small memory cache shared by the song list, the
 * player and its notification.
 */
object Artwork {
    /** Pixel sizes the art is decoded at, so rows and the big player reuse cached pictures. */
    const val SMALL = 160
    const val LARGE = 720

    private val ALBUM_ART = Uri.parse("content://media/external/audio/albumart")
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val missing: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())

    // Online covers: downloaded once (one download at a time per cover), every size and the notification decode from it.
    // Each is also kept on the phone (cacheDir/covers, by its address) so it shows offline; a changed cover has a new
    // address, so it's fetched again when online, and the old file ages out ([COVERS_KEPT]).
    private const val COVERS_KEPT = 30L * 1024 * 1024
    private val webFiles = object : LruCache<String, ByteArray>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }
    private val webLocks = ConcurrentHashMap<String, Any>()

    fun uriFor(song: Uri, albumId: Long): Uri =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) song else ContentUris.withAppendedId(ALBUM_ART, albumId)

    /** Only MediaStore art is ours to load; anything else goes to the player's default loader. */
    fun isLocal(uri: Uri) = uri.authority == MediaStore.AUTHORITY

    /** An online song's cover (Music → Online). */
    internal fun isWeb(uri: Uri) = uri.scheme == "https" || uri.scheme == "http"

    /** Pictures the song list and the player load themselves: MediaStore art and online covers. */
    fun canLoad(uri: Uri) = isLocal(uri) || isWeb(uri)

    fun cached(uri: Uri, px: Int): Bitmap? = cache.get("$uri@$px")

    /** Blocking. Null when the song has no picture. */
    fun load(context: Context, uri: Uri, px: Int): Bitmap? {
        val key = "$uri@$px"
        cache.get(key)?.let { return it }
        if (key in missing) return null
        if (isWeb(uri)) {
            // No connection now isn't "no picture": only a cover that isn't there is remembered as missing.
            val bitmap = runCatching { download(context, uri, px) }.getOrElse { return null }
            if (bitmap == null) missing += key else cache.put(key, bitmap)
            return bitmap
        }
        val bitmap = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(uri, Size(px, px), null)
            } else {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }?.let { scaled(it, px) }
            }
        }.getOrNull()
        if (bitmap == null) missing += key else cache.put(key, bitmap)
        return bitmap
    }

    /** An online cover, decoded near [px]. Null when the server says it isn't there; throws when it can't be reached. */
    private fun download(context: Context, uri: Uri, px: Int): Bitmap? {
        val bytes = webFile(context, uri.toString()) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= px) sample *= 2
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return scaled(b, px)
    }

    private fun webFile(context: Context, url: String): ByteArray? {
        webFiles.get(url)?.let { return it }
        synchronized(webLocks.getOrPut(url) { Any() }) {
            webFiles.get(url)?.let { return it }
            val kept = keptCover(context, url)
            runCatching { kept.takeIf { it.isFile }?.readBytes() }.getOrNull()?.let { bytes ->
                kept.setLastModified(System.currentTimeMillis()) // recently shown: kept longest
                webFiles.put(url, bytes)
                return bytes
            }
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                if (conn.responseCode in 400..499) return null
                if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
                return conn.inputStream.use { it.readBytes() }.also { bytes ->
                    webFiles.put(url, bytes)
                    keep(kept, bytes)
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    /** Where a cover is kept on the phone: named by its address. */
    private fun keptCover(context: Context, url: String): File {
        val name = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(context.cacheDir, "covers"), name)
    }

    /** Saves a cover; past [COVERS_KEPT] in all, the longest-unshown go. */
    private fun keep(file: File, bytes: ByteArray) = runCatching {
        val dir = file.parentFile ?: return@runCatching
        dir.mkdirs()
        val part = File(dir, file.name + ".part")
        part.writeBytes(bytes)
        if (!part.renameTo(file)) part.delete()
        val all = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return@runCatching
        var total = all.sumOf { it.length() }
        if (total <= COVERS_KEPT) return@runCatching
        for (old in all) {
            if (total <= COVERS_KEPT * 3 / 4 || old == file) break
            total -= old.length()
            old.delete()
        }
    }

    private fun scaled(b: Bitmap, px: Int): Bitmap {
        val side = maxOf(b.width, b.height)
        if (side <= px) return b
        val f = px.toFloat() / side
        return Bitmap.createScaledBitmap(b, (b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1), true)
    }
}
