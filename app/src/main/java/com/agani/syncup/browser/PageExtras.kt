package com.agani.syncup.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddBox
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.agani.syncup.ui.theme.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.browser.ui.MenuRow
import com.agani.syncup.browser.ui.SheetDivider
import com.agani.syncup.downloads.DownloadRequest
import com.agani.syncup.downloads.Downloads
import com.agani.syncup.downloads.Files
import com.agani.syncup.downloads.KindTile
import com.agani.syncup.ui.theme.isLight

// ============================================================================ pull to refresh
/** The round arrow that follows a pull at the top of the page, then spins while the page reloads. */
@Composable
fun PullIndicator(tab: BrowserTab, modifier: Modifier = Modifier) {
    val pull = tab.pull
    if (pull <= 0f && !tab.pullRefreshing) return
    val cs = MaterialTheme.colorScheme
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    val progress = if (tab.pullRefreshing) 1f else (pull / threshold).coerceIn(0f, 1f)
    val dropPx = if (tab.pullRefreshing) threshold * .55f else (pull * .55f).coerceAtMost(threshold * 1.4f)
    val drop = with(LocalDensity.current) { dropPx.toDp() }
    Surface(
        shape = CircleShape,
        color = cs.surfaceContainerLowest,
        shadowElevation = 4.dp,
        modifier = modifier.offset(y = drop - 20.dp).size(40.dp).alpha(.35f + .65f * progress),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (tab.pullRefreshing) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = cs.primary)
            } else {
                Icon(
                    Icons.Rounded.Refresh, "Pull to refresh", tint = if (progress >= 1f) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier.size(24.dp).rotate(progress * 300f),
                )
            }
        }
    }
}

// ============================================================================ long-press menu
enum class PressAction { OPEN_NEW, OPEN_IN_GROUP, OPEN_INCOGNITO, COPY_LINK, SHARE_LINK, DOWNLOAD_LINK, DOWNLOAD_IMAGE, SHARE_IMAGE, OPEN_IMAGE, COPY_IMAGE_LINK }

/**
 * Long-press on a link or an image. On a SyncUp page the address stays hidden: no Copy / Share /
 * Incognito for its links, and the link is shown by the SyncUp link's name.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PressMenuSheet(target: PressTarget, tab: BrowserTab, onAction: (PressAction) -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val link = target.link
    val image = target.image
    val web = { u: String -> u.startsWith("http://") || u.startsWith("https://") }
    val hideAddress = tab.isWork
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.sheet) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp)) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(cs.field), contentAlignment = Alignment.Center) {
                    Icon(if (link != null) Icons.Rounded.Link else Icons.Rounded.Image, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    val title = target.linkText ?: if (link != null) "Link" else imageName(image.orEmpty())
                    Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = when {
                        hideAddress -> "On ${tab.workName ?: "a SyncUp link"} · address hidden"
                        link != null && web(link) -> link
                        image != null && web(image) -> UrlInput.display(image).substringBefore('/')
                        else -> "From this page"
                    }
                    Text(sub, fontSize = 12.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            SheetDivider()
            if (link != null) {
                if (web(link)) {
                    // A tab of its own, or a page in this page's tab group (user, 17 Nov 2026).
                    MenuRow(Icons.Rounded.AddBox, "Open in new tab") { onAction(PressAction.OPEN_NEW) }
                    MenuRow(Icons.Rounded.Layers, "Open in this tab group") { onAction(PressAction.OPEN_IN_GROUP) }
                    if (!hideAddress && tab.section != Section.INCOGNITO) {
                        MenuRow(Icons.Rounded.VisibilityOff, "Open in Incognito tab") { onAction(PressAction.OPEN_INCOGNITO) }
                    }
                    if (!hideAddress) {
                        MenuRow(Icons.Rounded.ContentCopy, "Copy link") { onAction(PressAction.COPY_LINK) }
                        MenuRow(Icons.Rounded.Share, "Share link") { onAction(PressAction.SHARE_LINK) }
                    }
                }
                MenuRow(Icons.Rounded.Download, "Download link", trailing = "SyncUp Downloads", tint = cs.primary, textColor = cs.primary) {
                    onAction(PressAction.DOWNLOAD_LINK)
                }
            }
            if (image != null) {
                if (link != null) SheetDivider()
                MenuRow(Icons.Rounded.Download, "Download image", tint = cs.primary, textColor = cs.primary) { onAction(PressAction.DOWNLOAD_IMAGE) }
                MenuRow(Icons.Rounded.Share, "Share image") { onAction(PressAction.SHARE_IMAGE) }
                if (web(image)) {
                    MenuRow(Icons.Rounded.Image, "Open image in new tab") { onAction(PressAction.OPEN_IMAGE) }
                    if (!hideAddress) MenuRow(Icons.Rounded.ContentCopy, "Copy image link") { onAction(PressAction.COPY_IMAGE_LINK) }
                }
            }
        }
    }
}

private fun imageName(url: String): String =
    if (url.startsWith("http")) Files.cleanName(android.net.Uri.parse(url).lastPathSegment ?: "Image") else "Image"

// ============================================================================ a site asks for a permission
/** "meet.jit.si wants to use your camera and microphone · Block / Allow" over the bottom of the page. */
@Composable
fun SitePermissionCard(prompt: SitePermissions.Prompt, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val perms = prompt.perms
    val what = when {
        SitePerm.CAMERA in perms && SitePerm.MIC in perms -> "use your camera and microphone"
        SitePerm.CAMERA in perms -> "use your camera"
        SitePerm.MIC in perms -> "use your microphone"
        SitePerm.LOCATION in perms -> "know your location"
        else -> "send you notifications"
    }
    // A card floating over the page: a soft shadow in Light, a thin edge in Dark and Incognito.
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = cs.paper,
        shadowElevation = if (cs.isLight) 8.dp else 0.dp,
        border = if (cs.isLight) null else BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        Column(Modifier.padding(start = 18.dp, end = 12.dp, top = 18.dp, bottom = 8.dp)) {
            Row {
                Box(Modifier.size(40.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(perms.first().icon, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).padding(end = 6.dp)) {
                    Text("${prompt.label} wants to $what", fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
                    Text(
                        if (prompt.incognito) "Your choice lasts until you close Incognito."
                        else "Your choice is remembered for this site. Change it any time in Settings → Site settings.",
                        fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { SitePermissions.answer(false) }) { Text("Block", fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { SitePermissions.answer(true) },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                    modifier = Modifier.height(36.dp),
                ) { Text("Allow", fontSize = 13.5.sp, fontWeight = FontWeight.Medium) }
            }
        }
    }
}

// ============================================================================ the media & file detector
/** The ⬇ button with the number of files found on the page. */
@Composable
fun DetectorButton(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.size(60.dp)) {
        Box(
            Modifier.align(Alignment.Center).size(52.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(cs.primary).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Download, "Videos, music and files on this page", tint = cs.onPrimary, modifier = Modifier.size(26.dp))
        }
        Box(
            Modifier.align(Alignment.TopEnd).heightIn(min = 22.dp).clip(RoundedCornerShape(11.dp)).background(Color(0xFFDC2626))
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("$count", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}

/**
 * "Found on this page" (11 Dec 2026: pictures, GIFs and audio too): tabs All · GIFs · Pictures · Videos · Audio
 * (· Files), pictures and GIFs as a grid of thumbnails, the rest as rows; tap to pick several, then Save (to
 * Downloads / the gallery) or Send to Talk (straight to the chat, nothing kept on the phone). Pictures under
 * 200 × 200 stay hidden until "Include small pictures" is ticked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetectedSheet(
    files: List<DetectedFile>,
    requestFor: (String) -> DownloadRequest,
    onSave: (List<DetectedFile>) -> Unit,
    onSendToTalk: (List<DetectedFile>) -> Unit,
    onDismiss: () -> Unit,
    onPlay: ((DetectedFile) -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    var tab by remember { mutableStateOf("all") }
    var small by remember { mutableStateOf(false) }
    val picked = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val shownAll = files.filter { small || !it.small }
    val smallCount = files.count { it.small }
    fun of(t: String) = shownAll.filter { f ->
        when (t) {
            "gif" -> f.gif
            "pic" -> f.kind == com.agani.syncup.downloads.FileKind.IMAGE && !f.gif
            "video" -> f.kind == com.agani.syncup.downloads.FileKind.VIDEO && !f.gif
            "audio" -> f.kind == com.agani.syncup.downloads.FileKind.MUSIC
            "file" -> f.kind != com.agani.syncup.downloads.FileKind.IMAGE && f.kind != com.agani.syncup.downloads.FileKind.VIDEO && f.kind != com.agani.syncup.downloads.FileKind.MUSIC
            else -> true
        }
    }
    val tabs = listOf("all" to "All", "gif" to "GIFs", "pic" to "Pictures", "video" to "Videos", "audio" to "Audio", "file" to "Files")
        .filter { (k, _) -> k == "all" || of(k).isNotEmpty() }
    val list = of(tab)
    val chosen = files.filter { it.url in picked }
    // Something Talk can take: pictures, GIFs, videos, audio.
    val talkable = chosen.isNotEmpty() && chosen.all { it.kind == com.agani.syncup.downloads.FileKind.IMAGE || it.kind == com.agani.syncup.downloads.FileKind.VIDEO || it.kind == com.agani.syncup.downloads.FileKind.MUSIC }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = cs.sheet) {
        Column(Modifier.padding(bottom = 12.dp)) {
            Text("Found on this page · ${shownAll.size}", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface,
                modifier = Modifier.padding(start = 20.dp, end = 16.dp, bottom = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tabs.forEach { (k, label) ->
                    FilterChip(selected = tab == k, onClick = { tab = k }, label = { Text(if (k == "all") label else "$label · ${of(k).size}") })
                }
            }
            if (smallCount > 0) Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(10.dp)).clickable { small = !small }.padding(end = 10.dp),
            ) {
                Checkbox(checked = small, onCheckedChange = { small = it })
                Text("Include small pictures ($smallCount)", fontSize = 13.sp, color = cs.onSurfaceVariant)
            }
            val grid = list.filter { it.kind == com.agani.syncup.downloads.FileKind.IMAGE || it.gif }
            val rows = list.filter { it !in grid }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(104.dp),
                modifier = Modifier.heightIn(max = 440.dp).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                gridItems(grid, key = { "g" + it.url }) { f -> Thumb(f, requestFor, f.url in picked) { if (f.url in picked) picked.remove(f.url) else picked.add(f.url) } }
                gridItems(rows, key = { "r" + it.url }, span = { GridItemSpan(maxLineSpan) }) { f ->
                    DetectedRow(f, requestFor, f.url in picked, onToggle = { if (f.url in picked) picked.remove(f.url) else picked.add(f.url) }, onPlay = onPlay)
                }
            }
            if (list.isEmpty()) Text("Nothing here yet.", color = cs.onSurfaceVariant, modifier = Modifier.padding(20.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 10.dp),
            ) {
                Text(if (picked.isEmpty()) "Tap to pick" else "${picked.size} picked", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (picked.isEmpty() && list.size > 1) TextButton(onClick = { picked.addAll(list.map { it.url }.filter { it !in picked }) }) { Text("Pick all") }
                if (picked.isNotEmpty()) TextButton(onClick = { picked.clear() }) { Text("Clear") }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.OutlinedButton(enabled = chosen.isNotEmpty(), onClick = { onSave(chosen) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Save")
                }
                Button(enabled = talkable, onClick = { onSendToTalk(chosen) }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Rounded.Send, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Send to Talk")
                }
            }
            InfoNote(
                "Only files the site lets you load. YouTube and protected videos (Netflix, Prime, Hotstar…) can't be downloaded.",
                Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp),
            )
        }
    }
}

/** A picture or GIF: its thumbnail (GIFs move), its size, a tick when picked. */
@Composable
private fun Thumb(f: DetectedFile, requestFor: (String) -> DownloadRequest, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh)
            .then(if (on) Modifier.border(3.dp, cs.primary, RoundedCornerShape(12.dp)) else Modifier).clickable(onClick = onClick),
    ) {
        // GIFs move right in the grid (user, 11 Dec 2026: "GIFs have to preview"); only the tiles on screen load.
        val context = androidx.compose.ui.platform.LocalContext.current
        val still: @Composable () -> Unit = {
            val model = remember(f.url) { requestFor(f.url).let { r -> com.agani.syncup.ui.browserImage(context, f.url, r.userAgent, r.referer) } }
            coil.compose.AsyncImage(model = model, contentDescription = f.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        when {
            f.gif && f.kind == com.agani.syncup.downloads.FileKind.VIDEO -> requestFor(f.url).let { r ->
                com.agani.syncup.ui.GifVideo(f.url, Modifier.fillMaxSize(), badge = false, userAgent = r.userAgent, referer = r.referer)
            }
            f.kind == com.agani.syncup.downloads.FileKind.VIDEO -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(30.dp))
            }
            f.gif -> requestFor(f.url).let { r ->
                com.agani.syncup.ui.AnimatedGif(f.url, Modifier.fillMaxSize(), badge = false, fallback = still, userAgent = r.userAgent, referer = r.referer)
            }
            else -> still()
        }
        if (f.gif) com.agani.syncup.ui.GifBadge(Modifier.align(Alignment.BottomStart))
        if (f.width > 0 && !f.gif) Text("${f.width}×${f.height}", fontSize = 10.sp, color = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = .55f)).padding(horizontal = 4.dp))
        Box(
            Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).clip(CircleShape)
                .background(if (on) cs.primary else Color.Black.copy(alpha = .35f)).border(1.5.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (on) Icon(Icons.Rounded.Check, "Picked", tint = cs.onPrimary, modifier = Modifier.size(15.dp)) }
    }
}

@Composable
private fun DetectedRow(f: DetectedFile, requestFor: (String) -> DownloadRequest, on: Boolean, onToggle: () -> Unit, onPlay: ((DetectedFile) -> Unit)?) {
    val cs = MaterialTheme.colorScheme
    var size by remember(f.url) { mutableLongStateOf(-2L) } // -2 = still checking
    LaunchedEffect(f.url) {
        val r = requestFor(f.url)
        size = runCatching { Downloads.probe(r.url, r.userAgent, r.referer, r.cookies).size }.getOrDefault(-1L)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (on) cs.primaryContainer.copy(alpha = .5f) else Color.Transparent)
            .clickable(onClick = onToggle).padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        KindTile(f.kind)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sizeText = when (size) {
                -2L -> "Checking size…"
                -1L -> "Size unknown"
                else -> Files.size(size)
            }
            Text(listOfNotNull(f.kind.label, sizeText, if (f.playing) "playing on the page" else null).joinToString(" · "), fontSize = 12.sp, color = cs.onSurfaceVariant)
        }
        // Videos play in SyncUp's player; audio right here (▶).
        val music = f.kind == com.agani.syncup.downloads.FileKind.MUSIC
        if (onPlay != null && f.kind == com.agani.syncup.downloads.FileKind.VIDEO || music) {
            val playingHere = music && com.agani.syncup.pesu.VoicePlayer.playing == f.url
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(17.dp)).background(cs.surfaceContainerHighest)
                    .clickable { if (music) com.agani.syncup.pesu.VoicePlayer.toggle(f.url) else onPlay?.invoke(f) },
                contentAlignment = Alignment.Center,
            ) { Icon(if (playingHere) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play ${f.name}", tint = cs.onSurface, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(8.dp))
        }
        Icon(if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (on) "Picked" else "Not picked",
            tint = if (on) cs.primary else cs.onSurfaceVariant)
    }
}
