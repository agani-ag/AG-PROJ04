package com.agani.syncup.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.agani.syncup.MainActivity
import com.agani.syncup.R
import com.agani.syncup.reminders.ReminderContract
import com.agani.syncup.reminders.ReminderImages
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Receives FCM messages and (re)registers the device token. */
class SyncUpMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        // Token rotated — every install (signed in or not) checks in with the new one.
        DeviceRegistrar.hello(applicationContext)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // Silent "sync": the to-dos changed on another phone, or trees were added from the server — fetch them, show nothing.
        // Silent "cloud": files or the Cloud access changed — the open Cloud page and the Cloud tile follow at once.
        if (message.data["type"] == "cloud") {
            com.agani.syncup.cloud.CloudEvents.received(message.data["what"])
            return
        }
        // Someone opened my Talk chat and my battery there is getting old: send it now (only while sharing is on).
        if (message.data["type"] == "battery") {
            runCatching { kotlinx.coroutines.runBlocking { com.agani.syncup.pesu.TalkBattery.report(applicationContext, force = true) } }
            return
        }
        // A call (Talk, or "support": with SyncUp Support): somebody rings, or it's over — no name in the push, the phone
        // asks who it is (calls/Calls.kt).
        if (message.data["type"] == "talk_call") {
            val id = message.data["call"] ?: return
            runCatching {
                kotlinx.coroutines.runBlocking {
                    kotlinx.coroutines.withTimeoutOrNull(9_000) {
                        com.agani.syncup.calls.Calls.onPush(applicationContext, id, message.data["state"].orEmpty(), message.data["client"].orEmpty(),
                            support = message.data["support"] == "1")
                    }
                }
            }
            return
        }
        if (message.data["type"] == "sync") {
            com.agani.syncup.sync.SyncPingWorker.enqueue(applicationContext, message.data["what"])
            return
        }
        // People: a request, an invitation, Ask to see or a to-do given to me — the push carries no names; the phone
        // fetches People and shows its own notification.
        if (message.data["type"] == "people") {
            val what = message.data["what"].orEmpty()
            val id = message.data["id"]?.toLongOrNull()
            runCatching {
                kotlinx.coroutines.runBlocking {
                    kotlinx.coroutines.withTimeoutOrNull(9_000) { com.agani.syncup.people.People.onPush(applicationContext, what, id) }
                }
            }
            return
        }
        // Pesu (anonymous chat): the push carries no text — fetch the chat, then say who wrote (not while it's on screen).
        if (message.data["type"] == "pesu") {
            // A People group's chat (Talk → Groups): {"group": id} — "Family" · "Amma: Dinner at 8", one per group.
            message.data["group"]?.toLongOrNull()?.let { groupId ->
                val notice = runCatching {
                    kotlinx.coroutines.runBlocking {
                        kotlinx.coroutines.withTimeoutOrNull(9_000) {
                            com.agani.syncup.pesu.Pesu.onGroupPush(applicationContext, groupId, message.data["what"].orEmpty(),
                                message.data["id"]?.toLongOrNull(), message.data["emoji"])
                        }
                    }
                }.getOrNull() ?: return
                com.agani.syncup.pesu.showGroupNotice(applicationContext, notice)
                return
            }
            val chatId = message.data["chat"]?.toLongOrNull() ?: return
            val notice = runCatching {
                kotlinx.coroutines.runBlocking {
                    kotlinx.coroutines.withTimeoutOrNull(9_000) {
                        com.agani.syncup.pesu.Pesu.onPush(applicationContext, chatId, message.data["what"].orEmpty(), message.data["emoji"])
                    }
                }
            }.getOrNull() ?: return
            showPesu(notice)
            return
        }
        val notif = message.notification
        var title = notif?.title ?: message.data["title"] ?: "SyncUp"
        var body = notif?.body ?: message.data["body"] ?: ""
        // Image from the notification payload or a `data.image` key. (When the app is backgrounded,
        // Android shows notification-payload images itself; this covers the foreground case.)
        val imageUrl = notif?.imageUrl?.toString() ?: message.data["image"]
        val isChat = message.data["type"] == "chat"
        if (isChat) {
            // An open chat looks for the new message at once; while a chat is on screen it needs no notification.
            com.agani.syncup.chat.ChatEvents.received()
            if (com.agani.syncup.chat.ChatEvents.showing) return
            // A call I missed isn't a "new message": "SyncUp Support" / "Missed voice call"; for a support agent "Asha ·
            // SyncUp Support", so it isn't taken for one on Talk.
            if (com.agani.syncup.calls.CallLine.parse(body) != null) {
                body = com.agani.syncup.calls.CallLine.line(body, mine = false)
                title = if (message.data["account_id"].isNullOrBlank()) "SyncUp Support" else title.removePrefix("New message from ") + " · SyncUp Support"
            }
        }
        // A partner verification prompt — tap opens the Action screen for that request.
        val actionId = if (message.data["type"] == "action") message.data["action_id"] else null
        // onMessageReceived only fires while the app is in the FOREGROUND — so open the prompt
        // instantly (bring MainActivity to front), no notification tap needed. The notification is
        // still posted as a fallback / for the tray.
        if (!actionId.isNullOrBlank()) {
            runCatching {
                startActivity(
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(MainActivity.EXTRA_ACTION_ID, actionId)
                    },
                )
            }
        }
        val logId = message.data["log_id"]
        showNotification(
            title, body, imageUrl, message.data["link_url"], message.data["link_title"], isChat, actionId,
            chatWith = message.data["account_id"],
            openIn = message.data["open_in"],
            openPartners = message.data["type"] == "partners",
            broadcast = !message.data["audience"].isNullOrBlank(),
            logId = logId,
        )
        // It's on the Notifications page now: the bell goes up (chat and codes aren't listed there).
        if (!logId.isNullOrBlank() && !isChat && actionId.isNullOrBlank()) {
            com.agani.syncup.notifications.Inbox.onPushArrived(applicationContext)
        }
    }

    private fun showNotification(
        title: String,
        body: String,
        imageUrl: String?,
        linkUrl: String?,
        linkTitle: String?,
        openChat: Boolean = false,
        actionId: String? = null,
        /** Support agents: the person whose chat the push is about (opens straight into it). */
        chatWith: String? = null,
        openIn: String? = null,
        openPartners: Boolean = false,
        broadcast: Boolean = false,
        logId: String? = null,
    ) {
        ensureChannel()
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            // Tapping it marks it read on the Notifications page.
            if (!logId.isNullOrBlank()) putExtra(MainActivity.EXTRA_LOG_ID, logId)
            when {
                // A verification prompt — tap opens the Action screen.
                !actionId.isNullOrBlank() -> putExtra(MainActivity.EXTRA_ACTION_ID, actionId)
                // A chat reply — tap opens the chat-with-admin screen.
                openChat -> {
                    putExtra(MainActivity.EXTRA_OPEN_CHAT, true)
                    chatWith?.toLongOrNull()?.let { putExtra(MainActivity.EXTRA_CHAT_WITH, it) }
                }
                // A partner added this user — tap opens the Partners page.
                openPartners -> putExtra(MainActivity.EXTRA_OPEN_PARTNERS, true)
                // Otherwise tap opens this URL in the in-app WebView (campaign / form / any page).
                !linkUrl.isNullOrBlank() -> {
                    putExtra(ReminderContract.EXTRA_LINK_URL, linkUrl)
                    putExtra(ReminderContract.EXTRA_LINK_TITLE, linkTitle ?: "")
                    // Broadcast links open in a Normal tab; account pushes open in Work; a channel list opens Channels.
                    if (openIn == "normal" || openIn == "channels") putExtra(MainActivity.EXTRA_OPEN_IN, openIn)
                }
            }
        }
        val pending = PendingIntent.getActivity(
            this, System.currentTimeMillis().toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // onMessageReceived runs off the main thread, so downloading here is safe.
        val image = if (!imageUrl.isNullOrBlank()) ReminderImages.load(imageUrl) else null
        // Verification prompts go on the high-importance Verification channel (heads-up).
        val channel = when {
            !actionId.isNullOrBlank() -> VERIFY_CHANNEL_ID
            broadcast -> UPDATES_CHANNEL_ID
            else -> CHANNEL_ID
        }
        val builder = NotificationCompat.Builder(this, channel)
            // Own icon per kind: chat with admin = headset, everything else from SyncUp = the sync mark.
            .setSmallIcon(if (openChat) R.drawable.ic_notify_admin_chat else R.drawable.ic_sync)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            // Image shows in the notification shade when unlocked; hidden on the lock screen.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(pending)
        if (image != null) {
            builder.setLargeIcon(image)
                .setStyle(
                    NotificationCompat.BigPictureStyle().bigPicture(image).bigLargeIcon(null as android.graphics.Bitmap?),
                )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }
        val nm = getSystemService(NotificationManager::class.java)
        // Chat with admin: one notification per chat, with how many are waiting (the app icon's badge); it goes
        // once the chat is seen in the app (ChatNotices), even if the notification isn't tapped.
        if (openChat) {
            val key = chatWith?.toIntOrNull() ?: 0
            builder.setNumber(ChatNotices.bumpChat(this, key)).setCategory(NotificationCompat.CATEGORY_MESSAGE)
            nm.notify(ChatNotices.CHAT_TAG, key, builder.build())
            return
        }
        // A push the Notifications page lists goes under its log's tag — the same one the system uses
        // when it shows the push itself — so reading it in the app takes it off the panel.
        if (!logId.isNullOrBlank() && !openChat && actionId.isNullOrBlank()) {
            nm.notify(com.agani.syncup.notifications.PushTray.tag(logId), 0, builder.build())
        } else {
            nm.notify(System.currentTimeMillis().toInt(), builder.build())
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "SyncUp Notifications", NotificationManager.IMPORTANCE_HIGH),
            )
            // Also ensure the Verification + Updates channels (normally created at app startup).
            mgr.createNotificationChannel(
                NotificationChannel(VERIFY_CHANNEL_ID, "Verification", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "One-time verification prompts (OTP / code / number)" },
            )
            mgr.createNotificationChannel(updatesChannel())
        }
    }


    /** One notification per Pesu chat (a newer message replaces it). Tap: Tools → Pesu → that chat. */
    private fun showPesu(n: com.agani.syncup.pesu.PesuNotice) {
        // A message: a conversation with Reply and Mark as read (pesu/TalkNotify.kt).
        if (!n.reaction && !n.lines.isNullOrEmpty()) return com.agani.syncup.pesu.TalkNotify.showChat(this, n.chatId, n.title, n.lines, n.count)
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mgr.createNotificationChannel(NotificationChannel(PESU_CHANNEL_ID, "Talk messages", NotificationManager.IMPORTANCE_HIGH))
        }
        val open = PendingIntent.getActivity(
            this, (0x5E50000 + (n.chatId % 0xFFFF)).toInt(),
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_TOOL, "PESU").putExtra(MainActivity.EXTRA_TOOL_ARG, "chat:${n.chatId}")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val shown = NotificationCompat.Builder(this, PESU_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_talk)
            .setContentTitle(n.title)
            .setContentText(n.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setNumber(if (n.reaction) 0 else n.count)  // unread in this chat: the app icon's badge counts them
            .setSilent(n.reaction)  // "reacted ❤️ to your message" is quiet
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        // One per chat; it goes once the chat is seen in the app (ChatNotices.clearTalk / clearReacted).
        runCatching { mgr.notify(if (n.reaction) ChatNotices.TALK_REACT_TAG else ChatNotices.TALK_TAG, n.chatId.toInt(), shown) }
    }

    companion object {
        const val PESU_CHANNEL_ID = "pesu"
        private const val CHANNEL_ID = "syncup_push"

        /** High-importance channel for verification prompts (heads-up). Also created in SyncUpApp. */
        const val VERIFY_CHANNEL_ID = "syncup_verify"

        /** News and announcements broadcast to every install (the backend routes topic sends here). */
        const val UPDATES_CHANNEL_ID = "syncup_updates"

        @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
        fun updatesChannel() =
            NotificationChannel(UPDATES_CHANNEL_ID, "SyncUp updates", NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = "News and announcements from SyncUp" }
    }
}
