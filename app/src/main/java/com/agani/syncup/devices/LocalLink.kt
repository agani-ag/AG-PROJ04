package com.agani.syncup.devices

import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/**
 * Same Wi-Fi, straight to the TV (user, 3 Dec 2026: the remote should feel instant). A TV with SyncUp open listens
 * on its home network and puts where (its addresses, a port and a fresh key) in its "here" — which goes only to the
 * account's own devices, through SyncUp Live. The remote then sends its keys, typing and pointer straight there
 * instead of across the internet. When it can't connect (another network, mobile data) or the line drops, everything
 * goes through SyncUp Live as before. Each message is sealed with the key (AES-GCM: nobody else on the network can
 * read or change it) and numbered (an old one sent again is ignored).
 */
object LocalLink {
    data class Info(val ips: List<String>, val port: Int, val key: String)

    private val main = Handler(Looper.getMainLooper())
    private val random = SecureRandom()

    // ================================================================== the TV: listening
    private var server: ServerSocket? = null
    private val myKey: ByteArray by lazy { ByteArray(16).also { random.nextBytes(it) } }
    private val lastSeq = ConcurrentHashMap<String, Long>()
    private val clients = AtomicInteger(0)
    private val connected = ConcurrentHashMap.newKeySet<Socket>()
    private const val MAX_CLIENTS = 4
    private const val MAX_FRAME = 60_000

    /** A message that came straight here (main thread): MyDevices runs it. */
    var onMessage: ((JSONObject) -> Unit)? = null

    /** Start listening (if not yet) and say where; null when there's no home network. */
    @Synchronized
    fun serve(): Info? {
        val ips = localIps()
        if (ips.isEmpty()) return null
        val s = server?.takeIf { !it.isClosed } ?: runCatching { ServerSocket(0) }.getOrNull()?.also { srv ->
            server = srv
            thread(name = "syncup-link", isDaemon = true) { accept(srv) }
        } ?: return null
        return Info(ips, s.localPort, Base64.encodeToString(myKey, Base64.NO_WRAP))
    }

    /** SyncUp went to the background: stop listening and hang up (remotes go back to SyncUp Live at once). */
    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        connected.toList().forEach { runCatching { it.close() } }
    }

    private fun accept(srv: ServerSocket) {
        while (!srv.isClosed) {
            val c = runCatching { srv.accept() }.getOrNull() ?: break
            if (clients.incrementAndGet() > MAX_CLIENTS) {
                clients.decrementAndGet()
                runCatching { c.close() }
                continue
            }
            connected += c
            thread(isDaemon = true) {
                try { serveOne(c) } finally {
                    connected -= c
                    clients.decrementAndGet()
                    runCatching { c.close() }
                }
            }
        }
    }

    private fun serveOne(c: Socket) {
        runCatching {
            c.tcpNoDelay = true
            c.soTimeout = 5_000  // the first message must come at once (the remote's hello)
            val input = DataInputStream(BufferedInputStream(c.getInputStream()))
            var alive: Thread? = null
            try {
                while (true) {
                    val n = input.readUnsignedShort()
                    if (n < 29 || n > MAX_FRAME) break
                    val frame = ByteArray(n).also { input.readFully(it) }
                    val d = unseal(myKey, frame)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: break  // wrong key: hang up
                    if (alive == null) {
                        // A real remote: stay open while it's open, and tick every second so it knows the TV is still here.
                        c.soTimeout = 0
                        val out = c.getOutputStream()
                        alive = thread(isDaemon = true) {
                            runCatching { while (!c.isClosed) { out.write(1); out.flush(); Thread.sleep(1_000) } }
                            runCatching { c.close() }
                        }
                    }
                    val from = d.optString("from")
                    val seq = d.optLong("seq")
                    if (seq <= (lastSeq[from] ?: 0L)) continue  // sent before: ignore
                    lastSeq[from] = seq
                    main.post { onMessage?.invoke(d) }
                }
            } finally {
                alive?.interrupt()
            }
        }
    }

    /** This device's home-network addresses (Wi-Fi / Ethernet first). */
    private fun localIps(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
            .distinct()
            .take(4)
    }.getOrDefault(emptyList())

    // ================================================================== the remote: one line to the TV it controls
    private class Line(val dev: String, val info: Info, val key: ByteArray, val socket: Socket, val out: DataOutputStream)

    private val sender = Executors.newSingleThreadExecutor { r -> Thread(r, "syncup-link-out").apply { isDaemon = true } }
    @Volatile private var line: Line? = null
    private var seq = System.currentTimeMillis() * 1000

    /** The device the remote reaches straight now (Compose state: "same Wi-Fi"). */
    var direct by mutableStateOf<String?>(null)
        private set

    /** Try a line to [dev]: its addresses one by one, a moment each. [hello] is the first message. */
    fun open(dev: String, info: Info, hello: JSONObject) {
        sender.execute {
            val now = line
            if (now != null && now.dev == dev && now.info == info && !now.socket.isClosed) return@execute
            drop()
            val key = runCatching { Base64.decode(info.key, Base64.NO_WRAP) }.getOrNull()?.takeIf { it.size == 16 } ?: return@execute
            for (ip in info.ips) {
                val s = Socket()
                val ok = runCatching {
                    s.connect(InetSocketAddress(ip, info.port), 700)
                    s.tcpNoDelay = true
                }.isSuccess
                if (!ok) {
                    runCatching { s.close() }
                    continue
                }
                val l = Line(dev, info, key, s, DataOutputStream(BufferedOutputStream(s.getOutputStream())))
                if (!write(l, hello)) {
                    runCatching { s.close() }
                    continue
                }
                line = l
                main.post { if (line === l) direct = dev }
                thread(isDaemon = true) { watch(l) }
                return@execute
            }
        }
    }

    /** The remote closed: hang up. */
    fun close() = sender.execute { drop() }

    /**
     * Send [data] straight to [dev] when there's a line to it (true); false = send it through SyncUp Live. If the line
     * breaks while sending, [fallback] gets the message to send that way.
     */
    fun send(dev: String, data: JSONObject, fallback: (JSONObject) -> Unit): Boolean {
        val l = line ?: return false
        if (l.dev != dev || l.socket.isClosed) return false
        sender.execute {
            if (line !== l || !write(l, data)) {
                if (line === l) drop()
                fallback(data)
            }
        }
        return true
    }

    // The TV ticks every second; three seconds of nothing (it closed, or this phone left the Wi-Fi) ends the line.
    private fun watch(l: Line) {
        runCatching {
            l.socket.soTimeout = 3_000
            val input = l.socket.getInputStream()
            while (input.read() >= 0) Unit
        }
        sender.execute { if (line === l) drop() }
    }

    private fun drop() {
        val l = line ?: return
        line = null
        runCatching { l.socket.close() }
        main.post { if (line == null) direct = null }
    }

    private fun write(l: Line, data: JSONObject): Boolean = runCatching {
        data.put("seq", ++seq)
        val frame = seal(l.key, data.toString())
        if (frame.size > MAX_FRAME) error("too big")
        l.out.writeShort(frame.size)
        l.out.write(frame)
        l.out.flush()
    }.isSuccess

    private fun seal(key: ByteArray, text: String) = LinkSeal.seal(key, text)
    private fun unseal(key: ByteArray, frame: ByteArray) = LinkSeal.unseal(key, frame)
}

/** Sealing a same-Wi-Fi message: AES-GCM with the TV's key, a fresh 12-byte nonce in front each time. */
internal object LinkSeal {
    private val random = SecureRandom()

    fun seal(key: ByteArray, text: String): ByteArray {
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        return nonce + c.doFinal(text.toByteArray(Charsets.UTF_8))
    }

    /** The text, or null when it wasn't sealed with [key] or was changed on the way. */
    fun unseal(key: ByteArray, frame: ByteArray): String? = runCatching {
        if (frame.size < 12 + 16) return null
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, frame, 0, 12))
        String(c.doFinal(frame, 12, frame.size - 12), Charsets.UTF_8)
    }.getOrNull()
}
