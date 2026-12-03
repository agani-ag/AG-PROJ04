package com.agani.syncup.devices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LinkSealTest {
    private val key = ByteArray(16) { it.toByte() }

    @Test
    fun sealedTextComesBack() {
        val text = """{"op":"cmd","cmd":"type","text":"வணக்கம் hello","seq":17}"""
        assertEquals(text, LinkSeal.unseal(key, LinkSeal.seal(key, text)))
    }

    @Test
    fun eachSealLooksDifferent() {
        assertFalse(LinkSeal.seal(key, "same").contentEquals(LinkSeal.seal(key, "same")))
    }

    @Test
    fun anotherKeyCannotOpenIt() {
        val other = ByteArray(16) { (it + 1).toByte() }
        assertNull(LinkSeal.unseal(other, LinkSeal.seal(key, "secret")))
    }

    @Test
    fun aChangedMessageIsRefused() {
        val frame = LinkSeal.seal(key, """{"cmd":"key","code":23}""")
        frame[frame.size - 20] = (frame[frame.size - 20].toInt() xor 1).toByte()
        assertNull(LinkSeal.unseal(key, frame))
    }

    @Test
    fun junkIsRefused() {
        assertNull(LinkSeal.unseal(key, ByteArray(5)))
        assertNull(LinkSeal.unseal(key, ByteArray(40)))
    }
}
