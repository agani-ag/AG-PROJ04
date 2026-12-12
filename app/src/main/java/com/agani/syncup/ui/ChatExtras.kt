@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.agani.syncup.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Shortcut
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Talk's chat extras (user, 11 Dec 2026), shared by 1:1 chats and group chats: Reply (swipe right, or hold → Reply;
 * a quote in the bubble, tap jumps to the original), Reactions (6 quick + any emoji, one per person), Forward,
 * search inside a chat, and links. Mockup: docs/mockup/syncup-talk-extras.html.
 */

/** The quick reactions under a held message; "+" opens every emoji. */
val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏").map(::lightTone)

/** One emoji on a message: how many put it there, and whether I'm one of them. */
data class ReactionChip(val emoji: String, val count: Int, val mine: Boolean)

/** The reactions under a bubble, on its side, a little over its edge. Tap: who reacted. */
@Composable
fun ReactionPills(chips: List<ReactionChip>, mine: Boolean, onClick: () -> Unit) {
    if (chips.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().offset(y = (-6).dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 10.dp).clip(RoundedCornerShape(14.dp))
                .background(cs.surfaceContainerHighest).border(1.5.dp, cs.surface, RoundedCornerShape(14.dp))
                .clickable(onClickLabel = "Who reacted", onClick = onClick).padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            chips.take(5).forEach { c ->
                Text(c.emoji, fontSize = 14.sp)
                if (c.count > 1) Text("${c.count}", fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    color = if (c.mine) cs.primary else cs.onSurfaceVariant)
            }
            if (chips.size > 5) Text("+${chips.size - 5}", fontSize = 12.sp, color = cs.onSurfaceVariant)
        }
    }
}

/** Swipe a message right to reply to it (a reply arrow shows, a small buzz when far enough). */
@Composable
fun SwipeToReply(enabled: Boolean, onReply: () -> Unit, content: @Composable () -> Unit) {
    if (!enabled) { content(); return }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val trigger = with(density) { 64.dp.toPx() }
    val most = with(density) { 96.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    val reply by rememberUpdatedState(onReply)
    var fired by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().pointerInput(Unit) {
        detectHorizontalDragGestures(
            onDragStart = { fired = false },
            onDragEnd = {
                if (offset.value >= trigger) reply()
                scope.launch { offset.animateTo(0f) }
            },
            onDragCancel = { scope.launch { offset.animateTo(0f) } },
            onHorizontalDrag = { change, drag ->
                val next = (offset.value + drag * .6f).coerceIn(0f, most)
                if (next > 0f || drag > 0f) change.consume()
                scope.launch { offset.snapTo(next) }
                if (!fired && next >= trigger) {
                    fired = true
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            },
        )
    }) {
        val shown = (offset.value / trigger).coerceIn(0f, 1f)
        Box(
            Modifier.align(Alignment.CenterStart).padding(start = 6.dp).size(32.dp)
                .graphicsLayer { alpha = shown; scaleX = .6f + .4f * shown; scaleY = .6f + .4f * shown }
                .clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.AutoMirrored.Rounded.Reply, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
        Box(Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }) { content() }
    }
}

/**
 * The quote at the top of a reply: who wrote the original and one line of it (a small picture for a photo or
 * video). [gone]: "Message deleted" / "Message no longer available". Tap: jump to the original.
 */
@Composable
fun ReplyQuote(who: String, line: String, thumb: String?, gone: String?, fg: Color, accent: Color, onClick: (() -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 5.dp, end = 5.dp, top = 5.dp).widthIn(min = 150.dp, max = 300.dp)
            .clip(RoundedCornerShape(12.dp)).background(fg.copy(alpha = .10f))
            .then(if (onClick != null && gone == null) Modifier.clickable(onClickLabel = "Go to the message", onClick = onClick) else Modifier)
            .height(androidx.compose.foundation.layout.IntrinsicSize.Min),
    ) {
        Box(Modifier.width(3.dp).heightIn(min = 36.dp).background(if (gone != null) fg.copy(alpha = .35f) else accent))
        Column(Modifier.weight(1f, fill = false).padding(start = 8.dp, end = 8.dp, top = 5.dp, bottom = 5.dp)) {
            if (gone != null) {
                Text(if (gone == "deleted") "Message deleted" else "Message no longer available", fontSize = 13.sp,
                    color = fg.copy(alpha = .7f), fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, maxLines = 1)
            } else {
                Text(who, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line, fontSize = 13.sp, color = fg.copy(alpha = .85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (thumb != null && gone == null) AsyncImage(
            model = thumb, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.padding(4.dp).size(38.dp).clip(RoundedCornerShape(8.dp)),
        )
    }
}

/** Above the composer while replying: "Replying to Kavi" and one line of the message; × stops. */
@Composable
fun ReplyBar(title: String, line: String, onCancel: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 6.dp)
            .clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainerLow).padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Box(Modifier.width(3.dp).height(34.dp).clip(CircleShape).background(cs.primary))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = cs.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Stop replying", onClick = onCancel), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, "Stop replying", tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Hold a message (Talk): the 6 quick reactions and "+" on top (mine is ringed — tap it again to take it away), then
 * Reply, Forward, Copy, Copy link, Edit, Delete, Report — each only when it can be done.
 */
@Composable
fun MessageMenu(
    text: String,
    myEmoji: String?,
    onReact: ((String) -> Unit)?,
    onMoreEmoji: () -> Unit,
    onReply: (() -> Unit)?,
    onForward: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    /** One more row (group chats: "Message Kavi privately"). */
    extra: Pair<String, ImageVector>? = null,
    onExtra: () -> Unit = {},
    onDelete: (() -> Unit)?,
    onReport: (() -> Unit)?,
    onDismiss: () -> Unit,
    /** "Delete for me" on the other person's message in a 1:1 chat (user, 11 Dec 2026). */
    deleteLabel: String = "Delete for everyone",
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            if (onReact != null) Row(
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                QUICK_REACTIONS.forEach { e ->
                    Box(
                        Modifier.size(46.dp).clip(CircleShape).background(if (e == myEmoji) cs.primaryContainer else Color.Transparent)
                            .clickable(onClickLabel = if (e == myEmoji) "Take away $e" else "React $e") { onDismiss(); onReact(e) },
                        contentAlignment = Alignment.Center,
                    ) { Text(e, fontSize = 26.sp) }
                }
                val other = myEmoji?.takeIf { it !in QUICK_REACTIONS }
                Box(
                    Modifier.size(46.dp).clip(CircleShape).background(if (other != null) cs.primaryContainer else cs.surfaceContainerHigh)
                        .clickable(onClickLabel = "More emoji") { onDismiss(); onMoreEmoji() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (other != null) Text(other, fontSize = 24.sp) else Icon(Icons.Rounded.Add, "More emoji", tint = cs.onSurfaceVariant)
                }
            }
            if (onReact != null) Spacer(Modifier.height(6.dp))
            if (onReply != null) MenuRow(Icons.AutoMirrored.Rounded.Reply, "Reply", cs.onSurface) { onDismiss(); onReply() }
            if (onForward != null) MenuRow(Icons.Rounded.Shortcut, "Forward", cs.onSurface) { onDismiss(); onForward() }
            if (text.isNotBlank()) MenuRow(Icons.Rounded.ContentCopy, "Copy", cs.onSurface) { copyText(context, text, "Copied"); onDismiss() }
            firstLink(text)?.let { link -> MenuRow(Icons.Rounded.Link, "Copy link", cs.onSurface) { copyText(context, link, "Link copied"); onDismiss() } }
            if (onEdit != null) MenuRow(Icons.Rounded.Edit, "Edit", cs.onSurface) { onDismiss(); onEdit() }
            if (extra != null) MenuRow(extra.second, extra.first, cs.onSurface) { onDismiss(); onExtra() }
            if (onDelete != null) MenuRow(Icons.Rounded.DeleteOutline, deleteLabel, cs.error) { onDismiss(); onDelete() }
            if (onReport != null) MenuRow(Icons.Rounded.Flag, "Report", cs.error) { onDismiss(); onReport() }
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Icon(icon, null, tint = color)
        Text(label, fontSize = 16.sp, color = color, modifier = Modifier.padding(start = 18.dp))
    }
}

fun copyText(context: Context, text: String, said: String) {
    val cm = context.getSystemService(android.content.ClipboardManager::class.java) ?: return
    cm.setPrimaryClip(android.content.ClipData.newPlainText("text", text))
    Toast.makeText(context, said, Toast.LENGTH_SHORT).show()
}

/** Who reacted, by emoji: "All" and one tab per emoji. My row says "Tap to take it away". */
data class WhoReacted(val emoji: String, val name: String, val mine: Boolean)

@Composable
fun WhoReactedSheet(rows: List<WhoReacted>, onRemoveMine: () -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val emojis = rows.map { it.emoji }.distinct()
    var tab by remember { mutableIntStateOf(0) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text("Reactions", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp, containerColor = Color.Transparent, divider = {}) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("All ${rows.size}") })
                emojis.forEachIndexed { i, e ->
                    Tab(selected = tab == i + 1, onClick = { tab = i + 1 }, text = { Text("$e ${rows.count { it.emoji == e }}") })
                }
            }
            val shown = if (tab == 0) rows else rows.filter { it.emoji == emojis.getOrNull(tab - 1) }
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                shown.sortedByDescending { it.mine }.forEach { r ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .then(if (r.mine) Modifier.clickable(onClickLabel = "Take away your reaction") { onDismiss(); onRemoveMine() } else Modifier)
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(if (r.mine) "You" else r.name, fontSize = 16.sp)
                            if (r.mine) Text("Tap to take it away", fontSize = 12.sp, color = cs.onSurfaceVariant)
                        }
                        Text(r.emoji, fontSize = 22.sp)
                    }
                }
            }
        }
    }
}

/**
 * Every emoji (built into SyncUp — no library): the ones used lately on top, then by kind. Tap one to react with it.
 */
@Composable
fun EmojiPickerSheet(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val recent = remember { EmojiRecents.load(context) }
    val groups = remember(recent) { (if (recent.isNotEmpty()) listOf(EmojiGroup("🕘", "Recent", recent)) else emptyList()) + EMOJI_GROUPS }
    var tab by remember { mutableIntStateOf(0) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth()) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp, containerColor = Color.Transparent, divider = {}) {
                groups.forEachIndexed { i, g ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(g.icon, fontSize = 20.sp) },
                        modifier = Modifier.semantics { contentDescription = g.name })
                }
            }
            Text(groups[tab].name, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 18.dp, top = 8.dp, bottom = 2.dp))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(48.dp),
                modifier = Modifier.fillMaxWidth().height(340.dp).padding(horizontal = 8.dp),
            ) {
                items(groups[tab].emojis) { e ->
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = e) {
                            EmojiRecents.used(context, e)
                            onDismiss()
                            onPick(e)
                        },
                        contentAlignment = Alignment.Center,
                    ) { Text(e, fontSize = 26.sp) }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * The composer's emoji panel (user, 12 Dec 2026), in place of the keyboard like WhatsApp's: the ones used lately,
 * then by kind; tap to add to the message (the panel stays), ⌫ takes the last one away.
 */
@Composable
fun EmojiPanel(onPick: (String) -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    // Recent is always the first tab (user, 12 Dec 2026), opened first when it has some. It fills as emoji are
    // picked — except while it's the tab on screen, so nothing moves under the finger.
    var recent by remember { mutableStateOf(EmojiRecents.load(context)) }
    val groups = listOf(EmojiGroup("🕘", "Recent", recent)) + EMOJI_GROUPS
    var tab by remember { mutableIntStateOf(if (recent.isEmpty()) 1 else 0) }
    Column(Modifier.fillMaxWidth().height(290.dp).background(cs.surfaceContainerLow).navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 4.dp, containerColor = Color.Transparent, divider = {},
                modifier = Modifier.weight(1f)) {
                groups.forEachIndexed { i, g ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(g.icon, fontSize = 20.sp) },
                        modifier = Modifier.semantics { contentDescription = g.name })
                }
            }
            Box(
                Modifier.padding(horizontal = 4.dp).size(44.dp).clip(CircleShape).clickable(onClickLabel = "Delete", onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete", tint = cs.onSurfaceVariant) }
        }
        if (tab == 0 && recent.isEmpty()) Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Text("Emoji you use show here", fontSize = 14.sp, color = cs.onSurfaceVariant)
        } else LazyVerticalGrid(columns = GridCells.Adaptive(46.dp), modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 6.dp)) {
            items(groups[tab].emojis) { e ->
                Box(
                    Modifier.size(46.dp).clip(CircleShape).clickable(onClickLabel = e) {
                        EmojiRecents.used(context, e)
                        if (tab != 0) recent = EmojiRecents.load(context)
                        onPick(e)
                    },
                    contentAlignment = Alignment.Center,
                ) { Text(e, fontSize = 26.sp) }
            }
        }
    }
}

/** [s] without its last character as people see it (a whole emoji, flags and skin tones included). */
fun dropLastCharacter(s: String): String {
    if (s.isEmpty()) return s
    val it = android.icu.text.BreakIterator.getCharacterInstance()
    it.setText(s)
    val start = it.preceding(s.length)
    return if (start == android.icu.text.BreakIterator.DONE) "" else s.substring(0, start)
}

/** The emoji used lately (newest first, up to 24), kept on the phone. */
object EmojiRecents {
    private const val KEY = "recent_emoji"
    fun load(context: Context): List<String> =
        context.getSharedPreferences("chat_prefs", Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
            .split('\u0001').filter { it.isNotBlank() }

    fun used(context: Context, e: String) {
        val list = (listOf(e) + load(context).filter { it != e }).take(24)
        context.getSharedPreferences("chat_prefs", Context.MODE_PRIVATE).edit().putString(KEY, list.joinToString("\u0001")).apply()
    }
}

/** Search inside a chat, in place of its top bar: the words, "2 of 7", ↑ older ↓ newer, and × to stop. */
@Composable
fun ChatSearchBar(query: String, onQuery: (String) -> Unit, at: Int, count: Int, searching: Boolean,
                  onOlder: () -> Unit, onNewer: () -> Unit, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Stop searching", onClick = onClose), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Stop searching", tint = cs.onSurface)
        }
        BasicTextField(
            value = query, onValueChange = { onQuery(it.take(100)) }, singleLine = true,
            textStyle = TextStyle(fontSize = 17.sp, color = cs.onSurface), cursorBrush = SolidColor(cs.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { if (count > 0) onOlder() }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("Search this chat", fontSize = 17.sp, color = cs.onSurfaceVariant)
                    inner()
                }
            },
            modifier = Modifier.weight(1f).padding(start = 6.dp).focusRequester(focus),
        )
        val said = when {
            query.trim().length < 2 -> ""
            searching -> "…"
            count == 0 -> "No results"
            else -> "${at + 1} of $count"
        }
        if (said.isNotEmpty()) Text(said, fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp))
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = count > 0 && at < count - 1, onClickLabel = "Older", onClick = onOlder), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.KeyboardArrowUp, "Older", tint = cs.onSurface.copy(alpha = if (count > 0 && at < count - 1) 1f else .35f))
        }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = count > 0 && at > 0, onClickLabel = "Newer", onClick = onNewer), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.KeyboardArrowDown, "Newer", tint = cs.onSurface.copy(alpha = if (count > 0 && at > 0) 1f else .35f))
        }
    }
}

/** Open [url] in SyncUp's own browser (a Normal tab). */
fun openInSyncUp(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(context, com.agani.syncup.MainActivity::class.java)
                .putExtra(com.agani.syncup.reminders.ReminderContract.EXTRA_LINK_URL, url)
                .putExtra(com.agani.syncup.MainActivity.EXTRA_OPEN_IN, "normal")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }
}

// --------------------------------------------------------------------------------------------- links in messages
private val LINK = Regex("""(?i)\b((?:https?://|www\.)[^\s<>"']+)""")

/** The links in [text] (http(s):// or www.), trailing punctuation left out. */
fun findLinks(text: String): List<IntRange> = LINK.findAll(text).map { m ->
    var end = m.range.last
    while (end > m.range.first && text[end] in ".,;:!?)]}'\"") end--
    m.range.first..end
}.toList()

/** The first link in [text], ready to open ("www." gets https://). */
fun firstLink(text: String): String? = findLinks(text).firstOrNull()?.let { linkUrl(text.substring(it)) }

fun linkUrl(raw: String): String = if (raw.startsWith("http", ignoreCase = true)) raw else "https://$raw"


/**
 * Avatar letters, like Teams (user, 11 Dec 2026): two or more words → the first letter of the first and last word
 * ("Ganesh Saravanan" → GS); one word → its first two letters ("AG" → AG, "Test" → TE); a one-letter name → that letter.
 */
fun initials(name: String, empty: String = "?"): String {
    // Brackets, dots, dashes and emoji aren't letters: "Kavi (test)" → KT, not K( (user, 12 Dec 2026).
    val words = name.replace(Regex("[\\p{P}\\p{S}]"), " ").trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    fun lead(w: String, n: Int): String = w.substring(0, w.offsetByCodePoints(0, minOf(n, w.codePointCount(0, w.length))))
    return when {
        words.isEmpty() -> empty
        words.size == 1 -> lead(words[0], 2)
        else -> lead(words.first(), 1) + lead(words.last(), 1)
    }.uppercase()
}
