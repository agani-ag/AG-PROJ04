package com.agani.syncup.group

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random

/** A group over the internet: joining keys, sealing, and sending big things without holding up small ones. */
class NetGroupTest {
    // ---------------------------------------------------------------- keys
    private fun pair(): Pair<NetCrypto.Session, NetCrypto.Session> {
        val host = NetCrypto.keyPair()
        val guest = NetCrypto.keyPair()
        val hn = NetCrypto.randomBytes(16)
        val gn = NetCrypto.randomBytes(16)
        val h = host.public.encoded
        val g = guest.public.encoded
        return NetCrypto.Session(host, g, h, hn, g, gn) to NetCrypto.Session(guest, h, h, hn, g, gn)
    }

    @Test
    fun bothPhonesShowTheSameDigitsAndHaveTheSameKeys() {
        repeat(5) {
            val (host, guest) = pair()
            assertEquals(host.digits, guest.digits)
            assertTrue(host.digits.matches(Regex("\\d{4}")))
            assertArrayEquals(host.key("g>h relay"), guest.key("g>h relay"))
            assertFalse(host.key("g>h relay").contentEquals(host.key("h>g relay")))
        }
    }

    @Test
    fun someoneInTheMiddleGetsOtherDigitsAndKeys() {
        // The one in the middle has a secret with each side, but the two sides' digits and keys don't match.
        val (host, _) = pair()
        val (_, guest) = pair()
        assertFalse(host.key("x").contentEquals(guest.key("x")))
        val different = (1..20).count { pair().first.digits != pair().second.digits }
        assertTrue("digits nearly always differ ($different of 20)", different >= 18)
    }

    @Test
    fun comingBackNeedsTheSecretAndThisJoining() {
        val (host, guest) = pair()
        val secret = NetCrypto.randomBytes(16)
        assertArrayEquals(host.proof(secret), guest.proof(secret))
        assertFalse(NetCrypto.same(host.proof(secret), guest.proof(NetCrypto.randomBytes(16))))
        assertFalse("an old proof is no use", NetCrypto.same(host.proof(secret), pair().second.proof(secret)))
    }

    @Test
    fun hexGoesBothWays() {
        val b = NetCrypto.randomBytes(33)
        assertArrayEquals(b, NetCrypto.unhex(NetCrypto.hex(b)))
        assertNull(NetCrypto.unhex("abc"))
        assertNull(NetCrypto.unhex("zz"))
    }

    // ---------------------------------------------------------------- sealing
    @Test
    fun aSealedMessageOpensOnceAndOnlyUnchanged() {
        val key = NetCrypto.randomBytes(16)
        val out = NetSealer(key)
        val into = NetOpener(key)
        val head = byteArrayOf(1, 7, 2)
        val a = out.seal(head, "play".toByteArray())
        val b = out.seal(head, "pause".toByteArray())
        assertArrayEquals(head, a.copyOf(3))
        assertEquals("play", String(into.open(a, 3)!!))
        assertNull("sent again", into.open(a, 3))
        val changed = b.clone().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertNull("changed", into.open(changed, 3))
        assertEquals("the real one still opens", "pause", String(into.open(b, 3)!!))
        assertNull("another key", NetOpener(NetCrypto.randomBytes(16)).open(out.seal(head, ByteArray(5)), 3))
        assertNull("too short", into.open(ByteArray(10), 3))
    }

    @Test
    fun aNewGuestOnlyReadsFromWhenTheyCameIn() {
        val key = NetCrypto.randomBytes(16)
        val out = NetSealer(key)
        val before = out.seal(ByteArray(0), "before".toByteArray())
        val guest = NetOpener(key, out.next)
        assertNull(guest.open(before, 0))
        assertEquals("after", String(guest.open(out.seal(ByteArray(0), "after".toByteArray()), 0)!!))
    }

    @Test
    fun partsAndReportsReadBack() {
        val data = ByteArray(100) { it.toByte() }
        val p = NetWire.parse(NetWire.part(-5L, NetWire.AS_FILE, 1_000, 300, data, 50)) as NetWire.Part
        assertEquals(-5L, p.id)
        assertEquals(1_000L, p.total)
        assertEquals(300L, p.at)
        assertArrayEquals(data.copyOf(50), p.data.copyOfRange(p.start, p.start + p.len))
        val g = NetWire.parse(NetWire.got(9L, 64L)) as NetWire.Got
        assertEquals(64L, g.upTo)
        assertEquals(9L, (NetWire.parse(NetWire.cancel(9L)) as NetWire.Cancel).id)
        assertEquals("hi", String((NetWire.parse(NetWire.message("hi".toByteArray())) as NetWire.Message).body))
        assertNull("past the end", NetWire.parse(NetWire.part(1, NetWire.AS_BYTES, 10, 5, data, 50)))
        assertNull(NetWire.parse(ByteArray(0)))
        assertNull(NetWire.parse(byteArrayOf(2, 1)))
    }

    // ---------------------------------------------------------------- a slow line between two phones
    /** Phones at the end of a line that carries [bytesPerSec]; each puts things together and reports back. */
    private inner class Line(bytesPerSec: Long, guests: List<Int>, slow: Map<Int, Long> = emptyMap()) : NetPipe.Report {
        val done: MutableMap<Int, MutableList<Long>> = ConcurrentHashMap()
        val failed: MutableList<Long> = Collections.synchronizedList(ArrayList())
        val bytes: MutableMap<Int, MutableList<ByteArray>> = ConcurrentHashMap()
        /** How long each small message took, in ms. */
        val waits: MutableList<Long> = Collections.synchronizedList(ArrayList())
        @Volatile var sent = 0L
        private val wire = LinkedBlockingQueue<Pair<List<Int>, ByteArray>>()
        private val queues = guests.associateWith { LinkedBlockingQueue<ByteArray>() }
        private val inboxes = guests.associateWith { who ->
            NetInbox({ File.createTempFile("net", "in") }, object : NetInbox.Out {
                override fun got(id: Long, upTo: Long) = pipe.got(who, id, upTo)
                override fun bytes(body: ByteArray) { bytes.getOrPut(who) { Collections.synchronizedList(ArrayList()) }.add(body) }
                override fun fileStarted(id: Long, file: File, total: Long) { files[id] = file }
                override fun fileMoved(id: Long, got: Long, total: Long) {}
                override fun fileDone(id: Long, ok: Boolean, total: Long) {}
            })
        }
        val files: MutableMap<Long, File> = ConcurrentHashMap()
        val pipe: NetPipe = NetPipe("test", { to, plain -> wire.put(to to plain); true }, { wire.sumOf { it.second.size.toLong() } }, report = this)
        private val carriers = listOf(
            thread(isDaemon = true) {
                while (true) {
                    val (to, plain) = wire.take()
                    Thread.sleep(plain.size * 1_000L / bytesPerSec)
                    sent += plain.size
                    to.forEach { queues.getValue(it).put(plain) }
                }
            },
        ) + guests.map { who ->
            thread(isDaemon = true) {
                while (true) {
                    val plain = queues.getValue(who).take()
                    slow[who]?.let { Thread.sleep(plain.size * 1_000L / it) }
                    when (val m = NetWire.parse(plain)) {
                        is NetWire.Part -> inboxes.getValue(who).part(m)
                        is NetWire.Message -> waits.add(System.nanoTime() / 1_000_000 - String(m.body).toLong())
                        else -> Unit
                    }
                }
            }
        }
        override fun moved(id: Long, to: Int, got: Long, total: Long) {}
        override fun done(id: Long, to: Int, ok: Boolean) {
            if (ok) done.getOrPut(to) { Collections.synchronizedList(ArrayList()) }.add(id) else failed.add(id)
        }
        fun sayNow(to: List<Int>) = pipe.say(to, NetWire.message((System.nanoTime() / 1_000_000).toString().toByteArray()))
        fun until(ms: Long, ok: () -> Boolean): Boolean {
            val end = System.nanoTime() + ms * 1_000_000
            while (System.nanoTime() < end) { if (ok()) return true; Thread.sleep(10) }
            return ok()
        }
        fun stop() { pipe.close() }
        init { carriers.size }
    }

    @Test
    fun aBigThingArrivesWholeAndIsReported() {
        val line = Line(40_000_000, listOf(1))
        val big = Random(1).nextBytes(3_000_001)
        assertTrue(line.pipe.send(77, NetWire.AS_BYTES, NetSource.Bytes(big), listOf(1)))
        assertTrue(line.until(10_000) { line.done[1]?.contains(77L) == true })
        assertArrayEquals(big, line.bytes[1]!!.single())
        line.stop()
    }

    @Test
    fun aPauseDoesntWaitForAVideoOnASlowConnection() {
        // 600 KB a second (about 5 Mbps up), four 1 MB video pieces waiting — as Watch together sends them.
        val line = Line(600_000, listOf(1))
        (1L..4L).forEach { line.pipe.send(it, NetWire.AS_BYTES, NetSource.Bytes(ByteArray(1 shl 20)), listOf(1)) }
        repeat(20) { Thread.sleep(150); line.sayNow(listOf(1)) }
        assertTrue(line.until(3_000) { line.waits.size == 20 })
        assertTrue("at most about a second, was ${line.waits.max()} ms", line.waits.max() < 1_100)
        // And it isn't slow for being careful: most of what the line can carry was used.
        assertTrue("used ${line.sent} bytes", line.sent > 1_200_000)
        line.stop()
    }

    @Test
    fun oneUploadReachesEveryone() {
        val line = Line(40_000_000, listOf(1, 2, 3))
        val big = Random(2).nextBytes(1_000_000)
        line.pipe.send(5, NetWire.AS_BYTES, NetSource.Bytes(big), listOf(1, 2, 3))
        assertTrue(line.until(10_000) { (1..3).all { line.done[it]?.contains(5L) == true } })
        (1..3).forEach { assertArrayEquals(big, line.bytes[it]!!.single()) }
        assertTrue("sent once, not three times: ${line.sent}", line.sent < 1_100_000)
        line.stop()
    }

    @Test
    fun someoneSlowDoesntHoldUpTheOthers() {
        // Phone 2 takes 60 KB a second; phone 1 is quick.
        val line = Line(40_000_000, listOf(1, 2), slow = mapOf(2 to 60_000))
        val big = Random(3).nextBytes(2_000_000)
        val start = System.nanoTime()
        line.pipe.send(6, NetWire.AS_BYTES, NetSource.Bytes(big), listOf(1, 2))
        assertTrue(line.until(12_000) { line.done[1]?.contains(6L) == true })
        assertTrue("the quick one was done first", line.done[2]?.contains(6L) != true)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 8_000)
        assertArrayEquals(big, line.bytes[1]!!.single())
        line.stop()
    }

    @Test
    fun whatWasOnItsWayCarriesOnAnotherWay() {
        // The Wi-Fi line drops half way: the rest goes over the relay, into the same file.
        val got = ArrayList<Pair<Long, Long>>()
        var file: File? = null
        var whole = false
        var carry: NetPipe? = null
        val first = LinkedBlockingQueue<ByteArray>()
        val report = object : NetPipe.Report {
            override fun moved(id: Long, to: Int, got: Long, total: Long) {}
            override fun done(id: Long, to: Int, ok: Boolean) {}
        }
        lateinit var wifi: NetPipe
        val inbox = NetInbox({ File.createTempFile("net", "in") }, object : NetInbox.Out {
            override fun got(id: Long, upTo: Long) { got.add(id to upTo); (carry ?: wifi).got(1, id, upTo) }
            override fun bytes(body: ByteArray) {}
            override fun fileStarted(id: Long, f: File, total: Long) { assertNull("started once", file); file = f }
            override fun fileMoved(id: Long, got: Long, total: Long) {}
            override fun fileDone(id: Long, ok: Boolean, total: Long) { whole = ok }
        })
        wifi = NetPipe("wifi", { _, plain -> first.put(plain); true }, report = report)
        val big = Random(4).nextBytes(1_500_000)
        wifi.send(8, NetWire.AS_FILE, NetSource.Bytes(big), listOf(1))
        repeat(6) { inbox.part(NetWire.parse(first.poll(2, TimeUnit.SECONDS)!!) as NetWire.Part) }
        val left = wifi.stop().getValue(1)
        assertEquals(1, left.size)
        assertEquals(6L * NetWire.PART, left.single().got)
        val relay = LinkedBlockingQueue<ByteArray>()
        carry = NetPipe("relay", { _, plain -> relay.put(plain); true }, report = report)
        assertTrue(carry.carryOn(left.single(), 1))
        while (!whole) inbox.part(NetWire.parse(relay.poll(2, TimeUnit.SECONDS) ?: break) as NetWire.Part)
        assertTrue(whole)
        assertArrayEquals(big, file!!.readBytes())
        file!!.delete()
        carry.close()
    }

    /** One phone's receiving side, answering [pipe]; [file] and [ok] say how its file went. */
    private inner class Receiver(private val pipe: () -> NetPipe) : NetInbox.Out {
        var file: File? = null
        var ok: Boolean? = null
        val inbox = NetInbox({ File.createTempFile("net", "in") }, this)
        override fun got(id: Long, upTo: Long) = pipe().got(1, id, upTo)
        override fun bytes(body: ByteArray) {}
        override fun fileStarted(id: Long, file: File, total: Long) { this.file = file }
        override fun fileMoved(id: Long, got: Long, total: Long) {}
        override fun fileDone(id: Long, ok: Boolean, total: Long) { this.ok = ok }
        override fun refuse(id: Long) = pipe().refused(1, id)
    }

    private class Reports : NetPipe.Report {
        val ok = Collections.synchronizedList(ArrayList<Long>())
        val bad = Collections.synchronizedList(ArrayList<Long>())
        override fun moved(id: Long, to: Int, got: Long, total: Long) {}
        override fun done(id: Long, to: Int, ok: Boolean) { (if (ok) this.ok else bad).add(id) }
    }

    @Test
    fun aPhoneThatDroppedGetsTheRestOfItsFileWhenItsBack() {
        val wire = LinkedBlockingQueue<ByteArray>()
        val reports = Reports()
        val pipe = NetPipe("relay", { _, plain -> wire.put(plain); true }, report = reports)
        val big = Random(6).nextBytes(1_500_000)
        pipe.send(8, NetWire.AS_FILE, NetSource.Bytes(big), listOf(1))
        val before = Receiver { pipe }
        repeat(7) { before.inbox.part(NetWire.parse(wire.poll(2, TimeUnit.SECONDS)!!) as NetWire.Part) }
        // It drops (what was on its way is lost), comes back as a new connection, and both sides carry on.
        val left = pipe.take(1).single()
        wire.clear()
        assertTrue(before.inbox.hasFiles)
        val after = Receiver { pipe }
        after.inbox.adopt(before.inbox)
        assertFalse("handed over", before.inbox.hasFiles)
        before.inbox.clear() // the old connection is tidied up: the file stays
        assertTrue(pipe.carryOn(left, 1))
        while (after.ok == null) after.inbox.part(NetWire.parse(wire.poll(2, TimeUnit.SECONDS) ?: break) as NetWire.Part)
        assertEquals(true, after.ok)
        assertNull(before.ok)
        assertArrayEquals(big, before.file!!.readBytes())
        assertEquals(listOf(8L), reports.ok.toList())
        before.file!!.delete()
        pipe.close()
    }

    @Test
    fun aFileItNoLongerHasTheBeginningOfStopsInsteadOfWaitingForEver() {
        val wire = LinkedBlockingQueue<ByteArray>()
        val reports = Reports()
        val pipe = NetPipe("relay", { _, plain -> wire.put(plain); true }, report = reports)
        pipe.send(8, NetWire.AS_FILE, NetSource.Bytes(ByteArray(1_500_000)), listOf(1))
        val before = Receiver { pipe }
        repeat(3) { before.inbox.part(NetWire.parse(wire.poll(2, TimeUnit.SECONDS)!!) as NetWire.Part) }
        val left = pipe.take(1).single()
        wire.clear()
        before.inbox.clear() // it gave up waiting
        assertEquals(false, before.ok)
        pipe.carryOn(left, 1)
        val after = Receiver { pipe }
        after.inbox.part(NetWire.parse(wire.poll(2, TimeUnit.SECONDS)!!) as NetWire.Part)
        assertEquals(listOf(8L), reports.bad.toList())
        pipe.close()
    }

    @Test
    fun aPartSentTwiceOrOutOfPlaceDoesNoHarm() {
        var times = 0
        val reports = ArrayList<Long>()
        val inbox = NetInbox({ error("no files here") }, object : NetInbox.Out {
            override fun got(id: Long, upTo: Long) { reports.add(upTo) }
            override fun bytes(body: ByteArray) { times++ }
            override fun fileStarted(id: Long, file: File, total: Long) {}
            override fun fileMoved(id: Long, got: Long, total: Long) {}
            override fun fileDone(id: Long, ok: Boolean, total: Long) {}
        })
        val d = ByteArray(10)
        fun part(at: Long) = NetWire.Part(1, NetWire.AS_BYTES, 20, at, d, 0, 10)
        inbox.part(part(10)) // the middle of something it never saw the start of
        assertEquals(0, reports.size)
        inbox.part(part(0))
        inbox.part(part(0))
        inbox.part(part(10))
        inbox.part(part(10)) // again, after it was all here
        assertEquals(1, times)
        assertEquals(listOf(10L, 10L, 20L, 20L), reports)
        inbox.part(NetWire.Part(2, NetWire.AS_BYTES, 900L * 1024 * 1024, 0, d, 0, 10))
        assertEquals("nothing huge is kept in memory", 4, reports.size)
    }

    @Test
    fun aFileThatCantBeReadIsReportedAndStops() {
        val line = Line(40_000_000, listOf(1))
        var closed = 0
        line.pipe.send(9, NetWire.AS_FILE, object : NetSource {
            override val size = 1_000_000L
            override fun read(at: Long, into: ByteArray, len: Int) = if (at == 0L) len else -1
            override fun close() { closed++ }
        }, listOf(1))
        assertTrue(line.until(3_000) { 9L in line.failed })
        assertTrue(line.until(1_000) { closed == 1 })
        // (The part before it gets there a moment after the sender has already given up.)
        assertTrue(line.until(2_000) { line.files[9L] != null })
        assertNotEquals(true, line.done[1]?.contains(9L))
        line.stop()
    }
}
