package com.agani.syncup.music

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.agani.syncup.data.RadioChannel
import kotlin.random.Random

/** Media ids tell songs from radio stations. A station's shared song (Radio → Files) is a song too, and so is one of
 * SyncUp's own songs (Music → Online; its id is also its key in the phone's kept copies, [OwnSongs]). */
internal const val SONG_ID = "song:"
internal const val OWN_ID = "own:"
internal const val RADIO_ID = "radio:"
internal const val FILE_ID = "file:"

/** A station item's live socket address, in its metadata extras (RadioChannel.wsUrl). */
internal const val EXTRA_WS_URL = "com.agani.syncup.music.WS_URL"

/** A station item's audio address, in its metadata extras: a station that left the list and came back keeps it. */
internal const val EXTRA_STREAM_URL = "com.agani.syncup.music.STREAM_URL"

/** Where the shuffle / repeat choices are kept (written by the app and by the player service). */
internal const val MUSIC_PREFS = "music"
internal const val PREF_SHUFFLE = "shuffle"
internal const val PREF_REPEAT = "repeat"

/** True while the player is on a song: the phone's own, an online one, or one from a station's files (not a station, not empty). */
internal fun Player.isSong(): Boolean =
    mediaItemCount > 0 && currentMediaItem?.mediaId?.let { it.startsWith(SONG_ID) || it.startsWith(OWN_ID) || it.startsWith(FILE_ID) } == true

/** True while the player is on a song from a station's files. */
internal fun Player.isStationFile(): Boolean = currentMediaItem?.mediaId?.startsWith(FILE_ID) == true

/** Off → all → one → off. */
internal fun nextRepeatMode(mode: Int): Int = when (mode) {
    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
    else -> Player.REPEAT_MODE_OFF
}

/** The app's one [PlayerHandle], provided by MainActivity. */
val LocalPlayer = staticCompositionLocalOf<PlayerHandle?> { null }

/**
 * The app's view of the shared player in [MusicPlaybackService]: what's loaded, whether it's
 * playing, shuffle / repeat, and the commands. Compose state, so screens redraw as it changes.
 */
@Stable
class PlayerHandle internal constructor(private val prefs: SharedPreferences) {
    internal var controller: MediaController? by mutableStateOf(null)

    /** The loaded song or station, or null when nothing is. */
    var item by mutableStateOf<MediaItem?>(null); private set
    private var meta by mutableStateOf(MediaMetadata.EMPTY)
    var isPlaying by mutableStateOf(false); private set
    var buffering by mutableStateOf(false); private set
    var hasNext by mutableStateOf(false); private set
    var hasPrevious by mutableStateOf(false); private set
    var durationMs by mutableLongStateOf(0L); private set
    var error by mutableStateOf<String?>(null); private set

    /** Saved choices. They apply to songs; Radio never shuffles or repeats. */
    var shuffle by mutableStateOf(prefs.getBoolean(PREF_SHUFFLE, false)); private set
    var repeat by mutableIntStateOf(prefs.getInt(PREF_REPEAT, Player.REPEAT_MODE_OFF)); private set

    val isRadio: Boolean get() = item?.mediaId?.startsWith(RADIO_ID) == true
    val songId: Long? get() = item?.mediaId?.takeIf { it.startsWith(SONG_ID) }?.removePrefix(SONG_ID)?.toLongOrNull()
    val stationId: String? get() = item?.mediaId?.takeIf { it.startsWith(RADIO_ID) }?.removePrefix(RADIO_ID)

    /** One of SyncUp's own songs (Music → Online) is playing: it can't go to a party (guests get files from the host). */
    val isOwnSong: Boolean get() = item?.mediaId?.startsWith(OWN_ID) == true
    val artUri: Uri? get() = item?.mediaMetadata?.artworkUri

    /** Song title, or the station's name. */
    val title: String
        get() = (if (isRadio) meta.station ?: meta.title else meta.title)?.toString().orEmpty()

    /** This list row is the station being played: a paused station comes back with a new id but the same audio address. */
    fun isOn(station: RadioChannel): Boolean =
        isRadio && (station.id == stationId || station.streamUrl == item?.mediaMetadata?.extras?.getString(EXTRA_STREAM_URL))

    /** The station on air has its live socket open (RadioLive): the player's WS mark, else HTTP. */
    val liveSocketOn: Boolean get() = isRadio && RadioLive.stationId != null && RadioLive.stationId == stationId

    /** Artist, or what the station is playing now (its stream title when it sends one; the live socket updates the artist). */
    val subtitle: String
        get() = if (isRadio) {
            val streamTitle = meta.title?.toString()?.takeIf { it.isNotBlank() && it != meta.station?.toString() }
            streamTitle ?: meta.artist?.toString()?.takeIf { it.isNotBlank() } ?: "Live radio"
        } else {
            meta.artist?.toString().orEmpty()
        }

    /** Read on demand (it changes every frame while playing). */
    val position: Long get() = controller?.currentPosition ?: 0L

    internal fun sync(p: Player) {
        item = if (p.mediaItemCount > 0) p.currentMediaItem else null
        meta = p.mediaMetadata
        isPlaying = p.isPlaying
        buffering = p.playbackState == Player.STATE_BUFFERING
        hasNext = p.hasNextMediaItem()
        hasPrevious = p.hasPreviousMediaItem()
        durationMs = p.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L
        if (p.isPlaying) error = null
        // Shuffle / repeat can also change on the lock screen or in the notification: follow the
        // player while songs play (a station always has them off, so that isn't mirrored).
        if (p.isSong()) {
            shuffle = p.shuffleModeEnabled
            repeat = p.repeatMode
        }
    }

    internal fun failed(e: PlaybackException) {
        error = when {
            isRadio -> "This station went off air."
            item?.mediaId?.startsWith(FILE_ID) == true -> "Couldn't reach ${meta.artist ?: "the station"}. Press play to try again."
            else -> "Couldn't play this song."
        }
    }

    /** The songs last given to [playSongs], in their list order (for "Play at a party"). */
    var queue: List<Song> = emptyList()
        private set

    /** The song playing now and the ones after it in the list — what a party carries on with. */
    fun currentAndNext(): List<Song> {
        val id = songId ?: return emptyList()
        val i = queue.indexOfFirst { it.id == id }
        return if (i < 0) emptyList() else queue.drop(i)
    }

    /** Play [songs] from [start]; [shuffled] turns shuffle on and starts anywhere. */
    fun playSongs(songs: List<Song>, start: Int, shuffled: Boolean = false) {
        val c = controller ?: return
        if (songs.isEmpty()) return
        error = null
        queue = songs
        if (shuffled) updateShuffle(true)
        // Modes first, so the player never reports songs with a station's shuffle / repeat (off).
        c.shuffleModeEnabled = shuffle
        c.repeatMode = repeat
        c.setMediaItems(songs.map { it.toMediaItem() }, if (shuffled) Random.nextInt(songs.size) else start, 0L)
        c.prepare()
        c.play()
    }

    /**
     * Songs from a station's files ([MediaItem]s from [com.agani.syncup.stationfiles]) from [start]; [shuffled]
     * turns shuffle on and starts anywhere. Like the phone's songs: seek, shuffle, repeat, lock screen.
     */
    fun playStationSongs(items: List<MediaItem>, start: Int, shuffled: Boolean = false) {
        val c = controller ?: return
        if (items.isEmpty()) return
        error = null
        queue = emptyList()
        if (shuffled) updateShuffle(true)
        c.shuffleModeEnabled = shuffle
        c.repeatMode = repeat
        c.setMediaItems(items, if (shuffled) Random.nextInt(items.size) else start.coerceIn(0, items.lastIndex), 0L)
        c.prepare()
        c.play()
    }

    /** All live [stations] as one list, starting at [start], so previous / next switch stations. */
    fun playRadio(stations: List<RadioChannel>, start: Int) {
        val c = controller ?: return
        if (stations.isEmpty()) return
        error = null
        c.setMediaItems(stations.map { it.toMediaItem() }, start, C.TIME_UNSET)
        c.shuffleModeEnabled = false
        c.repeatMode = Player.REPEAT_MODE_OFF
        c.prepare()
        c.play()
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
            return
        }
        when (c.playbackState) {
            Player.STATE_IDLE -> c.prepare()                     // after an error: try again
            Player.STATE_ENDED -> c.seekToDefaultPosition(0)     // the end of the list: from the top
        }
        c.play()
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    /** Songs: back to the start, or the previous song near the start. Radio: the previous station. */
    fun previous() {
        val c = controller ?: return
        if (isRadio) c.seekToPreviousMediaItem() else c.seekToPrevious()
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        seeks++
    }

    /** Counts seeks: a paused song's seek bar follows one made elsewhere (a tapped lyrics line). */
    var seeks by mutableIntStateOf(0)
        private set

    fun stop() {
        controller?.run {
            stop()
            clearMediaItems()
        }
    }

    fun updateShuffle(on: Boolean) {
        shuffle = on
        prefs.edit().putBoolean(PREF_SHUFFLE, on).apply()
        if (!isRadio) controller?.shuffleModeEnabled = on
    }

    /** Off → all → one → off. */
    fun cycleRepeat() {
        repeat = nextRepeatMode(repeat)
        prefs.edit().putInt(PREF_REPEAT, repeat).apply()
        if (!isRadio) controller?.repeatMode = repeat
    }
}

/**
 * "Play audio only": [uri]'s sound (a video's) in the Music player from [startMs] — it keeps playing
 * with the screen off, with the lock-screen controls. Works from any screen (its own connection).
 */
fun playAudioOnly(context: Context, uri: String, title: String, subtitle: String, startMs: Long) {
    val app = context.applicationContext
    val token = SessionToken(app, ComponentName(app, MusicPlaybackService::class.java))
    val future = MediaController.Builder(app, token).buildAsync()
    future.addListener({
        val c = runCatching { future.get() }.getOrNull() ?: return@addListener
        val item = MediaItem.Builder()
            .setMediaId(SONG_ID + "video-" + uri.hashCode())
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(title).setArtist(subtitle.ifBlank { "Video · sound only" })
                    .setIsPlayable(true).setIsBrowsable(false).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build(),
            )
            .build()
        c.shuffleModeEnabled = false
        c.repeatMode = Player.REPEAT_MODE_OFF
        c.setMediaItem(item, startMs.coerceAtLeast(0))
        c.prepare()
        c.play()
        // The service plays on by itself; let the commands go through, then hang up.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ MediaController.releaseFuture(future) }, 1_500)
    }, ContextCompat.getMainExecutor(app))
}

/** Connects to the player service for as long as the caller is on screen. */
@Composable
fun rememberPlayerHandle(): PlayerHandle {
    val context = LocalContext.current.applicationContext
    val handle = remember { PlayerHandle(context.getSharedPreferences(MUSIC_PREFS, Context.MODE_PRIVATE)) }
    DisposableEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, MusicPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = handle.sync(player)
            override fun onPlayerError(error: PlaybackException) = handle.failed(error)
        }
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            c.addListener(listener)
            handle.controller = c
            handle.sync(c)
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            handle.controller?.removeListener(listener)
            handle.controller = null
            MediaController.releaseFuture(future) // the player keeps running in its service
        }
    }
    return handle
}

internal fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(mediaId)
    .setUri(uri)
    // An online song is kept on the phone once played (OwnSongs), per version, so a replay needs no download.
    .apply { if (online) setCustomCacheKey(cacheKey) }
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(artUri)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build(),
    )
    .build()

internal fun RadioChannel.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(RADIO_ID + id)
    .setUri(streamUrl)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setStation(name)
            .setTitle(name)
            .setArtist(nowPlaying.ifBlank { "Live radio" })
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .setExtras(
                Bundle().apply {
                    putString(EXTRA_STREAM_URL, streamUrl)
                    wsUrl?.takeIf { it.isNotBlank() }?.let { putString(EXTRA_WS_URL, it) }
                },
            )
            .build(),
    )
    .build()

/** 3:07 · 1:02:45 */
internal fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
