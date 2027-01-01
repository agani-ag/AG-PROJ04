package com.agani.syncup.pesu

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Gif
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Sending a battery in a chat (user, 1 Jan 2027): mine ("🔋 Battery 76% · Charging"), or theirs, as they share it with me
 * ("🔋 Your battery 9%" — "please charge it"). It goes as an ordinary message with its words under it, so older apps
 * still read it; this app and Talk in the browser show it as a card. It's the level at that moment, once.
 */
object BatteryMessage {
    private val LINE = Regex("""^🔋 (Battery|Your battery) (\d{1,3})%( · Charging)?(?:\n\n([\s\S]+))?$""")

    /** The level in a battery message and the words sent with it. [yours]: it's the battery of the one who gets it. */
    data class Sent(val level: Int, val charging: Boolean, val caption: String, val yours: Boolean = false)

    fun text(level: Int, charging: Boolean, caption: String = "", yours: Boolean = false): String =
        (if (yours) "🔋 Your battery " else "🔋 Battery ") + "$level%" + (if (charging) " · Charging" else "") +
            caption.trim().let { if (it.isEmpty()) "" else "\n\n$it" }

    /** A battery message's level and words, or null for any other message. */
    fun parse(text: String?): Sent? {
        val m = LINE.find(text?.trim() ?: return null) ?: return null
        val level = m.groupValues[2].toInt()
        return if (level <= 100) Sent(level, m.groupValues[3].isNotEmpty(), m.groupValues[4].trim(), m.groupValues[1] != "Battery") else null
    }

    /** The message as a line for a list or a quote: in one I sent about their battery, "Your" would read as mine. */
    fun line(text: String, mine: Boolean): String =
        if (mine && parse(text)?.yours == true) text.trim().replaceFirst("🔋 Your battery", "🔋 Their battery") else text

    /** Whose battery the card shows, for the one looking at it. */
    fun title(b: Sent, mine: Boolean, name: String?): String = when {
        b.yours && !mine -> "Your battery"
        b.yours || !mine -> name?.ifBlank { null }?.let { "$it's battery" } ?: "Their battery"
        else -> "My battery"
    }

    /** Ready-made words to send with a battery, for how full it is (user, 1 Jan 2027); the first is the one picked. */
    fun words(level: Int, charging: Boolean, yours: Boolean): List<String> = if (yours) when {
        charging && level >= 95 -> listOf("Your battery is full. You can unplug it.")
        charging && level <= 30 -> listOf("Your battery is low. Keep it charging.", "Good, it's charging. Don't unplug it yet.")
        charging -> listOf("Good, your phone is charging.", "Keep it charging.")
        level <= 15 -> listOf("Your battery is very low. Please charge it now.", "Charge your phone, or it may switch off soon.", "Message me after you charge.")
        level <= 30 -> listOf("Your battery is low. Please charge it.", "Plug in your phone when you can.", "Charge it before you go out.")
        level <= 60 -> listOf("Your battery is okay. Charge it when you can.", "Charge it before you go out.")
        else -> listOf("Your battery is good.", "No need to charge now.")
    } else when {
        charging && level >= 95 -> listOf("My battery is full.")
        charging && level <= 30 -> listOf("My battery is low. It's charging now.", "I'll message you after it charges.")
        charging -> listOf("My phone is charging.", "I'll message you after it charges.")
        level <= 15 -> listOf("My battery is very low. I need to charge now.", "My phone may switch off soon.", "I'll message you after I charge.")
        level <= 30 -> listOf("My battery is low. I need to charge.", "I may go offline soon.", "I'll message you after I charge.")
        level <= 60 -> listOf("My battery is okay for now.", "I need to charge later.")
        else -> listOf("My battery is good.", "I don't need to charge now.")
    }
}

/** The card in a bubble; the words under it wrap to it. */
internal val BATTERY_CARD_WIDTH = 220.dp

/** A battery message in a bubble, like a picture: whose it is, the battery drawn to its level, and the level. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BatteryCard(b: BatteryMessage.Sent, whose: String, onLongPress: (() -> Unit)? = null) {
    BatteryTile(whose, b.level, b.charging, if (b.charging) "Charging" else "Not charging",
        Modifier.padding(4.dp).width(BATTERY_CARD_WIDTH).clip(RoundedCornerShape(14.dp))
            .then(if (onLongPress != null) Modifier.combinedClickable(onLongClickLabel = "Message options", onLongClick = onLongPress, onClick = {}) else Modifier),
        big = true)
}

@Composable
private fun BatteryTile(title: String, level: Int?, charging: Boolean, note: String, modifier: Modifier, big: Boolean = false, off: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.background(if (big) cs.surface else cs.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        BatteryGlyph(level ?: 0, charging, width = if (big) 92.dp else 64.dp, off = off)
        Spacer(Modifier.height(8.dp))
        Text(level?.let { "$it%" } ?: "—", fontSize = if (big) 30.sp else 26.sp, fontWeight = FontWeight.SemiBold, color = if (off || level == null) cs.onSurfaceVariant else batteryColour(level))
        Text(note, fontSize = 12.5.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/**
 * Their battery and mine, side by side (⋮ → the battery, or 📎 → Battery): tap the one to send, pick the words, send.
 * With no fresh level theirs is greyed, says so, and can't be sent. [direct]: a 1:1 chat (a group has only mine). [caption] is what's typed in the message box: those words
 * go first. [onSend] gets the message.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun BatterySheet(to: String, direct: Boolean, theirs: PesuBatteryDto?, caption: String, canSend: Boolean, onSend: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val mine by produceState(TalkBattery.read(context)) { while (true) { delay(3_000); value = TalkBattery.read(context) } }
    val their = theirs.shown()
    val typed = caption.trim()
    var pickTheirs by remember { mutableStateOf(false) }
    val yours = their != null && (pickTheirs || mine == null)
    val now = if (yours) their?.let { TalkBattery.Reading(it.level ?: 0, it.charging) } else mine
    // Typed words (if any), the ready ones, then none: kept by place, so they follow the level while this is open.
    val words = now?.let { (if (typed.isEmpty()) emptyList() else listOf(typed)) + BatteryMessage.words(it.level, it.charging, yours) + "" }.orEmpty()
    var place by remember(yours) { mutableIntStateOf(0) }
    val picked = words.getOrNull(place) ?: words.firstOrNull().orEmpty()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text("Battery", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            val choose = canSend && their != null && mine != null
            if (choose) Text("Tap the one to send.", fontSize = 13.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            Row(Modifier.fillMaxWidth().padding(top = 14.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val shape = RoundedCornerShape(16.dp)
                @Composable
                fun tile(on: Boolean, pick: () -> Unit) = Modifier.weight(1f).clip(shape)
                    .then(if (choose) Modifier.border(2.dp, if (on) cs.primary else Color.Transparent, shape).selectable(on, role = Role.RadioButton, onClick = pick) else Modifier)
                their?.let { b -> BatteryTile("$to's battery", b.level ?: 0, b.charging, (if (b.charging) "Charging" else "Not charging") + "\n" + batteryAgo(b.atMs), tile(yours) { pickTheirs = true }) }
                if (direct && their == null) theirs.old().let { b ->
                    BatteryTile("$to's battery", b?.level, false, if (b != null) "Old status\n" + batteryAgo(b.atMs) else "No battery\nstatus", Modifier.weight(1f).clip(shape), off = true)
                }
                mine?.let { b -> BatteryTile("My battery", b.level, b.charging, (if (b.charging) "Charging" else "Not charging") + "\nnow", tile(!yours) { pickTheirs = false }) }
            }
            if (canSend && now != null) {
                Text("Words to send with it", fontSize = 13.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp, bottom = 2.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    words.forEachIndexed { i, w ->
                        FilterChip(selected = w == picked, onClick = { place = i }, label = { Text(w.ifEmpty { "No words" }, maxLines = 2, overflow = TextOverflow.Ellipsis) })
                    }
                }
                Button(modifier = Modifier.fillMaxWidth().padding(top = 12.dp), onClick = {
                    onSend(BatteryMessage.text(now.level, now.charging, picked, yours)); onDismiss()
                }) { Text(if (yours) "Send $to's battery" else "Send my battery", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text("$to gets the level as it's shown here, once.", fontSize = 12.5.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
    }
}

/** 📎 in a chat and in a group (user, 1 Jan 2027): files from the phone on the left, a line, the other four on the right. */
@Composable
internal fun AttachMenu(
    open: Boolean, onDismiss: () -> Unit,
    onPhoto: () -> Unit, onVideo: () -> Unit, onAudio: () -> Unit, onFile: () -> Unit,
    onLocation: () -> Unit, onGif: () -> Unit, onCloud: () -> Unit, onBattery: () -> Unit,
) {
    val context = LocalContext.current
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        @Composable
        fun row(label: String, icon: ImageVector, act: () -> Unit) =
            DropdownMenuItem(text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingIcon = { Icon(icon, null) }, onClick = { onDismiss(); act() })
        Row(Modifier.height(IntrinsicSize.Min)) {
            Column(Modifier.width(146.dp)) {
                row("Photo", Icons.Rounded.Image, onPhoto)
                row("Video", Icons.Rounded.Videocam, onVideo)
                row("Audio", Icons.Rounded.AudioFile, onAudio)
                row("Any file", Icons.Rounded.AttachFile, onFile)
            }
            VerticalDivider(Modifier.padding(vertical = 8.dp))
            Column(Modifier.width(146.dp)) {
                row("Location", Icons.Rounded.LocationOn, onLocation)
                // Giphy / Tenor / Gifer on a screen of its own, not a browser tab (TalkGifPicker).
                row("GIF", Icons.Rounded.Gif, onGif)
                if (com.agani.syncup.cloud.CloudSession.mine) row("Cloud", Icons.Rounded.Cloud, onCloud)
                if (TalkBattery.read(context) != null) row("Battery", Icons.Rounded.BatteryFull, onBattery)
            }
        }
    }
}
