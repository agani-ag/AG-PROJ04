package com.agani.syncup.calls

import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The live background of a call screen (user, 1 Jan 2027): one look for Talk, another for SyncUp Support, so it's clear
 * at a glance who's calling. Talk in the browser draws the same two pictures (AG-PROJ01 static/talk/callsky.js) — keep
 * them alike.
 *
 * - Talk: an evening sky — violet, pink and a little sunset, silk threads that move like a voice, drifting sparks.
 * - SyncUp Support: a calm blue — a quiet net of lights with messages running along it, and slow rings around the picture.
 *
 * Drawn 30 times a second at most, in one go without layers of its own, so older phones keep up — and half as often on a
 * phone that doesn't; a still picture with the battery saver on or animations switched off. [center]: the middle of the picture of who it is, in pixels.
 */
@Composable
internal fun CallSky(support: Boolean, lively: Boolean, center: () -> Offset?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var t by remember { mutableFloatStateOf(20f) }
    var energy by remember { mutableFloatStateOf(1f) }
    val want by rememberUpdatedState(if (lively) 1.25f else 0.8f)
    LaunchedEffect(Unit) {
        val still = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
            context.getSystemService(PowerManager::class.java).isPowerSaveMode
        if (still) return@LaunchedEffect
        var last = withFrameNanos { it }
        var every = 31f
        var late = 0
        var n = 0
        while (true) withFrameNanos { now ->
            val ms = (now - last) / 1_000_000f
            if (ms < every) return@withFrameNanos
            last = now
            // The first pictures are always slow (the screen is being built); after that, a third of them late: too much for this phone.
            if (every < 60f && ++n > 30) {
                if (ms > 55f) late++
                if (n == 120) { if (late > 30) every = 62f; n = 30; late = 0 }
            }
            val by = min(0.1f, ms / 1000f)
            energy += (want - energy) * min(1f, by * 1.5f)
            t += by * (0.55f + 0.45f * energy)
        }
    }
    val look = if (support) SUPPORT else TALK
    Spacer(modifier.drawWithCache {
        val base = Brush.verticalGradient(look.base)
        val big = size.maxDimension
        // The clouds of colour: made once, then only moved and stretched.
        val clouds = look.clouds.map { c ->
            val r = big * c.size
            c to Brush.radialGradient(0f to c.color.copy(alpha = c.a), 0.35f to c.color.copy(alpha = c.a * 0.55f), 0.7f to c.color.copy(alpha = c.a * 0.14f),
                1f to c.color.copy(alpha = 0f), center = Offset.Zero, radius = r)
        }
        val silk = Brush.horizontalGradient(0f to Color(0x00A78BFA), 0.25f to Color(0x8CC4B5FD), 0.6f to Color(0x99F472B6), 1f to Color(0x00FB923C))
        val path = Path()
        onDrawBehind {
            drawRect(base)
            clouds.forEach { (c, brush) ->
                val s = 1f + 0.06f * sin(t * 0.31f + c.x * 9)
                withTransform({
                    translate(size.width * (c.x + c.ax * sin(t * c.fx * TAU * 0.5f + c.y * 7)), size.height * (c.y + c.ay * cos(t * c.fy * TAU * 0.5f + c.x * 5)))
                    scale(s, s, Offset.Zero)
                }) { drawCircle(brush, big * c.size, Offset.Zero) }
            }
            if (support) net(t, energy, center()) else silk(t, energy, silk, path)
        }
    })
}

private class Cloud(val color: Color, val a: Float, val size: Float, val x: Float, val y: Float, val ax: Float, val ay: Float, val fx: Float, val fy: Float)
private class Look(val base: List<Color>, val clouds: List<Cloud>)

private val TALK = Look(listOf(Color(0xFF2B1A63), Color(0xFF1B1145), Color(0xFF0E0826)), listOf(
    Cloud(Color(0xFF8B5CF6), 0.62f, 0.62f, 0.12f, 0.12f, 0.12f, 0.05f, 0.17f, 0.13f),
    Cloud(Color(0xFFEC4899), 0.46f, 0.52f, 0.96f, 0.34f, 0.11f, 0.09f, 0.13f, 0.19f),
    Cloud(Color(0xFF4F46E5), 0.60f, 0.66f, 0.06f, 0.84f, 0.12f, 0.07f, 0.11f, 0.16f),
    Cloud(Color(0xFFFB923C), 0.30f, 0.44f, 0.88f, 0.96f, 0.14f, 0.06f, 0.16f, 0.12f),
))
private val SUPPORT = Look(listOf(Color(0xFF0D2A66), Color(0xFF0A1A42), Color(0xFF060D24)), listOf(
    Cloud(Color(0xFF3B82F6), 0.55f, 0.62f, 0.90f, 0.08f, 0.10f, 0.06f, 0.13f, 0.11f),
    Cloud(Color(0xFF2563EB), 0.50f, 0.56f, 0.02f, 0.46f, 0.10f, 0.09f, 0.11f, 0.15f),
    Cloud(Color(0xFF4338CA), 0.52f, 0.66f, 0.78f, 1.00f, 0.12f, 0.06f, 0.14f, 0.12f),
))

private const val TAU = (PI * 2).toFloat()
private fun frac(v: Float) = v - floor(v)

private fun DrawScope.dot(x: Float, y: Float, r: Float, c: Color, a: Float) {
    if (a <= 0.01f) return
    val at = Offset(x, y)
    drawCircle(c, r * 4.6f, at, a * 0.07f)
    drawCircle(c, r * 2.6f, at, a * 0.13f)
    drawCircle(c, r, at, a.coerceAtMost(1f))
}

/** Talk: threads of silk that move like a voice, and drifting sparks. */
private fun DrawScope.silk(t: Float, energy: Float, brush: Brush, path: Path) {
    val n = 11
    val w = size.width
    val h = size.height
    val mid = h * 0.635f
    val tall = min(h * 0.075f, 74.dp.toPx()) * energy
    for (i in 0 until n) {
        val k = i / (n - 1f)
        path.rewind()
        for (j in 0..48) {
            val x = j / 48f
            val hold = sin(PI.toFloat() * x).coerceAtLeast(0f).pow(0.9f)
            val y = mid + hold * tall * ((k - 0.5f) * 0.5f + sin(x * 7.4f + t * 0.9f + k * 1.5f) * 0.62f + sin(x * 12.6f - t * 1.25f + k * 2.4f) * 0.3f)
            if (j == 0) path.moveTo(0f, y) else path.lineTo(x * w, y)
        }
        drawPath(path, brush, 0.25f + 0.55f * sin(PI.toFloat() * k), Stroke((if (i == n / 2) 1.8f else 1.1f).dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    for (i in 0 until 18) {
        val a = frac(i * 0.618034f + 0.13f)
        val b = frac(i * 0.754878f + 0.41f)
        val y = frac(b - t * (0.008f + 0.012f * frac(i * 0.37f)))
        val x = a + 0.025f * sin(t * 0.4f + i)
        val shine = 0.5f + 0.5f * sin(t * (0.7f + a) + i * 2.1f)
        dot(x * w, y * h, (1f + 1.6f * b).dp.toPx(), if (i % 3 != 0) Color(0xFFDDD6FE) else Color(0xFFFBCFE8), (0.25f + 0.75f * shine * shine) * sin(PI.toFloat() * y) * 0.8f)
    }
}

private const val NODES = 24
private val atX = FloatArray(NODES)
private val atY = FloatArray(NODES)

/** SyncUp Support: slow rings from the picture, and a net of lights with messages on their way. */
private fun DrawScope.net(t: Float, energy: Float, center: Offset?) {
    val w = size.width
    val h = size.height
    val cx = center?.x ?: (w / 2)
    val cy = center?.y ?: (h * 0.3f)
    // Behind the picture and the name the lights are faint, so the words stay easy to read.
    fun clear(x: Float, y: Float) = 0.18f + 0.82f * ((hypot(x - cx, (y - cy - 60.dp.toPx()) * 0.8f) - 90.dp.toPx()) / 130.dp.toPx()).coerceIn(0f, 1f)
    for (i in 0 until 4) {
        val k = frac(t / 14f + i / 4f)
        drawCircle(Color(0xFF93C5FD), 60.dp.toPx() + k * max(w, h) * 0.62f, Offset(cx, cy), 0.20f * energy * (1 - k).pow(1.6f), Stroke(1.3.dp.toPx()))
    }
    for (i in 0 until NODES) {
        atX[i] = w * (frac(i * 0.754878f + 0.2f) + 0.05f * sin(t * 0.23f + i * 1.9f))
        atY[i] = h * ((i + 0.5f) / NODES + 0.035f * cos(t * 0.19f + i * 2.7f))
    }
    val near = sqrt(w * h / NODES) * 1.25f
    val thin = 1.dp.toPx()
    for (i in 0 until NODES) for (j in i + 1 until NODES) {
        val dx = atX[i] - atX[j]
        val dy = atY[i] - atY[j]
        val l = hypot(dx, dy)
        if (l >= near) continue
        val a = (1 - l / near) * clear((atX[i] + atX[j]) / 2, (atY[i] + atY[j]) / 2)
        drawLine(Color(0xFF93C5FD), Offset(atX[i], atY[i]), Offset(atX[j], atY[j]), thin, alpha = a * 0.34f)
        // A message on its way, on some of the lines.
        if ((i * 7 + j * 3) % 5 == 0) {
            val k = frac(t * 0.16f + i * 0.37f)
            dot(atX[i] - dx * k, atY[i] - dy * k, 1.5.dp.toPx(), Color(0xFFDBEAFE), sin(PI.toFloat() * k) * min(1f, a * 2.2f) * 0.9f)
        }
    }
    for (i in 0 until NODES) dot(atX[i], atY[i], (1.5f + frac(i * 0.37f) * 1.3f).dp.toPx(), Color(0xFFBFDBFE), (0.42f + 0.3f * sin(t * 0.8f + i * 1.7f)) * clear(atX[i], atY[i]))
}
