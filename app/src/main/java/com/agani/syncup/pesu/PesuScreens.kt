package com.agani.syncup.pesu

import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.LockReset
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import com.agani.syncup.ui.theme.appCard
import com.agani.syncup.ui.theme.CardShape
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
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonAddAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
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
import com.agani.syncup.ui.ChatSearchBar
import com.agani.syncup.ui.EmojiPickerSheet
import com.agani.syncup.ui.LinkCard
import com.agani.syncup.ui.MessageMenu
import com.agani.syncup.ui.ReactionChip
import com.agani.syncup.ui.ReplyQuote
import com.agani.syncup.ui.WhoReacted
import com.agani.syncup.ui.WhoReactedSheet
import com.agani.syncup.ui.openInSyncUp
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
/** A person's own colour, everywhere in Talk. */
internal fun avatarColour(code: String): Long = AVATAR[(code.hashCode() and 0x7fffffff) % AVATAR.size]

/** A Cloudinary file at a light size: pictures as they are, videos as their first frame. */
internal fun cloudSized(url: String, side: Int, frame: Boolean = false): String {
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
internal fun Avatar(person: PesuPersonDto, size: Int = 44, dot: Boolean = true) {
    if (person.code == com.agani.syncup.calls.SUPPORT_CODE) {  // on a call with SyncUp Support
        Box(Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.SupportAgent, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size((size * 0.55).dp))
        }
        return
    }
    val letters = com.agani.syncup.ui.initials(person.name, empty = person.code.take(2))
    Box {
        Box(Modifier.size(size.dp).clip(CircleShape).background(Color(avatarColour(person.code))),
            contentAlignment = Alignment.Center) {
            Text(letters, color = Color.White, fontWeight = FontWeight.Medium, fontSize = (size * 0.34).sp)
        }
        // Online now (user, 11 Dec 2026: the dot everywhere a person shows).
        if (dot && TalkPresence.online[person.code] == true) com.agani.syncup.ui.OnlineDot(Modifier.align(Alignment.BottomEnd), size = if (size >= 40) 13 else 11)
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
fun PesuScreen(onBack: () -> Unit, start: String? = null, onStartUsed: () -> Unit = {},
               support: TalkSupport? = null, onOpenSupport: () -> Unit = {}, onSignIn: (() -> Unit)? = null) {
    val context = LocalContext.current
    remember { Pesu.init(context) }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    var openGroup by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(start) {
        if (start == "web") {
            open = null; openGroup = null; Pesu.showLinked = true  // "Not you?" after a browser was linked
        } else if (start != null && start.startsWith("group:")) {
            start.removePrefix("group:").toLongOrNull()?.let { open = null; openGroup = it }
        } else start?.removePrefix("chat:")?.toLongOrNull()?.let { openGroup = null; open = it }
        if (start != null) { Pesu.showSettings = false; onStartUsed() }
    }
    LaunchedEffect(Unit) { Pesu.loadMe(context) }
    val scope = rememberCoroutineScope()
    // Locked chats close again when Talk is left, or after a minute away from the app (a photo picker doesn't count).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var awayAt = 0L
        val watch = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) awayAt = System.currentTimeMillis()
            if (e == androidx.lifecycle.Lifecycle.Event.ON_START && awayAt > 0 && System.currentTimeMillis() - awayAt > 60_000) {
                TalkLock.close(); Pesu.showLocked = false
            }
        }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch); TalkLock.close(); Pesu.showLocked = false }
    }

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
        } else androidx.compose.runtime.CompositionLocalProvider(LocalTalkHost provides TalkHost(support, onOpenSupport, onSignIn)) {
            PesuPages(onBack, open, { open = it }, openGroup, { openGroup = it }, me, scope)
        }
    }
}

@Composable
private fun PesuPages(
    onBack: () -> Unit, open: Long?, setOpen: (Long?) -> Unit, openGroup: Long?, setOpenGroup: (Long?) -> Unit,
    me: PesuMeDto?, scope: kotlinx.coroutines.CoroutineScope,
) {
    val context = LocalContext.current
    // Someone's Talk ID from a QR / link (user, 1 Jan 2027): straight to the chat I have with them, whatever was open.
    val ready = Pesu.loaded && me?.agreed == true && !me.banned
    LaunchedEffect(Pesu.pendingCode, ready) {
        val code = Pesu.pendingCode?.takeIf { ready } ?: return@LaunchedEffect
        if (!Pesu.chatsLoaded) Pesu.refresh(context)
        val chat = (Pesu.chats + Pesu.requests).firstOrNull { it.peer.code == code }
        Pesu.showSettings = false; Pesu.showLinked = false; Pesu.showLocked = false
        setOpenGroup(null); setOpen(chat?.id)
        if (chat == null) Pesu.newChatWith = code
        Pesu.pendingCode = null
    }
    when {
        !Pesu.loaded -> Gate(onBack) {
            val err = Pesu.loadError
            if (err != null) {
                EmptyState(Icons.Rounded.ErrorOutline, "Can't open Talk", err, action = "Try again", onAction = { scope.launch { Pesu.loadMe(context) } })
            } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        me == null || !me.agreed -> Welcome(onBack, me)
        me.banned -> Banned(onBack)
        // Talk → Linked devices: Talk on a computer's browser (TalkWebUi.kt).
        Pesu.showLinked -> {
            BackHandler { Pesu.showLinked = false }
            LinkedDevicesPage(onBack = { Pesu.showLinked = false })
        }
        // Talk → ⚙: a page, not a sheet (user, 12 Dec 2026). Linked devices opens over it; Back returns here.
        Pesu.showSettings -> TalkSettingsPage(onBack = { Pesu.showSettings = false })
        // A locked chat (from a notification, or after Talk was left): the PIN / fingerprint first (TalkLock).
        open != null && !TalkLock.open && lockedOrUnknown(open) -> LockedGate(open, onBack = { setOpen(null) })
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
        Pesu.showLocked && TalkLock.open -> {
            BackHandler { Pesu.showLocked = false }
            LockedChatsPage(onBack = { Pesu.showLocked = false }, onOpen = { setOpen(it) })
        }
        else -> Home(onBack, onOpen = { setOpen(it) }, onOpenGroup = { setOpenGroup(it) })
    }
}

/** A chat id that's locked, or not in the list yet (a notification before the list came): ask before showing it. */
@Composable
private fun lockedOrUnknown(id: Long): Boolean {
    val c = (Pesu.chats + Pesu.requests).firstOrNull { it.id == id }
    return c == null && !Pesu.chatsLoaded || c?.locked == true
}

/** A locked chat opened from outside (a notification): the PIN / fingerprint, then the chat. */
@Composable
private fun LockedGate(id: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(id) { if (!Pesu.chatsLoaded) Pesu.refresh(context); asking = true }
    BackHandler(onBack = onBack)
    Gate(onBack) {
        if (!Pesu.chatsLoaded) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else EmptyState(Icons.Rounded.Lock, "Locked chat", "Open it with your Talk chat PIN or fingerprint.", action = "Open", onAction = { asking = true })
    }
    if (asking && Pesu.chatsLoaded) UnlockDialog(onDismiss = { asking = false }, onOpen = { asking = false })
}

/** The row that appears on top of the chats after pulling down: "Locked chats". */
@Composable
private fun LockedChatsRow(onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val unread = (Pesu.chats + Pesu.requests).any { it.locked && it.unread > 0 }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Lock, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text("Locked chats", fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(if (unread) "New messages" else "Open with your PIN or fingerprint", fontSize = 14.sp, color = cs.onSurfaceVariant)
        }
        if (unread) Box(Modifier.size(10.dp).clip(CircleShape).background(cs.primary))
    }
}

/** Talk → Locked chats, once opened: the chats hidden from the list. "Lock" (or leaving Talk) closes them again. */
@Composable
private fun LockedChatsPage(onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    Polling(8_000) { Pesu.refresh(context) }
    val list = (Pesu.chats + Pesu.requests).filter { it.locked }
    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        ToolTopBar("Locked chats", onBack) {
            BarIcon(Icons.Rounded.Lock, "Lock now") { TalkLock.close(); onBack() }
        }
        if (list.isEmpty()) EmptyState(Icons.Rounded.Lock, "No locked chats", "Open a chat, tap ⋮, then Lock chat. It moves here.")
        else LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
            items(list, key = { it.id }) { c -> ChatRow(c) { onOpen(c.id) } }
            item(key = "note") {
                Text("These chats don't show in your list, and their notifications say only \"You got 1 new message\".",
                    fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(20.dp))
            }
        }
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
            // An account's ID (11 Dec 2026): one quick step — just the tick; a name to show is in Talk settings.
            if (ready == null) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                    label = { Text("Name to show (optional)") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                )
                Text("People see this name with your ID. Leave it blank to stay just an ID.", fontSize = 12.sp, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            }
            CheckLine(agree, { agree = it }, "I agree to the Talk rules", Modifier.padding(top = if (ready == null) 16.dp else 24.dp))
            TextButton(onClick = { openPage(context, Pesu.termsUrl, "Talk rules") }, enabled = Pesu.termsUrl.isNotBlank(),
                modifier = Modifier.padding(start = 36.dp)) { Text("Read the rules") }
            error?.let { Text(it, color = cs.error, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
            Button(
                onClick = { busy = true; error = null; scope.launch { error = Pesu.start(context, name); busy = false } },
                enabled = agree && !busy,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp),
            ) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(if (ready != null) "Start using Talk" else "Get my Talk ID") }
            // Signed out: Talk works with an anonymous ID as before — or sign in, and the account's ID is used.
            val signIn = LocalTalkHost.current.onSignIn
            if (ready == null && signIn != null) Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) {
                Text("Have a SyncUp account?", fontSize = 14.sp, color = cs.onSurfaceVariant)
                TextButton(onClick = signIn) { Text("Sign in") }
            }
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
    var showQr by remember { mutableStateOf(false) }
    var searchAll by rememberSaveable { mutableStateOf(false) }
    // Locked chats (TalkLock): nothing shows until the list is pulled down (or the PIN is typed in search).
    var revealLocked by remember { mutableStateOf(false) }
    var unlocking by remember { mutableStateOf(false) }
    val hasLocked = (Pesu.chats + Pesu.requests).any { it.locked }
    val pullDown = with(LocalDensity.current) { 110.dp.toPx() }
    val pull = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            var pulled = 0f
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset,
                                      source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (available.y > 0f) { pulled += available.y; if (pulled > pullDown) { revealLocked = true; pulled = 0f } } else if (available.y < 0f) pulled = 0f
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity { pulled = 0f; return androidx.compose.ui.unit.Velocity.Zero }
        }
    }
    fun openLocked() { if (TalkLock.open) Pesu.showLocked = true else unlocking = true }
    val support = LocalTalkHost.current.support
    val onOpenSupport = LocalTalkHost.current.onOpenSupport
    // Someone's Talk ID from a QR / link, and no chat with them yet: New chat, filled in.
    LaunchedEffect(Pesu.newChatWith) {
        Pesu.newChatWith?.let { newChatCode = it; newChat = true; Pesu.newChatWith = null }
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
        if (support != null) Pesu.refreshSupport(context)
        firstLoad = false
    }
    // The chat with admin has news (a message, a call): its row follows at once too.
    val supportNews = com.agani.syncup.chat.ChatEvents.pings
    LaunchedEffect(supportNews) { if (supportNews > 0 && support != null && listInFront) Pesu.refreshSupport(context) }

    WatchPresence((Pesu.chats + Pesu.requests).map { it.peer.code }, agents = support != null && !support.agent)
    if (searchAll) {
        TalkSearchPage(
            onBack = { searchAll = false },
            onOpenChat = { id, msg -> searchAll = false; Pesu.pendingJump = msg?.let { "chat:$id" to it }; onOpen(id) },
            onOpenGroup = { id, msg -> searchAll = false; Pesu.pendingJump = msg?.let { "group:$id" to it }; onOpenGroup(id) },
            onLocked = { searchAll = false; Pesu.showLocked = true },
        )
        return
    }
    Box(Modifier.fillMaxSize().background(cs.surface)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            ToolTopBar("Talk", onBack) {
                BarIcon(Icons.Rounded.Search, "Search Talk") { searchAll = true }
                BarIcon(Icons.Rounded.Settings, "Talk settings") { Pesu.showSettings = true }
            }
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
            LaunchedEffect(tab, listInFront) { if (listInFront) blocked = Pesu.blocked(context).getOrNull() ?: blocked }
            // A pill shows only when it has something in it (user, 11 Dec 2026); only Chats left → no pills at all.
            val showRequests = Pesu.requests.isNotEmpty()
            val showGroups = signedIn && Pesu.groups.isNotEmpty()
            val showBlocked = !blocked.isNullOrEmpty()
            LaunchedEffect(showRequests, showGroups, showBlocked) {
                if ((tab == 1 && !showRequests) || (tab == 2 && !showGroups) || (tab == 3 && !showBlocked)) tab = 0
            }
            if (showRequests || showGroups || showBlocked) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Chats") })
                    if (showRequests) FilterChip(selected = tab == 1, onClick = { tab = 1 },
                        label = { Text("Requests · ${Pesu.requests.size}") })
                    if (showGroups) FilterChip(selected = tab == 2, onClick = { tab = 2 },
                        label = { Text(Pesu.unreadGroups.takeIf { it > 0 }?.let { "Groups · $it" } ?: "Groups") })
                    if (showBlocked) FilterChip(selected = tab == 3, onClick = { tab = 3 },
                        label = { Text("Blocked · ${blocked?.size ?: 0}") })
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val rows = (if (tab == 0) Pesu.chats else Pesu.requests).filter { !it.locked }
                val lockedRow = tab == 0 && revealLocked && hasLocked
                // "SyncUp Support" is just a chat (user, 11 Dec 2026): among the others, by its newest message.
                val supportLast = Pesu.support?.last
                val supportAt = supportLast?.atMs ?: 0L
                val supportAfter = if (tab == 0 && support != null) rows.indexOfFirst { it.atMs < supportAt }.let { if (it < 0) rows.size else it } else -1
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
                    rows.isEmpty() && tab == 0 && support != null -> LazyColumn(Modifier.nestedScroll(pull).fillMaxSize()) {
                        if (lockedRow) item(key = "locked") { LockedChatsRow { openLocked() } }
                        item(key = "support") { SupportRow(support, onOpenSupport) }
                    }
                    rows.isEmpty() && tab == 0 && hasLocked -> LazyColumn(Modifier.nestedScroll(pull).fillMaxSize()) {
                        if (lockedRow) item(key = "locked") { LockedChatsRow { openLocked() } }
                        else item(key = "empty") { Box(Modifier.fillParentMaxSize()) { EmptyState(Icons.Rounded.Forum, "No chats yet", "Tap + and enter someone's Talk ID, or share yours.") } }
                    }
                    rows.isEmpty() && tab == 0 -> EmptyState(Icons.Rounded.Forum, "No chats yet", "Tap + and enter someone's Talk ID, or share yours.")
                    rows.isEmpty() -> EmptyState(Icons.Rounded.PersonAddAlt, "No requests", "When someone new asks to chat, it shows here.")
                    else -> LazyColumn(Modifier.nestedScroll(pull), contentPadding = PaddingValues(bottom = 96.dp)) {
                        if (lockedRow) item(key = "locked") { LockedChatsRow { openLocked() } }
                        rows.forEachIndexed { i, c ->
                            if (i == supportAfter && support != null) item(key = "support") { SupportRow(support, onOpenSupport) }
                            item(key = c.id) { if (tab == 0) ChatRow(c) { onOpen(c.id) } else RequestRow(c, onOpen = { onOpen(c.id) }) }
                        }
                        if (supportAfter == rows.size && support != null) item(key = "support") { SupportRow(support, onOpenSupport) }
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

    if (unlocking) UnlockDialog(onDismiss = { unlocking = false }) { unlocking = false; Pesu.showLocked = true }
    if (newChat) NewChatSheet(initial = newChatCode, onDismiss = { newChat = false; newChatCode = "" },
        onOpened = { newChat = false; newChatCode = ""; onOpen(it) })
    if (showQr) com.agani.syncup.qr.QrDialog(
        "My Talk ID", com.agani.syncup.qr.Qr.PESU, me.code, com.agani.syncup.qr.Qr.syncShown(me.shown),
        "Scan with SyncUp (Talk → + → Scan QR) or any camera to message me.", onDismiss = { showQr = false },
    )
}

/** "SyncUp Support" in Talk (user, 11 Dec 2026): the chat with admin, as a Talk chat — [unread] from the admin. */
data class TalkSupport(val unread: Int, val agent: Boolean = false)

/** What Talk gets from the app around it: SyncUp Support (signed in, not an agent) and Sign in (signed out). */
internal class TalkHost(val support: TalkSupport?, val onOpenSupport: () -> Unit, val onSignIn: (() -> Unit)?)

internal val LocalTalkHost = androidx.compose.runtime.staticCompositionLocalOf { TalkHost(null, {}, null) }

/** The chat with admin among Talk's chats (opens the same chat; a support agent gets the inbox). */
@Composable
private fun SupportRow(s: TalkSupport, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val last = Pesu.support?.last
    val unread = Pesu.support?.count ?: s.unread
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Box {
            Box(Modifier.size(44.dp).clip(CircleShape).background(cs.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.SupportAgent, null, tint = cs.onPrimary, modifier = Modifier.size(24.dp))
            }
            if (TalkPresence.agents) com.agani.syncup.ui.OnlineDot(Modifier.align(Alignment.BottomEnd))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (s.agent) "SyncUp Support · inbox" else "SyncUp Support", fontSize = 16.sp,
                    fontWeight = if (unread > 0) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.Verified, "Official", tint = cs.primary, modifier = Modifier.padding(start = 4.dp).size(16.dp))
            }
            val said = when {
                last == null -> if (s.agent) "People's chats with SyncUp" else "Ask us anything — we'll reply here"
                else -> (if (last.sender == "user" && !s.agent) "You: " else "") +
                    com.agani.syncup.calls.CallLine.line(last.body, mine = last.sender == (if (s.agent) "admin" else "user")).ifBlank { if (last.image) "📷 Photo" else "Message" }
            }
            Text(said, fontSize = 14.sp, color = if (unread > 0) cs.onSurface else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (last != null) Text(timeText(last.atMs), fontSize = 12.sp, color = if (unread > 0) cs.primary else cs.onSurfaceVariant)
            if (unread > 0) Box(Modifier.padding(top = 4.dp).clip(CircleShape).background(cs.primary).padding(horizontal = 7.dp, vertical = 1.dp)) {
                Text(if (unread > 99) "99+" else unread.toString(), color = cs.onPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun ChatRow(c: PesuChatDto, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val sub = when {
        c.state == "declined" -> "Didn't accept your request"
        c.state == "request" && c.iAsked -> "Request sent · " + Pesu.preview(c.last)
        c.blocked -> "Blocked"
        c.peer.gone -> "Can't get messages"
        // They reacted to my message after the last one: "Kavi reacted ❤️ to "See you at 6"" (no unread count).
        c.reacted != null && c.unread == 0 -> "${c.peer.label} reacted ${c.reacted.emoji} to " +
            (c.reacted.text.takeIf { it.isNotBlank() }?.let { "\"$it\"" } ?: Pesu.kindWord(c.reacted.kind)?.lowercase()?.let { "your $it" } ?: "your message")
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
    var who by rememberSaveable { mutableStateOf(com.agani.syncup.qr.Qr.codeOf(initial).take(8)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // No message here (user, 12 Dec 2026): find them, open the chat, write there. They hear nothing until the first message.
    fun go() {
        if ((if (byFind) who.isBlank() else who.length != 8) || busy) return
        busy = true
        error = null
        scope.launch {
            val r = if (byFind) Pesu.find(context, who, "") else Pesu.startChat(context, who, "")
            busy = false
            r.onSuccess { Pesu.refresh(context); onOpened(it.id) }.onFailure { error = it.message }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding()) {
            Text("New chat", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            if (Pesu.canFind) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !byFind, onClick = { byFind = false; who = ""; error = null }, label = { Text("Talk ID") })
                FilterChip(selected = byFind, onClick = { byFind = true; who = ""; error = null }, label = { Text("Email or phone") })
            }
            if (!byFind) {
                Text("Their Talk ID", fontSize = 14.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                com.agani.syncup.ui.CodeInput(who, { who = it; error = null }, 8, onDone = { go() })
            } else OutlinedTextField(
                value = who,
                onValueChange = { who = it.take(120); error = null },
                singleLine = true,
                label = { Text("Their email or phone number") },
                placeholder = { Text("name@example.com or 98765 43210") },
                keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { go() }),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
            if (!byFind) TextButton(onClick = {
                com.agani.syncup.qr.Qr.scan(context, onCode = { t ->
                    val found = com.agani.syncup.qr.Qr.parse(t)
                    if (found != null && found.first != com.agani.syncup.qr.Qr.PESU) { onDismiss(); com.agani.syncup.qr.Qr.open(t); return@scan }
                    who = found?.second ?: com.agani.syncup.qr.Qr.codeOf(t).take(8)
                    error = null
                    go()  // scanned: straight into the chat
                }, onError = { error = it })
            }) { Text("Scan their QR code") }
            Text(if (byFind) "The chat opens. When you send your first message, they get a request to accept. You only find people who let themselves be found."
                else "The chat opens. They see it when you send your first message.",
                fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            error?.let { Text(it, color = cs.error, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
            Button(
                enabled = (if (byFind) who.isNotBlank() else who.length == 8) && !busy,
                onClick = { go() },
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 48.dp),
            ) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(if (byFind) "Find and open chat" else "Open chat") }
        }
    }
}

// ============================================================================================== settings
/**
 * Talk → ⚙: a page of its own (user, 12 Dec 2026), made friendlier the same day: who I am on top (name, Talk ID),
 * then cards like SyncUp's own Settings — Privacy, Chats, Help, and Delete on its own at the bottom.
 */
@Composable
private fun TalkSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val me = Pesu.me ?: return
    var editName by remember { mutableStateOf(false) }
    var blocked by remember { mutableStateOf<List<PesuPersonDto>?>(null) }
    var showBlocked by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pinDialog by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var bio by remember { mutableStateOf(TalkLock.biometric(context)) }
    var whoCalls by remember { mutableStateOf(false) }
    fun say(msg: String?) { msg?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    LaunchedEffect(Unit) { blocked = Pesu.blocked(context).getOrNull() }
    BackHandler(onBack = onBack)
    remember { com.agani.syncup.ui.ChatPrefs.load(context) }

    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        ToolTopBar("Talk settings", onBack)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 28.dp)) {
            // ---- me
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().appCard(CardShape)
                .clickable { editName = true }.padding(16.dp)) {
                Avatar(PesuPersonDto(code = me.code, name = me.name), 60)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(me.name.ifBlank { "Add your name" }, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                        color = if (me.name.isBlank()) cs.primary else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(com.agani.syncup.qr.Qr.syncShown(me.shown.ifBlank { me.code }), fontSize = 14.sp, color = cs.onSurfaceVariant, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 2.dp))
                    Text(if (me.account) "Signed in · your Talk ID" else "Your Talk ID on this phone", fontSize = 12.sp, color = cs.onSurfaceVariant)
                }
                IconButton(onClick = {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(com.agani.syncup.qr.Qr.syncShown(me.shown.ifBlank { me.code })))
                    say("Talk ID copied")
                }) { Icon(Icons.Rounded.ContentCopy, "Copy my Talk ID", tint = cs.onSurfaceVariant) }
                Icon(Icons.Rounded.Edit, "Change name", tint = cs.primary, modifier = Modifier.size(20.dp))
            }

            // ---- privacy
            CardTitle("Privacy")
            Column(Modifier.fillMaxWidth().appCard(CardShape)) {
                SettingSwitch(Icons.Rounded.MarkChatUnread, Color(0xFF2563EB), "Requests first",
                    "New people send a request; you choose who chats with you", me.requestsFirst) {
                    scope.launch { say(Pesu.save(context, requestsFirst = it)) }
                }
                if (me.account) {
                    CardLine()
                    SettingSwitch(Icons.Rounded.PersonSearch, Color(0xFF7C3AED), "Findable by email or phone",
                        "Signed-in people who know them can send you a request", me.findable) {
                        scope.launch { say(Pesu.save(context, findable = it)) }
                    }
                }
                CardLine()
                // Battery sharing (TalkBattery, user 12 Dec 2026): on for everyone by default, one switch.
                SettingSwitch(Icons.Rounded.BatteryChargingFull, Color(0xFF16A34A), "Share my battery",
                    "People you chat with see your level and when you're charging — nothing else", me.batteryShare != "off") {
                    scope.launch { say(Pesu.save(context, batteryShare = if (it) "on" else "off")) }
                }
                if (me.calls) {
                    CardLine()
                    Box {
                        SettingLink(Icons.Rounded.Call, Color(0xFF0284C7), "Who can call me", callsFrom(me.callsFrom), trailing = Icons.Rounded.KeyboardArrowDown) { whoCalls = true }
                        DropdownMenu(expanded = whoCalls, onDismissRequest = { whoCalls = false }) {
                            (if (me.account) listOf("", "people", "off") else listOf("", "off")).forEach { k ->
                                DropdownMenuItem(text = { Text(callsFrom(k)) },
                                    trailingIcon = { if (me.callsFrom == k) Icon(Icons.Rounded.Check, "Chosen", tint = cs.primary) },
                                    onClick = { whoCalls = false; scope.launch { say(Pesu.save(context, callsFrom = k)) } })
                            }
                        }
                    }
                    // Android 14+: without this, a call shows only as a notification while the phone is locked.
                    if (!com.agani.syncup.calls.CallNotice.fullScreen(context)) {
                        CardLine()
                        SettingLink(Icons.Rounded.ScreenLockPortrait, Color(0xFFEA580C), "Show calls on the lock screen", "Turn it on in the phone's settings, so a call opens full screen",
                            trailing = Icons.AutoMirrored.Rounded.OpenInNew) {
                            runCatching { context.startActivity(android.content.Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", android.net.Uri.fromParts("package", context.packageName, null))) }
                        }
                    }
                }
                CardLine()
                val list = blocked
                SettingLink(Icons.Rounded.Block, Color(0xFFDC2626), "Blocked",
                    when { list == null -> "Loading…"; list.isEmpty() -> "No one"; list.size == 1 -> "1 person"; else -> "${list.size} people" },
                    trailing = if (showBlocked) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    enabled = !list.isNullOrEmpty()) { showBlocked = !showBlocked }
                if (showBlocked) list.orEmpty().forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 70.dp, end = 12.dp, top = 2.dp, bottom = 6.dp)) {
                        Avatar(p, 34)
                        Text(p.label, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(horizontal = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = {
                            scope.launch { say(Pesu.block(context, p.code, false)); blocked = Pesu.blocked(context).getOrNull() }
                        }) { Text("Unblock") }
                    }
                }
            }

            // ---- locked chats (TalkLock, user 12 Dec 2026): Talk's own PIN, the fingerprint if wanted, Forgot PIN
            CardTitle("Locked chats")
            Column(Modifier.fillMaxWidth().appCard(CardShape)) {
                SettingLink(Icons.Rounded.Lock, Color(0xFF475569),
                    if (me.lockPin) "Change chat lock PIN" else "Set a chat lock PIN",
                    if (me.lockPin) "Only for Talk's locked chats" else "Then lock a chat from its ⋮ menu") { pinDialog = true }
                if (me.lockPin && TalkLock.canBiometric(context)) {
                    CardLine()
                    SettingSwitch(Icons.Rounded.Fingerprint, Color(0xFF16A34A), "Unlock with fingerprint",
                        "Open locked chats with this phone's fingerprint", bio) { bio = it; TalkLock.setBiometric(context, it) }
                }
                if (me.lockPin) {
                    CardLine()
                    SettingLink(Icons.Rounded.LockReset, Color(0xFFDC2626), "Forgot PIN?", "Reset it — your locked chats come back to the list") { confirmReset = true }
                }
            }
            Text("Locked chats are hidden. Pull down on your chats, or type your PIN in Talk's search, to find them.",
                fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp))

            // ---- chats
            CardTitle("Chats")
            Column(Modifier.fillMaxWidth().appCard(CardShape)) {
                SettingSwitch(Icons.AutoMirrored.Rounded.Send, Color(0xFF0284C7), "Enter to send",
                    if (com.agani.syncup.ui.ChatPrefs.enterToSend) "The keyboard's Enter key sends" else "Enter starts a new line",
                    com.agani.syncup.ui.ChatPrefs.enterToSend) { com.agani.syncup.ui.ChatPrefs.setEnterToSend(context, it) }
                CardLine()
                SettingLink(Icons.Rounded.Laptop, Color(0xFF4F46E5), "Linked devices", "Use Talk in a computer's browser") { Pesu.showLinked = true }
            }

            // ---- help
            CardTitle("Help")
            Column(Modifier.fillMaxWidth().appCard(CardShape)) {
                SettingLink(Icons.Rounded.Gavel, Color(0xFFCA8A04), "Talk rules", "What's allowed in Talk",
                    trailing = Icons.AutoMirrored.Rounded.OpenInNew, enabled = Pesu.termsUrl.isNotBlank()) { openPage(context, Pesu.termsUrl, "Talk rules") }
                CardLine()
                SettingLink(Icons.Rounded.Shield, Color(0xFFDB2777), "Child safety standards", "How Talk keeps young people safe",
                    trailing = Icons.AutoMirrored.Rounded.OpenInNew, enabled = Pesu.childSafetyUrl.isNotBlank()) { openPage(context, Pesu.childSafetyUrl, "Child safety") }
            }

            // ---- delete, on its own
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(top = 22.dp).fillMaxWidth().heightIn(min = 56.dp).appCard(CardShape)
                    .clickable { confirmDelete = true }.padding(horizontal = 16.dp)) {
                Icon(Icons.Rounded.DeleteOutline, null, tint = cs.error, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Delete my Talk ID", color = cs.error, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            Text("Deletes every chat you're in, for the other people too.", fontSize = 12.sp, color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }
    }
    if (editName) TalkNameDialog(me.name, onDismiss = { editName = false }) { name ->
        scope.launch { val err = Pesu.save(context, name = name); say(err ?: "Name saved"); if (err == null) editName = false }
    }
    if (confirmDelete) DeleteDialog(onDismiss = { confirmDelete = false }) {
        scope.launch { say(Pesu.deleteMe(context)); onBack() }
    }
    if (pinDialog) SetPinDialog(hasPin = me.lockPin, onDismiss = { pinDialog = false }) {
        pinDialog = false
        say(if (me.lockPin) "PIN changed" else "PIN set. Lock a chat from its ⋮ menu.")
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Reset your chat lock PIN?") },
        text = { Text("Every locked chat goes back to your normal chat list, where anyone using this phone can see it. Nothing is deleted. You can set a new PIN after.") },
        confirmButton = { TextButton(onClick = { confirmReset = false; scope.launch { say(TalkLock.reset(context) ?: "PIN reset. Your chats are back in the list."); bio = false } }) { Text("Reset", color = cs.error) } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
    )
}

private fun callsFrom(k: String) = when (k) {
    "people" -> "Only my People connections"
    "off" -> "Nobody"
    else -> "Everyone I chat with"
}

@Composable
private fun CardTitle(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 22.dp, bottom = 8.dp))
}

@Composable
private fun CardLine() {
    HorizontalDivider(Modifier.padding(start = 70.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

/** A round tinted icon, the way SyncUp's Settings and Tools show them. */
@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun SettingSwitch(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, title: String, sub: String,
                          checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }
        .padding(horizontal = 14.dp, vertical = 12.dp)) {
        RoundIcon(icon, tint)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(sub, fontSize = 13.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SettingLink(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, title: String, sub: String,
                        trailing: androidx.compose.ui.graphics.vector.ImageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 12.dp)) {
        RoundIcon(icon, tint)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(sub, fontSize = 13.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant)
        }
        if (enabled) Icon(trailing, null, tint = cs.onSurfaceVariant)
    }
}

@Composable
private fun TalkNameDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    val typed = name.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Name to show in Talk") },
        text = {
            OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, singleLine = true, label = { Text("Name") },
                supportingText = { Text("People you chat with see this name.") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { TextButton(enabled = typed.isNotBlank() && typed != current, onClick = { onSave(typed) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
    var viewingMsg by remember { mutableStateOf<PesuMessageDto?>(null) }  // the message it's in (Forward from the viewer)
    var menu by remember { mutableStateOf(false) }
    var attach by remember { mutableStateOf(false) }
    var gifFor by remember { mutableStateOf<com.agani.syncup.pesu.TalkTarget?>(null) }
    // 📎 → Cloud (user, 12 Dec 2026): files from the person's own Cloud, copied into the chat by Cloudinary.
    var cloudFor by remember { mutableStateOf<com.agani.syncup.pesu.TalkTarget?>(null) }
    
    var locating by remember { mutableStateOf(false) }
    var batterySheet by remember { mutableStateOf(false) }  // both batteries, to send one
    var reporting by remember { mutableStateOf(false) }
    var setPinFirst by remember { mutableStateOf(false) }
    var confirmHide by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }  // the person's info page (battery card)
    val recorder = remember { VoiceRecorder(context) }
    var recording by remember { mutableStateOf(false) }
    var recordMs by remember { mutableLongStateOf(0L) }
    val list = rememberLazyListState()
    var acting by remember { mutableStateOf<PesuMessageDto?>(null) }  // held: react, Reply, Forward, Copy, Edit, Delete, Report
    var editing by remember { mutableStateOf<PesuMessageDto?>(null) }
    var deleting by remember { mutableStateOf<PesuMessageDto?>(null) }
    var replyTo by remember { mutableStateOf<PesuMessageDto?>(null) }
    var picking by remember { mutableStateOf<PesuMessageDto?>(null) }  // "+": every emoji
    var whoFor by remember { mutableStateOf<Long?>(null) }  // who reacted to this message
    var forwarding by remember { mutableStateOf<PesuMessageDto?>(null) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Long>>(emptyList()) }
    var foundAt by remember { mutableStateOf(0) }
    var looking by remember { mutableStateOf(false) }
    var flashId by remember { mutableStateOf<Long?>(null) }
    var jumpToLater by remember { mutableStateOf<Long?>(null) }
    fun toast(msg: String?) { msg?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    val myCode = Pesu.me?.code.orEmpty()

    // Seen here — only while this chat is in front (left in the background, new messages still notify): its
    // notification goes, and the app icon's count with it, even if the notification wasn't tapped.
    val inFront = rememberInFront()
    LaunchedEffect(thread.messages.size, inFront) {
        if (inFront) { com.agani.syncup.push.ChatNotices.clearTalk(context, thread.chatId); com.agani.syncup.push.ChatNotices.clearReacted(context, thread.chatId) }
    }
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
            TalkPresence.online[peer.code] = now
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
    // Opened from a search result: straight to that message.
    LaunchedEffect(thread.loaded) {
        val j = Pesu.pendingJump
        if (thread.loaded && j != null && j.first == "chat:${thread.chatId}") { Pesu.pendingJump = null; jumpToLater = j.second }
    }
    val rows = thread.messages.map { TalkRow(thread.rowKey(it), it.mine, it.atMs, it, null) } +
        thread.pending.map { TalkRow("p${it.key}", true, it.atMs, null, it) }
    LaunchedEffect(rows.lastOrNull()?.key, theyType) { if (list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0) }
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
            .collect { (last, total) -> if (last != null && total > 0 && last >= total - 2 && thread.hasMore) thread.loadOlder() }
    }

    // Go to a message (a quote tapped, a search result): fetched from it to the newest when it isn't here, scrolled
    // to, and it flashes.
    fun jumpTo(id: Long) {
        scope.launch {
            if (!thread.jumpTo(id)) { toast("That message isn't there any more."); return@launch }
            val i = thread.messages.indexOfFirst { it.id == id }
            if (i < 0) return@launch
            val index = thread.pending.size + (thread.messages.lastIndex - i) + (if (theyType) 1 else 0)
            runCatching { list.scrollToItem(index, -200) }
            flashId = null
            delay(50)
            flashId = id
        }
    }
    LaunchedEffect(jumpToLater) { jumpToLater?.let { jumpToLater = null; jumpTo(it) } }
    // Search inside the chat (on the server): the matches newest first; ↑ goes older.
    LaunchedEffect(query, searching) {
        if (!searching) return@LaunchedEffect
        val q = query.trim()
        if (q.length < 2) { found = emptyList(); return@LaunchedEffect }
        delay(400)
        looking = true
        thread.search(q).onSuccess { ids ->
            found = ids
            foundAt = 0
            ids.firstOrNull()?.let { jumpTo(it) }
        }.onFailure { toast(it.message) }
        looking = false
    }

    fun sendMedia(kind: String, uri: android.net.Uri?, file: java.io.File?, gif: Boolean = false) {
        // Words typed go with any attachment; a voice note (recorded [file]) is sent on its own.
        val voice = kind == "audio" && file != null
        val caption = if (voice) "" else draft
        if (!voice) draft = ""
        val answering = replyTo
        replyTo = null
        scope.launch { thread.sendMedia(kind, uri, file, caption, answering, gif)?.let { toast(it); if (draft.isEmpty()) draft = caption } }
    }
    val pickVisual = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            // A GIF stays moving: it goes as a GIF (stored as MP4), not squeezed into a still photo.
            if (mime == "image/gif") sendMedia("image", uri, null, gif = true)
            else sendMedia(if (mime.startsWith("video/")) "video" else "image", uri, null)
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

    /** Call them, or say why not (calls/Calls.kt; the call has a screen of its own). */
    fun ring(video: Boolean) {
        val can = c?.call
        when {
            com.agani.syncup.calls.Calls.busy -> runCatching { context.startActivity(com.agani.syncup.calls.CallActivity.show(context)) }
            Pesu.me?.calls != true -> toast("Calls are switched off right now.")
            can == null -> toast("Calls aren't ready yet. Try again in a moment.")
            !can.ok -> toast(can.why)
            else -> {
                recorder.cancel(); recording = false
                VoicePlayer.stop()
                runCatching { context.startActivity(com.agani.syncup.calls.CallActivity.call(context, thread.chatId, peer, video)) }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        val lastSeen = maxOf(peer.lastSeenMs, wentAt)
        // Their battery is in 📎 → Battery and on their info page, not in ⋮ (user, 1 Jan 2027).
        val subtitle = when {
            theyType -> if (theyRecord) "recording a voice note…" else "typing…"
            online -> if (peer.name.isNotBlank()) "Online · ${peer.syncId}" else "Online"
            lastSeen > 0 -> "Last seen " + seenText(lastSeen)
            else -> peer.syncId.takeIf { peer.name.isNotBlank() }
        }
        if (info && c != null) PersonInfoSheet(
            peer = peer, battery = c.peerBattery,
            status = if (online) "Online" else if (lastSeen > 0) "Last seen " + seenText(lastSeen) else null,
            onDismiss = { info = false },
        )
        if (searching) ChatSearchBar(
            query = query, onQuery = { query = it }, at = foundAt, count = found.size, searching = looking,
            onOlder = { if (foundAt < found.size - 1) { foundAt++; jumpTo(found[foundAt]) } },
            onNewer = { if (foundAt > 0) { foundAt--; jumpTo(found[foundAt]) } },
            onClose = { searching = false; query = ""; found = emptyList() },
        ) else ChatTopBar(
            title = peer.label.ifBlank { "Chat" }, subtitle = subtitle, highlight = theyType, onBack = onBack,
            onTitle = if (c != null) ({ info = true }) else null,
            avatar = {
                Box {
                    Avatar(peer, 40)
                    if (online) Box(Modifier.align(Alignment.BottomEnd).size(13.dp).clip(CircleShape).background(cs.surface).padding(2.dp)) {
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF16A34A)))
                    }
                }
            },
        ) {
            // Call buttons once calls are switched on: between two people in an open chat, not on a TV (no microphone).
            val calls = c != null && c.state == "open" && Pesu.me?.calls == true && !com.agani.syncup.home.TvMode.isTv(context)
            if (calls) {
                val dim = cs.onSurface.copy(alpha = if (c?.call?.ok == true) 1f else 0.38f)
                BarIcon(Icons.Rounded.Videocam, "Video call", tint = dim) { ring(true) }
                BarIcon(Icons.Rounded.Call, "Voice call", tint = dim) { ring(false) }
            } else if (c != null) BarIcon(Icons.Rounded.Search, "Search this chat") { searching = true }
            if (c != null) Box {
                BarIcon(Icons.Rounded.MoreVert, "More") { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (calls) DropdownMenuItem(text = { Text("Search") }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, onClick = { menu = false; searching = true })
                    DropdownMenuItem(text = { Text(if (c.blocked) "Unblock" else "Block") }, leadingIcon = { Icon(Icons.Rounded.Block, null) }, onClick = {
                        menu = false
                        scope.launch { toast(Pesu.block(context, peer.code, !c.blocked)); thread.refresh() }
                    })
                    // Locked chats (TalkLock): a Talk chat PIN first, then it's out of the list.
                    DropdownMenuItem(text = { Text(if (c.locked) "Unlock chat" else "Lock chat") },
                        leadingIcon = { Icon(if (c.locked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, null) }, onClick = {
                            menu = false
                            if (!c.locked && Pesu.me?.lockPin != true) setPinFirst = true
                            else scope.launch {
                                val err = TalkLock.lockChat(context, c.id, !c.locked)
                                toast(err ?: if (c.locked) "Chat unlocked. It's back in your chats." else "Chat locked. Pull down on your chats to find it.")
                                thread.refresh()
                            }
                        })
                    DropdownMenuItem(text = { Text("Report") }, leadingIcon = { Icon(Icons.Rounded.Flag, null) }, onClick = { menu = false; reporting = true })
                    // Clear chat (user, 12 Dec 2026): like Delete chat, but it stays in the list, empty.
                    DropdownMenuItem(text = { Text("Clear chat", color = cs.error) }, leadingIcon = { Icon(Icons.Rounded.ClearAll, null, tint = cs.error) },
                        onClick = { menu = false; confirmClear = true })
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
                    // Photos sent one after another: one album bubble, drawn at the newest of them (user, 12 Dec 2026).
                    val plan = albumPlan(rows.map { it.msg }) { k -> if (rows[k].mine) "me" else "them" }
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
                            val place = if (md == null) TalkLocation.parse(m?.text ?: pd?.text) else null  // 📍 a location message
                            val batt = if (md == null) BatteryMessage.parse(m?.text ?: pd?.text) else null  // 🔋 a battery sent
                            val call = if (md == null) com.agani.syncup.calls.CallLine.parse(m?.text) else null  // 📞 a finished call
                            val ci = rows.size - 1 - i
                            val head = plan.getOrElse(ci) { -1 }
                            if (head >= 0 && head != ci) {
                                // In an album drawn further down: only the day, when the album starts one.
                                Column(Modifier.animateItem()) { if (older == null || !chatSameDay(older.atMs, r.atMs)) ChatDateChip(chatDay(r.atMs)) }
                                return@items
                            }
                            val album = if (head == ci) rows.indices.filter { plan[it] == ci }.mapNotNull { rows[it].msg } else null
                            Column(Modifier.animateItem()) {
                                if (album == null && (older == null || !chatSameDay(older.atMs, r.atMs))) ChatDateChip(chatDay(r.atMs))
                                if (album != null && m != null) {
                                    val firstM = album.first()
                                    val before = rows.getOrNull(rows.indexOfFirst { it.msg?.id == firstM.id } - 1)
                                    ChatBubble(
                                        text = firstM.text,
                                        mine = r.mine,
                                        time = chatTime(r.atMs),
                                        firstOfRun = before == null || !sameRun(before.mine, before.atMs, r.mine, firstM.atMs),
                                        lastOfRun = newer == null || !sameRun(newer.mine, newer.atMs, r.mine, r.atMs),
                                        state = if (r.mine) { if (m.id <= (c?.peerRead ?: 0)) SendState.READ else SendState.SENT } else null,
                                        onLongPress = { acting = firstM },
                                        reactions = albumReactions(album, myCode),
                                        onReactions = { whoFor = (album.firstOrNull { !it.reactions.isNullOrEmpty() } ?: firstM).id },
                                        onSwipeReply = if (canWrite) { { replyTo = firstM } } else null,
                                        highlight = album.any { it.id == flashId },
                                        marked = if (searching) query else null,
                                        onLink = { openInSyncUp(context, it) },
                                        media = { _ -> TalkAlbum(album, onOpen = { viewing = it.media!!.url; viewingMsg = it }, onLongPress = { acting = it }) },
                                        tint = mediaTint(firstM.media),
                                    )
                                } else ChatBubble(
                                    text = if (call != null) "" else place?.caption ?: batt?.caption ?: (m?.text ?: pd?.text.orEmpty()),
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
                                    quote = (m?.reply ?: pd?.replyTo?.let { quoteOf(it) })?.let { q ->
                                        { fg ->
                                            ReplyQuote(
                                                who = if (q.mine) "You" else peer.label, line = quoteLine(q), thumb = quoteThumb(q), gone = q.gone,
                                                fg = fg, accent = if (r.mine) fg else cs.primary, onClick = { jumpTo(q.id) },
                                            )
                                        }
                                    },
                                    reactions = m?.reactions.orEmpty().map { ReactionChip(it.emoji, it.who.size, myCode in it.who) },
                                    onReactions = { whoFor = m?.id },
                                    onSwipeReply = if (m != null && canWrite) { { replyTo = m } } else null,
                                    highlight = m != null && m.id == flashId,
                                    marked = if (searching) query else null,
                                    note = if (m?.peerDeleted == true) "Deleted by ${peer.label}" else null,
                                    onLink = { openInSyncUp(context, it) },
                                    below = { fg ->
                                        if (m != null && md == null && place == null && batt == null && call == null) LinkCard(m.text, fg, onOpen = { openInSyncUp(context, it) }, onPicture = { viewing = it; viewingMsg = m },
                                            onVideo = { url -> playVideo(context, url) })
                                    },
                                    media = { fg ->
                                        if (place != null) LocationCard(place.lat, place.lng, fg, r.mine, onLongPress = if (m != null) { { acting = m } } else null)
                                        else if (batt != null) BatteryCard(batt, BatteryMessage.title(batt, r.mine, peer.label), onLongPress = if (m != null) { { acting = m } } else null)
                                        else if (call != null) com.agani.syncup.calls.CallCard(call, r.mine, fg, onCall = { ring(call.video) }, onLongPress = if (m != null) { { acting = m } } else null)
                                        else if (md != null) TalkMedia(md, fg, onPicture = { viewing = it; viewingMsg = m }, onVideo = { url -> playVideo(context, url) },
                                            onLongPress = if (m != null) { { acting = m } } else null)
                                    },
                                    tint = mediaTint(md),
                                    wordsMax = if (batt != null) BATTERY_CARD_WIDTH + 8.dp else androidx.compose.ui.unit.Dp.Unspecified,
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
                        val queued = thread.queue(text, replyTo)  // on screen at once
                        replyTo = null
                        scope.launch { thread.deliver(queued)?.let { toast(it) } }
                        scope.launch { list.animateScrollToItem(0) }
                    }
                },
                editing = editing != null,
                onCancelEdit = { editing = null; draft = "" },
                replyTitle = replyTo?.let { if (it.mine) "Replying to yourself" else "Replying to ${peer.label}" },
                replyLine = replyTo?.let { Pesu.preview(it) }.orEmpty(),
                onCancelReply = { replyTo = null },
                enabled = thread.loaded,
                emptyIcon = Icons.Rounded.Mic, emptyLabel = "Record a voice note", onEmpty = { startRecording() },
                leading = {
                    Box {
                        ComposerButton(Icons.Rounded.AttachFile, "Send a photo, video or file", enabled = thread.loaded && thread.uploading == null) { attach = true }
                        AttachMenu(
                            open = attach, onDismiss = { attach = false },
                            onPhoto = { pickVisual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            onVideo = { pickVisual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                            onAudio = { pickAudio.launch("audio/*") },
                            onFile = { pickFile.launch("*/*") },
                            onLocation = { locating = true },
                            onGif = { gifFor = TalkTarget(chat = thread.chatId, title = peer.label) },
                            onCloud = { cloudFor = TalkTarget(chat = thread.chatId, title = peer.label) },
                            onBattery = { batterySheet = true },
                        )
                    }
                },
            )
        }
    }

    if (setPinFirst && c != null) SetPinDialog(hasPin = false, onDismiss = { setPinFirst = false }) {
        setPinFirst = false
        scope.launch {
            toast(TalkLock.lockChat(context, c.id, true) ?: "PIN set and chat locked. Pull down on your chats to find it.")
            thread.refresh()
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
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear this chat?") },
        text = { Text("Every message goes from your side — here and on Talk in your browser. The chat stays in your list. ${peer.label} keeps their copy until they clear it too.") },
        confirmButton = {
            TextButton(onClick = {
                confirmClear = false
                scope.launch {
                    val err = Pesu.chatAction(context, thread.chatId, "clear")
                    if (err == null) { thread.cleared(); toast("Chat cleared.") } else toast(err)
                }
            }) { Text("Clear", color = cs.error) }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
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
        MessageMenu(
            text = m.text,
            myEmoji = m.reactions?.firstOrNull { myCode in it.who }?.emoji,
            onReact = if (canWrite) { { e -> scope.launch { toast(thread.react(m, e)) } } } else null,
            onMoreEmoji = { picking = m },
            onReply = if (canWrite) { { replyTo = m; editing = null } } else null,
            // A battery stays its owner's, and a call is between these two.
            onForward = if (BatteryMessage.parse(m.text) == null && com.agani.syncup.calls.CallLine.parse(m.text) == null) { { forwarding = m } } else null,
            onEdit = if (m.mine && m.text.isNotBlank() && BatteryMessage.parse(m.text) == null && com.agani.syncup.calls.CallLine.parse(m.text) == null && canWrite) { { editing = m; replyTo = null; draft = m.text } } else null,
            // Theirs too (user, 11 Dec 2026): off my side only; they see "Deleted by …".
            onDelete = { deleting = m },
            deleteLabel = if (m.mine) "Delete for everyone" else "Delete for me",
            onReport = if (!m.mine) { { reporting = true } } else null,
            onDismiss = { acting = null },
        )
    }
    picking?.let { m -> EmojiPickerSheet(onPick = { e -> scope.launch { toast(thread.react(m, e)) } }, onDismiss = { picking = null }) }
    whoFor?.let { id ->
        val m = thread.messages.firstOrNull { it.id == id }
        if (m == null || m.reactions.isNullOrEmpty()) whoFor = null
        else WhoReactedSheet(
            rows = m.reactions.flatMap { r -> r.who.map { code -> WhoReacted(r.emoji, if (code == myCode) "You" else peer.label, code == myCode) } },
            onRemoveMine = { m.reactions.firstOrNull { myCode in it.who }?.let { r -> scope.launch { toast(thread.react(m, r.emoji)) } } },
            onDismiss = { whoFor = null },
        )
    }
    // The words typed (and the reply being written) go with the GIF (user, 11 Dec 2026).
    gifFor?.let { t -> GifPickScreen(t, onClose = { gifFor = null }, caption = draft, replyTo = replyTo?.id, onSent = { draft = ""; replyTo = null }) }
    cloudFor?.let { t ->
        com.agani.syncup.cloud.CloudPickScreen(t.title, onClose = { cloudFor = null }) { files ->
            TalkSend.send(context, files.map { it.toSendItem() }, listOf(t), asLink = false, caption = draft, replyTo = replyTo?.id)
            draft = ""; replyTo = null; cloudFor = null
        }
    }
    if (batterySheet) BatterySheet(peer.label, direct = true, theirs = c?.peerBattery, caption = draft, canSend = canWrite, onSend = { t ->
        val queued = thread.queue(t, replyTo)
        replyTo = null
        if (BatteryMessage.parse(t)?.caption == draft.trim()) draft = ""  // typed words stay when others were sent
        scope.launch { thread.deliver(queued)?.let { toast(it) } }
    }, onDismiss = { batterySheet = false })
    if (locating) LocationSendSheet(peer.label, caption = draft, onSend = { t ->
        val queued = thread.queue(t, replyTo)
        replyTo = null
        draft = ""
        scope.launch { thread.deliver(queued)?.let { toast(it) } }
    }, onDismiss = { locating = false })
    forwarding?.let { m -> ForwardSheet(m, fromChat = thread.chatId, fromGroup = null, onDismiss = { forwarding = null }) }
    deleting?.let { m -> DeleteMessageDialog(onDelete = { scope.launch { toast(thread.delete(m)) } }, onDismiss = { deleting = null },
        theirsFrom = if (m.mine) null else peer.label) }
    viewing?.let { url ->
        val vm = viewingMsg
        val md = vm?.media?.takeIf { it.url.isNotBlank() }
        val ratio = if ((md?.width ?: 0) > 0 && (md?.height ?: 0) > 0) md!!.width!!.toFloat() / md.height!! else 1f
        // A photo or GIF of the chat: swipe through all of them (user, 12 Dec 2026). Others (a link's picture): just it.
        val gallery = remember(thread.messages.size, vm?.id) { talkGallery(thread.messages) { if (it.mine) "You" else peer.label } }
        val at = gallery.indexOfFirst { it.first.id == vm?.id }
        if (at >= 0) com.agani.syncup.chat.PictureGallery(gallery.map { it.second }, at, onClose = { viewing = null; viewingMsg = null },
            onForward = { k -> viewing = null; viewingMsg = null; forwarding = gallery[k].first })
        // Forward from here too (user, 11 Dec 2026): photos, GIFs, any picture in a message.
        else com.agani.syncup.chat.PictureViewer(url, onClose = { viewing = null; viewingMsg = null }, gif = md?.gif == true, video = md?.kind == "video",
            ratio = ratio, onForward = vm?.let { msg -> { viewing = null; viewingMsg = null; forwarding = msg } })
    }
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

/** Play a video (a message's, or a link's) in SyncUp's player. */
internal fun playVideo(context: android.content.Context, url: String) {
    runCatching { context.startActivity(VideoPlayerActivity.intent(context, url, "Talk video", VideoPlayerActivity.OPENED_FROM_APP)) }
}

/** A message as a quote (my own reply, still sending). */
internal fun quoteOf(m: PesuMessageDto): PesuQuoteDto = PesuQuoteDto(
    id = m.id, mine = m.mine, code = m.from?.code.orEmpty(), name = m.from?.name.orEmpty(), text = m.text, kind = m.media?.kind,
    gif = m.media?.gif == true, url = m.media?.url?.takeIf { m.media.kind == "image" || m.media.kind == "video" }, file = m.media?.name, seconds = m.media?.seconds,
)

/** The quote's one line: its words, or what it was ("📷 Photo", "GIF", "🎤 Voice note 0:12"…). */
internal fun quoteLine(q: PesuQuoteDto): String = when {
    q.text.isNotBlank() -> com.agani.syncup.calls.CallLine.line(BatteryMessage.line(q.text, q.mine), q.mine)
    q.gif -> "GIF"
    q.kind == "image" -> "📷 Photo"
    q.kind == "video" -> "🎬 Video" + (q.seconds?.let { " " + seconds(it) } ?: "")
    q.kind == "audio" -> "🎤 Voice note" + (q.seconds?.let { " " + seconds(it) } ?: "")
    q.kind == "file" -> "📄 " + (q.file ?: "File")
    else -> "Message"
}

/** A small picture for a quote of a photo or video. */
internal fun quoteThumb(q: PesuQuoteDto): String? = q.url?.takeIf { it.isNotBlank() && (q.kind == "image" || q.kind == "video") }
    ?.let { cloudSized(it, 120, frame = q.kind == "video") }

/** A message's photo, video (with its length and ▶), file or voice note — a GIF moves by itself. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TalkMedia(md: PesuMediaDto, fg: Color, onPicture: (String) -> Unit, onVideo: (String) -> Unit, onLongPress: (() -> Unit)? = null) {
    val ratio = if ((md.width ?: 0) > 0 && (md.height ?: 0) > 0) md.width!!.toFloat() / md.height!! else 1f
    val size = Modifier.width(240.dp).aspectRatio(ratio.coerceIn(0.5f, 2f))
    // Tap: open it. Hold: the message's menu — react, reply, forward, delete (user, 11 Dec 2026: on the picture too, not
    // only the strip under it). A layer on top, so the GIF player underneath can't swallow the touch.
    @Composable
    fun Pictured(tap: () -> Unit, content: @Composable () -> Unit) {
        Box(size) {
            content()
            Box(Modifier.matchParentSize().combinedClickable(onClickLabel = "Open", onLongClickLabel = "Message options", onLongClick = onLongPress, onClick = tap))
        }
    }
    if (md.gif && md.kind == "image") {
        Pictured({ onPicture(md.url) }) { com.agani.syncup.ui.AnimatedGif(md.url, Modifier.fillMaxSize()) }
        return
    }
    if (md.gif && md.kind == "video") {
        // Stored before the server converted GIFs: Cloudinary hands out the MP4 when the link asks for it.
        val mp4 = if (md.url.contains("/video/upload/") && md.url.endsWith(".gif")) md.url.dropLast(4) + ".mp4" else md.url
        Pictured({ onPicture(mp4) }) { com.agani.syncup.ui.GifVideo(mp4, Modifier.fillMaxSize(), still = cloudSized(mp4, 600, frame = true).takeIf { it != mp4 }) }
        return
    }
    when (md.kind) {
        "image" -> Pictured({ onPicture(md.url) }) {
            AsyncImage(model = cloudSized(md.url, 600), contentDescription = "Photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        "video" -> Pictured({ onVideo(md.url) }) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                AsyncImage(model = cloudSized(md.url, 600, frame = true), contentDescription = "Video", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PlayArrow, "Play the video", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Text(seconds(md.seconds), color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .55f)).padding(horizontal = 5.dp))
            }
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
