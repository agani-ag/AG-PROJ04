package com.agani.syncup.video

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import com.agani.syncup.ui.theme.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import com.agani.syncup.ui.theme.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.agani.syncup.MainActivity
import com.agani.syncup.downloads.Downloads
import com.agani.syncup.music.playAudioOnly
import com.agani.syncup.stationfiles.StationFileRetries
import com.agani.syncup.stationfiles.parseStationUri
import com.agani.syncup.stationfiles.stationDataSourceFactory
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * The video player: a phone video, a SyncUp download or a video link (mp4, m3u8 …). Tap for the
 * controls; double-tap a side to skip 10 s; slide the left side for brightness and the right side for
 * volume (and on past full volume into the booster), each with its bar at that side; the volume keys do
 * the same. Pinch to fill the screen. Speed, subtitles (the
 * video's own or a .srt), audio track, lock, rotate and picture-in-picture; Sound & booster (100–300%
 * and a sound style), sleep timer, play audio only, play with another app, watch together. Picks up
 * where each video stopped.
 */
@OptIn(UnstableApi::class)
class VideoPlayerActivity : ComponentActivity() {

    private var player: ExoPlayer? = null
    private var effects: SoundEffects? = null
    private var inPip by mutableStateOf(false)
    private var volumeKeyAt by mutableLongStateOf(0L)
    private var uri by mutableStateOf("")
    private var title by mutableStateOf("")
    private var source = ""
    /** Opened from a channel list: Next, Previous and the swipes go through [ChannelQueue]. */
    private var canChangeChannel by mutableStateOf(false)
    /** The player's controls are on screen (the remote's arrows then move between them; see [remoteKey]). */
    private val controlsShown = mutableStateOf(true)
    /** A station's converted copy (H.264 HLS), for a video this phone can't decode; and whether it's playing that. */
    private var fallback: String? = null
    private var onFallback = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val exo = ExoPlayer.Builder(this).build()
        player = exo
        // Our own sound session, so the booster and the sound style can work on it.
        VideoSound.init(this)
        val session = getSystemService(AudioManager::class.java).generateAudioSessionId()
        exo.setAudioSessionId(session)
        val fx = SoundEffects(session)
        effects = fx
        // This phone can't decode the video (a 10-bit HEVC film, say): the station converts it, from the same spot.
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val other = fallback
                if (error.errorCode in 4000..4999 && other != null && !onFallback) {
                    onFallback = true
                    val at = exo.currentPosition
                    load(exo, other)
                    if (at > 0) exo.seekTo(at)
                    exo.playWhenReady = true
                    Toast.makeText(this@VideoPlayerActivity, "This phone can't play this video's format, so ${source.ifBlank { "the station" }} is converting it.", Toast.LENGTH_LONG).show()
                }
            }
        })
        open(intent, exo)
        setContent {
            MaterialTheme(colorScheme = playerScheme(SeekRed)) {
                // Where the remote is (a ring on whatever is selected), as in the rest of the app.
                com.agani.syncup.ui.theme.RemoteFocus(tv = com.agani.syncup.home.TvMode.isTv(this@VideoPlayerActivity)) {
                    LaunchedEffect(VideoSound.boost, VideoSound.style) { fx.apply(VideoSound.boost, VideoSound.style) }
                    // Tools → Sensors → Wave to control: pause / ±10 s with a wave (when switched on).
                    com.agani.syncup.sensors.WaveEffect { action ->
                        when (action) {
                            com.agani.syncup.sensors.WaveControl.Action.PLAY_PAUSE -> exo.playWhenReady = !exo.playWhenReady
                            com.agani.syncup.sensors.WaveControl.Action.NEXT -> exo.seekTo((exo.currentPosition + 10_000).coerceAtMost(exo.duration.coerceAtLeast(0)))
                            com.agani.syncup.sensors.WaveControl.Action.PREVIOUS -> exo.seekTo((exo.currentPosition - 10_000).coerceAtLeast(0))
                            com.agani.syncup.sensors.WaveControl.Action.NOTHING -> Unit
                        }
                    }
                    PlayerScreen(
                        exo, title, uri, inPip, volumeKeyAt, controlsShown,
                        onBack = { finish() }, onPip = { enterPip() },
                        onAudioOnly = { audioOnly() }, onWatchTogether = { watchTogether() },
                        canChangeChannel = canChangeChannel, onChangeChannel = { changeChannel(it) },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        save()
        player?.let { open(intent, it) }
    }

    private fun open(intent: Intent, exo: ExoPlayer) {
        if (intent.fromOtherApp) {
            // "Open with SyncUp" from Files, Gallery, WhatsApp…: only the video it hands over; any extras are ignored.
            val data = intent.data
            if (data == null) {
                finish()
                return
            }
            uri = data.toString()
            title = displayName(data) ?: data.lastPathSegment.orEmpty()
            source = OPENED_FROM_APP
            fallback = null
            canChangeChannel = false
        } else {
            uri = intent.getStringExtra(EXTRA_URI).orEmpty()
            title = intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() } ?: Uri.parse(uri).lastPathSegment.orEmpty()
            source = intent.getStringExtra(EXTRA_SOURCE).orEmpty()
            fallback = intent.getStringExtra(EXTRA_FALLBACK)?.takeIf { it.isNotBlank() }
            canChangeChannel = intent.getBooleanExtra(EXTRA_CHANNELS, false) && ChannelQueue.canStep
        }
        onFallback = false
        load(exo, uri)
        val resume = WatchHistory.positionOf(this, uri)
        if (resume > 0) exo.seekTo(resume)
        exo.playWhenReady = true
    }

    /** A shared file's name without its ending ("Ooty trip.mp4" → "Ooty trip"), or null (a web link, say). */
    private fun displayName(u: Uri): String? = runCatching {
        contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }?.let { LocalVideos.cleanName(it) }

    /** Next / Previous on a channel ([step] = 1 or -1): what to call where it landed, null if there's nowhere to go. */
    private fun changeChannel(step: Int): String? {
        val exo = player ?: return null
        val channel = ChannelQueue.step(step) ?: return null
        // Not saved here: "Continue watching" gets the channel the user stays on, not every one passed through.
        uri = channel.url
        title = channel.title
        source = channel.playerSource
        // A fresh decoder for each channel: one reused from a bigger picture drew the next channel small, over the old one.
        exo.stop()
        load(exo, uri)
        exo.playWhenReady = true
        return "${channel.title} · ${ChannelQueue.position}"
    }

    /** Put [address] in the player (the video, or its converted copy). */
    private fun load(exo: ExoPlayer, address: String) {
        // Another app's "Open with" never sets our User-Agent, Referer or cookies.
        val ours = !intent.fromOtherApp
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(intent.getStringExtra(EXTRA_UA)?.takeIf { ours && it.isNotBlank() } ?: Downloads.defaultUserAgent.ifBlank { null })
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(
                buildMap {
                    if (ours) {
                        intent.getStringExtra(EXTRA_REFERER)?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
                        intent.getStringExtra(EXTRA_COOKIES)?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
                    }
                },
            )
        val upstream = DefaultDataSource.Factory(this, http)
        // A station's video (Radio → Files): found by the station's key on every connection, so it carries on
        // after the station gets a new address, and waits a few minutes for a station that's coming back.
        val factory = if (parseStationUri(address) != null) {
            DefaultMediaSourceFactory(stationDataSourceFactory(upstream)).setLoadErrorHandlingPolicy(StationFileRetries())
        } else {
            DefaultMediaSourceFactory(upstream)
        }
        val item = MediaItem.Builder().setUri(address).apply {
            if (address.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8)
        }.build()
        exo.setMediaSource(factory.createMediaSource(item))
        exo.prepare()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Going home while a video plays: keep it going in a small window.
        if (player?.isPlaying == true) enterPip()
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val size = player?.videoSize
        val ratio = if (size != null && size.width > 0 && size.height > 0) {
            Rational(size.width, size.height).let {
                when {
                    it.toFloat() > 2.39f -> Rational(239, 100)
                    it.toFloat() < 0.42f -> Rational(42, 100)
                    else -> it
                }
            }
        } else Rational(16, 9)
        runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(ratio).build()) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    /**
     * A TV remote or a keyboard (user, 18 Nov 2026). The media keys always work. With the controls hidden, OK plays
     * or pauses and ◀ ▶ skip 10 s (the controls come up); on a channel, ▲ ▼ and CH+ / CH- change channel. With the
     * controls showing, the arrows move between their buttons as usual.
     */
    private fun remoteKey(event: KeyEvent): Boolean {
        val exo = player ?: return false
        val hidden = !controlsShown.value
        val code = event.keyCode
        val handled = when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND -> true
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> canChangeChannel
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> hidden
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> hidden && canChangeChannel
            else -> false
        }
        if (!handled) return false
        if (event.action != KeyEvent.ACTION_DOWN) return true
        fun skip(ms: Long) = exo.seekTo((exo.currentPosition + ms).coerceIn(0, exo.duration.coerceAtLeast(0)))
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY -> exo.playWhenReady = true
            KeyEvent.KEYCODE_MEDIA_PAUSE -> exo.playWhenReady = false
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_DPAD_RIGHT -> skip(10_000)
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_DPAD_LEFT -> skip(-10_000)
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val up = code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_DPAD_UP
                changeChannel(if (up) 1 else -1)?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
                return true
            }
            else -> exo.playWhenReady = !exo.playWhenReady // OK, play/pause
        }
        controlsShown.value = true
        return true
    }

    // The volume keys: the phone's volume, then the booster past full volume, shown on the player's own bar.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!inPip && remoteKey(event) || com.agani.syncup.calls.Calls.volumeKey(event)) return true
        val up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (inPip || !up && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) {
            SoundLevel.key(this, up)
            volumeKeyAt = SystemClock.uptimeMillis()
        }
        return true
    }

    override fun onPause() {
        super.onPause()
        // Saved before the screen underneath comes back — its "Continue watching" reads this.
        save()
    }

    override fun onStop() {
        super.onStop()
        save()
        // Leaving the screen (not into the small window): pause.
        if (!(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode)) player?.pause()
    }

    override fun onDestroy() {
        save()
        effects?.release()
        effects = null
        player?.release()
        player = null
        super.onDestroy()
    }

    /** Play audio only: the sound carries on in the Music player (screen off, lock-screen controls). */
    /** Where to carry on from elsewhere — the start again if this video has (nearly) finished. */
    private fun resumeAt(p: ExoPlayer): Long = p.currentPosition.takeIf { p.duration <= 0 || it < p.duration - 1_000 } ?: 0L

    private fun audioOnly() {
        val p = player ?: return
        save()
        val at = resumeAt(p)
        p.pause()
        playAudioOnly(this, uri, title, source, at)
        Toast.makeText(this, "Playing the sound only — it carries on with the screen off", Toast.LENGTH_LONG).show()
        finish()
    }

    /** Watch together: SyncUp → Videos → Watch Party, ready to start a party with this video from here. */
    private fun watchTogether() {
        val p = player ?: return
        save()
        p.pause()
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_WATCH_TOGETHER_URI, uri)
                .putExtra(MainActivity.EXTRA_WATCH_TOGETHER_TITLE, title)
                .putExtra(MainActivity.EXTRA_WATCH_TOGETHER_POS, resumeAt(p))
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        finish()
    }

    private fun save() {
        val p = player ?: return
        if (uri.isBlank()) return
        val dur = p.duration.takeIf { it > 0 } ?: 0L
        WatchHistory.record(this, Watched(uri, title, source, p.currentPosition, dur, System.currentTimeMillis()))
    }

    companion object {
        /** The source of a video another app opened with SyncUp (left out of Continue watching: its access ends). */
        const val OPENED_FROM_APP = "Opened from another app"

        /** Started through the manifest's exported `.video.OpenVideo` alias, i.e. by another app's "Open with". */
        private val Intent.fromOtherApp: Boolean get() = component?.className?.endsWith(".video.OpenVideo") == true

        private const val EXTRA_URI = "uri"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_SOURCE = "source"
        private const val EXTRA_UA = "ua"
        private const val EXTRA_REFERER = "referer"
        private const val EXTRA_COOKIES = "cookies"
        private const val EXTRA_FALLBACK = "fallback"
        private const val EXTRA_CHANNELS = "channels"

        /**
         * Play [uri] (content://, file:// or http(s)://). [source] is shown under "Continue watching". [fallback]:
         * a converted copy to switch to if this phone can't decode the video (a station's HLS conversion).
         * [channels]: a channel from a list, with [ChannelQueue] already started on it.
         */
        fun intent(
            context: Context,
            uri: String,
            title: String,
            source: String,
            userAgent: String? = null,
            referer: String? = null,
            cookies: String? = null,
            fallback: String? = null,
            channels: Boolean = false,
        ): Intent = Intent(context, VideoPlayerActivity::class.java)
            .putExtra(EXTRA_URI, uri).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_SOURCE, source)
            .putExtra(EXTRA_UA, userAgent).putExtra(EXTRA_REFERER, referer).putExtra(EXTRA_COOKIES, cookies)
            .putExtra(EXTRA_FALLBACK, fallback).putExtra(EXTRA_CHANNELS, channels)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerScreen(
    exo: ExoPlayer,
    title: String,
    uri: String,
    inPip: Boolean,
    volumeKeyAt: Long,
    controlsState: androidx.compose.runtime.MutableState<Boolean>,
    onBack: () -> Unit,
    onPip: () -> Unit,
    onAudioOnly: () -> Unit,
    onWatchTogether: () -> Unit,
    canChangeChannel: Boolean,
    onChangeChannel: (Int) -> String?,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = context as ComponentActivity
    var playing by remember { mutableStateOf(exo.isPlaying) }
    var buffering by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    var tracks by remember { mutableStateOf(exo.currentTracks) }
    var showControls by controlsState
    var locked by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    var hint by remember { mutableStateOf<Pair<ImageVector, String>?>(null) }
    var hintAt by remember { mutableLongStateOf(0L) }
    var hintFor by remember { mutableLongStateOf(900L) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var soundOpen by remember { mutableStateOf(false) }
    var playWith by remember { mutableStateOf(false) }
    // Sleep timer: when the video pauses by itself (elapsedRealtime), 0 = off.
    var sleepAt by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(sleepAt) {
        while (sleepAt > 0) {
            now = android.os.SystemClock.elapsedRealtime()
            if (now >= sleepAt) {
                exo.pause()
                sleepAt = 0
                Toast.makeText(context, "Sleep timer: paused", Toast.LENGTH_SHORT).show()
            }
            delay(1_000)
        }
    }

    DisposableEffect(exo) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) { duration = exo.duration.coerceAtLeast(0); error = null }
                if (state == Player.STATE_ENDED) showControls = true
            }
            override fun onPlayerError(e: PlaybackException) {
                if (exo.playerError == null) return // already trying the station's converted copy
                error = "Can't play this video (${e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')})"
            }
            override fun onTracksChanged(t: Tracks) { tracks = t }
            // The screen isn't turned by the video (user, 17 Nov 2026): it starts the way the phone is held, and
            // turns when the phone turns (auto-rotate) or with Rotate.
        }
        exo.addListener(l)
        onDispose { exo.removeListener(l) }
    }
    LaunchedEffect(exo) {
        while (true) {
            position = exo.currentPosition
            if (exo.duration > 0) duration = exo.duration
            delay(400)
        }
    }
    // Controls hide themselves after a few seconds of playing.
    LaunchedEffect(showControls, playing, lastTouch, menu, dialog, soundOpen) {
        if (showControls && playing && !menu && dialog == null && !soundOpen) {
            delay(3500)
            showControls = false
        }
    }
    LaunchedEffect(hintAt) {
        if (hint != null) { delay(hintFor); hint = null }
    }
    // Another channel: its own message and times, not the last one's.
    LaunchedEffect(uri) { error = null; position = 0; duration = 0 }

    val audio = remember { context.getSystemService(AudioManager::class.java) }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol) }
    var brightness by remember {
        mutableFloatStateOf(
            activity.window.attributes.screenBrightness.takeIf { it >= 0 }
                ?: (runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128) / 255f),
        )
    }
    fun show(icon: ImageVector, text: String, forMs: Long = 900) { hint = icon to text; hintFor = forMs; hintAt = System.currentTimeMillis() }
    // Says where it landed, longer than other hints: after a swipe the controls are usually hidden.
    fun changeChannel(step: Int) {
        val label = onChangeChannel(step) ?: return
        show(if (step > 0) Icons.Rounded.SkipNext else Icons.Rounded.SkipPrevious, label, 2_500)
    }
    // The bar at the side while sliding or pressing a volume key (the controls step aside for it).
    var bar by remember { mutableStateOf<PlayerBar?>(null) }
    var barAt by remember { mutableLongStateOf(0L) }
    fun showBar(b: PlayerBar) { bar = b; barAt = System.currentTimeMillis(); showControls = false }
    LaunchedEffect(barAt) {
        if (bar != null) { delay(1_000); bar = null }
    }
    LaunchedEffect(volumeKeyAt) {
        if (volumeKeyAt > 0) {
            volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol
            showBar(PlayerBar.VOLUME)
        }
    }

    val subtitleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) {
            val pos = exo.currentPosition
            val current = exo.currentMediaItem ?: return@rememberLauncherForActivityResult
            val sub = MediaItem.SubtitleConfiguration.Builder(picked)
                .setMimeType(if (picked.toString().endsWith(".vtt", true)) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
            exo.setMediaItem(current.buildUpon().setSubtitleConfigurations(listOf(sub)).build(), pos)
            exo.prepare()
            exo.play()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = exo
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    setKeepContentOnPlayerReset(true)
                }
            },
            update = {
                it.resizeMode = if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                // Changing channel: black until the new picture, so a dead channel doesn't show the last one's.
                it.setKeepContentOnPlayerReset(!canChangeChannel)
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (inPip) return@Box

        // Gestures: taps, double-taps, slides and pinches (not while locked).
        Box(
            Modifier.fillMaxSize()
                .pointerInput(locked) {
                    detectTapGestures(
                        onTap = { lastTouch = System.currentTimeMillis(); showControls = !showControls },
                        onDoubleTap = { o ->
                            if (locked) return@detectTapGestures
                            val back = o.x < size.width / 2
                            exo.seekTo((exo.currentPosition + if (back) -10_000 else 10_000).coerceIn(0, exo.duration.coerceAtLeast(0)))
                            show(if (back) Icons.Rounded.Replay10 else Icons.Rounded.Forward10, if (back) "−10 s" else "+10 s")
                        },
                    )
                }
                .pointerInput(locked) {
                    if (locked) return@pointerInput
                    var scale = 1f
                    // The right-side slide: 0..1 = volume, 1..3 = boost, kept unrounded while sliding.
                    var level = -1f
                    var levelAt = 0L
                    detectTransformGestures { centroid, pan, gestureZoom, _ ->
                        if (gestureZoom != 1f) {
                            scale *= gestureZoom
                            if (scale > 1.15f && !zoom) { zoom = true; scale = 1f; show(Icons.Rounded.AspectRatio, "Fill screen") }
                            if (scale < 0.87f && zoom) { zoom = false; scale = 1f; show(Icons.Rounded.AspectRatio, "Fit to screen") }
                        } else if (abs(pan.y) > abs(pan.x)) {
                            val delta = -pan.y / size.height * 1.5f
                            if (centroid.x < size.width / 2) {
                                brightness = (brightness + delta).coerceIn(0.01f, 1f)
                                activity.window.attributes = activity.window.attributes.apply { screenBrightness = brightness }
                                showBar(PlayerBar.BRIGHTNESS)
                            } else {
                                // 0..1 = the phone's volume, 1..3 = the booster on top (100–300%).
                                val now = System.currentTimeMillis()
                                if (level < 0f || now - levelAt > 400) level = SoundLevel.of(volume, VideoSound.boost)
                                levelAt = now
                                level = (level + delta).coerceIn(0f, SoundLevel.MAX)
                                volume = level.coerceAtMost(1f)
                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (volume * maxVol).toInt(), 0)
                                VideoSound.changeBoost(context, SoundLevel.boostAt(level))
                                showBar(PlayerBar.VOLUME)
                            }
                        }
                    }
                }
                // A channel: one finger sideways, left for next, right for previous. It only watches, so the
                // slides and pinches above carry on as they are.
                .pointerInput(locked, canChangeChannel) {
                    if (locked || !canChangeChannel) return@pointerInput
                    val far = 72.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var across = 0f
                        var upDown = 0f
                        var fingers = 1
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            fingers = maxOf(fingers, event.changes.size)
                            val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                            across = finger.position.x - down.position.x
                            upDown = maxOf(upDown, abs(finger.position.y - down.position.y))
                            if (event.changes.none { it.pressed }) break
                        }
                        if (fingers == 1 && abs(across) > far && abs(across) > upDown * 2) changeChannel(if (across < 0) 1 else -1)
                    }
                },
        )
        // Brightness on the left, volume (and the booster above it) on the right.
        when (bar) {
            PlayerBar.BRIGHTNESS -> BrightnessBar(brightness, Modifier.align(Alignment.CenterStart).windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 28.dp))
            PlayerBar.VOLUME -> VolumeBar(volume, VideoSound.boost, Modifier.align(Alignment.CenterEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(end = 28.dp))
            null -> Unit
        }

        // With the controls up on a video that failed, the top bar names it and the message below needs this space.
        hint?.takeUnless { error != null && showControls }?.let { (icon, text) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 72.dp, start = 24.dp, end = 24.dp).clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = .6f)).padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(text, color = Color.White, fontSize = 14.sp)
            }
        }
        if (buffering && error == null) CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center).size(48.dp))
        error?.let {
            Text(
                if (canChangeChannel) "$it\nSwipe for another channel" else it, color = Color.White, fontSize = 14.sp,
                // Above the play button when the controls are up, not underneath it.
                modifier = Modifier.align(Alignment.Center).offset(y = if (showControls) (-84).dp else 0.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .7f)).padding(16.dp),
            )
        }

        // Locked: only the unlock button, shown on a tap.
        if (locked) {
            AnimatedVisibility(showControls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp)) {
                RoundButton(Icons.Rounded.LockOpen, "Unlock") { locked = false; showControls = true; lastTouch = System.currentTimeMillis() }
            }
            return@Box
        }

        if (soundOpen) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = maxWidth > maxHeight
                Box(Modifier.fillMaxSize().clickable { soundOpen = false })
                SoundPanel(
                    onClose = { soundOpen = false },
                    modifier = if (wide) Modifier.align(Alignment.CenterEnd).width(360.dp).fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing)
                    else Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).windowInsetsPadding(WindowInsets.safeDrawing),
                )
            }
            return@Box
        }

        AnimatedVisibility(showControls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .35f)).windowInsetsPadding(WindowInsets.safeDrawing)) {
                // Top: back, title, small window, more.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                    IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                    Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (VideoSound.boost > 100) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xFFE11D48)).clickable { soundOpen = true }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = Color.White, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Boost ${VideoSound.boost}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) IconBtn(Icons.Rounded.PictureInPictureAlt, "Small window", onPip)
                    Box {
                        IconBtn(Icons.Rounded.MoreVert, "More") { menu = true; lastTouch = System.currentTimeMillis() }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Speed · ${fmtSpeed(speed)}") }, leadingIcon = { Icon(Icons.Rounded.Speed, null) }, onClick = { menu = false; dialog = "speed" })
                            DropdownMenuItem(text = { Text("Subtitles") }, leadingIcon = { Icon(Icons.Rounded.Subtitles, null) }, onClick = { menu = false; dialog = "subs" })
                            DropdownMenuItem(text = { Text("Audio track") }, leadingIcon = { Icon(Icons.Rounded.GraphicEq, null) }, onClick = { menu = false; dialog = "audio" })
                            DropdownMenuItem(text = { Text("Open subtitles file (.srt)") }, leadingIcon = { Icon(Icons.Rounded.ClosedCaption, null) }, onClick = {
                                menu = false
                                subtitleLauncher.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "application/octet-stream", "*/*"))
                            })
                            DropdownMenuItem(text = { Text(if (zoom) "Fit to screen" else "Fill screen") }, leadingIcon = { Icon(Icons.Rounded.AspectRatio, null) }, onClick = { menu = false; zoom = !zoom })
                            androidx.compose.material3.HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Sound & booster · ${VideoSound.boost}%") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.VolumeUp, null) },
                                onClick = { menu = false; soundOpen = true },
                            )
                            DropdownMenuItem(
                                text = { Text(if (sleepAt > 0) "Sleep timer · ${((sleepAt - now) / 60_000 + 1)} min" else "Sleep timer") },
                                leadingIcon = { Icon(Icons.Rounded.Bedtime, null) }, onClick = { menu = false; dialog = "sleep" },
                            )
                            DropdownMenuItem(text = { Text("Play audio only") }, leadingIcon = { Icon(Icons.Rounded.Headphones, null) }, onClick = { menu = false; onAudioOnly() })
                            DropdownMenuItem(text = { Text("Play with another app") }, leadingIcon = { Icon(Icons.Rounded.OpenInNew, null) }, onClick = { menu = false; playWith = true })
                            DropdownMenuItem(text = { Text("Watch together") }, leadingIcon = { Icon(Icons.Rounded.Theaters, null) }, onClick = { menu = false; onWatchTogether() })
                        }
                    }
                }
                // Middle: back 10 s, play / pause, forward 10 s; on a channel, previous and next instead.
                Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.align(Alignment.Center)) {
                    if (canChangeChannel) IconBtn(Icons.Rounded.SkipPrevious, "Previous channel", size = 40) { changeChannel(-1); lastTouch = System.currentTimeMillis() }
                    else IconBtn(Icons.Rounded.Replay10, "Back 10 seconds", size = 40) { exo.seekTo((exo.currentPosition - 10_000).coerceAtLeast(0)); lastTouch = System.currentTimeMillis() }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(72.dp).clip(CircleShape).background(Color.White.copy(alpha = .18f)).clickable {
                            if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
                            if (exo.isPlaying) exo.pause() else exo.play()
                            lastTouch = System.currentTimeMillis()
                        },
                    ) { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(44.dp)) }
                    if (canChangeChannel) IconBtn(Icons.Rounded.SkipNext, "Next channel", size = 40) { changeChannel(1); lastTouch = System.currentTimeMillis() }
                    else IconBtn(Icons.Rounded.Forward10, "Forward 10 seconds", size = 40) { exo.seekTo((exo.currentPosition + 10_000).coerceAtMost(exo.duration.coerceAtLeast(0))); lastTouch = System.currentTimeMillis() }
                }
                // Bottom: seek bar, times, quick buttons.
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                    val shownPos = seeking?.let { (it * duration).toLong() } ?: position
                    VideoSeekBar(
                        fraction = if (duration > 0) shownPos.toFloat() / duration else 0f,
                        onSeek = { seeking = it; lastTouch = System.currentTimeMillis() },
                        onSeekDone = { seeking?.let { exo.seekTo((it * duration).toLong()) }; seeking = null },
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Text(fmtTime(shownPos), color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(fmtTime(duration), color = Color.White, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.SpaceAround, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        LabeledBtn(Icons.Rounded.Lock, "Lock") { locked = true; showControls = false }
                        LabeledBtn(Icons.Rounded.Speed, fmtSpeed(speed)) { dialog = "speed" }
                        LabeledBtn(Icons.Rounded.Subtitles, "Subtitles") { dialog = "subs" }
                        LabeledBtn(Icons.Rounded.ScreenRotation, "Rotate") {
                            val landscape = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                            activity.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        }
                    }
                }
            }
        }
    }

    if (playWith) {
        PlayWithSheet(uri = uri, title = title, onPlayHere = { exo.play() }, onDismiss = { playWith = false })
    }

    when (dialog) {
        "sleep" -> ChoiceDialog(
            "Sleep timer",
            listOf("Off") + SLEEP_MINUTES.map { "$it minutes" },
            if (sleepAt <= 0) 0 else -1,
            onPick = { i ->
                sleepAt = if (i == 0) 0 else android.os.SystemClock.elapsedRealtime() + SLEEP_MINUTES[i - 1] * 60_000L
                if (i > 0) Toast.makeText(context, "The video pauses in ${SLEEP_MINUTES[i - 1]} minutes", Toast.LENGTH_SHORT).show()
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        "speed" -> ChoiceDialog(
            "Playback speed",
            SPEEDS.map { fmtSpeed(it) }, SPEEDS.indexOfFirst { it == speed },
            onPick = { i -> speed = SPEEDS[i]; exo.setPlaybackSpeed(speed); dialog = null },
            onDismiss = { dialog = null },
        )
        "subs", "audio" -> {
            val type = if (dialog == "subs") C.TRACK_TYPE_TEXT else C.TRACK_TYPE_AUDIO
            val options = tracks.groups.filter { it.type == type }.flatMap { g -> (0 until g.length).map { i -> g to i } }
            val names = options.map { (g, i) ->
                val f = g.getTrackFormat(i)
                listOfNotNull(f.label, f.language?.let { java.util.Locale(it).displayLanguage }).distinct().joinToString(" · ").ifBlank { "Track ${i + 1}" }
            }
            val off = type == C.TRACK_TYPE_TEXT
            val disabled = exo.trackSelectionParameters.disabledTrackTypes.contains(type)
            val current = if (off && disabled) 0 else options.indexOfFirst { (g, i) -> g.isTrackSelected(i) }.let { if (off) it + 1 else it }
            if (options.isEmpty()) {
                AlertDialog(
                    onDismissRequest = { dialog = null },
                    confirmButton = { TextButton(onClick = { dialog = null }) { Text("OK") } },
                    title = { Text(if (off) "No subtitles" else "One audio track") },
                    text = { Text(if (off) "This video has no subtitles. Use ⋮ → Open subtitles file (.srt) to add one." else "This video has only one audio track.") },
                )
            } else ChoiceDialog(
                if (off) "Subtitles" else "Audio track",
                (if (off) listOf("Off") else emptyList()) + names, current,
                onPick = { pick ->
                    val b = exo.trackSelectionParameters.buildUpon()
                    if (off && pick == 0) b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    else {
                        val (g, i) = options[if (off) pick - 1 else pick]
                        b.setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                    }
                    exo.trackSelectionParameters = b.build()
                    dialog = null
                },
                onDismiss = { dialog = null },
            )
        }
    }
}

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
private val SLEEP_MINUTES = listOf(10, 15, 30, 45, 60, 90)

private fun fmtSpeed(s: Float) = if (s == 1f) "1×" else "${s.toString().trimEnd('0').trimEnd('.')}×"

private fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun IconBtn(icon: ImageVector, desc: String, onClick: () -> Unit) = IconBtn(icon, desc, 26, onClick)

@Composable
private fun IconBtn(icon: ImageVector, desc: String, size: Int, onClick: () -> Unit) {
    Box(Modifier.size((size + 22).dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = Color.White, modifier = Modifier.size(size.dp))
    }
}

@Composable
private fun RoundButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(Modifier.size(56.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

/** An icon over its label (Lock, Speed, Subtitles, Rotate). */
@Composable
private fun LabeledBtn(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.widthIn(min = 64.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(5.dp))
        Text(label, color = Color.White, fontSize = 11.5.sp)
    }
}

@Composable
private fun ChoiceDialog(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { i, o ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(i) }.padding(vertical = 2.dp),
                    ) {
                        RadioButton(selected = i == selected, onClick = { onPick(i) })
                        Text(o, fontSize = 15.sp)
                    }
                }
            }
        },
    )
}
