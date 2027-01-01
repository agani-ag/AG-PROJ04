package com.agani.syncup.p2p

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.agani.syncup.data.ApiClient
import com.agani.syncup.devices.Drops
import com.agani.syncup.live.Live
import com.agani.syncup.quickshare.PickedFile
import com.agani.syncup.quickshare.QuickShare
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * SyncUp Share → Phone or computer (user, 1 Jan 2027: "I can P2P with PCs easily"). One meeting at a time ([session]); it goes on
 * while the person uses the rest of SyncUp, or another app (P2pService).
 */
object P2p {
    /** On mobile data, more than this is asked about first (it can eat a month's data). */
    const val MOBILE_ASK = 50L * 1024 * 1024
    var session by mutableStateOf<P2pSession?>(null)
        private set
    /** Looking for who has the typed code. */
    var looking by mutableStateOf(false)
        private set
    /** Why the last code didn't work. */
    var problem by mutableStateOf<String?>(null)
    /** A file left with the typed code (devices/Drops.kt): it's being saved. */
    var found by mutableStateOf<String?>(null)
    /** A code from a QR or a link (syncup://p2p/…, …/share/<code>/): SyncUp Share opens the page and connects. */
    var pendingCode by mutableStateOf<String?>(null)
    /** Files chosen before the other one is connected: offered as soon as it is. */
    var queued by mutableStateOf<List<PickedFile>>(emptyList())

    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    internal val front get() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    @android.annotation.SuppressLint("StaticFieldLeak")   // the application's own
    private lateinit var app: Context

    /** What to open on the computer. */
    val page: String get() = ApiClient.siteRoot.substringAfter("://") + "share"
    fun link(code: String) = ApiClient.siteRoot + "share/$code/"

    /** Connected (or looking for a lost connection). */
    val on get() = session?.let { it.state == P2pState.ON || it.state == P2pState.LOST } == true

    private fun init(context: Context) {
        app = context.applicationContext
        QuickShare.init(app)   // this phone's name
    }

    /** Show this phone's own code: the other side types or scans it, and this phone allows it. */
    fun host(context: Context) {
        init(context)
        leave()
        session = P2pSession(app, P2pWire.newCode(), host = true, QuickShare.myName).also { it.start() }
    }

    /** Somebody waits with [code]? (false too when there's no connection) */
    suspend fun waiting(code: String): Boolean {
        Live.hold(FIND)
        return try { Live.awaitOn(8_000) && !Live.who("room:p2p-$code").isNullOrEmpty() } finally { Live.release(FIND) }
    }

    fun join(context: Context, code: String) {
        if (looking) return
        init(context)
        problem = null
        found = null
        if (session?.code == code && session?.host == true) { problem = "That's this phone's own code. Type it on the other device."; return }
        looking = true
        main.launch {
            Live.hold(FIND)
            try {
                val online = Live.awaitOn(12_000)
                if (online && !Live.who("room:p2p-$code").isNullOrEmpty()) {
                    leave()
                    session = P2pSession(app, code, host = false, QuickShare.myName).also { it.start() }
                } else Drops.fetch(app, code)   // nobody's there now: a file left with this code?
                    .onSuccess { Drops.download(it); found = it.name.ifBlank { "the file" } }
                    .onFailure { problem = if (online) "Nothing was found with that code. Check it, and keep the other screen open." else "No connection. Check the internet and try again." }
            } finally { looking = false; Live.release(FIND) }
        }
    }

    /** End it (the other side is told) and go back to the start. */
    fun leave() {
        session?.let { it.leave(); P2pService.off(app) }
        session = null
        problem = null
        found = null
    }

    /** Files to send: now, or as soon as the other one is connected. */
    fun send(context: Context, uris: List<Uri>, onUnreadable: () -> Unit = {}) {
        init(context)
        main.launch {
            val list = withContext(Dispatchers.IO) {
                QuickShare.describe(uris).map { p -> if (p.size >= 0) p else PickedFile(p.uri, p.name, P2pSource.size(app, p.uri), p.mime) }.filter { it.size >= 0 }
            }
            if (list.size < uris.size) onUnreadable()
            if (list.isEmpty()) return@launch
            val s = session
            if (s != null && on) s.offer(list) else queued = queued + list
        }
    }

    internal fun takeQueued(): List<PickedFile> = queued.also { queued = emptyList() }

    /** The session's news: the notification and the locks follow. */
    internal fun changed(s: P2pSession) { main.launch { if (s === session || session == null) P2pService.follow(app, s) } }

    private const val FIND = "p2p-find"
}
