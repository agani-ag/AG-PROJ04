package com.agani.syncup.p2p

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.downloads.Files
import com.agani.syncup.music.SectionHead
import com.agani.syncup.music.ToolTile
import com.agani.syncup.music.ToolTint
import com.agani.syncup.music.cardSlice
import com.agani.syncup.qr.Qr
import com.agani.syncup.qr.QrImage
import com.agani.syncup.quickshare.OutlinePill
import com.agani.syncup.quickshare.kindIcon
import com.agani.syncup.quickshare.openSaved
import com.agani.syncup.rtc.Rtc
import com.agani.syncup.ui.CodeInput
import com.agani.syncup.ui.CodeShown
import com.agani.syncup.ui.theme.AlertDialog
import com.agani.syncup.ui.theme.CardShape
import com.agani.syncup.ui.theme.appCard
import com.agani.syncup.ui.theme.dialogSurface
import kotlinx.coroutines.delay

/**
 * SyncUp Share → Phone or computer: connect (scan, type, or show a code), then files both ways. [onLater]: the other one isn't
 * there now (devices/InternetShare.kt) — one button for both (user, 1 Jan 2027: "I feel now duplicate").
 */
@Composable
internal fun ComputerPage(onLater: () -> Unit) {
    val s = P2p.session
    Box(Modifier.fillMaxSize()) {
        when {
            s == null -> Start(onLater)
            s.state == P2pState.WAITING || s.state == P2pState.APPROVE -> Waiting(s)
            s.state == P2pState.JOINING -> Middle("Looking for the other device…", null, null)
            s.state == P2pState.ASKING -> Middle("Press Allow ${if (s.peer?.computer == false) "on" else "in"} ${s.peer?.name ?: "the browser"}", "Check that it shows the same number:", s.check)
            s.state == P2pState.CONNECTING -> Middle("Connecting…", slow(s), null)
            s.state == P2pState.OVER && !s.ever -> Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text("Not connected", fontSize = 20.sp, fontWeight = FontWeight.Medium)
                Text(s.why, fontSize = 15.sp, lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
                Button(onClick = { P2p.leave() }, modifier = Modifier.height(48.dp)) { Text("Start again") }
            }
            else -> Connected(s)
        }
    }
    if (s != null && s.state == P2pState.APPROVE) Allow(s)
}

/** Connecting takes long: what helps. */
@Composable
private fun slow(s: P2pSession): String? {
    var late by remember(s) { mutableStateOf(false) }
    LaunchedEffect(s) { delay(12_000); late = true }
    return if (late) "This is taking longer than usual. It's quickest when both are on the same Wi-Fi." else s.peer?.name
}

// ==================================================================================================== connecting
@Composable
private fun Start(onLater: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var code by rememberSaveable { mutableStateOf("") }
    val queued = P2p.queued
    fun scan() = Qr.scan(context, onCode = { text ->
        val p = Qr.parse(text)
        if (p?.first == Qr.P2P || p?.first == Qr.DROP) { code = ""; P2p.join(context, p.second) }
        else if (p != null) Qr.open(text)
        else P2p.problem = "That isn't a code from SyncUp Share. Scan the one on the other device."
    }, onError = { P2p.problem = it })

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp)) {
        if (queued.isNotEmpty()) Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(CardShape).background(ToolTint.BLUE.tile).padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
        ) {
            Text("${if (queued.size == 1) queued[0].name else "${queued.size} files"} · ${Files.size(queued.sumOf { it.size })} ready to send", fontSize = 14.sp, color = ToolTint.BLUE.icon,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            TextButton(onClick = { P2p.queued = emptyList() }) { Text("Clear", color = ToolTint.BLUE.icon) }
        }
        Column(Modifier.fillMaxWidth().appCard(CardShape).padding(18.dp)) {
            Step(1, "On the other one, open")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainer)
                    .clickable(onClickLabel = "Copy the address") { copy(context, P2p.page) }.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            ) {
                Icon(Icons.Rounded.Computer, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Computer, in any browser", fontSize = 12.5.sp, color = cs.onSurfaceVariant)
                    Text(P2p.page, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
                }
                Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Send the address") { share(context, "https://" + P2p.page) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.IosShare, "Send the address", tint = cs.primary, modifier = Modifier.size(21.dp))
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainer).padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Rounded.Smartphone, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Phone with SyncUp", fontSize = 12.5.sp, color = cs.onSurfaceVariant)
                    Text("This page, then Show my code", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
                }
            }
            Spacer(Modifier.height(20.dp))
            Step(2, "Scan the code it shows")
            Button(onClick = ::scan, enabled = !P2p.looking, modifier = Modifier.padding(top = 10.dp).fillMaxWidth().height(50.dp)) {
                Icon(Icons.Rounded.QrCodeScanner, null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Scan", fontSize = 16.sp)
            }
            // What became of the code is told above the boxes: the keyboard covers what's under them on a small screen.
            val found = P2p.found
            val keyboard = LocalSoftwareKeyboardController.current
            LaunchedEffect(found) { if (found != null) keyboard?.hide() }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                if (P2p.looking) CircularProgressIndicator(Modifier.padding(end = 10.dp).size(16.dp), strokeWidth = 2.dp)
                Text(
                    if (P2p.looking) "Looking…" else P2p.problem ?: if (found != null) "Somebody left $found with this code. It's being saved in Downloads." else "or type its letters",
                    fontSize = 13.5.sp, lineHeight = 19.sp, textAlign = TextAlign.Center,
                    color = if (!P2p.looking && P2p.problem != null) cs.error else if (!P2p.looking && found != null) ToolTint.GREEN.icon else cs.onSurfaceVariant,
                )
            }
            // The last letter starts it. Putting a wrong letter right: only once no more changes come.
            var wait by remember { mutableStateOf<Long?>(null) }
            CodeInput(code, { wait = if (code.length == 6) 900L else 0L; code = it; P2p.problem = null; P2p.found = null }, 6, onDone = { P2p.join(context, code) })
            LaunchedEffect(code) { wait?.let { if (code.length == 6) { delay(it); P2p.join(context, code) } } }
        }
        Other(Icons.Rounded.QrCode2, "Show my code", "The other phone scans it, or type it on the computer") { P2p.host(context) }
        Other(Icons.Rounded.Schedule, "Not there right now?", "Leave a file for a day with a code, or send it in Talk or to your other device. Up to 100 MB.", onLater)
        Text(
            "Files of any size go straight between the two. Nothing is uploaded or kept in between. On the same Wi-Fi it's fastest and uses no mobile data. Keep both open until it's done.",
            fontSize = 12.5.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 12.dp),
        )
    }
}

@Composable
private fun Other(icon: ImageVector, title: String, text: String, onClick: () -> Unit) = Row(
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.padding(top = 12.dp).fillMaxWidth().appCard(CardShape).clickable(onClick = onClick).padding(16.dp),
) {
    ToolTile(icon, ToolTint.BLUE)
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(text, fontSize = 12.5.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Step(n: Int, text: String) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(ToolTint.BLUE.tile), contentAlignment = Alignment.Center) { Text("$n", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ToolTint.BLUE.icon) }
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun Waiting(s: P2pSession) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        QrImage(P2p.link(s.code), size = 230.dp)
        CodeShown(s.code, Modifier.padding(top = 16.dp))
        Text("The other phone: SyncUp Share, Phone or computer, Scan. A computer: open ${P2p.page} and type it.",
            fontSize = 14.5.sp, lineHeight = 20.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.padding(top = 22.dp, bottom = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text("Waiting. Keep this open.", fontSize = 14.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp))
        }
        OutlinePill("Cancel", Modifier.fillMaxWidth()) { P2p.leave() }
    }
}

@Composable
private fun Middle(title: String, text: String?, number: String?) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        CircularProgressIndicator(Modifier.size(44.dp), strokeWidth = 3.dp, trackColor = cs.outlineVariant)
        Text(title, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 22.dp))
        if (text != null) Text(text, fontSize = 15.sp, lineHeight = 21.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        if (number != null) Number(number)
        Spacer(Modifier.weight(1.4f))
        OutlinePill("Cancel", Modifier.fillMaxWidth()) { P2p.leave() }
    }
}

@Composable
private fun Number(n: String) = Text(n, fontSize = 46.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 8.sp, modifier = Modifier.padding(top = 10.dp))

@Composable
private fun Allow(s: P2pSession) {
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { s.allow(false) },
        title = { Text("${s.peer?.name ?: "Somebody"} wants to connect") },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Check that it shows the same number:", fontSize = 15.sp)
                Number(s.check)
            }
        },
        confirmButton = { Button(onClick = { s.allow(true) }) { Text("Allow") } },
        dismissButton = { TextButton(onClick = { s.allow(false) }) { Text("Don't allow") } },
        containerColor = cs.dialogSurface,
    )
}

// ==================================================================================================== connected
@Composable
private fun Connected(s: P2pSession) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val name = s.peer?.name ?: "the other device"
    val over = s.state == P2pState.OVER
    var leaving by remember { mutableStateOf(false) }
    // On mobile data, bigger files are asked about first (they can eat a month's data).
    var mobile by remember { mutableStateOf(Rtc.onMobileData(context)) }
    LaunchedEffect(Unit) { while (true) { delay(3_000); mobile = Rtc.onMobileData(context) } }
    var costly by remember { mutableStateOf<Pair<Long, () -> Unit>?>(null) }
    fun careful(bytes: Long, go: () -> Unit) { if (Rtc.onMobileData(context) && bytes > P2p.MOBILE_ASK) costly = bytes to go else go() }

    // The screen stays on while files move and this page is open.
    val view = LocalView.current
    val busy = s.busy
    DisposableEffect(busy) { view.keepScreenOn = busy; onDispose { view.keepScreenOn = false } }

    fun send(uris: List<Uri>) {
        if (uris.isEmpty()) return
        P2p.send(context, uris) { Toast.makeText(context, "Some of those files can't be read", Toast.LENGTH_SHORT).show() }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { send(it) }
    val media = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { send(it) }

    // Android 9 and older ask before saving to Downloads.
    var toSave by remember { mutableStateOf<List<P2pFile>>(emptyList()) }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) s.take(toSave) else Toast.makeText(context, "SyncUp needs to be allowed to save files on this phone", Toast.LENGTH_LONG).show()
    }
    fun save(l: List<P2pFile>) = careful(l.sumOf { it.size }) {
        if (!P2pSink.allowed(context)) {
            toSave = l
            storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else s.take(l)
    }
    // Files save themselves as they come (P2pSession.auto). What has to be asked first, once: a lot on mobile data, and
    // older Android's permission to save. After "Not now" they have their own Save button.
    val asking = s.incoming.filter { it.state == P2pFileState.OFFERED && !s.tooBig(it) }
    var asked by remember(s) { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(asking.map { it.id }, mobile, s.way != null) {
        val new = asking.filter { it.id !in asked }
        if (over || s.way == null || new.isEmpty()) return@LaunchedEffect
        if (!P2pSink.allowed(context) || Rtc.onMobileData(context) && asking.sumOf { it.size } > P2p.MOBILE_ASK) {
            asked = asked + new.map { it.id }
            save(asking)
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp)) {
        item(key = "who") {
            Row(Modifier.fillMaxWidth().appCard(CardShape).padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolTile(if (s.peer?.computer != false) Icons.Rounded.Computer else Icons.Rounded.Smartphone, ToolTint.BLUE)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(name, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (over) Text("Disconnected", fontSize = 13.sp, color = cs.onSurfaceVariant)
                    else if (s.state == P2pState.LOST) Text("Connection lost", fontSize = 13.sp, color = cs.error)
                    else Way(s.way, mobile, s.relayMax)
                }
                if (over) FilledTonalButton(onClick = { P2p.leave() }, modifier = Modifier.padding(end = 6.dp)) { Text("Connect again") }
                else TextButton(onClick = { if (s.busy) leaving = true else P2p.leave() }) { Text("Disconnect") }
            }
        }
        val note = if (over) s.why else if (s.state == P2pState.LOST) "The connection was lost. Keep both open: it carries on by itself when it's back." else null
        if (note != null) item(key = "note") {
            Text(note, fontSize = 13.5.sp, lineHeight = 19.sp, color = ToolTint.AMBER.icon, modifier = Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ToolTint.AMBER.tile).padding(horizontal = 16.dp, vertical = 12.dp))
        }
        if (!over) item(key = "send") {
            Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pick(Icons.Rounded.PhotoLibrary, "Photos & videos", Modifier.weight(1f)) { media.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                Pick(Icons.Rounded.FolderOpen, "Any files", Modifier.weight(1f)) { files.launch(arrayOf("*/*")) }
            }
        }
        if (s.incoming.isEmpty() && s.outgoing.isEmpty() && !over) item(key = "hint") {
            Text("Choose files here to send them to $name. Files chosen there are saved here by themselves, in Downloads.",
                fontSize = 13.5.sp, lineHeight = 19.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp))
        }
        val offered = s.incoming.filter { it.state == P2pFileState.OFFERED && it.id in asked || it.state == P2pFileState.STOPPED || it.state == P2pFileState.FAILED }
        list("From $name", s.incoming, s.getRate, "in", if (offered.size > 1 && !over) ({ save(offered) }) else null, paused = s.paused, tooBig = { if (over) null else if (s.tooBig(it)) "Too big for SyncUp's relay (up to ${Files.size(s.relayMax)}). Put both on the same Wi-Fi: it then comes by itself." else if (mobile && it.id in asked) "waits for Wi-Fi" else null }) { f ->
            when {
                f.state == P2pFileState.DONE -> Tick()
                over -> Unit
                f.state == P2pFileState.MOVING || f.state == P2pFileState.WAITING -> Cross("Stop") { s.stop(f) }
                f.state == P2pFileState.OFFERED && f.id !in asked -> Unit   // it starts by itself
                else -> FilledTonalButton(onClick = { save(listOf(f)) }, contentPadding = PaddingValues(horizontal = 16.dp)) { Text("Save") }
            }
        }
        list("To $name", s.outgoing, s.sendRate, "out", null) { f ->
            if (f.state == P2pFileState.DONE) Tick() else if (!over) Cross("Take it off the list") { s.remove(f) }
        }
    }

    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text("Disconnect?") },
        text = { Text("Files are still going. The ones that aren't finished won't arrive.") },
        confirmButton = { TextButton(onClick = { leaving = false; P2p.leave() }) { Text("Disconnect", color = cs.error) } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Keep going") } },
        containerColor = cs.dialogSurface,
    )
    costly?.let { (bytes, go) ->
        AlertDialog(
            onDismissRequest = { costly = null },
            title = { Text("You're on mobile data") },
            text = { Text("This is ${Files.size(bytes)}. On Wi-Fi it's faster and uses none of your data.") },
            confirmButton = { TextButton(onClick = { costly = null; go() }) { Text("Use mobile data") } },
            dismissButton = { TextButton(onClick = { costly = null }) { Text("Not now") } },
            containerColor = cs.dialogSurface,
        )
    }
}

/** Wi-Fi or mobile data, and how the files go. */
@Composable
private fun Way(way: P2pWay?, mobile: Boolean, relayMax: Long) {
    val tint = if (mobile) ToolTint.AMBER else if (way?.near == true) ToolTint.GREEN else ToolTint.BLUE
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp).clip(CircleShape).background(tint.tile).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Icon(if (mobile) Icons.Rounded.SignalCellularAlt else if (way?.near == true) Icons.Rounded.Wifi else Icons.Rounded.Language, null, tint = tint.icon, modifier = Modifier.size(13.dp))
        Text((if (mobile) "Mobile data" else "Wi-Fi") + when {
            way == null -> ""
            way.relay -> " · through the relay, up to ${Files.size(relayMax)}"
            way.near && !mobile -> " · direct, same network"
            else -> " · direct"
        }, color = tint.icon, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun Pick(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.appCard(CardShape).clickable(onClickLabel = "Send ${label.lowercase()}", onClick = onClick).padding(14.dp)) {
        ToolTile(icon, ToolTint.BLUE)
        Text("Send", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun LazyListScope.list(title: String, files: List<P2pFile>, rate: Long, key: String, onAll: (() -> Unit)?, paused: Boolean = false, tooBig: (P2pFile) -> String? = { null }, act: @Composable (P2pFile) -> Unit) {
    if (files.isEmpty()) return
    item(key = "$key-head") {
        SectionHead(title, action = { if (onAll != null) TextButton(onClick = onAll, contentPadding = PaddingValues(horizontal = 10.dp)) { Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Text("Save all", Modifier.padding(start = 5.dp)) } })
        val going = files.filter { it.state == P2pFileState.MOVING || it.state == P2pFileState.WAITING }
        if (going.isNotEmpty() && rate > 1000) {
            val (done, total) = P2pTotals.of(going)
            Text("${Files.size(rate)}/s · ${Files.duration(maxOf(1, (total - done) / rate))} left", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
        }
    }
    itemsIndexed(files, key = { _, f -> "$key${f.id}" }) { i, f ->
        val cs = MaterialTheme.colorScheme
        val context = LocalContext.current
        val open = f.address?.let { a -> { openSaved(context, a, f.name, f.type) } }
        Row(Modifier.cardSlice(first = i == 0, last = i == files.lastIndex).fillMaxWidth().then(if (open != null) Modifier.clickable(onClickLabel = "Open", onClick = open) else Modifier)
            .heightIn(min = 66.dp).padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolTile(kindIcon(f.name, f.type), ToolTint.SLATE, size = 40.dp)
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
                Text(f.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val part = if (f.size > 0) (f.got.toFloat() / f.size).coerceIn(0f, 1f) else 0f
                Text(
                    when (f.state) {
                        P2pFileState.MOVING -> "${Files.size(f.got)} of ${Files.size(f.size)} · " + if (paused) "paused: put both on the same Wi-Fi" else "${(part * 100).toInt()}%"
                        P2pFileState.DONE -> Files.size(f.size) + if (open != null) " · saved in Downloads, tap to open" else " · sent"
                        P2pFileState.WAITING -> Files.size(f.size) + " · waiting"
                        P2pFileState.STOPPED -> Files.size(f.size) + " · stopped"
                        P2pFileState.FAILED -> f.why.ifBlank { "Didn't work" }
                        P2pFileState.OFFERED -> Files.size(f.size) + " · " + (tooBig(f) ?: "waiting")
                    },
                    fontSize = 12.5.sp, color = if (f.state == P2pFileState.FAILED) cs.error else cs.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
                )
                if (f.state == P2pFileState.MOVING) LinearProgressIndicator(progress = { part }, strokeCap = StrokeCap.Round, trackColor = cs.outlineVariant, modifier = Modifier.padding(top = 7.dp).fillMaxWidth().height(4.dp))
            }
            act(f)
        }
    }
}

@Composable
private fun Tick() = Icon(Icons.Rounded.Check, "Done", tint = ToolTint.GREEN.icon, modifier = Modifier.padding(end = 6.dp).size(24.dp))

@Composable
private fun Cross(label: String, onClick: () -> Unit) = Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
    Icon(Icons.Rounded.Close, label, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(21.dp))
}

/** The row on SyncUp Share's page: starts it, or shows what's going on with the other one. */
@Composable
internal fun ComputerCard(modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().appCard(CardShape).clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Computer, null, tint = ToolTint.BLUE.icon, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(if (P2p.on) "Connected to ${P2p.session?.peer?.name}" else "Phone or computer", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p2pStatus() ?: "Files of any size, near or far away", fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
    }
}

/** For "Happening now" and the card: "Sending 34%", or null when nothing is connected. */
internal fun p2pStatus(): String? {
    val s = P2p.session ?: return null
    if (!P2p.on) return null
    if (s.state == P2pState.LOST) return "Connection lost, looking for it"
    val (done, total) = P2pTotals.of(s)
    val sending = s.outgoing.any { it.state == P2pFileState.MOVING }
    if (!s.busy || total <= 0) return "Ready to send and get files"
    return (if (sending) "Sending " else "Getting files ") + "${done * 100 / total}%"
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SyncUp Share", text))
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

private fun share(context: Context, text: String) {
    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send the address")) }
}
