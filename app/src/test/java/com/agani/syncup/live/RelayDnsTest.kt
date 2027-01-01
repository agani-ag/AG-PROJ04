package com.agani.syncup.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket

class RelayDnsTest {
    private val here = InetAddress.getByName("127.0.0.1")
    private val dead = InetAddress.getByName("192.0.2.1")  // reserved for examples: never answers

    @Test fun `the address that answers goes first, without waiting for the dead one`() {
        ServerSocket(0, 5, here).use { s ->
            val t = System.nanoTime()
            assertEquals(listOf(here, dead), RelayDns.order(listOf(dead, here), s.localPort, 3_000))
            assertTrue((System.nanoTime() - t) / 1_000_000 < 1_500)
        }
    }

    @Test fun `nobody answers - the order stays, and it doesn't wait for ever`() {
        val t = System.nanoTime()
        val two = listOf(dead, InetAddress.getByName("192.0.2.2"))
        assertEquals(two, RelayDns.order(two, 443, 600))
        assertTrue((System.nanoTime() - t) / 1_000_000 < 2_500)
    }

    @Test fun `a refused one is skipped`() {
        val other = InetAddress.getByName("127.0.0.2")
        ServerSocket(0, 5, here).use { s -> assertEquals(here, RelayDns.order(listOf(other, here), s.localPort, 3_000).first()) }
    }

    @Test fun `a single address needs no race`() = assertEquals(listOf(dead), RelayDns.order(listOf(dead), 443, 3_000))
}
