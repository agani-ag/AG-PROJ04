package com.agani.syncup.devices

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material3.Switch
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.about.AboutYou
import com.agani.syncup.browser.ui.BarIcon
import com.agani.syncup.browser.ui.EmptyState
import com.agani.syncup.live.Live
import com.agani.syncup.music.ToolTopBar
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

// ============================================================================ Tools → Remote
/**
 * Tools → Remote (user, 2–3 Dec 2026): the TVs signed in to this account with SyncUp open. One TV → its remote at
 * once. Sending text, links and files to a device is in Share and the browser's ⋮, not here.
 */
@Composable
fun DevicesScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var remote by remember { mutableStateOf<OtherDevice?>(null) }
    var autoOpened by rememberSaveable { mutableStateOf(false) }
    val tvs = MyDevices.online.filter { it.tv }
    LaunchedEffect(MyDevices.available) { if (MyDevices.available) MyDevices.roll() }
    // Just one TV: straight to its remote (once; Back comes here).
    LaunchedEffect(tvs.size) {
        if (!autoOpened && tvs.size == 1) {
            autoOpened = true
            remote = tvs.first()
        }
    }

    remote?.let { d ->
        BackHandler { remote = null }
        RemoteScreen(d, onBack = { remote = null })
        return
    }
    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        ToolTopBar("Remote", onBack) {
            if (MyDevices.available) BarIcon(Icons.Rounded.Refresh, "Look again") { MyDevices.roll() }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !AboutYou.signedIn -> EmptyState(Icons.Rounded.Tv, "Sign in to use the remote",
                    "Your phone controls SyncUp on your TV when both are signed in to the same account.")
                !MyDevices.available -> EmptyState(Icons.Rounded.Tv, "Connecting…",
                    if (Live.state == Live.State.OFF) "SyncUp Live isn't available right now. Please try again later." else null)
                tvs.isEmpty() -> EmptyState(Icons.Rounded.Tv, "Open SyncUp on your TV",
                    "Your TV shows up here while SyncUp is open on it, signed in to this account.",
                    action = "Look again", onAction = { MyDevices.roll() })
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    tvs.forEach { d ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cs.surfaceContainerLow)
                                .clickable(onClickLabel = "Open the remote") { remote = d }.padding(18.dp),
                        ) {
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Tv, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(30.dp))
                            }
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(d.name, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF16A34A)))
                                    Text("  SyncUp open", fontSize = 13.sp, color = cs.onSurfaceVariant)
                                }
                            }
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================ the remote
/**
 * The remote (user, 3 Dec 2026): arrows + OK (hold an arrow to keep moving), or swipe on a touch pad; Back, Home;
 * play / pause, previous, next; volume. Typing is live — every letter typed (or deleted) here shows on the TV at once,
 * into whatever box has the focus there; Enter on the keyboard presses Enter on the TV.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteScreen(device: OtherDevice, onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    var swipeMode by rememberSaveable { mutableStateOf(false) }
    val gone = MyDevices.online.none { it.dev == device.dev }
    var warned by remember { mutableStateOf(false) }

    // Same Wi-Fi: a straight line to the TV (no trip across the internet); through SyncUp Live otherwise.
    val live = MyDevices.online.firstOrNull { it.dev == device.dev } ?: device
    DisposableEffect(live.lan) {
        MyDevices.openDirect(live)
        onDispose { MyDevices.closeDirect() }
    }
    val direct = LocalLink.direct == device.dev

    /** Without a buzz (pointer moves): only says so once when it can't reach the TV. */
    fun quiet(ok: Boolean) {
        if (!ok && !warned) {
            warned = true
            Toast.makeText(context, "Not connected — check the internet.", Toast.LENGTH_SHORT).show()
        }
        if (ok) warned = false
    }
    fun sent(ok: Boolean) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        quiet(ok)
    }
    fun key(code: Int) = sent(MyDevices.key(device, code))

    // ---- the pointer (Swipe → Pointer): a cursor on the TV; remembered for next time
    val prefs = remember { context.getSharedPreferences("remote", android.content.Context.MODE_PRIVATE) }
    var pointer by remember { mutableStateOf(prefs.getBoolean("pointer", false)) }
    val pointerOn = swipeMode && pointer
    val pointerNow by rememberUpdatedState(pointerOn)
    var told by remember { mutableStateOf(false) }  // the TV was told "on"
    LaunchedEffect(pointerOn, MyDevices.available) {
        if (pointerOn || told) {
            told = pointerOn
            quiet(MyDevices.pointer(device, pointerOn))
        }
    }
    DisposableEffect(Unit) { onDispose { if (pointerNow) MyDevices.pointer(device, false) } }

    // ---- live typing: send what changed since the last send (letters added, or Backspaces), a moment after typing
    var typed by rememberSaveable { mutableStateOf("") }
    var shown by rememberSaveable { mutableStateOf("") }  // what the TV has from us
    LaunchedEffect(typed) {
        delay(if (direct) 30 else 120)
        val same = shown.commonPrefixWith(typed).length
        val deleted = shown.length - same
        val added = typed.substring(same)
        var ok = true
        if (deleted > 0) ok = MyDevices.delete(device, deleted)
        if (ok && added.isNotEmpty()) ok = MyDevices.type(device, added)
        if (ok) shown = typed
    }
    // Go: letters typed in the last moment first, then Enter on the TV; the box starts fresh for the next search.
    fun go() {
        val same = shown.commonPrefixWith(typed).length
        if (shown.length > same) MyDevices.delete(device, shown.length - same)
        if (typed.length > same) MyDevices.type(device, typed.substring(same))
        key(KeyEvent.KEYCODE_ENTER)
        shown = ""
        typed = ""
    }

    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        ToolTopBar(device.name, onBack, subtitle = when {
            gone -> "Not open right now"
            direct -> "Connected · same Wi-Fi"
            else -> "Connected"
        })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            SingleChoiceSegmentedButtonRow(Modifier.padding(top = 4.dp)) {
                SegmentedButton(selected = !swipeMode, onClick = { swipeMode = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Buttons") }
                SegmentedButton(selected = swipeMode, onClick = { swipeMode = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Swipe") }
            }

            if (swipeMode) {
                PointerSwitch(pointer) {
                    pointer = it
                    prefs.edit().putBoolean("pointer", it).apply()
                }
                if (pointer) {
                    PointerPad(
                        interval = if (direct) 16L else 40L,
                        onMove = { fx, fy -> quiet(MyDevices.pointerMove(device, fx, fy)) },
                        onScroll = { fx, fy, end -> quiet(MyDevices.scroll(device, fx, fy, end)) },
                        onClick = { long ->
                            haptics.performHapticFeedback(if (long) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
                            quiet(MyDevices.click(device, long))
                        },
                    )
                } else TouchPad(onKey = ::key)
            } else DPad(onKey = ::key)

            Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                PillKey(Icons.AutoMirrored.Rounded.ArrowBack, "Back") { key(KeyEvent.KEYCODE_BACK) }
                PillKey(Icons.Rounded.Home, "Home") { sent(MyDevices.home(device)) }
            }

            // Media and volume, side by side like a remote's lower half.
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(cs.surfaceContainer).padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Playback", fontSize = 12.sp, color = cs.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SmallKey(Icons.Rounded.SkipPrevious, "Previous") { key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
                        SmallKey(Icons.Rounded.PlayArrow, "Play or pause", strong = true) { key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
                        SmallKey(Icons.Rounded.SkipNext, "Next") { key(KeyEvent.KEYCODE_MEDIA_NEXT) }
                    }
                }
                Column(Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(cs.surfaceContainer).padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Volume", fontSize = 12.sp, color = cs.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SmallKey(Icons.AutoMirrored.Rounded.VolumeDown, "Volume down", repeat = true) { sent(MyDevices.volume(device, "down")) }
                        SmallKey(Icons.AutoMirrored.Rounded.VolumeOff, "Mute") { sent(MyDevices.volume(device, "mute")) }
                        SmallKey(Icons.AutoMirrored.Rounded.VolumeUp, "Volume up", repeat = true) { sent(MyDevices.volume(device, "up")) }
                    }
                }
            }

            // Live keyboard.
            OutlinedTextField(
                typed, { typed = it.take(500) },
                leadingIcon = { Icon(Icons.Rounded.Keyboard, null) },
                trailingIcon = {
                    if (typed.isNotEmpty()) BarIcon(Icons.Rounded.Close, "Clear it on the TV too") { typed = "" }
                },
                placeholder = { Text("Type — shows on the TV live", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 24.dp),
            )
        }
    }
}

/** The ring: four arrows (hold to keep moving) and OK in the middle. */
@Composable
private fun DPad(onKey: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.padding(top = 18.dp).size(270.dp).clip(CircleShape).background(cs.surfaceContainer).border(1.dp, cs.outlineVariant, CircleShape)) {
        ArrowKey(Icons.Rounded.KeyboardArrowUp, "Up", Modifier.align(Alignment.TopCenter).padding(top = 6.dp)) { onKey(KeyEvent.KEYCODE_DPAD_UP) }
        ArrowKey(Icons.Rounded.KeyboardArrowDown, "Down", Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)) { onKey(KeyEvent.KEYCODE_DPAD_DOWN) }
        ArrowKey(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Left", Modifier.align(Alignment.CenterStart).padding(start = 6.dp)) { onKey(KeyEvent.KEYCODE_DPAD_LEFT) }
        ArrowKey(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Right", Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)) { onKey(KeyEvent.KEYCODE_DPAD_RIGHT) }
        val ok = remember { MutableInteractionSource() }
        val pressed by ok.collectIsPressedAsState()
        Box(
            Modifier.align(Alignment.Center).size(110.dp).scale(if (pressed) .94f else 1f).clip(CircleShape).background(cs.primary)
                .clickable(interactionSource = ok, indication = androidx.compose.material3.ripple(), onClickLabel = "OK") { onKey(KeyEvent.KEYCODE_DPAD_CENTER) },
            contentAlignment = Alignment.Center,
        ) { Text("OK", color = cs.onPrimary, fontSize = 24.sp, fontWeight = FontWeight.SemiBold) }
    }
}

/** Swipe to move, tap for OK — like a touch-pad remote. */
@Composable
private fun TouchPad(onKey: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.padding(top = 18.dp).fillMaxWidth().aspectRatio(1.15f).clip(RoundedCornerShape(32.dp)).background(cs.surfaceContainer)
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(32.dp))
            .pointerInput(Unit) { detectTapGestures(onTap = { onKey(KeyEvent.KEYCODE_DPAD_CENTER) }) }
            .pointerInput(Unit) {
                var acc = Offset.Zero
                val step = 70.dp.toPx()
                detectDragGestures(onDragStart = { acc = Offset.Zero }) { change, drag ->
                    change.consume()
                    acc += drag
                    // Each [step] of movement is one arrow press, in the main direction.
                    while (abs(acc.x) >= step || abs(acc.y) >= step) {
                        if (abs(acc.x) >= abs(acc.y)) {
                            onKey(if (acc.x > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
                            acc = acc.copy(x = acc.x - step * kotlin.math.sign(acc.x))
                        } else {
                            onKey(if (acc.y > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP)
                            acc = acc.copy(y = acc.y - step * kotlin.math.sign(acc.y))
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text("Swipe to move · tap for OK", fontSize = 14.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** Swipe → "Pointer": a cursor on the TV instead of arrow moves. */
@Composable
private fun PointerSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainerLow)
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Icon(Icons.Rounded.Mouse, null, tint = cs.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("Pointer", fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text("A cursor on the TV, like a mouse", fontSize = 12.5.sp, color = cs.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

/** Pointer moves and scrolls collected between sends. */
private class PointerBatch {
    var move = Offset.Zero
    var scroll = Offset.Zero
    var scrollEnd = false
    var width = 1f
}

/**
 * The pointer's touch pad, like a laptop's: drag to move the cursor (faster swipes go further), tap to click, hold
 * to long-press, two fingers to scroll. Moves go out as shares of the pad's width: every frame on the same Wi-Fi,
 * 25 times a second through SyncUp Live.
 */
@Composable
private fun PointerPad(interval: Long, onMove: (Float, Float) -> Unit, onScroll: (Float, Float, Boolean) -> Unit, onClick: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val batch = remember { PointerBatch() }
    val every by rememberUpdatedState(interval)
    val move by rememberUpdatedState(onMove)
    val scroll by rememberUpdatedState(onScroll)
    val click by rememberUpdatedState(onClick)
    LaunchedEffect(Unit) {
        while (true) {
            delay(every)
            val w = batch.width
            if (batch.move != Offset.Zero) {
                val m = batch.move
                batch.move = Offset.Zero
                move(m.x / w, m.y / w)
            }
            if (batch.scroll != Offset.Zero || batch.scrollEnd) {
                val s = batch.scroll
                val end = batch.scrollEnd
                batch.scroll = Offset.Zero
                batch.scrollEnd = false
                scroll(s.x / w, s.y / w, end)
            }
        }
    }
    Box(
        Modifier.padding(top = 12.dp).fillMaxWidth().aspectRatio(1.15f).clip(RoundedCornerShape(32.dp)).background(cs.surfaceContainer)
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(32.dp))
            .onSizeChanged { batch.width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                val longMs = viewConfiguration.longPressTimeoutMillis
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    val start = first.uptimeMillis
                    var last = start
                    var total = Offset.Zero
                    var moving = false
                    var scrolling = false
                    var held = false
                    while (true) {
                        val event = if (!moving && !scrolling && !held) {
                            withTimeoutOrNull((longMs - (last - start)).coerceAtLeast(1L)) { awaitPointerEvent() }
                        } else awaitPointerEvent()
                        if (event == null) {  // held still: a long-press
                            held = true
                            click(true)
                            continue
                        }
                        val down = event.changes.filter { it.pressed }
                        if (down.isEmpty()) break
                        if (down.size >= 2) scrolling = true
                        val delta = down.fold(Offset.Zero) { acc, c -> acc + (c.position - c.previousPosition) } / down.size.toFloat()
                        val now = down.maxOf { it.uptimeMillis }
                        val dt = (now - last).coerceAtLeast(1L)
                        last = now
                        event.changes.forEach { it.consume() }
                        total += delta
                        if (!moving && !scrolling && !held && total.getDistance() > slop) moving = true
                        if (scrolling) batch.scroll += delta
                        else if (moving) {
                            // A little acceleration: slow for aiming, quick flicks cross the screen.
                            val speed = delta.getDistance() / dt / density  // dp per ms
                            batch.move += delta * (1f + ((speed - .25f) * 2f).coerceIn(0f, 2.5f))
                        }
                    }
                    if (scrolling) batch.scrollEnd = true
                    else if (!moving && !held) click(false)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text("Drag to move · tap to click\nHold for long-press · two fingers to scroll", fontSize = 14.sp, lineHeight = 21.sp,
            color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** An arrow on the ring: a press moves once, holding keeps moving. */
@Composable
private fun ArrowKey(icon: ImageVector, label: String, modifier: Modifier, onPress: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var down by remember { mutableStateOf(false) }
    Box(modifier.size(72.dp).clip(CircleShape).background(if (down) cs.surfaceContainerHighest else Color.Transparent).holdToRepeat({ down = it }, onPress),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, modifier = Modifier.size(44.dp))
    }
}

@Composable
private fun PillKey(icon: ImageVector, label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(52.dp).clip(RoundedCornerShape(26.dp)).background(cs.surfaceContainer)
            .clickable(onClickLabel = label, onClick = onClick).padding(horizontal = 22.dp),
    ) {
        Icon(icon, null, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SmallKey(icon: ImageVector, label: String, strong: Boolean = false, repeat: Boolean = false, onPress: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var down by remember { mutableStateOf(false) }
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .background(if (strong) cs.primaryContainer else if (down) cs.surfaceContainerHighest else Color.Transparent)
            .then(if (repeat) Modifier.holdToRepeat({ down = it }, onPress) else Modifier.clickable(onClickLabel = label, onClick = onPress)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (strong) cs.onPrimaryContainer else cs.onSurface, modifier = Modifier.size(26.dp)) }
}

/** Press once, then keep going while held (after a short pause), like a real remote's button. */
private fun Modifier.holdToRepeat(onDown: (Boolean) -> Unit, onPress: () -> Unit): Modifier = pointerInput(Unit) {
    kotlinx.coroutines.coroutineScope {
        awaitEachGesture {
            awaitFirstDown()
            onDown(true)
            onPress()
            val job: Job = launch {
                delay(420)
                while (true) {
                    onPress()
                    delay(110)
                }
            }
            do {
                val event = awaitPointerEvent()
            } while (event.changes.any { it.pressed })
            job.cancel()
            onDown(false)
        }
    }
}
