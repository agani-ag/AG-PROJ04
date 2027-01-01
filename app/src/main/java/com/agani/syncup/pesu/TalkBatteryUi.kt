package com.agani.syncup.pesu

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** A level older than this isn't shown (the server holds it back too). */
private const val BATTERY_FRESH_MS = 2 * 60 * 60_000L

/** Their battery to show, or null (nothing shared, only the invite, or too old). */
internal fun PesuBatteryDto?.shown(): PesuBatteryDto? =
    this?.takeIf { !it.hint && it.level != null && System.currentTimeMillis() - it.atMs < BATTERY_FRESH_MS }

/** Their last known battery when it's too old to trust: shown greyed, with its age (user, 1 Jan 2027). */
internal fun PesuBatteryDto?.old(): PesuBatteryDto? = this?.takeIf { !it.hint && it.level != null && it.atMs > 0 && it.shown() == null }

/** Green above 30 %, amber from 30 down, red from 15 down. */
internal fun batteryColour(level: Int): Color = when {
    level <= 15 -> Color(0xFFDC2626)
    level <= 30 -> Color(0xFFD97706)
    else -> Color(0xFF16A34A)
}

internal fun batteryAgo(ms: Long): String {
    val min = ((System.currentTimeMillis() - ms) / 60_000).coerceAtLeast(0)
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        min < 24 * 60 -> "${min / 60} h ${min % 60} min ago"
        min < 48 * 60 -> "1 day ago"
        else -> "${min / (24 * 60)} days ago"
    }
}

/**
 * A battery drawn to its level: the outline, filled from the left in green / amber / red, and a bolt while charging.
 * [width] is the whole icon's width (the nub included); it's about half as tall. [off]: no fresh level — all grey and
 * crossed out, filled to the last known one (0 = not known).
 */
@Composable
internal fun BatteryGlyph(level: Int, charging: Boolean, modifier: Modifier = Modifier, width: Dp = 24.dp, off: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val outline = cs.onSurfaceVariant.copy(alpha = if (off) 0.55f else 1f)
    val fill = if (off) outline.copy(alpha = 0.35f) else batteryColour(level)
    val bolt = cs.onSurface
    val edge = cs.surface
    Canvas(modifier.size(width, width * 0.54f)) {
        val u = size.width / 24f
        val stroke = 1.6f * u
        val nub = 2.2f * u
        val bodyW = size.width - nub - stroke
        val bodyH = size.height - stroke
        val left = stroke / 2
        val top = stroke / 2
        drawRoundRect(outline, Offset(left, top), Size(bodyW, bodyH), CornerRadius(3f * u), style = Stroke(stroke))
        drawRoundRect(outline, Offset(left + bodyW + stroke / 2, size.height * 0.32f), Size(nub - stroke / 2, size.height * 0.36f), CornerRadius(1f * u))
        val gap = 1.3f * u
        val inL = left + stroke / 2 + gap
        val inT = top + stroke / 2 + gap
        val inW = bodyW - stroke - 2 * gap
        val inH = bodyH - stroke - 2 * gap
        val w = inW * level.coerceIn(0, 100) / 100f
        if (w > 0f) drawRoundRect(fill, Offset(inL, inT), Size(w.coerceAtLeast(1.5f * u), inH), CornerRadius(1.5f * u))
        if (off) {
            val from = Offset(left + bodyW * 0.16f, size.height * 0.98f)
            val to = Offset(left + bodyW * 0.84f, size.height * 0.02f)
            drawLine(edge, from, to, 4.2f * u, StrokeCap.Round)
            drawLine(cs.onSurfaceVariant, from, to, 1.6f * u, StrokeCap.Round)
        } else if (charging) {
            val cx = left + bodyW / 2
            val cy = top + bodyH / 2
            val h = bodyH * 0.95f
            val b = h * 0.62f
            val path = Path().apply {
                moveTo(cx + b * 0.18f, cy - h / 2)
                lineTo(cx - b * 0.42f, cy + h * 0.06f)
                lineTo(cx - b * 0.02f, cy + h * 0.06f)
                lineTo(cx - b * 0.18f, cy + h / 2)
                lineTo(cx + b * 0.42f, cy - h * 0.06f)
                lineTo(cx + b * 0.02f, cy - h * 0.06f)
                close()
            }
            drawPath(path, edge, style = Stroke(1.6f * u, join = StrokeJoin.Round))
            drawPath(path, bolt)
        }
    }
}

/** The person's info page (tap the name in a chat's header): who they are, when they were last on Talk, their battery
 * (always a card: with no fresh level it's greyed and says so — user, 1 Jan 2027). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PersonInfoSheet(peer: PesuPersonDto, battery: PesuBatteryDto?, status: String?, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(peer, 80)
            Text(peer.label, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
            if (peer.name.isNotBlank()) Text(peer.syncId, fontSize = 14.sp, color = cs.onSurfaceVariant)
            status?.let { Text(it, fontSize = 14.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp)) }
            Spacer(Modifier.height(18.dp))
            val b = battery.shown()
            val old = battery.old()
            val level = (b ?: old)?.level
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BatteryGlyph(level ?: 0, b?.charging == true, width = 38.dp, off = b == null)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (level != null) "$level%" else "No battery status", fontSize = if (level != null) 26.sp else 17.sp, fontWeight = FontWeight.SemiBold,
                            color = if (b != null) batteryColour(b.level ?: 0) else cs.onSurfaceVariant)
                        Text(when {
                            b != null -> (if (b.charging) "Charging" else "Not charging") + " · updated " + batteryAgo(b.atMs)
                            old != null -> "Old battery status · last updated " + batteryAgo(old.atMs)
                            else -> "${peer.label}'s phone hasn't sent one lately."
                        }, fontSize = 13.sp, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp),
        verticalArrangement = Arrangement.Top) { content() }
}
