package com.agani.syncup.p2p

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.agani.syncup.MainActivity
import com.agani.syncup.downloads.Files

/**
 * Keeps files going to or from a computer while SyncUp is in the background or the screen is off (a "connected device"
 * foreground service), with the progress and Disconnect. Runs only while connected; the phone and its Wi-Fi are kept
 * awake only while files move.
 */
class P2pService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == LEAVE) { P2p.leave(); stopSelf(); return START_NOT_STICKY }
        val s = P2p.session
        val ok = runCatching {
            ServiceCompat.startForeground(this, ID, notice(this, s), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0)
        }.isSuccess
        if (!ok || !P2p.on) stopSelf()
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "computer_share"
        private const val ID = 4210
        private const val LEAVE = "com.agani.syncup.p2p.LEAVE"
        private var running = false
        private var awake: PowerManager.WakeLock? = null
        private var wifi: WifiManager.WifiLock? = null
        private var saidAt = 0L

        /** On the main thread, whenever something about the session changed. */
        internal fun follow(context: Context, s: P2pSession) {
            val on = P2p.session === s && (s.state == P2pState.ON || s.state == P2pState.LOST)
            locks(context, on && s.busy)
            if (on && !running) {
                running = true
                // A plain start: SyncUp is in front when a connection begins (and stopping a "foreground" start too early crashes).
                // Not in front: refused, and tried again at the next news.
                if (runCatching { context.startService(Intent(context, P2pService::class.java)) }.isFailure) running = false
            } else if (!on) off(context)
            else if ( NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                val now = System.currentTimeMillis()
                if (s.busy && now - saidAt < 900) return
                saidAt = now
                runCatching { NotificationManagerCompat.from(context).notify(ID, notice(context, s)) }
            }
        }

        internal fun off(context: Context) {
            locks(context, false)
            if (!running) return
            running = false
            context.stopService(Intent(context, P2pService::class.java))
            NotificationManagerCompat.from(context).cancel(ID)
        }

        @Suppress("DEPRECATION")
        private fun locks(context: Context, want: Boolean) {
            if (want && awake == null) {
                awake = context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SyncUp:computer")
                    ?.apply { setReferenceCounted(false); runCatching { acquire(6 * 3600_000L) } }
                wifi = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
                    ?.createWifiLock(if (Build.VERSION.SDK_INT >= 34) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF, "SyncUp:computer")
                    ?.apply { setReferenceCounted(false); runCatching { acquire() } }
            } else if (!want && awake != null) {
                runCatching { awake?.release() }; runCatching { wifi?.release() }
                awake = null; wifi = null
            }
        }

        private fun notice(context: Context, s: P2pSession?): Notification {
            if (Build.VERSION.SDK_INT >= 26) context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Files to and from a phone or computer", NotificationManager.IMPORTANCE_LOW).apply { description = "While one is connected in SyncUp Share" })
            val sending = s?.outgoing?.any { it.state == P2pFileState.MOVING } == true
            val getting = s?.incoming?.any { it.state == P2pFileState.MOVING } == true
            val (done, total) = s?.let { P2pTotals.of(it) } ?: (0L to 0L)
            val rate = (s?.sendRate ?: 0) + (s?.getRate ?: 0)
            val moving = sending || getting
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(if (sending) android.R.drawable.stat_sys_upload else if (getting) android.R.drawable.stat_sys_download else android.R.drawable.stat_sys_upload_done)
                .setContentTitle((if (sending) "Sending to " else if (getting) "Getting files from " else "Connected to ") + (s?.peer?.name ?: "another device"))
                .setContentText(when {
                    s?.state == P2pState.LOST -> "Connection lost. It carries on when it's back."
                    moving -> "${Files.size(done)} of ${Files.size(total)}" + (if (rate > 1000) " · ${Files.size(rate)}/s" else "")
                    s?.incoming?.any { it.state == P2pFileState.OFFERED } == true -> "Files are waiting: tap to get them"
                    else -> (s?.incoming?.count { it.state == P2pFileState.DONE } ?: 0).let { n -> if (n == 0) "SyncUp Share" else if (n == 1) "1 file saved in Downloads" else "$n files saved in Downloads" }
                })
                .setProgress(if (moving) 100 else 0, if (total > 0) (done * 100 / total).toInt() else 0, false)
                .setOnlyAlertOnce(true).setOngoing(true).setSilent(true)
                .setContentIntent(PendingIntent.getActivity(context, 4210, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_QUICK_SHARE, true)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .addAction(0, "Disconnect", PendingIntent.getService(context, 4211, Intent(context, P2pService::class.java).setAction(LEAVE),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }
    }
}

/** How far the files that are moving (or waiting their turn) are, all together. */
internal object P2pTotals {
    fun of(s: P2pSession): Pair<Long, Long> = of((s.incoming + s.outgoing).filter { it.state == P2pFileState.MOVING || it.state == P2pFileState.WAITING })
    fun of(l: List<P2pFile>): Pair<Long, Long> = l.sumOf { it.got } to l.sumOf { it.size }
}
