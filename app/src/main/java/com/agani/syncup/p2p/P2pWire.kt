package com.agani.syncup.p2p

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The parts of straight-to-the-computer sharing both sides must agree on (the browser's are in AG-PROJ01
 * static/share/p2p.js — change both together). No Android in here, so it's tested on the PC (P2pWireTest).
 */
internal object P2pWire {
    /** The most of a file in one frame, and its head: 4 bytes file id, 8 bytes where it goes (big endian). */
    const val CHUNK = 60 * 1024
    const val HEAD = 12
    /** The receiver asks for a file in pieces of this size. */
    const val WANT = 2 * 1024 * 1024
    /** Extra connections that carry the files (one connection alone doesn't fill a good Wi-Fi). */
    const val LANES = 3

    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private val random = SecureRandom()

    fun newCode(): String = buildString { repeat(6) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    /** The certificate's fingerprint in a connection description: who the other device is. */
    fun print(sdp: String): String = Regex("""a=fingerprint:(\S+ \S+)""").find(sdp)?.groupValues?.get(1)?.uppercase().orEmpty()

    /** Both fingerprints → the 4-digit number both screens show. */
    fun number(a: String, b: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(listOf(print(a), print(b)).sorted().joinToString("|").toByteArray())
        val n = ((d[0].toLong() and 0xff) shl 24) or ((d[1].toLong() and 0xff) shl 16) or ((d[2].toLong() and 0xff) shl 8) or (d[3].toLong() and 0xff)
        return (n % 10000).toString().padStart(4, '0')
    }

    fun frame(id: Long, at: Long, data: ByteArray, from: Int, n: Int): ByteBuffer =
        ByteBuffer.allocate(HEAD + n).apply { putInt(id.toInt()); putLong(at); put(data, from, n); flip() }

    fun id(frame: ByteArray): Long = ByteBuffer.wrap(frame).getInt(0).toLong() and 0xffffffffL
    fun at(frame: ByteArray): Long = ByteBuffer.wrap(frame).getLong(4)
}

/** One piece of a file this side asked for: [len] bytes from [from], filled by frames in any order. */
internal class Want(val from: Long, val len: Int, private val buffer: () -> ByteArray) {
    private val seen = BooleanArray((len + P2pWire.CHUNK - 1) / P2pWire.CHUNK)
    private var n = 0
    var data: ByteArray? = null
        private set
    val whole get() = n == len

    /** A frame for this piece. Returns how many new bytes it brought (0: had them, or it doesn't belong here). */
    fun put(at: Long, frame: ByteArray): Int {
        val off = (at - from).toInt()
        val size = frame.size - P2pWire.HEAD
        if (at < from || off >= len || off % P2pWire.CHUNK != 0 || size != minOf(P2pWire.CHUNK, len - off)) return 0
        val k = off / P2pWire.CHUNK
        if (seen[k]) return 0
        seen[k] = true
        val d = data ?: buffer().also { data = it }
        System.arraycopy(frame, P2pWire.HEAD, d, off, size)
        n += size
        return size
    }

    /** What hasn't come, as (from, length), neighbours together. */
    fun missing(): List<Pair<Long, Int>> = buildList {
        var k = 0
        while (k < seen.size) {
            if (seen[k]) { k++; continue }
            var e = k
            while (e + 1 < seen.size && !seen[e + 1]) e++
            add(from + k.toLong() * P2pWire.CHUNK to minOf(len, (e + 1) * P2pWire.CHUNK) - k * P2pWire.CHUNK)
            k = e + 1
        }
    }
}
