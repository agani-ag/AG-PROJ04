package com.agani.syncup.music

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.agani.syncup.data.ApiClient
import com.agani.syncup.data.OwnSongDto
import com.agani.syncup.data.OwnSongsResponse
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * SyncUp's own songs (Music → Online, 5 Dec 2026): the admin's MP3s, for everyone, signed in or not.
 *
 * - The list comes from SyncUp's server; the last one is kept, so songs played before still play offline.
 * - Each song plays through its link on the server, which counts a play and sends the player on to the file at
 *   Cloudinary — the file exactly as uploaded, never re-encoded. The phone sends nothing about listening.
 * - A played song is kept on the phone ([cacheDataSourceFactory], up to [KEEP_BYTES], the longest-unplayed go
 *   first), so a replay doesn't download it again. It's kept per MP3 version: when the admin replaces a song's MP3
 *   (user, 5 Dec 2026: "the offline version should update when it's online"), the new one is fetched in the
 *   background as soon as the phone is online ([OwnSongsRefreshWorker]); until it's in, the old copy still plays
 *   offline ([SplitDataSource]). Songs taken off the list leave the phone.
 * - Title, artist and lyrics come from the file's own tags; the cover is the admin's (it can change: Artwork keeps
 *   the current one for offline).
 */
object OwnSongs {
    private const val PREF_LIST = "own_songs_list"
    private const val KEEP_BYTES = 300L * 1024 * 1024

    /** The songs, newest first; [Result.failure] when the server can't be reached (then see [lastList]). */
    suspend fun load(context: Context): Result<List<Song>> = runCatching {
        val response = ApiClient.service.ownSongs()
        prefs(context).edit().putString(PREF_LIST, Gson().toJson(response)).apply()
        response.songs.mapNotNull { it.toSong() }.also { songs ->
            withContext(Dispatchers.IO) { runCatching { tidyKept(context, songs) } }
        }
    }

    /** The list as it was last loaded (empty before the first time). */
    fun lastList(context: Context): List<Song> = runCatching {
        prefs(context).getString(PREF_LIST, null)?.let { Gson().fromJson(it, OwnSongsResponse::class.java) }
            ?.songs?.mapNotNull { it.toSong() }
    }.getOrNull().orEmpty()

    private fun prefs(context: Context) = context.getSharedPreferences(MUSIC_PREFS, Context.MODE_PRIVATE)

    private fun OwnSongDto.toSong(): Song? {
        if (id <= 0 || playUrl.isBlank()) return null
        return Song(
            id = id,
            title = title.ifBlank { "Untitled" },
            artist = artist.ifBlank { LocalSongs.UNKNOWN_ARTIST },
            album = album,
            albumId = 0L,
            durationMs = durationMs,
            uri = Uri.parse(playUrl),
            addedSec = addedMs / 1000,
            online = true,
            cover = coverUrl.takeIf { it.isNotBlank() }?.let(Uri::parse),
            demo = set == "demos",
            version = version,
        )
    }

    // ------------------------------------------------------------------------------------------ the kept copies
    @Volatile private var cache: SimpleCache? = null

    /** One per process: two on the same folder would fail. Made on first use, on the player's thread. */
    @OptIn(UnstableApi::class)
    private fun cache(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(context.cacheDir, "own_songs"),
            LeastRecentlyUsedCacheEvictor(KEEP_BYTES),
            StandaloneDatabaseProvider(context.applicationContext),
        ).also { cache = it }
    }

    /** The part of a kept copy's key that names the song ("own:12" of "own:12@1796467838"). */
    private fun songOf(key: String) = key.substringBefore('@')

    @OptIn(UnstableApi::class)
    private fun isWhole(cache: SimpleCache, key: String): Boolean {
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return length > 0 && cache.isCached(key, 0, length)
    }

    /**
     * After a list from the server: copies of songs no longer listed go; a song whose MP3 was replaced drops its old
     * copy once the new one is whole — fetched now in the background when the old one was kept whole
     * ([OwnSongsRefreshWorker]); a part-played old copy just goes.
     */
    @OptIn(UnstableApi::class)
    internal fun tidyKept(context: Context, songs: List<Song>) {
        val cache = cache(context)
        val current = songs.associate { it.mediaId to it.cacheKey }
        var fetch = false
        for (key in cache.keys.toList()) {
            val wanted = current[songOf(key)]
            when {
                wanted == null -> cache.removeResource(key) // no longer listed
                key == wanted -> Unit
                // The new version is in, or the old one was only part-played: the old one goes.
                isWhole(cache, wanted) || !isWhole(cache, key) -> cache.removeResource(key)
                else -> fetch = true // the old one stays (it plays offline) until the new one is in
            }
        }
        if (fetch) OwnSongsRefreshWorker.schedule(context)
    }

    /** Fetches the new versions of replaced songs the phone kept; then their old copies go. True when all are in. */
    @OptIn(UnstableApi::class)
    internal fun fetchReplaced(context: Context): Boolean {
        val cache = cache(context)
        val songs = lastList(context)
        val kept = cache.keys.toList()
        var all = true
        for (song in songs) {
            val old = kept.filter { songOf(it) == song.mediaId && it != song.cacheKey && isWhole(cache, it) }
            if (old.isEmpty()) continue
            val ok = isWhole(cache, song.cacheKey) || runCatching {
                val source = CacheDataSource.Factory().setCache(cache)
                    .setUpstreamDataSourceFactory(DefaultDataSource.Factory(context.applicationContext))
                    .createDataSource()
                CacheWriter(source, DataSpec.Builder().setUri(song.uri).setKey(song.cacheKey).build(), null, null).cache()
            }.isSuccess
            if (ok) old.forEach(cache::removeResource) else all = false
        }
        return all
    }

    /**
     * Of [songs], the ones that play with no connection (user, 5 Dec 2026: offline, the Online tab shows only the
     * songs already on the phone, so nobody taps one that can't play): kept whole, this version or an older one.
     * A part-played song isn't one: it would stop where its copy ends.
     */
    @OptIn(UnstableApi::class)
    fun keptWhole(context: Context, songs: List<Song>): List<Song> {
        val cache = cache(context)
        val whole = cache.keys.filter { isWhole(cache, it) }.mapTo(HashSet()) { songOf(it) }
        return songs.filter { it.mediaId in whole }
    }

    /** A whole older copy of the song [key] is for (a replaced MP3 not fetched yet), or null. */
    @OptIn(UnstableApi::class)
    internal fun olderCopy(context: Context, key: String): String? {
        val cache = cache(context)
        return cache.keys.firstOrNull { it != key && songOf(it) == songOf(key) && isWhole(cache, it) }
    }

    /** The player's sources: own songs (their key starts with [OWN_ID]) through the kept copies, all else straight. */
    @OptIn(UnstableApi::class)
    fun cacheDataSourceFactory(context: Context, upstream: DataSource.Factory): DataSource.Factory {
        val app = context.applicationContext
        val kept by lazy {
            CacheDataSource.Factory()
                .setCache(cache(app))
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        }
        return DataSource.Factory {
            SplitDataSource({ kept.createDataSource() }, upstream.createDataSource()) { key -> olderCopy(app, key) }
        }
    }
}

/** Fetches the new MP3 of a song the admin replaced, for phones that kept the old one (see [OwnSongs.tidyKept]). */
class OwnSongsRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (OwnSongs.fetchReplaced(applicationContext)) Result.success() else Result.retry()
    }

    companion object {
        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<OwnSongsRefreshWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork("own_songs_refresh", ExistingWorkPolicy.KEEP, request)
        }
    }
}

/**
 * Opens each request through the kept copies when it's for an own song, else through [plain]. A replaced song that
 * can't be fetched (offline) plays its older kept copy ([older]) — for the rest of that song, so its reads stay in
 * one file.
 */
@OptIn(UnstableApi::class)
private class SplitDataSource(
    private val makeKept: () -> DataSource,
    private val plain: DataSource,
    private val older: (String) -> String?,
) : DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var kept: DataSource? = null
    private var open: DataSource? = null
    private var usingOlder: Pair<String, String>? = null // this song's key → the older copy it plays

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        plain.addTransferListener(transferListener)
        kept?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val key = dataSpec.key
        if (key == null || !key.startsWith(OWN_ID)) {
            open = plain
            return plain.open(dataSpec)
        }
        val source = kept ?: makeKept().also { k -> listeners.forEach(k::addTransferListener); kept = k }
        open = source
        usingOlder?.takeIf { it.first == key }?.let { (_, olderKey) ->
            return source.open(dataSpec.buildUpon().setKey(olderKey).build())
        }
        return try {
            source.open(dataSpec)
        } catch (e: IOException) {
            val olderKey = older(key) ?: throw e
            runCatching { source.close() }
            usingOlder = key to olderKey
            source.open(dataSpec.buildUpon().setKey(olderKey).build())
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(open).read(buffer, offset, length)

    override fun getUri(): Uri? = open?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = open?.responseHeaders ?: emptyMap()

    override fun close() {
        val source = open
        open = null
        source?.close()
    }
}
