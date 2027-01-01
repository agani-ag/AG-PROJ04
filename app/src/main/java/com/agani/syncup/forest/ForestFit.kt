package com.agani.syncup.forest

import kotlin.math.max
import kotlin.math.min

/**
 * How the 360 × 734 design sits on a screen of [w] × [h] pixels.
 *
 * Tall phones: it fills the width and the sky reaches higher, as designed. Shorter ones (16:9, like a OnePlus 5) used
 * to lose the top of the sky, and the sun and moon with it: now the whole scene is drawn a little smaller, in the
 * middle, and the land and sky are widened to the edges — by [MAX_WIDEN] at most (a landscape screen still cuts the top).
 */
internal class SceneFit(w: Float, h: Float) {
    /** Pixels per design unit. */
    val s: Float = if (w <= 0f || h <= 0f) 0f else min(w / ForestRules.W, max(h / ForestRules.H, w / (ForestRules.W * MAX_WIDEN)))

    /** Where the design's (0, 0) lands, in pixels. */
    val offX: Float = (w - ForestRules.W * s) / 2
    val offY: Float = h - ForestRules.H * s

    /** How much wider than the design the screen is (1 = just as wide). */
    val widen: Float = if (s > 0f) max(1f, w / (ForestRules.W * s)) else 1f

    private companion object {
        const val MAX_WIDEN = 1.25f
    }
}

/**
 * Where something in the sky at design height [y] goes when the page's top bar and chips reach down to [clear]: the sky
 * between its top and the hills is pressed together below them. Things below the hills' line stay where they are.
 */
internal fun skyBelow(y: Float, clear: Float): Float {
    val c = clear.coerceIn(SKY_TOP, SKY_LOWEST)
    return if (y >= SKY_FOOT) y else SKY_FOOT - (SKY_FOOT - y) * (SKY_FOOT - c) / (SKY_FOOT - SKY_TOP)
}

/** The highest anything stands in the designed sky (a cloud's top), and where the sky meets the hills. */
private const val SKY_TOP = 40f
private const val SKY_FOOT = 250f

/** The sky is never pressed further down than this (a tall banner, a landscape screen). */
private const val SKY_LOWEST = 150f
