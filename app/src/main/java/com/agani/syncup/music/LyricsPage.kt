package com.agani.syncup.music

import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.agani.syncup.browser.ui.BarIcon
import com.agani.syncup.home.TvMode
import com.agani.syncup.ui.theme.RingArea
import kotlinx.coroutines.delay

/** A Lyrics page's colours: its background, its words, and whether the background is light (dark bar icons). */
internal class LyricsLook(val background: Color, val words: Color) {
    val light: Boolean get() = background.luminance() > .5f
}

/** The song's cover colours (Light: a soft tint with deep words; Dark: near-black with the cover's colour). */
@Composable
internal fun rememberLyricsLook(artUri: Uri?, radio: Boolean = false): LyricsLook {
    val c = rememberCoverColors(artUri, radio)
    return remember(c.tile, c.solid) { LyricsLook(c.tile, c.solid) }
}

/** Lines light up this much ahead of where the song is: the eye reads a moment before the voice sings. */
private const val LEAD_MS = 150L

/** Lines fade in and out at the top and bottom edges instead of being cut off. */
private fun Modifier.fadeEdges(color: Color) = drawWithContent {
    drawContent()
    val h = 28.dp.toPx().coerceAtMost(size.height / 2)
    drawRect(Brush.verticalGradient(listOf(color, color.copy(alpha = 0f)), startY = 0f, endY = h), size = Size(size.width, h))
    drawRect(
        Brush.verticalGradient(listOf(color.copy(alpha = 0f), color), startY = size.height - h, endY = size.height),
        topLeft = Offset(0f, size.height - h), size = Size(size.width, h),
    )
}

/** The bottom navigation bar's height (px): the system's measure (Android 11+), or the app's / [dialog]'s window's. */
private fun navBarBottom(context: android.content.Context, dialog: android.view.Window?): Int {
    var c: android.content.Context? = context
    while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
    val activity = c as? android.app.Activity
    // Android 11+: the system's own measure of the screen, whatever window asks.
    val fromSystem = if (android.os.Build.VERSION.SDK_INT >= 30) {
        runCatching {
            (activity?.windowManager ?: dialog?.windowManager)?.currentWindowMetrics?.windowInsets
                ?.getInsets(android.view.WindowInsets.Type.navigationBars())?.bottom
        }.getOrNull() ?: 0
    } else 0
    val fromViews = listOfNotNull(activity?.window?.decorView, dialog?.decorView).maxOfOrNull { v ->
        androidx.core.view.ViewCompat.getRootWindowInsets(v)
            ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
    } ?: 0
    return maxOf(fromSystem, fromViews)
}

/**
 * The full Lyrics page (user, 5 Dec 2026): the song's lyrics in its cover colours, over everything. Timed lyrics
 * follow the song — the line playing is bright, the page keeps it a third of the way down; tap any line to go there
 * ([onSeek]; null — a party guest — can't). Scrolling by hand stops the following until "Back to now". Plain lyrics
 * scroll by hand. [controls]: the player's own buttons at the bottom. The screen stays on while the song plays.
 * Music's pages pass [musicKeys] (the volume keys go on into the boost, with its bar).
 */
@Composable
internal fun LyricsPage(
    title: String,
    subtitle: String,
    lyrics: Lyrics?,
    known: Boolean,
    look: LyricsLook,
    position: () -> Long,
    playing: Boolean,
    onSeek: ((Long) -> Unit)?,
    onClose: () -> Unit,
    musicKeys: Boolean = false,
    controls: @Composable () -> Unit,
) {
    // The gesture / button bar at the bottom: the screen behind may know it, but a dialog window can report none
    // (TransfersUi) and a sheet (Music's Now playing) none either — so the system and the app's windows are asked
    // too, and the largest is kept clear (the play button sat on the gesture bar, emulator 5 Dec 2026).
    val density = LocalDensity.current
    val context = LocalContext.current
    val behindBottom = WindowInsets.navigationBars.getBottom(density)
    val tv = remember { TvMode.isTv(context.applicationContext) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        val outerBottom = maxOf(behindBottom, remember(dialogWindow) { navBarBottom(context, dialogWindow) })
        SideEffect {
            val window = dialogWindow ?: return@SideEffect
            window.setDimAmount(0f)
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = look.light
                isAppearanceLightNavigationBars = look.light
            }
        }
        // Reading along: the screen doesn't go dark while the song plays.
        DisposableEffect(view, playing) {
            view.keepScreenOn = playing
            onDispose { view.keepScreenOn = false }
        }
        if (musicKeys) MusicVolumeKeys()
        val innerBottom = WindowInsets.safeDrawing.getBottom(density)
        val extra = with(density) { (outerBottom - innerBottom).coerceAtLeast(0).toDp() }
        RingArea(keepInside = false, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(look.background)) {
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = extra)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp)) {
                        BarIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Close lyrics", tint = look.words, onClick = onClose)
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(
                                title.ifBlank { "Lyrics" }, color = look.words, fontSize = if (tv) 20.sp else 16.sp, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (subtitle.isNotBlank()) {
                                Text(subtitle, color = look.words.copy(alpha = .7f), fontSize = if (tv) 16.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when {
                            lyrics == null -> if (known) NoLyrics(look, tv)
                            lyrics.timed -> TimedLyrics(lyrics, look, LyricsSize.page(tv), position, playing, onSeek)
                            else -> PlainLyrics(lyrics, look, LyricsSize.page(tv))
                        }
                    }
                    Box(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 12.dp)) { controls() }
                }
                if (musicKeys) MusicVolumeBar(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp))
            }
        }
    }
}

/** How big the lyrics are: the full page's, or the cover square's (Now playing). */
private class LyricsSize(val text: TextUnit, val rowPad: Dp, val sidePad: Dp, val chip: TextUnit) {
    companion object {
        fun page(tv: Boolean) = if (tv) LyricsSize(34.sp, 10.dp, 24.dp, 18.sp) else LyricsSize(24.sp, 8.dp, 24.dp, 14.sp)
        fun square(tv: Boolean) = if (tv) LyricsSize(24.sp, 6.dp, 18.dp, 15.sp) else LyricsSize(17.sp, 4.dp, 18.dp, 12.5.sp)
    }
}

/**
 * The lyrics in Now playing's square — its last page, after the cover and the waves (user, 5 Dec 2026): the same
 * lines following the song, smaller; tap a line to go there. The button at its top right opens the full Lyrics page
 * ([onFull]). There's no separate Lyrics button in Now playing (user, same day).
 */
@Composable
internal fun LyricsSquare(
    lyrics: Lyrics,
    look: LyricsLook,
    position: () -> Long,
    playing: Boolean,
    onSeek: ((Long) -> Unit)?,
    onFull: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tv = remember { TvMode.isTv(context.applicationContext) }
    val size = LyricsSize.square(tv)
    Box(modifier.clip(RoundedCornerShape(28.dp)).background(look.background)) {
        if (lyrics.timed) {
            TimedLyrics(lyrics, look, size, position, playing, onSeek)
        } else {
            PlainLyrics(lyrics, look, size, note = false)
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(10.dp).size(40.dp).clip(RoundedCornerShape(50))
                // Solid, so the lines scrolling past go under it, not through it.
                .background(look.words.copy(alpha = .14f).compositeOver(look.background))
                .clickable(role = Role.Button, onClickLabel = "Lyrics full screen", onClick = onFull),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.OpenInFull, "Lyrics full screen", tint = look.words, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun TimedLyrics(lyrics: Lyrics, look: LyricsLook, size: LyricsSize, position: () -> Long, playing: Boolean, onSeek: ((Long) -> Unit)?) {
    val list = rememberLazyListState()
    var current by remember(lyrics) { mutableIntStateOf(lyrics.lineAt(position() + LEAD_MS)) }
    var following by remember(lyrics) { mutableStateOf(true) }
    var placed by remember(lyrics) { mutableStateOf(false) }
    // Where the song is: often while it plays; now and then while paused (the seek bar can still move it).
    LaunchedEffect(lyrics, playing) {
        while (true) {
            current = lyrics.lineAt(position() + LEAD_MS)
            delay(if (playing) 100 else 300)
        }
    }
    // A finger moving the lyrics: the page stops following the song until "Back to now" (or a tapped line).
    LaunchedEffect(list, lyrics) {
        list.interactionSource.interactions.collect { if (it is DragInteraction.Start) following = false }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The playing line sits a third of the way down: the lines above it for context, the coming ones below.
        val top = maxHeight * .3f
        val bottom = maxHeight * .6f
        LaunchedEffect(current, following, lyrics) {
            if (!following) return@LaunchedEffect
            val target = current.coerceAtLeast(0)
            if (!placed) {
                list.scrollToItem(target)
                placed = true
            } else {
                list.animateScrollToItem(target)
            }
        }
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(start = size.sidePad, end = size.sidePad, top = top, bottom = bottom),
            modifier = Modifier.fillMaxSize().fadeEdges(look.background),
        ) {
            itemsIndexed(lyrics.lines) { i, line ->
                LyricRow(
                    line, now = i == current, look = look, size = size,
                    onClick = onSeek?.let { seek ->
                        {
                            seek(line.timeMs)
                            following = true
                        }
                    },
                )
            }
        }
        if (!following) {
            Text(
                "Back to now",
                color = look.background, fontSize = size.chip, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(50)).background(look.words)
                    .clickable(role = Role.Button) { following = true }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun LyricRow(line: LyricLine, now: Boolean, look: LyricsLook, size: LyricsSize, onClick: (() -> Unit)?) {
    val alpha by animateFloatAsState(if (now) 1f else .4f, tween(250), label = "lyric")
    val gap = line.text.isEmpty()
    Text(
        // A gap in the singing (an instrumental part).
        if (gap) "• • •" else line.text,
        color = look.words.copy(alpha = alpha),
        fontSize = if (gap) size.text * .8f else size.text,
        lineHeight = size.text * 1.3f,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Play from here", onClick = onClick) else Modifier)
            .padding(horizontal = 4.dp, vertical = size.rowPad),
    )
}

/** Plain lyrics: the words, scrolled by hand. [note]: say they aren't timed (the full page). */
@Composable
private fun PlainLyrics(lyrics: Lyrics, look: LyricsLook, size: LyricsSize, note: Boolean = true) {
    val text = size.text * .84f
    LazyColumn(
        contentPadding = PaddingValues(start = size.sidePad, end = size.sidePad, top = if (note) 12.dp else 56.dp, bottom = 32.dp),
        modifier = Modifier.fillMaxSize().fadeEdges(look.background),
    ) {
        if (note) {
            item {
                Text(
                    "These lyrics aren't timed — scroll along as you listen.",
                    color = look.words.copy(alpha = .6f), fontSize = size.chip * .95f, modifier = Modifier.padding(bottom = 16.dp),
                )
            }
        }
        itemsIndexed(lyrics.lines) { _, line ->
            if (line.text.isEmpty()) {
                Spacer(Modifier.height(size.rowPad * 2))
            } else {
                Text(line.text, color = look.words, fontSize = text, lineHeight = text * 1.35f, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun NoLyrics(look: LyricsLook, tv: Boolean) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(32.dp),
    ) {
        Icon(Icons.Rounded.Lyrics, null, tint = look.words.copy(alpha = .5f), modifier = Modifier.size(if (tv) 56.dp else 44.dp))
        Spacer(Modifier.height(14.dp))
        Text("No lyrics in this song", color = look.words, fontSize = if (tv) 22.sp else 17.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            "Lyrics show here when the song file carries them.",
            color = look.words.copy(alpha = .7f), fontSize = if (tv) 16.sp else 13.5.sp, textAlign = TextAlign.Center,
        )
    }
}

/**
 * The "Lyrics" button on the Party card: a small pill, only when the playing song's file has lyrics (user, 5 Dec 2026:
 * songs without lyrics don't show it); it opens the full Lyrics page. (Music's Now playing shows them in its square.)
 */
@Composable
internal fun LyricsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.clip(RoundedCornerShape(50)).background(container)
            .clickable(role = Role.Button, onClickLabel = "Show lyrics", onClick = onClick)
            .padding(start = 12.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Icon(Icons.Rounded.Lyrics, null, tint = content, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Lyrics", color = content, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
    }
}
