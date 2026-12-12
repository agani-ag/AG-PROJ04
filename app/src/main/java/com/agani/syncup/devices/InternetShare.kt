package com.agani.syncup.devices

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.about.AboutYou
import com.agani.syncup.pesu.Pesu
import com.agani.syncup.pesu.PesuChatDto
import com.agani.syncup.pesu.PesuThread
import kotlinx.coroutines.launch

/** What kind of Pesu message a picked file becomes. */
private fun pesuKind(context: Context, uri: Uri): String {
    val mime = context.contentResolver.getType(uri).orEmpty()
    return when {
        mime.startsWith("image/") && mime != "image/svg+xml" -> "image"
        mime.startsWith("video/") -> "video"
        mime.startsWith("audio/") -> "audio"
        else -> "file"
    }
}

/**
 * SyncUp Share → Over the internet (user, 2 Dec 2026). With [files] (picked here, or shared from another app):
 * send them to a Pesu contact (as Pesu messages), to my other device (SyncUp Live), or get a code (one file).
 * Without files: pick some, or receive with a code.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InternetShareSheet(files: List<Uri>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf(files) }
    var step by remember { mutableStateOf(if (files.isEmpty()) "start" else "where") }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf<DropDto?>(null) }
    var device by remember { mutableStateOf<OtherDevice?>(null) }
    var receive by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) { picked = uris; step = "where" }
    }
    val pesuReady = Pesu.enabled && Pesu.me?.let { !it.banned && it.agreed } == true && (AboutYou.age ?: 0) >= 18
    // Talk's ID isn't loaded until Talk opens: load it here, so "A Talk contact" is offered straight away.
    LaunchedEffect(Unit) { if (Pesu.enabled && Pesu.me == null && (AboutYou.age ?: 0) >= 18) Pesu.loadMe(context) }
    LaunchedEffect(pesuReady) { if (pesuReady) Pesu.refresh(context) }

    fun toPesu(chat: PesuChatDto) {
        scope.launch {
            error = null
            val thread = PesuThread(context, chat.id, chat)
            for ((i, uri) in picked.withIndex()) {
                progress = i.toFloat() / picked.size
                val err = thread.sendMedia(pesuKind(context, uri), uri, null, "")
                if (err != null) { error = err; break }
            }
            progress = null
            if (error == null) {
                Toast.makeText(context, "Sent to ${chat.peer.label} in Talk", Toast.LENGTH_SHORT).show()
                onDismiss()
            }
        }
    }

    fun byCode() {
        val uri = picked.firstOrNull() ?: return
        scope.launch {
            error = null
            progress = 0f
            Drops.send(context, uri) { progress = it }.onSuccess { code = it }.onFailure { error = it.message }
            progress = null
        }
    }

    ModalBottomSheet(onDismissRequest = { if (progress == null) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Over the internet", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            when (step) {
                "start" -> {
                    Text("To someone far away, or your other devices.", fontSize = 13.sp, color = cs.onSurfaceVariant)
                    Choice(Icons.Rounded.UploadFile, "Send files", "Photos, videos or any file") { pick.launch(arrayOf("*/*")) }
                    Choice(Icons.Rounded.Download, "Receive with a code", "Someone gave you a 6-letter code") { receive = true }
                }
                "where" -> {
                    Text(if (picked.size == 1) "1 file — send it to:" else "${picked.size} files — send them to:", fontSize = 13.sp, color = cs.onSurfaceVariant)
                    if (MyDevices.available) Choice(Icons.Rounded.Devices, "My other device", "Your TV or phone with SyncUp open") { step = "device" }
                    if (pesuReady) Choice(Icons.Rounded.Forum, "A Talk contact", "Sent as Talk messages") { step = "pesu" }
                    if (picked.size == 1) Choice(Icons.Rounded.Pin, "Get a code", "Anyone with SyncUp can get it for a day") { byCode() }
                    else Text("Codes are for one file at a time.", fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
                    Text("Up to 10 MB a photo or file, 100 MB a video.", fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
                }
                "pesu" -> {
                    val chats = Pesu.chats.filter { it.state == "open" && !it.blocked && !it.peer.gone && !it.locked }
                    if (chats.isEmpty()) Text("No Talk chats yet — start one in Talk first.", fontSize = 14.sp, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp))
                    chats.forEach { c -> Choice(Icons.Rounded.Forum, c.peer.label, c.peer.syncId) { if (progress == null) toPesu(c) } }
                }
                "device" -> {
                    LaunchedEffect(Unit) { MyDevices.roll() }
                    if (MyDevices.online.isEmpty()) Text("Looking for your devices with SyncUp open…", fontSize = 14.sp, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp))
                    MyDevices.online.forEach { d -> Choice(Icons.Rounded.Devices, d.name, if (d.tv) "TV" else "Phone") { device = d } }
                }
            }
            progress?.let { p ->
                Text("Sending…", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp))
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clip(CircleShape))
            }
            error?.let { Text(it, color = cs.error, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
        }
    }
    code?.let { d -> CodeMadeDialog(d) { code = null; onDismiss() } }
    device?.let { d -> SendToDeviceSheet(d, onDismiss = { device = null; onDismiss() }, files = picked) }
    if (receive) ReceiveCodeSheet(onDismiss = { receive = false; onDismiss() })
}

@Composable
private fun Choice(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerLow)
            .clickable(onClick = onClick).padding(14.dp),
    ) {
        Icon(icon, null, tint = cs.primary, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
    }
}
