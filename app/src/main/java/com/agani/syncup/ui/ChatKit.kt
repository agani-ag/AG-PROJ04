@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.agani.syncup.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * The chat parts both chats use — Chat with admin (chat/) and Pesu (pesu/) — so they look and feel the same
 * (user, 3 Dec 2026: "chat screen not looking good, typing & messages not seamless"): bubbles that group into runs
 * with the time and ✓ / ✓✓ inside, my message shown at once with a clock until the server has it, the typing
 * bubble that turns into their message, a composer, and a header with who it is and what they're doing.
 */

/** True while this screen is in front (resumed): a chat counts as seen only then. */
@Composable
fun rememberInFront(): Boolean {
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    var on by remember { mutableStateOf(owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) }
    androidx.compose.runtime.DisposableEffect(owner) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            on = owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    return on
}

/** "Today", "Yesterday", or the date. */
fun chatDay(ms: Long): String = when {
    android.text.format.DateUtils.isToday(ms) -> "Today"
    android.text.format.DateUtils.isToday(ms + android.text.format.DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(ms)
}

fun chatTime(ms: Long): String = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(ms)

fun chatSameDay(a: Long, b: Long): Boolean {
    val x = java.util.Calendar.getInstance().apply { timeInMillis = a }
    val y = java.util.Calendar.getInstance().apply { timeInMillis = b }
    return x.get(java.util.Calendar.YEAR) == y.get(java.util.Calendar.YEAR) && x.get(java.util.Calendar.DAY_OF_YEAR) == y.get(java.util.Calendar.DAY_OF_YEAR)
}

/** Messages from the same side, on the same day, within 5 minutes of each other, make one run. */
fun sameRun(aMine: Boolean, aAt: Long, bMine: Boolean, bAt: Long): Boolean =
    aMine == bMine && kotlin.math.abs(aAt - bAt) < 5 * 60_000 && chatSameDay(aAt, bAt)

/**
 * Chat settings shared by Talk and the chat with admin (user, 3 Dec 2026): Enter to send — on unless switched
 * off (then Enter starts a new line and the round button sends).
 */
object ChatPrefs {
    private const val PREFS = "chat_prefs"
    var enterToSend by mutableStateOf(true)
        private set
    private var loaded = false

    fun load(context: android.content.Context) {
        if (loaded) return
        loaded = true
        enterToSend = context.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getBoolean("enter_to_send", true)
    }

    fun setEnterToSend(context: android.content.Context, on: Boolean) {
        enterToSend = on
        context.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putBoolean("enter_to_send", on).apply()
    }
}

/** How my message is doing. */
enum class SendState { SENDING, SENT, READ, FAILED }

/** True until [until] (a wall-clock time) passes — for "typing…" that ends by itself. */
@Composable
fun stillBefore(until: Long): Boolean {
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(until) {
        val left = until - System.currentTimeMillis()
        on = left > 0
        if (left > 0) {
            delay(left)
            on = false
        }
    }
    return on
}

/** The day's chip between messages ("Today", "Yesterday", "3 Dec 2026"). */
@Composable
fun ChatDateChip(text: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainer).padding(horizontal = 12.dp, vertical = 4.dp))
    }
}

/**
 * One message. Runs from the same person sit close, with tight corners on their side between them. The time (and
 * for my messages ✓ sent, ✓✓ read, a clock while sending) sits inside, at the bottom right of the text. A message
 * that couldn't go says so under it; tapping it tries again.
 */
@Composable
fun ChatBubble(
    text: String,
    mine: Boolean,
    time: String,
    firstOfRun: Boolean,
    lastOfRun: Boolean,
    state: SendState? = null,
    by: String? = null,
    onRetry: (() -> Unit)? = null,
    edited: Boolean = false,
    /** Hold a message: Copy, Edit, Delete. */
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** A reply: the quote of the message it answers, at the top. */
    quote: (@Composable (fg: Color) -> Unit)? = null,
    /** The emoji on it (tap: who reacted). */
    reactions: List<ReactionChip> = emptyList(),
    onReactions: () -> Unit = {},
    /** Swipe right to reply. */
    onSwipeReply: (() -> Unit)? = null,
    /** A small line under it ("Deleted by AG"). */
    note: String? = null,
    /** Jumped to (a quote, a search result): it flashes. */
    highlight: Boolean = false,
    /** Search inside the chat: these words are marked in the text. */
    marked: String? = null,
    /** Tap a link in the text (null: links are just text). */
    onLink: ((String) -> Unit)? = null,
    /** Under the words: a link's card ("Tap to load", "Show link info"). */
    below: @Composable (fg: Color) -> Unit = {},
    media: @Composable (fg: Color) -> Unit = {},
    /** A photo/GIF/video message: the bubble takes this colour (from the picture), with white or black words on it. */
    tint: Color? = null,
    /** The words wrap at this width (a card's own), so the bubble isn't wider than the card above them. */
    wordsMax: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified,
) {
    SwipeToReply(enabled = onSwipeReply != null && state != SendState.SENDING && state != SendState.FAILED, onReply = { onSwipeReply?.invoke() }) {
        BubbleBody(text, mine, time, firstOfRun, lastOfRun, state, by, onRetry, edited, onLongPress, modifier, quote, reactions, onReactions,
            highlight, marked, onLink, below, media, tint, note, wordsMax)
    }
}

@Composable
private fun BubbleBody(
    text: String, mine: Boolean, time: String, firstOfRun: Boolean, lastOfRun: Boolean, state: SendState?, by: String?,
    onRetry: (() -> Unit)?, edited: Boolean, onLongPress: (() -> Unit)?, modifier: Modifier,
    quote: (@Composable (fg: Color) -> Unit)?, reactions: List<ReactionChip>, onReactions: () -> Unit,
    highlight: Boolean, marked: String?, onLink: ((String) -> Unit)?,
    below: @Composable (fg: Color) -> Unit, media: @Composable (fg: Color) -> Unit, tint: Color? = null, note: String? = null,
    wordsMax: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified,
) {
    val cs = MaterialTheme.colorScheme
    val tintFg = tint?.let { if (it.luminance() > .55f) Color(0xFF111111) else Color.White }
    val bg = tint ?: if (mine) cs.primary else cs.surfaceContainerHigh
    val fg = tintFg ?: if (mine) cs.onPrimary else cs.onSurface
    val meta = tintFg?.copy(alpha = .8f) ?: if (mine) cs.onPrimary.copy(alpha = .75f) else cs.onSurfaceVariant
    val big = 20.dp
    val small = 6.dp
    val shape = if (mine) RoundedCornerShape(big, if (firstOfRun) big else small, if (lastOfRun) big else small, big)
    else RoundedCornerShape(if (firstOfRun) big else small, big, big, if (lastOfRun) big else small)
    // Jumped to: a soft band behind it that fades away.
    val flash = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(highlight) {
        if (highlight) {
            flash.snapTo(1f)
            delay(900)
            flash.animateTo(0f, androidx.compose.animation.core.tween(900))
        }
    }
    Row(
        modifier.fillMaxWidth().background(cs.primary.copy(alpha = .16f * flash.value))
            // Hold anywhere along the message's line, not only on the bubble (user, 12 Dec 2026): its options.
            .then(if (onLongPress != null) Modifier.combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = androidx.compose.foundation.LocalIndication.current,
                onLongClickLabel = "Message options", onLongClick = onLongPress, onClick = {},
            ) else Modifier)
            .padding(top = if (firstOfRun) 8.dp else 2.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
    ) {
        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start, modifier = Modifier.widthIn(max = 310.dp)) {
            if (by != null && firstOfRun) Text(by, fontSize = 12.sp, color = cs.primary, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 12.dp, bottom = 2.dp))
            val stamp = if (edited) "edited  $time" else time
            Column(
                Modifier.clip(shape).background(bg)
                    .then(
                        if ((state == SendState.FAILED && onRetry != null) || onLongPress != null) Modifier.combinedClickable(
                            onClickLabel = if (state == SendState.FAILED) "Try again" else null,
                            onLongClickLabel = "Message options",
                            onLongClick = onLongPress,
                            onClick = { if (state == SendState.FAILED) onRetry?.invoke() },
                        ) else Modifier,
                    )
                    .graphicsLayer { alpha = if (state == SendState.SENDING) .85f else 1f },
            ) {
                quote?.invoke(fg)
                media(fg)
                if (text.isNotBlank()) {
                    Box(Modifier.widthIn(max = wordsMax).padding(start = 12.dp, end = 10.dp, top = 7.dp, bottom = 6.dp)) {
                        TextWithMeta(text, fg, marked, onLink, linkColor = tintFg ?: if (mine) cs.onPrimary else cs.primary) { Meta(stamp, state, meta, Modifier) }
                    }
                    below(fg)
                } else {
                    Meta(stamp, state, meta, Modifier.align(Alignment.End).padding(start = 12.dp, end = 10.dp, top = 2.dp, bottom = 6.dp))
                }
            }
            if (reactions.isNotEmpty()) Box(Modifier.padding(top = 2.dp)) { ReactionPills(reactions, mine, onReactions) }
            if (note != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp, end = 6.dp, start = 6.dp)) {
                Icon(Icons.Rounded.DeleteOutline, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(13.dp))
                Text(" $note", fontSize = 11.5.sp, color = cs.onSurfaceVariant, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            }
            if (state == SendState.FAILED) Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 3.dp, end = 4.dp).then(if (onRetry != null) Modifier.clickable(onClick = onRetry) else Modifier),
            ) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = cs.error, modifier = Modifier.size(14.dp))
                Text(" Not sent · tap to try again", fontSize = 12.sp, color = cs.error)
            }
        }
    }
}

/**
 * The words, and the time (with ✓) at the end of their last line when it fits there — else on a line of its own,
 * at the right. Measured, so it never runs into the text.
 */
@Composable
private fun TextWithMeta(text: String, fg: Color, marked: String? = null, onLink: ((String) -> Unit)? = null, linkColor: Color = fg,
                         meta: @Composable () -> Unit) {
    val last = remember { arrayOfNulls<TextLayoutResult>(1) }
    val markBg = MaterialTheme.colorScheme.tertiaryContainer
    val markFg = MaterialTheme.colorScheme.onTertiaryContainer
    val shown = remember(text, marked, onLink != null, linkColor, markBg) { chatText(text, marked, onLink, linkColor, markBg, markFg) }
    Layout(content = {
        Text(shown, color = fg, fontSize = 15.5.sp, lineHeight = 21.sp, onTextLayout = { last[0] = it })
        meta()
    }) { measurables, constraints ->
        val words = measurables[0].measure(constraints.copy(minWidth = 0))
        val stamp = measurables[1].measure(Constraints())
        val gap = 8.dp.roundToPx()
        val lastRight = last[0]?.let { it.getLineRight(it.lineCount - 1).roundToInt() } ?: words.width
        val sameLine = lastRight + gap + stamp.width <= constraints.maxWidth
        val width = if (sameLine) maxOf(words.width, lastRight + gap + stamp.width) else maxOf(words.width, stamp.width)
        val height = if (sameLine) maxOf(words.height, stamp.height) else words.height + stamp.height
        layout(width, height) {
            words.place(0, 0)
            stamp.place(width - stamp.width, height - stamp.height)
        }
    }
}

@Composable
private fun Meta(time: String, state: SendState?, color: Color, modifier: Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Text(time, fontSize = 11.sp, color = color, maxLines = 1)
        val icon: ImageVector? = when (state) {
            SendState.SENDING -> Icons.Rounded.Schedule
            SendState.SENT -> Icons.Rounded.Done
            SendState.READ -> Icons.Rounded.DoneAll
            SendState.FAILED -> Icons.Rounded.ErrorOutline
            null -> null
        }
        if (icon != null) Icon(icon, when (state) {
            SendState.SENDING -> "Sending"
            SendState.SENT -> "Sent"
            SendState.READ -> "Read"
            else -> "Not sent"
        }, tint = if (state == SendState.READ) color.copy(alpha = 1f) else color, modifier = Modifier.padding(start = 3.dp).size(15.dp))
    }
}

/** Their "typing…": three dots going up and down in a bubble of theirs (a mic in front while recording). */
@Composable
fun TypingBubble(recording: Boolean = false, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val t = rememberInfiniteTransition(label = "typing")
    Row(modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.clip(RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)).background(cs.surfaceContainerHigh)
                .height(38.dp).padding(horizontal = 14.dp)
                .semantics { contentDescription = if (recording) "Recording a voice note" else "Typing" },
        ) {
            if (recording) Icon(Icons.Rounded.Mic, null, tint = cs.error, modifier = Modifier.size(16.dp))
            repeat(3) { i ->
                val lift by t.animateFloat(
                    initialValue = 0f, targetValue = 0f, label = "dot$i",
                    animationSpec = infiniteRepeatable(keyframes {
                        durationMillis = 1200
                        0f at 0
                        0f at i * 160
                        1f at i * 160 + 260
                        0f at i * 160 + 520
                        0f at 1200
                    }, RepeatMode.Restart),
                )
                Box(Modifier.size(7.dp).graphicsLayer { translationY = -lift * 4.dp.toPx(); alpha = .45f + .55f * lift }
                    .clip(CircleShape).background(cs.onSurfaceVariant))
            }
        }
    }
}

/**
 * The chat's top bar: back, a picture (avatar), the name, and a line under it that changes smoothly between
 * "typing…", "Online", "Last seen…".
 */
@Composable
fun ChatTopBar(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    avatar: @Composable () -> Unit,
    highlight: Boolean = false,
    /** Tapping the picture or name (a Talk chat: the person's info page). */
    onTitle: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 4.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Back", onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = cs.onSurface)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
            .then(if (onTitle != null) Modifier.clickable(onClickLabel = "Info", onClick = onTitle) else Modifier).padding(vertical = 4.dp)) {
            avatar()
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                AnimatedContent(subtitle, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "presence") { s ->
                    if (s != null) Text(s, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (highlight) cs.primary else cs.onSurfaceVariant)
                }
            }
        }
        actions()
    }
}

/** A round picture for the top bar: initials on a colour, or an icon. */
@Composable
fun ChatAvatar(initials: String? = null, icon: ImageVector? = null, color: Color = MaterialTheme.colorScheme.primaryContainer,
               fg: Color = MaterialTheme.colorScheme.onPrimaryContainer, online: Boolean = false, size: Int = 40) {
    val cs = MaterialTheme.colorScheme
    Box {
        Box(Modifier.size(size.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size((size * .55f).dp))
            else Text(initials.orEmpty().ifBlank { "?" }, color = fg, fontWeight = FontWeight.SemiBold, fontSize = (size * .38f).sp)
        }
        if (online) OnlineDot(Modifier.align(Alignment.BottomEnd))
    }
}

/** The green "online now" dot on an avatar's corner, ringed in the page colour. */
@Composable
fun OnlineDot(modifier: Modifier = Modifier, size: Int = 13) {
    Box(modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(2.dp)) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF16A34A)))
    }
}

/**
 * Write and send: a rounded box with [leading] buttons (attach…) and the text; the round button sends, or — while
 * the box is empty and there's an [emptyIcon] — does that instead (Pesu: record a voice note).
 */
@Composable
fun ChatComposer(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    enabled: Boolean = true,
    placeholder: String = "Message",
    emptyIcon: ImageVector? = null,
    emptyLabel: String = "",
    onEmpty: () -> Unit = {},
    /** Changing a message I sent: a strip says so (× stops), and ✓ saves it. */
    editing: Boolean = false,
    onCancelEdit: () -> Unit = {},
    /** Replying: "Replying to …" and a line of the message above the box (× stops). */
    replyTitle: String? = null,
    replyLine: String = "",
    onCancelReply: () -> Unit = {},
    leading: @Composable RowScope.() -> Unit = {},
    /** The emoji button at the box's right end (user, 12 Dec 2026). */
    emojis: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val empty = value.isBlank()
    // The emoji panel takes the keyboard's place; tapping the box brings the keyboard back.
    var emojiOpen by remember { mutableStateOf(false) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    LaunchedEffect(press) {
        press.interactions.collect { if (it is androidx.compose.foundation.interaction.PressInteraction.Release) emojiOpen = false }
    }
    androidx.activity.compose.BackHandler(enabled = emojiOpen) { emojiOpen = false }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    remember { ChatPrefs.load(ctx) }
    val enterSends = ChatPrefs.enterToSend
    if (replyTitle != null && !editing) ReplyBar(replyTitle, replyLine, onCancelReply)
    if (editing) Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp),
    ) {
        Icon(Icons.Rounded.Edit, null, tint = cs.primary, modifier = Modifier.size(18.dp))
        Text("Editing message", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = cs.primary,
            modifier = Modifier.weight(1f).padding(start = 8.dp))
        Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Stop editing", onClick = onCancelEdit), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, "Stop editing", tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp)) {
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.weight(1f).heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp)).background(cs.surfaceContainerHigh),
        ) {
            leading()
            BasicTextField(
                value = value, onValueChange = onValueChange, enabled = enabled, maxLines = 6, interactionSource = press,
                textStyle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                // Enter to send (Settings): the keyboard's Enter key is a Send key, and a hardware Enter sends too
                // (Shift+Enter still starts a new line). Off: Enter is a new line.
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences,
                    imeAction = if (enterSends) androidx.compose.ui.text.input.ImeAction.Send else androidx.compose.ui.text.input.ImeAction.Default),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { if (!empty || editing) onSend() }),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) Text(placeholder, fontSize = 16.sp, color = cs.onSurfaceVariant, maxLines = 1)
                        inner()
                    }
                },
                modifier = Modifier.weight(1f).padding(start = 4.dp, end = if (emojis) 2.dp else 14.dp, top = 14.dp, bottom = 14.dp)
                    .focusRequester(focus)
                    .onPreviewKeyEvent { e ->
                        val enter = e.key == androidx.compose.ui.input.key.Key.Enter || e.key == androidx.compose.ui.input.key.Key.NumPadEnter
                        if (!enterSends || !enter || e.isShiftPressed) false
                        else {
                            if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp && (!empty || editing)) onSend()
                            true
                        }
                    },
            )
            if (emojis) Box(
                Modifier.padding(end = 4.dp, bottom = 3.dp).size(44.dp).clip(CircleShape).clickable(
                    enabled = enabled, onClickLabel = if (emojiOpen) "Keyboard" else "Emoji",
                ) {
                    if (emojiOpen) {
                        emojiOpen = false
                        runCatching { focus.requestFocus() }
                        keyboard?.show()
                    } else {
                        keyboard?.hide()
                        emojiOpen = true
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (emojiOpen) Icons.Rounded.Keyboard else Icons.Rounded.EmojiEmotions, if (emojiOpen) "Keyboard" else "Emoji",
                    tint = cs.onSurfaceVariant.copy(alpha = if (enabled) 1f else .4f))
            }
        }
        Spacer(Modifier.width(6.dp))
        val action = if (editing) "save" else if (empty && emptyIcon != null) "empty" else "send"
        val active = enabled && (!empty || emptyIcon != null)
        Box(
            Modifier.size(50.dp).clip(CircleShape).background(if (active && (!empty || emptyIcon != null)) cs.primary else cs.surfaceContainerHigh)
                .clickable(enabled = active, onClickLabel = if (action == "empty") emptyLabel else "Send") { if (action == "empty") onEmpty() else onSend() },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(action, transitionSpec = { (scaleIn() + fadeIn()) togetherWith (scaleOut() + fadeOut()) }, label = "send") { a ->
                if (a == "empty" && emptyIcon != null) Icon(emptyIcon, emptyLabel, tint = cs.onPrimary)
                else if (a == "save") Icon(Icons.Rounded.Done, "Save the change", tint = if (active) cs.onPrimary else cs.onSurfaceVariant)
                else Icon(Icons.AutoMirrored.Rounded.Send, "Send", tint = if (active) cs.onPrimary else cs.onSurfaceVariant, modifier = Modifier.padding(start = 3.dp))
            }
        }
    }
    if (emojiOpen) EmojiPanel(onPick = { onValueChange(value + it) }, onDelete = { onValueChange(dropLastCharacter(value)) })
}

/** Hold a message: Copy (any with words), Edit and Delete (mine). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MessageActions(text: String, canEdit: Boolean, canDelete: Boolean, onEdit: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            if (text.isNotBlank()) ActionRow(Icons.Rounded.ContentCopy, "Copy", cs.onSurface) {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
                android.widget.Toast.makeText(context, "Copied", android.widget.Toast.LENGTH_SHORT).show()
                onDismiss()
            }
            firstLink(text)?.let { link -> ActionRow(Icons.Rounded.Link, "Copy link", cs.onSurface) { copyText(context, link, "Link copied"); onDismiss() } }
            if (canEdit) ActionRow(Icons.Rounded.Edit, "Edit", cs.onSurface) { onDismiss(); onEdit() }
            if (canDelete) ActionRow(Icons.Rounded.DeleteOutline, "Delete for everyone", cs.error) { onDismiss(); onDelete() }
        }
    }
}

@Composable
private fun ActionRow(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 15.dp),
    ) {
        Icon(icon, null, tint = color)
        Text(label, fontSize = 16.sp, color = color, modifier = Modifier.padding(start = 18.dp))
    }
}

/** Delete one message: for both people, for good. */
@Composable
fun DeleteMessageDialog(onDelete: () -> Unit, onDismiss: () -> Unit, theirsFrom: String? = null) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete this message?") },
        // Theirs (user, 11 Dec 2026): off my side only, and they're told.
        text = { Text(if (theirsFrom != null) "It's removed from your chat. $theirsFrom will see that you deleted it."
                      else "It's deleted for both of you, for good — with its photo, video or voice note.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onDismiss(); onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A small round button inside the composer (attach, photo…). */
@Composable
fun ComposerButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.padding(start = 4.dp, bottom = 3.dp).size(44.dp).clip(CircleShape).clickable(enabled = enabled, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else .4f)) }
}

/** Something for the whole chat under the top bar (a request to accept, blocked…), with its buttons. */
@Composable
fun ChatNotice(text: String, modifier: Modifier = Modifier, buttons: @Composable RowScope.() -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerLow)
        .padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(text, fontSize = 14.sp, color = cs.onSurface)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = buttons)
    }
}

/**
 * A message's words: links underlined and tappable (they open in SyncUp's browser), and — while searching the chat —
 * the searched words marked.
 */
internal fun chatText(text: String, marked: String?, onLink: ((String) -> Unit)?, linkColor: Color, markBg: Color, markFg: Color): androidx.compose.ui.text.AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        append(text)
        if (onLink != null) for (r in findLinks(text)) {
            val url = linkUrl(text.substring(r))
            addLink(
                androidx.compose.ui.text.LinkAnnotation.Clickable(
                    tag = url,
                    styles = androidx.compose.ui.text.TextLinkStyles(
                        androidx.compose.ui.text.SpanStyle(color = linkColor, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
                    ),
                ) { onLink(url) },
                r.first, r.last + 1,
            )
        }
        val words = marked?.trim()?.split(Regex("\\s+"))?.filter { it.length >= 2 }.orEmpty()
        for (w in words) {
            var i = text.indexOf(w, ignoreCase = true)
            while (i >= 0) {
                addStyle(androidx.compose.ui.text.SpanStyle(background = markBg, color = markFg), i, i + w.length)
                i = text.indexOf(w, i + w.length, ignoreCase = true)
            }
        }
    }
