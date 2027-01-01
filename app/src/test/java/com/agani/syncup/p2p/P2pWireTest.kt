package com.agani.syncup.p2p

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the phone and the browser (static/share/p2p.js) must agree on, and putting a file together again. */
class P2pWireTest {
    private fun frame(id: Long, at: Long, data: ByteArray, from: Int, n: Int) = P2pWire.frame(id, at, data, from, n).let { b -> ByteArray(b.remaining()).also { b.get(it) } }

    @Test
    fun theNumberIsTheBrowsers() {
        // 1412: worked out by the page's own number() for these two.
        val a = "v=0\r\na=fingerprint:sha-256 AA:bb:01\r\na=setup:x"
        val b = "v=0\r\na=fingerprint:sha-256 0F:22:EE\r\n"
        assertEquals("1412", P2pWire.number(a, b))
        assertEquals("1412", P2pWire.number(b, a))
    }

    @Test
    fun framesSayWhereTheyGo() {
        val data = ByteArray(100) { it.toByte() }
        val f = frame(4_000_000_000L, 19_000_000_000L, data, 10, 50)     // far into a 20 GB film
        assertEquals(62, f.size)
        assertEquals(4_000_000_000L, P2pWire.id(f))
        assertEquals(19_000_000_000L, P2pWire.at(f))
        assertArrayEquals(data.copyOfRange(10, 60), f.copyOfRange(12, 62))
    }

    @Test
    fun aPieceComesTogetherInAnyOrder() {
        val from = 6L * P2pWire.WANT
        val len = P2pWire.CHUNK * 3 + 777
        val all = ByteArray(len) { (it * 31).toByte() }
        val w = Want(from, len) { ByteArray(P2pWire.WANT) }
        fun part(k: Int) = frame(1, from + k * P2pWire.CHUNK, all, k * P2pWire.CHUNK, minOf(P2pWire.CHUNK, len - k * P2pWire.CHUNK))
        assertEquals(listOf(from to len), w.missing())
        assertEquals(777, w.put(from + 3L * P2pWire.CHUNK, part(3)))
        assertEquals(P2pWire.CHUNK, w.put(from + P2pWire.CHUNK, part(1)))
        assertEquals(0, w.put(from + P2pWire.CHUNK, part(1)))            // came twice
        assertFalse(w.whole)
        assertEquals(listOf(from to P2pWire.CHUNK, from + 2L * P2pWire.CHUNK to P2pWire.CHUNK), w.missing())
        w.put(from, part(0))
        w.put(from + 2L * P2pWire.CHUNK, part(2))
        assertTrue(w.whole)
        assertTrue(w.missing().isEmpty())
        assertArrayEquals(all, w.data!!.copyOf(len))
    }

    @Test
    fun whatDoesntBelongIsLeftOut() {
        val w = Want(0, P2pWire.CHUNK * 2) { ByteArray(P2pWire.WANT) }
        val some = ByteArray(P2pWire.CHUNK)
        assertEquals(0, w.put(5, frame(1, 5, some, 0, P2pWire.CHUNK)))                          // not where a part starts
        assertEquals(0, w.put(0, frame(1, 0, some, 0, 100)))                                    // too short
        assertEquals(0, w.put(4L * P2pWire.CHUNK, frame(1, 4L * P2pWire.CHUNK, some, 0, P2pWire.CHUNK)))   // after its end
        assertEquals(0, Want(P2pWire.WANT.toLong(), 10) { some }.put(0, frame(1, 0, some, 0, 10)))         // before it
    }

    @Test
    fun codesAreEasyToReadOut() {
        repeat(200) { assertTrue(P2pWire.newCode().matches(Regex("[A-HJ-NP-Z2-9]{6}"))) }
    }
}
