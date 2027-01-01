package com.agani.syncup.live

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agani.syncup.chat.ChatEvents
import com.agani.syncup.chat.ChatLive
import com.agani.syncup.chat.ChatMessageDto
import com.agani.syncup.pesu.PesuMessageDto
import com.agani.syncup.devices.MyDevices
import com.agani.syncup.pesu.Pesu
import com.agani.syncup.sync.BrowserSync
import com.agani.syncup.sync.SyncPingWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/** A banner the admin sent to every open app (Live page in the console): at the top or [full] screen, for [seconds]
 *  (anyone can close it sooner). Not kept: it's for now. */
data class LiveBanner(val id: Long, val title: String, val text: String, val link: String, val full: Boolean = false, val seconds: Int = 5,
                      /** A picture (full screen only). */
                      val image: String = "")

/**
 * Where SyncUp Live's messages go (the features themselves stay as they were — this only nudges them):
 *  - "chat" in acct:<me> or agents → the chat with admin / support inbox; from the server, the message itself or
 *    read receipts (shown at once); "chat-typing" → "typing…" there;
 *  - "pesu" in pesu:<me> → Talk (Pesu): from the server, the message itself / "seen"; open screens look again (and
 *    the tile's count, if no Talk screen is open);
 *  - "typing" in pesu:<me> → "typing…" / "recording a voice note…" / stopped, in that chat;
 *  - "pesu" / "typing" in pg:<group> → a People group's Talk chat (Talk → Groups): its messages, read marks, typing;
 *  - "call" in pesu:<me> (Talk), acct:<me> and agents (SyncUp Support) → a call rings, or is over — calls/Calls.kt;
 *  - "dev" in acct:<me> → my other devices (remote, send to my device) — devices/MyDevices.kt;
 *  - "sync" in acct:<me> → another of my devices changed something: fetch it now;
 *  - "banner" / "config" in all → the admin's banner, or a switch changed (fetch the config now).
 * Share and the Together activities listen to their own "room:…" rooms with [Live.on].
 */
object LiveRoutes {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = com.google.gson.Gson()
    private var started = false
    private lateinit var app: Context

    var banner by mutableStateOf<LiveBanner?>(null)
    /** MainActivity: fetch the server's config again (an admin switch changed). */
    var onConfig: (() -> Unit)? = null
    /** MainActivity: fetch the signed-in account again (its date of birth or gender changed — the admin, or another phone). */
    var onAccount: (() -> Unit)? = null

    fun start(application: Application) {
        if (started) return
        started = true
        app = application
        Live.init(app)
        MyDevices.init(application)
        com.agani.syncup.calls.Calls.init(app)  // Talk calls: ringing and the calls themselves
        Live.onConnected {
            MyDevices.roll()
            Pesu.refreshCount(app)  // the Talk tile's count, now and after every reconnect
        }
        // Coming to the front: the Talk tile's count is fetched again (things may have happened meanwhile).
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) { Pesu.refreshCount(app) }
        })
        Live.on { m ->
            val kind = m.data.optString("kind")
            when {
                kind == "chat" && (m.room == "agents" || m.room.startsWith("acct:")) -> {
                    // From the server (only it can sign "server"): the message itself, or read receipts — shown at once.
                    val account = if (m.room == "agents") m.data.optLong("account").takeIf { it > 0 } else null
                    val msg = m.data.optJSONObject("msg")
                    val read = m.data.has("read")
                    val changed = m.data.has("edited") || m.data.has("deleted")
                    if (m.from == "server") {
                        msg?.let { o -> runCatching { gson.fromJson(o.toString(), ChatMessageDto::class.java) }.getOrNull()
                            ?.let { ChatEvents.live(ChatLive.Message(account, it)) } }
                        if (read) ChatEvents.live(ChatLive.Read(account, m.data.optLong("read")))
                        m.data.optJSONObject("edited")?.let { o -> runCatching { gson.fromJson(o.toString(), ChatMessageDto::class.java) }.getOrNull()
                            ?.let { ChatEvents.live(ChatLive.Edited(account, it)) } }
                        if (m.data.has("deleted")) ChatEvents.live(ChatLive.Deleted(account, m.data.optLong("deleted")))
                    }
                    if ((!read && !changed) || m.from != "server") ChatEvents.received()  // lists, counts, and marking it read
                }
                kind == "chat-typing" && (m.room == "agents" || m.room.startsWith("acct:")) -> {
                    val account = if (m.room == "agents") m.data.optLong("account").takeIf { it > 0 } else null
                    ChatEvents.live(ChatLive.Typing(account, m.data.optBoolean("stop")))
                }
                kind == "pesu" && m.room.startsWith("pesu:") -> {
                    val what = m.data.optString("what")
                    if (m.from == "server") {
                        val chatId = m.data.optLong("chat")
                        m.data.optJSONObject("msg")?.let { o -> runCatching { gson.fromJson(o.toString(), PesuMessageDto::class.java) }.getOrNull()
                            ?.let { Pesu.incoming(chatId, it) } }
                        if (what == "seen") {
                            Pesu.seen(chatId, m.data.optLong("upto"))
                            return@on  // read receipts change nothing else
                        }
                        if (what == "battery") {
                            // Their battery changed (TalkBattery): only the open chat's header follows.
                            val b = m.data.optJSONObject("battery")?.let { o -> runCatching { gson.fromJson(o.toString(), com.agani.syncup.pesu.PesuBatteryDto::class.java) }.getOrNull() }
                            Pesu.battery(chatId, b)
                            return@on
                        }
                        if (what == "deleted") Pesu.deleted(chatId, m.data.optLong("id"))
                        if (what == "peer_deleted") {
                            Pesu.peerDeleted(chatId, m.data.optLong("id"))
                            return@on  // my message stays, marked — nothing else changes
                        }
                        if (what == "reacted") {
                            Pesu.reacted(chatId, m.data.optLong("id"), reactionsJson(m.data.optJSONArray("reactions")))
                            if (Pesu.showingChat == 0L) Pesu.ping()  // the list's "reacted ❤️ to …" line
                            return@on
                        }
                        if (what == "edited" || what == "deleted") {
                            if (Pesu.showingChat == 0L) Pesu.ping()  // the list's last message may have changed
                            return@on
                        }
                    }
                    Pesu.ping()
                    // Nothing of Talk on screen: still keep the tile's count right (one fetch after a burst).
                    if (Pesu.showingChat == 0L && !Pesu.showingList) Pesu.refreshSoon(app)
                }
                // Calls (Talk, and with SyncUp Support): ringing, answered (here or on another device), over — only the
                // server says so. Support calls come to the account, and to every support agent.
                kind == "call" && (m.room.startsWith("pesu:") || m.room.startsWith("acct:") || m.room == "agents") && m.from == "server" -> m.data.optJSONObject("call")?.let { o ->
                    runCatching { gson.fromJson(o.toString(), com.agani.syncup.calls.CallDto::class.java) }.getOrNull()?.let { com.agani.syncup.calls.Calls.onCall(it) }
                }
                kind == "typing" && m.room.startsWith("pesu:") -> Pesu.typing(m.data.optLong("chat"), m.data.optString("what"))
                // Talk → Groups: a People group's chat ("pg:<id>"). From the server, the message itself (shows at once),
                // a change, a deletion, someone's read mark ("Seen by N"), or someone left; phones say they're typing.
                kind == "pesu" && m.room.startsWith("pg:") -> {
                    val groupId = m.data.optLong("group")
                    if (m.from == "server") {
                        when (m.data.optString("what")) {
                            "message", "edited" -> m.data.optJSONObject("msg")?.let { o ->
                                runCatching { gson.fromJson(o.toString(), PesuMessageDto::class.java) }.getOrNull()?.let { Pesu.groupIncoming(groupId, it) }
                            }
                            "deleted" -> Pesu.groupDeleted(groupId, m.data.optLong("id"))
                            "reacted" -> {
                                Pesu.groupReacted(groupId, m.data.optLong("id"), reactionsJson(m.data.optJSONArray("reactions")))
                                return@on
                            }
                            "seen" -> {
                                Pesu.groupSeen(groupId, m.data.optLong("account"), m.data.optLong("upto"))
                                return@on  // read marks change nothing else
                            }
                            "left" -> Pesu.groupLeft(groupId)
                        }
                    }
                    Pesu.ping()
                    // No Talk screen open: still keep the tile's count right.
                    if (Pesu.showingGroup == 0L && Pesu.showingChat == 0L && !Pesu.showingList) Pesu.refreshSoon(app)
                }
                kind == "typing" && m.room.startsWith("pg:") -> Pesu.onGroupTyping(m.data.optLong("group"), m.from, m.data.optString("what"))
                kind == "dev" && m.room.startsWith("acct:") -> MyDevices.handle(m)
                kind == "sync" && m.room.startsWith("acct:") -> fetchSynced(m.data.optString("what"))
                // People (Settings → People): a request, a group or a share changed for me — fetch People again.
                kind == "people" && m.room.startsWith("acct:") -> com.agani.syncup.people.People.onLive(app)
                // I joined a group: my ticket's rooms (its Talk chat) change.
                kind == "live" && m.room.startsWith("acct:") && m.data.optString("what") == "rooms" -> Live.reconnect()
                kind == "banner" && m.room == "all" -> banner = LiveBanner(
                    m.data.optLong("id", System.currentTimeMillis()), m.data.optString("title"), m.data.optString("text"), m.data.optString("link"),
                    full = m.data.optString("style") == "full", seconds = m.data.optInt("seconds", 5).coerceIn(1, 60),
                    image = m.data.optString("image").takeIf { it.startsWith("https://") }.orEmpty(),
                )
                kind == "config" && m.room == "all" -> onConfig?.invoke()
            }
        }
    }

    // ------------------------------------------------------------------ instant sync between my devices
    /** I just uploaded changes of [what]: my other open devices fetch them now (pushes still cover the rest). */
    fun synced(what: String) {
        val room = Live.rooms.firstOrNull { it.startsWith("acct:") } ?: return
        Live.publish(room, JSONObject().put("kind", "sync").put("what", what))
    }

    private fun fetchSynced(what: String) {
        when (what) {
            "browser" -> BrowserSync.requestSync(0)
            "calendar", "wellbeing", "shopping" -> SyncPingWorker.enqueue(app, what)
            // Date of birth / gender changed (user, 3 Dec 2026): Talk switches on or off with it, Cycle follows.
            "account" -> {
                onAccount?.invoke()
                Pesu.refreshCount(app)
            }
        }
    }
}

/** A message's reactions, as the server sends them live. */
private fun reactionsJson(a: org.json.JSONArray?): List<com.agani.syncup.pesu.PesuReactionDto> =
    a?.let { runCatching { com.google.gson.Gson().fromJson(it.toString(), Array<com.agani.syncup.pesu.PesuReactionDto>::class.java).toList() }.getOrNull() }.orEmpty()
