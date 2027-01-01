package com.agani.syncup.live

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.agani.syncup.data.ApiClient
import com.agani.syncup.data.TokenStore
import com.agani.syncup.push.DeviceRegistrar
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The server's ticket for the relay (GET live/ticket). */
data class LiveTicketDto(
    val url: String = "",
    val ticket: String = "",
    val exp: Long = 0,
    val sub: String = "",
    val listen: List<String> = emptyList(),
    @SerializedName("error") val error: String? = null,
)

/** One message from the relay: [data] sent by [from] to [room]. */
data class LiveMessage(val room: String, val from: String, val data: JSONObject)

/**
 * SyncUp Live (user, 2 Dec 2026): the common live engine. While SyncUp is open, the phone keeps ONE WebSocket out to
 * the SyncUp relay (a Cloudflare Worker — AG-PROJ01 cloudflare/live-relay) and gets small signals at once: a chat
 * changed, someone is typing, who's in a room, a Together activity's state. Content still goes through the API.
 * No relay set up (config "live_url" blank), no connection or the app in the background → features poll and get
 * pushes as before; nothing depends on Live being up.
 *
 * Rooms come from the server's ticket: acct:<id>, agents, pesu:<code>, dev:<id>. Share and the Together activities
 * use their own rooms: [join] "room:<a name only its members know>", [publish] to it, [on] to hear it, [who] to see
 * who's there.
 */
object Live {
    enum class State { OFF, CONNECTING, ON }
    private const val KEY_URL = "url"

    var state by mutableStateOf(State.OFF)
        private set
    /** The ticket's own rooms (acct:…, pesu:…), once connected. */
    @Volatile var rooms: List<String> = emptyList()
        private set
    @Volatile var me: String = ""
        private set

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder().dns(RelayDns).connectTimeout(5, TimeUnit.SECONDS).pingInterval(25, TimeUnit.SECONDS).build()
    private val listeners = CopyOnWriteArrayList<(LiveMessage) -> Unit>()
    private val connected = CopyOnWriteArrayList<() -> Unit>()
    private val joined = ConcurrentHashMap.newKeySet<String>()
    private val asking = ConcurrentHashMap<String, CompletableDeferred<List<String>>>()
    @Volatile private var url = ""
    @Volatile private var foreground = false
    @Volatile private var socket: WebSocket? = null
    @Volatile private var generation = 0
    private var retry: Job? = null
    private var attempts = 0
    /** Between two tries: nothing happens until the wait is over ([hurry] ends it). */
    @Volatile private var sleeping = false
    /** How many need the connection this moment ([awaitOn]). */
    private val waiting = AtomicInteger()
    /** The network the connection was made on. */
    @Volatile private var via: Network? = null

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                foreground = true
                // Kept open in the background ([hold]): say again what the others were told had stopped.
                if (state == State.ON) connected.forEach { runCatching { it() } }
                ensure()
            }
            override fun onStop(owner: LifecycleOwner) {
                foreground = false
                closing.forEach { runCatching { it() } }  // last words first (e.g. "bye" to my other devices)
                if (holds.isEmpty()) close()
            }
        })
        watchNetwork()
    }

    /** Another network (Wi-Fi came, mobile data took over, back from a lift): what was open on the old one is dead or soon
     *  will be, so connect again at once. Before (found 1 Jan 2027) the next try could be a minute away, and a call made
     *  meanwhile ended with "No connection". */
    private fun watchNetwork() {
        runCatching {
            connectivity()?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    ApiClient.networkChanged()
                    main.post {
                        if (!wanted || url.isBlank()) return@post
                        if (sleeping || (socket != null || retry?.isActive == true) && via != network) { attempts = 0; reconnect() }
                    }
                }
            })
        }
    }

    private fun connectivity() = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    /** Somebody needs it now: don't sit out the wait between two tries. */
    private fun hurry() {
        if (sleeping && wanted) { attempts = 0; reconnect() }
    }

    private val holds = ConcurrentHashMap.newKeySet<String>()
    private val wanted get() = foreground || holds.isNotEmpty()

    /** Keep the connection open in the background too while [tag] needs it: a ringing or running call, a big file going
     *  straight to another device. Always paired with [release]. */
    fun hold(tag: String) {
        holds += tag
        // Woken by a push (a call), the config hasn't been fetched in this run: the address from last time.
        if (url.isBlank()) url = prefs().getString(KEY_URL, null).orEmpty()
        ensure()
    }

    private fun prefs() = app.getSharedPreferences("live", Context.MODE_PRIVATE)

    fun release(tag: String) {
        holds -= tag
        if (!wanted) close()
    }

    /** Wait until it's connected (it may just be starting), at most [ms]. */
    suspend fun awaitOn(ms: Long = 10_000): Boolean {
        waiting.incrementAndGet()
        main.post { hurry() }
        return try {
            withTimeoutOrNull(ms) {
                while (state != State.ON || socket == null) delay(50)
                true
            } ?: false
        } finally { waiting.decrementAndGet() }
    }

    private val closing = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /** SyncUp is going to the background: said just before the connection closes (main thread). */
    fun onClosing(fn: () -> Unit) { closing += fn }

    /** The relay's address from the server's config ("" = none). */
    fun setUrl(context: Context, value: String) {
        init(context)
        if (prefs().getString(KEY_URL, null) != value) prefs().edit().putString(KEY_URL, value).apply()
        if (value == url) return
        url = value
        reconnect()
    }

    /** Signed in or out, or a Pesu ID made or deleted: a new ticket with the new rooms. */
    fun reconnect() {
        close()
        ensure()
    }

    /** Hear every message (the listener runs on the main thread). Returns a remover. */
    fun on(listener: (LiveMessage) -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    /** Each time the relay connects (main thread): e.g. say "here" to my other devices. */
    fun onConnected(fn: () -> Unit) { connected += fn }

    /** Send [data] to everyone else listening to [room]. False when not connected (use the API / polling instead). */
    fun publish(room: String, data: JSONObject): Boolean {
        val ws = socket ?: return false
        if (state != State.ON) return false
        return ws.send(JSONObject().put("t", "pub").put("room", room).put("data", data).toString())
    }

    /** Listen to a "room:…" room too (kept across reconnects until [leave]). */
    fun join(room: String) {
        joined += room
        socket?.send(JSONObject().put("t", "join").put("room", room).toString())
    }

    fun leave(room: String) {
        joined -= room
        socket?.send(JSONObject().put("t", "leave").put("room", room).toString())
    }

    /** Who listens to [room] right now (their ticket names, e.g. "pesu:ABCD2345"); null when not connected. */
    suspend fun who(room: String): List<String>? {
        val ws = socket ?: return null
        val wait = CompletableDeferred<List<String>>()
        asking[room] = wait
        if (!ws.send(JSONObject().put("t", "who").put("room", room).toString())) return null
        return withTimeoutOrNull(4_000) { wait.await() }.also { asking.remove(room) }
    }

    // ------------------------------------------------------------------ the connection
    private fun ensure() {
        if (!::app.isInitialized || !wanted || url.isBlank() || socket != null || retry?.isActive == true) return
        val gen = ++generation
        state = State.CONNECTING
        retry = scope.launch { open(gen) }
    }

    private fun close() {
        generation++
        retry?.cancel()
        retry = null
        sleeping = false
        socket?.close(1000, "bye")
        socket = null
        state = State.OFF
    }

    /** A fresh ticket for this phone from the server (throws without a connection). A far-away group uses one too. */
    internal suspend fun ticket(context: Context): LiveTicketDto {
        val token = TokenStore(context).token()
        return ApiClient.service.liveTicket(
            token?.let { "Bearer $it" }, com.agani.syncup.pesu.Pesu.keyFor(context),
            TokenStore(context).deviceId(), DeviceRegistrar.deviceSecret(context),
        )
    }

    private suspend fun open(gen: Int) {
        via = connectivity()?.activeNetwork
        val ticket = runCatching { ticket(app) }.getOrNull()
        if (gen != generation) return
        if (ticket == null || ticket.ticket.isBlank() || ticket.url.isBlank()) {
            later(gen)
            return
        }
        val request = Request.Builder().url(ticket.url + "?ticket=" + URLEncoder.encode(ticket.ticket, "UTF-8")).build()
        val ws = client.newWebSocket(request, Listener(gen))
        if (gen == generation) socket = ws else ws.cancel()  // closed or started again meanwhile
    }

    /** Try again a little later (2 s, 4 s … up to a minute; every second while somebody waits for it) while the app is open. */
    private fun later(gen: Int) {
        if (gen != generation) return
        socket = null
        state = if (wanted && url.isNotBlank()) State.CONNECTING else State.OFF
        if (!wanted || url.isBlank()) return
        val wait = if (waiting.get() > 0) 1_000L else (2_000L shl attempts.coerceAtMost(5)).coerceAtMost(60_000L)
        attempts++
        sleeping = true
        retry = scope.launch {
            delay(wait)
            if (gen == generation) sleeping = false
            if (gen == generation && wanted) {
                val next = ++generation
                open(next)
            }
        }
    }

    private class Listener(private val gen: Int) : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            if (gen != generation) return
            val m = runCatching { JSONObject(text) }.getOrNull() ?: return
            when (m.optString("t")) {
                "hello" -> {
                    attempts = 0
                    me = m.optString("sub")
                    rooms = m.optJSONArray("rooms").strings()
                    joined.forEach { webSocket.send(JSONObject().put("t", "join").put("room", it).toString()) }
                    main.post {
                        state = State.ON
                        connected.forEach { runCatching { it() } }
                    }
                }
                "msg" -> {
                    val msg = LiveMessage(m.optString("room"), m.optString("from"), m.optJSONObject("data") ?: JSONObject())
                    main.post { listeners.forEach { runCatching { it(msg) } } }
                }
                "who" -> asking.remove(m.optString("room"))?.complete(m.optJSONArray("subs").strings())
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = gone()

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = gone()

        private fun gone() {
            if (gen != generation) return
            main.post { if (gen == generation) { socket = null; later(gen) } }
        }
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }
}
