package com.agani.syncup.music

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.agani.syncup.data.ApiClient
import com.agani.syncup.data.SongPlayReport
import com.agani.syncup.data.SongPlaysRequest
import com.agani.syncup.push.AppBootstrap
import com.google.gson.Gson
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.HttpException
import java.util.concurrent.TimeUnit

/**
 * Own Songs' play counts (user, 5 Dec 2026: "so I can understand which songs perform").
 *
 * - A play = 30 s listened (or the whole song if it's shorter), every time: replays from the kept copy too.
 *   [PlayCounter] watches the player; a listen that then reaches the end also reports a "finish".
 * - Each report waits here until [SongPlaysWorker] has sent it to SyncUp's server: straight away when online; heard
 *   offline, it goes when the phone is back online (even with the app closed) and lands on the day it was heard.
 * - A report is only the song, "first play on this phone" (the server's listeners), "reached the end" and when.
 *   No account, no phone ID. The songs on the phone itself are never counted.
 */
object SongPlays {
    private const val PREFS = "own_song_plays"
    private const val KEY_QUEUE = "queue"
    private const val KEY_HEARD = "heard"
    private const val KEY_NEXT = "next"
    /** Reports kept at most while offline (the oldest go first past this). */
    private const val MAX_KEPT = 5000
    /** Reports per request (the server takes up to 500). */
    const val BATCH = 200

    /** A report waiting to go, with its number here (so the ones sent are taken off exactly). Saved with Gson:
     *  kept whole by proguard-rules.pro, so a newer version still reads what an older one saved. */
    internal data class Kept(val n: Long, val report: SongPlayReport)

    private val gson = Gson()

    /** A counted play of own song [songId]. */
    fun played(context: Context, songId: Long) {
        val first = synchronized(this) {
            val p = prefs(context)
            val heard = p.getStringSet(KEY_HEARD, emptySet()).orEmpty()
            val key = songId.toString()
            (key !in heard).also { new -> if (new) p.edit().putStringSet(KEY_HEARD, heard + key).apply() }
        }
        add(context, SongPlayReport(song = songId, kind = "play", first = first, at = System.currentTimeMillis()))
    }

    /** A counted play of own song [songId] that reached the end. */
    fun finished(context: Context, songId: Long) =
        add(context, SongPlayReport(song = songId, kind = "finish", at = System.currentTimeMillis()))

    private fun add(context: Context, report: SongPlayReport) {
        synchronized(this) {
            val p = prefs(context)
            val n = p.getLong(KEY_NEXT, 1L)
            val queue = (read(context) + Kept(n, report)).takeLast(MAX_KEPT)
            p.edit().putString(KEY_QUEUE, gson.toJson(queue)).putLong(KEY_NEXT, n + 1).apply()
        }
        SongPlaysWorker.schedule(context)
    }

    /** The oldest [max] reports waiting to go. */
    internal fun waiting(context: Context, max: Int = BATCH): List<Kept> = synchronized(this) { read(context).take(max) }

    /** Takes [sent] off (the server has them). */
    internal fun sent(context: Context, sent: List<Kept>) {
        val gone = sent.mapTo(HashSet()) { it.n }
        synchronized(this) {
            val left = read(context).filterNot { it.n in gone }
            prefs(context).edit().putString(KEY_QUEUE, gson.toJson(left)).apply()
        }
    }

    /** Sends what's waiting, if anything (the player's start: reports left from before). */
    fun sendWaiting(context: Context) {
        if (waiting(context, 1).isNotEmpty()) SongPlaysWorker.schedule(context)
    }

    private fun read(context: Context): List<Kept> = runCatching {
        prefs(context).getString(KEY_QUEUE, null)?.let { gson.fromJson(it, Array<Kept>::class.java)?.toList() }
    }.getOrNull().orEmpty()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Sends the waiting play reports when there's a connection; tries again later when the server can't take them. */
class SongPlaysWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { withTimeoutOrNull(4000) { AppBootstrap.applyBaseUrl() } }
        repeat(50) {
            val batch = SongPlays.waiting(applicationContext)
            if (batch.isEmpty()) return Result.success()
            try {
                ApiClient.service.songsPlayed(SongPlaysRequest(batch.map { it.report }))
            } catch (e: HttpException) {
                // 400: these can never be taken (dropped, or they'd block the rest); else later.
                if (e.code() != 400) return Result.retry()
            } catch (e: Exception) {
                return Result.retry()
            }
            SongPlays.sent(applicationContext, batch)
        }
        return Result.retry() // still more: the rest in a moment
    }

    companion object {
        private const val WORK = "own_song_plays"

        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<SongPlaysWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            // KEEP: one waiting send takes everything waiting when it runs.
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
        }
    }
}

/**
 * Watches the music player for own songs' plays (see [SongPlays]). Listening time is real time while playing, so a
 * seek doesn't add to it; a song played again (a new queue, the next repeat, again after the end) is a new listen.
 * Runs on the player's (main) thread.
 */
internal class PlayCounter(private val context: Context, private val player: Player, private val main: Handler) : Player.Listener {
    private var songId = 0L // the own song this listen is of; 0 = not an own song
    private var listenedMs = 0L
    private var playingSince = 0L // elapsedRealtime while playing, else 0
    private var songMs = 0L // its length, once the player knows it
    private var counted = false
    private var finished = false
    private var atEnd = false // the queue played to its end: playing again is a new listen
    private val check = Runnable { tick() }

    /** After adding it to the player: what's playing already. */
    fun start() {
        begin(player.currentMediaItem)
        if (player.isPlaying) resume()
    }

    fun release() {
        player.removeListener(this)
        main.removeCallbacks(check)
    }

    private fun begin(item: MediaItem?) {
        main.removeCallbacks(check)
        songId = item?.mediaId?.takeIf { it.startsWith(OWN_ID) }?.removePrefix(OWN_ID)?.toLongOrNull() ?: 0L
        listenedMs = 0L
        playingSince = 0L
        songMs = 0L
        counted = false
        finished = false
        atEnd = false
    }

    /** 30 s, or nearly all of a shorter song. */
    private fun needMs(): Long = if (songMs > 0) minOf(30_000L, maxOf(1_000L, songMs - 1_000L)) else 30_000L

    private fun resume() {
        if (songId == 0L) return
        playingSince = SystemClock.elapsedRealtime()
        tick()
    }

    private fun pause() {
        addListened()
        playingSince = 0L
        main.removeCallbacks(check)
    }

    private fun addListened() {
        if (playingSince == 0L) return
        val now = SystemClock.elapsedRealtime()
        listenedMs += now - playingSince
        playingSince = now
    }

    /** Counts the play once it's been listened to long enough; else looks again when it could be. */
    private fun tick() {
        main.removeCallbacks(check)
        if (songId == 0L || counted) return
        player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { songMs = it }
        addListened()
        if (listenedMs >= needMs()) {
            counted = true
            SongPlays.played(context, songId)
        } else if (playingSince != 0L) {
            main.postDelayed(check, maxOf(250L, needMs() - listenedMs))
        }
    }

    /** This listen reached the end of the song. */
    private fun reachedEnd() {
        if (songId == 0L) return
        addListened()
        if (!counted && listenedMs >= needMs()) {
            counted = true
            SongPlays.played(context, songId)
        }
        if (counted && !finished) {
            finished = true
            SongPlays.finished(context, songId)
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // On to the next song by itself (or the same again on repeat): the last one reached its end.
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) reachedEnd()
        begin(mediaItem)
        if (player.isPlaying) resume()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
            if (atEnd) begin(player.currentMediaItem)
            resume()
        } else {
            pause()
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED && !atEnd) {
            reachedEnd()
            pause()
            atEnd = true
        }
    }
}
