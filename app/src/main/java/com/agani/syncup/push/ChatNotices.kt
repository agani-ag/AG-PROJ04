package com.agani.syncup.push

import android.app.NotificationManager
import android.content.Context

/**
 * Chat with admin and Talk notifications (user, 3 Dec 2026): the app shows them itself (data-only pushes), one per
 * chat, with how many are unread — the app icon's badge counts them. Once the message is seen in the app (the chat
 * opened, even without tapping the notification, or read on another phone) its notification goes.
 */
object ChatNotices {
    private const val PREFS = "chat_notices"
    const val CHAT_TAG = "chat"
    const val TALK_TAG = "pesu"
    /** Someone reacted to my message in a Talk chat / group chat: its own quiet notification, gone once that chat is opened. */
    const val TALK_REACT_TAG = "pesu-react"
    const val GROUP_REACT_TAG = "pesu-group-react"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Another chat-with-admin message for [key] (0: my own chat; a support agent: the person's id). How many now. */
    fun bumpChat(context: Context, key: Int): Int {
        val p = prefs(context)
        val n = p.getInt("chat_$key", 0) + 1
        p.edit().putInt("chat_$key", n).apply()
        return n
    }

    /** The chat with admin ([key] as above) was seen: its notification and count go. */
    fun clearChat(context: Context, key: Int) {
        prefs(context).edit().remove("chat_$key").apply()
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(CHAT_TAG, key) }
    }

    /** A Talk chat was seen: its notification goes. */
    fun clearTalk(context: Context, chatId: Long) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(TALK_TAG, chatId.toInt()) }
        com.agani.syncup.pesu.TalkNotify.forget(context, false, chatId)
    }

    /** The chat ([group]: a group chat) was opened: "… reacted ❤️ to your message" goes too. */
    fun clearReacted(context: Context, id: Long, group: Boolean = false) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(if (group) GROUP_REACT_TAG else TALK_REACT_TAG, id.toInt()) }
    }
}
