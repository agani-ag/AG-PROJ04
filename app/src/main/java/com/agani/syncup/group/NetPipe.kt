package com.agani.syncup.group

import java.io.File
import java.io.RandomAccessFile
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/** Something big to send: a piece of a song in memory, or a whole file. */
internal interface NetSource {
    val size: Long
    /** Up to [len] bytes from [at] into [into]; how many (≤ 0: it can't be read any more). Any thread. */
    fun read(at: Long, into: ByteArray, len: Int): Int
    fun close() {}

    class Bytes(private val data: ByteArray) : NetSource {
        override val size get() = data.size.toLong()
        override fun read(at: Long, into: ByteArray, len: Int): Int {
            System.arraycopy(data, at.toInt(), into, 0, len)
            return len
        }
    }
}

/**
 * One way out to other phones — the relay (to several at once), or a straight line on the same Wi-Fi — shared by small
 * messages and big things (user, 1 Jan 2027: a group over the internet).
 *
 * Small messages (play, pause, a voice) always go first. Big things go in parts, and only as much is on its way as the
 * other phone took in the last half second or so: on a slow connection a video being sent never holds up a pause or
 * someone's voice. Each part goes out once for everyone it's for; someone slow carries on alone, so they don't hold up
 * the rest. Plain Kotlin, tested on the PC.
 */
internal class NetPipe(
    name: String,
    /** Seal and send one message to these phones; false when this way is closed. Only called from this pipe's thread. */
    private val write: (to: List<Int>, plain: ByteArray) -> Boolean,
    /** Bytes handed over but not gone out yet. */
    private val backlog: () -> Long = { 0 },
    /** At most this many bytes a second (the relay cuts off a flood). */
    private val maxRate: Long = Long.MAX_VALUE,
    private val report: Report,
) {
    /** How a big thing is doing, per phone (any thread). */
    interface Report {
        fun moved(id: Long, to: Int, got: Long, total: Long)
        fun done(id: Long, to: Int, ok: Boolean)
    }

    /** A big thing that hadn't fully arrived: carry it on another way. */
    class Left(val id: Long, val kind: Byte, internal val shared: Shared, val got: Long) {
        /** Not carried on after all. */
        fun forget() = shared.release()
    }

    internal class Shared(val source: NetSource) {
        private var users = 0
        @Synchronized fun use() { users++ }
        @Synchronized fun release() { if (--users == 0) runCatching { source.close() } }
    }

    private class Job(val id: Long, val kind: Byte, val shared: Shared, var at: Long) {
        /** Who it's for → how much they have. */
        val got = HashMap<Int, Long>()
        /** Since when someone's full window holds it up (0 = it isn't). */
        var heldSince = 0L
        val size get() = shared.source.size
    }

    /** Bytes reported back in the last second. */
    private class Meter {
        private val seen = ArrayDeque<LongArray>()
        private var sum = 0L
        fun add(now: Long, bytes: Long) {
            seen.addLast(longArrayOf(now, bytes))
            sum += bytes
        }
        fun rate(now: Long): Long {
            while (seen.isNotEmpty() && now - seen.first()[0] > 1_000) sum -= seen.removeFirst()[1]
            return sum
        }
    }

    private val lock = ReentrantLock()
    private val wake = lock.newCondition()
    private val small = ArrayDeque<Pair<List<Int>, ByteArray>>()
    private val jobs = ArrayList<Job>()
    private val meters = HashMap<Int, Meter>()
    private val total = Meter()
    private val sent = Meter()
    private var turn = 0
    @Volatile private var stopped = false
    private val worker = thread(name = "group-$name", isDaemon = true) { run() }

    private fun now() = System.nanoTime() / 1_000_000

    /** A small message: it goes before anything big. */
    fun say(to: List<Int>, plain: ByteArray): Boolean {
        if (stopped || to.isEmpty()) return false
        lock.withLock {
            small.addLast(to to plain)
            wake.signal()
        }
        return true
    }

    /** Something big for [to]; [report] says how it goes for each of them. */
    fun send(id: Long, kind: Byte, source: NetSource, to: List<Int>): Boolean = add(id, kind, Shared(source), to.associateWith { 0L })

    /** Carry on here with what another way left unfinished for [to]. */
    fun carryOn(left: Left, to: Int): Boolean = add(left.id, left.kind, left.shared, mapOf(to to left.got), used = true)

    private fun add(id: Long, kind: Byte, shared: Shared, to: Map<Int, Long>, used: Boolean = false): Boolean {
        if (!used) shared.use()
        if (stopped || to.isEmpty() || shared.source.size <= 0) {
            shared.release()
            return false
        }
        lock.withLock {
            jobs.add(Job(id, kind, shared, to.values.min()).apply { got.putAll(to) })
            wake.signal()
        }
        return true
    }

    /** [from] has thing [id] up to [upTo]. */
    fun got(from: Int, id: Long, upTo: Long) {
        var finished = false
        var size = 0L
        lock.withLock {
            val job = jobs.firstOrNull { it.id == id && it.got.containsKey(from) } ?: return
            val had = job.got.getValue(from)
            val has = upTo.coerceAtMost(job.at)
            if (has <= had) return
            size = job.size
            val now = now()
            meters.getOrPut(from) { Meter() }.add(now, has - had)
            val first = job.got.values.max()
            if (has > first) total.add(now, has - first)
            job.got[from] = has
            job.heldSince = 0
            if (has >= size) {
                finished = true
                leave(job, from)
            }
            wake.signal()
        }
        if (finished) report.done(id, from, true) else report.moved(id, from, upTo, size)
    }

    /** Stop sending thing [id] to [to] (they forget what they have of it). */
    fun cancel(id: Long, to: Int) {
        lock.withLock {
            val job = jobs.firstOrNull { it.id == id && it.got.containsKey(to) } ?: return
            leave(job, to)
            small.addLast(listOf(to) to NetWire.cancel(id))
            wake.signal()
        }
    }

    /** [from] can't take thing [id] (no room left there, or it no longer has the beginning): it stops. */
    fun refused(from: Int, id: Long) {
        lock.withLock {
            val job = jobs.firstOrNull { it.id == id && it.got.containsKey(from) } ?: return
            leave(job, from)
            wake.signal()
        }
        report.done(id, from, false)
    }

    /** [to] is gone from this way: what it was still getting. */
    fun take(to: Int): List<Left> = lock.withLock {
        meters.remove(to)
        val theirs = jobs.filter { it.got.containsKey(to) }
        theirs.map { job ->
            Left(job.id, job.kind, job.shared.also { it.use() }, job.got.getValue(to)).also { leave(job, to) }
        }
    }

    /** This way is closed: everything unfinished, by phone. */
    fun stop(): Map<Int, List<Left>> = lock.withLock {
        stopped = true
        wake.signal()
        small.clear()
        jobs.flatMap { it.got.keys }.distinct().associateWith { take(it) }
    }

    /** This way is closed, and nothing carries on. */
    fun close() = stop().values.forEach { left -> left.forEach { it.forget() } }

    private fun leave(job: Job, who: Int) {
        job.got.remove(who)
        if (job.got.isEmpty()) {
            jobs.remove(job)
            job.shared.release()
        }
    }

    /** How much may be on its way at once: about half a second's worth, so nothing small waits longer than that. */
    private fun window(rate: Long): Long = (START + rate / 2).coerceAtMost(MOST)

    /** The next part to send, by turns; null when everything waits. Inside the lock. */
    private fun pick(now: Long): Job? {
        if (jobs.isEmpty() || backlog() > START || sent.rate(now) > maxRate) return null
        val onWay = HashMap<Int, Long>()
        var all = 0L
        for (j in jobs) {
            j.got.forEach { (who, has) -> onWay[who] = (onWay[who] ?: 0L) + j.at - has }
            all += j.at - j.got.values.max()
        }
        if (all >= window(total.rate(now))) return null
        for (i in jobs.indices) {
            val job = jobs[(turn + i) % jobs.size]
            if (job.at >= job.size) continue
            val full = job.got.keys.filter { (onWay[it] ?: 0L) >= window(meters[it]?.rate(now) ?: 0L) }
            if (full.isEmpty()) {
                turn = (turn + i + 1) % jobs.size
                return job
            }
            // Someone slow holds up the others: they carry on alone with this one.
            if (full.size < job.got.size) {
                if (job.heldSince == 0L) job.heldSince = now
                else if (now - job.heldSince > HELD_MS) {
                    job.heldSince = 0
                    val alone = Job(job.id, job.kind, job.shared.also { it.use() }, job.at)
                    full.forEach { alone.got[it] = job.got.remove(it)!! }
                    jobs.add(alone)
                    return pick(now)
                }
            }
        }
        return null
    }

    private fun run() {
        val buf = ByteArray(NetWire.PART)
        while (!stopped) {
            var message: Pair<List<Int>, ByteArray>? = null
            var job: Job? = null
            var at = 0L
            var len = 0
            var to = emptyList<Int>()
            lock.withLock {
                message = small.pollFirst()
                if (message == null) {
                    val now = now()
                    job = pick(now)
                    job?.let {
                        at = it.at
                        len = minOf(NetWire.PART.toLong(), it.size - at).toInt()
                        it.at += len
                        to = it.got.keys.toList()
                        sent.add(now, len.toLong())
                        it.shared.use() // not closed while it's read
                    }
                    if (job == null) wake.await(if (jobs.isEmpty()) 1_000 else 20, TimeUnit.MILLISECONDS)
                }
            }
            if (stopped) {
                job?.shared?.release()
                return
            }
            message?.let { (who, plain) -> write(who, plain) }
            val j = job ?: continue
            val n = runCatching { j.shared.source.read(at, buf, len) }.getOrDefault(-1)
            j.shared.release()
            if (n == len) {
                write(to, NetWire.part(j.id, j.kind, j.size, at, buf, n))
            } else {
                // It can't be read any more (the file went away).
                val who = lock.withLock { jobs.filter { it.id == j.id }.flatMap { x -> x.got.keys.toList() } }
                who.forEach {
                    cancel(j.id, it)
                    report.done(j.id, it, false)
                }
            }
        }
    }

    private companion object {
        /** On its way at once to begin with, and the least there ever is. */
        const val START = 128L * 1024
        const val MOST = 4L * 1024 * 1024
        /** Someone slow may hold up the others this long. */
        const val HELD_MS = 1_000L
    }
}

/** What's coming in from one phone: parts put back together, each reported back. Safe from any thread. */
internal class NetInbox(private val newFile: () -> File, private val out: Out) {
    interface Out {
        /** Tell the sender how much is here. */
        fun got(id: Long, upTo: Long)
        fun bytes(body: ByteArray)
        fun fileStarted(id: Long, file: File, total: Long)
        fun fileMoved(id: Long, got: Long, total: Long)
        /** All of it is here — or it stopped (then the file is deleted). */
        fun fileDone(id: Long, ok: Boolean, total: Long)
        /** Tell the sender this one can't be taken. */
        fun refuse(id: Long) {}
    }

    private class Coming(val kind: Byte, val total: Long, val bytes: ByteArray?, val file: File?, val raf: RandomAccessFile?) {
        var here = 0L
    }

    private val coming = HashMap<Long, Coming>()
    /** Lately finished (id → its size): a part sent twice, when the way changed, isn't taken as new. */
    private val finished = object : LinkedHashMap<Long, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Long>) = size > 200
    }

    @Synchronized
    fun part(p: NetWire.Part) {
        finished[p.id]?.let { return out.got(p.id, it) }
        val c = coming[p.id] ?: start(p) ?: return out.refuse(p.id)
        if (c.total != p.total || p.at > c.here) return // not what it said, or a gap: the sender starts again
        val ok = runCatching {
            if (c.bytes != null) System.arraycopy(p.data, p.start, c.bytes, p.at.toInt(), p.len)
            else c.raf!!.run { seek(p.at); write(p.data, p.start, p.len) }
        }.isSuccess
        if (!ok) { // no room left on this phone
            stop(p.id)
            return out.refuse(p.id)
        }
        c.here = maxOf(c.here, p.at + p.len)
        out.got(p.id, c.here)
        if (c.here < c.total) {
            if (c.file != null) out.fileMoved(p.id, c.here, c.total)
            return
        }
        coming.remove(p.id)
        finished[p.id] = c.total
        runCatching { c.raf?.close() }
        if (c.bytes != null) out.bytes(c.bytes) else out.fileDone(p.id, true, c.total)
    }

    private fun start(p: NetWire.Part): Coming? {
        if (p.at != 0L) return null
        val c = when (p.kind) {
            NetWire.AS_BYTES -> if (p.total > MAX_BYTES) return null else Coming(p.kind, p.total, ByteArray(p.total.toInt()), null, null)
            NetWire.AS_FILE -> {
                val f = newFile()
                val raf = runCatching { f.parentFile?.mkdirs(); RandomAccessFile(f, "rw") }.getOrNull() ?: return null
                Coming(p.kind, p.total, null, f, raf)
            }
            else -> return null
        }
        coming[p.id] = c
        c.file?.let { out.fileStarted(p.id, it, p.total) }
        return c
    }

    @Synchronized
    fun stop(id: Long) {
        val c = coming.remove(id) ?: return
        runCatching { c.raf?.close() }
        if (c.file != null) {
            c.file.delete()
            out.fileDone(id, false, c.total)
        }
    }

    /** A file is half here. */
    val hasFiles: Boolean @Synchronized get() = coming.values.any { it.file != null }

    /** That phone is back after a drop: its half-arrived files carry on here. */
    @Synchronized
    fun adopt(before: NetInbox) {
        val (files, done) = before.handOver()
        coming.putAll(files)
        finished.putAll(done)
    }

    @Synchronized
    private fun handOver(): Pair<Map<Long, Coming>, Map<Long, Long>> {
        val files = coming.filterValues { it.file != null }
        coming.clear()
        return files to HashMap(finished)
    }

    /** That phone is gone: what was half here goes. */
    @Synchronized
    fun clear() = coming.keys.toList().forEach { stop(it) }

    private companion object {
        /** A video piece is 1 MB; nothing that's kept in memory is anywhere near this. */
        const val MAX_BYTES = 4L * 1024 * 1024
    }
}
