package com.agani.syncup.pesu

import androidx.compose.material.icons.rounded.QrCode2
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonAddAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.agani.syncup.browser.ui.BarIcon
import com.agani.syncup.browser.ui.EmptyState
import com.agani.syncup.chat.PictureViewer
import com.agani.syncup.music.ToolTopBar
import com.agani.syncup.ui.ChatBubble
import com.agani.syncup.ui.ChatComposer
import com.agani.syncup.ui.ChatDateChip
import com.agani.syncup.ui.ChatNotice
import com.agani.syncup.ui.ChatTopBar
import com.agani.syncup.ui.ComposerButton
import com.agani.syncup.ui.DeleteMessageDialog
import com.agani.syncup.ui.MessageActions
import com.agani.syncup.ui.SendState
import com.agani.syncup.ui.TypingBubble
import com.agani.syncup.ui.rememberInFront
import com.agani.syncup.ui.chatDay
import com.agani.syncup.ui.chatSameDay
import com.agani.syncup.ui.chatTime
import com.agani.syncup.ui.sameRun
import com.agani.syncup.ui.stillBefore
import com.agani.syncup.video.VideoPlayerActivity
import com.agani.syncup.web.WebViewActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar

// ============================================================================================== bits
private val AVATAR = listOf(0xFF2563EB, 0xFF16A34A, 0xFF7C3AED, 0xFFDB2777, 0xFFEA580C, 0xFF4F46E5, 0xFFC026D3, 0xFFCA8A04)

/** A Cloudinary file at a light size: pictures as they are, videos as their first frame. */
private fun cloudSized(url: String, side: Int, frame: Boolean = false): String {
    val i = url.indexOf("/upload/")
    if (i < 0) return url
    val rest = url.substring(i + 8)
    val path = if (frame) rest.substringBeforeLast('.') + ".jpg" else rest
    return url.substring(0, i + 8) + (if (frame) "so_0," else "") + "c_limit,w_$side,h_$side,q_auto/" + path
}

internal fun timeText(ms: Long): String = when {
    ms <= 0 -> ""
    DateUtils.isToday(ms) -> DateFormat.getTimeInstance(DateFormat.SHORT).format(ms)
    DateUtils.isToday(ms + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> DateFormat.getDateInstance(DateFormat.SHORT).format(ms)
}

private fun dayLabel(ms: Long): String = when {
    DateUtils.isToday(ms) -> "Today"
    DateUtils.isToday(ms + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(ms)
}

private fun sameDay(a: Long, b: Long): Boolean {
    val x = Calendar.getInstance().apply { timeInMillis = a }
    val y = Calendar.getInstance().apply { timeInMillis = b }
    return x.get(Calendar.YEAR) == y.get(Calendar.YEAR) && x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)
}

internal fun seconds(s: Double?): String {
    val t = (s ?: 0.0).toInt()
    return "%d:%02d".format(t / 60, t % 60)
}

@Composable
private fun Avatar(person: PesuPersonDto, size: Int = 44) {
    val letters = person.name.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }
        .ifBlank { person.code.take(2) }
    Box(Modifier.size(size.dp).clip(CircleShape).background(Color(AVATAR[(person.code.hashCode() and 0x7fffffff) % AVATAR.size])),
        contentAlignment = Alignment.Center) {
        Text(letters, color = Color.White, fontWeight = FontWeight.Medium, fontSize = (size * 0.34).sp)
    }
}

/** Asks for news every [everyMs] while shown, and at once on a Pesu push. */
@Composable
internal fun Polling(everyMs: Long, refresh: suspend () -> Unit) {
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
    // Only while it's in front: a chat fetched in the background would mark their messages read (✓✓) and leave
    // nothing to notify about. Coming back fetches at once (the loop above).
    LaunchedEffect(Pesu.pings) { if (Pesu.pings > 0 && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) refresh() }
}

private fun openPage(context: android.content.Context, url: String, title: String) {
    if (url.isBlank()) return
    runCatching { context.startActivity(WebViewActivity.intent(context, url, title)) }
}

// ============================================================================================== the page
/**
 * Tools → Pesu: set up (18+, the rules) → my ID, chats and requests → a chat. [start] "chat:<id>" (from a
 * notification) opens that chat; "group:<id>" a People group's chat (Talk → Groups).
 */
@Composable
fun PesuScreen(onBack: () -> Unit, start: String? = null, onStartUsed: () -> Unit = {}) {
    val context = LocalContext.current
    remember { Pesu.init(context) }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    var openGroup by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(start) {
        if (start != null && start.startsWith("group:")) {
            start.removePrefix("group:").toLongOrNull()?.let { open = null; openGroup = it }
        } else start?.removePrefix("chat:")?.toLongOrNull()?.let { openGroup = null; open = it }
        if (start != null) onStartUsed()
    }
    LaunchedEffect(Unit) { Pesu.loadMe(context) }
    val scope = rememberCoroutineScope()

    val me = Pesu.me
    if (!Pesu.enabled) {
        Gate(onBack) { EmptyState(Icons.Rounded.Forum, "Talk is switched off", "It isn't available right now. Please try again later.") }
        return
    }
    // 18+ only (user, 2 Dec 2026): no Pesu without a date of birth.
    com.agani.syncup.about.AboutYouGate("Talk", needGender = false,
        why = "Talk is for people aged 18 or over. Your date of birth is used to check that.", onBack = onBack) {
        if ((com.agani.syncup.about.AboutYou.age ?: 0) < 18) {
            Gate(onBack) {
                EmptyState(Icons.Rounded.Block, "Talk is for people aged 18 or over",
                    "From your date of birth, you can't use Talk yet.")
            }
        } else PesuPages(onBack, open, { open = it }, openGroup, { openGroup = it }, me, scope)
    }
}

@Composable
private fun PesuPages(
    onBack: () -> Unit, open: Long?, setOpen: (Long?) -> Unit, openGroup: Long?, setOpenGroup: (Long?) -> Unit,
    me: PesuMeDto?, scope: kotlinx.coroutines.CoroutineScope,
) {
    val context = LocalContext.current
    when {
        !Pesu.loaded -> Gate(onBack) {
            val err = Pesu.loadError
            if (err != null) {
                EmptyState(Icons.Rounded.ErrorOutline, "Can't open Talk", err, action = "Try again", onAction = { scope.launch { Pesu.loadMe(context) } })
            } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        me == null || !me.agreed -> Welcome(onBack, me)
        me.banned -> Banned(onBack)
        open != null -> {
            val id = open
            val thread = remember(id) { PesuThread(context, id, (Pesu.chats + Pesu.requests).firstOrNull { it.id == id }) }
            BackHandler { setOpen(null) }
            ChatScreen(thread, onBack = { setOpen(null); scope.launch { Pesu.refresh(context) } })
        }
        // Talk → Groups: a People group's chat. "Message privately" from it opens that 1:1 chat (Back: the list).
        openGroup != null -> {
            val id = openGroup
            val thread = remember(id) { PesuGroupThread(context, id, Pesu.groups.firstOrNull { it.id == id }) }
            BackHandler { setOpenGroup(null) }
            GroupChatScreen(thread, onBack = { setOpenGroup(null); scope.launch { Pesu.refreshGroups(context) } },
                onPrivate = { setOpenGroup(null); setOpen(it) })
        }
        else -> Home(onBack, onOpen = { setOpen(it) }, onOpenGroup = { setOpenGroup(it) })
    }
}

@Composable
internal fun Gate(onBack: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        ToolTopBar("Talk", onBack)
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

// ============================================================================================== set up
@Composable
private fun Welcome(onBack: () -> Unit, ready: PesuMeDto? = null) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(ready?.name.orEmpty()) }
    var agree by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Gate(onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp)) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(cs.primaryContainer).align(Alignment.CenterHorizontally), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Forum, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(32.dp))
            }
            // Signed in, the ID came with the account (user, 3 Dec 2026): it's shown, ready — agreeing starts it.
            Text(if (ready != null) "Your Talk ID is ready" else "Chat without sharing your number", fontSize = 22.sp, lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
            if (ready != null) Text(com.agani.syncup.qr.Qr.syncShown(ready.shown), fontSize = 24.sp, fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold, color = cs.primary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
            Text(
                if (ready != null) "It comes with your SyncUp account. People you give it to — or who know your email or phone — can " +
                    "message you, and you can message anyone whose ID you have. Block or report anyone, any time."
                else "You get a Talk ID. Give it to someone and they can message you — and you can message anyone whose ID you have. " +
                    "Block or report anyone, any time.",
                fontSize = 15.sp, lineHeight = 21.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                label = { Text("Name to show (optional)") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            )
            Text("People see this name with your ID. Leave it blank to stay just an ID.", fontSize = 12.sp, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            CheckLine(agree, { agree = it }, "I agree to the Talk rules", Modifier.padding(top = 16.dp))
            TextButton(onClick = { openPage(context, Pesu.termsUrl, "Talk rules") }, enabled = Pesu.termsUrl.isNotBlank(),
                modifier = Modifier.padding(start = 36.dp)) { Text("Read the rules") }
            error?.let { Text(it, color = cs.error, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
            Button(
                onClick = { busy = true; error = null; scope.launch { error = Pesu.start(context, name); busy = false } },
                enabled = agree && !busy,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp),
            ) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(if (ready != null) "Start using Talk" else "Get my Talk ID") }
            TextButton(onClick = { openPage(context, Pesu.childSafetyUrl, "Child safety") }, enabled = Pesu.childSafetyUrl.isNotBlank(),
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)) {
                Text("Our child safety standards", fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun CheckLine(checked: Boolean, onChange: (Boolean) -> Unit, text: String, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onChange(!checked) }) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(text, fontSize = 15.sp)
    }
}

@Composable
private fun Banned(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    Gate(onBack) {
        EmptyState(Icons.Rounded.Block, "Your Talk ID was suspended",
            "It broke the Talk rules, so it can't send messages or start chats any more.",
            action = "Read the rules", onAction = { openPage(context, Pesu.termsUrl, "Talk rules") })
        TextButton(onClick = { confirm = true }, modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)) {
            Text("Delete my Talk ID", color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirm) DeleteDialog(onDismiss = { confirm = false }) { scope.launch { Pesu.deleteMe(context)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } } }
}

// ============================================================================================== my ID, chats, requests
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(onBack: () -> Unit, onOpen: (Long) -> Unit, onOpenGroup: (Long) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val me = Pesu.me ?: return
    var tab by rememberSaveable { mutableStateOf(0) }
    var newChat by remember { mutableStateOf(false) }
    var newChatCode by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }
    // Someone's Pesu ID from a QR / link: New chat, filled in.
    LaunchedEffect(Pesu.pendingCode) {
        Pesu.pendingCode?.let { newChatCode = it; newChat = true; Pesu.pendingCode = null }
    }
    var error by remember { mutableStateOf<String?>(null) }
    var firstLoad by remember { mutableStateOf(true) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    // The list counts as on screen only while it's in front (in the background, requests still notify).
    val listInFront = rememberInFront()
    LaunchedEffect(listInFront) { Pesu.showingList = listInFront }
    DisposableEffect(Unit) { onDispose { Pesu.showingList = false } }
    // Signed in: the People groups' chats too (Talk → Groups).
    val signedIn = me.account && com.agani.syncup.data.TokenStore(context).token() != null
    var groupsError by remember { mutableStateOf<String?>(null) }
    Polling(8_000) {
        error = Pesu.refresh(context)
        if (signedIn) groupsError = Pesu.refreshGroups(context)
        firstLoad = false
    }

    Box(Modifier.fillMaxSize().background(cs.surface)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            ToolTopBar("Talk", onBack) { BarIcon(Icons.Rounded.Settings, "Talk settings") { settings = true } }
            // ---- my ID
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(cs.primaryContainer).padding(horizontal = 18.dp, vertical = 14.dp)) {
                Text(if (me.name.isNotBlank()) "Your Talk ID · ${me.name}" else "Your Talk ID", fontSize = 13.sp, color = cs.onPrimaryContainer)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(com.agani.syncup.qr.Qr.syncShown(me.shown), fontSize = 25.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                        color = cs.onPrimaryContainer, modifier = Modifier.weight(1f))
                    BarIcon(Icons.Rounded.QrCode2, "My ID's QR code", tint = cs.onPrimaryContainer) { showQr = true }
                    BarIcon(Icons.Rounded.ContentCopy, "Copy my ID", tint = cs.onPrimaryContainer) {
                        clipboard.setText(AnnotatedString(com.agani.syncup.qr.Qr.syncShown(me.shown)))
                        Toast.makeText(context, "Copied ${com.agani.syncup.qr.Qr.syncShown(me.shown)}", Toast.LENGTH_SHORT).show()
                    }
                    BarIcon(Icons.Rounded.Share, "Share my ID", tint = cs.onPrimaryContainer) {
                        val text = "Message me on Talk in the SyncUp app — type my Talk ID in SyncUp's search: ${com.agani.syncup.qr.Qr.syncShown(me.shown)}"
                        runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share your Talk ID")) }
                    }
                }
                Text(if (me.requestsFirst) "New people send you a request first." else "Anyone with your ID can message you.",
                    fontSize = 13.sp, color = cs.onPrimaryContainer.copy(alpha = .8f))
            }
            // ---- Chats | Requests | Groups | Blocked (user, 3 Dec 2026: blocked people in their own pill, Unblock right
            // there; Groups = my People groups' chats, before Blocked — signed in only)
            var blocked by remember { mutableStateOf<List<PesuPersonDto>?>(null) }
            LaunchedEffect(tab) { if (tab == 3 || blocked == null) blocked = Pesu.blocked(context).getOrNull() ?: blocked }
            LaunchedEffect(signedIn) { if (!signedIn && tab == 2) tab = 0 }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Chats") })
                FilterChip(selected = tab == 1, onClick = { tab = 1 },
                    label = { Text(if (Pesu.requests.isEmpty()) "Requests" else "Requests · ${Pesu.requests.size}") })
                if (signedIn) FilterChip(selected = tab == 2, onClick = { tab = 2 },
                    label = { Text(Pesu.unreadGroups.takeIf { it > 0 }?.let { "Groups · $it" } ?: "Groups") })
                FilterChip(selected = tab == 3, onClick = { tab = 3 },
                    label = { Text(blocked?.size?.takeIf { it > 0 }?.let { "Blocked · $it" } ?: "Blocked") })
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val rows = if (tab == 0) Pesu.chats else Pesu.requests
                if (tab == 2) {
                    GroupsList(onOpen = onOpenGroup, error = groupsError, onRetry = { scope.launch { groupsError = Pesu.refreshGroups(context) } })
                } else if (tab == 3) {
                    val list = blocked
                    when {
                        list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        list.isEmpty() -> EmptyState(Icons.Rounded.Block, "No one blocked", "People you block can't message you. They show here, to unblock.")
                        else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                            items(list, key = { it.code }) { p ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                ) {
                                    Avatar(p)
                                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                        Text(p.label, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (p.name.isNotBlank()) Text(p.syncId, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    OutlinedButton(onClick = {
                                        scope.launch {
                                            Pesu.block(context, p.code, false)?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                                            blocked = Pesu.blocked(context).getOrNull() ?: blocked
                                            Pesu.refresh(context)
                                        }
                                    }) { Text("Unblock") }
                                }
                            }
                        }
                    }
                } else when {
                    firstLoad && rows.isEmpty() && error == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    rows.isEmpty() && error != null -> EmptyState(Icons.Rounded.ErrorOutline, "Can't load your chats", error,
                        action = "Try again", onAction = { scope.launch { error = Pesu.refresh(context) } })
                    rows.isEmpty() && tab == 0 -> EmptyState(Icons.Rounded.Forum, "No chats yet", "Tap + and enter someone's Talk ID, or share yours.")
                    rows.isEmpty() -> EmptyState(Icons.Rounded.PersonAddAlt, "No requests", "When someone new asks to chat, it shows here.")
                    else -> LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                        items(rows, key = { it.id }) { c ->
                            if (tab == 0) ChatRow(c) { onOpen(c.id) } else RequestRow(c, onOpen = { onOpen(c.id) })
                        }
                    }
                }
            }
        }
        // New 1:1 chats only: group chats come from People's groups.
        if (tab != 2) FloatingActionButton(
            onClick = { newChat = true },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
        ) { Icon(Icons.Rounded.Add, "New chat") }
    }

    if (newChat) NewChatSheet(initial = newChatCode, onDismiss = { newChat = false; newChatCode = "" },
        onOpened = { newChat = false; newChatCode = ""; onOpen(it) })
    if (showQr) com.agani.syncup.qr.QrDialog(
        "My Talk ID", com.agani.syncup.qr.Qr.PESU, me.code, com.agani.syncup.qr.Qr.syncShown(me.shown),
        "Scan with SyncUp (Talk → + → Scan QR) or any camera to message me.", onDismiss = { showQr = false },
    )
    if (settings) SettingsSheet(onDismiss = { settings = false })
}

@Composable
private fun ChatRow(c: PesuChatDto, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val sub = when {
        c.state == "declined" -> "Didn't accept your request"
        c.state == "request" && c.iAsked -> "Request sent · " + Pesu.preview(c.last)
        c.blocked -> "Blocked"
        c.peer.gone -> "Can't get messages"
        else -> (if (c.last?.mine == true) "You: " else "") + Pesu.preview(c.last)
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Avatar(c.peer)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(c.peer.label, fontSize = 16.sp, fontWeight = if (c.unread > 0) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 14.sp, color = if (c.unread > 0) cs.onSurface else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(timeText(c.atMs), fontSize = 12.sp, color = if (c.unread > 0) cs.primary else cs.onSurfaceVariant)
            if (c.unread > 0) Box(Modifier.padding(top = 4.dp).clip(CircleShape).background(cs.primary).padding(horizontal = 7.dp, vertical = 1.dp)) {
                Text(if (c.unread > 99) "99+" else c.unread.toString(), color = cs.onPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun RequestRow(c: PesuChatDto, onOpen: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(c.peer)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(c.peer.label, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text((if (c.via == "find") "Found you by email or phone · " else "") + Pesu.preview(c.last),
                    fontSize = 14.sp, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(timeText(c.atMs), fontSize = 12.sp, color = cs.onSurfaceVariant)
        }
        Row(Modifier.padding(start = 56.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch { Pesu.chatAction(context, c.id, "accept")?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }; Pesu.refresh(context); busy = false }
            }) { Text("Accept") }
            OutlinedButton(enabled = !busy, onClick = {
                busy = true
                scope.launch { Pesu.chatAction(context, c.id, "decline")?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }; Pesu.refresh(context); busy = false }
            }) { Text("Decline") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewChatSheet(onDismiss: () -> Unit, onOpened: (Long) -> Unit, initial: String = "") {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var byFind by rememberSaveable { mutableStateOf(false) }
    var who by rememberSaveable { mutableStateOf(initial) }
    var text by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding()) {
            Text("New chat", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            if (Pesu.canFind) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !byFind, onClick = { byFind = false; who = ""; error = null }, label = { Text("Talk ID") })
                FilterChip(selected = byFind, onClick = { byFind = true; who = ""; error = null }, label = { Text("Email or phone") })
            }
            OutlinedTextField(
                value = who,
                onValueChange = { who = if (byFind) it.take(120) else it.uppercase().take(16); error = null },
                singleLine = true,
                label = { Text(if (byFind) "Their email or phone number" else "Their Talk ID") },
                placeholder = { Text(if (byFind) "name@example.com or 98765 43210" else "SYNC-ABCD-EFGH") },
                keyboardOptions = KeyboardOptions(capitalization = if (byFind) KeyboardCapitalization.None else KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
            if (!byFind) TextButton(onClick = {
                com.agani.syncup.qr.Qr.scan(context, onCode = { t ->
                    val found = com.agani.syncup.qr.Qr.parse(t)
                    if (found != null && found.first != com.agani.syncup.qr.Qr.PESU) { onDismiss(); com.agani.syncup.qr.Qr.open(t); return@scan }
                    who = found?.second ?: com.agani.syncup.qr.Qr.codeOf(t).take(8)
                    error = null
                }, onError = { error = it })
            }) { Text("Scan their QR code") }
            if (byFind) Text("They get a request to accept. You only find people who let themselves be found.",
                fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(1000) }, maxLines = 4,
                label = { Text("Message (optional)") },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
            error?.let { Text(it, color = cs.error, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
            Button(
                enabled = who.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        val r = if (byFind) Pesu.find(context, who, text) else Pesu.startChat(context, who, text)
                        busy = false
                        r.onSuccess { Pesu.refresh(context); onOpened(it.id) }.onFailure { error = it.message }
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 48.dp),
            ) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(if (byFind) "Send request" else "Start chat") }
        }
    }
}

// ============================================================================================== settings
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val me = Pesu.me ?: return
    var name by remember { mutableStateOf(me.name) }
    var blocked by remember { mutableStateOf<List<PesuPersonDto>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    fun say(msg: String?) { msg?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) { blocked = Pesu.blocked(context).getOrNull() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding()) {
            Text("Talk settings", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, singleLine = true, label = { Text("Name to show") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.weight(1f))
                TextButton(enabled = name.trim() != me.name, onClick = { scope.launch { say(Pesu.save(context, name = name) ?: "Saved") } }) { Text("Save") }
            }
            SwitchLine("New people must send a request first", "You choose who gets to chat with you.", me.requestsFirst) {
                scope.launch { say(Pesu.save(context, requestsFirst = it)) }
            }
            if (me.account) SwitchLine("Let people find me by email or phone", "Signed-in people who know them can send you a request.", me.findable) {
                scope.launch { say(Pesu.save(context, findable = it)) }
            }
            remember { com.agani.syncup.ui.ChatPrefs.load(context) }
            SwitchLine("Enter to send", "The keyboard's Enter key sends your message. Off: Enter starts a new line.",
                com.agani.syncup.ui.ChatPrefs.enterToSend) { com.agani.syncup.ui.ChatPrefs.setEnterToSend(context, it) }
            Text("Blocked", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.primary, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
            val list = blocked
            when {
                list == null -> Text("Loading…", fontSize = 14.sp, color = cs.onSurfaceVariant)
                list.isEmpty() -> Text("No one.", fontSize = 14.sp, color = cs.onSurfaceVariant)
                else -> list.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Avatar(p, 36)
                        Text(p.label, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                        TextButton(onClick = {
                            scope.launch { say(Pesu.block(context, p.code, false)); blocked = Pesu.blocked(context).getOrNull() }
                        }) { Text("Unblock") }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 14.dp))
            TextButton(onClick = { openPage(context, Pesu.termsUrl, "Talk rules") }, enabled = Pesu.termsUrl.isNotBlank()) { Text("Talk rules") }
            TextButton(onClick = { openPage(context, Pesu.childSafetyUrl, "Child safety") }, enabled = Pesu.childSafetyUrl.isNotBlank()) { Text("Child safety standards") }
            TextButton(onClick = { confirmDelete = true }) {
                Icon(Icons.Rounded.DeleteOutline, null, tint = cs.error, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Delete my Talk ID", color = cs.error)
            }
        }
    }
    if (confirmDelete) DeleteDialog(onDismiss = { confirmDelete = false }) {
        scope.launch { say(Pesu.deleteMe(context)); onDismiss() }
    }
}

@Composable
private fun SwitchLine(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onChange(!checked) }.padding(vertical = 10.dp)) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 15.sp)
            Text(sub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun DeleteDialog(onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete your Talk ID?") },
        text = { Text("Every chat you're in is deleted with its photos, videos and voice notes, for the other people too. Your ID stops working. This can't be undone.") },
        confirmButton = { TextButton(onClick = { onDismiss(); onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ============================================================================================== a chat
/** A row in the chat, oldest first: a message from the server, or mine still on its way. */
private class TalkRow(val key: String, val mine: Boolean, val atMs: Long, val msg: PesuMessageDto?, val pending: PesuThread.Pending?)

/**
 * One chat. Live over SyncUp Live (user, 3 Dec 2026: "quick and real at the same time"): their messages, ✓✓,
 * "typing…" and "recording a voice note…" arrive at once — the typing bubble turns into their message — and mine
 * shows the moment it's sent (a clock until the server has it; "not sent · tap to try again" if it couldn't go).
 */
@Composable
internal fun ChatScreen(thread: PesuThread, onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable { mutableStateOf("") }
    var viewing by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var attach by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var confirmHide by remember { mutableStateOf(false) }
    val recorder = remember { VoiceRecorder(context) }
    var recording by remember { mutableStateOf(false) }
    var recordMs by remember { mutableLongStateOf(0L) }
    val list = rememberLazyListState()
    var acting by remember { mutableStateOf<PesuMessageDto?>(null) }  // held: Copy / Edit / Delete
    var editing by remember { mutableStateOf<PesuMessageDto?>(null) }
    var deleting by remember { mutableStateOf<PesuMessageDto?>(null) }
    fun toast(msg: String?) { msg?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }

    // Seen here — only while this chat is in front (left in the background, new messages still notify): its
    // notification goes, and the app icon's count with it, even if the notification wasn't tapped.
    val inFront = rememberInFront()
    LaunchedEffect(thread.messages.size, inFront) { if (inFront) com.agani.syncup.push.ChatNotices.clearTalk(context, thread.chatId) }
    LaunchedEffect(inFront) { Pesu.showingChat = if (inFront) thread.chatId else 0L }

    val c = thread.chat
    val peer = c?.peer ?: PesuPersonDto()
    val forMe = c?.state == "request" && !c.iAsked
    val canWrite = c != null && c.state != "declined" && !c.blocked && !peer.gone

    // The chat on screen gets the server's live messages and ✓✓ straight away.
    DisposableEffect(thread.chatId) {
        Pesu.openThread = thread
        onDispose {
            Pesu.showingChat = 0
            if (Pesu.openThread === thread) Pesu.openThread = null
            recorder.cancel()
            VoicePlayer.stop()
            thread.chat?.peer?.code?.takeIf { it.isNotBlank() }?.let { Pesu.stopTyping(it, thread.chatId) }
            Pesu.refreshSoon(context, 200)  // read here: the tile's count and the app icon's badge follow
        }
    }
    Polling(4_000) { thread.refresh() }
    LaunchedEffect(recording) { while (recording) { recordMs = recorder.millis; delay(200) } }

    // Live: "typing…" / "recording a voice note…" while they do (it ends by itself, or the moment their message
    // comes), "Online" while their phone is connected.
    val theyType = stillBefore(Pesu.typingUntil[thread.chatId] ?: 0L)
    val theyRecord = theyType && Pesu.typingWhat[thread.chatId] == "recording"
    // Online: their phone has SyncUp open (asked every 10 s; anything from them says so at once). When it goes,
    // "Last seen …" — from the server (to the minute), or the moment we saw them go.
    var online by remember { mutableStateOf(false) }
    var wentAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(peer.code, com.agani.syncup.live.Live.state) {
        online = false
        while (peer.code.isNotBlank() && com.agani.syncup.live.Live.state == com.agani.syncup.live.Live.State.ON) {
            val now = com.agani.syncup.live.Live.who("pesu:${peer.code}")?.isNotEmpty() == true
            if (online && !now) wentAt = System.currentTimeMillis()
            online = now
            delay(10_000)
        }
    }
    // While I record a voice note, they see "recording a voice note…"; it goes when I stop.
    LaunchedEffect(recording, peer.code) {
        if (!recording || peer.code.isBlank()) return@LaunchedEffect
        try {
            while (true) {
                Pesu.sendTyping(peer.code, thread.chatId, "recording")
                delay(3_000)
            }
        } finally {
            Pesu.stopTyping(peer.code, thread.chatId)
        }
    }

    val theirLast = thread.messages.lastOrNull { !it.mine }?.id
    // Typing, or a new message from them: they're online now (no need to wait for the next check).
    var lastTheirs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(theirLast) {
        if (lastTheirs != null && theirLast != null && theirLast != lastTheirs) online = true
        lastTheirs = theirLast
    }
    LaunchedEffect(theyType) { if (theyType) online = true }
    val rows = thread.messages.map { TalkRow(thread.rowKey(it), it.mine, it.atMs, it, null) } +
        thread.pending.map { TalkRow("p${it.key}", true, it.atMs, null, it) }
    LaunchedEffect(rows.lastOrNull()?.key, theyType) { if (list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0) }
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
            .collect { (last, total) -> if (last != null && total > 0 && last >= total - 2 && thread.hasMore) thread.loadOlder() }
    }

    fun sendMedia(kind: String, uri: android.net.Uri?, file: java.io.File?) {
        val caption = if (kind == "audio") "" else draft
        if (kind != "audio") draft = ""
        scope.launch { thread.sendMedia(kind, uri, file, caption)?.let { toast(it); if (draft.isEmpty()) draft = caption } }
    }
    val pickVisual = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            sendMedia(if (mime.startsWith("video/")) "video" else "image", uri, null)
        }
    }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) sendMedia("audio", uri, null) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) sendMedia("file", uri, null) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) recording = recorder.start().also { if (!it) toast("Couldn't use the microphone.") }
        else toast("Allow the microphone to record a voice note.")
    }
    fun startRecording() {
        VoicePlayer.stop()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            recording = recorder.start().also { if (!it) toast("Couldn't use the microphone.") }
        } else askMic.launch(Manifest.permission.RECORD_AUDIO)
    }

    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        val lastSeen = maxOf(peer.lastSeenMs, wentAt)
        val subtitle = when {
            theyType -> if (theyRecord) "recording a voice note…" else "typing…"
            online || theyType -> if (peer.name.isNotBlank()) "Online · ${peer.syncId}" else "Online"
            lastSeen > 0 -> "Last seen " + seenText(lastSeen)
            else -> peer.syncId.takeIf { peer.name.isNotBlank() }
        }
        ChatTopBar(
            title = peer.label.ifBlank { "Chat" }, subtitle = subtitle, highlight = theyType, onBack = onBack,
            avatar = {
                Box {
                    Avatar(peer, 40)
                    if (online) Box(Modifier.align(Alignment.BottomEnd).size(13.dp).clip(CircleShape).background(cs.surface).padding(2.dp)) {
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF16A34A)))
                    }
                }
            },
        ) {
            if (c != null) Box {
                BarIcon(Icons.Rounded.MoreVert, "More") { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(if (c.blocked) "Unblock" else "Block") }, leadingIcon = { Icon(Icons.Rounded.Block, null) }, onClick = {
                        menu = false
                        scope.launch { toast(Pesu.block(context, peer.code, !c.blocked)); thread.refresh() }
                    })
                    DropdownMenuItem(text = { Text("Report") }, leadingIcon = { Icon(Icons.Rounded.Flag, null) }, onClick = { menu = false; reporting = true })
                    DropdownMenuItem(text = { Text("Delete chat", color = cs.error) }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = cs.error) },
                        onClick = { menu = false; confirmHide = true })
                }
            }
        }

        // What's going on with this chat, when it isn't just open.
        val note: String? = when {
            c == null -> null
            forMe -> "${peer.label} wants to chat. Replying accepts."
            c.state == "request" -> "Waiting for them to accept. You can send ${PENDING} messages until then."
            c.state == "declined" -> "They didn't accept your request."
            c.blocked -> "You blocked this person."
            peer.gone -> "This person can't get messages any more."
            else -> null
        }
        if (note != null) ChatNotice(note) {
            if (forMe) {
                Button(onClick = { scope.launch { toast(thread.accept()) } }) { Text("Accept") }
                OutlinedButton(onClick = { scope.launch { toast(Pesu.chatAction(context, thread.chatId, "decline")); onBack() } }) { Text("Decline") }
                TextButton(onClick = { reporting = true }) { Text("Report", color = cs.error) }
            }
            if (c?.blocked == true) TextButton(onClick = { scope.launch { toast(Pesu.block(context, peer.code, false)); thread.refresh() } }) { Text("Unblock") }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !thread.loaded && thread.error != null -> EmptyState(Icons.Rounded.ErrorOutline, "Can't open the chat", thread.error,
                    action = "Try again", onAction = { scope.launch { thread.refresh() } })
                !thread.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                rows.isEmpty() && !theyType -> EmptyState(Icons.Rounded.Forum, "Say hello", "Messages, photos, videos and voice notes go to ${peer.label}.")
                else -> {
                    val shown = rows.asReversed()
                    LazyColumn(state = list, reverseLayout = true, modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                        if (theyType) item(key = "typing") { TypingBubble(recording = theyRecord, modifier = Modifier.animateItem()) }
                        items(shown.size, key = { shown[it].key }) { i ->
                            val r = shown[i]
                            val older = shown.getOrNull(i + 1)
                            val newer = shown.getOrNull(i - 1)
                            val m = r.msg
                            val pd = r.pending
                            val md = m?.media?.takeIf { it.url.isNotBlank() }
                            Column(Modifier.animateItem()) {
                                if (older == null || !chatSameDay(older.atMs, r.atMs)) ChatDateChip(chatDay(r.atMs))
                                ChatBubble(
                                    text = m?.text ?: pd?.text.orEmpty(),
                                    mine = r.mine,
                                    time = chatTime(r.atMs),
                                    firstOfRun = older == null || !sameRun(older.mine, older.atMs, r.mine, r.atMs),
                                    lastOfRun = newer == null || !sameRun(newer.mine, newer.atMs, r.mine, r.atMs),
                                    state = when {
                                        pd != null -> if (pd.failed) SendState.FAILED else SendState.SENDING
                                        r.mine && m != null -> if (m.id <= (c?.peerRead ?: 0)) SendState.READ else SendState.SENT
                                        else -> null
                                    },
                                    onRetry = if (pd != null) { { scope.launch { toast(thread.retry(pd)) } } } else null,
                                    edited = m?.edited == true,
                                    onLongPress = if (m != null) { { acting = m } } else null,
                                    media = { fg ->
                                        if (md != null) TalkMedia(md, fg, onPicture = { viewing = it }, onVideo = { url ->
                                            runCatching { context.startActivity(VideoPlayerActivity.intent(context, url, "Talk video", VideoPlayerActivity.OPENED_FROM_APP)) }
                                        })
                                    },
                                )
                            }
                        }
                        if (thread.loadingOlder) item(key = "older") {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }
                        }
                    }
                }
            }
        }

        thread.uploading?.let { p ->
            Column(Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) {
                Text("Sending the ${thread.uploadWhat}…", fontSize = 13.sp, color = cs.onSurfaceVariant)
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clip(CircleShape))
            }
        }

        if (canWrite) {
            if (recording) Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp)).background(cs.surfaceContainerHigh),
                ) {
                    ComposerButton(Icons.Rounded.Close, "Cancel the voice note") { recorder.cancel(); recording = false }
                    Box(Modifier.size(10.dp).clip(CircleShape).background(cs.error))
                    Text("Recording  " + seconds(recordMs / 1000.0), fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 10.dp))
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(50.dp).clip(CircleShape).background(cs.primary).clickable(onClickLabel = "Send the voice note") {
                        recording = false
                        val f = recorder.stop()
                        if (f == null) toast("Hold on a little longer — that was too short.") else sendMedia("audio", null, f)
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Rounded.Send, "Send the voice note", tint = cs.onPrimary, modifier = Modifier.padding(start = 3.dp)) }
            } else ChatComposer(
                value = draft,
                onValueChange = {
                    draft = it
                    if (peer.code.isNotBlank()) {
                        if (it.isNotBlank()) Pesu.sendTyping(peer.code, thread.chatId) else Pesu.stopTyping(peer.code, thread.chatId)
                    }
                },
                onSend = {
                    val text = draft.trim()
                    val changing = editing
                    if (changing != null) {
                        editing = null
                        draft = ""
                        scope.launch { toast(thread.edit(changing, text)) }
                    } else if (text.isNotEmpty()) {
                        draft = ""
                        val queued = thread.queue(text)  // on screen at once
                        scope.launch { thread.deliver(queued)?.let { toast(it) } }
                        scope.launch { list.animateScrollToItem(0) }
                    }
                },
                editing = editing != null,
                onCancelEdit = { editing = null; draft = "" },
                enabled = thread.loaded,
                emptyIcon = Icons.Rounded.Mic, emptyLabel = "Record a voice note", onEmpty = { startRecording() },
                leading = {
                    Box {
                        ComposerButton(Icons.Rounded.AttachFile, "Send a photo, video or file", enabled = thread.loaded && thread.uploading == null) { attach = true }
                        DropdownMenu(expanded = attach, onDismissRequest = { attach = false }) {
                            DropdownMenuItem(text = { Text("Photo") }, leadingIcon = { Icon(Icons.Rounded.Image, null) }, onClick = {
                                attach = false; pickVisual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            })
                            DropdownMenuItem(text = { Text("Video") }, leadingIcon = { Icon(Icons.Rounded.Videocam, null) }, onClick = {
                                attach = false; pickVisual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            })
                            DropdownMenuItem(text = { Text("Audio file") }, leadingIcon = { Icon(Icons.Rounded.AudioFile, null) }, onClick = {
                                attach = false; pickAudio.launch("audio/*")
                            })
                            DropdownMenuItem(text = { Text("Any file") }, leadingIcon = { Icon(Icons.Rounded.AttachFile, null) }, onClick = {
                                attach = false; pickFile.launch("*/*")
                            })
                        }
                    }
                },
            )
        }
    }

    if (reporting && c != null) ReportDialog(peer, onDismiss = { reporting = false }) { reason, noteText, alsoBlock ->
        reporting = false
        scope.launch {
            val err = Pesu.report(context, thread.chatId, reason, noteText, alsoBlock)
            toast(err ?: "Thanks for telling us. We'll look at this chat.")
            if (err == null) { if (forMe) Pesu.chatAction(context, thread.chatId, "decline"); thread.refresh() }
        }
    }
    if (confirmHide) AlertDialog(
        onDismissRequest = { confirmHide = false },
        title = { Text("Delete this chat?") },
        text = { Text("It goes from your list. ${peer.label} keeps their copy until they delete it too.") },
        confirmButton = {
            TextButton(onClick = {
                confirmHide = false
                scope.launch { val err = Pesu.chatAction(context, thread.chatId, "hide"); toast(err); if (err == null) onBack() }
            }) { Text("Delete", color = cs.error) }
        },
        dismissButton = { TextButton(onClick = { confirmHide = false }) { Text("Cancel") } },
    )
    acting?.let { m ->
        MessageActions(
            text = m.text, canEdit = m.mine && m.text.isNotBlank(), canDelete = m.mine,
            onEdit = { editing = m; draft = m.text }, onDelete = { deleting = m }, onDismiss = { acting = null },
        )
    }
    deleting?.let { m -> DeleteMessageDialog(onDelete = { scope.launch { toast(thread.delete(m)) } }, onDismiss = { deleting = null }) }
    viewing?.let { url -> PictureViewer(url) { viewing = null } }
}

/** "just now", "5 min ago", "yesterday 9:40 pm"… */
private fun seenText(ms: Long): String {
    val ago = System.currentTimeMillis() - ms
    return when {
        ago < 60_000 -> "just now"
        ago < 60 * 60_000 -> "${ago / 60_000} min ago"
        android.text.format.DateUtils.isToday(ms) -> "today at " + chatTime(ms)
        android.text.format.DateUtils.isToday(ms + android.text.format.DateUtils.DAY_IN_MILLIS) -> "yesterday at " + chatTime(ms)
        else -> chatDay(ms) + " at " + chatTime(ms)
    }
}

private const val PENDING = 3

/** A message's photo, video (with its length and ▶), file or voice note. */
@Composable
internal fun TalkMedia(md: PesuMediaDto, fg: Color, onPicture: (String) -> Unit, onVideo: (String) -> Unit) {
    val ratio = if ((md.width ?: 0) > 0 && (md.height ?: 0) > 0) md.width!!.toFloat() / md.height!! else 1f
    when (md.kind) {
        "image" -> AsyncImage(model = cloudSized(md.url, 600), contentDescription = "Photo", contentScale = ContentScale.Crop,
            modifier = Modifier.width(240.dp).aspectRatio(ratio.coerceIn(0.5f, 2f)).clickable { onPicture(md.url) })
        "video" -> Box(Modifier.width(240.dp).aspectRatio(ratio.coerceIn(0.5f, 2f)).background(Color.Black).clickable { onVideo(md.url) },
            contentAlignment = Alignment.Center) {
            AsyncImage(model = cloudSized(md.url, 600, frame = true), contentDescription = "Video", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, "Play the video", tint = Color.White, modifier = Modifier.size(30.dp))
            }
            Text(seconds(md.seconds), color = Color.White, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .55f)).padding(horizontal = 5.dp))
        }
        "file" -> FileRow(md, fg)
        else -> VoiceRow(md, fg)
    }
}

/** A file in a message: its name and size; tap to download. */
@Composable
private fun FileRow(md: PesuMediaDto, fg: Color) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.width(240.dp).clickable {
            com.agani.syncup.downloads.Downloads.start(com.agani.syncup.downloads.DownloadRequest(url = md.url), md.name)
            Toast.makeText(context, "Downloading ${md.name ?: "the file"}", Toast.LENGTH_SHORT).show()
        }.padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Icon(Icons.Rounded.AttachFile, null, tint = fg, modifier = Modifier.size(26.dp))
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(md.name ?: "File", color = fg, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(md.bytes?.let { com.agani.syncup.devices.Drops.sizeText(it) }?.takeIf { it.isNotBlank() }, "Tap to download")
                .joinToString(" · "), color = fg.copy(alpha = .8f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun VoiceRow(md: PesuMediaDto, fg: Color) {
    val on = VoicePlayer.playing == md.url
    LaunchedEffect(on) { while (on) { VoicePlayer.tick(); delay(250) } }
    val total = ((md.seconds ?: 0.0) * 1000).toInt().coerceAtLeast(1)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(230.dp).padding(horizontal = 6.dp, vertical = 4.dp)) {
        IconButton(onClick = { VoicePlayer.toggle(md.url) }) {
            Icon(if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (on) "Stop" else "Play the voice note", tint = fg)
        }
        LinearProgressIndicator(
            progress = { if (on) (VoicePlayer.positionMs.toFloat() / (VoicePlayer.durationMs.takeIf { it > 0 } ?: total)).coerceIn(0f, 1f) else 0f },
            color = fg, trackColor = fg.copy(alpha = .3f), modifier = Modifier.weight(1f).clip(CircleShape),
        )
        Text(seconds(md.seconds), color = fg, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp, end = 6.dp))
    }
}

private val REASONS = listOf(
    "spam" to "Spam or scam",
    "abuse" to "Harassment or hate",
    "sexual" to "Sexual content",
    "child" to "A child may be at risk",
    "threat" to "Threats or violence",
    "other" to "Something else",
)

@Composable
internal fun ReportDialog(peer: PesuPersonDto, onDismiss: () -> Unit, onReport: (reason: String, note: String, block: Boolean) -> Unit) {
    var reason by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var alsoBlock by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Report ${peer.label}?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("We'll see the latest messages in this chat — no other chats.", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                REASONS.forEach { (key, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
                        .selectable(selected = reason == key, onClick = { reason = key }).padding(vertical = 2.dp)) {
                        RadioButton(selected = reason == key, onClick = { reason = key })
                        Text(label, fontSize = 15.sp)
                    }
                }
                OutlinedTextField(value = note, onValueChange = { note = it.take(1000) }, label = { Text("Anything else? (optional)") },
                    maxLines = 3, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                CheckLine(alsoBlock, { alsoBlock = it }, "Also block them", Modifier.padding(top = 4.dp))
            }
        },
        confirmButton = { TextButton(enabled = reason != null, onClick = { onReport(reason!!, note, alsoBlock) }) { Text("Report", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
