package com.agani.syncup.chat

import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Shortcut
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.agani.syncup.browser.ui.BarIcon
import com.agani.syncup.browser.ui.EmptyState
import com.agani.syncup.calls.CallActivity
import com.agani.syncup.calls.CallCard
import com.agani.syncup.calls.CallLine
import com.agani.syncup.calls.Calls
import com.agani.syncup.calls.SUPPORT_CODE
import com.agani.syncup.music.ToolTopBar
import com.agani.syncup.pesu.PesuPersonDto
import com.agani.syncup.ui.ChatAvatar
import com.agani.syncup.ui.ChatBubble
import com.agani.syncup.ui.ChatComposer
import com.agani.syncup.ui.ChatDateChip
import com.agani.syncup.ui.ChatTopBar
import com.agani.syncup.ui.ComposerButton
import com.agani.syncup.ui.DeleteMessageDialog
import com.agani.syncup.ui.MessageActions
import com.agani.syncup.ui.SendState
import com.agani.syncup.ui.TypingBubble
import com.agani.syncup.ui.chatDay
import com.agani.syncup.ui.chatSameDay
import com.agani.syncup.ui.chatTime
import com.agani.syncup.ui.sameRun
import com.agani.syncup.ui.stillBefore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar

/** A Cloudinary picture at a light size for the bubble (the viewer loads a bigger one). */
private fun sized(url: String, side: Int): String {
    val i = url.indexOf("/upload/")
    return if (i < 0) url else url.substring(0, i + 8) + "c_limit,w_$side,h_$side,q_auto,f_auto/" + url.substring(i + 8)
}

/** "Active now", "typing…", "Last seen 5 min ago". */
private fun presence(typing: Boolean, online: Boolean, lastSeenMs: Long): String? = when {
    typing -> "typing…"
    online -> "Active now"
    lastSeenMs > 0 -> "Last seen " + DateUtils.getRelativeTimeSpanString(lastSeenMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    else -> null
}

/** Asks for new messages every [everyMs] while the screen is shown, and at once on a chat push. */
@Composable
private fun Polling(everyMs: Long, refresh: suspend () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                refresh()
                // SyncUp Live connected: it says at once when something changes, so look much less often.
                delay(if (com.agani.syncup.live.Live.state == com.agani.syncup.live.Live.State.ON) maxOf(everyMs * 6, 30_000) else everyMs)
            }
        }
    }
    // Only while it's in front: fetching marks their messages read, which mustn't happen while nobody looks.
    LaunchedEffect(ChatEvents.pings) { if (ChatEvents.pings > 0 && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) refresh() }
}

// ============================================================================================== the conversation
/** A row in the chat, oldest first: a message from the server, or mine still on its way. */
private class ChatRowItem(val key: String, val mine: Boolean, val atMs: Long, val msg: ChatMessageDto?, val pending: ChatConversation.Pending?)

private fun initialsOf(name: String) = com.agani.syncup.ui.initials(name, empty = "")

/**
 * One chat: the person's own with support (title "Chat with admin"), or an agent's with one person. Live over SyncUp
 * Live (user, 3 Dec 2026): their messages, ✓✓ and typing arrive at once; mine shows the moment it's sent. Older
 * pages on scrolling to the top, pictures (when the server can take them).
 */
@Composable
fun ChatThreadScreen(conv: ChatConversation, title: String, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable { mutableStateOf("") }
    var viewing by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    var acting by remember { mutableStateOf<ChatMessageDto?>(null) }  // held: Copy / Edit / Delete
    var editing by remember { mutableStateOf<ChatMessageDto?>(null) }
    var deleting by remember { mutableStateOf<ChatMessageDto?>(null) }
    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_LONG).show()

    // Seen here: its notification goes (and the app icon's count), even if the notification wasn't tapped.
    // Only while it's in front: left in the background, a new message still notifies.
    val inFront = com.agani.syncup.ui.rememberInFront()
    LaunchedEffect(conv.messages.size, inFront) { if (inFront) com.agani.syncup.push.ChatNotices.clearChat(context, (conv.target ?: 0L).toInt()) }
    // The chat on screen gets SyncUp Live's messages, ✓✓ and typing straight away.
    DisposableEffect(conv) {
        ChatEvents.open = conv
        onDispose {
            if (ChatEvents.open === conv) ChatEvents.open = null
            conv.stopTyping()
        }
    }
    Polling(4_000) { conv.refresh() }

    val typing = stillBefore(conv.typingUntil)
    val rows = conv.messages.map { ChatRowItem(conv.rowKey(it), conv.isMine(it), it.createdAtMs, it, null) } +
        conv.pending.map { ChatRowItem("p${it.key}", true, it.atMs, null, it) }
    // Newest at the bottom: something new (or their typing) scrolls there when we're near it.
    LaunchedEffect(rows.lastOrNull()?.key, typing) { if (list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0) }
    // Scrolled to the oldest shown: fetch the page before it.
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
            .collect { (last, total) -> if (last != null && total > 0 && last >= total - 2 && conv.hasMore) conv.loadOlder() }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val caption = draft
            draft = ""
            conv.sendPicture(uri, caption)?.let { toast(it); if (draft.isEmpty()) draft = caption }
        }
    }

    // My own chat: support is "Active now" while an agent or an admin has SyncUp / the console open (SyncUp Live,
    // asked every 15 s), or the server says one has this chat open.
    var supportOnline by remember { mutableStateOf(false) }
    if (conv.target == null) LaunchedEffect(com.agani.syncup.live.Live.state) {
        supportOnline = false
        while (com.agani.syncup.live.Live.state == com.agani.syncup.live.Live.State.ON) {
            supportOnline = com.agani.syncup.live.Live.who("agents")?.isNotEmpty() == true
            delay(15_000)
        }
    }
    val p = conv.person
    val subtitle = when {
        typing -> "typing…"
        conv.target == null -> if (conv.otherOnline || supportOnline) "Active now" else null
        else -> presence(false, p?.online == true, p?.lastSeenMs ?: 0)
    }

    /** Call them, or say why not (user, 1 Jan 2027: calls with support — the person, or anyone for a support agent). */
    fun ring(video: Boolean) {
        val can = conv.calls
        when {
            Calls.busy -> runCatching { context.startActivity(CallActivity.show(context)) }
            can == null -> toast("Calls are switched off right now.")
            !can.ok -> toast(can.why)
            else -> {
                val who = if (conv.target == null) PesuPersonDto(code = SUPPORT_CODE, shown = title, name = title)
                    else PesuPersonDto(code = "acct${conv.target}", shown = p?.email.orEmpty(), name = p?.name?.ifBlank { null } ?: p?.email ?: title)
                runCatching { context.startActivity(CallActivity.call(context, conv.target ?: 0L, who, video, support = true)) }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        ChatTopBar(
            title = if (conv.target == null) title else p?.name?.takeIf { it.isNotBlank() } ?: title,
            subtitle = subtitle, highlight = typing, onBack = onBack,
            avatar = {
                if (conv.target == null) ChatAvatar(icon = Icons.Rounded.SupportAgent, color = cs.primary, fg = cs.onPrimary, online = conv.otherOnline || supportOnline)
                else ChatAvatar(initials = initialsOf(p?.name ?: ""), color = Color(AVATAR[((p?.id ?: 0L) % AVATAR.size).toInt()]),
                    fg = Color.White, online = p?.online == true)
            },
        ) {
            conv.calls?.takeIf { !com.agani.syncup.home.TvMode.isTv(context) }?.let { can ->  // a TV has no microphone
                val dim = cs.onSurface.copy(alpha = if (can.ok) 1f else 0.38f)
                BarIcon(Icons.Rounded.Videocam, "Video call", tint = dim) { ring(true) }
                BarIcon(Icons.Rounded.Call, "Voice call", tint = dim) { ring(false) }
            }
            Box {
                BarIcon(Icons.Rounded.MoreVert, "More") { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    remember { com.agani.syncup.ui.ChatPrefs.load(context) }
                    DropdownMenuItem(
                        text = { Text("Enter to send") },
                        leadingIcon = { androidx.compose.material3.Checkbox(checked = com.agani.syncup.ui.ChatPrefs.enterToSend, onCheckedChange = null) },
                        onClick = { com.agani.syncup.ui.ChatPrefs.setEnterToSend(context, !com.agani.syncup.ui.ChatPrefs.enterToSend) },
                    )
                    if (conv.target != null && conv.messages.isNotEmpty()) DropdownMenuItem(
                        text = { Text("Clear chat", color = cs.error) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteSweep, null, tint = cs.error) },
                        onClick = { menu = false; confirmClear = true },
                    )
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !conv.loaded && conv.error != null -> EmptyState(Icons.Rounded.ErrorOutline, "Can't open the chat", conv.error,
                    action = "Try again", onAction = { scope.launch { conv.refresh() } })
                !conv.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                rows.isEmpty() && !typing -> EmptyState(
                    if (conv.target == null) Icons.Rounded.SupportAgent else Icons.Rounded.Forum,
                    if (conv.target == null) "Chat with the SyncUp team" else "No messages yet",
                    if (conv.target == null) "Ask anything or tell us what isn't working. You can send a photo too."
                    else "Your first message shows in ${p?.name ?: "their"}'s Chat.",
                )
                else -> {
                    // Newest first in a bottom-anchored list; a date chip where the day changes.
                    val shown = rows.asReversed()
                    LazyColumn(
                        state = list, reverseLayout = true, modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        if (typing) item(key = "typing") { TypingBubble(modifier = Modifier.animateItem()) }
                        items(shown.size, key = { shown[it].key }) { i ->
                            val r = shown[i]
                            val older = shown.getOrNull(i + 1)
                            val newer = shown.getOrNull(i - 1)
                            val m = r.msg
                            val pd = r.pending
                            val img = m?.image?.takeIf { it.url.isNotBlank() }
                            val call = if (img == null) CallLine.parse(m?.body) else null  // a finished call
                            Column(Modifier.animateItem()) {
                                if (older == null || !chatSameDay(older.atMs, r.atMs)) ChatDateChip(chatDay(r.atMs))
                                ChatBubble(
                                    text = if (call != null) "" else m?.body ?: pd?.text.orEmpty(),
                                    mine = r.mine,
                                    time = chatTime(r.atMs),
                                    firstOfRun = older == null || !sameRun(older.mine, older.atMs, r.mine, r.atMs),
                                    lastOfRun = newer == null || !sameRun(newer.mine, newer.atMs, r.mine, r.atMs),
                                    state = when {
                                        pd != null -> if (pd.failed) SendState.FAILED else SendState.SENDING
                                        r.mine && m != null -> if (m.id <= conv.readUpto) SendState.READ else SendState.SENT
                                        else -> null
                                    },
                                    by = m?.by?.takeIf { conv.target != null && it.isNotBlank() && m.sender == "admin" },
                                    onRetry = if (pd != null) { { scope.launch { conv.retry(pd) } } } else null,
                                    edited = m?.edited == true,
                                    onLongPress = if (m != null) { { acting = m } } else null,
                                    media = { fg ->
                                        if (call != null) CallCard(call, r.mine, fg, onCall = { ring(call.video) }, onLongPress = { acting = m })
                                        else if (img != null) {
                                            val ratio = if ((img.width ?: 0) > 0 && (img.height ?: 0) > 0) img.width!!.toFloat() / img.height!! else 1f
                                            AsyncImage(
                                                model = sized(img.url, 600), contentDescription = "Photo", contentScale = ContentScale.Crop,
                                                modifier = Modifier.width(240.dp).aspectRatio(ratio.coerceIn(0.5f, 2f)).clickable { viewing = img.url },
                                            )
                                        }
                                    },
                                )
                            }
                        }
                        if (conv.loadingOlder) item(key = "older") {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
                        }
                    }
                }
            }
        }

        if (conv.sendingPicture) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text("Sending the picture…", fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
        ChatComposer(
            value = draft,
            onValueChange = {
                draft = it
                if (it.isNotBlank()) scope.launch { conv.typed() } else conv.stopTyping()
            },
            onSend = {
                val text = draft.trim()
                val changing = editing
                if (changing != null) {
                    editing = null
                    draft = ""
                    scope.launch { conv.edit(changing, text)?.let { toast(it) } }
                } else if (text.isNotEmpty()) {
                    draft = ""
                    val queued = conv.queue(text)  // on screen at once
                    scope.launch { conv.deliver(queued) }
                    scope.launch { list.animateScrollToItem(0) }
                }
            },
            editing = editing != null,
            onCancelEdit = { editing = null; draft = "" },
            enabled = conv.loaded,
            leading = {
                if (conv.imagesReady) ComposerButton(Icons.Rounded.AddPhotoAlternate, "Send a picture", enabled = conv.loaded && !conv.sendingPicture) {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } else Spacer(Modifier.width(12.dp))
            },
        )
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear this chat?") },
        text = { Text("Every message and picture is deleted, for ${p?.name ?: "them"} too. This can't be undone.") },
        confirmButton = {
            TextButton(onClick = {
                confirmClear = false
                scope.launch { conv.clear()?.let { toast(it) } }
            }) { Text("Clear chat", color = cs.error) }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
    acting?.let { m ->
        MessageActions(
            text = m.body, canEdit = conv.isMine(m) && m.body.isNotBlank() && CallLine.parse(m.body) == null, canDelete = conv.isMine(m),
            onEdit = { editing = m; draft = m.body }, onDelete = { deleting = m }, onDismiss = { acting = null },
        )
    }
    deleting?.let { m -> DeleteMessageDialog(onDelete = { scope.launch { conv.delete(m)?.let { toast(it) } } }, onDismiss = { deleting = null }) }
    viewing?.let { url -> PictureViewer(url) { viewing = null } }
}

/** A picture full screen: pinch to zoom, × to close. */
@Composable
fun PictureViewer(url: String, onClose: () -> Unit) = PictureViewer(url, onClose, gif = false)

/**
 * A picture full screen (pinch to zoom). [gif]: it moves — a GIF picture, or with [video] a looping silent MP4. [onForward]:
 * a Forward button at the top right (Talk, user 11 Dec 2026).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PictureViewer(url: String, onClose: () -> Unit, gif: Boolean, video: Boolean = false, ratio: Float = 1f, onForward: (() -> Unit)? = null) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            var scale by remember { mutableStateOf(1f) }
            var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
            val zoom = rememberTransformableState { z, pan, _ ->
                scale = (scale * z).coerceIn(1f, 5f)
                offset = if (scale > 1f) offset + pan else androidx.compose.ui.geometry.Offset.Zero
            }
            val zoomed = Modifier.fillMaxSize().transformable(zoom, canPan = { scale > 1f })
                .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }
            when {
                gif && video -> Box(zoomed, contentAlignment = Alignment.Center) {
                    com.agani.syncup.ui.GifVideo(url, Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(0.3f, 3f)), badge = false)
                }
                gif -> com.agani.syncup.ui.AnimatedGif(url, zoomed, badge = false)
                else -> AsyncImage(model = sized(url, 2000), contentDescription = "Photo", contentScale = ContentScale.Fit, modifier = zoomed)
            }
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                BarIcon(Icons.Rounded.Close, "Close", tint = Color.White, onClick = onClose)
                Spacer(Modifier.weight(1f))
                if (onForward != null) BarIcon(Icons.Rounded.Shortcut, "Forward", tint = Color.White, onClick = onForward)
            }
        }
    }
}

/** One picture in [PictureGallery]: its link, GIF / looping-MP4 or not, shape, and who sent it when. */
data class GalleryPicture(val url: String, val gif: Boolean, val video: Boolean, val ratio: Float, val title: String, val subtitle: String)

/**
 * Every picture of a chat full screen (user, 12 Dec 2026: "like WhatsApp — swipe left and right to see all the chat's
 * images"): starts at [start], swipe for the others, pinch to zoom (swiping waits until it's back to normal size).
 * Who sent it and when at the top, "3 of 12", and Forward for the one on screen.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PictureGallery(pictures: List<GalleryPicture>, start: Int, onClose: () -> Unit, onForward: ((Int) -> Unit)? = null) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = start.coerceIn(0, (pictures.size - 1).coerceAtLeast(0))) { pictures.size }
        val zoomed = remember { androidx.compose.runtime.mutableStateMapOf<Int, Boolean>() }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            androidx.compose.foundation.pager.HorizontalPager(
                state = pager,
                userScrollEnabled = zoomed[pager.currentPage] != true,
                beyondViewportPageCount = 1,
                key = { pictures[it].url + "#" + it },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val p = pictures[page]
                var scale by remember { mutableStateOf(1f) }
                var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                // Back to normal size when it's swiped away.
                LaunchedEffect(pager.currentPage) { if (pager.currentPage != page) { scale = 1f; offset = androidx.compose.ui.geometry.Offset.Zero; zoomed[page] = false } }
                val zoom = rememberTransformableState { z, pan, _ ->
                    scale = (scale * z).coerceIn(1f, 5f)
                    offset = if (scale > 1f) offset + pan else androidx.compose.ui.geometry.Offset.Zero
                    zoomed[page] = scale > 1.01f
                }
                val mod = Modifier.fillMaxSize().transformable(zoom, canPan = { scale > 1f })
                    .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }
                when {
                    p.gif && p.video -> Box(mod, contentAlignment = Alignment.Center) {
                        // Only the one on screen plays.
                        if (pager.currentPage == page) com.agani.syncup.ui.GifVideo(p.url, Modifier.fillMaxWidth().aspectRatio(p.ratio.coerceIn(0.3f, 3f)), badge = false)
                    }
                    p.gif -> com.agani.syncup.ui.AnimatedGif(p.url, mod, badge = false)
                    else -> AsyncImage(model = sized(p.url, 2000), contentDescription = "Photo", contentScale = ContentScale.Fit, modifier = mod)
                }
            }
            val now = pictures.getOrNull(pager.currentPage)
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .45f)).windowInsetsPadding(WindowInsets.safeDrawing).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarIcon(Icons.Rounded.Close, "Close", tint = Color.White, onClick = onClose)
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    if (now != null) {
                        Text(now.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(now.subtitle + if (pictures.size > 1) "  ·  ${pager.currentPage + 1} of ${pictures.size}" else "",
                            color = Color.White.copy(alpha = .75f), fontSize = 12.5.sp, maxLines = 1)
                    }
                }
                if (onForward != null) BarIcon(Icons.Rounded.Shortcut, "Forward", tint = Color.White, onClick = { onForward(pager.currentPage) })
            }
        }
    }
}

// ============================================================================================== agents' inbox
private val AVATAR = listOf(0xFF2563EB, 0xFF16A34A, 0xFF7C3AED, 0xFFDB2777, 0xFFEA580C, 0xFF059669, 0xFF4F46E5, 0xFFC026D3)

@Composable
private fun Initials(name: String, id: Long, online: Boolean) {
    Box {
        Box(Modifier.size(44.dp).clip(CircleShape).background(Color(AVATAR[(id % AVATAR.size).toInt()])), contentAlignment = Alignment.Center) {
            Text(com.agani.syncup.ui.initials(name),
                color = Color.White, fontWeight = FontWeight.Medium, fontSize = 15.sp)
        }
        if (online) Box(Modifier.align(Alignment.BottomEnd).size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(2.dp)) {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF16A34A)))
        }
    }
}

/** A support agent's Chat: everyone's chats, newest first, unread counts, search, and + to start one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatInboxScreen(inbox: ChatInbox, onOpen: (id: Long, name: String) -> Unit, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    Polling(8_000) { inbox.refresh() }

    Box(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            ToolTopBar("Support inbox", onBack, subtitle = if (inbox.activeNow > 0) "${inbox.activeNow} with SyncUp open now" else null)
            if (inbox.conversations.size > 6) OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Search chats") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            val shown = inbox.conversations.filter { query.isBlank() || it.name.contains(query, true) || it.email.contains(query, true) }
            when {
                !inbox.loaded && inbox.error != null -> EmptyState(Icons.Rounded.ErrorOutline, "Can't open the inbox", inbox.error,
                    action = "Try again", onAction = { scope.launch { inbox.refresh() } })
                !inbox.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                shown.isEmpty() -> EmptyState(Icons.Rounded.Forum, if (query.isBlank()) "No chats yet" else "Nothing matches",
                    if (query.isBlank()) "Messages people send from their Chat show here. Tap + to message someone." else null)
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(shown, key = { it.id }) { c ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { onOpen(c.id, c.name) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Initials(c.name, c.id, c.online)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(c.name.ifBlank { c.email }, fontSize = 15.5.sp, fontWeight = if (c.unread > 0) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text((if (c.lastSender == "admin") "You: " else "") + CallLine.line(c.lastBody, mine = c.lastSender == "admin"), fontSize = 13.5.sp,
                                    color = if (c.unread > 0) cs.onSurface else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                if (c.lastAtMs > 0) Text(
                                    if (DateUtils.isToday(c.lastAtMs)) DateFormat.getTimeInstance(DateFormat.SHORT).format(c.lastAtMs)
                                    else DateFormat.getDateInstance(DateFormat.SHORT).format(c.lastAtMs),
                                    fontSize = 12.sp, color = if (c.unread > 0) cs.primary else cs.onSurfaceVariant,
                                )
                                if (c.unread > 0) Box(Modifier.padding(top = 4.dp).clip(CircleShape).background(cs.primary).padding(horizontal = 7.dp, vertical = 2.dp)) {
                                    Text(if (c.unread > 99) "99+" else c.unread.toString(), color = cs.onPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { picking = true }, containerColor = cs.primary, contentColor = cs.onPrimary,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
        ) { Icon(Icons.Rounded.Edit, "Message someone") }
    }

    if (picking) ModalBottomSheet(onDismissRequest = { picking = false }, containerColor = cs.surfaceContainerLowest) {
        PeoplePicker(inbox) { id, name -> picking = false; onOpen(id, name) }
    }
}

/** The + sheet: people signed in to the app (Active now first), searchable. */
@Composable
private fun PeoplePicker(inbox: ChatInbox, onPick: (Long, String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var q by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<PeopleDto?>(null) }
    LaunchedEffect(q) {
        delay(300)
        found = inbox.people(q)
    }
    Column(Modifier.fillMaxWidth().heightIn(min = 360.dp).padding(bottom = 16.dp)) {
        Text("Message someone", fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp))
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true, placeholder = { Text("Name, email or phone") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        val people = found?.people.orEmpty()
        when {
            found == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            people.isEmpty() -> Text(if (q.isBlank()) "No one is signed in to the app." else "No one matches.", color = cs.onSurfaceVariant,
                modifier = Modifier.padding(24.dp))
            else -> LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(people, key = { it.id }) { person ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(person.id, person.name) }.padding(horizontal = 20.dp, vertical = 8.dp),
                    ) {
                        Initials(person.name, person.id, person.online)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(person.name.ifBlank { person.email }, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (person.online) "Active now" else person.email, fontSize = 13.sp,
                                color = if (person.online) Color(0xFF16A34A) else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Chat as a whole: the person's own chat, or for a support agent the inbox and a chat inside it ([startWith] opens
 * that person's chat straight away, e.g. from a push).
 */
@Composable
fun ChatApp(agent: Boolean, startWith: Long?, onClose: () -> Unit) {
    val context = LocalContext.current
    if (!agent) {
        val conv = remember { ChatConversation(context.applicationContext, null) }
        ChatThreadScreen(conv, "SyncUp Support", onBack = onClose)
        return
    }
    val inbox = remember { ChatInbox(context.applicationContext) }
    var open by rememberSaveable { mutableStateOf(startWith) }
    val current = open
    if (current == null) {
        ChatInboxScreen(inbox, onOpen = { id, _ -> open = id }, onBack = onClose)
    } else {
        val conv = remember(current) { ChatConversation(context.applicationContext, current) }
        BackHandler { open = null }
        ChatThreadScreen(conv, "Chat", onBack = { open = null })
    }
}
