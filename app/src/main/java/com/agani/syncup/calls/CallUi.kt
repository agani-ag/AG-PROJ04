package com.agani.syncup.calls

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.Gravity
import android.view.TextureView
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.CallMissed
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.agani.syncup.pesu.Avatar
import com.agani.syncup.rtc.Rtc
import kotlinx.coroutines.delay
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import kotlin.math.roundToInt

private val GREEN = Color(0xFF16A34A)
private val RED = Color(0xFFDC2626)
private val BACK = Brush.verticalGradient(listOf(Color(0xFF1E293B), Color(0xFF0B1120)))

/** What's going on, in a few words; ticks while they talk. */
@Composable
internal fun callWords(c: TalkCall): String {
    c.end?.let { return it }
    c.note?.let { return it }
    if (!c.answered) return if (c.mine) "Ringing…" else if (c.video) "Incoming video call" else "Incoming voice call"
    if (!c.up) return if (c.startedAt > 0) "Reconnecting…" else "Connecting…"
    if (c.held) return "On hold: you're on a phone call"
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(c) { while (true) { now = SystemClock.elapsedRealtime(); delay(500) } }
    return clock(now - c.startedAt)
}

// ==================================================================================================== the call screen
@Composable
internal fun CallScreen(c: TalkCall, small: Boolean, onAnswer: (camera: Boolean) -> Unit, onCamera: (Boolean) -> Unit, onLeave: () -> Unit) {
    val far = c.farVideo?.takeIf { c.farCam && c.up }
    val cam = c.cam
    // Alone with my camera (it's ringing there): my own picture fills the screen.
    val mineBig = far == null && cam != null && !c.up && !c.over
    var bars by remember { mutableStateOf(true) }
    LaunchedEffect(bars, far != null) { if (bars && far != null) { delay(5_000); bars = false } }
    val show = bars || far == null || c.over

    // The middle of the picture of who it is, for the background's rings.
    var face by remember { mutableStateOf<Offset?>(null) }

    BoxWithConstraints(Modifier.fillMaxSize().background(BACK)) {
        val w = maxWidth
        val h = maxHeight
        if (far == null && !mineBig) CallSky(c.support, lively = !c.answered && !c.over, center = { face.takeIf { !small } }, Modifier.fillMaxSize())
        if (far != null) FarVideo(far, c.farFront, Modifier.fillMaxSize())
        if (mineBig) NearVideo(cam!!, c, Modifier.fillMaxSize())
        if (small) {
            if (far == null && !mineBig) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(c.peer.takeIf { c.name != "Talk" } ?: hidden, 56, dot = false)
                Text(callWords(c), color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(6.dp))
            }
            return@BoxWithConstraints
        }
        if (far != null) Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Show or hide the buttons") { bars = !bars })

        // ---- who, and how it goes
        AnimatedVisibility(show, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Column(Modifier.fillMaxWidth()
                .then(if (far != null || mineBig) Modifier.background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent))) else Modifier)
                .windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(48.dp)) {
                    if (!c.ringingHere && !c.over) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Back to SyncUp, the call goes on", onClick = onLeave),
                        contentAlignment = Alignment.Center) { Icon(Icons.Rounded.KeyboardArrowDown, "Back to SyncUp", tint = Color.White, modifier = Modifier.size(30.dp)) }
                    if (c.ringingHere) Silence(c.quiet, Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) { Calls.quiet(seen = true) }
                    if (far != null || mineBig) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(c.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(c.via, callWords(c)).joinToString(" · "), color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (far != null) Tags(c)
            }
        }
        if (far == null && !mineBig) Column(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = if (h < 480.dp) 14.dp else h * 0.1f)
            .padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val size = if (h < 480.dp) 64 else 116
            c.via?.let {
                From(it, c.support)
                Spacer(Modifier.height(if (h < 480.dp) 12.dp else 34.dp))
            }
            Box(Modifier.onGloballyPositioned { face = it.boundsInRoot().center }, contentAlignment = Alignment.Center) {
                if (!c.answered && !c.over) Waves(size)
                Box(Modifier.border(3.dp, Color.White.copy(alpha = 0.22f), CircleShape).padding(3.dp)) { Avatar(c.peer.takeIf { c.name != "Talk" } ?: hidden, size, dot = false) }
            }
            Spacer(Modifier.height(if (h < 480.dp) 10.dp else 26.dp))
            Text(c.name, color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(callWords(c), color = Color.White.copy(alpha = 0.8f), fontSize = 17.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
            Tags(c)
        }

        // ---- my own picture, in a corner; it can be moved out of the way
        if (cam != null && !mineBig && !c.over) {
            val nw = 104.dp
            val nh = 148.dp
            var x by remember { mutableFloatStateOf(0f) }
            var y by remember { mutableFloatStateOf(0f) }
            val d = LocalDensity.current
            val left = with(d) { -(w - nw - 24.dp).toPx() }
            val down = with(d) { (h - nh - 220.dp).toPx().coerceAtLeast(0f) }
            NearVideo(cam, c, Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 84.dp, end = 12.dp)
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .pointerInput(left, down) { detectDragGestures { change, by -> change.consume(); x = (x + by.x).coerceIn(left, 0f); y = (y + by.y).coerceIn(0f, down) } }
                .size(nw, nh).clip(RoundedCornerShape(16.dp)).semantics { contentDescription = "Your camera" })
        }

        // ---- the buttons
        AnimatedVisibility(show && !c.over, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Box(Modifier.fillMaxWidth()
                .then(if (far != null || mineBig) Modifier.background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))) else Modifier)
                .windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 30.dp, bottom = 26.dp), contentAlignment = Alignment.Center) {
                if (c.ringingHere) Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    CallButton(Icons.Rounded.CallEnd, "Decline", RED, Color.White, big = true) { Calls.hangUp() }
                    if (c.video) CallButton(Icons.Rounded.Call, "Voice only", Color.White.copy(alpha = 0.16f), Color.White, big = true) { onAnswer(false) }
                    CallButton(if (c.video) Icons.Rounded.Videocam else Icons.Rounded.Call, "Answer", GREEN, Color.White, big = true) { onAnswer(c.video) }
                } else Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(if (cam != null) 6.dp else 14.dp)) {
                    RouteButton()
                    // In a voice call the camera being off is nothing special: no "switched off" look.
                    Toggle(if (cam != null || !c.video) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff, "Camera", cam != null || !c.video) { onCamera(cam == null) }
                    Toggle(if (c.micOn) Icons.Rounded.Mic else Icons.Rounded.MicOff, if (c.micOn) "Mute" else "Muted", c.micOn) { Calls.setMic(!c.micOn) }
                    if (cam != null) CallButton(Icons.Rounded.Cameraswitch, "Flip", Color.White.copy(alpha = 0.16f), Color.White, enabled = !c.camBusy) { Calls.flip() }
                    CallButton(Icons.Rounded.CallEnd, "Hang up", RED, Color.White) { Calls.hangUp() }
                }
            }
        }
    }
}

/** Which kind of call it is: from Talk, or with SyncUp Support (in its blue, with the headset). */
@Composable
private fun From(name: String, support: Boolean) =
    Row(Modifier.clip(CircleShape).background(if (support) Color(0xFF2563EB) else Color.White.copy(alpha = 0.16f)).padding(start = 12.dp, end = 15.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(if (support) Icons.Rounded.SupportAgent else Icons.Rounded.Forum, null, tint = Color.White, modifier = Modifier.size(17.dp))
        Text(name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(start = 7.dp))
    }

/** In the corner while it rings: the ring off with one tap, the same as a volume key. */
@Composable
private fun Silence(done: Boolean, modifier: Modifier, onClick: () -> Unit) =
    Row(modifier.height(40.dp).clip(CircleShape).background(if (done) Color.Black.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.18f))
        .clickable(enabled = !done, role = Role.Button, onClickLabel = "Turn the ring off", onClick = onClick).padding(start = 12.dp, end = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.NotificationsOff, null, tint = Color.White.copy(alpha = if (done) 0.75f else 1f), modifier = Modifier.size(19.dp))
        Text(if (done) "Ring is off" else "Silence", color = Color.White.copy(alpha = if (done) 0.75f else 1f), fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 7.dp))
    }

/** A locked chat's call doesn't say who it is. */
private val hidden = com.agani.syncup.pesu.PesuPersonDto(code = "", name = "Talk")

@Composable
private fun Tags(c: TalkCall) {
    if (!c.up || c.over) return
    val context = LocalContext.current
    // Which internet this phone is using, looked at now and then (it can change during a call).
    var mobile by remember { mutableStateOf(Rtc.onMobileData(context)) }
    LaunchedEffect(Unit) { while (true) { delay(3_000); mobile = Rtc.onMobileData(context) } }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(listOfNotNull(if (c.weak) "Weak connection" else null, if (mobile) "Mobile data" else "Wi-Fi",
            c.relayed?.let { if (it) "Through the call relay" else "Direct" }).joinToString(" · "),
            color = if (c.weak) Color(0xFFFBBF24) else Color.White.copy(alpha = 0.75f), fontSize = 12.5.sp)
        if (!c.farMic) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 12.dp, vertical = 5.dp)) {
            Icon(Icons.Rounded.MicOff, null, tint = Color.White, modifier = Modifier.size(15.dp))
            Text("${c.name} is muted", color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun Waves(size: Int) {
    val t by rememberInfiniteTransition(label = "ring").animateFloat(0f, 1f, infiniteRepeatable(tween(2_400, easing = LinearEasing), RepeatMode.Restart), label = "ring")
    // Two, one behind the other.
    for (late in 0..1) Box(Modifier.size(size.dp).graphicsLayer {
        val k = (t + late * 0.5f) % 1f
        scaleX = 1f + k * 0.6f; scaleY = scaleX; alpha = (1f - k) * 0.24f
    }.clip(CircleShape).background(Color.White))
}

@Composable
private fun CallButton(icon: ImageVector, label: String, back: Color, tint: Color, big: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val s = if (big) 68.dp else 58.dp
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(if (big) 84.dp else 62.dp)) {
        Box(Modifier.size(s).clip(CircleShape).background(back).clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(if (big) 30.dp else 26.dp))
        }
        Text(label, color = Color.White, fontSize = 12.5.sp, maxLines = 1, modifier = Modifier.padding(top = 7.dp))
    }
}

/** White with a dark icon when it's on, dim when it's off. */
@Composable
private fun Toggle(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) =
    CallButton(icon, label, if (on) Color.White.copy(alpha = 0.16f) else Color.White, if (on) Color.White else Color(0xFF0F172A), onClick = onClick)

private fun icon(r: CallRoute): ImageVector = when (r) {
    CallRoute.EARPIECE -> Icons.Rounded.PhoneInTalk
    CallRoute.SPEAKER -> Icons.AutoMirrored.Rounded.VolumeUp
    CallRoute.WIRED -> Icons.Rounded.Headset
    CallRoute.BLUETOOTH -> Icons.Rounded.Bluetooth
}

/** Speaker on / off; with a headset too, a small list to choose from. */
@Composable
private fun RouteButton() {
    val a = Calls.audio
    var open by remember { mutableStateOf(false) }
    val loud = a.route == CallRoute.SPEAKER
    Box {
        CallButton(icon(if (a.routes.size <= 2) CallRoute.SPEAKER else a.route), if (a.routes.size <= 2) "Speaker" else a.route.label,
            if (loud) Color.White else Color.White.copy(alpha = 0.16f), if (loud) Color(0xFF0F172A) else Color.White, enabled = a.routes.size > 1) {
            if (a.routes.size == 2) a.pick(a.routes.first { it != a.route }) else open = true
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            a.routes.forEach { r ->
                DropdownMenuItem(text = { Text(r.label, fontWeight = if (r == a.route) FontWeight.SemiBold else FontWeight.Normal) },
                    leadingIcon = { Icon(icon(r), null, tint = if (r == a.route) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = { open = false; a.pick(r) })
            }
        }
    }
}

// ==================================================================================================== the pictures
/** Their picture: fills the screen when it's the same way up, otherwise all of it is shown; their front camera like a
 *  mirror, the way they see it themselves. */
@Composable
private fun FarVideo(track: VideoTrack, mirror: Boolean, modifier: Modifier) {
    var view by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    AndroidView(modifier = modifier, factory = { ctx ->
        val r = SurfaceViewRenderer(ctx).apply {
            init(Rtc.egl.eglBaseContext, null)
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL, RendererCommon.ScalingType.SCALE_ASPECT_FIT)
            setEnableHardwareScaler(true)
        }
        view = r
        FrameLayout(ctx).apply { addView(r, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)) }
    }, update = { view?.setMirror(mirror) }, onRelease = { view?.release(); view = null })
    Sink(track, view)
}

/** My camera: a plain view that can be rounded and moved; the front camera like a mirror. */
@Composable
private fun NearVideo(track: VideoTrack, c: TalkCall, modifier: Modifier) {
    var view by remember { mutableStateOf<CameraView?>(null) }
    AndroidView(modifier = modifier, factory = { CameraView(it) { c.tilt }.also { v -> view = v } }, update = { it.mirror(c.front) }, onRelease = { it.end(); view = null })
    Sink(track, view)
}

@Composable
private fun Sink(track: VideoTrack, to: VideoSink?) {
    DisposableEffect(track, to) {
        if (to != null) runCatching { track.addSink(to) }
        onDispose { if (to != null) runCatching { track.removeSink(to) } }
    }
}

/** [tilt]: what was added to the picture's rotation for the other side; on my own screen it's taken back. */
private class CameraView(context: Context, private val tilt: () -> Int) : TextureView(context), VideoSink, TextureView.SurfaceTextureListener {
    private val eye = EglRenderer("call-near").apply { init(Rtc.egl.eglBaseContext, EglBase.CONFIG_PLAIN, GlRectDrawer()) }
    private var ended = false

    init { surfaceTextureListener = this }

    fun mirror(on: Boolean) = eye.setMirror(on)
    fun end() { if (!ended) { ended = true; eye.release() } }

    override fun onFrame(frame: VideoFrame) = eye.onFrame(frame.turned(-tilt()))
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (b > t) eye.setLayoutAspectRatio((r - l).toFloat() / (b - t))
    }

    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) { if (!ended) eye.createEglSurface(s) }
    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
        if (!ended) {
            // Android takes the picture away when this returns: wait until nothing draws on it any more.
            val done = java.util.concurrent.CountDownLatch(1)
            eye.releaseEglSurface { done.countDown() }
            runCatching { done.await(500, java.util.concurrent.TimeUnit.MILLISECONDS) }
        }
        return true
    }
}

// ==================================================================================================== in SyncUp
/** SyncUp's own screens, with a green strip on top while a call goes on behind them: tap it to go back to the call. */
@Composable
fun WithCallStrip(content: @Composable BoxScope.() -> Unit) {
    val c = Calls.now?.takeIf { !it.over }
    Column(Modifier.fillMaxSize()) {
        if (c != null) CallStrip(c)
        Box(Modifier.weight(1f).fillMaxWidth().then(if (c != null) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier), content = content)
    }
}

@Composable
private fun CallStrip(c: TalkCall) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().background(GREEN).clickable(role = Role.Button, onClickLabel = "Back to the call") { runCatching { context.startActivity(CallActivity.show(context, c.takeIf { it.ringingHere })) } }
        .windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(if (c.video) Icons.Rounded.Videocam else Icons.Rounded.Call, null, tint = Color.White, modifier = Modifier.size(17.dp))
        Text(listOfNotNull(c.name, c.via, callWords(c)).joinToString(" · "), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp))
    }
}

/** A finished call in a chat; tap to call again. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CallCard(line: CallLine.Sent, mine: Boolean, fg: Color, onCall: () -> Unit, onLongPress: (() -> Unit)? = null) {
    val missed = line.missed(mine)
    val cs = MaterialTheme.colorScheme
    Row(Modifier.width(236.dp).clip(RoundedCornerShape(14.dp))
        .combinedClickable(onClickLabel = if (line.video) "Video call" else "Voice call", onLongClickLabel = "Message options", onLongClick = onLongPress, onClick = onCall)
        .padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(if (missed) cs.error.copy(alpha = 0.16f) else fg.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(if (missed) Icons.Rounded.CallMissed else if (line.video) Icons.Rounded.Videocam else if (line.talked) Icons.Rounded.Call else Icons.AutoMirrored.Rounded.CallMade, null,
                tint = if (missed) cs.error else fg, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(CallLine.title(line, mine), color = fg, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
            Text(if (missed) "Tap to call back" else line.how, color = fg.copy(alpha = 0.75f), fontSize = 13.sp)
        }
    }
}
