@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.agani.syncup.pesu

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.agani.syncup.chat.ChatConversation
import com.agani.syncup.cloud.CloudHttp
import com.agani.syncup.cloud.UploadSource
import com.agani.syncup.data.ApiClient
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * What's being shared into Talk (user, 12 Dec 2026): files from any app (photos, videos, any file — one or many), text
 * (WhatsApp messages, a note, an address) and / or a web page from SyncUp's browser ([title] is its name).
 */
data class TalkSharePayload(
    val uris: List<Uri> = emptyList(), val text: String = "", val title: String = "", val isPage: Boolean = false,
    /** Files from Cloud (user, 12 Dec 2026): Cloudinary copies each into Talk from its link — nothing comes to the phone. */
    val cloud: List<com.agani.syncup.cloud.CloudItem> = emptyList(),
)

/**
 * A Cloud file as Talk sends it: a copy made by Cloudinary from the file's link (its own upload for Talk), so deleting
 * the chat never touches the file in Cloud.
 */
fun com.agani.syncup.cloud.CloudItem.toSendItem(): SendItem {
    val kind = when {
        kind == "documents" || kind == "other" -> "file"
        isImage -> "image"
        isVideo -> "video"
        isAudio -> "audio"
        else -> "file"
    }
    val fullName = if (ext.isNotBlank() && !name.lowercase().endsWith(".$ext")) "$name.$ext" else name
    return SendItem(url, kind, gif = ext == "gif", name = fullName, request = com.agani.syncup.downloads.DownloadRequest(url))
}

/**
 * The "Talk" target in the phone's share menu (user, 12 Dec 2026): a sharing shortcut, so it sits in the top row with
 * SyncUp's mark drawn on its bottom right by Android (like a WhatsApp contact). Only while the person has a Talk ID; it
 * also shows when SyncUp's icon is long-pressed (opens Talk).
 */
object TalkShareShortcut {
    private const val ID = "talk_share_target"
    const val CATEGORY = "com.agani.syncup.category.TALK_SHARE"
    private var pushed: Boolean? = null

    fun update(context: Context, hasTalk: Boolean) {
        if (pushed == hasTalk) return
        pushed = hasTalk
        val app = context.applicationContext
        runCatching {
            if (!hasTalk) {
                androidx.core.content.pm.ShortcutManagerCompat.removeDynamicShortcuts(app, listOf(ID))
                return
            }
            val open = android.content.Intent(app, com.agani.syncup.MainActivity::class.java)
                .setAction(android.content.Intent.ACTION_VIEW)
                .putExtra(com.agani.syncup.MainActivity.EXTRA_OPEN_TOOL, "PESU")
            val info = androidx.core.content.pm.ShortcutInfoCompat.Builder(app, ID)
                .setShortLabel("Talk").setLongLabel("Talk")
                .setIcon(androidx.core.graphics.drawable.IconCompat.createWithResource(app, com.agani.syncup.R.drawable.ic_talk_bubble))
                .setIntent(open)
                .setCategories(setOf(CATEGORY))
                .setLongLived(true)
                .setRank(0)
                .build()
            androidx.core.content.pm.ShortcutManagerCompat.pushDynamicShortcut(app, info)
        }
    }
}

/** One of the sheet's own buttons when nothing is picked yet (Copy link, Other apps…), like Instagram's bottom row. */
data class ShareAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

private const val MOST = 5   // the server's forward limit: one upload, then the same message to up to 4 more

/**
 * Share to Talk, Instagram-style (user, 12 Dec 2026): what's shared on top, a search, the chats as a grid of faces —
 * tap one or more (up to 5) — then "Write a message…" and Send. The sheet closes at once and Talk sends it in the
 * background, so the person carries on where they were (the gallery, WhatsApp, the page they're reading).
 * [actions]: buttons shown while nothing is picked (the browser's Copy link / Other apps); [onOpenTalk]: when Talk isn't set up.
 */
@Composable
fun TalkShareSheet(payload: TalkSharePayload, onDismiss: () -> Unit, actions: List<ShareAction> = emptyList(), onOpenTalk: (() -> Unit)? = null) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val picked = remember { mutableStateListOf<TalkTarget>() }
    var loaded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var preparing by remember { mutableStateOf(false) }
    // "Show locked chats": the Talk chat PIN (or fingerprint) each time, for this share only — Talk stays locked.
    var showLocked by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        Pesu.init(context)
        if (Pesu.me == null) Pesu.loadMe(context)
        if (Pesu.me != null) {
            Pesu.refresh(context)
            Pesu.refreshGroups(context)
        }
        loaded = true
    }
    // Every open chat and group chat, newest first; locked chats only once "Show locked chats" is on.
    val all = (Pesu.chats.filter { it.state == "open" && !it.blocked && !it.peer.gone && (!it.locked || showLocked) }
        .map { ShareTarget(TalkTarget(chat = it.id, title = it.peer.label), it.atMs, person = it.peer) } +
        Pesu.groups.map { ShareTarget(TalkTarget(group = it.id, title = it.name), it.atMs, icon = it.icon, colour = it.colour) })
        .sortedByDescending { it.at }
    val shown = query.trim().let { q -> if (q.isEmpty()) all else all.filter { it.target.title.contains(q, ignoreCase = true) } }
    fun hideLocked() {
        showLocked = false
        val locked = Pesu.chats.filter { it.locked }.mapTo(HashSet()) { it.id }
        picked.removeAll { it.chat != null && it.chat in locked }  // a picked locked chat goes with them
    }

    ModalBottomSheet(onDismissRequest = { if (!preparing) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
            SharedPreview(payload, if (actions.isEmpty()) "Send to Talk" else "Share")
            Spacer(Modifier.height(12.dp))
            // Search, like Instagram's.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp))
                    .background(cs.surfaceContainerHigh).padding(horizontal = 12.dp),
            ) {
                Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search", color = cs.onSurfaceVariant, fontSize = 15.sp)
                    BasicTextField(query, { query = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface, fontSize = 15.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(cs.primary), modifier = Modifier.fillMaxWidth())
                }
            }
            if (Pesu.me?.lockPin == true) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { if (showLocked) hideLocked() else asking = true }
                        .padding(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
                ) {
                    Icon(if (showLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Show locked chats", fontSize = 14.sp, color = cs.onSurface, modifier = Modifier.weight(1f))
                    Switch(checked = showLocked, onCheckedChange = { if (it) asking = true else hideLocked() })
                }
            }
            if (asking) UnlockDialog(onDismiss = { asking = false }, onOpen = { asking = false; showLocked = true }, keepOpen = false)
            Box(Modifier.fillMaxWidth().heightIn(min = 150.dp, max = 330.dp)) {
                when {
                    !loaded && all.isEmpty() -> CircularProgressIndicator(Modifier.size(26.dp).align(Alignment.Center))
                    loaded && Pesu.me == null -> NoTalk("Set up Talk first, then you can send things to your chats.", onOpenTalk)
                    loaded && all.isEmpty() -> NoTalk("No chats yet. Start one in Talk, then send things here.", onOpenTalk)
                    shown.isEmpty() -> Text("No chat called “${query.trim()}”", color = cs.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(shown, key = { (if (it.target.group != null) "g" else "c") + (it.target.group ?: it.target.chat) }) { t ->
                            val on = picked.any { it.chat == t.target.chat && it.group == t.target.group }
                            val enabled = on || picked.size < MOST
                            Face(t, on, enabled) {
                                if (on) picked.removeAll { it.chat == t.target.chat && it.group == t.target.group }
                                else if (enabled) picked.add(t.target)
                                else Toast.makeText(context, "Up to $MOST chats at a time", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
            // Picked: a message and Send. Nothing picked: the sheet's own buttons (browser), like Instagram's bottom row.
            AnimatedVisibility(picked.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 14.dp, vertical = 12.dp)) {
                        if (note.isEmpty()) Text("Write a message…", color = cs.onSurfaceVariant, fontSize = 15.sp)
                        BasicTextField(note, { note = it.take(2000) }, maxLines = 4,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface, fontSize = 15.sp),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(cs.primary), modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = !preparing,
                        onClick = {
                            preparing = true
                            if (payload.cloud.isNotEmpty()) {
                                // From Cloud: sent from here on its own (Cloudinary does the copying); a note when done.
                                TalkSend.send(context, payload.cloud.map { it.toSendItem() }, picked.toList(), asLink = false, caption = note)
                                preparing = false
                                onDismiss()
                                return@Button
                            }
                            scope.launch {
                                val err = TalkShareSend.send(context, payload, picked.toList(), note)
                                preparing = false
                                if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show() else onDismiss()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        if (preparing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = cs.onPrimary)
                        else Text(if (picked.size == 1) "Send" else "Send to ${picked.size} chats", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (picked.isEmpty() && actions.isNotEmpty()) {
                androidx.compose.material3.HorizontalDivider(color = cs.outlineVariant.copy(alpha = .5f))
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(actions) { a ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(76.dp).clip(RoundedCornerShape(12.dp)).clickable { a.onClick() }.padding(vertical = 6.dp),
                        ) {
                            Box(Modifier.size(52.dp).clip(CircleShape).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                                Icon(a.icon, null, tint = cs.onSurface, modifier = Modifier.size(24.dp))
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(a.label, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 15.sp, color = cs.onSurface)
                        }
                    }
                }
            } else if (picked.isEmpty()) Spacer(Modifier.height(12.dp))
        }
    }
}

/** A chat in the grid: who (or the group), when it last spoke — for the newest-first order. */
private data class ShareTarget(val target: TalkTarget, val at: Long, val person: PesuPersonDto? = null, val icon: String? = null, val colour: String? = null)

@Composable
private fun Face(t: ShareTarget, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp),
    ) {
        Box {
            Box(Modifier.size(64.dp).then(if (on) Modifier.border(2.5.dp, cs.primary, CircleShape).padding(4.dp) else Modifier),
                contentAlignment = Alignment.Center) {
                val size = if (on) 56 else 64
                if (t.person != null) Avatar(t.person, size) else GroupTile(t.icon, t.colour, size)
            }
            if (on) Box(
                Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape).background(cs.surface).padding(2.dp).clip(CircleShape).background(cs.primary),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Check, null, tint = cs.onPrimary, modifier = Modifier.size(14.dp)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            t.target.title, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
            color = cs.onSurface.copy(alpha = if (enabled) 1f else .45f),
        )
        if (t.target.group != null) Text("Group", fontSize = 11.sp, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun NoTalk(text: String, onOpenTalk: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (onOpenTalk != null) TextButton(onClick = onOpenTalk) { Text("Open Talk") }
    }
}

/** The top of the sheet: the photos (small squares), a file's name, the page, or the words being shared. */
@Composable
private fun SharedPreview(p: TalkSharePayload, heading: String) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(heading, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
        Spacer(Modifier.height(10.dp))
        when {
            p.cloud.isNotEmpty() -> {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(p.cloud) { f ->
                        Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                            val thumb = f.thumbUrl
                            if (thumb != null) AsyncImage(thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp))
                            else Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(4.dp)) {
                                Icon(if (f.isAudio) Icons.Rounded.AudioFile else Icons.AutoMirrored.Rounded.InsertDriveFile, null, tint = cs.primary, modifier = Modifier.size(24.dp))
                                Text(f.name, fontSize = 9.sp, maxLines = 2, lineHeight = 11.sp, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
                val words = if (p.cloud.size == 1) "1 file from Cloud" else "${p.cloud.size} " + (if (p.cloud.all { it.isImage }) "photos" else "files") + " from Cloud"
                Text(words, fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
            p.uris.isNotEmpty() -> {
                val infos = remember(p.uris) { p.uris.map { shareInfo(context, it) } }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(infos) { f ->
                        Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                            if (f.kind == "image") AsyncImage(f.uri, null, contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp))
                            else Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(4.dp)) {
                                Icon(when (f.kind) { "video" -> Icons.Rounded.Videocam; "audio" -> Icons.Rounded.AudioFile; else -> Icons.AutoMirrored.Rounded.InsertDriveFile },
                                    null, tint = cs.primary, modifier = Modifier.size(24.dp))
                                Text(f.name, fontSize = 9.sp, maxLines = 2, lineHeight = 11.sp, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
                val words = if (infos.size == 1) "1 " + kindWord(infos[0].kind) else "${infos.size} " + if (infos.all { it.kind == "image" }) "photos" else "files"
                Text(words, fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
            p.isPage -> Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainerHigh).padding(10.dp),
            ) {
                com.agani.syncup.browser.SiteMark(p.text, p.title, circle = 44.dp, iconSize = 24.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.title.ifBlank { p.text }, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
                    Text(android.net.Uri.parse(p.text).host?.removePrefix("www.") ?: p.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurfaceVariant)
                }
            }
            else -> Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainerHigh).padding(12.dp),
            ) {
                Icon(if (isLink(p.text)) Icons.Rounded.Link else Icons.AutoMirrored.Rounded.Notes, null, tint = cs.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(p.text, fontSize = 14.sp, maxLines = 4, overflow = TextOverflow.Ellipsis, color = cs.onSurface, lineHeight = 19.sp)
            }
        }
    }
}

private fun isLink(text: String) = text.trim().let { (it.startsWith("http://") || it.startsWith("https://")) && ' ' !in it }

private fun kindWord(kind: String) = when (kind) { "image" -> "photo"; "video" -> "video"; "audio" -> "audio file"; else -> "file" }

/** A shared file: its kind for Talk ("image", "video", "audio" or "file"), GIF or not, name and type. */
private data class ShareInfo(val uri: Uri, val kind: String, val gif: Boolean, val name: String, val mime: String)

private fun shareInfo(context: Context, uri: Uri): ShareInfo {
    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase()) ?: "application/octet-stream"
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) name = c.getString(0)
        }
    }
    val kind = when {
        mime.startsWith("image/") && mime != "image/svg+xml" -> "image"
        mime.startsWith("video/") -> "video"
        mime.startsWith("audio/") -> "audio"
        else -> "file"
    }
    return ShareInfo(uri, kind, mime == "image/gif", name, mime)
}

/**
 * Sending what was shared. While the sheet is still up, each file is read into SyncUp's private cache (a photo made
 * smaller first) — another app's permission to read its files ends when the share screen closes. Then the sheet goes
 * and a background job ([TalkShareWorker]) sends it: Android cuts the network of an app that's only in the background,
 * but not a job's. The first chat gets the upload, the others the same message (Forward), so nothing goes up twice.
 * The copies are deleted as soon as they're sent.
 */
object TalkShareSend {
    /** Null once it's on its way; else why it can't be sent (the sheet stays). */
    suspend fun send(context: Context, payload: TalkSharePayload, targets: List<TalkTarget>, note: String): String? {
        val app = context.applicationContext
        val words = listOf(note.trim(), payload.text.trim()).filter { it.isNotEmpty() }.joinToString("\n").take(4000)
        if (payload.uris.isEmpty() && words.isEmpty()) return "Nothing to send."
        val files = try {
            withContext(Dispatchers.IO) { payload.uris.map { copy(app, shareInfo(app, it)) } }
        } catch (e: PesuException) {
            return e.message
        } catch (e: Exception) {
            return "SyncUp couldn't read what was shared."
        }
        val job = Job(words, targets.map { JobTarget(it.chat, it.group, it.title) },
            files.map { JobFile(it.file.absolutePath, it.kind, it.gif, it.name, it.mime) })
        val jobFile = withContext(Dispatchers.IO) {
            File(File(app.cacheDir, "talk-share").apply { mkdirs() }, "job-${System.nanoTime()}.json").apply { writeText(com.google.gson.Gson().toJson(job)) }
        }
        val request = androidx.work.OneTimeWorkRequestBuilder<TalkShareWorker>()
            .setInputData(androidx.work.workDataOf("job" to jobFile.absolutePath))
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .setExpedited(androidx.work.OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        androidx.work.WorkManager.getInstance(app).enqueue(request)
        if (files.isNotEmpty()) Toast.makeText(app, if (files.size == 1) "Sending to Talk…" else "Sending ${files.size} files to Talk…", Toast.LENGTH_SHORT).show()
        return null
    }

    internal data class Job(val words: String, val targets: List<JobTarget>, val files: List<JobFile>)
    internal data class JobTarget(val chat: Long?, val group: Long?, val title: String)
    internal data class JobFile(val path: String, val kind: String, val gif: Boolean, val name: String, val mime: String)

    /** The job's work: each file up and into the chats (or the words alone). Messages for the toast. */
    internal suspend fun run(app: Context, job: Job) {
        Pesu.init(app)
        val targets = job.targets.map { TalkTarget(it.chat, it.group, it.title) }
        val errors = mutableListOf<Throwable?>()
        if (job.files.isEmpty()) {
            targets.forEach { t -> errors += runCatching { TalkSend.post(app, t, JsonObject().apply { addProperty("text", job.words) }) }.exceptionOrNull() }
        }
        job.files.forEachIndexed { i, jf ->
            withContext(Dispatchers.Main) { TalkSend.status = if (job.files.size > 1) "Sending ${i + 1} of ${job.files.size} to Talk…" else "Sending to Talk…" }
            val f = Ready(File(jf.path), jf.kind, jf.gif, jf.name, jf.mime)
            errors += runCatching {
                try {
                    val body = upload(app, f)
                    if (i == 0 && job.words.isNotEmpty()) body.addProperty("text", job.words)
                    val first = targets.first()
                    val sent = TalkSend.post(app, first, body)
                    val rest = targets.drop(1)
                    if (rest.isNotEmpty() && sent != null) {
                        Pesu.forward(app, sent, first.chat, first.group, rest.mapNotNull { it.chat }, rest.mapNotNull { it.group })?.let { throw PesuException(it) }
                    }
                } finally {
                    f.file.delete()
                }
            }.exceptionOrNull()
        }
        withContext(Dispatchers.Main) {
            TalkSend.status = null
            finish(app, targets, errors)
        }
    }

    private fun finish(app: Context, targets: List<TalkTarget>, errors: List<Throwable?>) {
        errors.filterNotNull().forEach { android.util.Log.w("TalkShare", "Couldn't send a shared item", it) }
        val err = errors.firstOrNull { it != null }
        val msg = when {
            err != null -> (err as? PesuException)?.message ?: (err as? com.agani.syncup.cloud.CloudException)?.message ?: "Couldn't send it. Please try again."
            targets.size == 1 -> "Sent to ${targets.first().title}"
            else -> "Sent to ${targets.size} chats"
        }
        Toast.makeText(app, msg, Toast.LENGTH_LONG).show()
        Pesu.refreshSoon(app, 200)
    }

    /** A file read into the private cache, ready to go up. */
    private class Ready(val file: File, val kind: String, val gif: Boolean, val name: String, val mime: String)

    private const val IMAGE_MOST = 10L * 1024 * 1024
    private const val VIDEO_MOST = 100L * 1024 * 1024

    private fun copy(context: Context, f: ShareInfo): Ready {
        val dir = File(context.cacheDir, "talk-share").apply { mkdirs() }
        // A photo is made smaller, as in a chat (a GIF stays as it is, or it would stop moving).
        if (f.kind == "image" && !f.gif) {
            val bytes = ChatConversation.shrink(context, f.uri) ?: throw PesuException("Couldn't read that photo.")
            val out = File.createTempFile("share", ".jpg", dir).apply { writeBytes(bytes) }
            return Ready(out, "image", false, "photo.jpg", "image/jpeg")
        }
        val most = if (f.kind == "image" || f.kind == "file") IMAGE_MOST else VIDEO_MOST
        val out = File.createTempFile("share", ".bin", dir)
        try {
            val input = context.contentResolver.openInputStream(f.uri) ?: throw PesuException("SyncUp can't open “${f.name}”.")
            input.use { inp ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > most) throw PesuException("“${f.name}” is too big to send (up to ${most / (1024 * 1024)} MB).")
                        o.write(buf, 0, n)
                    }
                }
            }
        } catch (e: Exception) {
            out.delete()
            throw e
        }
        return Ready(out, f.kind, f.gif, f.name, f.mime)
    }

    private suspend fun upload(context: Context, f: Ready): JsonObject {
        // A GIF goes up as a video: Cloudinary keeps it as a looping MP4 (same look, far smaller).
        val kind = if (f.gif) "video" else f.kind
        val signed = Pesu.call(context) { a, k ->
            ApiClient.service.pesuMedia(a, k, JsonObject().apply { addProperty("kind", kind); addProperty("name", f.name); if (f.gif) addProperty("gif", true) })
        }
        if (f.file.length() > signed.maxBytes) throw PesuException("“${f.name}” is too big to send (up to ${signed.maxBytes / (1024 * 1024)} MB).")
        val source = UploadSource.stream(context, f.name, f.mime, f.file.length()) { f.file.inputStream() }
        val result = CloudHttp.upload(signed.url, signed.params, source) {}
        return JsonObject().apply {
            addProperty("text", "")
            add("media", JsonObject().apply {
                addProperty("kind", kind)
                if (f.gif) addProperty("gif", true)
                add("result", JsonParser.parseString(result.toString()))
            })
        }
    }
}

/**
 * Sends what was shared into Talk (see [TalkShareSend]). A job, so Android lets it use the network after the share
 * screen has closed; expedited (at once). Older phones (before Android 12) run it with a small "Sending to Talk…"
 * notification while it works.
 */
class TalkShareWorker(context: Context, params: androidx.work.WorkerParameters) : androidx.work.CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val path = inputData.getString("job") ?: return Result.success()
        val file = File(path)
        val job = runCatching { com.google.gson.Gson().fromJson(file.readText(), TalkShareSend.Job::class.java) }.getOrNull()
        file.delete()
        if (job == null || job.targets.isEmpty()) return Result.success()
        TalkShareSend.run(applicationContext, job)
        return Result.success()
    }

    override suspend fun getForegroundInfo(): androidx.work.ForegroundInfo {
        val app = applicationContext
        val mgr = app.getSystemService(android.app.NotificationManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            mgr?.createNotificationChannel(android.app.NotificationChannel("talk_send", "Sending to Talk", android.app.NotificationManager.IMPORTANCE_LOW))
        }
        val n = androidx.core.app.NotificationCompat.Builder(app, "talk_send")
            .setSmallIcon(com.agani.syncup.R.drawable.ic_notify_talk)
            .setContentTitle("Sending to Talk…")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()
        return androidx.work.ForegroundInfo(7311, n)
    }
}
