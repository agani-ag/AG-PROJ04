package com.agani.syncup.pesu

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Gif
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.agani.syncup.MainActivity
import com.agani.syncup.R
import com.agani.syncup.browser.ui.BarIcon
import com.agani.syncup.browser.ui.EmptyState
import com.agani.syncup.chat.PictureViewer
import com.agani.syncup.cloud.CloudException
import com.agani.syncup.data.ApiClient
import com.agani.syncup.music.ToolTint
import com.agani.syncup.ui.ChatBubble
import com.agani.syncup.ui.ChatComposer
import com.agani.syncup.ui.ChatDateChip
import com.agani.syncup.ui.ChatTopBar
import com.agani.syncup.ui.ComposerButton
import com.agani.syncup.ui.SendState
import com.agani.syncup.ui.TypingBubble
import com.agani.syncup.ui.chatDay
import com.agani.syncup.ui.chatSameDay
import com.agani.syncup.ui.chatTime
import com.agani.syncup.ui.rememberInFront
import com.agani.syncup.ui.sameRun
import com.agani.syncup.ui.stillBefore
import com.agani.syncup.video.VideoPlayerActivity
import com.google.gson.JsonObject
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

// ============================================================================================== the server
internal val groupGson = com.google.gson.Gson()

/** Talk → Groups need the sign-in (People groups are accounts'); errors in the server's words. */
internal suspend fun groupGet(context: Context, url: String, query: Map<String, String> = emptyMap()): JsonObject =
    Pesu.call(context) { a, _ -> ApiClient.service.getJson(a ?: throw PesuException("Sign in to use group chats."), url, query) }

internal suspend fun groupPost(context: Context, url: String, body: JsonObject = JsonObject()): JsonObject =
    Pesu.call(context) { a, _ -> ApiClient.service.postJson(a ?: throw PesuException("Sign in to use group chats."), url, body) }

// ============================================================================================== notifications
private const val GROUP_TAG = "pesu-group"

/** A group chat's notification: "Family" · "Amma: Dinner at 8", one per group (opens that chat). */
fun showGroupNotice(context: Context, n: PesuNotice) {
    if (!n.reaction && !n.lines.isNullOrEmpty()) return TalkNotify.showGroup(context, n.chatId, n.title, n.lines, n.count)
    val mgr = context.getSystemService(NotificationManager::class.java) ?: return
    val channel = com.agani.syncup.push.SyncUpMessagingService.PESU_CHANNEL_ID
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        mgr.createNotificationChannel(NotificationChannel(channel, "Talk messages", NotificationManager.IMPORTANCE_HIGH))
    }
    val open = PendingIntent.getActivity(
        context, (0x5E60000 + (n.chatId % 0xFFFF)).toInt(),
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_TOOL, "PESU").putExtra(MainActivity.EXTRA_TOOL_ARG, "group:${n.chatId}")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val shown = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_notify_talk)
        .setContentTitle(n.title)
        .setContentText(n.text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(n.text))
        .setCategory(NotificationCompat.CATEGORY_MESSAGE)
        .setNumber(if (n.reaction) 0 else n.count)
        .setSilent(n.reaction)  // a reaction is quiet
        .setAutoCancel(true)
        .setContentIntent(open)
        .build()
    runCatching { mgr.notify(if (n.reaction) com.agani.syncup.push.ChatNotices.GROUP_REACT_TAG else GROUP_TAG, n.chatId.toInt(), shown) }
}

/** The group chat was seen (here, or read on another phone): its notification goes. */
fun clearGroupNotice(context: Context, groupId: Long) {
    runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(GROUP_TAG, groupId.toInt()) }
    TalkNotify.forget(context, true, groupId)
}

// ============================================================================================== a group chat's state
/**
 * One People group's Talk chat on screen (user, 3 Dec 2026): its messages (newest page first, older on scrolling up),
 * its members with their read marks ("Seen by N"), sending text, photos, videos, voice notes and files, edit and
 * delete. The server sends new messages over SyncUp Live (room "pg:<id>") — their "mine" is worked out from [me].
 */
class PesuGroupThread(private val context: Context, val groupId: Long, start: PesuGroupDto? = null) {
    val messages = mutableStateListOf<PesuMessageDto>()
    val pending = mutableStateListOf<PesuThread.Pending>()
    private val rowKeys = HashMap<Long, String>()
    private var nextKey = 1L
    /** The newest id fetched from the server (live messages don't move it, so none in between is missed). */
    private var fetchedUpto = 0L
    private var blockedCodes: Set<String> = emptySet()

    fun rowKey(m: PesuMessageDto): String = rowKeys[m.id] ?: "m${m.id}"
    var group by mutableStateOf(start)
        private set
    var members by mutableStateOf<List<PesuGroupMemberDto>>(emptyList())
        private set
    /** My account id (from the server). */
    var me by mutableLongStateOf(0L)
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loadingOlder by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var uploading by mutableStateOf<Float?>(null)
        private set
    var uploadWhat by mutableStateOf("")
        private set
    /** Goes up when the chat must be fetched again from the start (someone left: their messages went). */
    var reloads by mutableIntStateOf(0)
        private set

    /** Members on Talk other than me. */
    val othersOnTalk: Int get() = members.count { it.onTalk && !it.me }

    /** How many of the others have read up to [id] ("Seen by N"). */
    fun seenBy(id: Long): Int = members.count { it.onTalk && !it.me && it.read >= id }

    /** Mine (from [me], also for a live copy) and folded when it's from someone I blocked. */
    private fun fix(m: PesuMessageDto): PesuMessageDto {
        val mine = if (me != 0L) m.from?.account == me else m.mine
        // A live copy's quote was worked out for its sender: whose it is, for me.
        val quote = m.reply?.let { q -> if (q.gone == null && myCode.isNotEmpty()) q.copy(mine = q.code == myCode) else q }
        return m.copy(mine = mine, reply = quote, blocked = !mine && (m.blocked || (m.from?.code.orEmpty().let { it.isNotEmpty() && it in blockedCodes })))
    }

    /** My Talk ID in this group (reactions list Talk IDs). */
    val myCode: String get() = members.firstOrNull { it.me }?.code ?: Pesu.me?.code.orEmpty()

    /** Jumped to an old message (a quote, a search result): the page from it to the newest replaced what was here. */
    suspend fun jumpTo(id: Long): Boolean {
        if (messages.any { it.id == id }) return true
        return runCatching {
            groupGson.fromJson(groupGet(context, "pesu/groups/$groupId", mapOf("from_id" to id.toString())), PesuGroupThreadResponse::class.java)
        }.map { d ->
            messages.clear()
            add(d.messages.orEmpty())
            d.messages.orEmpty().maxOfOrNull { it.id }?.let { fetchedUpto = maxOf(fetchedUpto, it) }
            hasMore = d.hasMore
            messages.any { it.id == id }
        }.getOrDefault(false)
    }

    /** Search inside this group chat: the matching messages' ids, newest first. */
    suspend fun search(q: String): Result<List<Long>> = runCatching {
        groupGet(context, "pesu/groups/$groupId/search", mapOf("q" to q.trim())).getAsJsonArray("ids")?.map { it.asLong }.orEmpty()
    }

    /** My reaction: [emoji] (the same again takes it away). Shown at once; an error to show, or null. */
    suspend fun react(m: PesuMessageDto, emoji: String): String? {
        val before = m.reactions.orEmpty()
        onReacted(m.id, withMyReaction(before, myCode, emoji))
        return runCatching {
            onReacted(m.id, reactionsOf(groupPost(context, "pesu/groups/$groupId/messages/${m.id}/react", JsonObject().apply { addProperty("emoji", emoji) })))
            null
        }.getOrElse { e ->
            onReacted(m.id, before)
            e.message ?: "Couldn't react."
        }
    }

    fun onReacted(id: Long, reactions: List<PesuReactionDto>) {
        val i = messages.indexOfFirst { it.id == id }
        if (i >= 0) messages[i] = messages[i].copy(reactions = reactions)
    }

    private fun add(list: List<PesuMessageDto>) {
        val have = messages.mapTo(HashSet()) { it.id }
        val fresh = list.filter { it.id !in have }.map(::fix)
        if (fresh.isEmpty()) return
        // Mine, now on the server: it takes the place of its "sending" row.
        for (m in fresh) if (m.mine && m.media == null) {
            pending.firstOrNull { !it.failed && it.text == m.text.trim() }?.let { p ->
                rowKeys[m.id] = "p${p.key}"
                pending.remove(p)
            }
        }
        val typer = Pesu.groupTyping[groupId]?.account
        if (typer != null && fresh.any { it.from?.account == typer }) Pesu.groupTyping.remove(groupId)
        messages.addAll(fresh)
        messages.sortBy { it.id }
    }

    /** Keep a read mark that came live if the fetch is older. */
    private fun mergeReads(fresh: List<PesuGroupMemberDto>): List<PesuGroupMemberDto> = fresh.map { n ->
        val old = members.firstOrNull { it.account == n.account }
        if (old != null && old.read > n.read) n.copy(read = old.read) else n
    }

    suspend fun refresh() {
        runCatching {
            val q = if (fetchedUpto > 0) mapOf("after" to fetchedUpto.toString()) else emptyMap()
            groupGson.fromJson(groupGet(context, "pesu/groups/$groupId", q), PesuGroupThreadResponse::class.java)
        }.onSuccess { d ->
            if (d.me != 0L) me = d.me
            val blocked = d.blockedCodes.orEmpty().toSet()
            if (blocked != blockedCodes) {
                blockedCodes = blocked
                for (i in messages.indices) messages[i] = fix(messages[i])
            }
            d.group?.let { group = it }
            d.members?.let { members = mergeReads(it) }
            if (!loaded) hasMore = d.hasMore
            add(d.messages.orEmpty())
            d.messages.orEmpty().maxOfOrNull { it.id }?.let { fetchedUpto = maxOf(fetchedUpto, it) }
            loaded = true
            error = null
        }.onFailure { error = it.message }
    }

    /** From the start again (someone left; their messages were deleted). */
    suspend fun reload() {
        messages.clear()
        rowKeys.clear()
        fetchedUpto = 0
        loaded = false
        refresh()
    }

    fun reloadSoon() { reloads++ }

    /** The server's live message (theirs, or mine from another phone) — or a changed one. */
    fun onLive(msg: PesuMessageDto) {
        if (!loaded) return
        val i = messages.indexOfFirst { it.id == msg.id }
        if (i >= 0) messages[i] = fix(msg) else add(listOf(msg))
    }

    fun onDeleted(id: Long) {
        messages.removeAll { it.id == id }
    }

    /** [account] read up to [upto]: "Seen by N" at once. */
    fun onSeen(account: Long, upto: Long) {
        members = members.map { if (it.account == account && upto > it.read) it.copy(read = upto) else it }
    }

    suspend fun loadOlder() {
        if (loadingOlder || !hasMore) return
        val first = messages.firstOrNull()?.id ?: return
        loadingOlder = true
        runCatching { groupGson.fromJson(groupGet(context, "pesu/groups/$groupId", mapOf("before" to first.toString())), PesuGroupThreadResponse::class.java) }
            .onSuccess { d ->
                add(d.messages.orEmpty())
                if (fetchedUpto == 0L) d.messages.orEmpty().maxOfOrNull { it.id }?.let { fetchedUpto = it }
                hasMore = d.hasMore
            }
        loadingOlder = false
    }

    /** Change my message's words. An error to show, or null. */
    suspend fun edit(m: PesuMessageDto, text: String): String? = runCatching {
        val r = groupPost(context, "pesu/groups/$groupId/messages/${m.id}/edit", JsonObject().apply { addProperty("text", text.trim()) })
        r.getAsJsonObject("message")?.let { onLive(groupGson.fromJson(it, PesuMessageDto::class.java)) }
        null
    }.getOrElse { it.message ?: "Couldn't change it." }

    /** Delete a message for everyone (mine — or anyone's, as the group's Owner). */
    suspend fun delete(m: PesuMessageDto): String? = runCatching {
        groupPost(context, "pesu/groups/$groupId/messages/${m.id}/delete")
        onDeleted(m.id)
        null
    }.getOrElse { it.message ?: "Couldn't delete it." }

    private suspend fun post(body: JsonObject): String? = runCatching {
        val r = groupPost(context, "pesu/groups/$groupId/send", body)
        r.getAsJsonObject("message")?.let { add(listOf(groupGson.fromJson(it, PesuMessageDto::class.java))) }
        null
    }.getOrElse { it.message ?: "Couldn't send it." }

    /** My message, shown at once (a clock until the server has it); then [deliver] it. */
    fun queue(text: String, replyTo: PesuMessageDto? = null): PesuThread.Pending =
        PesuThread.Pending(nextKey++, text.trim(), System.currentTimeMillis(), replyTo = replyTo).also { pending += it }

    suspend fun deliver(p: PesuThread.Pending): String? {
        Pesu.groupTypedAgain(groupId)
        val err = post(JsonObject().apply { addProperty("text", p.text); p.replyTo?.let { addProperty("reply_to", it.id) } })
        val i = pending.indexOfFirst { it.key == p.key }
        if (i >= 0) { if (err != null) pending[i] = p.copy(failed = true) else pending.removeAt(i) }
        return err
    }

    suspend fun retry(p: PesuThread.Pending): String? {
        val i = pending.indexOfFirst { it.key == p.key }
        if (i < 0) return null
        val again = p.copy(failed = false, atMs = System.currentTimeMillis())
        pending[i] = again
        return deliver(again)
    }

    /** A photo, video, audio file, file or voice note ([file]), uploaded then sent with [caption]. */
    suspend fun sendMedia(kind: String, uri: Uri?, file: File?, caption: String, replyTo: PesuMessageDto? = null, gif: Boolean = false): String? {
        uploadWhat = if (gif) "GIF" else uploadWord(kind)
        uploading = 0f
        try {
            val body = uploadTalkMedia(context, kind, uri, file, caption, gif) { uploading = it }
            replyTo?.let { body.addProperty("reply_to", it.id) }
            return post(body)
        } catch (e: PesuException) {
            return e.message
        } catch (e: CloudException) {
            return e.message ?: "Couldn't send it."
        } catch (e: Exception) {
            return "Couldn't send it. Please try again."
        } finally {
            uploading = null
            file?.delete()
        }
    }

    /** Report this chat to the admin ([messageId]: the message it's about, or null), and maybe block its sender. */
    suspend fun report(messageId: Long?, reason: String, note: String, block: Boolean): String? = runCatching {
        groupPost(context, "pesu/groups/$groupId/report", JsonObject().apply {
            messageId?.let { addProperty("message", it) }
            addProperty("reason", reason); addProperty("note", note.trim()); addProperty("block", block)
        })
        null
    }.getOrElse { it.message ?: "Couldn't send the report." }

    /** No notifications from this chat ([on]); nobody leaves a chat while staying in the group. */
    suspend fun mute(on: Boolean): String? = runCatching {
        groupPost(context, "pesu/groups/$groupId/mute", JsonObject().apply { addProperty("on", on) })
        group = group?.copy(muted = on)
        null
    }.getOrElse { it.message ?: "Couldn't change it." }
}

// ============================================================================================== looks
/** A People group's icon (People → New group: home, ball, plane, brief, heart, star, people, school, music, food). */
internal fun groupIcon(name: String?): ImageVector = when (name) {
    "ball" -> Icons.Rounded.SportsSoccer
    "plane" -> Icons.Rounded.Flight
    "brief" -> Icons.Rounded.Work
    "heart" -> Icons.Rounded.Favorite
    "star" -> Icons.Rounded.Star
    "people" -> Icons.Rounded.Groups
    "school" -> Icons.Rounded.School
    "music" -> Icons.Rounded.MusicNote
    "food" -> Icons.Rounded.Restaurant
    else -> Icons.Rounded.Home
}

/** A People group's colour (orange, rose, violet, blue, sky, green, slate, amber, pink, indigo). */
internal fun groupTint(colour: String?): ToolTint = ToolTint.entries.firstOrNull { it.name.equals(colour, ignoreCase = true) } ?: ToolTint.ORANGE

@Composable
internal fun GroupTile(icon: String?, colour: String?, size: Int = 44) {
    val t = groupTint(colour)
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size * .34f).dp)).background(t.tile), contentAlignment = Alignment.Center) {
        Icon(groupIcon(icon), null, tint = t.icon, modifier = Modifier.size((size * .52f).dp))
    }
}

/** Each sender's name colour in a group chat (never teal). */
private val SENDER = listOf(ToolTint.BLUE, ToolTint.GREEN, ToolTint.VIOLET, ToolTint.PINK, ToolTint.ORANGE, ToolTint.INDIGO,
    ToolTint.AMBER, ToolTint.SKY, ToolTint.ROSE, ToolTint.LIME)

@Composable
private fun senderColor(account: Long): Color = SENDER[(account % SENDER.size).toInt().let { if (it < 0) it + SENDER.size else it }].icon

/** A person's letter on their colour (People names, not Talk IDs). */
@Composable
private fun MemberAvatar(name: String, account: Long, size: Int = 36, code: String = "") {
    val t = SENDER[(account % SENDER.size).toInt().let { if (it < 0) it + SENDER.size else it }]
    Box {
        Box(Modifier.size(size.dp).clip(CircleShape).background(t.tile), contentAlignment = Alignment.Center) {
            Text(com.agani.syncup.ui.initials(name), color = t.icon, fontWeight = FontWeight.SemiBold, fontSize = (size * .42f).sp)
        }
        if (code.isNotBlank() && TalkPresence.online[code] == true) com.agani.syncup.ui.OnlineDot(Modifier.align(Alignment.BottomEnd), size = 11)
    }
}

/** Takes back the top space a bubble leaves above itself (its sender's name sits there). */
private fun Modifier.pullUp(by: Dp): Modifier = layout { m, c ->
    val p = m.measure(c)
    val dy = by.roundToPx()
    layout(p.width, (p.height - dy).coerceAtLeast(0)) { p.place(0, -dy) }
}

// ============================================================================================== the Groups pill
/** One group chat in the Groups pill: its tile, "5 on Talk", the last message, the time and what's unread. */
@Composable
internal fun GroupChatRow(g: PesuGroupDto, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val last = g.last
    val sub = when {
        last == null -> "No messages yet"
        last.blocked -> "Message from someone you blocked"
        last.mine -> "You: " + Pesu.preview(last)
        else -> (last.from?.name?.takeIf { it.isNotBlank() }?.let { "$it: " } ?: "") + Pesu.preview(last)
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        GroupTile(g.icon, g.colour)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.name, fontSize = 16.sp, fontWeight = if (g.unread > 0) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text("${g.onTalk} on Talk", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(8.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 7.dp, vertical = 2.dp))
                if (g.muted) Icon(Icons.Rounded.NotificationsOff, "Muted", tint = cs.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp).size(15.dp))
            }
            Text(sub, fontSize = 14.sp, color = if (g.unread > 0) cs.onSurface else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(timeText(g.atMs), fontSize = 12.sp, color = if (g.unread > 0) cs.primary else cs.onSurfaceVariant)
            if (g.unread > 0) Box(Modifier.padding(top = 4.dp).clip(CircleShape).background(cs.primary).padding(horizontal = 7.dp, vertical = 1.dp)) {
                Text(if (g.unread > 99) "99+" else g.unread.toString(), color = cs.onPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** Under the Groups list: groups appear by themselves — and which of mine aren't there (fewer than 2 on Talk). */
private fun groupsNote(): String {
    val hidden = runCatching { com.agani.syncup.people.People.groups.filter { it.talkOn < 2 && Pesu.groups.none { g -> g.id == it.id } } }
        .getOrDefault(emptyList())
    val base = "Your People groups show here by themselves."
    return when (hidden.size) {
        0 -> "$base A group shows once 2 or more of its members are on Talk."
        1 -> "$base ${hidden[0].name} isn't listed: only ${hidden[0].talkOn} of its members ${if (hidden[0].talkOn == 1) "is" else "are"} on Talk."
        else -> "$base ${hidden.take(2).joinToString(" and ") { it.name }}${if (hidden.size > 2) " and others" else ""} aren't listed: fewer than 2 of their members are on Talk."
    }
}

/** The Groups pill's list (Talk's Home). */
@Composable
internal fun GroupsList(onOpen: (Long) -> Unit, error: String?, onRetry: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val rows = Pesu.groups
    when {
        !Pesu.groupsLoaded && rows.isEmpty() && error == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        rows.isEmpty() && error != null -> EmptyState(Icons.Rounded.ErrorOutline, "Can't load your group chats", error, action = "Try again", onAction = onRetry)
        rows.isEmpty() -> EmptyState(Icons.Rounded.Groups, "No group chats yet",
            "Your groups in Settings → People show here once 2 or more of their members are on Talk.")
        else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
            items(rows, key = { it.id }) { g -> GroupChatRow(g) { onOpen(g.id) } }
            item(key = "note") {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainerLow)
                    .padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Icon(Icons.Rounded.Groups, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Text(groupsNote(), fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp))
                }
            }
        }
    }
}

// ============================================================================================== a group chat
/** A row in a group chat, oldest first: a message from the server, or mine still on its way. */
private class GroupTalkRow(val key: String, val mine: Boolean, val atMs: Long, val msg: PesuMessageDto?, val pending: PesuThread.Pending?) {
    val sender: Long get() = msg?.from?.account ?: 0
}

/** Two rows in one run: the same person, close in time. */
private fun sameSenderRun(a: GroupTalkRow, b: GroupTalkRow): Boolean =
    sameRun(a.mine, a.atMs, b.mine, b.atMs) && (a.mine || a.sender == b.sender)

/**
 * A People group's Talk chat from anywhere — People's group page calls it ("Group chat"). Messaging someone privately
 * from it opens their 1:1 chat here, and Back comes back to the group.
 */
@Composable
fun PesuGroupChatScreen(groupId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    remember { Pesu.init(context) }
    var privateChat by rememberSaveable { mutableStateOf<Long?>(null) }
    if (!Pesu.enabled) {
        Gate(onBack) { EmptyState(Icons.Rounded.Forum, "Talk is switched off", "It isn't available right now. Please try again later.") }
        return
    }
    val pc = privateChat
    if (pc != null) {
        val t = remember(pc) { PesuThread(context, pc, (Pesu.chats + Pesu.requests).firstOrNull { it.id == pc }) }
        BackHandler { privateChat = null }
        ChatScreen(t, onBack = { privateChat = null })
        return
    }
    val thread = remember(groupId) { PesuGroupThread(context, groupId, Pesu.groups.firstOrNull { it.id == groupId }) }
    BackHandler(onBack = onBack)
    GroupChatScreen(thread, onBack = onBack, onPrivate = { privateChat = it })
}

/**
 * One group chat: like a 1:1 chat (photos, videos, voice, files, edit, delete, typing), with each sender's People name
 * over their messages, "Seen by N" under my last one, and messages from someone I blocked folded away. [onPrivate]
 * opens a 1:1 chat (a normal Talk request when they ask for one).
 */
@Composable
internal fun GroupChatScreen(thread: PesuGroupThread, onBack: () -> Unit, onPrivate: (Long) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable { mutableStateOf("") }
    var viewing by remember { mutableStateOf<String?>(null) }
    var viewingMsg by remember { mutableStateOf<PesuMessageDto?>(null) }  // the message it's in (Forward from the viewer)
    var menu by remember { mutableStateOf(false) }
    var attach by remember { mutableStateOf(false) }
    var gifFor by remember { mutableStateOf<com.agani.syncup.pesu.TalkTarget?>(null) }
    // 📎 → Cloud (user, 12 Dec 2026): files from the person's own Cloud, copied into the chat by Cloudinary.
    var cloudFor by remember { mutableStateOf<com.agani.syncup.pesu.TalkTarget?>(null) }
    
    var locating by remember { mutableStateOf(false) }
    var membersOpen by remember { mutableStateOf(false) }
    var reportingChat by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf<PesuMessageDto?>(null) }
    val recorder = remember { VoiceRecorder(context) }
    var recording by remember { mutableStateOf(false) }
    var recordMs by remember { mutableLongStateOf(0L) }
    val list = rememberLazyListState()
    var acting by remember { mutableStateOf<PesuMessageDto?>(null) }
    var editing by remember { mutableStateOf<PesuMessageDto?>(null) }
    var deleting by remember { mutableStateOf<PesuMessageDto?>(null) }
    val opened = remember { mutableStateListOf<Long>() }  // blocked messages shown anyway ("Show")
    var replyTo by remember { mutableStateOf<PesuMessageDto?>(null) }
    var picking by remember { mutableStateOf<PesuMessageDto?>(null) }
    var whoFor by remember { mutableStateOf<Long?>(null) }
    var forwarding by remember { mutableStateOf<PesuMessageDto?>(null) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Long>>(emptyList()) }
    var foundAt by remember { mutableStateOf(0) }
    var looking by remember { mutableStateOf(false) }
    var flashId by remember { mutableStateOf<Long?>(null) }
    var jumpToLater by remember { mutableStateOf<Long?>(null) }
    fun toast(msg: String?) { msg?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    fun nameOf(code: String): String = thread.members.firstOrNull { it.code == code }?.name?.takeIf { it.isNotBlank() } ?: "Someone"
    fun messagePrivately(m: PesuGroupMemberDto) {
        if (m.code.isBlank()) return
        scope.launch {
            Pesu.startChat(context, m.code, "").onSuccess { Pesu.refresh(context); onPrivate(it.id) }.onFailure { toast(it.message) }
        }
    }

    // Seen here only while it's in front (in the background, new messages still notify).
    val inFront = rememberInFront()
    LaunchedEffect(thread.messages.size, inFront) {
        if (inFront) { clearGroupNotice(context, thread.groupId); com.agani.syncup.push.ChatNotices.clearReacted(context, thread.groupId, group = true) }
    }
    LaunchedEffect(inFront) { Pesu.showingGroup = if (inFront) thread.groupId else 0L }
    DisposableEffect(thread.groupId) {
        Pesu.openGroupThread = thread
        onDispose {
            Pesu.showingGroup = 0
            if (Pesu.openGroupThread === thread) Pesu.openGroupThread = null
            recorder.cancel()
            VoicePlayer.stop()
            Pesu.stopGroupTyping(thread.groupId)
            Pesu.refreshSoon(context, 200)  // read here: the tile's count follows
        }
    }
    Polling(4_000) { thread.refresh() }
    LaunchedEffect(thread.reloads) { if (thread.reloads > 0) thread.reload() }
    LaunchedEffect(recording) { while (recording) { recordMs = recorder.millis; delay(200) } }
    LaunchedEffect(recording) {
        if (!recording) return@LaunchedEffect
        try {
            while (true) {
                Pesu.sendGroupTyping(thread.groupId, "recording")
                delay(3_000)
            }
        } finally {
            Pesu.stopGroupTyping(thread.groupId)
        }
    }

    val typing = Pesu.groupTyping[thread.groupId]
    val theyType = stillBefore(typing?.until ?: 0L) && typing != null && typing.account != thread.me
    val typer = typing?.let { t -> thread.members.firstOrNull { it.account == t.account }?.name }?.takeIf { it.isNotBlank() }
    val theyRecord = theyType && typing?.what == "recording"

    val rows = thread.messages.map { GroupTalkRow(thread.rowKey(it), it.mine, it.atMs, it, null) } +
        thread.pending.map { GroupTalkRow("p${it.key}", true, it.atMs, null, it) }
    val lastMine = thread.messages.lastOrNull { it.mine }?.id
    LaunchedEffect(rows.lastOrNull()?.key, theyType) { if (list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0) }
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
            .collect { (last, total) -> if (last != null && total > 0 && last >= total - 2 && thread.hasMore) thread.loadOlder() }
    }

    // Go to a message (a quote, a search result): fetched from it when it isn't here, scrolled to, and it flashes.
    fun jumpTo(id: Long) {
        scope.launch {
            if (!thread.jumpTo(id)) { toast("That message isn't there any more."); return@launch }
            val i = thread.messages.indexOfFirst { it.id == id }
            if (i < 0) return@launch
            val index = thread.pending.size + (thread.messages.lastIndex - i) + (if (theyType) 1 else 0)
            runCatching { list.scrollToItem(index, -200) }
            flashId = null
            delay(50)
            flashId = id
        }
    }
    LaunchedEffect(thread.loaded) {
        val j = Pesu.pendingJump
        if (thread.loaded && j != null && j.first == "group:${thread.groupId}") { Pesu.pendingJump = null; jumpToLater = j.second }
    }
    LaunchedEffect(jumpToLater) { jumpToLater?.let { jumpToLater = null; jumpTo(it) } }
    LaunchedEffect(query, searching) {
        if (!searching) return@LaunchedEffect
        val q = query.trim()
        if (q.length < 2) { found = emptyList(); return@LaunchedEffect }
        delay(400)
        looking = true
        thread.search(q).onSuccess { ids ->
            found = ids
            foundAt = 0
            ids.firstOrNull()?.let { jumpTo(it) }
        }.onFailure { toast(it.message) }
        looking = false
    }

    fun sendMedia(kind: String, uri: Uri?, file: File?, gif: Boolean = false) {
        // Words typed go with any attachment; a voice note (recorded [file]) is sent on its own.
        val voice = kind == "audio" && file != null
        val caption = if (voice) "" else draft
        if (!voice) draft = ""
        val answering = replyTo
        replyTo = null
        scope.launch { thread.sendMedia(kind, uri, file, caption, answering, gif)?.let { toast(it); if (draft.isEmpty()) draft = caption } }
    }
    val pickVisual = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            // A GIF stays moving: it goes as a GIF (stored as MP4), not squeezed into a still photo.
            if (mime == "image/gif") sendMedia("image", uri, null, gif = true)
            else sendMedia(if (mime.startsWith("video/")) "video" else "image", uri, null)
        }
    }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) sendMedia("audio", uri, null) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) sendMedia("file", uri, null) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) recording = recorder.start().also { if (!it) toast("Couldn't use the microphone.") }
        else toast("Allow the microphone to record a voice note.")
    }
    fun startRecording() {
        VoicePlayer.stop()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            recording = recorder.start().also { if (!it) toast("Couldn't use the microphone.") }
        } else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }

    val g = thread.group
    val groupName = g?.name.orEmpty().ifBlank { "Group" }
    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        val onTalk = thread.members.count { it.onTalk }
        val off = thread.members.size - onTalk
        val subtitle = when {
            theyType -> (typer?.let { "$it is " } ?: "") + if (theyRecord) "recording a voice note…" else "typing…"
            thread.members.isEmpty() -> g?.let { "${it.onTalk} on Talk" }
            else -> "$onTalk on Talk" + if (off > 0) " · $off ${if (off == 1) "isn't" else "aren't"}" else ""
        }
        if (searching) com.agani.syncup.ui.ChatSearchBar(
            query = query, onQuery = { query = it }, at = foundAt, count = found.size, searching = looking,
            onOlder = { if (foundAt < found.size - 1) { foundAt++; jumpTo(found[foundAt]) } },
            onNewer = { if (foundAt > 0) { foundAt--; jumpTo(found[foundAt]) } },
            onClose = { searching = false; query = ""; found = emptyList() },
        ) else ChatTopBar(
            title = groupName, subtitle = subtitle, highlight = theyType, onBack = onBack,
            avatar = { Box(Modifier.clip(RoundedCornerShape(14.dp)).clickable { membersOpen = true }) { GroupTile(g?.icon, g?.colour, 40) } },
        ) {
            BarIcon(Icons.Rounded.Search, "Search this chat") { searching = true }
            BarIcon(Icons.Rounded.Groups, "Members") { membersOpen = true }
            Box {
                BarIcon(Icons.Rounded.MoreVert, "More") { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Members") }, leadingIcon = { Icon(Icons.Rounded.Groups, null) }, onClick = { menu = false; membersOpen = true })
                    val muted = g?.muted == true
                    DropdownMenuItem(text = { Text(if (muted) "Unmute $groupName" else "Mute $groupName") },
                        leadingIcon = { Icon(Icons.Rounded.NotificationsOff, null) },
                        onClick = { menu = false; scope.launch { toast(thread.mute(!muted)) } })
                    DropdownMenuItem(text = { Text("Report this chat") }, leadingIcon = { Icon(Icons.Rounded.Flag, null) },
                        onClick = { menu = false; reportingChat = true })
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !thread.loaded && thread.error != null -> EmptyState(Icons.Rounded.ErrorOutline, "Can't open the chat", thread.error,
                    action = "Try again", onAction = { scope.launch { thread.refresh() } })
                !thread.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                rows.isEmpty() && !theyType -> EmptyState(Icons.Rounded.Forum, "Say hello",
                    "Messages, photos, videos and voice notes go to everyone in $groupName who's on Talk.")
                else -> {
                    val shown = rows.asReversed()
                    // Photos sent one after another: one album bubble, drawn at the newest of them (user, 12 Dec 2026).
                    val plan = albumPlan(rows.map { it.msg }) { k -> if (rows[k].mine) "me" else rows[k].sender.toString() }
                    LazyColumn(state = list, reverseLayout = true, modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                        if (theyType) item(key = "typing") { TypingBubble(recording = theyRecord, modifier = Modifier.animateItem()) }
                        items(shown.size, key = { shown[it].key }) { i ->
                            val r = shown[i]
                            val older = shown.getOrNull(i + 1)
                            val newer = shown.getOrNull(i - 1)
                            val m = r.msg
                            val pd = r.pending
                            val md = m?.media?.takeIf { it.url.isNotBlank() }
                            val place = if (md == null) TalkLocation.parse(m?.text ?: pd?.text) else null  // 📍 a location message
                            val ci = rows.size - 1 - i
                            val head = plan.getOrElse(ci) { -1 }
                            if (head >= 0 && head != ci) {
                                // In an album drawn further down: only the day, when the album starts one.
                                Column(Modifier.animateItem()) { if (older == null || !chatSameDay(older.atMs, r.atMs)) ChatDateChip(chatDay(r.atMs)) }
                                return@items
                            }
                            val album = if (head == ci) rows.indices.filter { plan[it] == ci }.mapNotNull { rows[it].msg } else null
                            val before = album?.let { a -> rows.getOrNull(rows.indexOfFirst { it.msg?.id == a.first().id } - 1) }
                            val first = if (album != null) before == null || !sameSenderRun(before, r) || !chatSameDay(before.atMs, album.first().atMs)
                                else older == null || !sameSenderRun(older, r) || !chatSameDay(older.atMs, r.atMs)
                            val last = newer == null || !sameSenderRun(newer, r)
                            Column(Modifier.animateItem()) {
                                if (album == null && (older == null || !chatSameDay(older.atMs, r.atMs))) ChatDateChip(chatDay(r.atMs))
                                if (m != null && m.blocked && m.id !in opened) {
                                    BlockedFold { opened += m.id }
                                } else {
                                    val name = if (!r.mine && first) m?.from?.name?.takeIf { it.isNotBlank() } else null
                                    if (name != null) Text(name, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = senderColor(r.sender),
                                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp))
                                    val others = thread.othersOnTalk
                                    if (album != null && m != null) {
                                        val firstM = album.first()
                                        ChatBubble(
                                            text = firstM.text,
                                            mine = r.mine,
                                            time = chatTime(r.atMs),
                                            firstOfRun = first,
                                            lastOfRun = last,
                                            state = if (r.mine) { if (others > 0 && thread.seenBy(m.id) >= others) SendState.READ else SendState.SENT } else null,
                                            onLongPress = { acting = firstM },
                                            modifier = if (name != null) Modifier.pullUp(8.dp) else Modifier,
                                            reactions = albumReactions(album, thread.myCode),
                                            onReactions = { whoFor = (album.firstOrNull { !it.reactions.isNullOrEmpty() } ?: firstM).id },
                                            onSwipeReply = { replyTo = firstM },
                                            highlight = album.any { it.id == flashId },
                                            marked = if (searching) query else null,
                                            onLink = { com.agani.syncup.ui.openInSyncUp(context, it) },
                                            media = { _ -> TalkAlbum(album, onOpen = { viewing = it.media!!.url; viewingMsg = it }, onLongPress = { acting = it }) },
                                            tint = mediaTint(firstM.media),
                                        )
                                    } else ChatBubble(
                                        text = place?.caption ?: (m?.text ?: pd?.text.orEmpty()),
                                        mine = r.mine,
                                        time = chatTime(r.atMs),
                                        firstOfRun = first,
                                        lastOfRun = last,
                                        state = when {
                                            pd != null -> if (pd.failed) SendState.FAILED else SendState.SENDING
                                            r.mine && m != null -> if (others > 0 && thread.seenBy(m.id) >= others) SendState.READ else SendState.SENT
                                            else -> null
                                        },
                                        onRetry = if (pd != null) { { scope.launch { toast(thread.retry(pd)) } } } else null,
                                        edited = m?.edited == true,
                                        onLongPress = if (m != null) { { acting = m } } else null,
                                        modifier = if (name != null) Modifier.pullUp(8.dp) else Modifier,
                                        quote = (m?.reply ?: pd?.replyTo?.let { quoteOf(it) })?.let { q ->
                                            { fg ->
                                                com.agani.syncup.ui.ReplyQuote(
                                                    who = if (q.mine || (q.code.isNotEmpty() && q.code == thread.myCode)) "You" else q.name.ifBlank { nameOf(q.code) },
                                                    line = quoteLine(q), thumb = quoteThumb(q), gone = q.gone,
                                                    fg = fg, accent = if (r.mine) fg else cs.primary, onClick = { jumpTo(q.id) },
                                                )
                                            }
                                        },
                                        reactions = m?.reactions.orEmpty().map { com.agani.syncup.ui.ReactionChip(it.emoji, it.who.size, thread.myCode in it.who) },
                                        onReactions = { whoFor = m?.id },
                                        onSwipeReply = if (m != null) { { replyTo = m } } else null,
                                        highlight = m != null && m.id == flashId,
                                        marked = if (searching) query else null,
                                        onLink = { com.agani.syncup.ui.openInSyncUp(context, it) },
                                        below = { fg ->
                                            if (m != null && md == null && place == null) com.agani.syncup.ui.LinkCard(m.text, fg, onOpen = { com.agani.syncup.ui.openInSyncUp(context, it) },
                                                onPicture = { viewing = it; viewingMsg = m }, onVideo = { url -> playVideo(context, url) })
                                        },
                                        media = { fg ->
                                            if (place != null) LocationCard(place.lat, place.lng, fg, r.mine, onLongPress = if (m != null) { { acting = m } } else null)
                                            else if (md != null) TalkMedia(md, fg, onPicture = { viewing = it; viewingMsg = m }, onVideo = { url -> playVideo(context, url) },
                                            onLongPress = if (m != null) { { acting = m } } else null)
                                        },
                                        tint = mediaTint(md),
                                    )
                                }
                                if (m != null && m.id == lastMine) {
                                    val n = thread.seenBy(m.id)
                                    if (n > 0) Text("Seen by $n", fontSize = 11.5.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.End,
                                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp, end = 6.dp))
                                }
                            }
                        }
                        if (thread.loadingOlder) item(key = "older") {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
                        }
                    }
                }
            }
        }

        thread.uploading?.let { p ->
            Column(Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) {
                Text("Sending the ${thread.uploadWhat}…", fontSize = 13.sp, color = cs.onSurfaceVariant)
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clip(CircleShape))
            }
        }

        if (thread.loaded) {
            if (recording) Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp)).background(cs.surfaceContainerHigh),
                ) {
                    ComposerButton(Icons.Rounded.Close, "Cancel the voice note") { recorder.cancel(); recording = false }
                    Box(Modifier.size(10.dp).clip(CircleShape).background(cs.error))
                    Text("Recording  " + seconds(recordMs / 1000.0), fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 10.dp))
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(50.dp).clip(CircleShape).background(cs.primary).clickable(onClickLabel = "Send the voice note") {
                        recording = false
                        val f = recorder.stop()
                        if (f == null) toast("Hold on a little longer — that was too short.") else sendMedia("audio", null, f)
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Rounded.Send, "Send the voice note", tint = cs.onPrimary, modifier = Modifier.padding(start = 3.dp)) }
            } else ChatComposer(
                value = draft,
                onValueChange = {
                    draft = it
                    if (it.isNotBlank()) Pesu.sendGroupTyping(thread.groupId) else Pesu.stopGroupTyping(thread.groupId)
                },
                onSend = {
                    val text = draft.trim()
                    val changing = editing
                    if (changing != null) {
                        editing = null
                        draft = ""
                        scope.launch { toast(thread.edit(changing, text)) }
                    } else if (text.isNotEmpty()) {
                        draft = ""
                        val queued = thread.queue(text, replyTo)
                        replyTo = null
                        scope.launch { thread.deliver(queued)?.let { toast(it) } }
                        scope.launch { list.animateScrollToItem(0) }
                    }
                },
                placeholder = "Message $groupName",
                editing = editing != null,
                onCancelEdit = { editing = null; draft = "" },
                replyTitle = replyTo?.let { if (it.mine) "Replying to yourself" else "Replying to ${it.from?.name?.ifBlank { null } ?: "them"}" },
                replyLine = replyTo?.let { Pesu.preview(it) }.orEmpty(),
                onCancelReply = { replyTo = null },
                enabled = thread.loaded,
                emptyIcon = Icons.Rounded.Mic, emptyLabel = "Record a voice note", onEmpty = { startRecording() },
                leading = {
                    Box {
                        ComposerButton(Icons.Rounded.AttachFile, "Send a photo, video or file", enabled = thread.loaded && thread.uploading == null) { attach = true }
                        DropdownMenu(expanded = attach, onDismissRequest = { attach = false }) {
                            DropdownMenuItem(text = { Text("Photo") }, leadingIcon = { Icon(Icons.Rounded.Image, null) }, onClick = {
                                attach = false; pickVisual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            })
                            DropdownMenuItem(text = { Text("Video") }, leadingIcon = { Icon(Icons.Rounded.Videocam, null) }, onClick = {
                                attach = false; pickVisual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            })
                            // GIF (user, 11 Dec 2026): Giphy / Tenor on a screen of its own (not a browser tab) — tap a GIF to send it here.
                            DropdownMenuItem(text = { Text("GIF") }, leadingIcon = { Icon(Icons.Rounded.Gif, null) }, onClick = {
                                attach = false; gifFor = com.agani.syncup.pesu.TalkTarget(group = thread.groupId, title = groupName)
                            })
                            if (com.agani.syncup.cloud.CloudSession.mine) {
                                DropdownMenuItem(text = { Text("Cloud") }, leadingIcon = { Icon(Icons.Rounded.Cloud, null) }, onClick = {
                                    attach = false; cloudFor = com.agani.syncup.pesu.TalkTarget(group = thread.groupId, title = groupName)
                                })
                            }
                            DropdownMenuItem(text = { Text("Audio file") }, leadingIcon = { Icon(Icons.Rounded.AudioFile, null) }, onClick = {
                                attach = false; pickAudio.launch("audio/*")
                            })
                            DropdownMenuItem(text = { Text("Any file") }, leadingIcon = { Icon(Icons.Rounded.AttachFile, null) }, onClick = {
                                attach = false; pickFile.launch("*/*")
                            })
                            // Location (user, 11 Dec 2026): for now, where I am right now — the coordinates, once.
                            DropdownMenuItem(text = { Text("Location") }, leadingIcon = { Icon(Icons.Rounded.LocationOn, null) }, onClick = {
                                attach = false; locating = true
                            })
                        }
                    }
                },
            )
        }
    }

    if (membersOpen) MembersSheet(thread, onDismiss = { membersOpen = false }, onPrivate = { membersOpen = false; messagePrivately(it) },
        onMute = { on -> scope.launch { toast(thread.mute(on)) } })
    acting?.let { m ->
        val sender = thread.members.firstOrNull { it.account == m.from?.account }
        val privateName = sender?.takeIf { !m.mine && it.onTalk && it.code.isNotBlank() }?.name?.ifBlank { null }
        com.agani.syncup.ui.MessageMenu(
            text = m.text,
            myEmoji = m.reactions?.firstOrNull { thread.myCode in it.who }?.emoji,
            onReact = { e -> scope.launch { toast(thread.react(m, e)) } },
            onMoreEmoji = { picking = m },
            onReply = { replyTo = m; editing = null },
            onForward = { forwarding = m },
            onEdit = if (m.mine && m.text.isNotBlank()) { { editing = m; replyTo = null; draft = m.text } } else null,
            extra = privateName?.let { "Message $it privately" to Icons.AutoMirrored.Rounded.Chat },
            onExtra = { sender?.let { messagePrivately(it) } },
            onDelete = if (m.mine || g?.owner == true) { { deleting = m } } else null,  // anyone's, as the group's Owner
            onReport = if (!m.mine) { { reporting = m } } else null,
            onDismiss = { acting = null },
        )
    }
    picking?.let { m -> com.agani.syncup.ui.EmojiPickerSheet(onPick = { e -> scope.launch { toast(thread.react(m, e)) } }, onDismiss = { picking = null }) }
    whoFor?.let { id ->
        val m = thread.messages.firstOrNull { it.id == id }
        if (m == null || m.reactions.isNullOrEmpty()) whoFor = null
        else com.agani.syncup.ui.WhoReactedSheet(
            rows = m.reactions.flatMap { r -> r.who.map { code -> com.agani.syncup.ui.WhoReacted(r.emoji, nameOf(code), code == thread.myCode) } },
            onRemoveMine = { m.reactions.firstOrNull { thread.myCode in it.who }?.let { r -> scope.launch { toast(thread.react(m, r.emoji)) } } },
            onDismiss = { whoFor = null },
        )
    }
    // The words typed (and the reply being written) go with the GIF (user, 11 Dec 2026).
    gifFor?.let { t -> GifPickScreen(t, onClose = { gifFor = null }, caption = draft, replyTo = replyTo?.id, onSent = { draft = ""; replyTo = null }) }
    cloudFor?.let { t ->
        com.agani.syncup.cloud.CloudPickScreen(t.title, onClose = { cloudFor = null }) { files ->
            TalkSend.send(context, files.map { it.toSendItem() }, listOf(t), asLink = false, caption = draft, replyTo = replyTo?.id)
            draft = ""; replyTo = null; cloudFor = null
        }
    }
    if (locating) LocationSendSheet(groupName, caption = draft, onSend = { t ->
        val queued = thread.queue(t, replyTo)
        replyTo = null
        draft = ""
        scope.launch { thread.deliver(queued)?.let { toast(it) } }
    }, onDismiss = { locating = false })
    forwarding?.let { m -> ForwardSheet(m, fromChat = null, fromGroup = thread.groupId, onDismiss = { forwarding = null }) }
    deleting?.let { m ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this message?") },
            text = { Text("It's deleted for everyone in $groupName, for good — with its photo, video or voice note.") },
            confirmButton = { TextButton(onClick = { deleting = null; scope.launch { toast(thread.delete(m)) } }) { Text("Delete", color = cs.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
    reporting?.let { m ->
        ReportDialog(PesuPersonDto(code = m.from?.code.orEmpty(), name = m.from?.name.orEmpty()), onDismiss = { reporting = null }) { reason, note, block ->
            reporting = null
            scope.launch {
                val err = thread.report(m.id, reason, note, block)
                toast(err ?: "Thanks for telling us. We'll look at this chat.")
                if (err == null) thread.refresh()
            }
        }
    }
    if (reportingChat) ReportDialog(PesuPersonDto(name = groupName), onDismiss = { reportingChat = false }) { reason, note, _ ->
        reportingChat = false
        scope.launch { toast(thread.report(null, reason, note, false) ?: "Thanks for telling us. We'll look at this chat.") }
    }
    viewing?.let { url ->
        val vm = viewingMsg
        val md = vm?.media?.takeIf { it.url.isNotBlank() }
        val ratio = if ((md?.width ?: 0) > 0 && (md?.height ?: 0) > 0) md!!.width!!.toFloat() / md.height!! else 1f
        // A photo or GIF of the chat: swipe through all of them (user, 12 Dec 2026). Others (a link's picture): just it.
        val gallery = remember(thread.messages.size, vm?.id) {
            talkGallery(thread.messages.filter { !it.blocked || it.id in opened }) { if (it.mine) "You" else it.from?.name?.takeIf { n -> n.isNotBlank() } ?: "Someone" }
        }
        val at = gallery.indexOfFirst { it.first.id == vm?.id }
        if (at >= 0) com.agani.syncup.chat.PictureGallery(gallery.map { it.second }, at, onClose = { viewing = null; viewingMsg = null },
            onForward = { k -> viewing = null; viewingMsg = null; forwarding = gallery[k].first })
        else com.agani.syncup.chat.PictureViewer(url, onClose = { viewing = null; viewingMsg = null }, gif = md?.gif == true, video = md?.kind == "video",
            ratio = ratio, onForward = vm?.let { msg -> { viewing = null; viewingMsg = null; forwarding = msg } })
    }
}

/** A message from someone I blocked, folded away — "Show" opens it. */
@Composable
private fun BlockedFold(onShow: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp).clip(RoundedCornerShape(14.dp))
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(14.dp)).clickable(onClickLabel = "Show the message", onClick = onShow)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Icon(Icons.Rounded.VisibilityOff, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(15.dp))
        Text("Message from someone you blocked · ", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
        Text("Show", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = cs.primary)
    }
}

/** Members (from People → the group): on Talk (the Owner marked; a chat button = message privately) and not. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MembersSheet(thread: PesuGroupThread, onDismiss: () -> Unit, onPrivate: (PesuGroupMemberDto) -> Unit, onMute: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val g = thread.group
    val name = g?.name.orEmpty().ifBlank { "this group" }
    val on = thread.members.filter { it.onTalk }
    val off = thread.members.filter { !it.onTalk }
    WatchPresence(on.filter { !it.me }.map { it.code })
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(g?.name.orEmpty().ifBlank { "Members" }, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp))
            Text("Members come from People → $name. The chat button messages someone privately.", fontSize = 13.sp, lineHeight = 18.sp,
                color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            SheetLabel("On Talk · ${on.size}")
            on.forEach { m ->
                MemberLine(m) {
                    if (m.owner) Text("Owner", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = ToolTint.AMBER.icon,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(ToolTint.AMBER.tile).padding(horizontal = 10.dp, vertical = 4.dp))
                    if (!m.me && m.code.isNotBlank()) IconButton(onClick = { onPrivate(m) }) {
                        Icon(Icons.AutoMirrored.Rounded.Chat, "Message ${m.name} privately", tint = cs.primary)
                    }
                }
            }
            if (off.isNotEmpty()) {
                SheetLabel("Not on Talk · ${off.size}")
                off.forEach { m -> MemberLine(m, sub = "Not on Talk") {} }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clickable { onMute(g?.muted != true) }.padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Rounded.NotificationsOff, null, tint = cs.onSurfaceVariant)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text("Mute $name", fontSize = 15.sp)
                    Text("No notifications from this chat", fontSize = 13.sp, color = cs.onSurfaceVariant)
                }
                Switch(checked = g?.muted == true, onCheckedChange = { onMute(it) })
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp))
}

@Composable
private fun MemberLine(m: PesuGroupMemberDto, sub: String? = null, end: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 4.dp)) {
        MemberAvatar(m.name, m.account, code = if (m.me) "" else m.code)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.name.ifBlank { "Someone" }, fontSize = 15.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (m.me) Text("You", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(8.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 7.dp, vertical = 2.dp))
            }
            if (sub != null) Text(sub, fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { end() }
    }
}

@Composable
private fun ActionLine(icon: ImageVector, label: String, sub: String?, color: Color, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 15.dp),
    ) {
        Icon(icon, null, tint = color)
        Column(Modifier.padding(start = 18.dp)) {
            Text(label, fontSize = 16.sp, color = color)
            if (sub != null) Text(sub, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
