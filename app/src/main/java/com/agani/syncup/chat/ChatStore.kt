package com.agani.syncup.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agani.syncup.cloud.CloudException
import com.agani.syncup.cloud.CloudHttp
import com.agani.syncup.cloud.UploadSource
import com.agani.syncup.cloud.server
import com.agani.syncup.data.ApiClient
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Chat with admin, native (code 16; it was a web page before). The person's own chat ([target] = null), or a support
 * agent's chat with one person ([target] = their account id).
 *
 * Live (user, 3 Dec 2026: "chats should use WebSockets, quick and real"): the server sends each new message itself,
 * and read receipts, over SyncUp Live ([onLive]); typing goes phone to phone. My message shows at once with a clock
 * ([queue]) and keeps its row when the server has it. Without the relay, pushes + polling still do it all.
 */
class ChatConversation(private val context: Context, val target: Long?) {
    val messages = mutableStateListOf<ChatMessageDto>()
    /** My message on its way (a clock), or that couldn't go (tap to try again). */
    data class Pending(val key: Long, val text: String, val atMs: Long, val failed: Boolean = false)
    val pending = mutableStateListOf<Pending>()
    /** Until when "typing…" shows (their typing, live or from the server). */
    var typingUntil by mutableLongStateOf(0)
        private set
    private val rowKeys = HashMap<Long, String>()
    private var nextKey = 1L
    /** The newest id fetched from the server (live messages don't move it, so none in between is missed). */
    private var fetchedUpto = 0L
    var hasMore by mutableStateOf(false)
        private set
    var loadingOlder by mutableStateOf(false)
        private set
    /** Highest of my messages the other side has read (✓✓). */
    var readUpto by mutableLongStateOf(0)
        private set
    var otherTyping by mutableStateOf(false)
        private set
    var otherOnline by mutableStateOf(false)
        private set
    /** Agents: who this chat is with. */
    var person by mutableStateOf<ChatPersonDto?>(null)
        private set
    /** Pictures can be sent (Cloudinary is set up on the server). */
    var imagesReady by mutableStateOf(false)
        private set
    /** May I call the other side (support, or the person)? null: no call buttons. */
    var calls by mutableStateOf<com.agani.syncup.calls.CanCallDto?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    /** A picture going up. */
    var sendingPicture by mutableStateOf(false)
        private set

    private val api get() = ApiClient.service
    private var lastTypingSent = 0L

    /** My messages: the person's for the person, support's for an agent. */
    fun isMine(m: ChatMessageDto) = if (target == null) m.sender == "user" else m.sender == "admin"

    /** A list row's key: a sent message keeps the one it had while sending (no flicker). */
    fun rowKey(m: ChatMessageDto): String = rowKeys[m.id] ?: "m${m.id}"

    private fun add(list: List<ChatMessageDto>) {
        val have = messages.mapTo(HashSet()) { it.id }
        val fresh = list.filter { it.id !in have }
        if (fresh.isEmpty()) return
        // Mine, now on the server: it takes the place of its "sending" row.
        for (m in fresh) if (isMine(m) && m.image == null) {
            pending.firstOrNull { !it.failed && it.text == m.body.trim() }?.let { p ->
                rowKeys[m.id] = "p${p.key}"
                pending.remove(p)
            }
        }
        if (fresh.any { !isMine(it) }) typingUntil = 0  // their message is here: the typing bubble becomes it
        messages.addAll(fresh)
        messages.sortBy { it.id }
    }

    private fun apply(d: ChatThreadDto) {
        readUpto = maxOf(readUpto, d.readUptoId)
        val typing = if (target == null) d.adminTyping else d.userTyping
        otherTyping = typing
        if (typing) typingUntil = maxOf(typingUntil, System.currentTimeMillis() + 5_000)
        if (target == null) otherOnline = d.adminOnline
        d.account?.let { person = it; otherOnline = it.online }
        imagesReady = d.images
        calls = d.calls
    }

    /** New messages (all of the newest page the first time). */
    suspend fun refresh() {
        runCatching {
            val after = fetchedUpto.takeIf { it > 0 }
            val d = server(context) { auth ->
                if (target == null) api.chatThread(auth, after = after) else api.chatInboxThread(auth, target, after = after)
            }
            if (!loaded) hasMore = d.hasMore
            add(d.messages)
            d.messages.maxOfOrNull { it.id }?.let { fetchedUpto = maxOf(fetchedUpto, it) }
            apply(d)
            loaded = true
            error = null
            // Reading marks them read on the server, which tells the other side at once (their ✓✓).
        }.onFailure { if (!loaded) error = it.message ?: "Couldn't open the chat." }
    }

    /** The page before the oldest one shown. */
    suspend fun loadOlder() {
        val first = messages.firstOrNull()?.id ?: return
        if (!hasMore || loadingOlder) return
        loadingOlder = true
        runCatching {
            val d = server(context) { auth ->
                if (target == null) api.chatThread(auth, before = first) else api.chatInboxThread(auth, target, before = first)
            }
            add(d.messages)
            if (fetchedUpto == 0L) d.messages.maxOfOrNull { it.id }?.let { fetchedUpto = it }
            hasMore = d.hasMore
        }
        loadingOlder = false
    }

    /** Send text (and optionally a picture's upload answer). Returns an error to show, or null. The server sends it
     *  on over SyncUp Live itself. */
    private suspend fun post(body: JsonObject): String? = runCatching {
        val sent = server(context) { auth -> if (target == null) api.chatSend(auth, body) else api.chatReply(auth, target, body) }
        sent.message?.let { add(listOf(it)) }
        null
    }.getOrElse { it.message ?: "Couldn't send it." }

    /** My message, shown at once (a clock until the server has it); then [deliver] it. */
    fun queue(text: String): Pending = Pending(nextKey++, text.trim(), System.currentTimeMillis()).also { pending += it }

    suspend fun deliver(p: Pending) {
        lastTypingSent = 0  // their "typing…" ends when this message reaches them (no gap); typing again is said at once
        val err = post(JsonObject().apply { addProperty("body", p.text) })
        val i = pending.indexOfFirst { it.key == p.key }
        if (i < 0) return
        if (err != null) pending[i] = p.copy(failed = true) else pending.removeAt(i)  // sent, but the answer lacked it
    }

    /** Try a message that couldn't go again. */
    suspend fun retry(p: Pending) {
        val i = pending.indexOfFirst { it.key == p.key }
        if (i < 0) return
        val again = p.copy(failed = false, atMs = System.currentTimeMillis())
        pending[i] = again
        deliver(again)
    }

    /** Something live for this chat (LiveRoutes → [ChatEvents.open]): their message, read receipts, typing, a
     *  message changed or deleted. */
    fun onLive(e: ChatLive) {
        if (!loaded || e.account != target) return
        when (e) {
            is ChatLive.Message -> add(listOf(e.msg))
            is ChatLive.Read -> readUpto = maxOf(readUpto, e.upto)
            is ChatLive.Typing -> typingUntil = if (e.stop) 0 else System.currentTimeMillis() + 6_000
            is ChatLive.Edited -> replace(e.msg)
            is ChatLive.Deleted -> messages.removeAll { it.id == e.id }
        }
    }

    private fun replace(m: ChatMessageDto) {
        val i = messages.indexOfFirst { it.id == m.id }
        if (i >= 0) messages[i] = m
    }

    /** Change my message's words. An error to show, or null. */
    suspend fun edit(m: ChatMessageDto, text: String): String? = runCatching {
        val body = JsonObject().apply { addProperty("body", text.trim()) }
        val r = server(context) { auth ->
            if (target == null) api.chatMessageChange(auth, m.id, "edit", body) else api.chatInboxMessageChange(auth, target, m.id, "edit", body)
        }
        r.getAsJsonObject("message")?.let { replace(com.google.gson.Gson().fromJson(it, ChatMessageDto::class.java)) }
        null
    }.getOrElse { it.message ?: "Couldn't change it." }

    /** Delete my message for both sides, for good. An error to show, or null. */
    suspend fun delete(m: ChatMessageDto): String? = runCatching {
        server(context) { auth ->
            if (target == null) api.chatMessageChange(auth, m.id, "delete", JsonObject())
            else api.chatInboxMessageChange(auth, target, m.id, "delete", JsonObject())
        }
        messages.removeAll { it.id == m.id }
        null
    }.getOrElse { it.message ?: "Couldn't delete it." }

    /**
     * A picture from the phone: made smaller here (at most 1600 px, JPEG) so it goes up fast and costs little data,
     * uploaded straight to Cloudinary with the server's signature, then sent with [caption].
     */
    suspend fun sendPicture(uri: Uri, caption: String): String? {
        sendingPicture = true
        try {
            val signed = server(context) { auth -> if (target == null) api.chatImage(auth) else api.chatInboxImage(auth, target) }
            val bytes = withContext(Dispatchers.IO) { shrink(context, uri) } ?: return "Couldn't read that picture."
            if (bytes.size > signed.maxBytes) return "That picture is too big."
            val source = UploadSource.stream(context, "photo.jpg", "image/jpeg", bytes.size.toLong()) { ByteArrayInputStream(bytes) }
            val result = CloudHttp.upload(signed.url, signed.params, source) {}
            val body = JsonObject().apply {
                addProperty("body", caption.trim())
                add("image", JsonParser.parseString(result.toString()))
            }
            return post(body)
        } catch (e: CloudException) {
            return e.message ?: "Couldn't send the picture."
        } catch (e: Exception) {
            return "Couldn't send the picture. Please try again."
        } finally {
            sendingPicture = false
        }
    }

    /** Typing: tell the other side at once over SyncUp Live (and the server, for the console), at most every 3 s. */
    suspend fun typed() {
        val now = System.currentTimeMillis()
        if (now - lastTypingSent < 3_000) return
        lastTypingSent = now
        liveTyping(stop = false)
        runCatching { server(context) { auth -> if (target == null) api.chatTyping(auth) else api.chatInboxTyping(auth, target) } }
    }

    /** Stopped typing (sent, or the box emptied): their "typing…" goes at once. */
    fun stopTyping() {
        if (lastTypingSent == 0L) return
        lastTypingSent = 0
        liveTyping(stop = true)
    }

    private fun liveTyping(stop: Boolean) {
        val data = org.json.JSONObject().put("kind", "chat-typing").put("stop", stop)
        if (target == null) {
            val me = com.agani.syncup.live.Live.rooms.firstOrNull { it.startsWith("acct:") }?.removePrefix("acct:")?.toLongOrNull() ?: return
            com.agani.syncup.live.Live.publish("agents", data.put("account", me))
        } else com.agani.syncup.live.Live.publish("acct:$target", data)
    }

    /** Agents: delete every message in this chat, for the person too. */
    suspend fun clear(): String? {
        val who = target ?: return null
        return runCatching {
            server(context) { auth -> api.chatClear(auth, who) }
            messages.clear()
            hasMore = false
            null
        }.getOrElse { it.message ?: "Couldn't clear the chat." }
    }

    companion object {
        private const val MAX_SIDE = 1600

        /** The picture at most [MAX_SIDE] px on its longer side, upright, as JPEG. */
        fun shrink(context: Context, uri: Uri): ByteArray? = runCatching {
            val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    val side = maxOf(info.size.width, info.size.height)
                    if (side > MAX_SIDE) {
                        val f = MAX_SIDE.toFloat() / side
                        decoder.setTargetSize((info.size.width * f).toInt().coerceAtLeast(1), (info.size.height * f).toInt().coerceAtLeast(1))
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
                val raw = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: return null
                val turn = context.contentResolver.openInputStream(uri)?.use {
                    when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                } ?: 0f
                if (turn == 0f) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(turn) }, true)
            }
            val side = maxOf(bitmap.width, bitmap.height)
            val sized = if (side > MAX_SIDE) {
                val f = MAX_SIDE.toFloat() / side
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt().coerceAtLeast(1), (bitmap.height * f).toInt().coerceAtLeast(1), true)
            } else bitmap
            ByteArrayOutputStream().use { out ->
                sized.compress(Bitmap.CompressFormat.JPEG, 85, out)
                out.toByteArray()
            }
        }.getOrNull()
    }
}

/** A support agent's inbox: everyone's chats, newest first. */
class ChatInbox(private val context: Context) {
    val conversations = mutableStateListOf<ConversationDto>()
    var activeNow by mutableIntStateOf(0)
        private set
    var loaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)

    suspend fun refresh() {
        runCatching {
            val d = server(context) { auth -> ApiClient.service.chatInbox(auth) }
            conversations.clear()
            conversations.addAll(d.conversations)
            activeNow = d.active
            loaded = true
            error = null
        }.onFailure { if (!loaded) error = it.message ?: "Couldn't open the inbox." }
    }

    /** The + list: people signed in to the app, Active now first; [q] searches name, email, phone, username. */
    suspend fun people(q: String): PeopleDto? =
        runCatching { server(context) { auth -> ApiClient.service.chatPeople(auth, q.ifBlank { null }) } }.getOrNull()
}

/** Something live for a chat with admin: [account] = the person (a support agent's side), null = my own chat. */
sealed class ChatLive(val account: Long?) {
    class Message(account: Long?, val msg: ChatMessageDto) : ChatLive(account)
    class Edited(account: Long?, val msg: ChatMessageDto) : ChatLive(account)
    class Deleted(account: Long?, val id: Long) : ChatLive(account)
    class Read(account: Long?, val upto: Long) : ChatLive(account)
    class Typing(account: Long?, val stop: Boolean) : ChatLive(account)
}

/**
 * Chat pushes (SyncUpMessagingService) and SyncUp Live: [pings] goes up so an open chat or inbox looks again;
 * [open] is the chat on screen, which gets live messages, read receipts and typing straight away.
 * [showing]: a chat screen is on screen — its own pushes need no notification then.
 */
object ChatEvents {
    var pings by mutableIntStateOf(0)
        private set
    @Volatile var showing = false
    /** The chat on screen now (main thread). */
    var open: ChatConversation? = null

    fun received() {
        pings++
    }

    fun live(e: ChatLive) {
        open?.onLive(e)
    }
}
