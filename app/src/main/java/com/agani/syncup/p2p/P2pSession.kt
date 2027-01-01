package com.agani.syncup.p2p

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agani.syncup.downloads.Downloads
import com.agani.syncup.downloads.Files
import com.agani.syncup.live.Live
import com.agani.syncup.quickshare.PickedFile
import com.agani.syncup.rtc.IceOut
import com.agani.syncup.rtc.Pieces
import com.agani.syncup.rtc.Rtc
import com.agani.syncup.rtc.RtcEvents
import com.agani.syncup.rtc.answer
import com.agani.syncup.rtc.offer
import com.agani.syncup.rtc.theirs
import com.agani.syncup.rtc.way
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.RtcCertificatePem
import org.webrtc.SessionDescription.Type
import java.nio.ByteBuffer

enum class P2pState {
    /** This phone showed its code: nobody yet · somebody wants in (Allow?). */
    WAITING, APPROVE,
    /** This phone has the other's code: looking · the other side decides. */
    JOINING, ASKING,
    CONNECTING, ON, LOST, OVER,
}

enum class P2pFileState { OFFERED, WAITING, MOVING, DONE, STOPPED, FAILED }

class P2pPeer(val name: String, val computer: Boolean)

/** How the files go: through SyncUp's relay, or straight; [near]: in the same network. */
data class P2pWay(val relay: Boolean, val near: Boolean)

/** One file on either list. What the engine keeps for itself is only touched in its own line. */
class P2pFile internal constructor(val id: Long, val name: String, val size: Long, val type: String) {
    var state by mutableStateOf(P2pFileState.OFFERED)
        internal set
    /** How far it is (told twice a second). */
    var got by mutableLongStateOf(0L)
        internal set
    var why by mutableStateOf("")
        internal set
    /** Saved on this phone: its address. */
    var address by mutableStateOf<String?>(null)
        internal set

    internal var bytes = 0L
    internal var source: P2pSource? = null
    internal var sink: P2pSink? = null
    internal var opening = false
    internal var next = 0L
    internal var written = 0L
    internal var told = -1L
    internal val wants = HashMap<Long, Want>()
}

/**
 * Files straight between this phone and a computer's browser (the /share page) or another phone (user, 1 Jan 2027):
 * any size, nothing uploaded. The browser's side is AG-PROJ01 static/share/p2p.js, with what the messages mean — the
 * same there and here, change both together.
 *
 * All of it runs in one line ([eng]: one thing at a time, off the main thread); the fields the page shows are Compose
 * state. A connection that breaks is made anew with the same certificate, and the files carry on from what's missing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class P2pSession internal constructor(private val app: Context, val code: String, val host: Boolean, private val name: String) {
    private val eng = Dispatchers.Default.limitedParallelism(1)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + eng + CoroutineExceptionHandler { _, e -> Log.w(TAG, "p2p", e) })
    /** Closing files: also after the rest is over. */
    private val last = CoroutineScope(SupervisorJob() + disk + CoroutineExceptionHandler { _, e -> Log.w(TAG, "p2p files", e) })

    var state by mutableStateOf(if (host) P2pState.WAITING else P2pState.JOINING)
        private set
    /** Why it's over. */
    var why by mutableStateOf("")
        private set
    var peer by mutableStateOf<P2pPeer?>(null)
        private set
    /** The number both screens show before Allow. */
    var check by mutableStateOf("")
        private set
    var way by mutableStateOf<P2pWay?>(null)
        private set
    /** How much may come through SyncUp's relay in one connection (the relay says: its free traffic is small). */
    var relayMax by mutableLongStateOf(Rtc.STUN.fileMax)
        private set
    /** The relay's part is used up: the rest waits for a direct connection. */
    var paused by mutableStateOf(false)
        private set
    val incoming = mutableStateListOf<P2pFile>()
    val outgoing = mutableStateListOf<P2pFile>()
    var sendRate by mutableLongStateOf(0L)
        private set
    var getRate by mutableLongStateOf(0L)
        private set
    /** It was connected at least once. */
    var ever by mutableStateOf(false)
        private set
    /** Files are moving, or about to. */
    val busy get() = incoming.any { it.state == P2pFileState.MOVING || it.state == P2pFileState.WAITING } || outgoing.any { it.state == P2pFileState.MOVING }

    private val me = Rtc.id()
    private val room = "room:p2p-$code"
    private val hold = "p2p-$me"
    private val sig = Pieces(me) { Live.publish(room, it) }
    private val inbox = Channel<JSONObject>(Channel.UNLIMITED)
    private var deaf: () -> Unit = {}

    private var them: String? = null
    private var theirPrint = ""
    private var allowed = false
    private var cert: RtcCertificatePem? = null
    private var ice: Rtc.Ice? = null
    private var iceAt = 0L
    private var gen = 0
    private var link: Link? = null
    private var ctlUp = false
    private var mySdp: String? = null
    private var saidAt = 0L
    private var lostAt = 0L
    private var builtAt = 0L
    private var building = false
    private var over = false
    private var lastUse = now()

    private fun now() = SystemClock.elapsedRealtime()
    private class Replaced : Exception()

    /** The main connection: agreeing on things ("ctl") — the files go over the [lanes]. */
    private inner class Link {
        var pc: PeerConnection? = null
        var ctl: DataChannel? = null
        var set = false
        val held = ArrayList<IceCandidate>()
        val ways = IceOut(scope) { l -> if (link === this && allowed) them?.let { sig.send(msg("ice").put("to", it).put("gen", gen).put("list", l)) } }
    }

    private fun msg(t: String) = JSONObject().put("t", t)

    internal fun start() {
        Live.hold(hold)
        deaf = Live.on { m -> if (m.room == room) inbox.trySend(m.data) }
        Live.join(room)
        scope.launch {
            for (d in inbox) try { heard(d) } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "heard", e) }
        }
        every(1000) { second() }
        every(500) { half() }
        every(3000) { look() }
        if (!host) scope.launch {
            if (!Live.awaitOn(15_000)) end("No connection. Check the internet and try again.")
            else runCatching { connect() }.onFailure { if (it is CancellationException) throw it; Log.w(TAG, "connect", it); end("This phone couldn't start the connection. Please try again.") }
        }
    }

    private fun every(ms: Long, f: suspend () -> Unit) = scope.launch {
        while (isActive) {
            delay(ms)
            try { f() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "tick", e) }
        }
    }

    // ------------------------------------------------------------------------------------------- what the page does
    fun allow(yes: Boolean) { scope.launch { allowNow(yes) } }
    fun offer(files: List<PickedFile>) { scope.launch { offerNow(files) } }
    fun remove(f: P2pFile) { scope.launch { removeNow(f) } }
    fun take(files: List<P2pFile>) { scope.launch { files.forEach { takeNow(it) } } }
    fun stop(f: P2pFile) { scope.launch { stopNow(f) } }
    fun leave() { scope.launch { end("Disconnected.", tell = true) } }

    // ------------------------------------------------------------------------------------------- the connection
    private fun end(text: String, tell: Boolean = false) {
        if (over) return
        if (tell) them?.let { sig.send(msg("bye").put("to", it)) }
        over = true
        why = text
        closeAll()
        incoming.forEach { f -> if (f.state == P2pFileState.MOVING || f.state == P2pFileState.WAITING) { f.state = P2pFileState.STOPPED; letGo(f) } }
        outgoing.forEach { f -> if (f.state == P2pFileState.MOVING) f.state = P2pFileState.STOPPED; f.source?.let { s -> last.launch { s.close() } } }
        state = P2pState.OVER
        sendRate = 0; getRate = 0
        deaf()
        P2p.changed(this)
        last.launch {
            delay(500)   // the last word is still on its way
            Live.leave(room)
            Live.release(hold)
            scope.cancel()
        }
    }

    private fun shut(ch: DataChannel?, pc: PeerConnection?) {
        runCatching { ch?.unregisterObserver(); ch?.dispose() }
        runCatching { pc?.dispose() }
    }

    private fun closeAll() {
        ctlUp = false
        lanes.values.toList().forEach { close(it) }
        lanes.clear()
        link?.let { l -> link = null; shut(l.ctl, l.pc) }
        wakes.trySend(Unit)
    }

    private suspend fun make(events: PeerConnection.Observer): PeerConnection {
        val factory = Rtc.forFiles(app)
        val mine = cert ?: RtcCertificatePem.generateCertificate(PeerConnection.KeyType.ECDSA).also { cert = it }
        val had = ice
        // The relay login lasts two hours: a new one in time.
        val to = if (had != null && now() - iceAt < 80 * 60_000) had
            else (runCatching { Rtc.ice(Live.ticket(app)) }.getOrNull() ?: had ?: Rtc.STUN).also { ice = it; iceAt = now(); relayMax = it.fileMax }
        return factory.createPeerConnection(Rtc.config(to, onlyRelay = false).apply { certificate = mine }, events) ?: error("no connection object")
    }

    /** A new main connection (the first one, or after a break). */
    private suspend fun build(): Link {
        closeAll()
        mySdp = null
        builtAt = now()
        val l = Link()
        link = l
        val pc = make(object : RtcEvents() {
            override fun onIceCandidate(c: IceCandidate) { scope.launch { if (link === l) l.ways.add(c) } }
            override fun onConnectionChange(s: PeerConnection.PeerConnectionState) {
                if (s == PeerConnection.PeerConnectionState.FAILED) scope.launch { if (link === l) broken() }
                else if (s == PeerConnection.PeerConnectionState.DISCONNECTED) scope.launch {
                    delay(4000)
                    if (link === l && l.pc?.connectionState() == PeerConnection.PeerConnectionState.DISCONNECTED) broken()
                }
            }
        })
        if (link !== l || over) { shut(null, pc); throw Replaced() }
        l.pc = pc
        val ctl = pc.createDataChannel("ctl", DataChannel.Init().apply { negotiated = true; id = 0 })
        l.ctl = ctl
        ctl.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(before: Long) = Unit
            override fun onStateChange() {
                val s = runCatching { ctl.state() }.getOrNull()
                scope.launch { if (link === l) when (s) { DataChannel.State.OPEN -> if (!ctlUp) opened(); DataChannel.State.CLOSED -> broken(); else -> Unit } }
            }
            override fun onMessage(b: DataChannel.Buffer) {
                val t = ByteArray(b.data.remaining()).also { b.data.get(it) }.decodeToString()
                scope.launch { if (link === l) heardCtl(JSONObject(t)) }
            }
        })
        return l
    }

    /** The side with the code: connect anew. */
    private suspend fun connect() {
        if (over || building) return
        building = true
        try {
            withTimeoutOrNull(12_000) {
                gen += 1
                val l = build()
                val sdp = l.pc!!.offer()
                if (link === l) { mySdp = sdp; hi() }
            }
        } catch (_: Replaced) {
        } finally { building = false }
    }

    private fun hi() {
        val sdp = mySdp ?: return
        saidAt = now()
        sig.send(msg("hi").put("name", name).put("dev", "phone").put("gen", gen).put("sdp", sdp))
    }

    private fun broken() {
        if (over) return
        closeAll()
        if (lostAt == 0L) lostAt = now()
        if (state == P2pState.ON) { state = P2pState.LOST; P2p.changed(this) }
        if (host) them?.let { sig.send(msg("again").put("to", it)) }
        else if (now() - builtAt > 1500) scope.launch { connect() }   // else the timer does
    }

    private suspend fun second() {
        if (state == P2pState.JOINING && now() - saidAt > 2500) hi()
        if (lostAt != 0L && (state == P2pState.LOST || state == P2pState.CONNECTING)) {
            if (now() - lostAt > if (ever) TRY_MS else FIRST_MS) {
                return end(if (ever) "The connection was lost." else "These two devices can't reach each other. Put both on the same Wi-Fi and try again.", tell = true)
            }
            if (host && state == P2pState.CONNECTING && now() - saidAt > 3000) { saidAt = now(); answerAgain() }   // in case it got lost
            if (!ctlUp && now() - builtAt > 8000) {
                if (host) { builtAt = now(); them?.let { sig.send(msg("again").put("to", it)) } } else scope.launch { connect() }
            }
        }
        if (busy || P2p.front) lastUse = now()
        else if (now() - lastUse > FORGOTTEN_MS) end("Disconnected: nothing was sent for a while.", tell = true)
    }

    private fun opened() {
        ctlUp = true
        lostAt = 0
        val first = !ever
        ever = true
        state = P2pState.ON
        tell(msg("hello").put("v", 1))
        // What was offered before the connection (or the break): said again, the other side knows the ids.
        if (outgoing.isNotEmpty()) tell(msg("files").put("add", cards(outgoing)))
        if (!host) for (k in 0 until P2pWire.LANES) scope.launch { addLane(k) }
        scope.launch { look() }
        P2p.changed(this)
        if (first) P2p.takeQueued().takeIf { it.isNotEmpty() }?.let { offerNow(it) }
    }

    private fun tell(o: JSONObject): Boolean {
        val c = link?.ctl ?: return false
        if (!ctlUp) return false
        return runCatching { c.send(DataChannel.Buffer(ByteBuffer.wrap(o.toString().toByteArray()), false)) }.getOrDefault(false)
    }

    private suspend fun heard(d: JSONObject) {
        val (from, o) = sig.take(d) ?: return
        if (over) return
        val to = o.optString("to")
        if (to.isNotEmpty() && to != me) return
        val t = o.optString("t")
        val sdp = o.optString("sdp")
        if (host && t == "hi") {
            val g = o.optInt("gen")
            if (them != null) {
                if (from != them) { sig.send(msg("busy").put("to", from)); return }
                if (g == gen) { if (mySdp != null) answerAgain(); return }
                if (g < gen || theirPrint != P2pWire.print(sdp)) return   // not the device that was allowed
            }
            them = from
            gen = g
            peer = peerOf(o)
            theirPrint = P2pWire.print(sdp)
            val l = build()
            l.pc!!.theirs(Type.OFFER, sdp)
            l.set = true
            val mine = l.pc!!.answer()
            if (link !== l) return
            mySdp = mine
            check = P2pWire.number(sdp, mine)
            if (!allowed && state == P2pState.WAITING) state = P2pState.APPROVE
            answerAgain()
        } else if (!host && t == "ans" && (them == null || them == from) && o.optInt("gen") == gen && link?.pc != null && link?.set == false) {
            if (them != null && theirPrint != P2pWire.print(sdp)) return
            val mine = mySdp ?: return
            val l = link!!
            them = from
            theirPrint = P2pWire.print(sdp)
            peer = peerOf(o)
            l.set = true
            l.pc!!.theirs(Type.ANSWER, sdp)
            check = P2pWire.number(mine, sdp)
            if (state == P2pState.JOINING) state = P2pState.ASKING
            allowed = true                                       // my side: I chose to connect
            tellWays()
            flush()
        } else if (from != them) {
            if (!host && them == null && to == me && t == "busy") end("Somebody else is already connected with that code.")
        } else when (t) {
            "yes" -> if (!host && state == P2pState.ASKING) { state = P2pState.CONNECTING; lostAt = now() }
            "no" -> end("They didn't allow it.")
            "bye" -> end((peer?.name ?: "The other side") + " disconnected.")
            "again" -> if (!host && now() - builtAt > 3000) {
                ctlUp = false
                if (state == P2pState.ON) { state = P2pState.LOST; lostAt = now() }
                scope.launch { connect() }
            }
            "ice" -> if (o.optInt("gen") == gen) { link?.held?.addAll(IceOut.read(o.optJSONArray("list"))); flush() }
        }
    }

    private fun peerOf(o: JSONObject) = P2pPeer(o.optString("name").ifBlank { "Somebody" }.take(40), o.optString("dev") != "phone")

    private fun tellWays() { link?.ways?.again()?.let { l -> them?.let { sig.send(msg("ice").put("to", it).put("gen", gen).put("list", l)) } } }

    private fun answerAgain() {
        val to = them ?: return
        val sdp = mySdp ?: return
        sig.send(msg("ans").put("to", to).put("name", name).put("dev", "phone").put("gen", gen).put("sdp", sdp))
        if (allowed) { sig.send(msg("yes").put("to", to)); tellWays(); flush() }
    }

    private fun flush() {
        val l = link ?: return
        if (!l.set || !allowed) return
        l.held.forEach { c -> runCatching { l.pc?.addIceCandidate(c) } }
        l.held.clear()
    }

    private fun allowNow(yes: Boolean) {
        if (state != P2pState.APPROVE) return
        if (!yes) {
            them?.let { sig.send(msg("no").put("to", it)) }
            closeAll()
            them = null; theirPrint = ""; gen = 0; mySdp = null; peer = null; check = ""
            state = P2pState.WAITING
            return
        }
        allowed = true
        lostAt = now()
        state = P2pState.CONNECTING
        answerAgain()
    }

    private suspend fun look() {
        val p = link?.pc ?: return
        if (!ctlUp) return
        val w = withTimeoutOrNull(2000) { p.way() } ?: return
        if (link?.pc !== p) return
        way = P2pWay(w.relay, near = w.local == "host" && (w.remote == "host" || w.remote == "prflx") || w.local == "prflx" && w.remote == "host")
        if (!w.relay && paused) { paused = false; ask() }
        auto()
    }

    // ------------------------------------------------------------------------------------------- the lanes
    private class Lane(val k: Int, val g: Int, val pc: PeerConnection) {
        var ch: DataChannel? = null
        var open = false
        var set = false
        var dead = false
        val held = ArrayList<IceCandidate>()
    }
    private val lanes = HashMap<Int, Lane>()
    private var laneGen = 0
    /** Ways that came while the lane was still being made. */
    private val early = ArrayList<JSONObject>()
    private val open get() = lanes.values.filter { it.open && !it.dead }

    private fun close(l: Lane) { l.dead = true; l.open = false; shut(l.ch, l.pc) }

    private suspend fun lane(k: Int, g: Int): Lane? {
        lanes.remove(k)?.let { close(it) }
        var l: Lane? = null
        val out = IceOut(scope) { list -> tell(msg("lane").put("k", k).put("g", g).put("ice", list)) }
        val pc = make(object : RtcEvents() {
            override fun onIceCandidate(c: IceCandidate) { scope.launch { if (l?.dead == false) out.add(c) } }
            override fun onConnectionChange(s: PeerConnection.PeerConnectionState) {
                if (s == PeerConnection.PeerConnectionState.FAILED) scope.launch { l?.let { gone(it) } }
            }
        })
        if (!ctlUp) { shut(null, pc); return null }
        val lane = Lane(k, g, pc)
        l = lane
        lanes[k] = lane
        val ch = pc.createDataChannel("files", DataChannel.Init().apply { negotiated = true; id = 0; ordered = false })
        lane.ch = ch
        ch.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(before: Long) { wakes.trySend(Unit) }
            override fun onStateChange() {
                val s = runCatching { ch.state() }.getOrNull()
                scope.launch {
                    if (lane.dead) return@launch
                    if (s == DataChannel.State.OPEN) { lane.open = true; wakes.trySend(Unit); reask() } else if (s == DataChannel.State.CLOSED) gone(lane)
                }
            }
            override fun onMessage(b: DataChannel.Buffer) {
                val f = ByteArray(b.data.remaining()).also { b.data.get(it) }
                scope.launch { frame(f) }
            }
        })
        return lane
    }

    private fun gone(l: Lane) {
        if (l.dead) return
        close(l)
        if (lanes[l.k] === l) lanes.remove(l.k)
        if (host) tell(msg("lane").put("k", l.k).put("g", l.g).put("gone", true))
        wakes.trySend(Unit)
        scope.launch { delay(1000); reask() }
        if (!host) scope.launch { delay(1500); if (ctlUp && l.k !in lanes) addLane(l.k) }
    }

    private suspend fun addLane(k: Int) {
        val g = ++laneGen
        val l = lane(k, g) ?: return
        val sdp = withTimeoutOrNull(8000) { l.pc.offer() }
        if (sdp == null) gone(l) else tell(msg("lane").put("k", k).put("g", g).put("offer", sdp))
    }

    private suspend fun heardLane(o: JSONObject) {
        val k = o.optInt("k")
        val g = o.optInt("g")
        if (o.has("offer") && host) {
            val l = lane(k, g) ?: return
            val sdp = withTimeoutOrNull(8000) { l.pc.theirs(Type.OFFER, o.getString("offer")); l.set = true; l.pc.answer() }
            if (sdp == null) return gone(l)
            tell(msg("lane").put("k", k).put("g", g).put("answer", sdp))
            return laneWays(l)
        }
        val l = lanes[k]
        if (l == null || l.g != g) { if (o.has("ice") && host) early += o; return }
        if (o.optBoolean("gone")) return gone(l)
        if (o.has("answer") && !l.set) { l.pc.theirs(Type.ANSWER, o.getString("answer")); l.set = true }
        l.held += IceOut.read(o.optJSONArray("ice"))
        laneWays(l)
    }

    private fun laneWays(l: Lane) {
        if (!l.set || l.dead) return
        early.filter { it.optInt("k") == l.k && it.optInt("g") == l.g }.forEach { early -= it; l.held += IceOut.read(it.optJSONArray("ice")) }
        l.held.forEach { c -> runCatching { l.pc.addIceCandidate(c) } }
        l.held.clear()
    }

    // ------------------------------------------------------------------------------------------- what I send
    private class Job(val f: P2pFile, var from: Long, val end: Long) { var dead = false }
    private val jobs = ArrayList<Job>()
    private var pumping = false
    private var nextId = 1L
    private val wakes = Channel<Unit>(Channel.CONFLATED)

    private fun cards(l: List<P2pFile>) = JSONArray().apply { l.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("size", it.size).put("type", it.type)) } }

    private fun offerNow(files: List<PickedFile>) {
        if (over) return
        val add = files.map { p -> P2pFile(nextId++, p.name, p.size, p.mime).also { it.source = P2pSource(app, p.uri) } }
        outgoing += add
        tell(msg("files").put("add", cards(add)))
    }

    private fun forget(id: Long) { jobs.removeAll { j -> (j.f.id == id).also { if (it) j.dead = true } }; wakes.trySend(Unit) }

    private fun removeNow(f: P2pFile) {
        outgoing -= f
        forget(f.id)
        f.source?.let { s -> last.launch { s.close() } }
        tell(msg("gone").put("id", f.id))
    }

    private suspend fun pump() {
        if (pumping) return
        pumping = true
        val buffer = ByteArray(READ)
        try {
            while (jobs.isNotEmpty() && !over) {
                val j = jobs[0]
                val n = minOf(j.end - j.from, READ.toLong()).toInt()
                val ok = runCatching { withContext(Dispatchers.IO) { j.f.source!!.read(j.from, buffer, n) } }
                ok.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                if (ok.isFailure) {
                    forget(j.f.id)
                    j.f.state = P2pFileState.FAILED
                    j.f.why = "It can't be read any more."
                    tell(msg("err").put("id", j.f.id).put("why", "The file can't be read there any more."))
                    continue
                }
                var o = 0
                while (o < n && !j.dead && !over) {
                    val l = open.map { it to it.ch!!.bufferedAmount() }.filter { it.second < HIGH }.minByOrNull { it.second }?.first
                    if (l == null) { withTimeoutOrNull(1000) { wakes.receive() }; continue }
                    val size = minOf(P2pWire.CHUNK, n - o)
                    if (runCatching { l.ch!!.send(DataChannel.Buffer(P2pWire.frame(j.f.id, j.from + o, buffer, o, size), true)) }.getOrDefault(false)) o += size else delay(20)
                    yield()
                }
                if (j.dead) continue
                j.from += n
                if (j.from >= j.end) jobs.remove(j)
            }
        } finally { pumping = false }
    }

    // ------------------------------------------------------------------------------------------- what I get
    private var asked = 0L
    private var unwritten = 0L
    private var lastIn = 0L
    private val spare = ArrayDeque<ByteArray>()
    private var relayed = 0L   // bytes that came through the relay

    /** How much may still come, the way it's connected now. */
    private fun mayCome() = if (way?.relay == true) (relayMax - relayed).coerceAtLeast(0) else Long.MAX_VALUE

    /**
     * What comes saves itself into Downloads, like any download (user, 1 Jan 2027), also while SyncUp is closed. What has to
     * be asked first stays OFFERED for the page ([P2pScreens]): a big one on mobile data, and older Android's permission to
     * save. Too big for the relay: it waits for a direct connection (this is tried again every few seconds).
     */
    private fun auto() {
        if (over || !ctlUp || way == null) return   // (not known yet how it goes: look() comes here in a moment)
        val new = incoming.filter { it.state == P2pFileState.OFFERED }
        if (new.isEmpty() || !P2pSink.allowed(app)) return
        if (new.sumOf { it.size } > P2p.MOBILE_ASK && Rtc.onMobileData(app)) return
        new.forEach { if (!tooBig(it)) takeNow(it) }
    }

    /** More than may still come through the relay. */
    fun tooBig(f: P2pFile) = f.size > mayCome()

    private fun takeNow(f: P2pFile) {
        if (over || f.state == P2pFileState.MOVING || f.state == P2pFileState.WAITING || f.state == P2pFileState.DONE) return
        if (f.size > mayCome()) {
            f.state = P2pFileState.FAILED
            f.why = "Too big for this connection (up to ${Files.size(relayMax)}). Put both on the same Wi-Fi: then any size works."
            return
        }
        f.state = P2pFileState.WAITING
        f.why = ""
        f.got = 0; f.bytes = 0; f.next = 0; f.written = 0; f.told = -1
        ask()
        P2p.changed(this)
    }

    /** The places for the next few files are made ahead; not for hundreds at once. */
    private fun makeRoom() {
        val next = incoming.filter { it.state == P2pFileState.WAITING }.take(AT_ONCE * 2)
        for (f in next) {
            if (f.sink != null || f.opening) continue
            f.opening = true
            scope.launch {
                val r = runCatching { withContext(disk) { P2pSink.open(app, f.name, f.type, f.size) } }
                f.opening = false
                val s = r.getOrElse { if (it is CancellationException) throw it; return@launch fail(f, it) }
                if (f.state != P2pFileState.WAITING) { last.launch { s.abort() }; return@launch }
                f.sink = s
                ask()
            }
        }
    }

    private fun ask() {
        if (!ctlUp || open.isEmpty() || over) return
        makeRoom()
        var active = incoming.count { it.state == P2pFileState.MOVING }
        for (f in incoming.toList()) {
            if (f.state == P2pFileState.WAITING && f.sink != null && active < AT_ONCE && asked < WINDOW) {
                f.state = P2pFileState.MOVING
                active++
                if (f.size == 0L) scope.launch { finish(f) }
            }
            if (f.state != P2pFileState.MOVING) continue
            if (f.next < f.size && asked >= mayCome()) { paused = mayCome() <= 0; continue }   // (the last pieces asked for still come)
            while (f.next < f.size && asked < minOf(WINDOW, mayCome()) && unwritten < UNWRITTEN) {
                val len = minOf(P2pWire.WANT.toLong(), f.size - f.next).toInt()
                f.wants[f.next] = Want(f.next, len) { spare.removeFirstOrNull() ?: ByteArray(P2pWire.WANT) }
                tell(msg("want").put("id", f.id).put("from", f.next).put("len", len))
                asked += len
                f.next += len
            }
        }
        if (lastIn == 0L) lastIn = now()
    }

    /** The connection (or a lane) was lost, or nothing comes: ask again for just the missing parts. */
    private fun reask() {
        if (!ctlUp || open.isEmpty() || over) return
        lastIn = now()
        for (f in incoming.toList()) {
            if (f.state != P2pFileState.MOVING || f.wants.isEmpty()) continue
            tell(msg("stop").put("id", f.id))
            f.wants.values.sortedBy { it.from }.forEach { w -> w.missing().forEach { (from, len) -> tell(msg("want").put("id", f.id).put("from", from).put("len", len)) } }
        }
        ask()
    }

    private fun frame(b: ByteArray) {
        if (b.size <= P2pWire.HEAD) return
        lastIn = now()
        val id = P2pWire.id(b)
        val f = incoming.firstOrNull { it.id == id } ?: return
        if (f.state != P2pFileState.MOVING) return
        val at = P2pWire.at(b)
        val base = at / P2pWire.WANT * P2pWire.WANT
        val w = f.wants[base] ?: return
        val n = w.put(at, b)
        if (n == 0) return
        f.bytes += n
        bytesIn += n
        if (way?.relay == true) relayed += n
        if (!w.whole) return
        f.wants.remove(base)
        asked -= w.len
        unwritten += w.len
        scope.launch {
            val data = w.data!!
            val r = runCatching { withContext(disk) { f.sink?.write(w.from, data, w.len) } }
            unwritten -= w.len
            if (spare.size < 4) spare += data
            val e = r.exceptionOrNull()
            if (e is CancellationException) throw e
            if (e != null) return@launch fail(f, e)
            f.written += w.len
            if (f.state == P2pFileState.MOVING && f.written >= f.size) finish(f)
            ask()
        }
        ask()
    }

    private suspend fun finish(f: P2pFile) {
        val s = f.sink ?: return
        f.sink = null
        val r = runCatching { withContext(disk) { s.done() } }
        val e = r.exceptionOrNull()
        if (e is CancellationException) throw e
        if (e != null) return fail(f, e)
        val (real, address) = r.getOrThrow()
        f.address = address
        f.got = f.size
        f.state = P2pFileState.DONE
        tell(msg("done").put("id", f.id))
        val from = peer?.name ?: "another device"
        scope.launch(Dispatchers.Main) {
            Downloads.recordSaved(real, Files.mimeFor(real, f.type), f.size, address, "SyncUp Share · from $from", work = false, incognito = false)
        }
        ask()
        P2p.changed(this)
    }

    /** What was asked for isn't wanted any more; its half file goes. */
    private fun letGo(f: P2pFile) {
        f.wants.values.forEach { asked -= it.len }
        f.wants.clear()
        f.sink?.let { s -> last.launch { s.abort() } }
        f.sink = null
    }

    private fun fail(f: P2pFile, e: Throwable) {
        Log.w(TAG, "save", e)
        if (f.state != P2pFileState.MOVING && f.state != P2pFileState.WAITING) return
        tell(msg("stop").put("id", f.id))
        tell(msg("err").put("id", f.id).put("why", "It couldn't be saved there."))
        f.state = P2pFileState.FAILED
        f.why = if (P2pSink.full(e)) "There isn't enough space on this phone." else "It couldn't be saved here."
        letGo(f)
        ask()
        P2p.changed(this)
    }

    private fun stopNow(f: P2pFile) {
        if (f.state != P2pFileState.MOVING && f.state != P2pFileState.WAITING) return
        tell(msg("stop").put("id", f.id).put("off", true))
        f.state = P2pFileState.STOPPED
        letGo(f)
        ask()
        P2p.changed(this)
    }

    private fun heardCtl(o: JSONObject) {
        val id = o.optLong("id", -1)
        fun mine() = outgoing.firstOrNull { it.id == id }
        fun theirs() = incoming.firstOrNull { it.id == id }
        when (o.optString("t")) {
            "lane" -> scope.launch { heardLane(o) }
            "files" -> {
                val a = o.optJSONArray("add") ?: return
                for (i in 0 until a.length()) {
                    val c = a.optJSONObject(i) ?: continue
                    val fid = c.optLong("id", -1)
                    val size = c.optLong("size", -1)
                    if (fid < 0 || size < 0 || incoming.any { it.id == fid }) continue
                    incoming += P2pFile(fid, Files.cleanName(c.optString("name").ifBlank { "file" }.take(200)), size, c.optString("type"))
                }
                auto()
            }
            "gone" -> theirs()?.takeIf { it.state != P2pFileState.DONE }?.let { f -> letGo(f); incoming -= f; ask() }
            "want" -> {
                val f = mine() ?: return
                val from = o.optLong("from", -1)
                val len = o.optLong("len", 0)
                if (from < 0 || len <= 0 || from + len > f.size) return
                f.state = P2pFileState.MOVING
                jobs += Job(f, from, from + len)
                scope.launch { pump() }
            }
            "stop" -> { forget(id); if (o.optBoolean("off")) mine()?.let { it.state = P2pFileState.STOPPED } }
            "got" -> mine()?.let { f -> val n = o.optLong("n"); bytesOut += maxOf(0, n - f.bytes); f.bytes = n }
            "done" -> mine()?.let { f -> bytesOut += maxOf(0, f.size - f.bytes); f.bytes = f.size; f.got = f.size; f.state = P2pFileState.DONE }
            "err" -> {
                val text = o.optString("why").take(120)
                theirs()?.takeIf { it.state == P2pFileState.MOVING || it.state == P2pFileState.WAITING }?.let { f -> f.state = P2pFileState.FAILED; f.why = text; letGo(f); return }
                mine()?.takeIf { it.state == P2pFileState.MOVING }?.let { f -> f.state = P2pFileState.FAILED; f.why = text }
            }
        }
    }

    // ------------------------------------------------------------------------------------------- how it goes
    private var bytesIn = 0L
    private var bytesOut = 0L
    private val marks = ArrayDeque<LongArray>()
    private var wasBusy = false

    private fun half() {
        for (f in incoming) if (f.state == P2pFileState.MOVING) { f.got = f.bytes; if (f.told != f.bytes) { f.told = f.bytes; tell(msg("got").put("id", f.id).put("n", f.bytes)) } }
        for (f in outgoing) if (f.state == P2pFileState.MOVING) f.got = f.bytes
        marks += longArrayOf(now(), bytesIn, bytesOut)
        while (marks.size > 7) marks.removeFirst()
        val a = marks.first()
        val ms = maxOf(500L, now() - a[0])
        getRate = (bytesIn - a[1]) * 1000 / ms
        sendRate = (bytesOut - a[2]) * 1000 / ms
        if (asked > 0 && lastIn != 0L && now() - lastIn > 8000 && incoming.any { it.state == P2pFileState.MOVING }) reask()
        val b = busy
        if (b || b != wasBusy) P2p.changed(this)
        wasBusy = b
    }

    private companion object {
        const val TAG = "SyncUpP2p"
        const val TRY_MS = 15 * 60_000L          // a lost connection is looked for this long
        const val FIRST_MS = 60_000L             // the first one
        const val FORGOTTEN_MS = 10 * 60_000L    // nothing going, SyncUp in the background
        const val WINDOW = 8L * 1024 * 1024      // asked for and not here yet
        const val UNWRITTEN = 16L * 1024 * 1024  // here and not on the disk yet
        const val AT_ONCE = 3
        const val HIGH = 1024L * 1024            // in one lane's queue
        const val READ = P2pWire.CHUNK * 32
    }
}
