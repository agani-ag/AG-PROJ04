@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.agani.syncup.pesu

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Send to Talk (the browser's detector): pick up to 5 chats / group chats. "Send" sends the file (fetched by
 * Cloudinary, or through the phone's cache — never kept); "Send link instead" sends just its link.
 */
@Composable
fun SendToTalkSheet(items: List<SendItem>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val picked = remember { mutableStateListOf<TalkTarget>() }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        Pesu.init(context)
        if (Pesu.me == null) Pesu.loadMe(context)
        Pesu.refresh(context)
        Pesu.refreshGroups(context)
        loaded = true
    }
    val targets = Pesu.chats.filter { it.state == "open" && !it.blocked && !it.peer.gone && (!it.locked || TalkLock.open) }.map { TalkTarget(chat = it.id, title = it.peer.label) } +
        Pesu.groups.map { TalkTarget(group = it.id, title = it.name) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Text("Send to Talk", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp))
            Text(
                (if (items.size == 1) "1 file" else "${items.size} files") + " · " + if (picked.isEmpty()) "pick up to 5 chats" else "${picked.size} of 5 picked",
                fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp),
            )
            LazyColumn(Modifier.heightIn(max = 400.dp).padding(top = 6.dp)) {
                if (!loaded && targets.isEmpty()) item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
                }
                if (loaded && targets.isEmpty()) item {
                    Text(if (Pesu.me == null) "Set up Talk first (Tools → Talk), then send things to your chats." else "No chats to send to yet.",
                        color = cs.onSurfaceVariant, modifier = Modifier.padding(20.dp))
                }
                items(targets, key = { (if (it.group != null) "g" else "c") + (it.group ?: it.chat) }) { t ->
                    val on = t in picked
                    val enabled = on || picked.size < 5
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled) { if (on) picked.remove(t) else picked.add(t) }
                            .padding(horizontal = 20.dp, vertical = 11.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(t.title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface.copy(alpha = if (enabled) 1f else .45f))
                            if (t.group != null) Text("Group chat", fontSize = 12.sp, color = cs.onSurfaceVariant)
                        }
                        Icon(if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
                            tint = if (on) cs.primary else cs.onSurfaceVariant)
                    }
                }
            }
            Text("The file goes straight to Talk — it isn't saved on this phone. Use Save for that.", fontSize = 12.sp,
                color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(enabled = picked.isNotEmpty(), onClick = {
                    TalkSend.send(context, items, picked.toList(), asLink = true); onDismiss()
                }, modifier = Modifier.weight(1f)) { Text("Send link instead") }
                Button(enabled = picked.isNotEmpty(), onClick = {
                    TalkSend.send(context, items, picked.toList(), asLink = false); onDismiss()
                }, modifier = Modifier.weight(1f)) { Text("Send") }
            }
        }
    }
}

/** A picked GIF version as something to send. */
fun GifVersion.toItem(request: com.agani.syncup.downloads.DownloadRequest): SendItem =
    SendItem(url, kind, gif = true, name = url.substringAfterLast('/').substringBefore('?').ifBlank { "gif.gif" }, request = request.copy(url = url))
