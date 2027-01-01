package com.agani.syncup.forest

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.floor

/**
 * The parts of the forest that stand still (hills, meadow, grass, rainbow), drawn once into a picture on the
 * graphics chip and shown again on every frame. Drawn afresh 30 times a second, their shapes alone took an
 * older phone (OnePlus 5) 22 ms a frame. Only what moves is drawn per frame now.
 */
internal class SceneStill(val land: GraphicsLayer, val front: GraphicsLayer) {
    private val drawnFor = HashMap<GraphicsLayer, List<Any?>>()
    private var w = 0
    private var h = 0
    private var offX = 0f
    private var offY = 0f
    private var s = 1f

    /** The canvas this frame: [w] × [h] pixels, the design placed on it by [fit]. */
    fun frame(w: Int, h: Int, fit: SceneFit) {
        this.w = w
        this.h = h
        offX = fit.offX
        offY = fit.offY
        s = fit.s
    }

    /**
     * Shows [layer], which holds the design from y = [from] down. [draw] (in design units) runs only when
     * something in [key], or the canvas, changed.
     */
    fun DrawScope.drawStill(layer: GraphicsLayer, from: Float, vararg key: Any?, draw: DrawScope.() -> Unit) {
        val y0 = floor(offY + from * s).toInt().coerceAtLeast(0)
        if (w <= 0 || h <= y0) return
        val want = listOf(w, h, offX, offY, s, y0, *key)
        if (drawnFor[layer] != want) {
            val dx = offX
            val dy = offY - y0
            val k = s
            layer.compositingStrategy = CompositingStrategy.Offscreen
            layer.topLeft = IntOffset(0, y0)
            layer.record(IntSize(w, h - y0)) {
                withTransform({
                    translate(dx, dy)
                    scale(k, k, Offset.Zero)
                }) { draw() }
            }
            drawnFor[layer] = want
        }
        // Back from design units to pixels: the picture is exactly the screen's size.
        withTransform({
            scale(1f / s, 1f / s, Offset.Zero)
            translate(-offX, -offY)
        }) { drawLayer(layer) }
    }
}
