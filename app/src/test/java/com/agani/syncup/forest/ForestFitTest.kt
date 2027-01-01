package com.agani.syncup.forest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The forest on screens of different shapes: the whole sky fits, and the sun and moon stay below the top bar. */
class ForestFitTest {
    private fun clear(barPx: Int, f: SceneFit) = (barPx - f.offY) / f.s + 3f

    @Test
    fun `a tall phone is as designed`() {
        val f = SceneFit(1080f, 2400f)
        assertEquals(3f, f.s, .001f)
        assertEquals(0f, f.offX, .01f)
        assertEquals(1f, f.widen, .001f)
        // Its bar (285 px) ends above everything in the sky: nothing moves.
        for (y in listOf(60f, 80f, 104f, 150f, 250f)) assertEquals(y, skyBelow(y, clear(285, f)), .01f)
    }

    @Test
    fun `a 16 by 9 phone shows the whole scene, edge to edge`() {
        val f = SceneFit(1080f, 1920f)
        assertEquals(0f, f.offY, .5f)
        assertEquals(1080f, ForestRules.W * f.s * f.widen, .5f)
        assertEquals((1080f - ForestRules.W * f.s) / 2, f.offX, .01f)
    }

    @Test
    fun `the noon sun and the moon are clear of the bar and above the hills on a 16 by 9 phone`() {
        val f = SceneFit(1080f, 1920f)
        val c = clear(285, f)
        for ((y, r) in listOf(80f to 21f, 104f to 20f)) {
            val at = skyBelow(y, c)
            assertTrue("top at ${at - r}, bar at $c", at - r >= c - 3f)
            assertTrue("foot at ${at + r}", at + r < 202f)
        }
    }

    @Test
    fun `the sky keeps its order and the horizon does not move`() {
        val c = 112f
        val ys = listOf(40f, 60f, 92f, 150f, 200f, 249f, 250f, 300f)
        assertEquals(ys.map { skyBelow(it, c) }.sorted(), ys.map { skyBelow(it, c) })
        assertEquals(250f, skyBelow(250f, c), .01f)
        assertEquals(300f, skyBelow(300f, c), .01f)
    }

    @Test
    fun `a landscape screen is widened by a quarter at most`() {
        val f = SceneFit(1920f, 1080f)
        assertEquals(1.25f, f.widen, .001f)
        assertTrue(f.offY < 0f)
        assertEquals(0f, SceneFit(0f, 0f).s, 0f)
    }
}
