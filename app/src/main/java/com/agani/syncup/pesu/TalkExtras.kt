@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.agani.syncup.pesu

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.browser.ui.EmptyState
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Forward a message (user, 11 Dec 2026): pick up to 5 chats / group chats; it arrives there as an ordinary message —
 * no "Forwarded" mark — with the same photo, video or file (nothing is uploaded again).
 */
@Composable
internal fun ForwardSheet(m: PesuMessageDto, fromChat: Long?, fromGroup: Long?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val chats = remember { mutableStateListOf<Long>() }
    val groups = remember { mutableStateListOf<Long>() }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        Pesu.refresh(context)
        Pesu.refreshGroups(context)
    }
    val open = Pesu.chats.filter { it.state == "open" && !it.blocked && !it.peer.gone && (!it.locked || TalkLock.open) }
    WatchPresence(open.map { it.peer.code })
    val picked = chats.size + groups.size
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Forward to…", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (picked == 0) "Pick up to 5 chats" else "$picked of 5 picked", fontSize = 13.sp, color = cs.onSurfaceVariant)
                }
                Button(enabled = picked > 0 && !busy, onClick = {
                    busy = true
                    scope.launch {
                        val err = Pesu.forward(context, m, fromChat, fromGroup, chats.toList(), groups.toList())
                        busy = false
                        Toast.makeText(context, err ?: if (picked == 1) "Sent" else "Sent to $picked chats", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                }) { if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Send") }
            }
            Text(Pesu.preview(m), fontSize = 14.sp, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(cs.surfaceContainerLow).padding(horizontal = 12.dp, vertical = 8.dp))
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                if (open.isEmpty() && Pesu.groups.isEmpty()) item {
                    Text("No chats to send it to yet.", color = cs.onSurfaceVariant, modifier = Modifier.padding(20.dp))
                }
                if (open.isNotEmpty()) item { Section("Chats") }
                items(open, key = { "c${it.id}" }) { c ->
                    val on = c.id in chats
                    PickRow(c.peer.label, c.peer.syncId.takeIf { c.peer.name.isNotBlank() }, on, enabled = on || picked < 5, lead = { Avatar(c.peer, 40) }) {
                        if (on) chats.remove(c.id) else if (picked < 5) chats.add(c.id)
                    }
                }
                if (Pesu.groups.isNotEmpty()) item { Section("Group chats") }
                items(Pesu.groups, key = { "g${it.id}" }) { g ->
                    val on = g.id in groups
                    PickRow(g.name, "${g.onTalk} on Talk", on, enabled = on || picked < 5) {
                        if (on) groups.remove(g.id) else if (picked < 5) groups.add(g.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp))
}

@Composable
private fun PickRow(title: String, sub: String?, on: Boolean, enabled: Boolean, lead: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        if (lead != null) Box(Modifier.padding(end = 12.dp)) { lead() }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = cs.onSurface.copy(alpha = if (enabled) 1f else .45f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1)
        }
        Icon(if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (on) "Picked" else "Not picked",
            tint = if (on) cs.primary else cs.onSurfaceVariant.copy(alpha = if (enabled) 1f else .4f))
    }
}

/**
 * Search all of Talk (user, 11 Dec 2026): chats by name or Talk ID, group chats by name, and messages in every chat
 * and group chat (on the server; blocked people's left out). Tap a message to open its chat right at it.
 */
@Composable
internal fun TalkSearchPage(onBack: () -> Unit, onOpenChat: (Long, Long?) -> Unit, onOpenGroup: (Long, Long?) -> Unit,
                            onLocked: () -> Unit = {}) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var q by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<PesuSearchResponse?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(q) {
        val t = q.trim()
        // The Talk chat PIN typed here opens the locked chats (TalkLock) — nothing on screen says so.
        if (TalkLock.isPin(context, t) && (Pesu.chats + Pesu.requests).any { it.locked }) { TalkLock.open = true; onLocked(); return@LaunchedEffect }
        if (t.length < 2) { result = null; error = null; return@LaunchedEffect }
        delay(400)
        busy = true
        Pesu.search(context, t).onSuccess { result = it; error = null }.onFailure { error = it.message }
        busy = false
    }
    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Back", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).padding(end = 12.dp).heightIn(min = 46.dp).clip(RoundedCornerShape(23.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 14.dp),
            ) {
                Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                BasicTextField(
                    value = q, onValueChange = { q = it.take(100) }, singleLine = true,
                    textStyle = TextStyle(fontSize = 16.sp, color = cs.onSurface), cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (q.isEmpty()) Text("Search chats and messages", fontSize = 16.sp, color = cs.onSurfaceVariant)
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f).padding(start = 10.dp).focusRequester(focus),
                )
                if (q.isNotEmpty()) Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClickLabel = "Clear") { q = "" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Clear", tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
            }
        }
        val r = result
        WatchPresence(r?.chats.orEmpty().map { it.peer.code })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                q.trim().length < 2 -> EmptyState(Icons.Rounded.Search, "Search Talk", "Type 2 or more letters — a name, a Talk ID, or words from a message.")
                busy && r == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                error != null && r == null -> EmptyState(Icons.Rounded.Search, "Can't search right now", error)
                r != null && r.chats.isEmpty() && r.groups.isEmpty() && r.messages.isEmpty() ->
                    EmptyState(Icons.Rounded.Search, "Nothing found", "No chats or messages have \"${q.trim()}\".")
                r != null -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    // (the dots: everyone found, checked while the results show)
                    if (r.chats.isNotEmpty()) item { Section("Chats") }
                    items(r.chats, key = { "c${it.id}" }) { c ->
                        ResultRow(c.peer.label, c.peer.syncId, null, lead = { Avatar(c.peer, 40) }) { onOpenChat(c.id, null) }
                    }
                    if (r.groups.isNotEmpty()) item { Section("Group chats") }
                    items(r.groups, key = { "g${it.id}" }) { g ->
                        ResultRow(g.name, "${g.onTalk} on Talk", null) { onOpenGroup(g.id, null) }
                    }
                    if (r.messages.isNotEmpty()) item { Section("Messages") }
                    items(r.messages, key = { (if (it.group != null) "gm" else "cm") + it.id }) { f ->
                        val who = if (f.mine) "You: " else f.fromName.takeIf { it.isNotBlank() && f.group != null }?.let { "$it: " }.orEmpty()
                        val line = who + f.text.ifBlank { Pesu.kindWord(f.kind) ?: "Message" }
                        ResultRow(f.title, line, timeText(f.atMs), marked = q) {
                            if (f.group != null) onOpenGroup(f.group, f.id) else f.chat?.let { onOpenChat(it, f.id) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(title: String, line: String, time: String?, marked: String? = null, lead: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        if (lead != null) Box(Modifier.padding(end = 4.dp)) { lead() }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val shown = if (marked != null) com.agani.syncup.ui.chatText(line, marked, null, cs.primary, cs.tertiaryContainer, cs.onTertiaryContainer)
            else androidx.compose.ui.text.AnnotatedString(line)
            Text(shown, fontSize = 14.sp, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (time != null) Text(time, fontSize = 12.sp, color = cs.onSurfaceVariant)
    }
}


/** Who is on Talk right now — their phone has SyncUp open (SyncUp Live) — by Talk ID: the green dot everywhere a person
 *  shows (user, 11 Dec 2026). [agents] = a SyncUp Support agent or admin is online. */
internal object TalkPresence {
    val online = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
    var agents by mutableStateOf(false)

    suspend fun check(codes: Collection<String>) = kotlinx.coroutines.coroutineScope {
        codes.map { c -> async { c to (com.agani.syncup.live.Live.who("pesu:$c")?.isNotEmpty() == true) } }
            .awaitAll().forEach { (c, on) -> online[c] = on }
    }
}

/** Keeps [TalkPresence] fresh for [codes] (every 15 s) while this is on screen; nothing when Live is off. */
@Composable
internal fun WatchPresence(codes: List<String>, agents: Boolean = false) {
    val wanted = codes.filter { it.isNotBlank() }.distinct().sorted()
    val live = com.agani.syncup.live.Live.state
    LaunchedEffect(wanted, agents, live) {
        if (live != com.agani.syncup.live.Live.State.ON) {
            wanted.forEach { TalkPresence.online[it] = false }
            if (agents) TalkPresence.agents = false
            return@LaunchedEffect
        }
        while (true) {
            TalkPresence.check(wanted)
            if (agents) TalkPresence.agents = com.agani.syncup.live.Live.who("agents")?.isNotEmpty() == true
            delay(15_000)
        }
    }
}

/**
 * A photo, GIF or video message's bubble colour, taken from the picture itself (user, 11 Dec 2026: "dynamic,
 * matching" instead of blue). A tiny copy is averaged once and kept; until then a plain grey, never a blue flash.
 * Null for messages without a picture.
 */
@Composable
internal fun mediaTint(md: PesuMediaDto?): androidx.compose.ui.graphics.Color? {
    if (md == null || md.url.isBlank() || (md.kind != "image" && md.kind != "video")) return null
    val context = androidx.compose.ui.platform.LocalContext.current
    val key = md.url
    LaunchedEffect(key) {
        if (MediaTints.colours.containsKey(key)) return@LaunchedEffect
        val small = tintPictureUrl(md)
        val req = coil.request.ImageRequest.Builder(context).data(small).size(32).allowHardware(false).build()
        val result = coil.Coil.imageLoader(context).execute(req) as? coil.request.SuccessResult ?: return@LaunchedEffect
        val bmp = (result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
            ?: android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888).also {
                val d = result.drawable; d.setBounds(0, 0, 32, 32); d.draw(android.graphics.Canvas(it))
            }
        MediaTints.colours[key] = averageColour(bmp)
    }
    return MediaTints.colours[key] ?: androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh
}

private object MediaTints { val colours = androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.graphics.Color>() }

/** A 32-px still of the picture: Cloudinary makes one (first frame of a GIF or video); other links load as they are. */
private fun tintPictureUrl(md: PesuMediaDto): String {
    val i = md.url.indexOf("/upload/")
    if (i < 0) return md.url
    val rest = md.url.substring(i + 8)
    val still = md.kind == "video" || md.gif
    val path = if (still) rest.substringBeforeLast('.') + ".jpg" else rest
    return md.url.substring(0, i + 8) + (if (md.kind == "video") "so_0," else "") + "c_limit,w_32,h_32/" + path
}

/** The picture's average colour, kept out of the extremes so the bubble never looks like a hole or a glare. */
private fun averageColour(bmp: android.graphics.Bitmap): androidx.compose.ui.graphics.Color {
    var r = 0L; var g = 0L; var b = 0L; var n = 0L
    val px = IntArray(bmp.width * bmp.height)
    bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
    for (p in px) {
        if ((p ushr 24) < 128) continue
        r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF; n++
    }
    if (n == 0L) return androidx.compose.ui.graphics.Color(0xFF555555)
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.RGBToHSL((r / n).toInt(), (g / n).toInt(), (b / n).toInt(), hsl)
    hsl[2] = hsl[2].coerceIn(.18f, .82f)
    return androidx.compose.ui.graphics.Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
}
