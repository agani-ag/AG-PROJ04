package com.agani.syncup.pesu

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** A voice note being recorded (AAC in .m4a, in the app's cache until it's sent). */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    val running: Boolean get() = recorder != null
    val millis: Long get() = if (recorder == null) 0 else System.currentTimeMillis() - startedAt

    fun start(): Boolean {
        cancel()
        val f = File(context.cacheDir, "pesu-voice-${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        return runCatching {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(96_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            file = f
            startedAt = System.currentTimeMillis()
            true
        }.getOrElse {
            runCatching { r.release() }
            f.delete()
            false
        }
    }

    /** The finished note, or null when it was too short (under a second) or failed. */
    fun stop(): File? {
        val r = recorder ?: return null
        val f = file
        val long = millis >= 1_000
        val ok = runCatching { r.stop() }.isSuccess
        runCatching { r.release() }
        recorder = null
        file = null
        if (!ok || !long) {
            f?.delete()
            return null
        }
        return f
    }

    fun cancel() {
        recorder?.let { r -> runCatching { r.stop() }; runCatching { r.release() } }
        recorder = null
        file?.delete()
        file = null
    }
}

/** Plays one voice note at a time, straight from its link. */
object VoicePlayer {
    var playing by mutableStateOf<String?>(null)
        private set
    var positionMs by mutableIntStateOf(0)
        private set
    var durationMs by mutableIntStateOf(0)
        private set
    private var player: MediaPlayer? = null

    fun toggle(url: String) {
        if (playing == url) {
            stop()
            return
        }
        stop()
        val p = MediaPlayer()
        player = p
        playing = url
        positionMs = 0
        runCatching {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            p.setDataSource(url)
            p.setOnPreparedListener { durationMs = it.duration; it.start() }
            p.setOnCompletionListener { stop() }
            p.setOnErrorListener { _, _, _ -> stop(); true }
            p.prepareAsync()
        }.onFailure { stop() }
    }

    /** Called while a note plays, to move its bar. */
    fun tick() {
        player?.let { p -> runCatching { if (p.isPlaying) positionMs = p.currentPosition } }
    }

    fun stop() {
        player?.let { runCatching { it.stop() }; runCatching { it.release() } }
        player = null
        playing = null
        positionMs = 0
    }
}
