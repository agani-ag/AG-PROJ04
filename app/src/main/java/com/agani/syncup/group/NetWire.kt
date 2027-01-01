package com.agani.syncup.group

import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A group over the internet (user, 1 Jan 2027): what two phones say to each other, and how it's sealed. Plain Kotlin
 * (no Android), so it's tested on the PC.
 *
 * Joining, like Nearby's: the phones make fresh keys, both show the same 4 digits, and the host accepts.
 *   guest → host  hi {c: hash of its key and a random number}     (so neither side can pick its key to fit the digits)
 *   host → guest  hi {p: its key, n: random, host, group}
 *   guest → host  key {p, n}                                      … both now have the secret, and the digits
 * From here on everything is sealed (AES-GCM) with keys only these two phones have; the relay just passes it on.
 *   guest → host  me {token, name, proof?}     proof: the secret it was given last time — back after a drop, no Accept
 *   host → guest  ok {gk, ctr, resume, lan?}   gk: the group's key, for what the host sends to everyone at once
 */
internal object NetCrypto {
    private val random = SecureRandom()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    fun keyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun publicKey(encoded: ByteArray): PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(encoded))

    fun commitment(publicKey: ByteArray, nonce: ByteArray): ByteArray = sha256(publicKey, nonce)

    private fun sha256(vararg parts: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").let { d -> parts.forEach { d.update(ByteBuffer.allocate(4).putInt(it.size).array()); d.update(it) }; d.digest() }

    fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    /** Both phones' view of one joining: everything that was said, and the secret made from it. */
    class Session(mine: KeyPair, other: ByteArray, hostKey: ByteArray, hostNonce: ByteArray, guestKey: ByteArray, guestNonce: ByteArray) {
        private val said = sha256(hostKey, hostNonce, guestKey, guestNonce)
        private val secret: ByteArray = KeyAgreement.getInstance("ECDH").run {
            init(mine.private)
            doPhase(publicKey(other), true)
            hmac(said, generateSecret())
        }

        /** The 4 digits both phones show. */
        val digits: String = "%04d".format((ByteBuffer.wrap(hmac(said, "digits".toByteArray())).int.toLong() and 0xFFFFFFFFL) % 10_000)

        /** A key for one direction and one way ("g>h relay", "h>g lan"…). */
        fun key(what: String): ByteArray = hmac(secret, what.toByteArray()).copyOf(16)

        /** Shows I know [resume] (given at the last joining) — only good for this joining. */
        fun proof(resume: ByteArray): ByteArray = hmac(resume, said)
    }

    fun same(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    fun unhex(s: String): ByteArray? =
        if (s.length % 2 != 0 || s.any { Character.digit(it, 16) < 0 }) null else ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

/** Seals one direction's messages: [number: 8][sealed]. The number is the nonce, so one key never repeats it. */
internal class NetSealer(key: ByteArray) {
    private val key = SecretKeySpec(key, "AES")
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")

    /** The next message's number. */
    var next = 0L
        private set

    /** [head] (kept readable in front) + the number + [plain], sealed. Not thread safe: sealing and sending go together. */
    fun seal(head: ByteArray, plain: ByteArray): ByteArray {
        val n = next++
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce(n)))
        val out = ByteArray(head.size + 8 + plain.size + 16)
        System.arraycopy(head, 0, out, 0, head.size)
        ByteBuffer.wrap(out, head.size, 8).putLong(n)
        cipher.doFinal(plain, 0, plain.size, out, head.size + 8)
        return out
    }

    companion object {
        fun nonce(n: Long): ByteArray = ByteBuffer.allocate(12).putInt(0).putLong(n).array()
    }
}

/** Opens what a [NetSealer] sealed: in order only, so nothing can be sent again or changed on the way. */
internal class NetOpener(key: ByteArray, private var from: Long = 0) {
    private val key = SecretKeySpec(key, "AES")
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")

    /** The message in [frame] from [at] on, or null when it isn't genuine (or is an old one). */
    fun open(frame: ByteArray, at: Int): ByteArray? = runCatching {
        if (frame.size - at < 8 + 16) return null
        val n = ByteBuffer.wrap(frame, at, 8).long
        if (n < from) return null
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, NetSealer.nonce(n)))
        cipher.doFinal(frame, at + 8, frame.size - at - 8).also { from = n + 1 }
    }.getOrNull()
}

/** What's inside a sealed message. */
internal object NetWire {
    const val VERSION = 1

    /** The first byte of a frame: joining (readable JSON), sealed for one phone, sealed with the group's key. */
    const val F_HELLO: Byte = 1
    const val F_PAIR: Byte = 2
    const val F_GROUP: Byte = 3

    private const val K_MESSAGE: Byte = 1
    private const val K_PART: Byte = 2
    private const val K_GOT: Byte = 3
    private const val K_CANCEL: Byte = 4
    private const val K_CONTROL: Byte = 5

    /** What a big thing turns into when all of it is here. */
    const val AS_BYTES: Byte = 0
    const val AS_FILE: Byte = 1

    /** A big thing goes in parts this size; each is reported back ("got"), which sets how fast the next ones go. */
    const val PART = 64 * 1024

    sealed interface In
    /** A small message for the modes. */
    class Message(val body: ByteArray) : In
    /** Bytes [at]… of thing [id], [total] long in all. */
    class Part(val id: Long, val kind: Byte, val total: Long, val at: Long, val data: ByteArray, val start: Int, val len: Int) : In
    /** The other phone has thing [id] up to [upTo]. */
    class Got(val id: Long, val upTo: Long) : In
    class Cancel(val id: Long) : In
    class Control(val o: JSONObject) : In

    fun message(body: ByteArray): ByteArray = ByteArray(body.size + 1).also { it[0] = K_MESSAGE; System.arraycopy(body, 0, it, 1, body.size) }

    fun part(id: Long, kind: Byte, total: Long, at: Long, data: ByteArray, len: Int): ByteArray =
        ByteBuffer.allocate(26 + len).put(K_PART).putLong(id).put(kind).putLong(total).putLong(at).put(data, 0, len).array()

    fun got(id: Long, upTo: Long): ByteArray = ByteBuffer.allocate(17).put(K_GOT).putLong(id).putLong(upTo).array()

    fun cancel(id: Long): ByteArray = ByteBuffer.allocate(9).put(K_CANCEL).putLong(id).array()

    fun control(o: JSONObject): ByteArray = o.toString().toByteArray(Charsets.UTF_8).let { b ->
        ByteArray(b.size + 1).also { it[0] = K_CONTROL; System.arraycopy(b, 0, it, 1, b.size) }
    }

    fun parse(plain: ByteArray): In? = runCatching {
        val b = ByteBuffer.wrap(plain)
        when (b.get()) {
            K_MESSAGE -> Message(plain.copyOfRange(1, plain.size))
            K_PART -> Part(b.long, b.get(), b.long, b.long, plain, 26, plain.size - 26)
                .takeIf { it.total > 0 && it.at >= 0 && it.len > 0 && it.at + it.len <= it.total }
            K_GOT -> Got(b.long, b.long)
            K_CANCEL -> Cancel(b.long)
            K_CONTROL -> Control(JSONObject(String(plain, 1, plain.size - 1, Charsets.UTF_8)))
            else -> null
        }
    }.getOrNull()
}
