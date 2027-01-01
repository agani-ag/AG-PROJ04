package com.agani.syncup.devices

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.rounded.Campaign
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.about.AboutYou
import com.agani.syncup.browser.ui.BarIcon
import com.agani.syncup.browser.ui.EmptyState
import com.agani.syncup.live.Live
import com.agani.syncup.live.LiveRoutes
import com.agani.syncup.music.ToolTopBar
import kotlinx.coroutines.launch

private fun looksLikeLink(s: String) = s.trim().let { it.startsWith("http://") || it.startsWith("https://") || Regex("^[\\w-]+(\\.[\\w-]+)+(/\\S*)?$").matches(it) }

private fun asLink(s: String): String = s.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }

// Tools → Remote and the remote itself: RemoteUi.kt.

// ============================================================================ send to a device
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendToDeviceSheet(device: OtherDevice, onDismiss: () -> Unit, files: List<Uri> = emptyList()) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun sendFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            error = null
            for (uri in uris) {
                progress = 0f
                val r = Drops.send(context, uri) { progress = it }
                r.onSuccess { d -> MyDevices.sendFile(device, d.code, d.name, d.size) }.onFailure { error = it.message }
                if (r.isFailure) break
            }
            progress = null
            if (error == null) {
                Toast.makeText(context, "Sent to ${device.name}", Toast.LENGTH_SHORT).show()
                onDismiss()
            }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { sendFiles(it) }
    LaunchedEffect(files) { if (files.isNotEmpty()) sendFiles(files) }
    ModalBottomSheet(onDismissRequest = { if (progress == null) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding()) {
            Text("Send to ${device.name}", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("It shows up there at once.", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            OutlinedTextField(text, { text = it.take(4000) }, label = { Text("Text or a link") }, maxLines = 5,
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pick.launch(arrayOf("*/*")) }, enabled = progress == null, modifier = Modifier.weight(1f)) { Text("A file…") }
                Button(enabled = text.isNotBlank() && progress == null, onClick = {
                    val ok = if (looksLikeLink(text)) MyDevices.openPage(device, asLink(text), "") else MyDevices.sendText(device, text)
                    Toast.makeText(context, if (ok) "Sent to ${device.name}" else "Not connected — check the internet.", Toast.LENGTH_SHORT).show()
                    if (ok) onDismiss()
                }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Rounded.Send, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Send")
                }
            }
            progress?.let { p ->
                Text("Sending the file…", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clip(CircleShape))
            }
            error?.let { Text(it, color = cs.error, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
        }
    }
}

/** Pick one of my devices (browser: send this page; Share: send these files). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicePickerSheet(title: String, onPick: (OtherDevice) -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    LaunchedEffect(Unit) { MyDevices.roll() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            if (MyDevices.online.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 16.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Looking for your devices with SyncUp open…", fontSize = 14.sp, color = cs.onSurfaceVariant)
                }
            }
            MyDevices.online.forEach { d ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).clickable { onPick(d) }.padding(12.dp),
                ) {
                    Icon(if (d.tv) Icons.Rounded.Tv else Icons.Rounded.PhoneAndroid, null, tint = cs.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(d.name, fontSize = 16.sp, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

// ============================================================================ on the receiving device
/** What another of my devices sent here (MainActivity shows it over everything). [onOpenUrl] opens a new tab. */
@Composable
fun IncomingFromDevice(onOpenUrl: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val inc = MyDevices.incoming ?: return
    fun close() { MyDevices.incoming = null }
    when (inc.kind) {
        "text" -> AlertDialog(
            onDismissRequest = ::close,
            title = { Text("From ${inc.from}") },
            text = { Text(inc.text, maxLines = 12, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                if (looksLikeLink(inc.text)) TextButton(onClick = { close(); onOpenUrl(asLink(inc.text)) }) { Text("Open") }
                else TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("From ${inc.from}", inc.text))
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                    close()
                }) { Text("Copy") }
            },
            dismissButton = { TextButton(onClick = ::close) { Text("Close") } },
        )
        "open" -> AlertDialog(
            onDismissRequest = ::close,
            title = { Text("Open from ${inc.from}?") },
            text = { Text(inc.title.ifBlank { inc.url }, maxLines = 4, overflow = TextOverflow.Ellipsis) },
            confirmButton = { TextButton(onClick = { close(); onOpenUrl(inc.url) }) { Text("Open") } },
            dismissButton = { TextButton(onClick = ::close) { Text("Not now") } },
        )
        "drop" -> AlertDialog(
            onDismissRequest = ::close,
            title = { Text("A file from ${inc.from}") },
            text = { Text(inc.name + (Drops.sizeText(inc.size).takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")) },
            confirmButton = {
                TextButton(onClick = {
                    close()
                    scope.launch {
                        Drops.fetch(context, inc.code)
                            .onSuccess { Drops.download(it); Toast.makeText(context, "Downloading ${it.name}", Toast.LENGTH_SHORT).show() }
                            .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }
                    }
                }) { Text("Download") }
            },
            dismissButton = { TextButton(onClick = ::close) { Text("Not now") } },
        )
    }
}

/** The admin's banner (Live page), at the top while it's there. */
@Composable
fun LiveBannerCard(onOpenUrl: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val b = LiveRoutes.banner ?: return
    // Shown for the admin's seconds (5 unless they chose up to 60), a line running down meanwhile; × closes it sooner.
    val left = remember(b.id) { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(b.id) {
        left.animateTo(0f, androidx.compose.animation.core.tween(b.seconds * 1000, easing = androidx.compose.animation.core.LinearEasing))
        if (LiveRoutes.banner?.id == b.id) LiveRoutes.banner = null
    }
    fun close() { LiveRoutes.banner = null }
    fun open() { LiveRoutes.banner = null; onOpenUrl(b.link) }
    if (b.full) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = ::close,
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Box(Modifier.fillMaxSize().background(cs.surface)) {
                Column(
                    Modifier.fillMaxSize().windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing).padding(horizontal = 28.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // The admin's picture when there is one (tap: the link), else the megaphone.
                    if (b.image.isNotBlank()) coil.compose.AsyncImage(
                        model = b.image, contentDescription = b.title.ifBlank { "Picture" },
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(20.dp))
                            .then(if (b.link.isNotBlank()) Modifier.clickable(onClickLabel = "Open", onClick = ::open) else Modifier),
                    ) else Box(Modifier.size(72.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Campaign, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(38.dp))
                    }
                    if (b.title.isNotBlank()) Text(b.title, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 20.dp))
                    if (b.text.isNotBlank()) Text(b.text, fontSize = 17.sp, lineHeight = 25.sp, color = cs.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
                    if (b.link.isNotBlank()) androidx.compose.material3.Button(onClick = ::open, modifier = Modifier.padding(top = 26.dp)) { Text("Open") }
                }
                Box(Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing).padding(8.dp).align(Alignment.TopEnd)) {
                    BarIcon(Icons.Rounded.Close, "Close", tint = cs.onSurface, onClick = ::close)
                }
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { left.value }, trackColor = Color.Transparent,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.navigationBars),
                )
            }
        }
        return
    }
    Column(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(cs.primaryContainer),
    ) {
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 10.dp, end = 4.dp)) {
            Column(Modifier.weight(1f)) {
                if (b.title.isNotBlank()) Text(b.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = cs.onPrimaryContainer)
                if (b.text.isNotBlank()) Text(b.text, fontSize = 14.sp, color = cs.onPrimaryContainer, modifier = Modifier.padding(top = 2.dp))
                if (b.link.isNotBlank()) TextButton(onClick = ::open,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("Open", fontWeight = FontWeight.Medium) }
            }
            BarIcon(Icons.Rounded.Close, "Close", tint = cs.onPrimaryContainer, onClick = ::close)
        }
        androidx.compose.material3.LinearProgressIndicator(
            progress = { left.value }, color = cs.onPrimaryContainer.copy(alpha = .5f), trackColor = Color.Transparent,
            modifier = Modifier.fillMaxWidth().height(3.dp),
        )
    }
}

/** A file left with a code, opened from its QR or link (typed in SyncUp Share → Phone or computer, it comes by itself: P2p.join). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiveCodeSheet(onDismiss: () -> Unit, initial: String = "") {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf(com.agani.syncup.qr.Qr.codeOf(initial).take(6)) }
    var found by remember { mutableStateOf<DropDto?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun find() {
        busy = true
        scope.launch {
            Drops.fetch(context, code).onSuccess { found = it }.onFailure {
                // No file put up with it: a computer (or phone) waiting with this code right now?
                if (com.agani.syncup.p2p.P2p.waiting(code)) { onDismiss(); com.agani.syncup.p2p.P2p.pendingCode = code } else error = it.message
            }
            busy = false
        }
    }
    // Opened from a QR / link with its code: look it up at once.
    LaunchedEffect(initial) { if (initial.count { it.isLetterOrDigit() } == 6) find() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding()) {
            Text("Receive with a code", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            com.agani.syncup.ui.CodeInput(
                code, { code = it; error = null; found = null }, 6, Modifier.padding(top = 14.dp), onDone = { if (!busy) find() },
            )
            val f = found
            if (f != null) {
                Text(f.name + (Drops.sizeText(f.size).takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), fontSize = 16.sp,
                    fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 14.dp))
                Button(onClick = {
                    Drops.download(f)
                    Toast.makeText(context, "Downloading ${f.name}", Toast.LENGTH_SHORT).show()
                    onDismiss()
                }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 48.dp)) { Text("Download") }
            } else Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    com.agani.syncup.qr.Qr.scan(context, onCode = { text ->
                        val other = com.agani.syncup.qr.Qr.parse(text)?.takeIf { it.first != com.agani.syncup.qr.Qr.DROP }
                        if (other != null) { onDismiss(); com.agani.syncup.qr.Qr.open(text); return@scan }
                        val c = com.agani.syncup.qr.Qr.parse(text)?.second ?: com.agani.syncup.qr.Qr.codeOf(text).take(6)
                        code = c
                        error = null
                        if (c.length == 6) find()
                    }, onError = { error = it })
                }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Scan QR") }
                Button(
                    enabled = code.length == 6 && !busy, onClick = ::find,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Find the file") }
            }
            error?.let { Text(it, color = cs.error, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
        }
    }
}

/** A code made for files sent "by code": big, to read out or share. */
@Composable
fun CodeMadeDialog(drop: DropDto, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your code") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                com.agani.syncup.qr.QrImage(com.agani.syncup.qr.Qr.link(com.agani.syncup.qr.Qr.DROP, drop.code), size = 200.dp)
                com.agani.syncup.ui.CodeShown(drop.code, Modifier.padding(top = 12.dp))
                Text("${drop.name} · works for a day. The other person types it in SyncUp's search, or in SyncUp Share → Phone or computer.",
                    fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val text = "Get my file in SyncUp: type ${com.agani.syncup.qr.Qr.syncShown(drop.code)} in SyncUp's search (or SyncUp Share → Phone or computer)"
                runCatching {
                    context.startActivity(android.content.Intent.createChooser(
                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), "Share the code"))
                }
            }) { Text("Share the code") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
