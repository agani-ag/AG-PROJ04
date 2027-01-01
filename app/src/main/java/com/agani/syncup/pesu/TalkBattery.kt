package com.agani.syncup.pesu

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.agani.syncup.data.ApiClient
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Talk battery sharing (user, 12 Dec 2026 — release 15): ON by default, one switch in Talk settings turns it off. The
 * phone's real level and whether it's charging go to the server, which shows them to the people this person has an
 * open Talk chat with (no "who can see" choice, no fair swap — user's later decision). Here "" = off, "on" = on.
 *
 * No permission: the level comes from the system's sticky battery broadcast. While SyncUp is open it's checked every
 * minute and sent when it changed; while it's closed a WorkManager check every 30 minutes keeps it from going old, and
 * a silent push ({"type": "battery"}) asks for it when someone opens the chat and the last one is over 10 minutes old.
 */
object TalkBattery {
    private const val PREFS = "talk_battery"
    private const val WORK = "talk-battery"
    private const val OPEN_EVERY_MS = 60_000L
    /** Even unchanged, sent again after this long (so the server's "as of" stays fresh). */
    private const val RESEND_MS = 25 * 60_000L

    data class Reading(val level: Int, val charging: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** "" off, "people", "chats" — as the server last said (Pesu.me). */
    fun share(context: Context): String = prefs(context).getString("share", "").orEmpty()

    /** The phone's battery now, or null if the system didn't say. */
    fun read(context: Context): Reading? {
        val i: Intent = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        if (!i.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) return null  // a TV: no battery, though it says 100 %
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || (status == BatteryManager.BATTERY_STATUS_FULL && plugged != 0)
        return Reading((level * 100f / scale).toInt().coerceIn(0, 100), charging)
    }

    /** The server said what my sharing is (on every Pesu.me): the 30-minute check follows it, and a fresh level goes. */
    fun shareChanged(context: Context, share: String) {
        val app = context.applicationContext
        val before = share(app)
        if (before == share) return
        prefs(app).edit().putString("share", share).remove("sent_level").remove("sent_at").apply()
        val wm = runCatching { WorkManager.getInstance(app) }.getOrNull() ?: return
        if (share.isEmpty()) {
            wm.cancelUniqueWork(WORK)
            return
        }
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<TalkBatteryWorker>(30, TimeUnit.MINUTES).build())
        scope.launch { report(app, force = true) }
    }

    /** Send the level if sharing is on and it changed (or [force], or it's getting old). Never throws. */
    suspend fun report(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        if (share(app).isEmpty()) return
        val r = read(app) ?: return
        val p = prefs(app)
        val sent = p.getInt("sent_level", -1) to p.getBoolean("sent_charging", false)
        val old = System.currentTimeMillis() - p.getLong("sent_at", 0) > RESEND_MS
        if (!force && !old && sent == (r.level to r.charging)) return
        val ok = withTimeoutOrNull(9_000) {
            runCatching {
                val body = JsonObject().apply { addProperty("level", r.level); addProperty("charging", r.charging) }
                Pesu.call(app) { a, k -> ApiClient.service.pesuBattery(a, k, body) }
                true
            }.getOrDefault(false)
        } ?: false
        if (ok) p.edit().putInt("sent_level", r.level).putBoolean("sent_charging", r.charging).putLong("sent_at", System.currentTimeMillis()).apply()
    }

    /** SyncUp came on screen: check every minute while it stays there. */
    fun onForeground(context: Context) {
        val app = context.applicationContext
        loop?.cancel()
        loop = scope.launch {
            while (isActive) {
                report(app)
                delay(OPEN_EVERY_MS)
            }
        }
    }

    fun onBackground() {
        loop?.cancel()
        loop = null
    }
}

/** Every 30 minutes while battery sharing is on: the level, so the people who see it don't see an old one. */
class TalkBatteryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        TalkBattery.report(applicationContext)
        return Result.success()
    }
}
