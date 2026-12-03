package com.agani.syncup.sync

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.agani.syncup.data.ApiClient
import com.agani.syncup.data.BrowserSyncRequest
import com.agani.syncup.data.SyncChange
import com.agani.syncup.data.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Sync for one app feature (Calendar, Shopping) through the same account sync as the browser, but
 * with its own item kinds and its own cursor — so it can run on its own: from a silent "sync" push
 * in the background, or when the feature changes something.
 *
 * It follows Settings → Sync: the "Sync on this phone" switch and the feature's own switch there.
 * The latest change wins (each item carries the time it was changed); deletions are tombstones.
 */
abstract class ItemSync(private val name: String, val type: SyncType, val kinds: List<String>) {
    protected lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var pending: Job? = null

    var syncing by mutableStateOf(false)
        private set
    var lastSyncMs by mutableLongStateOf(0L)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set

    /** Changes waiting to go up — at most [limit]. */
    protected abstract suspend fun pending(limit: Int): List<SyncChange>

    /** [sent] reached the server (each one is done unless it changed again meanwhile). */
    protected abstract suspend fun uploaded(sent: List<SyncChange>)

    /** The server's changes for this feature's kinds. Apply each one only when it's newer. */
    protected abstract suspend fun applyRemote(changes: List<SyncChange>)

    /**
     * An account signed in that isn't the last one this feature synced with. [previous] is null on
     * the first sign-in ever; else the previous person's synced items should leave this phone.
     */
    protected abstract suspend fun accountChanged(previous: String?, current: String)

    /** Everything here goes up again (sync switched back on). */
    protected abstract suspend fun markAllDirty()

    // ------------------------------------------------------------------ People: shared lists ("spaces")
    /**
     * This feature's kind of shared list ("tasklist", "shoplist", "cycle"), or null when it has none. Lists I share
     * come back like my own items (same keys); lists others share with me come with their space's id, kept here
     * under "s<id>:<key>" ([com.agani.syncup.people.Spaces]) so they never clash with mine.
     */
    open val spaceKind: String? = null

    /** Items of a list someone else shares with me. By default stored like mine, with "s<id>:" keys. */
    protected open suspend fun applyForeign(spaceId: Long, changes: List<SyncChange>) =
        applyRemote(changes.map { com.agani.syncup.people.Spaces.toLocal(spaceId, it) })

    /** A list someone shared with me isn't shared any more (or my role in it changed): its items leave this phone
     *  — just removed, nothing goes up. */
    protected open suspend fun dropForeign(spaceId: Long) {}

    fun attach(context: Context) {
        if (::prefs.isInitialized) return
        app = context.applicationContext
        prefs = app.getSharedPreferences("item_sync_$name", Context.MODE_PRIVATE)
        lastSyncMs = prefs.getLong("last_sync_ms", 0L)
        all.add(this)
    }

    /** Signed in now, as this account (set at sign-in, cleared at sign-out). */
    val signedIn: Boolean get() = ::prefs.isInitialized && prefs.getString("active", null) != null

    /** Signed in with sync on for this feature: changes here will reach the other phones. */
    val active: Boolean
        get() = signedIn && TokenStore(app).token() != null && BrowserSync.switchOn(app, type)

    suspend fun onSignedIn(accountId: String) = withContext(Dispatchers.IO) {
        val last = prefs.getString("account", null)
        if (last != accountId) {
            accountChanged(last, accountId)
            forgetSpaces()
            prefs.edit().putString("account", accountId).putString("cursor", "").apply()
        }
        prefs.edit().putString("active", accountId).apply()
    }

    fun onSignedOut() {
        if (!::prefs.isInitialized) return
        pending?.cancel()
        prefs.edit().remove("active").apply()
    }

    /** Sync soon — several changes in a row share one upload. */
    fun requestSync(delayMs: Long = 8_000) {
        if (!active) return
        if (delayMs > 0 && pending?.isActive == true) return
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            syncBlocking()
        }
    }

    fun syncNow() {
        if (!active) return
        scope.launch { syncBlocking() }
    }

    /** One full round (also used by the background ping). True when it reached the server. */
    suspend fun syncBlocking(token: String? = null): Boolean = withContext(Dispatchers.IO) {
        if (token == null && !active) return@withContext false
        val t = token ?: TokenStore(app).token() ?: return@withContext false
        if (!mutex.tryLock()) return@withContext false
        syncing = true
        try {
            runSync("Bearer $t")
            lastError = null
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: java.io.IOException) {
            lastError = "Waiting for a connection"
            false
        } catch (e: Exception) {
            lastError = "Couldn't sync. Will try again."
            false
        } finally {
            syncing = false
            mutex.unlock()
        }
    }

    /** The feature's switch came back on (or sync as a whole): send everything, fetch everything. */
    fun resync() {
        if (!::prefs.isInitialized) return
        scope.launch {
            markAllDirty()
            prefs.edit().putString("cursor", "").apply()
            syncBlocking()
        }
    }

    /** The account's synced copy was erased: start over next time. */
    fun forgetCursor() {
        if (::prefs.isInitialized) prefs.edit().putString("cursor", "").putString("space_cursors", "{}").apply()
    }

    /** Another account: lists others shared with the last one leave this phone. */
    private suspend fun forgetSpaces() {
        val known = runCatching { org.json.JSONObject(prefs.getString("space_roles", "{}").orEmpty()) }.getOrDefault(org.json.JSONObject())
        for (id in known.keys()) if (known.optString(id) != "owner") id.toLongOrNull()?.let { dropForeign(it) }
        prefs.edit().putString("space_cursors", "{}").putString("space_roles", "{}").apply()
    }

    private suspend fun runSync(auth: String) {
        val deviceId = TokenStore(app).deviceId()
        var rounds = 0
        while (rounds++ < 10) {
            val changes = pending(BATCH)
            val cursors = if (spaceKind != null) spaceCursors() else null
            val resp = ApiClient.service.browserSync(
                auth,
                BrowserSyncRequest(
                    deviceId, prefs.getString("cursor", "").orEmpty(),
                    changes.map { com.agani.syncup.people.Spaces.toServer(it) }, tabs = null, kinds = kinds, spaces = cursors,
                ),
            )
            uploaded(changes)
            if (changes.isNotEmpty()) syncedWhat(type)?.let { com.agani.syncup.live.LiveRoutes.synced(it) }
            applyRemote(resp.changes.orEmpty().filter { it.kind in kinds })
            prefs.edit().putString("cursor", resp.cursor.orEmpty()).apply()
            val again = if (spaceKind != null) applySpaces(resp.spaces) else false
            lastSyncMs = System.currentTimeMillis()
            prefs.edit().putLong("last_sync_ms", lastSyncMs).apply()
            if (changes.size < BATCH && !again) break
        }
    }

    private fun spaceCursors(): Map<String, String> {
        val o = runCatching { org.json.JSONObject(prefs.getString("space_cursors", "{}").orEmpty()) }.getOrDefault(org.json.JSONObject())
        return o.keys().asSequence().associateWith { o.optString(it) }
    }

    /**
     * The shared lists in a sync answer: mine apply like my own items, others' under their "s<id>:" keys. A list
     * that's gone (or whose role for me changed) leaves this phone. True = fetch again (a role changed: start over).
     */
    private suspend fun applySpaces(spaces: List<com.agani.syncup.data.SpaceSyncDto>?): Boolean {
        if (spaces == null) return false
        val mine = spaces.filter { it.kind == spaceKind }
        val cursors = org.json.JSONObject(spaceCursors())
        val known = runCatching { org.json.JSONObject(prefs.getString("space_roles", "{}").orEmpty()) }.getOrDefault(org.json.JSONObject())
        val me = prefs.getString("active", null)?.toLongOrNull()
        var again = false
        for (s in mine) {
            val id = s.id.toString()
            val was = known.optString(id).takeIf { it.isNotEmpty() }
            if (!s.mine && was != null && was != s.role) {
                dropForeign(s.id)
                cursors.remove(id)
                known.put(id, s.role)
                again = true
                continue
            }
            val changes = s.changes.orEmpty().filter { it.kind in kinds }
            com.agani.syncup.people.Spaces.rememberBy(s.id, s.mine, changes, me)
            if (s.mine) applyRemote(changes) else applyForeign(s.id, changes)
            s.cursor?.let { cursors.put(id, it) }
            known.put(id, s.role)
        }
        val seen = mine.map { it.id.toString() }.toSet()
        for (id in known.keys().asSequence().toList()) {
            if (id in seen) continue
            if (known.optString(id) != "owner") id.toLongOrNull()?.let { dropForeign(it) }
            known.remove(id)
            cursors.remove(id)
        }
        prefs.edit().putString("space_cursors", cursors.toString()).putString("space_roles", known.toString()).apply()
        com.agani.syncup.people.Spaces.fromSync(spaceKind.orEmpty(), mine)
        return again
    }

    companion object {
        private const val BATCH = 500
        private val all = mutableListOf<ItemSync>()

        fun forType(type: SyncType): ItemSync? = all.firstOrNull { it.type == type }

        suspend fun signedInAll(accountId: String) = all.forEach { it.onSignedIn(accountId) }

        fun signedOutAll() = all.forEach { it.onSignedOut() }

        fun syncAllNow() = all.forEach { it.syncNow() }

        /** Just before sign-out revokes [token]: send what's waiting. */
        suspend fun finalFlushAll(token: String) = all.forEach { runCatching { it.syncBlocking(token) } }

        fun forgetAllCursors() = all.forEach { it.forgetCursor() }

        fun resyncAll() = all.forEach { if (it.active) it.resync() }
    }
}

/**
 * A silent "sync" push arrived (another phone changed the user's to-dos). Fetch them in the
 * background — even with SyncUp closed — so this phone's reminders follow.
 */
class SyncPingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        // "wellbeing": Water, Habits, Sleep or Mood changed on another phone — reminders follow.
        if (inputData.getString(KEY_WHAT) == "wellbeing") {
            com.agani.syncup.wellbeing.Wellbeing.init(ctx)
            val syncs = listOf(SyncType.WATER, SyncType.HABITS, SyncType.SLEEP, SyncType.MOOD, SyncType.STEPS, SyncType.CYCLE).mapNotNull { ItemSync.forType(it) }
            val ok = syncs.map { !it.active || it.syncBlocking() }.all { it }
            com.agani.syncup.wellbeing.Wellbeing.rescheduleAll(ctx)
            return if (ok) Result.success() else Result.retry()
        }
        // "shopping": a shopping list changed on another phone.
        if (inputData.getString(KEY_WHAT) == "shopping") {
            com.agani.syncup.shopping.ShoppingStore.init(ctx)
            val ok = com.agani.syncup.shopping.ShoppingSync.syncBlocking()
            return if (ok || !com.agani.syncup.shopping.ShoppingSync.active) Result.success() else Result.retry()
        }
        com.agani.syncup.calendar.CalendarStore.init(ctx)
        val ok = com.agani.syncup.calendar.CalendarSync.syncBlocking()
        com.agani.syncup.calendar.CalendarReminders.reschedule(ctx)
        return if (ok || !com.agani.syncup.calendar.CalendarSync.active) Result.success() else Result.retry()
    }

    companion object {
        private const val KEY_WHAT = "what"

        /** [what]: "calendar" (the default), "wellbeing" or "shopping" — the push's "what". */
        fun enqueue(context: Context, what: String? = null) {
            val kind = what?.takeIf { it == "wellbeing" || it == "shopping" } ?: "calendar"
            WorkManager.getInstance(context).enqueueUniqueWork(
                if (kind == "calendar") "sync_ping" else "sync_ping_$kind", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncPingWorker>()
                    .setInputData(androidx.work.workDataOf(KEY_WHAT to kind))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
        }
    }
}

/** What my other devices fetch when [type] changed here (SyncPingWorker's "what"); null = nothing to say. */
internal fun syncedWhat(type: SyncType): String? = when (type) {
    SyncType.CALENDAR -> "calendar"
    SyncType.SHOPPING -> "shopping"
    in SyncType.WELLBEING -> "wellbeing"
    else -> null
}
