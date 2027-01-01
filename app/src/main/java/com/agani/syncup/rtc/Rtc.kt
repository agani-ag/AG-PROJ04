package com.agani.syncup.rtc

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import com.agani.syncup.live.LiveTicketDto
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStats
import org.webrtc.RTCStatsReport
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule

/**
 * What Talk calls (calls/Calls.kt) and straight-to-the-computer sharing (p2p/) have in common: how two devices find each
 * other (user, 1 Jan 2027). The browser's side is AG-PROJ01 static/rtc/rtc.js — change both together.
 *
 * - The relay's /ice gives STUN and, when it's set up, a login for the call relay (TURN).
 * - The two devices agree on the connection in a SyncUp Live room. The relay takes 8 KB a message, so everything goes in
 *   pieces: {c: who sent it, i: message id, n: how many pieces, k: which one, s: the piece of JSON}.
 */
object Rtc {
    /** Where to look for a way to the other device; [relay]: there's a call relay for when they can't meet directly. Its
     *  free traffic is small: [fileMax] bytes of files in one connection, [videoKbps] for a video call through it.
     *  [known]: that's what the relay said; not known when it couldn't be asked. */
    data class Ice(val servers: List<PeerConnection.IceServer>, val relay: Boolean, val fileMax: Long = 50L * 1024 * 1024, val videoKbps: Int = 500, val known: Boolean = true)

    /** How a connection goes. */
    data class Way(val relay: Boolean, val rttMs: Int, val local: String, val remote: String, val all: Collection<RTCStats>)

    internal val STUN = Ice(listOf(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()), false, known = false)
    // A new connection every time: one kept from before (Wi-Fi went, mobile data came) is dead, and waiting for it looked
    // like "there's no call relay" (found 1 Jan 2027).
    private val http by lazy { OkHttpClient.Builder().dns(com.agani.syncup.live.RelayDns).connectTimeout(4, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS).connectionPool(ConnectionPool(0, 1, TimeUnit.MILLISECONDS)).build() }
    private var kept: Ice? = null
    private var keptTo = 0L
    private val random = SecureRandom()
    @Volatile private var ready = false

    fun id(n: Int = 12): String = buildString { repeat(n) { append("0123456789abcdefghijklmnopqrstuvwxyz"[random.nextInt(36)]) } }

    /** Drawing and the camera share one graphics context. */
    val egl: EglBase by lazy { EglBase.create() }

    @Synchronized
    private fun load(context: Context) {
        if (ready) return
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions())
        ready = true
    }

    private var talking: PeerConnectionFactory? = null
    private var sending: PeerConnectionFactory? = null

    /** For calls: sound and picture. Made once, the first time (about a tenth of a second on an old phone). */
    @Synchronized
    fun forCalls(context: Context): PeerConnectionFactory {
        talking?.let { return it }
        load(context)
        val sound = JavaAudioDeviceModule.builder(context.applicationContext)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .createAudioDeviceModule()
        return PeerConnectionFactory.builder().setAudioDeviceModule(sound)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory().also { talking = it }
    }

    /** For files only. */
    @Synchronized
    fun forFiles(context: Context): PeerConnectionFactory {
        sending?.let { return it }
        load(context)
        return PeerConnectionFactory.builder().createPeerConnectionFactory().also { sending = it }
    }

    /** Always answers: without the relay, STUN alone. A login it gave is used again for half its time, so the next call starts at once. */
    suspend fun ice(live: LiveTicketDto): Ice {
        kept?.let { if (SystemClock.elapsedRealtime() < keptTo) return it }
        return ask(live) ?: ask(live) ?: STUN
    }

    private suspend fun ask(live: LiveTicketDto): Ice? = withContext(Dispatchers.IO) {
        runCatching {
            val base = live.url.replaceFirst("ws", "http").removeSuffix("/live")
            val body = http.newCall(Request.Builder().url(base + "/ice?ticket=" + java.net.URLEncoder.encode(live.ticket, "UTF-8")).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("ice ${r.code}")
                JSONObject(r.body!!.string())
            }
            parse(body)?.also {
                if (it.relay) { kept = it; keptTo = SystemClock.elapsedRealtime() + (body.optLong("ttl", 3600) * 500).coerceIn(60_000, 3_600_000) }
            }
        }.getOrNull()
    }

    internal fun parse(o: JSONObject): Ice? {
        val list = o.optJSONArray("iceServers") ?: return null
        val servers = (0 until list.length()).mapNotNull { k ->
            val s = list.optJSONObject(k) ?: return@mapNotNull null
            val urls = s.optJSONArray("urls")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: listOfNotNull(s.optString("urls").takeIf { it.isNotBlank() })
            if (urls.isEmpty()) return@mapNotNull null
            PeerConnection.IceServer.builder(urls).apply {
                s.optString("username").takeIf { it.isNotBlank() }?.let { setUsername(it) }
                s.optString("credential").takeIf { it.isNotBlank() }?.let { setPassword(it) }
            }.createIceServer()
        }
        return if (servers.isEmpty()) null else Ice(servers, o.optBoolean("relay"), o.optLong("fileMax", STUN.fileMax), o.optInt("videoKbps", STUN.videoKbps))
    }

    /** [onlyRelay]: never straight to the other device (it would see this one's internet address). */
    fun config(ice: Ice, onlyRelay: Boolean) = PeerConnection.RTCConfiguration(ice.servers).apply {
        sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
        iceTransportsType = if (onlyRelay) PeerConnection.IceTransportsType.RELAY else PeerConnection.IceTransportsType.ALL
        // Wi-Fi goes, mobile data comes: the new ways are looked for (and sent) without starting over.
        continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
    }

    /** This device is on mobile data now (not Wi-Fi or a cable). */
    fun onMobileData(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull() ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }
}

/** Long messages over the relay. [raw] sends one relay message; [me] is this device's own name in the room. */
class Pieces(private val me: String, private val raw: (JSONObject) -> Unit) {
    private val half = LinkedHashMap<String, Array<String?>>()

    fun send(o: JSONObject) {
        val s = o.toString()
        val i = Rtc.id(6)
        val n = maxOf(1, (s.length + PIECE - 1) / PIECE)
        for (k in 0 until n) raw(JSONObject().put("c", me).put("i", i).put("n", n).put("k", k).put("s", s.substring(k * PIECE, minOf(s.length, (k + 1) * PIECE))))
    }

    /** A relay message → (who sent it, the whole message) once all its pieces are here, else null. */
    fun take(d: JSONObject): Pair<String, JSONObject>? {
        val from = d.optString("c")
        if (from.isBlank() || from == me || d.opt("s") !is String) return null
        val n = d.optInt("n").coerceAtMost(40)
        if (n < 1) return null
        val key = from + ":" + d.optString("i")
        if (key !in half && half.size > 50) half.clear()
        val all = half.getOrPut(key) { arrayOfNulls(n) }
        val k = d.optInt("k", -1)
        if (k in all.indices) all[k] = d.optString("s")
        if (all.any { it == null }) return null
        half.remove(key)
        return runCatching { from to JSONObject(all.joinToString("")) }.getOrNull()
    }

    companion object { const val PIECE = 5000 }
}

/** One end's found ways, sent a few at a time so the relay isn't flooded; all of them are kept for sending again. */
class IceOut(private val scope: CoroutineScope, private val send: (JSONArray) -> Unit) {
    private val all = ArrayList<IceCandidate>()
    private var fresh = ArrayList<IceCandidate>()
    private var job: Job? = null

    /** On the main thread. */
    fun add(c: IceCandidate) {
        all += c
        fresh += c
        if (job?.isActive != true) job = scope.launch {
            delay(60)
            val l = fresh
            fresh = ArrayList()
            send(json(l))
        }
    }

    fun clear() { all.clear(); fresh.clear() }
    fun again(): JSONArray? = if (all.isEmpty()) null else json(all)

    private fun json(l: List<IceCandidate>) = JSONArray().apply { l.forEach { put(JSONObject().put("m", it.sdpMid).put("l", it.sdpMLineIndex).put("c", it.sdp)) } }

    companion object {
        fun read(a: JSONArray?): List<IceCandidate> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { k ->
            a.optJSONObject(k)?.let { IceCandidate(it.optString("m"), it.optInt("l"), it.optString("c")) }
        }
    }
}

// ------------------------------------------------------------------------------------ the library's callbacks as suspend
private class Wait(val done: (Result<SessionDescription?>) -> Unit) : SdpObserver {
    override fun onCreateSuccess(d: SessionDescription?) = done(Result.success(d))
    override fun onSetSuccess() = done(Result.success(null))
    override fun onCreateFailure(e: String?) = done(Result.failure(IllegalStateException(e)))
    override fun onSetFailure(e: String?) = done(Result.failure(IllegalStateException(e)))
}

private suspend fun sdp(go: (SdpObserver) -> Unit): SessionDescription? = suspendCancellableCoroutine { c ->
    go(Wait { r -> if (c.isActive) r.fold({ c.resume(it) }, { c.resumeWithException(it) }) })
}

/** An offer, set as this side's. */
suspend fun PeerConnection.offer(restart: Boolean = false): String {
    val how = MediaConstraints().apply { if (restart) mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true")) }
    val d = sdp { createOffer(it, how) }!!
    sdp { setLocalDescription(it, d) }
    return d.description
}

suspend fun PeerConnection.answer(): String {
    val d = sdp { createAnswer(it, MediaConstraints()) }!!
    sdp { setLocalDescription(it, d) }
    return d.description
}

suspend fun PeerConnection.theirs(type: SessionDescription.Type, text: String) { sdp { setRemoteDescription(it, SessionDescription(type, text)) } }

suspend fun PeerConnection.report(): RTCStatsReport = suspendCancellableCoroutine { c -> getStats { r -> if (c.isActive) c.resume(r) } }

/** How the connection goes, or null when nothing is chosen yet. */
suspend fun PeerConnection.way(): Rtc.Way? {
    val all = report().statsMap
    val chosen = all.values.firstOrNull { it.type == "transport" }?.members?.get("selectedCandidatePairId") as? String
    val pair = all[chosen] ?: all.values.firstOrNull { it.type == "candidate-pair" && it.members["nominated"] == true && it.members["state"] == "succeeded" } ?: return null
    val a = all[pair.members["localCandidateId"]]?.members?.get("candidateType") as? String ?: ""
    val b = all[pair.members["remoteCandidateId"]]?.members?.get("candidateType") as? String ?: ""
    return Rtc.Way(a == "relay" || b == "relay", (((pair.members["currentRoundTripTime"] as? Number)?.toDouble() ?: 0.0) * 1000).toInt(), a, b, all.values)
}

/** Only what's needed of the library's observer (its callbacks come on its own thread). */
open class RtcEvents : PeerConnection.Observer {
    override fun onIceCandidate(c: IceCandidate) {}
    override fun onConnectionChange(s: PeerConnection.PeerConnectionState) {}
    override fun onDataChannel(c: DataChannel) {}
    override fun onSignalingChange(s: PeerConnection.SignalingState) {}
    override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) {}
    override fun onIceConnectionReceivingChange(b: Boolean) {}
    override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) {}
    override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
    override fun onAddStream(s: MediaStream) {}
    override fun onRemoveStream(s: MediaStream) {}
    override fun onRenegotiationNeeded() {}
}
