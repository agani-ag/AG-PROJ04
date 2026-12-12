package com.agani.syncup.cloud

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.widget.Toast
import com.agani.syncup.browser.ui.EmptyState

/** At most this many Cloud files go in one send. */
private const val MOST = 10

/**
 * Talk's 📎 → Cloud (user, 12 Dec 2026): the person's Cloud files — their own folder, or everything for an Everything
 * account — by kind, whatever folder they're in. Tap to pick (up to [MOST]), then Send: [onSend] gets them.
 */
@Composable
fun CloudPickScreen(title: String, onClose: () -> Unit, onSend: (List<CloudItem>) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var everything by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<CloudItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var load by remember { mutableIntStateOf(0) }
    var view by remember { mutableStateOf<String?>(null) } // null = all files
    var query by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<List<CloudItem>>(emptyList()) }

    LaunchedEffect(load) {
        error = null
        runCatching {
            val (access, source) = CloudSession.open(context)
            everything = access.access == "all"
            if (load > 0) source.forget()
            source.everyFile()
        }.onSuccess { files = it.sortedByDescending { f -> f.createdMs } }
            .onFailure { error = it.message ?: "Couldn't open Cloud." }
    }

    val q = query.trim().lowercase()
    val shown = files?.filter { f ->
        (q.isEmpty() || f.name.lowercase().contains(q)) && when (view) {
            null -> true
            "others" -> f.kind == "audio" || f.kind == "other"
            else -> f.kind == view
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false, decorFitsSystemWindows = false),
    ) {
        BackHandler { if (picked.isNotEmpty()) picked = emptyList() else onClose() }
        Surface(Modifier.fillMaxSize(), color = cs.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close") }
                    Column(Modifier.weight(1f)) {
                        Text("Send from Cloud", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(
                            if (picked.isNotEmpty()) "${picked.size} picked · ${fmtSize(picked.sumOf { it.bytes })}"
                            else "To $title · " + if (everything) "everything in Cloud" else "your own folder",
                            fontSize = 12.5.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { files = null; load++ }) { Icon(Icons.Rounded.Refresh, "Refresh") }
                }
                // All, or one kind — like the Cloud page's views (folders aside: every file is here).
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    VIEWS.forEach { (id, label) ->
                        FilterChip(selected = view == id, onClick = { view = id }, label = { Text(if (id == null) "All" else label) })
                    }
                }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Search your Cloud") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        error != null && files == null -> EmptyState(Icons.Rounded.CloudOff, "Can't open Cloud", error,
                            action = "Try again", onAction = { load++ })
                        shown == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        shown.isEmpty() -> EmptyState(Icons.Rounded.Cloud, if (q.isNotEmpty()) "Nothing matches" else "Nothing here yet", null)
                        else -> LazyVerticalGrid(
                            columns = GridCells.Adaptive(104.dp),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(shown, key = { it.resourceType + "|" + it.publicId }) { f ->
                                val on = picked.any { it.publicId == f.publicId && it.resourceType == f.resourceType }
                                val toggle = {
                                    when {
                                        on -> picked = picked.filterNot { it.publicId == f.publicId && it.resourceType == f.resourceType }
                                        picked.size >= MOST -> Toast.makeText(context, "Up to $MOST files at a time", Toast.LENGTH_SHORT).show()
                                        else -> picked = picked + f
                                    }
                                }
                                FileTile(f, checked = on, onOpen = toggle, onMenu = toggle)
                            }
                        }
                    }
                }
                if (picked.isNotEmpty()) {
                    Button(
                        onClick = { onSend(picked) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 50.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, null)
                        Text(if (picked.size == 1) "  Send" else "  Send ${picked.size} files", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
