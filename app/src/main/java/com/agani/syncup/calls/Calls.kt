package com.agani.syncup.calls

import android.content.Context
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.agani.syncup.cloud.CloudException
import com.agani.syncup.cloud.server
import com.agani.syncup.data.ApiClient
import com.agani.syncup.data.TokenStore
import com.agani.syncup.live.Live
import com.agani.syncup.pesu.Pesu
import com.agani.syncup.pesu.PesuException
import com.agani.syncup.pesu.PesuPersonDto
import com.agani.syncup.rtc.IceOut
import com.agani.syncup.rtc.Pieces
import com.agani.syncup.rtc.Rtc
import com.agani.syncup.rtc.RtcEvents
import com.agani.syncup.rtc.answer
import com.agani.syncup.rtc.offer
import com.agani.syncup.rtc.theirs
import com.agani.syncup.rtc.way
import com.google.gson.JsonObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.RtpTransceiver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.concurrent.Executors

/** The one call this phone is in, ringing or making; the call screen (CallActivity) and the strip in SyncUp show it. */
class TalkCall internal constructor(mine: Boolean, chat: Long, peer: PesuPersonDto, video: Boolean, support: Boolean = false) {
    /** This call on this phone: the server tells my devices apart by it. */
    val client: String = Rtc.id(12)
    var mine by mutableStateOf(mine)
        internal set
    var chat = chat
        internal set
    var peer by mutableStateOf(peer)
        internal set
    /** With SyncUp Support (the chat with admin), not a Talk chat. */
    var support = support
        internal set
    /** Asked for as a video call. */
    var video by mutableStateOf(video)
        internal set
    var id by mutableStateOf("")
        internal set
    /** Ringing from a locked chat: who it is isn't said until it's answered. */
    var locked by mutableStateOf(false)
        internal set

    /** "Starting…", "Connecting…" while answering. */
    var note by mutableStateOf<String?>(null)
        internal set
    var taking by mutableStateOf(false)
        internal set
    var answered by mutableStateOf(false)
        internal set
    /** Sound and picture are going. */
    var up by mutableStateOf(false)
        internal set
    /** Since boot, when it first connected (0: not yet). */
    var startedAt by mutableLongStateOf(0L)
        internal set
    /** How it ended, in words. */
    var end by mutableStateOf<String?>(null)
        internal set
    val over: Boolean get() = end != null

    var micOn by mutableStateOf(true)
        internal set
    /** My camera (null: off). */
    var cam by mutableStateOf<VideoTrack?>(null)
        internal set
    var camBusy by mutableStateOf(false)
        internal set
    var front by mutableStateOf(true)
        internal set
    var farCam by mutableStateOf(false)
        internal set
    /** Theirs is a front camera: shown as they see it themselves, like a mirror (writing reads backwards; the user's choice). */
    var farFront by mutableStateOf(false)
        internal set
    var farMic by mutableStateOf(true)
        internal set
    var farVideo by mutableStateOf<VideoTrack?>(null)
        internal set
    /** Through the call relay, straight to them, or not known yet. */
    var relayed by mutableStateOf<Boolean?>(null)
        internal set
    var weak by mutableStateOf(false)
        internal set
    /** A phone call (SIM) is on over it: both sides are quiet until that ends. */
    var held by mutableStateOf(false)
        internal set

    val name: String get() = if (locked && !answered && !mine) "Talk" else peer.label
    val ringingHere: Boolean get() = !mine && !answered && !taking && !over
    /** Where the call comes from — "SyncUp Support" or "Talk" — when the [name] doesn't say so already. */
    val via: String? get() = callFrom(support, name)
    /** It rings here without a sound: a volume key (or the power key) was pressed. */
    var quiet by mutableStateOf(false)
        internal set
    /** Until when it rings here, since boot. */
    internal var until = 0L

    internal var direct = false
    internal var room = ""
    internal var ice: Rtc.Ice? = null
    internal var pc: PeerConnection? = null
    internal var mic: AudioTrack? = null
    internal var micFrom: AudioSource? = null
    internal var camFrom: VideoSource? = null
    internal var capturer: CameraVideoCapturer? = null
    internal var helper: SurfaceTextureHelper? = null
    internal var upright: Upright? = null
    /** What [Upright] added to my picture's rotation just now: my own small picture takes it back. */
    @Volatile internal var tilt = 0
    internal val seen = ArrayList<RtpTransceiver>()
    /** The camera was on when the call screen went away: on again when it's back. */
    internal var camPaused = false

    internal var gen = 0
    internal var offer: JSONObject? = null
    internal var offerAt = 0L
    internal var gotAnswer = false
    internal var answer: JSONObject? = null
    internal val waiting = ArrayList<IceCandidate>()
    internal var waitingGen = 0
    internal var lostAt = 0L
    internal var lost0 = 0L
    internal var got0 = 0L

    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val turn = Mutex()
    internal val sig = Pieces(client) { Live.publish(room, it) }
    internal val out = IceOut(scope) { list -> sig.send(JSONObject().put("t", "ice").put("gen", gen).put("list", list)) }
}

/**
 * Talk calls on the phone (user, 1 Jan 2027): voice and video with one person. The server rings and keeps the log
 * (AG-PROJ01 mobileapi/talk_calls.py); sound and picture go between the two devices (WebRTC), through the call relay
 * unless the two are connected in People. The browser's side is static/talk/calls.js — the messages in the room are the
 * same, change both together:
 *
 *   ready            the person who answered is in the room (again and again until an offer comes)
 *   offer / answer   {sdp, gen}: gen goes up with each new offer, an answer to an older one is ignored
 *   ice              {gen, list: [{m, l, c}]}
 *   state            {cam, mic}: what this side sends, for the other side's screen
 *   again            the person who answered lost the connection: the caller makes a new offer
 *   bye              hung up (the server says so too)
 *
 * Calls with SyncUp Support (the chat with admin) are the same, from other addresses on the server (chat/calls/…,
 * AG-PROJ01 mobileapi/support_calls.py) and with the account's sign-in instead of a Talk ID: the person calls support,
 * and a support agent's phone rings for everyone's calls and can call anyone.
 *
 * Ringing with SyncUp closed: a push, then a call notification ([CallNotice]) that rings and opens the call screen on
 * the lock screen. During the call a foreground service ([CallService]) keeps it going behind other apps.
 * Everything here runs on the main thread.
 */
object Calls {
    private const val TAG = "call"
    private const val LOST_MS = 40_000L

    var now by mutableStateOf<TalkCall?>(null)
        private set
    lateinit var audio: CallAudio
        private set

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val closer by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "call-close") } }

    val busy: Boolean get() = now?.over == false

    /** From SyncUp's start (LiveRoutes). */
    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        audio = CallAudio(app)
        Live.on { m ->
            val c = now ?: return@on
            if (c.room.isEmpty() || m.room != c.room || c.over) return@on
            val o = c.sig.take(m.data)?.second ?: return@on
            c.scope.launch { c.turn.withLock { runCatching { heard(c, o) }.onFailure { Log.w(TAG, "heard ${o.optString("t")}", it) } } }
        }
        Live.onConnected {
            val c = now
            if (c == null || c.over) { checkNow(); return@onConnected }
            if (c.answered && !c.up && c.room.isNotEmpty()) c.scope.launch { c.turn.withLock { again(c) } }
        }
    }

    // ------------------------------------------------------------------------------------------------ the server
    private suspend fun <T> ask(support: Boolean, block: suspend (auth: String?, key: String?) -> T): T =
        if (!support) Pesu.call(app, block)
        else try { server(app, "SyncUp") { block(it, null) } } catch (e: CloudException) { throw PesuException(e.message ?: "Something went wrong. Please try again.") }

    private fun calls(support: Boolean) = if (support) "chat/calls" else "pesu/calls"

    private suspend fun get(support: Boolean, what: String): CallDto? = ask(support) { a, k -> ApiClient.service.callGet(a, k, calls(support) + "/" + what) }.call

    private suspend fun post(support: Boolean, url: String, body: JsonObject): CallDto =
        ask(support) { a, k -> ApiClient.service.callPost(a, k, url, body) }.call ?: throw PesuException("Something went wrong. Please try again.")

    private suspend fun act(support: Boolean, id: String, what: String, client: String): CallDto =
        post(support, calls(support) + "/$id/$what", JsonObject().apply { addProperty("client", client) })

    private fun tell(support: Boolean, id: String, what: String, client: String) {
        if (id.isNotBlank()) scope.launch { runCatching { act(support, id, what, client) } }
    }

    /** SyncUp just came up, or its live connection came back: is somebody ringing? */
    private fun checkNow() {
        if (Pesu.mayRing(app)) scope.launch { runCatching { get(false, "now") }.getOrNull()?.let { onCall(it) } }
        // Support can call any account, also one that isn't in Talk.
        if (TokenStore(app).token() != null) scope.launch { runCatching { get(true, "now") }.getOrNull()?.let { onCall(it) } }
    }

    /** The push {type: talk_call}: no name in it, the phone asks who it is. Off the main thread; returns when done. */
    suspend fun onPush(context: Context, id: String, state: String, client: String, support: Boolean) {
        init(context)
        com.agani.syncup.push.AppBootstrap.applyKnownBaseUrl()   // the push may have started SyncUp: the server's address first
        if (state == "ringing") {
            val call = runCatching { get(support, id) }.getOrNull() ?: return
            withContext(Dispatchers.Main) { onCall(call) }
        } else withContext(Dispatchers.Main) {
            CallNotice.stopRing(app, id)
            val c = now?.takeIf { it.id == id && !it.over && !it.mine } ?: return@withContext
            if (client != c.client && !c.taking && !c.answered) runCatching { get(support, id) }.getOrNull()?.let { onCall(it) }
        }
    }

    /** News of a call from the server, live or after a push. */
    fun onCall(call: CallDto) {
        val c = now
        if (c == null || c.over || c.id != call.id) {
            if (call.state == "ringing" && !call.mine) { if (c == null || c.over) incoming(call) }
            else if (!call.mine) CallNotice.stopRing(app, call.id)  // it rang before SyncUp was started again
            return
        }
        val here = if (call.mine) call.callerClient == c.client else call.calleeClient == c.client
        if (call.state == "answered") {
            if (call.mine && here) taken(c, call)
            else if (!call.mine && !here && !c.taking) finish(c, null, if (call.by.isNotBlank()) "Answered by ${call.by}." else "Answered on another device.")
        } else if (call.over) finish(c, call.state)
    }

    /** They took my call. */
    private fun taken(c: TalkCall, call: CallDto?) {
        if (c.answered) return
        c.answered = true
        c.lostAt = tick()
        audio.tone(null)
        call?.let { took(c, it) }
        CallService.refresh(app)
        c.scope.launch { c.turn.withLock { runCatching { connect(c) }.onFailure { Log.w(TAG, "connect", it) } } }
    }

    private fun took(c: TalkCall, d: CallDto) {
        c.id = d.id; c.chat = d.chat; c.peer = d.peer; c.support = d.support; c.direct = d.direct; c.room = d.room; c.mine = d.mine; c.video = d.video; c.locked = d.locked
    }

    private fun tick() = SystemClock.elapsedRealtime()

    // ------------------------------------------------------------------------------------------------ making one
    /** Call the other person in [chat]. The microphone (and for video the camera) is already allowed; [video] without
     *  the camera allowed starts with the camera off. [support]: a support call — to SyncUp Support (chat 0), or from
     *  a support agent to the account [chat]. */
    fun start(context: Context, chat: Long, peer: PesuPersonDto, video: Boolean, camera: Boolean, support: Boolean = false) {
        init(context)
        if (busy) return
        val c = TalkCall(true, chat, peer, video, support).apply { note = "Starting…" }
        now = c
        audio.stop()  // a call that has just ended
        audio.start(video)
        CallService.start(app)
        Live.hold(TAG)
        scope.launch {
            try {
                media(c, camera)
                ready(c)
                if (c.over) return@launch
                val d = post(support, if (!support) "pesu/chats/$chat/call" else if (chat == 0L) "chat/call" else "chat/inbox/$chat/call", JsonObject().apply {
                    addProperty("video", video); addProperty("client", c.client); addProperty("relay", c.ice?.relay == true)
                })
                if (c.over) { tell(support, d.id, "cancel", c.client); return@launch }
                took(c, d)
                c.note = null
                if (!d.mine) { c.answered = true; answering(c); return@launch }  // they were ringing me at that moment
                if (d.over) { finish(c, d.state); return@launch }
                Live.join(c.room)
                audio.tone(ToneGenerator.TONE_SUP_RINGTONE)
                c.scope.launch {
                    delay(d.ringMs)
                    if (!c.answered) { tell(c.support, c.id, "missed", c.client); finish(c, "missed") }
                }
                watch(c)
                CallService.refresh(app)
            } catch (e: Exception) {
                // The server only knows that this phone has no relay, not that it couldn't be asked just now. (A support
                // call doesn't need it.)
                val why = if (!support && c.ice?.known == false && c.id.isBlank()) "The call couldn't get through. Check the internet and try again." else (e as? PesuException)?.message
                finish(c, null, why ?: "The call couldn't be started.")
            }
        }
    }

    /** The live connection, and ways to the other device: both are needed before a call can go on. */
    private suspend fun ready(c: TalkCall) {
        withContext(Dispatchers.Default) { Rtc.forCalls(app) }
        if (!Live.awaitOn()) throw PesuException("No connection — check the internet and try again.")
        c.ice = Rtc.ice(runCatching { Live.ticket(app) }.getOrElse { throw PesuException("No connection — check the internet and try again.") })
    }

    /** Both sides, once the call is on: still there? connected? */
    private fun watch(c: TalkCall) {
        c.scope.launch {
            while (true) {
                delay(1_000)
                hold(c)
                if (!c.answered || c.up) continue
                if (c.lostAt == 0L) c.lostAt = tick()
                if (tick() - c.lostAt > LOST_MS) { hangUp("lost"); return@launch }
                c.turn.withLock {
                    val o = c.offer
                    if (c.mine && o != null && !c.gotAnswer && tick() - c.offerAt > 4_000) { c.offerAt = tick(); c.sig.send(o); ways(c) }
                    else if (c.startedAt > 0 && tick() - maxOf(c.offerAt, c.lostAt) > 8_000) { c.offerAt = tick(); again(c) }
                }
            }
        }
        c.scope.launch { while (true) { delay(3_000); runCatching { check(c) } } }
        // The news comes live; asked as well while it rings, in case one got lost.
        c.scope.launch { while (!c.answered) { delay(5_000); if (!c.answered && !c.taking) runCatching { get(c.support, c.id) }.getOrNull()?.let { if (now === c && !c.answered) onCall(it) } } }
        c.scope.launch {
            while (true) {
                delay(60_000)
                if (c.answered) runCatching { act(c.support, c.id, "beat", c.client) }.getOrNull()?.let { if (it.over) finish(c, it.state) }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ taking one
    private fun incoming(call: CallDto) {
        // A TV has no microphone to answer with; the phone and the computer ring.
        if (com.agani.syncup.home.TvMode.isTv(app)) return
        val left = call.ringMs - call.ageMs
        if (left < 1_000) return
        val c = TalkCall(false, call.chat, call.peer, call.video, call.support)
        took(c, call)
        c.until = tick() + left
        now = c
        CallNotice.ring(app, c)
        // No notifications allowed: with SyncUp open it still rings, on the call screen itself.
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled() &&
            ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            CallNotice.ringHere(app)
            runCatching { app.startActivity(CallActivity.show(app)) }
        }
        c.scope.launch { delay(left); if (!c.answered && !c.taking) finish(c, "missed") }
        c.scope.launch {
            while (!c.answered && !c.taking) {
                delay(5_000)
                if (!c.answered && !c.taking) runCatching { get(c.support, c.id) }.getOrNull()?.let { if (now === c && !c.answered && !c.taking) onCall(it) }
            }
        }
    }

    /** No more sound or buzzing for the call that rings here; it can still be answered, and they still hear it ring.
     *  [seen]: on the call screen itself, so its notification needn't be on top of it. */
    fun quiet(seen: Boolean = false) {
        val c = now?.takeIf { it.ringingHere && !it.quiet } ?: return
        c.quiet = true
        CallNotice.quiet(app, c, seen)
    }

    /** A volume key on one of SyncUp's screens: while a call rings it makes that [quiet], as on any phone. (Behind other
     *  apps and with the screen off: [CallNotice]'s RingKeys.) True: the key was for the call. */
    fun volumeKey(event: KeyEvent, seen: Boolean = false): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_VOLUME_UP && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && event.keyCode != KeyEvent.KEYCODE_VOLUME_MUTE) return false
        if (now?.ringingHere != true) return false
        if (event.action == KeyEvent.ACTION_DOWN) quiet(seen)
        return true
    }

    /** The call screen was opened from the notification of a call this run of SyncUp doesn't know (it was closed
     *  meanwhile): ask the server. False: it's over. */
    suspend fun known(context: Context, id: String, support: Boolean): Boolean {
        init(context)
        now?.let { if (it.id == id) return true }
        val call = runCatching { get(support, id) }.getOrNull()
        if (call == null || call.state != "ringing") { CallNotice.stopRing(app, id); return false }
        onCall(call)
        return now?.id == id
    }

    /** Answer it. The microphone is already allowed. */
    fun answer(camera: Boolean) {
        val c = now ?: return
        if (!c.ringingHere) return
        c.taking = true
        c.note = "Connecting…"
        CallNotice.stopRing(app, c.id)
        audio.stop()
        audio.start(c.video && camera)
        CallService.start(app)
        Live.hold(TAG)
        scope.launch {
            try {
                media(c, camera)
                ready(c)
                if (c.over) return@launch
                val d = act(c.support, c.id, "answer", c.client)
                if (c.over) { tell(c.support, d.id, "end", c.client); return@launch }
                took(c, d)
                c.answered = true
                c.note = null
                answering(c)
            } catch (e: Exception) {
                finish(c, null, (e as? PesuException)?.message ?: "The call couldn't be answered.")
                tell(c.support, c.id, "decline", c.client)
            }
        }
    }

    private fun answering(c: TalkCall) {
        c.lostAt = tick()
        audio.tone(null)
        Live.join(c.room)
        watch(c)
        CallService.refresh(app)
        c.scope.launch { while (c.gen == 0) { c.sig.send(JSONObject().put("t", "ready")); delay(1_500) } }
    }

    /** Decline a ringing call from its notification ([id]), even if this run of SyncUp doesn't know it. */
    suspend fun decline(context: Context, id: String, support: Boolean) {
        init(context)
        CallNotice.stopRing(app, id)
        val c = now?.takeIf { it.id == id }
        if (c != null && !c.ringingHere) return
        if (c != null) finish(c, "declined")
        runCatching { act(support, id, "decline", c?.client.orEmpty()) }
    }

    // ------------------------------------------------------------------------------------------------ sound and picture
    private suspend fun media(c: TalkCall, camera: Boolean) {
        val f = withContext(Dispatchers.Default) { Rtc.forCalls(app) }
        if (c.over) return
        val from = f.createAudioSource(MediaConstraints())
        c.micFrom = from
        c.mic = f.createAudioTrack("mic", from).apply { setEnabled(c.micOn) }
        if (camera) openCam(c)
    }

    private fun openCam(c: TalkCall): Boolean {
        if (c.cam != null) return true
        val f = Rtc.forCalls(app)
        val cams = if (Camera2Enumerator.isSupported(app)) Camera2Enumerator(app) else Camera1Enumerator(true)
        val names = runCatching { cams.deviceNames.toList() }.getOrDefault(emptyList())
        val name = names.firstOrNull { cams.isFrontFacing(it) == c.front } ?: names.firstOrNull() ?: return false
        return runCatching {
            val from = f.createVideoSource(false)
            val helper = SurfaceTextureHelper.create("call-camera", Rtc.egl.eglBaseContext)
            val cap = cams.createCapturer(name, null)
            val upright = Upright(c, app)
            from.setVideoProcessor(upright)
            cap.initialize(helper, app, from.capturerObserver)
            cap.startCapture(1280, 720, 30)
            c.front = cams.isFrontFacing(name)
            c.camFrom = from; c.helper = helper; c.capturer = cap; c.upright = upright
            if (upright.canDetectOrientation()) upright.enable()
            c.cam = f.createVideoTrack("cam", from)
        }.onFailure { Log.w(TAG, "camera", it) }.isSuccess
    }

    private fun closeCam(c: TalkCall) {
        val cap = c.capturer
        val from = c.camFrom
        val helper = c.helper
        val track = c.cam
        runCatching { c.upright?.disable() }
        c.capturer = null; c.camFrom = null; c.helper = null; c.cam = null; c.upright = null; c.tilt = 0
        runCatching { track?.dispose() }
        closer.execute {
            runCatching { cap?.stopCapture() }
            runCatching { cap?.dispose() }
            runCatching { helper?.dispose() }
            runCatching { from?.dispose() }
        }
    }

    private suspend fun connect(c: TalkCall) {
        val ice = c.ice ?: return
        if (c.over || c.pc != null) return
        val pc = Rtc.forCalls(app).createPeerConnection(Rtc.config(ice, onlyRelay = !c.direct), object : RtcEvents() {
            override fun onIceCandidate(x: IceCandidate) { main.post { if (now === c && !c.over) c.out.add(x) } }
            override fun onTrack(t: RtpTransceiver) {
                main.post {
                    if (c.over) return@post
                    c.seen += t
                    (t.receiver.track() as? VideoTrack)?.let { c.farVideo = it }
                }
            }
            override fun onConnectionChange(s: PeerConnection.PeerConnectionState) { main.post { if (now === c && !c.over) changed(c, s) } }
        }) ?: throw IllegalStateException("no connection object")
        c.pc = pc
        if (c.mine) {
            val both = { RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_RECV, listOf("me")) }
            pc.addTransceiver(c.mic, both())
            val cam = c.cam
            if (cam != null) pc.addTransceiver(cam, both()) else pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, both())
            limit(c)
        }
    }

    private fun changed(c: TalkCall, s: PeerConnection.PeerConnectionState) {
        when (s) {
            PeerConnection.PeerConnectionState.CONNECTED -> {
                c.up = true
                c.lostAt = 0
                if (c.startedAt == 0L) c.startedAt = tick()
                tellState(c)
                CallService.refresh(app)
                c.scope.launch { runCatching { check(c) } }
            }
            PeerConnection.PeerConnectionState.DISCONNECTED, PeerConnection.PeerConnectionState.FAILED -> {
                c.up = false
                if (c.lostAt == 0L) c.lostAt = tick()
                c.scope.launch {
                    if (s == PeerConnection.PeerConnectionState.DISCONNECTED) delay(3_000)
                    if (!c.up) c.turn.withLock { again(c) }
                }
            }
            else -> {}
        }
    }

    private fun video(c: TalkCall) = c.pc?.transceivers?.firstOrNull { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }?.sender

    private fun limit(c: TalkCall) = runCatching {
        val s = video(c) ?: return@runCatching
        val p = s.parameters
        // Through the relay the picture is lighter: its free traffic is small (the relay says how much).
        val most = if (c.relayed ?: !c.direct) (c.ice?.videoKbps ?: 500) * 1000 else 1_500_000
        p.encodings.forEach { it.maxBitrateBps = most }
        s.parameters = p
    }

    // ------------------------------------------------------------------------------------------------ agreeing on it
    private suspend fun makeOffer(c: TalkCall, restart: Boolean) {
        val pc = c.pc ?: return
        c.gen += 1
        c.out.clear()
        c.gotAnswer = false
        c.waiting.clear()
        val text = pc.offer(restart)
        if (c.over) return
        c.offer = JSONObject().put("t", "offer").put("gen", c.gen).put("sdp", text)
        c.offerAt = tick()
        c.sig.send(c.offer!!)
    }

    private fun ways(c: TalkCall) { c.out.again()?.let { c.sig.send(JSONObject().put("t", "ice").put("gen", c.gen).put("list", it)) } }

    /** Not connected (any more): the caller makes a new offer, the other side asks for one. */
    private suspend fun again(c: TalkCall) {
        if (c.over || c.up || !c.answered) return
        if (!c.mine) c.sig.send(JSONObject().put("t", "again"))
        else if (c.pc != null) makeOffer(c, restart = c.offer != null)
    }

    private suspend fun heard(c: TalkCall, o: JSONObject) {
        if (c.over) return
        val kind = o.optString("t")
        val gen = o.optInt("gen")
        when {
            kind == "bye" -> finish(c, "ended")
            kind == "state" -> { c.farCam = o.optBoolean("cam"); c.farFront = o.optBoolean("front"); c.farMic = o.optBoolean("mic", true) }
            kind == "ice" -> {
                if (gen < c.gen) return
                c.waiting += IceOut.read(o.optJSONArray("list"))
                c.waitingGen = gen
                flush(c)
            }
            c.mine && (kind == "ready" || kind == "again") -> {
                if (!c.answered) { taken(c, null) }  // they only say this once the server has given them the call
                connect(c)
                when {
                    c.offer == null -> makeOffer(c, false)
                    kind == "again" || c.gotAnswer -> if (!c.up && tick() - c.offerAt > 2_000) makeOffer(c, true)
                    else -> { c.sig.send(c.offer!!); ways(c) }
                }
            }
            c.mine && kind == "answer" && gen == c.gen && !c.gotAnswer -> {
                val pc = c.pc ?: return
                c.gotAnswer = true
                pc.theirs(SessionDescription.Type.ANSWER, o.optString("sdp"))
                flush(c)
            }
            !c.mine && kind == "offer" && c.answered -> {
                val had = c.answer
                if (gen == c.gen && had != null) { c.sig.send(had); ways(c); return }
                if (gen <= c.gen) return
                c.gen = gen
                c.answer = null
                connect(c)
                val pc = c.pc ?: return
                c.out.clear()
                pc.theirs(SessionDescription.Type.OFFER, o.optString("sdp"))
                if (c.over) return
                pc.transceivers.forEach { t ->
                    t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
                    if (t.sender.track() == null) t.sender.setTrack(if (t.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO) c.mic else c.cam, false)
                }
                val text = pc.answer()
                if (c.over) return
                limit(c)
                c.answer = JSONObject().put("t", "answer").put("gen", c.gen).put("sdp", text)
                c.sig.send(c.answer!!)
                flush(c)
            }
        }
    }

    private fun flush(c: TalkCall) {
        val pc = c.pc ?: return
        if (pc.remoteDescription == null || (c.mine && !c.gotAnswer) || c.waitingGen > c.gen) return
        c.waiting.forEach { runCatching { pc.addIceCandidate(it) } }
        c.waiting.clear()
    }

    private fun tellState(c: TalkCall) { c.sig.send(JSONObject().put("t", "state").put("cam", c.cam != null).put("front", c.front).put("mic", c.micOn && !c.held)) }

    /** How it goes, for the small words on the call screen. */
    private suspend fun check(c: TalkCall) {
        val w = (if (c.up) c.pc else null)?.way() ?: return
        if (c.over) return
        val s = w.all.firstOrNull { it.type == "inbound-rtp" && it.members["kind"] == "audio" }?.members
        val lost = (s?.get("packetsLost") as? Number)?.toLong() ?: 0
        val got = (s?.get("packetsReceived") as? Number)?.toLong() ?: 0
        val dl = lost - c.lost0
        val dg = got - c.got0
        c.lost0 = lost; c.got0 = got
        if (c.relayed != w.relay) { c.relayed = w.relay; limit(c) }
        c.weak = w.rttMs > 700 || (dl + dg > 30 && dl.toDouble() / (dl + dg) > 0.1)
    }

    /** A SIM call came over this one: quiet both ways until it ends. */
    private fun hold(c: TalkCall) {
        val h = audio.phoneCall
        if (h == c.held) return
        c.held = h
        c.mic?.setEnabled(c.micOn && !h)
        c.seen.forEach { t -> (t.receiver.track() as? AudioTrack)?.setEnabled(!h) }
        tellState(c)
    }

    // ------------------------------------------------------------------------------------------------ buttons
    fun setMic(on: Boolean) {
        val c = now ?: return
        c.micOn = on
        c.mic?.setEnabled(on && !c.held)
        tellState(c)
    }

    /** The camera on (it's allowed) or off. Returns words to show when it can't be opened. */
    fun setCam(on: Boolean): String? {
        val c = now?.takeIf { !it.over } ?: return null
        c.camPaused = false
        if (on) {
            if (!openCam(c)) return "The camera can't be opened. Another app may be using it."
            video(c)?.setTrack(c.cam, false)
            limit(c)
            audio.nowVideo()
        } else {
            video(c)?.setTrack(null, false)
            closeCam(c)
        }
        tellState(c)
        return null
    }

    fun flip() {
        val c = now ?: return
        val cap = c.capturer ?: return
        if (c.camBusy) return
        c.camBusy = true
        cap.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(front: Boolean) { main.post { c.front = front; c.camBusy = false; if (!c.over) tellState(c) } }
            override fun onCameraSwitchError(e: String?) { main.post { c.camBusy = false } }
        })
    }

    /** The call screen is out of sight (another app, the screen off): Android stops the camera there, so it's turned
     *  off properly and comes back with the screen. */
    fun screen(shown: Boolean) {
        val c = now?.takeIf { !it.over } ?: return
        if (!shown && c.cam != null) { setCam(false); c.camPaused = true }
        else if (shown && c.camPaused) setCam(true)
    }

    fun hangUp(why: String? = null) {
        val c = now ?: return
        if (c.over) return
        val on = c.answered
        if (on && c.room.isNotEmpty()) c.sig.send(JSONObject().put("t", "bye"))
        tell(c.support, c.id, if (on) "end" else if (c.mine) "cancel" else "decline", c.client)
        finish(c, why ?: if (on) "ended" else if (c.mine) "cancelled" else "declined")
    }

    private fun finish(c: TalkCall, state: String?, words: String? = null) {
        if (c.over) return
        c.end = words ?: when (state) {
            "declined" -> if (c.mine) "Declined" else "Call declined"
            "missed" -> if (c.mine) "No answer" else "Missed call"
            "busy" -> "On another call"
            "lost" -> "The connection was lost"
            else -> if (c.startedAt > 0) "Call ended · " + clock(tick() - c.startedAt) else "Call ended"
        }
        c.up = false
        c.scope.cancel()
        CallNotice.stopRing(app, c.id)
        if (c.room.isNotEmpty()) Live.leave(c.room)
        c.farVideo = null
        // Nothing is drawn from now on; what's slow to close goes to another thread, in this order.
        val pc = c.pc
        val mic = c.mic
        val from = c.micFrom
        val seen = c.seen.toList()
        c.pc = null; c.mic = null; c.micFrom = null; c.seen.clear()
        closeCam(c)
        closer.execute {
            runCatching { pc?.close() }
            runCatching { pc?.dispose() }
            main.post { seen.forEach { runCatching { it.dispose() } }; runCatching { mic?.dispose() }; runCatching { from?.dispose() } }
        }
        val quick = !c.mine && c.startedAt == 0L && words == null
        val stay = if (quick) 400L else if (words != null) 3_500L else 1_600L
        if (!quick) audio.tone(if (state == "busy") ToneGenerator.TONE_SUP_BUSY else ToneGenerator.TONE_PROP_PROMPT, if (state == "busy") 1_500 else 200)
        CallService.stop(app)
        scope.launch {
            delay(stay)
            if (now === c || now == null || now?.over == true) audio.stop()
            if (!busy) Live.release(TAG)
            if (now === c) now = null
        }
    }
}
