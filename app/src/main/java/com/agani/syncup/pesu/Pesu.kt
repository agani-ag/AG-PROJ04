package com.agani.syncup.pesu

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.agani.syncup.chat.ChatConversation
import com.agani.syncup.cloud.CloudException
import com.agani.syncup.cloud.CloudHttp
import com.agani.syncup.cloud.UploadSource
import com.agani.syncup.data.ApiClient
import com.agani.syncup.data.TokenStore
import com.agani.syncup.push.DeviceRegistrar
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import retrofit2.HttpException
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

/** Something went wrong, in words to show the person. [banned] / [setup] / [off] from the server's answer. */
class PesuException(message: String, val banned: Boolean = false, val setup: Boolean = false, val off: Boolean = false) : Exception(message)

/**
 * Pesu (user, 2 Dec 2026: SyncHub's J6 made native) — anonymous chat in the Nearby section.
 *
 * Signed out, the phone has an anonymous Pesu ID and its secret key (kept in its own encrypted file, so signing in or
 * out never loses it). Signed in, the account's ID is used and the sign-in is enough: a phone that signs in with an
 * anonymous ID sends both once and the server brings that ID into the account — then the key is dropped here.
 *
 * Pushes are silent ({"type": "pesu"}): [SyncUpMessagingService] calls [onPush], which fetches and shows the
 * notification itself, unless that chat is on screen.
 */
object Pesu {
    private const val FILE = "pesu_secure"
    private const val KEY = "key"
    private const val PREFS = "pesu"

    // ---- what the server said (config) — remembered, so the tile doesn't jump while the app starts
    var enabled by mutableStateOf(true)
        private set
    var termsUrl by mutableStateOf("")
        private set
    var childSafetyUrl by mutableStateOf("")
        private set

    // ---- this phone's Pesu
    var me by mutableStateOf<PesuMeDto?>(null)
        private set
    var canFind by mutableStateOf(false)
        private set
    /** [me] has been asked for at least once since the app started. */
    var loaded by mutableStateOf(false)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    val chats = mutableStateListOf<PesuChatDto>()
    val requests = mutableStateListOf<PesuChatDto>()
    var unread by mutableIntStateOf(0)
        private set
    /** Goes up on every Pesu push: an open screen looks for news at once. */
    var pings by mutableIntStateOf(0)
        private set
    /** A Pesu ID from a QR / link (syncup://pesu/…): Pesu opens "New chat" with it. */
    var pendingCode by mutableStateOf<String?>(null)

    /** The chat on screen (0 = none): its pushes need no notification. */
    @Volatile var showingChat = 0L
    /** The chat list is on screen: no notification for new requests / chats either, just refresh. */
    @Volatile var showingList = false

    private var appContext: Context? = null
    private var secure: SharedPreferences? = null

    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        enabled = p.getBoolean("enabled", true)
        termsUrl = p.getString("terms", "").orEmpty()
        childSafetyUrl = p.getString("child", "").orEmpty()
    }

    /** The server's config (MainActivity, on every refresh). */
    fun setConfig(context: Context, on: Boolean, terms: String, child: String) {
        init(context)
        val wasOn = enabled
        enabled = on
        if (on && !wasOn) refreshCount(context)
        if (terms.isNotBlank()) termsUrl = terms
        if (child.isNotBlank()) childSafetyUrl = child
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", on).putString("terms", termsUrl).putString("child", childSafetyUrl).apply()
    }

    private fun secure(context: Context): SharedPreferences? {
        secure?.let { return it }
        return runCatching {
            val app = context.applicationContext
            val master = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(app, FILE, master, EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        }.getOrNull()?.also { secure = it }
    }

    private fun key(context: Context): String? = secure(context)?.getString(KEY, null)

    /** This phone's anonymous key, for the live relay's ticket (null when signed in or not set up). */
    internal fun keyFor(context: Context): String? {
        init(context)
        return key(context)
    }

    // ---- live (SyncUp Live relay): nudges, typing, online — all optional; the API + polling work without them
    /** chat id → until when "typing…" shows. */
    val typingUntil = androidx.compose.runtime.mutableStateMapOf<Long, Long>()
    /** chat id → what they're doing: "" typing, "recording" a voice note. */
    val typingWhat = androidx.compose.runtime.mutableStateMapOf<Long, String>()
    private val typingSent = HashMap<Long, Long>()

    /** Something changed for this phone's Pesu (relay or push): open screens look again. */
    fun ping() { pings++ }

    private val countScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private var countJob: kotlinx.coroutines.Job? = null

    /** The unread count (the Talk tile, the app icon) fetched again once things settle — a burst of messages
     *  makes one fetch, and none is dropped. */
    fun refreshSoon(context: Context, afterMs: Long = 700) {
        val app = context.applicationContext
        countJob?.cancel()
        countJob = countScope.launch {
            kotlinx.coroutines.delay(afterMs)
            refresh(app)
        }
    }

    /** They're typing ("" ), recording a voice note ("recording"), or stopped ("stop"). */
    fun typing(chatId: Long, what: String = "") {
        if (what == "stop") {
            typingUntil.remove(chatId)
            return
        }
        typingWhat[chatId] = what
        typingUntil[chatId] = System.currentTimeMillis() + 6_000
    }

    /** The chat on screen (main thread): the server's live messages and read receipts go straight to it. */
    var openThread: PesuThread? = null

    /** A message the server sent over SyncUp Live (user, 3 Dec 2026: chats quick and real) — shows at once. */
    fun incoming(chatId: Long, msg: PesuMessageDto) {
        val t = openThread?.takeIf { it.chatId == chatId }
        if (t != null) t.onLive(msg) else if (!msg.mine) typingUntil.remove(chatId)
    }

    /** A message deleted in [chatId] (the server, live). */
    fun deleted(chatId: Long, id: Long) {
        openThread?.takeIf { it.chatId == chatId }?.onDeleted(id)
    }

    /** They've read my messages up to [upto] (the server, live): ✓✓ at once. */
    fun seen(chatId: Long, upto: Long) {
        openThread?.takeIf { it.chatId == chatId }?.onSeen(upto)
    }

    /** I'm typing (or [what] = "recording" a voice note) in [chatId] — at most every 3 s. */
    fun sendTyping(peerCode: String, chatId: Long, what: String = "") {
        val now = System.currentTimeMillis()
        if (now - (typingSent[chatId] ?: 0) < 3_000) return
        typingSent[chatId] = now
        com.agani.syncup.live.Live.publish("pesu:$peerCode", org.json.JSONObject().put("kind", "typing").put("chat", chatId).put("what", what))
    }

    /** I sent it: the next typing is said at once (their typing bubble ends when the message reaches them). */
    fun typedAgain(chatId: Long) { typingSent.remove(chatId) }

    /** I stopped (emptied the box, left the chat): their "typing…" goes at once. */
    fun stopTyping(peerCode: String, chatId: Long) {
        if (typingSent.remove(chatId) == null) return
        com.agani.syncup.live.Live.publish("pesu:$peerCode", org.json.JSONObject().put("kind", "typing").put("chat", chatId).put("what", "stop"))
    }

    // ---- Talk → Groups (user, 3 Dec 2026): each People group is a group chat for its members on Talk (PesuGroups.kt)
    /** My People groups' chats (signed in only; a group shows once 2 of its members are on Talk). */
    val groups = mutableStateListOf<PesuGroupDto>()
    var groupsLoaded by mutableStateOf(false)
        private set
    /** The group chat on screen (0 = none): its pushes need no notification. */
    @Volatile var showingGroup = 0L
    /** The group chat on screen (main thread): the server's live messages and read marks go straight to it. */
    var openGroupThread: PesuGroupThread? = null

    /** Who's typing in a group chat: their account, what ("" typing, "recording"), until when. */
    data class GroupTyping(val account: Long, val what: String, val until: Long)
    /** group id → the latest one typing there. */
    val groupTyping = androidx.compose.runtime.mutableStateMapOf<Long, GroupTyping>()
    private val groupTypingSent = HashMap<Long, Long>()

    /** Groups with something unread (the Groups pill's count). */
    val unreadGroups: Int get() = groups.count { it.unread > 0 }

    /** The groups list (GET pesu/groups). Signed out there are none. An error to show, or null. */
    suspend fun refreshGroups(context: Context): String? {
        if (TokenStore(context).token() == null) {
            groups.clear()
            groupsLoaded = true
            return null
        }
        return runCatching {
            val o = groupGet(context, "pesu/groups")
            val list = groupGson.fromJson(o, PesuGroupsResponse::class.java)?.groups.orEmpty()
            groups.clear(); groups.addAll(list)
            groupsLoaded = true
            // Read here or on another phone: its notification goes.
            list.filter { it.unread == 0 }.forEach { clearGroupNotice(context, it.id) }
            null
        }.getOrElse { it.message }
    }

    /** Someone in [groupId]'s chat is typing ([from] = the relay's "acct:<id>"), recording, or stopped ("stop"). */
    fun onGroupTyping(groupId: Long, from: String, what: String) {
        val account = from.removePrefix("acct:").toLongOrNull() ?: return
        if (openGroupThread?.takeIf { it.groupId == groupId }?.me == account) return  // me, on another phone
        if (what == "stop") {
            if (groupTyping[groupId]?.account == account) groupTyping.remove(groupId)
            return
        }
        groupTyping[groupId] = GroupTyping(account, what, System.currentTimeMillis() + 6_000)
    }

    /** I'm typing (or recording, [what]) in [groupId]'s chat — said to its room at most every 3 s. */
    fun sendGroupTyping(groupId: Long, what: String = "") {
        val now = System.currentTimeMillis()
        if (now - (groupTypingSent[groupId] ?: 0) < 3_000) return
        groupTypingSent[groupId] = now
        com.agani.syncup.live.Live.publish("pg:$groupId", org.json.JSONObject().put("kind", "typing").put("group", groupId).put("what", what))
    }

    fun groupTypedAgain(groupId: Long) { groupTypingSent.remove(groupId) }

    fun stopGroupTyping(groupId: Long) {
        if (groupTypingSent.remove(groupId) == null) return
        com.agani.syncup.live.Live.publish("pg:$groupId", org.json.JSONObject().put("kind", "typing").put("group", groupId).put("what", "stop"))
    }

    /** A message in [groupId]'s chat from the server (live): to the chat on screen. */
    fun groupIncoming(groupId: Long, msg: PesuMessageDto) {
        openGroupThread?.takeIf { it.groupId == groupId }?.onLive(msg)
        if (groupTyping[groupId]?.account == msg.from?.account) groupTyping.remove(groupId)
    }

    fun groupDeleted(groupId: Long, id: Long) {
        openGroupThread?.takeIf { it.groupId == groupId }?.onDeleted(id)
    }

    /** [account] read [groupId]'s chat up to [upto] (live): "Seen by N" follows. */
    fun groupSeen(groupId: Long, account: Long, upto: Long) {
        openGroupThread?.takeIf { it.groupId == groupId }?.onSeen(account, upto)
    }

    /** Someone left (or was removed from) the group: their messages went — the open chat fetches again. */
    fun groupLeft(groupId: Long) {
        openGroupThread?.takeIf { it.groupId == groupId }?.reloadSoon()
    }

    /** A group chat's push (on a background thread): what to show, or null. Muted groups get none from the server. */
    suspend fun onGroupPush(context: Context, groupId: Long, what: String): PesuNotice? {
        init(context)
        pings++
        if (groupId == showingGroup || what != "message") return null
        if (TokenStore(context).token() == null) return null
        refreshGroups(context)
        refresh(context)
        val g = groups.firstOrNull { it.id == groupId } ?: return null
        val last = g.last
        if (g.muted || g.unread <= 0 || last == null || last.blocked || last.mine) return null
        val who = last.from?.name?.takeIf { it.isNotBlank() }
        return PesuNotice(groupId, g.name, (if (who != null) "$who: " else "") + preview(last), g.unread, group = true)
    }

    private fun setKey(context: Context, value: String?) {
        secure(context)?.edit()?.apply { if (value == null) remove(KEY) else putString(KEY, value) }?.apply()
    }

    /** A server call with whatever proves who this phone is; errors in the server's own words. */
    internal suspend fun <T> call(context: Context, block: suspend (auth: String?, key: String?) -> T): T {
        val token = TokenStore(context).token()
        try {
            return block(token?.let { "Bearer $it" }, key(context))
        } catch (e: HttpException) {
            val body = runCatching { JSONObject(e.response()?.errorBody()?.string().orEmpty()) }.getOrNull()
            val msg = body?.optString("error")?.takeIf { it.isNotBlank() }
            if (body?.optBoolean("off") == true) enabled = false
            throw PesuException(
                msg ?: if (e.code() >= 500) "Talk is having trouble. Please try again in a little while." else "Something went wrong. Please try again.",
                banned = body?.optBoolean("banned") == true, setup = body?.optBoolean("setup") == true, off = body?.optBoolean("off") == true,
            )
        } catch (e: IOException) {
            throw PesuException("No connection — check the internet and try again.")
        }
    }

    private fun took(context: Context, m: PesuMeDto?) {
        me = m
        if (m?.account == true) setKey(context, null)  // the account's now: the sign-in is enough
        // Remembered, so the Talk tile's count can be fetched as SyncUp opens (only when there's a Talk ID).
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("has_id", m != null).apply()
    }

    /**
     * The Talk tile's unread count, fetched as SyncUp comes to the front, Live connects or the config arrives
     * (user, 3 Dec 2026: "the Talk menu should always be live" — not only after opening Talk once).
     */
    fun refreshCount(context: Context) {
        val app = context.applicationContext
        if (!enabled) return
        // Not known yet (first run after an update): try once — "set up first" from the server remembers "no ID".
        val known = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("has_id", true)
        if (!known && me == null) return
        refreshSoon(app, 300)
    }

    /** Who this phone is on Pesu (null = not set up yet). Also brings an anonymous ID into a new sign-in. */
    suspend fun loadMe(context: Context): String? = runCatching {
        val r = call(context) { a, k -> ApiClient.service.pesuMe(a, k) }
        took(context, r.me)
        canFind = r.canFind
        loaded = true
        loadError = null
        null
    }.getOrElse { e ->
        if ((e as? PesuException)?.off == true) loaded = true
        loadError = e.message
        e.message
    }

    /** Signed in now with an anonymous ID still here: one call takes it into the account (MainActivity). */
    suspend fun joinAccountIfNeeded(context: Context) {
        init(context)
        if (key(context) != null && TokenStore(context).token() != null) loadMe(context)
    }

    /** Signed out: this phone's state is someone else's now. */
    fun signedOut() {
        me = null
        loaded = false
        chats.clear()
        requests.clear()
        groups.clear()
        groupTyping.clear()
        unread = 0
    }

    /** Make this phone's Pesu ID (18+ and the rules already agreed on screen). */
    suspend fun start(context: Context, name: String): String? = runCatching {
        val body = JsonObject().apply {
            addProperty("terms", true)
            com.agani.syncup.about.AboutYou.dob?.let { addProperty("date_of_birth", it) }
            addProperty("name", name.trim())
            addProperty("device_id", TokenStore(context).deviceId())
            DeviceRegistrar.deviceSecret(context)?.let { addProperty("device_secret", it) }
        }
        val r = call(context) { a, k -> ApiClient.service.pesuStart(a, k, body) }
        r.key?.let { setKey(context, it) }
        took(context, r.me)
        loaded = true
        com.agani.syncup.live.Live.reconnect()  // its Pesu room
        null
    }.getOrElse { it.message }

    suspend fun save(context: Context, name: String? = null, requestsFirst: Boolean? = null, findable: Boolean? = null): String? = runCatching {
        val body = JsonObject().apply {
            name?.let { addProperty("name", it.trim()) }
            requestsFirst?.let { addProperty("requests_first", it) }
            findable?.let { addProperty("findable", it) }
        }
        took(context, call(context) { a, k -> ApiClient.service.pesuSave(a, k, body) }.me)
        null
    }.getOrElse { it.message }

    /** The chat list and requests. */
    suspend fun refresh(context: Context): String? = runCatching {
        val r = call(context) { a, k -> ApiClient.service.pesuChats(a, k) }
        chats.clear(); chats.addAll(r.chats)
        requests.clear(); requests.addAll(r.requests)
        r.me?.let { took(context, it) }
        canFind = r.canFind
        unread = r.chats.sumOf { it.unread } + r.requests.size + r.groupUnread
        // Read here or on another phone: its notification goes (and the app icon's count with it).
        r.chats.filter { it.unread == 0 }.forEach { com.agani.syncup.push.ChatNotices.clearTalk(context, it.id) }
        null
    }.getOrElse { e ->
        if ((e as? PesuException)?.setup == true) took(context, null)
        e.message
    }

    /** Message a Pesu ID: the chat, or an error to show. */
    suspend fun startChat(context: Context, code: String, text: String): Result<PesuChatDto> = runCatching {
        // "SYNC-XS7Q-YZSC" or "XS7Q-YZSC": the server wants the ID itself.
        val body = JsonObject().apply { addProperty("to", com.agani.syncup.qr.Qr.codeOf(code)); if (text.isNotBlank()) addProperty("text", text.trim()) }
        // The server tells them at once (SyncUp Live) or with a push.
        call(context) { a, k -> ApiClient.service.pesuStartChat(a, k, body) }.chat ?: throw PesuException("Couldn't start the chat.")
    }

    /** Signed in: a request to someone found by email or phone. */
    suspend fun find(context: Context, q: String, text: String): Result<PesuChatDto> = runCatching {
        val body = JsonObject().apply { addProperty("q", q.trim()); if (text.isNotBlank()) addProperty("text", text.trim()) }
        call(context) { a, k -> ApiClient.service.pesuFind(a, k, body) }.chat ?: throw PesuException("Couldn't send the request.")
    }

    suspend fun chatAction(context: Context, id: Long, what: String, body: JsonObject = JsonObject()): String? = runCatching {
        call(context) { a, k -> ApiClient.service.pesuChatAction(a, k, id, what, body) }  // "accepted": the server tells them
        null
    }.getOrElse { it.message }

    suspend fun report(context: Context, id: Long, reason: String, note: String, alsoBlock: Boolean): String? =
        chatAction(context, id, "report", JsonObject().apply {
            addProperty("reason", reason); addProperty("note", note.trim()); addProperty("block", alsoBlock)
        })

    suspend fun block(context: Context, code: String, on: Boolean): String? = runCatching {
        call(context) { a, k -> ApiClient.service.pesuBlock(a, k, if (on) "block" else "unblock", JsonObject().apply { addProperty("code", code) }) }
        null
    }.getOrElse { it.message }

    suspend fun blocked(context: Context): Result<List<PesuPersonDto>> = runCatching {
        call(context) { a, k -> ApiClient.service.pesuBlocked(a, k) }.blocked
    }

    /** Delete this Pesu ID with every chat it's in. */
    suspend fun deleteMe(context: Context): String? = runCatching {
        call(context) { a, k -> ApiClient.service.pesuDelete(a, k) }
        setKey(context, null)
        signedOut()
        loaded = true
        com.agani.syncup.live.Live.reconnect()
        null
    }.getOrElse { it.message }

    /** A Pesu push arrived (on a background thread): what to show, or null when nothing needs a notification. */
    suspend fun onPush(context: Context, chatId: Long, what: String): PesuNotice? {
        init(context)
        pings++
        if (chatId == showingChat || (showingList && what != "message")) return null
        if (TokenStore(context).token() == null && key(context) == null) return null
        refresh(context)
        val chat = (chats + requests).firstOrNull { it.id == chatId } ?: return null
        if (chat.blocked) return null
        val who = chat.peer.label
        return when (what) {
            "request" -> PesuNotice(chatId, who, "wants to chat: ${preview(chat.last)}", maxOf(1, chat.unread))
            "accepted" -> PesuNotice(chatId, who, "accepted your request")
            else -> if (chat.unread > 0) PesuNotice(chatId, who, preview(chat.last), chat.unread) else null
        }
    }

    fun preview(m: PesuMessageDto?): String = when {
        m == null -> "New chat"
        m.text.isNotBlank() -> m.text.take(120)
        m.media?.kind == "video" -> "🎬 Video"
        m.media?.kind == "audio" -> "🎤 Voice note"
        m.media?.kind == "file" -> "📄 " + (m.media.name ?: "File")
        m.media != null -> "📷 Photo"
        else -> "New message"
    }
}

/** A notification to show for a Pesu push. [group]: [chatId] is a People group's chat (Talk → Groups). */
data class PesuNotice(val chatId: Long, val title: String, val text: String, val count: Int = 1, val group: Boolean = false)

/**
 * One Pesu chat on screen: its messages (newest page first, older on scrolling up), sending text, photos, videos and
 * voice notes (straight to Cloudinary with the server's signature, then sent), and its own state.
 */
class PesuThread(private val context: Context, val chatId: Long, start: PesuChatDto?) {
    val messages = mutableStateListOf<PesuMessageDto>()
    /** My message on its way (a clock), or that couldn't go (tap to try again). */
    data class Pending(val key: Long, val text: String, val atMs: Long, val failed: Boolean = false)
    val pending = mutableStateListOf<Pending>()
    private val rowKeys = HashMap<Long, String>()
    private var nextKey = 1L
    /** The newest id fetched from the server (live messages don't move it, so none in between is missed). */
    private var fetchedUpto = 0L

    /** A list row's key: a sent message keeps the one it had while sending (no flicker). */
    fun rowKey(m: PesuMessageDto): String = rowKeys[m.id] ?: "m${m.id}"
    var chat by mutableStateOf(start)
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loadingOlder by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** An upload going up: 0..1, or null. */
    var uploading by mutableStateOf<Float?>(null)
        private set
    var uploadWhat by mutableStateOf("")
        private set

    private fun add(list: List<PesuMessageDto>) {
        val have = messages.mapTo(HashSet()) { it.id }
        val fresh = list.filter { it.id !in have }
        if (fresh.isEmpty()) return
        // Mine, now on the server: it takes the place of its "sending" row.
        for (m in fresh) if (m.mine && m.media == null) {
            pending.firstOrNull { !it.failed && it.text == m.text.trim() }?.let { p ->
                rowKeys[m.id] = "p${p.key}"
                pending.remove(p)
            }
        }
        if (fresh.any { !it.mine }) Pesu.typingUntil.remove(chatId)  // their message is here: the typing bubble becomes it
        messages.addAll(fresh)
        messages.sortBy { it.id }
    }

    suspend fun refresh() {
        runCatching {
            val after = fetchedUpto.takeIf { it > 0 }
            Pesu.call(context) { a, k -> ApiClient.service.pesuThread(a, k, chatId, after = after) }
        }.onSuccess { d ->
            d.chat?.let { c -> chat = c.copy(peerRead = maxOf(c.peerRead, chat?.peerRead ?: 0)) }
            if (!loaded) hasMore = d.hasMore
            add(d.messages)
            d.messages.maxOfOrNull { it.id }?.let { fetchedUpto = maxOf(fetchedUpto, it) }
            loaded = true
            error = null
            // Reading marks them read on the server, which tells them at once (their ✓✓).
        }.onFailure { error = it.message }
    }

    /** The server's live message for this chat (mine from another phone, or theirs) — or a changed one. */
    fun onLive(msg: PesuMessageDto) {
        if (!loaded) return
        val i = messages.indexOfFirst { it.id == msg.id }
        if (i >= 0) messages[i] = msg else add(listOf(msg))
    }

    /** A message deleted (by them, or by me on another phone): gone here too. */
    fun onDeleted(id: Long) {
        messages.removeAll { it.id == id }
    }

    /** Change my message's words. An error to show, or null. */
    suspend fun edit(m: PesuMessageDto, text: String): String? = runCatching {
        val r = Pesu.call(context) { a, k ->
            ApiClient.service.pesuMessageChange(a, k, chatId, m.id, "edit", JsonObject().apply { addProperty("text", text.trim()) })
        }
        r.getAsJsonObject("message")?.let { onLive(com.google.gson.Gson().fromJson(it, PesuMessageDto::class.java)) }
        null
    }.getOrElse { it.message ?: "Couldn't change it." }

    /** Delete my message for both of us, for good. An error to show, or null. */
    suspend fun delete(m: PesuMessageDto): String? = runCatching {
        Pesu.call(context) { a, k -> ApiClient.service.pesuMessageChange(a, k, chatId, m.id, "delete", JsonObject()) }
        onDeleted(m.id)
        null
    }.getOrElse { it.message ?: "Couldn't delete it." }

    /** They've read up to [upto]: ✓✓ at once. */
    fun onSeen(upto: Long) {
        chat = chat?.let { it.copy(peerRead = maxOf(it.peerRead, upto)) }
    }

    suspend fun loadOlder() {
        if (loadingOlder || !hasMore) return
        val first = messages.firstOrNull()?.id ?: return
        loadingOlder = true
        runCatching { Pesu.call(context) { a, k -> ApiClient.service.pesuThread(a, k, chatId, before = first) } }
            .onSuccess { d ->
                add(d.messages)
                if (fetchedUpto == 0L) d.messages.maxOfOrNull { it.id }?.let { fetchedUpto = it }
                hasMore = d.hasMore
            }
        loadingOlder = false
    }

    // The server sends it on over SyncUp Live itself (and a push for phones that aren't open).
    private suspend fun post(body: JsonObject): String? = runCatching {
        val r = Pesu.call(context) { a, k -> ApiClient.service.pesuSend(a, k, chatId, body) }
        r.message?.let { add(listOf(it)) }
        r.chat?.let { c -> chat = c.copy(peerRead = maxOf(c.peerRead, chat?.peerRead ?: 0)) }
        null
    }.getOrElse { it.message ?: "Couldn't send it." }

    /** My message, shown at once (a clock until the server has it); then [deliver] it. */
    fun queue(text: String): Pending = Pending(nextKey++, text.trim(), System.currentTimeMillis()).also { pending += it }

    /** Send a queued message. An error to show (it stays, marked "not sent"), or null. */
    suspend fun deliver(p: Pending): String? {
        // Their "typing…" stays until this message reaches them — then it becomes the message (no gap). Typing
        // again later is said at once.
        Pesu.typedAgain(chatId)
        val err = post(JsonObject().apply { addProperty("text", p.text) })
        val i = pending.indexOfFirst { it.key == p.key }
        if (i >= 0) { if (err != null) pending[i] = p.copy(failed = true) else pending.removeAt(i) }
        return err
    }

    suspend fun retry(p: Pending): String? {
        val i = pending.indexOfFirst { it.key == p.key }
        if (i < 0) return null
        val again = p.copy(failed = false, atMs = System.currentTimeMillis())
        pending[i] = again
        return deliver(again)
    }

    suspend fun accept(): String? = Pesu.chatAction(context, chatId, "accept").also { err ->
        if (err == null) refresh()  // the server tells them at once
    }

    /**
     * A photo (made smaller first), a video or an audio file from the phone, or a recorded voice note ([file]): signed
     * by the server, uploaded to Cloudinary, then sent with [caption].
     */
    suspend fun sendMedia(kind: String, uri: Uri?, file: File?, caption: String): String? {
        uploadWhat = uploadWord(kind)
        uploading = 0f
        try {
            val body = uploadTalkMedia(context, kind, uri, file, caption) { uploading = it }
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
}

/** What's going up, in words ("Sending the photo…"). */
internal fun uploadWord(kind: String): String = when (kind) { "image" -> "photo"; "video" -> "video"; "file" -> "file"; else -> "voice note" }

/**
 * A photo (made smaller first), a video or an audio file from the phone, or a recorded voice note ([file]): signed by
 * the server, uploaded to Cloudinary — the message body to send ({text: [caption], media: {kind, result}}), for a 1:1
 * chat or a group chat. Throws [PesuException] / [CloudException] with words to show.
 */
internal suspend fun uploadTalkMedia(context: Context, kind: String, uri: Uri?, file: File?, caption: String, progress: (Float) -> Unit): JsonObject {
    val source = when {
        kind == "image" && uri != null -> {
            val bytes = withContext(Dispatchers.IO) { ChatConversation.shrink(context, uri) } ?: throw PesuException("Couldn't read that photo.")
            UploadSource.stream(context, "photo.jpg", "image/jpeg", bytes.size.toLong()) { ByteArrayInputStream(bytes) }
        }
        file != null -> UploadSource.stream(context, file.name, "audio/mp4", file.length()) { file.inputStream() }
        uri != null -> UploadSource.of(context, uri)
        else -> throw PesuException("Nothing to send.")
    }
    val signed = Pesu.call(context) { a, k ->
        ApiClient.service.pesuMedia(a, k, JsonObject().apply { addProperty("kind", kind); addProperty("name", source.name) })
    }
    if (source.size > signed.maxBytes) throw PesuException("That's too big to send (up to ${signed.maxBytes / (1024 * 1024)} MB).")
    val result = CloudHttp.upload(signed.url, signed.params, source) { sent ->
        if (source.size > 0) progress((sent.toFloat() / source.size).coerceIn(0f, 1f))
    }
    return JsonObject().apply {
        addProperty("text", caption.trim())
        add("media", JsonObject().apply {
            addProperty("kind", kind)
            add("result", JsonParser.parseString(result.toString()))
        })
    }
}
