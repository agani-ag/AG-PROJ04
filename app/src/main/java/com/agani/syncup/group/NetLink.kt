package com.agani.syncup.group

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.Os
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agani.syncup.BuildConfig
import com.agani.syncup.live.Live
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Something a group sends. Nearby's [Payload] for phones nearby, and the same bytes (or file) for phones far away —
 * one id, so the modes needn't know who is where.
 */
internal class GroupPayload private constructor(
    val nearby: Payload,
    val bytes: ByteArray?,
    val file: ParcelFileDescriptor?,
    /** Part of something big (a song, a video, a photo): it waits its turn, and its arrival is reported. */
    val bulk: Boolean,
) {
    val id: Long get() = nearby.id

    companion object {
        fun message(bytes: ByteArray, bulk: Boolean) = GroupPayload(Payload.fromBytes(bytes), bytes, null, bulk)
        fun stream(bytes: ByteArray) = GroupPayload(Payload.fromStream(java.io.ByteArrayInputStream(bytes)), bytes, null, bulk = true)
        fun file(pfd: ParcelFileDescriptor) = GroupPayload(Payload.fromFile(pfd), null, pfd, bulk = true)
    }
}

/** A file coming in: Nearby's own ([payload]) or, from far away, a [file] in SyncUp's cache. */
internal class GroupInFile(val id: Long, val size: Long, val payload: Payload? = null, val file: File? = null)

/** The host's "invite people from far away". */
enum class FarState { OFF, CONNECTING, ON, TROUBLE }

/**
 * A SyncUp Group's far-away side (user, 1 Jan 2027: a group should also work over the internet, or on the same
 * Wi-Fi). [GroupLink] keeps one group whoever is where; this brings in the phones that aren't nearby:
 *
 *  • The host opens the group on the SyncUp Live relay under a 6-letter code; guests come with the code, its QR or
 *    its link. Both phones show the same 4 digits and the host accepts, as nearby.
 *  • Everything is sealed between the phones ([NetCrypto]); the relay only passes it on and keeps nothing.
 *  • On the same Wi-Fi the guest then connects straight to the host's phone: quick, and no internet used. If that
 *    line drops, what was on its way carries on over the relay.
 *  • A dropped connection comes back by itself (another network too), without asking the host again; a file that was
 *    half way carries on from there.
 *
 * An "endpoint" here is "net:<number>", beside Nearby's ids. [Listener] is called on the main thread.
 */
internal object NetLink {
    interface Listener {
        /** Host: someone wants in (both phones show [digits]). */
        fun onAsked(ep: String, token: String, name: String, digits: String)
        /** Host: they're in — accepted, or back after a drop. */
        fun onMember(ep: String, token: String, name: String)
        /** Guest: the group answered. */
        fun onHost(ep: String, host: String, group: String, digits: String)
        /** Guest: in the group (or back in it). */
        fun onIn(ep: String)
        /** Guest: no — [why] says it. The group or the asking is over. */
        fun onOver(why: Over)
        /** That phone dropped. Guest: coming back by itself. */
        fun onGone(ep: String)
        /** That phone is reached straight (the same Wi-Fi), or over the internet. */
        fun onWay(ep: String, direct: Boolean)
        fun onBytes(ep: String, bytes: ByteArray, arrivedNs: Long)
        fun onFile(ep: String, file: GroupInFile)
        fun onTransfer(ep: String, update: PayloadTransferUpdate)
        /** This phone went over to mobile data, or back to Wi-Fi ([mobile]). */
        fun onMobile()
    }

    enum class Over { NO_GROUP, FULL, CLOSED, DECLINED, REMOVED, ENDED, OFFLINE }

    private const val TAG = "GroupNet"
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val CODE_LENGTH = 6
    private const val FOLDER = "group_in"
    /** The relay cuts off a flood at 8 MB a second; this is plenty for a film. */
    private const val RELAY_RATE = 3L * 1024 * 1024
    private const val TICK_MS = 2_000L
    private const val MAX_LINE_FRAME = 200 * 1024
    /** A phone that dropped has this long to come back for its unfinished files. */
    private const val PARK_MS = 120_000L
    /** Guest: the host, in [parked]. */
    private const val HOST = "host"

    private lateinit var app: Context
    lateinit var listener: Listener
    private val main = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val random = SecureRandom()
    private val http = OkHttpClient.Builder().dns(com.agani.syncup.live.RelayDns).connectTimeout(5, TimeUnit.SECONDS).pingInterval(12, TimeUnit.SECONDS).build()

    // ------------------------------------------------------------------ what the screens show
    /** Host: the group's code, while people can come from far away. */
    var code by mutableStateOf<String?>(null)
        private set
    var state by mutableStateOf(FarState.OFF)
        private set
    /** Why it isn't working (with [FarState.TROUBLE]). */
    var trouble by mutableStateOf("")
        private set
    /** This phone is on mobile data, not Wi-Fi (known while a group is open to people anywhere, or joined that way). */
    var mobile by mutableStateOf(false)
        private set
    /** Host: new people can join with the code. Off: those already in stay, and come back after a drop. */
    var inviting by mutableStateOf(true)

    // ------------------------------------------------------------------ inside
    private enum class Side { NONE, HOST, GUEST }

    /** One other phone: on the host, a guest; on a guest, the host. */
    private class Peer(val no: Int, @Volatile var relayId: Int) {
        val ep = "net:$no"
        // joining
        var keys: java.security.KeyPair? = null
        var nonce = ByteArray(0)
        var commitment: ByteArray? = null
        @Volatile var session: NetCrypto.Session? = null
        var token = ""
        var name = ""
        /** Accepted: a member. */
        @Volatile var inGroup = false
        // the two ways
        @Volatile var relayOn = true
        lateinit var relayOut: NetSealer
        lateinit var relayIn: NetOpener
        lateinit var lineOut: NetSealer
        lateinit var lineIn: NetOpener
        @Volatile var line: Line? = null
        lateinit var inbox: NetInbox
    }

    /** A straight line on the same Wi-Fi. */
    private class Line(val peer: Peer, val socket: Socket, val out: DataOutputStream) {
        lateinit var pipe: NetPipe
    }

    /** The unfinished files of a phone that dropped: what it was getting ([left]) and sending ([inbox]). */
    private class Parked(val ep: String, val left: List<NetPipe.Left>, val inbox: NetInbox)

    @Volatile private var side = Side.NONE
    /** Goes up each time a group is opened, joined or left: late answers from an earlier one are ignored. */
    @Volatile private var run = 0
    private val numbers = AtomicInteger(0)
    private val peers = ConcurrentHashMap<Int, Peer>()
    /** By the phone's token ([HOST] on a guest), until it's back. */
    private val parked = ConcurrentHashMap<String, Parked>()
    /** Held while a phone changes ways or goes, so nothing it was getting is lost in between. */
    private val moving = Any()
    private var hostKey = ""
    private var joining = ""
    private var myToken = ""
    private var myName = ""
    private var groupName: () -> String = { "" }
    private var groupFull: () -> Boolean = { false }

    @Volatile private var socket: WebSocket? = null
    /** Guest: the relay says the host's phone is there. */
    @Volatile private var opened = false
    private var attempts = 0
    private var retry: Job? = null
    private var ticker: Job? = null
    private val sealing = Any()
    private var relayPipe: NetPipe? = null

    /** Host: the key for what goes to everyone at once. */
    private var groupKey = ByteArray(0)
    private var groupOut: NetSealer? = null
    /** Guest: the same, for reading it. */
    @Volatile private var groupIn: NetOpener? = null
    /** Host: who was let in once → the secret that lets them back in. */
    private val resume = ConcurrentHashMap<String, ByteArray>()
    /** Guest: my secret for coming back. */
    @Volatile private var myResume: ByteArray? = null

    private var server: ServerSocket? = null
    private var network: ConnectivityManager.NetworkCallback? = null
    @Volatile private var onNetwork: Network? = null

    fun init(context: Context, listener: Listener) {
        app = context.applicationContext
        this.listener = listener
        io.launch { File(app.cacheDir, FOLDER).deleteRecursively() }
    }

    fun isFar(ep: String): Boolean = ep.startsWith("net:")

    /** Reached straight on the same Wi-Fi right now. */
    fun isDirect(ep: String): Boolean = peer(ep)?.line != null

    private fun peer(ep: String): Peer? = ep.removePrefix("net:").toIntOrNull()?.let { peers[it] }

    /** The letters of a typed group code, or null when it can't be one. */
    fun codeOf(typed: String): String? =
        com.agani.syncup.qr.Qr.codeOf(typed).takeIf { it.length == CODE_LENGTH && it.all { c -> c in ALPHABET } }

    // ================================================================== opening and closing
    /** Host: let people come from far away. [name] the group's, [full] no more places. */
    fun open(token: String, name: String, group: () -> String, full: () -> Boolean) {
        if (side != Side.NONE) return
        begin(Side.HOST, token, name)
        groupName = group
        groupFull = full
        inviting = true
        hostKey = NetCrypto.hex(NetCrypto.randomBytes(16))
        groupKey = NetCrypto.randomBytes(16)
        groupOut = NetSealer(groupKey)
        newCode()
        state = FarState.CONNECTING
        serve()
        connect()
    }

    private fun newCode() {
        joining = (1..CODE_LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        main.post { if (side == Side.HOST) code = joining }
    }

    /** Guest: ask to join the group with this code. */
    fun join(groupCode: String, token: String, name: String) {
        if (side != Side.NONE) close()
        begin(Side.GUEST, token, name)
        joining = groupCode
        connect()
    }

    private fun begin(s: Side, token: String, name: String) {
        run++
        side = s
        myToken = token
        myName = name
        attempts = 0
        opened = false
        relayPipe = NetPipe("relay", ::writeRelay, { socket?.queueSize() ?: 0L }, RELAY_RATE, reports(direct = false))
        ticker = io.launch {
            while (isActive) {
                delay(TICK_MS)
                peers.values.forEach { p -> p.line?.pipe?.say(listOf(p.no), NetWire.control(JSONObject().put("t", "tick"))) }
            }
        }
        watchNetwork()
    }

    /** Left, or ended for everyone ([end], host). */
    fun close(end: Boolean = false) {
        if (side == Side.NONE) return
        run++
        side = Side.NONE
        retry?.cancel()
        ticker?.cancel()
        socket?.let { ws ->
            if (end) ws.send("""{"t":"end"}""")
            ws.close(1000, "bye")
        }
        socket = null
        relayPipe?.close()
        relayPipe = null
        peers.values.forEach { drop(it) }
        peers.clear()
        parked.values.forEach { w -> w.left.forEach { it.forget() }; w.inbox.clear() }
        parked.clear()
        resume.clear()
        myResume = null
        groupIn = null
        groupOut = null
        runCatching { server?.close() }
        server = null
        network?.let { n -> runCatching { app.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(n) } }
        network = null
        onNetwork = null
        mobile = false
        code = null
        state = FarState.OFF
        trouble = ""
    }

    private fun drop(p: Peer) {
        p.line?.let { l -> l.pipe.close(); runCatching { l.socket.close() } }
        p.line = null
        if (p.session != null) p.inbox.clear()
    }

    /** Is there a group with this code right now? (the code typed in SyncUp's search) */
    suspend fun exists(groupCode: String): Boolean = runCatching {
        val (url, ticket) = address(groupCode)
        val request = Request.Builder().url(url.replaceFirst("ws", "http") + "?ticket=" + URLEncoder.encode(ticket, "UTF-8")).build()
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { r -> r.isSuccessful && JSONObject(r.body?.string().orEmpty()).optBoolean("open") }
        }
    }.getOrDefault(false)

    // ================================================================== the relay
    /** The relay's address for this group, and a ticket to it. */
    private suspend fun address(groupCode: String): Pair<String, String> {
        if (BuildConfig.DEBUG) {
            // Testing against a relay on the PC: its address and a ticket, put there with adb.
            val f = File(app.filesDir, "group_relay.txt")
            if (f.exists()) f.readLines().let { return it[0].trim() + "/group/" + groupCode to it[1].trim() }
        }
        val t = Live.ticket(app)
        if (t.url.isBlank() || t.ticket.isBlank()) error("not set up")
        return t.url.removeSuffix("/").removeSuffix("/live") + "/group/" + groupCode to t.ticket
    }

    private fun connect() {
        val mine = run
        retry?.cancel()
        retry = io.launch {
            val (url, ticket) = runCatching { address(joining) }.getOrElse {
                if (mine == run) again(mine, "No internet connection.")
                return@launch
            }
            if (mine != run) return@launch
            val role = if (side == Side.HOST) "host&key=$hostKey" else "guest"
            val request = runCatching {
                Request.Builder().url(url + "?ticket=" + URLEncoder.encode(ticket, "UTF-8") + "&role=" + role).build()
            }.getOrNull() ?: return@launch
            onNetwork = app.getSystemService(ConnectivityManager::class.java).activeNetwork
            socket = http.newWebSocket(request, Ears(mine))
        }
    }

    /** Host: "Try again" on the invite. */
    fun retryNow() {
        if (side != Side.HOST || socket != null) return
        attempts = 0
        state = FarState.CONNECTING
        trouble = ""
        connect()
    }

    /** Try again a little later: 1 s, 2 s, 4 s… up to 10 s. */
    private fun again(mine: Int, why: String) {
        if (mine != run) return
        val wait = (1_000L shl attempts.coerceAtMost(4)).coerceAtMost(10_000L)
        attempts++
        main.post {
            if (mine != run) return@post
            if (side == Side.HOST && attempts >= 3) {
                state = FarState.TROUBLE
                trouble = why
            }
        }
        // Still asking to join, and no way through: say so instead of trying for ever.
        if (side == Side.GUEST && myResume == null && attempts >= 5) return over(mine, Over.OFFLINE)
        retry = io.launch {
            delay(wait)
            if (mine == run) connect()
        }
    }

    private fun over(mine: Int, why: Over) {
        main.post { if (mine == run) listener.onOver(why) }
    }

    private class Ears(private val mine: Int) : WebSocketListener() {
        private fun old(ws: WebSocket) = mine != run || (socket != null && socket !== ws)

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (!old(webSocket)) runCatching { onRelayText(JSONObject(text), mine) }.onFailure { Log.w(TAG, "relay message", it) }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            val arrived = System.nanoTime()
            if (!old(webSocket)) runCatching { onFrame(bytes.toByteArray(), arrived) }.onFailure { Log.w(TAG, "relay frame", it) }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (old(webSocket)) return
            when {
                code == 4003 && side == Side.GUEST -> over(mine, if (myResume == null) Over.DECLINED else Over.REMOVED)
                code == 4010 && side == Side.GUEST -> over(mine, Over.ENDED)
                else -> lost(mine)
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (old(webSocket)) return
            val status = response?.code
            if (BuildConfig.DEBUG) Log.d(TAG, "relay lost: $status ${t.javaClass.simpleName}")
            when {
                side == Side.GUEST && status == 404 -> over(mine, if (myResume == null) Over.NO_GROUP else Over.ENDED)
                side == Side.GUEST && status == 403 -> over(mine, Over.FULL)
                // That code is someone else's group already: another one.
                side == Side.HOST && status == 409 && !opened -> {
                    socket = null
                    newCode()
                    connect()
                }
                // A relay from before groups.
                side == Side.HOST && status == 404 -> main.post {
                    if (mine == run) {
                        socket = null
                        state = FarState.TROUBLE
                        trouble = "Inviting people from far away isn't switched on yet."
                    }
                }
                else -> lost(mine)
            }
        }
    }

    /** The relay's connection dropped: phones on a straight line stay; the rest are gone until it's back. */
    private fun lost(mine: Int) {
        if (mine != run) return
        socket = null
        main.post { if (mine == run && side == Side.HOST && state == FarState.ON) state = FarState.CONNECTING }
        peers.values.forEach { relayGone(it) }
        // A guest on a straight line doesn't need the relay until that line drops.
        if (side == Side.HOST || peers.values.none { it.line != null }) again(mine, "The connection dropped. Trying again…")
    }

    /** [p] can't be reached over the relay now. */
    private fun relayGone(p: Peer) = synchronized(moving) {
        p.relayOn = false
        val line = p.line
        if (line == null) gone(p) else relayPipe?.take(p.no)?.forEach { line.pipe.carryOn(it, p.no) }
    }

    /**
     * [p] can't be reached any way now. [back]: it may come back — its unfinished files wait for it (pieces of songs
     * and videos don't: the modes ask for them again). [left]: what its way already gave back.
     */
    private fun gone(p: Peer, left: List<NetPipe.Left> = emptyList(), back: Boolean = true) {
        synchronized(moving) {
            val line = p.line
            p.line = null
            val all = left + line?.pipe?.stop()?.get(p.no).orEmpty() + relayPipe?.take(p.no).orEmpty()
            line?.let { runCatching { it.socket.close() } }
            if (peers.remove(p.no) == null) return all.forEach { it.forget() }
            val (files, pieces) = all.partition { it.kind == NetWire.AS_FILE }
            pieces.forEach { it.forget(); failed(p.ep, it.id) }
            val mine = run
            if (back && p.inGroup && (files.isNotEmpty() || p.inbox.hasFiles)) {
                val token = if (side == Side.HOST) p.token else HOST
                val wait = Parked(p.ep, files, p.inbox)
                parked.put(token, wait)?.let { giveUp(it) }
                io.launch {
                    delay(PARK_MS)
                    if (mine == run && parked.remove(token, wait)) giveUp(wait)
                }
            } else {
                files.forEach { it.forget(); failed(p.ep, it.id) }
                if (p.session != null) p.inbox.clear()
            }
            // On the host, also for someone still asking: their "wants to join" goes.
            if (p.inGroup || side == Side.HOST) main.post { if (mine == run) listener.onGone(p.ep) }
        }
    }

    private fun giveUp(w: Parked) {
        w.left.forEach { it.forget(); failed(w.ep, it.id) }
        w.inbox.clear()
    }

    /** Host: they left by themselves. */
    fun left(ep: String) {
        peer(ep)?.let { gone(it, back = false) }
    }

    private fun onRelayText(m: JSONObject, mine: Int) {
        when (m.optString("t")) {
            "hello" -> {
                attempts = 0
                myRelayId = m.optInt("id")
                if (side == Side.HOST) {
                    opened = true
                    val there = m.optJSONArray("guests")?.let { a -> List(a.length()) { a.getInt(it) } }.orEmpty().toSet()
                    peers.values.forEach { p -> p.relayOn = p.relayId in there }
                    // Dropped here meanwhile, but still on the relay: they may not have noticed (a dead Wi-Fi line).
                    (there - peers.values.map { it.relayId }.toSet()).forEach { hello(it, JSONObject().put("t", "again")) }
                    main.post {
                        if (mine == run) {
                            state = FarState.ON
                            trouble = ""
                        }
                    }
                } else if (m.optBoolean("host")) sayHi()
            }
            "host" -> if (side == Side.GUEST) {
                val p = peers.values.firstOrNull()
                when {
                    // Straight to the host's phone: the relay coming and going doesn't matter.
                    p?.line != null -> p.relayOn = m.optBoolean("on")
                    m.optBoolean("on") -> sayHi()
                    p != null -> relayGone(p)
                }
            }
            "out" -> peers.values.firstOrNull { it.relayId == m.optInt("id") }?.let { relayGone(it) }
            "end" -> if (side == Side.GUEST) over(mine, Over.ENDED)
        }
    }

    // ================================================================== joining
    private fun hello(to: Int, o: JSONObject) {
        val body = o.toString().toByteArray(Charsets.UTF_8)
        socket?.send(ByteBuffer.allocate(3 + body.size).put(1).put(to.toByte()).put(NetWire.F_HELLO).put(body).array().toByteString())
    }

    /** Guest: start joining (also when coming back). */
    private fun sayHi() {
        peers.values.forEach { gone(it) }
        val p = Peer(numbers.incrementAndGet(), 0)
        p.keys = NetCrypto.keyPair()
        p.nonce = NetCrypto.randomBytes(16)
        p.commitment = NetCrypto.commitment(p.keys!!.public.encoded, p.nonce)
        peers[p.no] = p
        hello(0, JSONObject().put("t", "hi").put("v", NetWire.VERSION).put("c", NetCrypto.hex(p.commitment!!)))
    }

    private fun JSONObject.bytes(key: String): ByteArray? = NetCrypto.unhex(optString(key)).takeIf { it != null && it.isNotEmpty() }

    private fun onHello(from: Int, o: JSONObject) {
        if (side == Side.HOST) when (o.optString("t")) {
            "hi" -> {
                // The same place on the relay starting again (this phone was away for a moment).
                peers.values.firstOrNull { it.relayId == from }?.let { old ->
                    old.relayOn = false
                    if (old.line == null) relayGone(old) else old.relayId = -1
                }
                val p = Peer(numbers.incrementAndGet(), from)
                p.commitment = o.bytes("c") ?: return
                p.keys = NetCrypto.keyPair()
                p.nonce = NetCrypto.randomBytes(16)
                peers[p.no] = p
                hello(from, JSONObject().put("t", "hi").put("c", o.optString("c"))
                    .put("p", NetCrypto.hex(p.keys!!.public.encoded)).put("n", NetCrypto.hex(p.nonce))
                    .put("host", myName).put("group", groupName()))
            }
            "key" -> {
                val p = peers.values.firstOrNull { it.relayId == from && it.session == null } ?: return
                val key = o.bytes("p") ?: return
                val nonce = o.bytes("n") ?: return
                if (!NetCrypto.same(NetCrypto.commitment(key, nonce), p.commitment ?: return)) return refuse(p, "no")
                secure(p, NetCrypto.Session(p.keys!!, key, p.keys!!.public.encoded, p.nonce, key, nonce), host = true)
            }
        } else if (side == Side.GUEST && o.optString("t") == "again") {
            // The host's phone lost me and is back: join again (unless I just started to).
            if (peers.values.any { it.inGroup }) sayHi()
        } else if (side == Side.GUEST && o.optString("t") == "hi") {
            val p = peers.values.firstOrNull() ?: return
            // (An answer to an earlier "hi" of mine isn't for this one.)
            if (p.session != null || o.optString("c") != NetCrypto.hex(p.commitment!!)) return
            val key = o.bytes("p") ?: return
            val nonce = o.bytes("n") ?: return
            val mine = p.keys!!.public.encoded
            val s = NetCrypto.Session(p.keys!!, key, key, nonce, mine, p.nonce)
            hello(0, JSONObject().put("t", "key").put("p", NetCrypto.hex(mine)).put("n", NetCrypto.hex(p.nonce)))
            secure(p, s, host = false)
            val me = JSONObject().put("t", "me").put("token", myToken).put("name", myName)
            myResume?.let { me.put("proof", NetCrypto.hex(s.proof(it))) }
            relayPipe?.say(listOf(p.no), NetWire.control(me))
            p.name = o.optString("host").ifBlank { "The host" }.take(40)
            val group = o.optString("group").ifBlank { "Group" }.take(40)
            val mineRun = run
            if (myResume == null) main.post { if (mineRun == run) listener.onHost(p.ep, p.name, group, s.digits) }
        }
    }

    /** The two phones have a secret: from here everything is sealed. */
    private fun secure(p: Peer, s: NetCrypto.Session, host: Boolean) {
        val out = if (host) "h>g" else "g>h"
        val into = if (host) "g>h" else "h>g"
        p.relayOut = NetSealer(s.key("$out relay"))
        p.relayIn = NetOpener(s.key("$into relay"))
        p.lineOut = NetSealer(s.key("$out line"))
        p.lineIn = NetOpener(s.key("$into line"))
        p.inbox = NetInbox({ File(app.cacheDir, "$FOLDER/${UUID.randomUUID()}") }, arrivals(p))
        p.session = s
    }

    private fun refuse(p: Peer, why: String) {
        if (p.session != null) relayPipe?.say(listOf(p.no), NetWire.control(JSONObject().put("t", why)))
        val id = p.relayId
        io.launch {
            delay(400)
            if (peers[p.no] === p) {
                gone(p, back = false)
                socket?.send(JSONObject().put("t", "kick").put("id", id).toString())
            }
        }
    }

    /** Host: let them in. */
    fun accept(ep: String) {
        peer(ep)?.let { io.launch { letIn(it) } }
    }

    /** Host: no — or take someone out of the group. */
    fun reject(ep: String, token: String? = null) {
        token?.let { resume.remove(it) }
        peer(ep)?.let { refuse(it, if (token == null) "no" else "removed") }
    }

    private fun letIn(p: Peer) {
        if (p.inGroup || peers[p.no] !== p) return
        // The same phone on a connection that hasn't noticed it's dead: this one takes over, with its unfinished files.
        peers.values.filter { it !== p && it.inGroup && it.token == p.token }.forEach { gone(it) }
        val before = parked.remove(p.token)
        before?.let { p.inbox.adopt(it.inbox) }
        val secret = resume.getOrPut(p.token) { NetCrypto.randomBytes(16) }
        val ok = JSONObject().put("t", "ok").put("resume", NetCrypto.hex(secret)).put("gk", NetCrypto.hex(groupKey))
        server?.takeIf { !it.isClosed }?.let { s ->
            val ips = localIps()
            if (ips.isNotEmpty()) ok.put("line", JSONObject().put("ips", JSONArray(ips)).put("port", s.localPort))
        }
        // The group's key comes with where its numbers are now, so nothing older is taken from it.
        synchronized(sealing) {
            ok.put("num", groupOut?.next ?: 0L)
            p.inGroup = true
        }
        relayPipe?.say(listOf(p.no), NetWire.control(ok))
        before?.left?.forEach { relayPipe?.carryOn(it, p.no) }
        val mine = run
        main.post { if (mine == run) listener.onMember(p.ep, p.token, p.name) }
    }

    /** What's said between the two phones once it's sealed. */
    private fun onControl(p: Peer, o: JSONObject) {
        val mine = run
        when (o.optString("t")) {
            "me" -> if (side == Side.HOST && p.token.isBlank()) {
                p.token = o.optString("token").take(40)
                p.name = o.optString("name").ifBlank { "A guest" }.take(40)
                if (p.token.isBlank()) return refuse(p, "no")
                val known = resume[p.token]
                val proof = o.bytes("proof")
                when {
                    // Let in before: straight back, no Accept.
                    known != null && proof != null && NetCrypto.same(proof, p.session!!.proof(known)) -> letIn(p)
                    !inviting -> refuse(p, "closed")
                    groupFull() -> refuse(p, "full")
                    else -> main.post { if (mine == run) listener.onAsked(p.ep, p.token, p.name, p.session!!.digits) }
                }
            }
            "ok" -> if (side == Side.GUEST && !p.inGroup) {
                groupIn = NetOpener(o.bytes("gk") ?: return, o.optLong("num"))
                myResume = o.bytes("resume")
                val before = parked.remove(HOST)
                before?.let { p.inbox.adopt(it.inbox) }
                p.inGroup = true
                before?.left?.forEach { relayPipe?.carryOn(it, p.no) }
                main.post { if (mine == run) listener.onIn(p.ep) }
                o.optJSONObject("line")?.let { l ->
                    val ips = l.optJSONArray("ips")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
                    thread(name = "group-line", isDaemon = true) { callLine(p, ips, l.optInt("port")) }
                }
            }
            "no" -> if (side == Side.GUEST) over(mine, Over.DECLINED)
            "closed" -> if (side == Side.GUEST) over(mine, Over.CLOSED)
            "full" -> if (side == Side.GUEST) over(mine, Over.FULL)
            "removed" -> if (side == Side.GUEST) over(mine, Over.REMOVED)
        }
    }

    // ================================================================== sending
    /** Send to these far-away phones. Messages go at once; big things are reported through [Listener.onTransfer]. */
    fun send(eps: List<String>, payload: GroupPayload): Boolean {
        val to = eps.mapNotNull { peer(it) }.filter { it.inGroup }
        if (to.isEmpty()) return false
        if (!payload.bulk) {
            val plain = NetWire.message(payload.bytes ?: return false)
            to.groupBy { it.line?.pipe ?: relayPipe }.forEach { (pipe, who) -> pipe?.say(who.map { it.no }, plain) }
            return true
        }
        val kind = if (payload.file != null) NetWire.AS_FILE else NetWire.AS_BYTES
        var ok = true
        to.groupBy { it.line?.pipe ?: relayPipe }.forEach { (pipe, who) ->
            val source = payload.bytes?.let { NetSource.Bytes(it) }
                ?: payload.file?.let { runCatching { FileSource(it.dup()) }.getOrNull() }
            if (source == null || pipe?.send(payload.id, kind, source, who.map { it.no }) != true) ok = false
        }
        return ok
    }

    fun cancel(ep: String, id: Long) {
        val p = peer(ep) ?: return
        p.line?.pipe?.cancel(id, p.no)
        relayPipe?.cancel(id, p.no)
    }

    /** Reads at a place without moving the file's own position (Nearby may be reading the same file). */
    private class FileSource(private val pfd: ParcelFileDescriptor) : NetSource {
        override val size: Long = pfd.statSize
        override fun read(at: Long, into: ByteArray, len: Int): Int {
            var n = 0
            while (n < len) {
                val r = Os.pread(pfd.fileDescriptor, into, n, len - n, at + n)
                if (r <= 0) return -1
                n += r
            }
            return n
        }
        override fun close() = pfd.close()
    }

    /** The relay pipe's way out: one message, sealed, for one phone or several at once. */
    private fun writeRelay(to: List<Int>, plain: ByteArray): Boolean {
        val who = to.mapNotNull { peers[it] }.filter { it.relayOn && it.session != null && it.relayId >= 0 }
        if (who.isEmpty()) return false
        synchronized(sealing) {
            val ws = socket ?: return false
            // Several at once: sealed with the group's key. One phone (and anyone not in yet): with its own.
            if (side == Side.HOST && who.size > 1 && who.all { it.inGroup }) {
                val head = ByteArray(who.size + 2)
                head[0] = who.size.toByte()
                who.forEachIndexed { i, p -> head[i + 1] = p.relayId.toByte() }
                head[who.size + 1] = NetWire.F_GROUP
                return ws.send(groupOut!!.seal(head, plain).toByteString())
            }
            return who.map { p -> ws.send(p.relayOut.seal(byteArrayOf(1, p.relayId.toByte(), NetWire.F_PAIR), plain).toByteString()) }.all { it }
        }
    }

    private fun reports(direct: Boolean) = object : NetPipe.Report {
        override fun moved(id: Long, to: Int, got: Long, total: Long) = tell(to, id, PayloadTransferUpdate.Status.IN_PROGRESS, got, total)
        override fun done(id: Long, to: Int, ok: Boolean) =
            tell(to, id, if (ok) PayloadTransferUpdate.Status.SUCCESS else PayloadTransferUpdate.Status.FAILURE, 0, 0)
    }

    private fun failed(ep: String, id: Long) = tell(ep, id, PayloadTransferUpdate.Status.FAILURE, 0, 0)

    private fun tell(to: Int, id: Long, status: Int, got: Long, total: Long) {
        peers[to]?.let { tell(it.ep, id, status, got, total) }
    }

    private fun tell(ep: String, id: Long, status: Int, got: Long, total: Long) {
        val update = PayloadTransferUpdate.Builder().setPayloadId(id).setStatus(status).setBytesTransferred(got).setTotalBytes(total).build()
        val mine = run
        main.post { if (mine == run) listener.onTransfer(ep, update) }
    }

    // ================================================================== receiving
    private fun onFrame(frame: ByteArray, arrived: Long) {
        if (frame.size < 3) return
        val from = frame[0].toInt() and 0xFF
        if (frame[1] == NetWire.F_HELLO) return onHello(from, JSONObject(String(frame, 2, frame.size - 2, Charsets.UTF_8)))
        val p = (if (side == Side.HOST) peers.values.firstOrNull { it.relayId == from } else peers.values.firstOrNull())?.takeIf { it.session != null } ?: return
        val plain = when {
            frame[1] == NetWire.F_PAIR -> p.relayIn.open(frame, 2)
            frame[1] == NetWire.F_GROUP && side == Side.GUEST -> groupIn?.open(frame, 2)
            else -> null
        } ?: return
        take(p, plain, arrived)
    }

    /** An opened message from [p], whichever way it came. */
    private fun take(p: Peer, plain: ByteArray, arrived: Long) {
        val m = NetWire.parse(plain) ?: return
        if (m is NetWire.Control) return onControl(p, m.o)
        if (!p.inGroup) return
        when (m) {
            is NetWire.Message -> bytesIn(p, m.body, arrived)
            is NetWire.Part -> p.inbox.part(m)
            is NetWire.Got -> {
                // Whichever way it was sent (the way may have changed since).
                p.line?.pipe?.got(p.no, m.id, m.upTo)
                relayPipe?.got(p.no, m.id, m.upTo)
            }
            is NetWire.Cancel -> {
                // The sender stopped it, or (something I'm sending) that phone can't take it.
                p.inbox.stop(m.id)
                p.line?.pipe?.refused(p.no, m.id)
                relayPipe?.refused(p.no, m.id)
            }
            is NetWire.Control -> Unit
        }
    }

    private fun bytesIn(p: Peer, body: ByteArray, arrived: Long) {
        val mine = run
        main.post { if (mine == run) listener.onBytes(p.ep, body, arrived) }
    }

    private fun arrivals(p: Peer) = object : NetInbox.Out {
        override fun got(id: Long, upTo: Long) {
            (p.line?.pipe ?: relayPipe)?.say(listOf(p.no), NetWire.got(id, upTo))
        }
        override fun refuse(id: Long) {
            (p.line?.pipe ?: relayPipe)?.say(listOf(p.no), NetWire.cancel(id))
        }
        override fun bytes(body: ByteArray) = bytesIn(p, body, System.nanoTime())
        override fun fileStarted(id: Long, file: File, total: Long) {
            val mine = run
            main.post { if (mine == run) listener.onFile(p.ep, GroupInFile(id, total, file = file)) }
        }
        override fun fileMoved(id: Long, got: Long, total: Long) = tell(p.ep, id, PayloadTransferUpdate.Status.IN_PROGRESS, got, total)
        override fun fileDone(id: Long, ok: Boolean, total: Long) =
            tell(p.ep, id, if (ok) PayloadTransferUpdate.Status.SUCCESS else PayloadTransferUpdate.Status.FAILURE, if (ok) total else 0, total)
    }

    // ================================================================== the same Wi-Fi
    /** Host: listen for guests who turn out to be on the same network. */
    private fun serve() {
        val s = runCatching { ServerSocket(0) }.getOrNull() ?: return
        server = s
        thread(name = "group-listen", isDaemon = true) {
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                thread(name = "group-line", isDaemon = true) { runCatching { answerLine(c) }.onFailure { runCatching { c.close() } } }
            }
        }
    }

    /** Host: a guest called. It proves who it is with a sealed message only it can make. */
    private fun answerLine(c: Socket) {
        c.tcpNoDelay = true
        c.soTimeout = 4_000
        val input = DataInputStream(BufferedInputStream(c.getInputStream(), 128 * 1024))
        val id = input.readInt()
        val p = peers.values.firstOrNull { it.relayId == id && it.inGroup }
        val hi = readLine(input)
        if (p == null || hi == null || p.lineIn.open(hi, 0) == null) return c.close()
        val line = Line(p, c, DataOutputStream(BufferedOutputStream(c.getOutputStream(), 128 * 1024)))
        start(line)
        line.pipe.say(listOf(p.no), NetWire.control(JSONObject().put("t", "line")))
        use(line)
        listen(line, input)
    }

    /** Guest: try the host's addresses, a moment each. Not on the same network: nothing happens, the relay it is. */
    private fun callLine(p: Peer, ips: List<String>, port: Int) {
        for (ip in ips) {
            if (peers[p.no] !== p) return
            val c = Socket()
            val up = runCatching {
                c.connect(InetSocketAddress(ip, port), 900)
                c.tcpNoDelay = true
                c.soTimeout = 4_000
                val line = Line(p, c, DataOutputStream(BufferedOutputStream(c.getOutputStream(), 128 * 1024)))
                synchronized(line.out) { line.out.writeInt(myRelayId) }
                start(line)
                line.pipe.say(listOf(p.no), NetWire.control(JSONObject().put("t", "line")))
                val input = DataInputStream(BufferedInputStream(c.getInputStream(), 128 * 1024))
                // The host answers with a sealed message: it really is the host.
                val hi = readLine(input)
                if (hi == null || p.lineIn.open(hi, 0) == null) {
                    line.pipe.close()
                    error("not the host")
                }
                use(line)
                listen(line, input)
            }.isSuccess
            if (up) return
            runCatching { c.close() }
        }
    }

    /** Guest: my place on the relay (the host knows me by it). */
    @Volatile private var myRelayId = 0

    private fun readLine(input: DataInputStream): ByteArray? {
        val n = input.readInt()
        if (n < 24 || n > MAX_LINE_FRAME) return null
        return ByteArray(n).also { input.readFully(it) }
    }

    private fun start(line: Line) {
        line.pipe = NetPipe("line", { _, plain ->
            runCatching {
                synchronized(line.out) {
                    val frame = line.peer.lineOut.seal(ByteArray(0), plain)
                    line.out.writeInt(frame.size)
                    line.out.write(frame)
                    line.out.flush()
                }
            }.onFailure { runCatching { line.socket.close() } }.isSuccess
        }, report = reports(direct = true))
    }

    private fun use(line: Line) {
        val p = line.peer
        line.socket.soTimeout = (TICK_MS * 4).toInt() // it ticks every 2 s: quiet for 8 means it's gone
        synchronized(moving) {
            if (peers[p.no] !== p) { // gone meanwhile
                line.pipe.close()
                return runCatching { line.socket.close() }.let { }
            }
            val before = p.line
            p.line = line
            // What's on its way over the relay (or an older line) goes on here.
            before?.let { b ->
                b.pipe.stop()[p.no]?.forEach { line.pipe.carryOn(it, p.no) }
                runCatching { b.socket.close() }
            }
            relayPipe?.take(p.no)?.forEach { line.pipe.carryOn(it, p.no) }
        }
        if (BuildConfig.DEBUG) Log.d(TAG, "${p.name}: straight line on the same Wi-Fi")
        val mine = run
        main.post { if (mine == run) listener.onWay(p.ep, direct = true) }
    }

    private fun listen(line: Line, input: DataInputStream) {
        val p = line.peer
        runCatching {
            while (true) {
                val frame = readLine(input) ?: break
                val arrived = System.nanoTime()
                take(p, p.lineIn.open(frame, 0) ?: break, arrived)
            }
        }
        lineGone(line)
    }

    /** The straight line dropped: back to the relay, with whatever was on its way — else that phone is gone. */
    private fun lineGone(line: Line): Unit = synchronized(moving) {
        val p = line.peer
        runCatching { line.socket.close() }
        val left = line.pipe.stop()[p.no].orEmpty()
        if (p.line !== line) return left.forEach { it.forget() }
        p.line = null
        val mine = run
        val relay = relayPipe
        if (p.relayOn && socket != null && relay != null && peers[p.no] === p) {
            if (BuildConfig.DEBUG) Log.d(TAG, "${p.name}: line dropped, over the internet now")
            left.forEach { relay.carryOn(it, p.no) }
            main.post { if (mine == run) listener.onWay(p.ep, direct = false) }
            return
        }
        gone(p, left)
        if (side == Side.GUEST && mine == run && socket == null) connect()
    }

    /** This phone's home-network addresses (Wi-Fi / Ethernet first). */
    private fun localIps(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
            .distinct().take(4)
    }.getOrDefault(emptyList())

    private fun onMobileData(caps: NetworkCapabilities?): Boolean =
        caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)

    /** The phone moved to another network (home Wi-Fi → mobile data): connect again at once, not when it times out. */
    private fun watchNetwork() {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        mobile = onMobileData(cm.getNetworkCapabilities(cm.activeNetwork))
        val mine = run
        val watch = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val now = onMobileData(caps)
                main.post {
                    if (mine == run && now != mobile) {
                        mobile = now
                        listener.onMobile()
                    }
                }
            }

            override fun onAvailable(network: Network) {
                val was = onNetwork
                if (side == Side.NONE || was == null || was == network) return
                onNetwork = network
                val ws = socket
                if (ws != null) ws.cancel()
                else if (retry?.isActive == true) {
                    // Waiting to try again: now.
                    attempts = 0
                    connect()
                }
            }
        }
        if (runCatching { cm.registerDefaultNetworkCallback(watch) }.isSuccess) network = watch
    }
}
