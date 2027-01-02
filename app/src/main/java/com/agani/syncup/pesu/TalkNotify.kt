package com.agani.syncup.pesu

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.FileProvider
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.agani.syncup.MainActivity
import com.agani.syncup.R
import com.agani.syncup.data.ApiClient
import com.agani.syncup.push.SyncUpMessagingService
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Talk notifications like WhatsApp (user, 12 Dec 2026 — release 15): one conversation notification per chat or group
 * chat with its last few messages (MessagingStyle, initials pictures), **Reply** right from it and **Mark as read**, a
 * picture's preview, and a bundle ("6 messages from 3 chats") when several chats are waiting. On Android 11+ each chat
 * is a conversation (its own Priority / Default / Silent in the phone's settings). The lock screen shows only who wrote
 * and how many — never the words or the picture. No Bubbles (the user's call).
 *
 * Pushes carry no text: the phone fetches the last few messages itself, with a huge `before`, which doesn't mark them
 * read (only the newest page without `before` does). What it shows is kept here, so a reply can be added to it.
 */
object TalkNotify {
    const val ACTION_REPLY = "com.agani.syncup.action.TALK_REPLY"
    const val ACTION_READ = "com.agani.syncup.action.TALK_READ"
    const val KEY_REPLY = "talk_reply"
    private const val EXTRA_GROUP = "talk_group"
    private const val EXTRA_ID = "talk_id"

    /** The same tags as before, so ChatNotices / clearGroupNotice still take them off. */
    const val CHAT_TAG = "pesu"
    const val GROUP_TAG = "pesu-group"
    private const val SUMMARY_TAG = "pesu-summary"
    private const val BUNDLE = "syncup_talk"

    /** At most this many messages in one notification (WhatsApp shows about as many). */
    const val MAX_LINES = 7
    /** "before" for "the newest few, without marking them read" (the server only reads digits). */
    private const val BEFORE_ALL = 9_000_000_000_000_000L
    private const val PREFS = "talk_notify"

    /** One message in a notification. [image]: a picture's preview file (the newest picture only). */
    data class Line(val id: Long, val who: String, val text: String, val atMs: Long, val mine: Boolean,
                    val account: Long = 0, val image: String? = null, val failed: Boolean = false)

    /** What one chat's notification shows: [count] unread (0 after replying here), its lines. */
    data class Shown(val group: Boolean, val id: Long, val title: String, val lines: List<Line>, val count: Int,
                     val repliedHere: Boolean = false)

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun key(group: Boolean, id: Long) = (if (group) "g" else "c") + id

    private fun load(context: Context, group: Boolean, id: Long): Shown? =
        prefs(context).getString(key(group, id), null)?.let { runCatching { gson.fromJson(it, Shown::class.java) }.getOrNull() }

    private fun keep(context: Context, s: Shown) = prefs(context).edit().putString(key(s.group, s.id), gson.toJson(s)).apply()

    private fun all(context: Context): List<Shown> = prefs(context).all.values.mapNotNull { v ->
        (v as? String)?.let { runCatching { gson.fromJson(it, Shown::class.java) }.getOrNull() }
    }

    /** I replied from this chat's notification and nothing new came since: reading elsewhere leaves it (like WhatsApp). */
    fun repliedHere(context: Context, group: Boolean, id: Long): Boolean = load(context, group, id)?.repliedHere == true

    // ============================================================================================ the messages
    /** A message in one line: words, or what it is ("📷 Photo", "GIF", "📍 Location"…) with its caption. */
    fun lineText(m: PesuMessageDto): String {
        TalkLocation.parse(m.text)?.let { p -> return "📍 Location" + (if (p.caption.isNotBlank()) " · ${p.caption}" else "") }
        BatteryMessage.parse(m.text)?.let { b -> return BatteryMessage.line(BatteryMessage.text(b.level, b.charging, yours = b.yours), m.mine) + (if (b.caption.isNotBlank()) " · ${b.caption}" else "") }
        val media = m.media ?: return com.agani.syncup.calls.CallLine.line(m.text, m.mine).ifBlank { "New message" }
        val label = when {
            media.gif -> "GIF"
            media.kind == "video" -> "🎬 Video"
            media.kind == "audio" -> "🎤 Voice note"
            media.kind == "file" -> "📄 " + (media.name ?: "File")
            else -> "📷 Photo"
        }
        return if (m.text.isNotBlank()) "$label · ${m.text}" else label
    }

    /** From a page (oldest first): the unread ones from them, with mine in between — at most [MAX_LINES]. */
    private fun pick(messages: List<PesuMessageDto>, unread: Int): List<PesuMessageDto> {
        val out = ArrayList<PesuMessageDto>()
        var theirs = 0
        for (m in messages.asReversed()) {
            if (out.size >= MAX_LINES) break
            if (m.mine) { if (theirs > 0 || out.isNotEmpty()) out += m; continue }
            if (theirs >= maxOf(1, unread)) break
            out += m
            theirs++
        }
        // A reply of mine with nothing of theirs after it isn't news.
        while (out.firstOrNull()?.mine == true) out.removeAt(0)
        return out.asReversed()
    }

    /** A 1:1 chat's newest few for its notification (marks nothing read), or null if it couldn't be fetched. */
    suspend fun chatLines(context: Context, chatId: Long, unread: Int, peer: String): List<Line>? = runCatching {
        val d = Pesu.call(context) { a, k -> ApiClient.service.pesuThread(a, k, chatId, before = BEFORE_ALL, limit = MAX_LINES) }
        withPreview(context, pick(d.messages, unread).map { m -> Line(m.id, if (m.mine) "You" else peer, lineText(m), m.atMs, m.mine) }, d.messages)
    }.getOrNull()

    /** A group chat's newest few (marks nothing read); blocked people's messages are left out. */
    suspend fun groupLines(context: Context, groupId: Long, unread: Int): List<Line>? = runCatching {
        val d = groupGson.fromJson(groupGet(context, "pesu/groups/$groupId", mapOf("before" to BEFORE_ALL.toString(), "limit" to MAX_LINES.toString())),
            PesuGroupThreadResponse::class.java)
        val page = d.messages.orEmpty().filter { !it.blocked }
        withPreview(context, pick(page, unread).map { m ->
            Line(m.id, if (m.mine) "You" else m.from?.name?.takeIf { it.isNotBlank() } ?: "Someone", lineText(m), m.atMs, m.mine, m.from?.account ?: 0)
        }, page)
    }.getOrNull()

    /** The newest picture among [lines] gets its preview (a small copy, saved where the notification can read it). */
    private fun withPreview(context: Context, lines: List<Line>, page: List<PesuMessageDto>): List<Line> {
        val last = lines.lastOrNull { l -> l.mine.not() && page.firstOrNull { it.id == l.id }?.media?.let { it.kind == "image" && !it.gif } == true } ?: return lines
        val url = page.first { it.id == last.id }.media?.url ?: return lines
        val file = savePreview(context, last.id, url) ?: return lines
        return lines.map { if (it.id == last.id) it.copy(image = file.name) else it }
    }

    private fun previewDir(context: Context) = File(context.cacheDir, "talk_notify").apply { mkdirs() }

    private fun savePreview(context: Context, id: Long, url: String): File? = runCatching {
        val dir = previewDir(context)
        val now = System.currentTimeMillis()
        dir.listFiles()?.filter { now - it.lastModified() > 2 * 86_400_000L }?.forEach { it.delete() }
        val f = File(dir, "m$id.jpg")
        if (f.length() > 0) return f
        // Cloudinary makes a small copy on the fly: a preview needn't be the whole photo.
        val small = url.replace("/upload/", "/upload/w_720,c_limit,q_auto/")
        val bmp = com.agani.syncup.reminders.ReminderImages.load(small) ?: com.agani.syncup.reminders.ReminderImages.load(url) ?: return null
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        f
    }.getOrNull()

    // ============================================================================================ showing
    /** A new message in a chat (from the push): show its notification with [lines] (null: just the newest line). */
    fun showChat(context: Context, chatId: Long, title: String, lines: List<Line>, count: Int, silent: Boolean = false) =
        post(context, Shown(false, chatId, title, lines, count), silent)

    fun showGroup(context: Context, groupId: Long, title: String, lines: List<Line>, count: Int, silent: Boolean = false) =
        post(context, Shown(true, groupId, title, lines, count), silent)

    private fun ensureChannel(context: Context, mgr: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mgr.createNotificationChannel(NotificationChannel(SyncUpMessagingService.PESU_CHANNEL_ID, "Talk messages", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    private fun openIntent(context: Context, s: Shown): Intent =
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .putExtra(MainActivity.EXTRA_OPEN_TOOL, "PESU").putExtra(MainActivity.EXTRA_TOOL_ARG, (if (s.group) "group:" else "chat:") + s.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun requestCode(s: Shown, what: Int): Int = ((if (s.group) 0x5E60000 else 0x5E50000) + what * 0x10000 + (s.id % 0xFFFF)).toInt()

    private fun shortcutId(s: Shown) = "talk_" + key(s.group, s.id)

    /** Initials on a colour from the name (no picture is ever fetched for a person). */
    /** [colour]: the one this person has inside Talk, when it's known. */
    internal fun initials(name: String, colour: Int? = null): IconCompat {
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val colours = intArrayOf(0xFF2563EB.toInt(), 0xFF16A34A.toInt(), 0xFFDB2777.toInt(), 0xFFEA580C.toInt(), 0xFF7C3AED.toInt(), 0xFF4F46E5.toInt())
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour ?: colours[Math.floorMod(name.hashCode(), colours.size)] }
        c.drawCircle(size / 2f, size / 2f, size / 2f, bg)
        val letters = com.agani.syncup.ui.initials(name)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); textSize = size * 0.4f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
        }
        c.drawText(letters, size / 2f, size / 2f - (text.descent() + text.ascent()) / 2f, text)
        return IconCompat.createWithBitmap(bmp)
    }

    private fun person(name: String, key: String) = Person.Builder().setName(name).setKey(key).setIcon(initials(name)).build()

    /** Android 11+: the chat as a conversation (its own place and settings among the phone's notifications). */
    private fun pushShortcut(context: Context, s: Shown, who: Person?) = runCatching {
        val info = ShortcutInfoCompat.Builder(context, shortcutId(s))
            .setShortLabel(s.title.take(25)).setLongLabel(s.title)
            .setIcon(initials(s.title))
            .setIntent(openIntent(context, s))
            .setLongLived(true)
            .apply { if (who != null) setPerson(who) }
            .build()
        ShortcutManagerCompat.pushDynamicShortcut(context, info)
    }

    private fun post(context: Context, s: Shown, silent: Boolean) {
        val app = context.applicationContext
        val mgr = app.getSystemService(NotificationManager::class.java) ?: return
        if (s.lines.isEmpty()) return
        ensureChannel(app, mgr)
        keep(app, s)
        val me = Person.Builder().setName("You").setKey("me").build()
        val peer = if (!s.group) person(s.title, "pesu:" + key(false, s.id)) else null
        val people = HashMap<String, Person>()
        val style = NotificationCompat.MessagingStyle(me)
        if (s.group) style.setConversationTitle(s.title).setGroupConversation(true)
        for (l in s.lines) {
            val from = when {
                l.mine -> null
                peer != null -> peer
                else -> people.getOrPut(l.who + l.account) { person(l.who, "acct:${l.account}:${l.who}") }
            }
            val words = if (l.failed) "${l.text}\n⚠ Not sent — tap to open" else l.text
            val msg = NotificationCompat.MessagingStyle.Message(words, l.atMs, from)
            l.image?.let { name ->
                val f = File(previewDir(app), name)
                if (f.exists()) runCatching {
                    val uri: Uri = FileProvider.getUriForFile(app, app.packageName + ".fileprovider", f)
                    app.grantUriPermission("com.android.systemui", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    msg.setData("image/jpeg", uri)
                }
            }
            style.addMessage(msg)
        }
        val open = PendingIntent.getActivity(app, requestCode(s, 0), openIntent(app, s), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val replyIntent = Intent(app, TalkNotifyReceiver::class.java).setAction(ACTION_REPLY).putExtra(EXTRA_GROUP, s.group).putExtra(EXTRA_ID, s.id)
        // RemoteInput fills in the typed words, so this one must stay mutable (Android 12+).
        val replyFlags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        val reply = NotificationCompat.Action.Builder(R.drawable.ic_notify_talk, "Reply", PendingIntent.getBroadcast(app, requestCode(s, 1), replyIntent, replyFlags))
            .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel("Reply to ${s.title}").build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .setAllowGeneratedReplies(true)
            .build()
        val readIntent = Intent(app, TalkNotifyReceiver::class.java).setAction(ACTION_READ).putExtra(EXTRA_GROUP, s.group).putExtra(EXTRA_ID, s.id)
        val read = NotificationCompat.Action.Builder(R.drawable.ic_notify_talk, "Mark as read",
            PendingIntent.getBroadcast(app, requestCode(s, 2), readIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
        // The lock screen: who and how many only — never the words or the picture.
        val n = maxOf(s.count, 1)
        val public = NotificationCompat.Builder(app, SyncUpMessagingService.PESU_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_talk)
            .setContentTitle(s.title)
            .setContentText(if (s.count == 0) "Talk" else if (n == 1) "1 new message" else "$n new messages")
            .build()
        pushShortcut(app, s, peer)
        val b = NotificationCompat.Builder(app, SyncUpMessagingService.PESU_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_talk)
            .setStyle(style)
            .setSubText("Talk")  // not the chat with SyncUp Support
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setShortcutId(shortcutId(s))
            .setNumber(s.count)  // unread in this chat: the app icon's badge counts them
            .setSilent(silent)
            .setOnlyAlertOnce(silent)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setGroup(BUNDLE)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .addAction(reply)
        if (s.count > 0) b.addAction(read)
        runCatching { mgr.notify(if (s.group) GROUP_TAG else CHAT_TAG, s.id.toInt(), b.build()) }
        summary(app, mgr)
    }

    /** Several chats waiting: one bundle — "6 messages from 3 chats" — with the chats under it. */
    private fun summary(context: Context, mgr: NotificationManager) {
        val shown = all(context)
        if (shown.size < 2) {
            runCatching { mgr.cancel(SUMMARY_TAG, 1) }
            return
        }
        val messages = shown.sumOf { maxOf(it.count, 0) }
        val text = (if (messages > 0) "$messages message${if (messages == 1) "" else "s"} from " else "") + "${shown.size} chats"
        val inbox = NotificationCompat.InboxStyle().setSummaryText(text)
        shown.sortedByDescending { it.lines.lastOrNull()?.atMs ?: 0 }.take(6).forEach { s ->
            s.lines.lastOrNull()?.let { l -> inbox.addLine("${s.title}: ${if (s.group && !l.mine) "${l.who}: " else if (l.mine) "You: " else ""}${l.text}") }
        }
        val b = NotificationCompat.Builder(context, SyncUpMessagingService.PESU_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_talk)
            .setContentTitle("Talk")
            .setContentText(text)
            .setStyle(inbox)
            .setGroup(BUNDLE)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setSilent(true)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(context, SyncUpMessagingService.PESU_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notify_talk).setContentTitle("Talk").setContentText("${shown.size} chats").build())
            .setContentIntent(PendingIntent.getActivity(context, 0x5E4FFFF,
                Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TOOL, "PESU")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        runCatching { mgr.notify(SUMMARY_TAG, 1, b.build()) }
    }

    /** The chat's notification went (seen in the app, read elsewhere, Mark as read): forget it, the bundle follows. */
    fun forget(context: Context, group: Boolean, id: Long) {
        val app = context.applicationContext
        val had = prefs(app).contains(key(group, id))
        prefs(app).edit().remove(key(group, id)).apply()
        val mgr = app.getSystemService(NotificationManager::class.java) ?: return
        runCatching { mgr.cancel(if (group) GROUP_TAG else CHAT_TAG, id.toInt()) }
        if (had) {
            // The launcher's long-press list only keeps chats that are waiting; Android keeps the conversation itself.
            runCatching { ShortcutManagerCompat.removeDynamicShortcuts(app, listOf("talk_" + key(group, id))) }
            summary(app, mgr)
        }
    }

    // ============================================================================================ Reply · Mark as read
    internal fun handle(context: Context, intent: Intent, done: () -> Unit) {
        val app = context.applicationContext
        val group = intent.getBooleanExtra(EXTRA_GROUP, false)
        val id = intent.getLongExtra(EXTRA_ID, 0)
        if (id == 0L) return done()
        when (intent.action) {
            ACTION_REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString()?.trim().orEmpty()
                if (text.isEmpty()) return done()
                scope.launch {
                    try { reply(app, group, id, text) } finally { done() }
                }
            }
            ACTION_READ -> scope.launch {
                try { markRead(app, group, id) } finally { done() }
            }
            else -> done()
        }
    }

    private suspend fun reply(context: Context, group: Boolean, id: Long, text: String) {
        val body = JsonObject().apply { addProperty("text", text) }
        val err = withTimeoutOrNull(9_000) {
            runCatching {
                if (group) groupPost(context, "pesu/groups/$id/send", body)
                else Pesu.call(context) { a, k -> ApiClient.service.pesuSend(a, k, id, body) }
                null
            }.getOrElse { it.message ?: "Couldn't send it." }
        } ?: "Couldn't send it."
        val before = load(context, group, id)
        val title = before?.title ?: "Talk"
        val line = Line(System.currentTimeMillis(), "You", text, System.currentTimeMillis(), mine = true, failed = err != null)
        val lines = (before?.lines.orEmpty() + line).takeLast(MAX_LINES)
        // Sent: the chat is read now (sending marks it), the notification stays with "You: …" until it's swiped away.
        post(context, Shown(group, id, title, lines, count = if (err == null) 0 else before?.count ?: 0, repliedHere = err == null), silent = true)
        if (err == null) Pesu.refreshSoon(context)
    }

    private suspend fun markRead(context: Context, group: Boolean, id: Long) {
        val upto = load(context, group, id)?.lines?.filter { !it.mine }?.maxOfOrNull { it.id } ?: 0L
        // The newest page after what was shown: the server marks everything read and tells them (✓✓).
        withTimeoutOrNull(9_000) {
            runCatching {
                if (group) groupGet(context, "pesu/groups/$id", mapOf("after" to upto.toString()))
                else Pesu.call(context) { a, k -> ApiClient.service.pesuThread(a, k, id, after = upto) }
            }
        }
        forget(context, group, id)
        Pesu.refreshSoon(context)
    }
}

/** Reply / Mark as read from a Talk notification — without opening SyncUp. */
class TalkNotifyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        TalkNotify.handle(context, intent) { runCatching { pending.finish() } }
    }
}
