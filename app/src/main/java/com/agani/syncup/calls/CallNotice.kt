package com.agani.syncup.calls

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.agani.syncup.R
import com.agani.syncup.pesu.TalkNotify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A Talk call's notifications. Ringing: Android's own call notification with Answer and Decline; it rings with the
 * phone's ringtone (the system plays it, so it rings on even if SyncUp is put to sleep) and opens the call screen over
 * the lock screen. It stops by itself when the ring is over. During the call: a quiet one with Hang up.
 */
object CallNotice {
    private const val RING_CHANNEL = "calls_ring"
    private const val ON_CHANNEL = "calls_on"
    private const val RING_TAG = "call-ring"
    private const val RING_ID = 4711
    const val ON_ID = 4712
    private val BUZZ = longArrayOf(0, 900, 700, 900, 1_500)
    private var player: MediaPlayer? = null

    private fun ringtone(): Uri = Settings.System.DEFAULT_RINGTONE_URI

    fun channels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val m = context.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(RING_CHANNEL, "Incoming Talk calls", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Rings when someone calls you on Talk"
            setSound(ringtone(), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(true)
            vibrationPattern = BUZZ
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        })
        m.createNotificationChannel(NotificationChannel(ON_CHANNEL, "Talk call in progress", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shown while you're on a Talk call"
        })
    }

    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun person(c: TalkCall) = Person.Builder().setName(c.name).setKey("call:" + c.peer.code).setIcon(TalkNotify.initials(c.name, if (c.name == "Talk") null else com.agani.syncup.pesu.avatarColour(c.peer.code).toInt())).setImportant(true).build()

    fun ring(context: Context, c: TalkCall, forMs: Long) {
        channels(context)
        val show = PendingIntent.getActivity(context, 4711, CallActivity.show(context, c.id), FLAGS)
        val answer = PendingIntent.getActivity(context, 4712, CallActivity.answer(context, c.id), FLAGS)
        val decline = PendingIntent.getBroadcast(context, 4713, Intent(context, CallReceiver::class.java).setAction(CallReceiver.DECLINE).putExtra(CallReceiver.ID, c.id), FLAGS)
        val n = NotificationCompat.Builder(context, RING_CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_call)
            .setContentTitle(c.name)
            .setContentText(if (c.video) "Incoming video call" else "Incoming voice call")
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(person(c), decline, answer).setIsVideo(c.video))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setTimeoutAfter(forMs)
            .setContentIntent(show)
            .setFullScreenIntent(show, true)
            .apply { if (Build.VERSION.SDK_INT < 26) { setSound(ringtone(), AudioManager.STREAM_RING); setVibrate(BUZZ) } }
            .build()
        n.flags = n.flags or NotificationCompat.FLAG_INSISTENT  // again and again, like a phone
        runCatching { context.getSystemService(NotificationManager::class.java).notify(RING_TAG, RING_ID, n) }
    }

    /** Notifications aren't allowed for SyncUp: it rings from here instead, while SyncUp is open. */
    fun ringHere(context: Context) {
        if (player != null) return
        val am = context.getSystemService(AudioManager::class.java)
        if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
                setDataSource(context, ringtone())
                isLooping = true
                setOnPreparedListener { it.start() }
                prepareAsync()
            }
        }.getOrNull()
    }

    fun stopRing(context: Context, id: String) {
        // One rings at a time; a late "it's over" about another call leaves it alone.
        val ringing = Calls.now
        if (ringing != null && ringing.ringingHere && ringing.id != id) return
        player?.let { runCatching { it.release() } }
        player = null
        runCatching { context.getSystemService(NotificationManager::class.java).cancel(RING_TAG, RING_ID) }
    }

    /** May the call screen open over the lock screen? (Android 14+: the person can turn it off.) */
    fun fullScreen(context: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    internal fun ongoing(context: Context, c: TalkCall?): android.app.Notification {
        channels(context)
        val b = NotificationCompat.Builder(context, ON_CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_call)
            .setOngoing(true).setSilent(true).setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(context, 4714, CallActivity.show(context), FLAGS))
        if (c == null) return b.setContentTitle("Talk call").build()
        val end = PendingIntent.getBroadcast(context, 4715, Intent(context, CallReceiver::class.java).setAction(CallReceiver.HANG_UP), FLAGS)
        b.setContentTitle(c.name).setContentText(if (c.up) "On a call" else if (c.answered || c.taking) "Connecting…" else "Calling…")
            .setStyle(NotificationCompat.CallStyle.forOngoingCall(person(c), end).setIsVideo(c.video))
        if (c.startedAt > 0) b.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - c.startedAt))
        return b.build()
    }
}

/** Decline and Hang up from a call's notification. */
class CallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            HANG_UP -> Calls.hangUp()
            DECLINE -> {
                val id = intent.getStringExtra(ID) ?: return
                val pending = goAsync()
                CoroutineScope(Dispatchers.Main).launch {
                    try { withTimeoutOrNull(9_000) { Calls.decline(context.applicationContext, id) } } finally { runCatching { pending.finish() } }
                }
            }
        }
    }

    companion object {
        const val DECLINE = "com.agani.syncup.action.CALL_DECLINE"
        const val HANG_UP = "com.agani.syncup.action.CALL_HANG_UP"
        const val ID = "call"
    }
}

/**
 * Keeps a call going, and its microphone working, while SyncUp is behind another app or the screen is off. Started only
 * from the call screen, when a call is made or answered; gone when the call is over.
 */
class CallService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = Calls.now
        val mic = ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val type = if (Build.VERSION.SDK_INT >= 30 && mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        val ok = runCatching { ServiceCompat.startForeground(this, CallNotice.ON_ID, CallNotice.ongoing(this, c), type) }.isSuccess
        running = ok
        if (!ok || c == null || c.over) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        private var running = false

        fun start(context: Context) {
            // The call screen is in front, so a plain start is allowed — and can't crash if the call ends at once.
            runCatching { context.startService(Intent(context, CallService::class.java)) }
        }

        fun refresh(context: Context) {
            if (running) runCatching { context.getSystemService(NotificationManager::class.java).notify(CallNotice.ON_ID, CallNotice.ongoing(context, Calls.now)) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CallService::class.java)) }
        }
    }
}
