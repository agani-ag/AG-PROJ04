package com.agani.syncup.live

import okhttp3.Dns
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel

/**
 * The relay has several addresses, and on some lines one of them is dead: on the user's (1 Jan 2027) 172.67.169.29 took
 * 10 seconds to fail while 104.21.27.105 answered in 0.1. OkHttp tries them one after the other, so every second
 * connection hung and calls ended with "No connection". Here all of them are tried at the same moment, and the first to
 * answer goes to the front; the others stay behind it.
 */
internal object RelayDns : Dns {
    private const val WAIT_MS = 4_000L

    override fun lookup(hostname: String): List<InetAddress> = order(Dns.SYSTEM.lookup(hostname))

    fun order(all: List<InetAddress>, port: Int = 443, waitMs: Long = WAIT_MS): List<InetAddress> {
        if (all.size < 2) return all
        val first = runCatching { race(all, port, waitMs) }.getOrNull() ?: return all
        return listOf(first) + all.filter { it != first }
    }

    /** The first address that takes a connection; null when none did in [waitMs]. */
    private fun race(all: List<InetAddress>, port: Int, waitMs: Long): InetAddress? {
        val channels = ArrayList<SocketChannel>()
        val selector = Selector.open()
        try {
            var left = 0
            for (a in all) runCatching {  // no way there at all (no IPv6 here) throws at once: that one is out
                val c = SocketChannel.open().also { channels += it }
                c.configureBlocking(false)
                if (c.connect(InetSocketAddress(a, port))) return a
                c.register(selector, SelectionKey.OP_CONNECT, a)
                left++
            }
            val end = System.nanoTime() + waitMs * 1_000_000
            while (left > 0) {
                val ms = (end - System.nanoTime()) / 1_000_000
                if (ms <= 0) return null
                selector.select(ms)
                for (k in selector.selectedKeys()) {
                    if (runCatching { (k.channel() as SocketChannel).finishConnect() }.getOrDefault(false)) return k.attachment() as InetAddress
                    k.cancel()
                    left--
                }
                selector.selectedKeys().clear()
            }
            return null
        } finally {
            channels.forEach { runCatching { it.close() } }
            runCatching { selector.close() }
        }
    }
}
