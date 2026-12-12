package com.agani.syncup

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.agani.syncup.push.SyncUpMessagingService

class SyncUpApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        createVerificationChannel()
        com.agani.syncup.notifications.Inbox.attach(this)
        // The player service and downloads can reach a station's files before any screen opens.
        com.agani.syncup.stationfiles.Stations.init(this)
        // Before any web page opens, so a DNS the person turned on covers it. With none on, this does nothing.
        com.agani.syncup.dns.DnsServices.init(this)
        // SyncUp Live: one WebSocket to the relay while the app is open (only once the server gives its address).
        com.agani.syncup.live.LiveRoutes.start(this)  // also My devices (remote, send to my device)
        // Debug builds only: pages can be inspected from Chrome (chrome://inspect) when testing.
        if (BuildConfig.DEBUG) android.webkit.WebView.setWebContentsDebuggingEnabled(true)

        // Load the user's auto-lock grace preference so the lock decision uses it from the start.
        AppLock.graceMs = com.agani.syncup.data.AppPrefs(this).lockGraceSeconds() * 1000L

        // Fires only when the WHOLE app goes to the background/foreground (not on internal
        // navigation). The grace period in AppLock decides whether a return actually re-locks.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                AppLock.onBackground()
                com.agani.syncup.usage.UsageTime.onBackground(this@SyncUpApp)
                com.agani.syncup.pesu.TalkBattery.onBackground()
            }

            override fun onStart(owner: LifecycleOwner) {
                AppLock.onForeground()
                // Usage time: SyncUp came on screen (counted only while signed in).
                com.agani.syncup.usage.UsageTime.onForeground(this@SyncUpApp)
                // Talk battery sharing (only while it's on): the level every minute while SyncUp is open.
                com.agani.syncup.pesu.TalkBattery.onForeground(this@SyncUpApp)
            }
        })
    }

    /** Create the high-importance Verification channel at startup so backgrounded/killed
     *  verification pushes render as a heads-up banner (a channel created only lazily in the
     *  foreground path wouldn't exist when the system renders the notification). */
    private fun createVerificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                SyncUpMessagingService.VERIFY_CHANNEL_ID,
                "Verification",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "One-time verification prompts (OTP / code / number)" }
            val mgr = getSystemService(NotificationManager::class.java)
            mgr.createNotificationChannel(channel)
            mgr.createNotificationChannel(SyncUpMessagingService.updatesChannel())
        }
    }
}
