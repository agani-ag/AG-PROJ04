package com.agani.syncup.music

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import com.agani.syncup.stationfiles.FilesTab
import com.agani.syncup.stationfiles.FolderRef
import com.agani.syncup.stationfiles.FolderStackSaver
import com.agani.syncup.ui.theme.swipeTabs
import com.agani.syncup.stationfiles.StationFolderScreen
import com.agani.syncup.stationfiles.Stations
import com.agani.syncup.stationfiles.WifiTag
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.agani.syncup.ui.theme.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import com.agani.syncup.browser.ui.EmptyState
import com.agani.syncup.browser.ui.PillButton
import com.agani.syncup.data.RadioChannel
import com.agani.syncup.data.RadioChannelsResponse
import com.agani.syncup.party.Party
import com.agani.syncup.party.PartyRole
import com.agani.syncup.party.rememberPartyStarter
import com.agani.syncup.ui.theme.PillTabs
import com.agani.syncup.ui.theme.appCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Party's soft pink (the Party button, the "in a party" bar). */
private val PartyTint = ToolTint.PINK

/**
 * Music: every song on this phone, with shuffle / repeat — or, switched to Online (top right), SyncUp's own
 * songs ([OwnSongs]). Radio (SyncUp's live stations) is its own screen now — see [RadioScreen] — but both play
 * through the same player, so the mini player, the notification and the lock screen work the same whichever
 * screen started playback.
 */
@Composable
fun MusicScreen(onBack: () -> Unit, onOpenParty: () -> Unit = {}) {
    val player = LocalPlayer.current ?: return
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(MUSIC_PREFS, Context.MODE_PRIVATE) }
    // Local | Online, remembered (user, 5 Dec 2026: a button at the top right switches to the online songs).
    var online by rememberSaveable { mutableStateOf(prefs.getBoolean(PREF_ONLINE, false)) }
    var nowPlaying by rememberSaveable { mutableStateOf(false) }
    // Music → Party: start a Radio → Party with these songs, then go to the host screen.
    val startParty = rememberPartyStarter(onStarted = {
        nowPlaying = false
        onOpenParty()
    })

    // The volume keys go on past full volume into the boost here, shown on a bar at the right.
    MusicVolumeKeys()
    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        ToolTopBar("Music", onBack) {
            PillTabs(
                listOf("Local", "Online"), if (online) 1 else 0,
                onSelect = { i ->
                    online = i == 1
                    prefs.edit().putBoolean(PREF_ONLINE, online).apply()
                },
                modifier = Modifier.padding(end = 8.dp).width(176.dp),
            )
        }
        Box(Modifier.weight(1f)) {
            SongsTab(player, online, onOpenPlayer = { nowPlaying = true }, onOpenParty = onOpenParty)
            if (!nowPlaying) MusicVolumeBar(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp))
        }
        AnimatedVisibility(
            visible = player.item != null,
            enter = slideInVertically(tween(220)) { it } + fadeIn(tween(220)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(180)),
        ) {
            MiniPlayer(onOpen = { nowPlaying = true }, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp))
        }
    }

    if (nowPlaying && player.item != null) {
        NowPlayingSheet(
            player, onDismiss = { nowPlaying = false },
            // A party carries on with the phone's songs: an online song can't go to one.
            onPlayAtParty = if (Party.active || player.isOwnSong) null else ({ startParty(player.currentAndNext(), player.position) }),
        )
    }
}

/** Music's Local | Online choice. */
private const val PREF_ONLINE = "songs_online"

/**
 * Another screen's bottom (Cloud → My files): the mini player while something plays, opening Now playing — a song
 * started there plays in the Music player, like Shared's station files.
 */
@Composable
internal fun MiniPlayerDock() {
    val player = LocalPlayer.current ?: return
    var nowPlaying by rememberSaveable { mutableStateOf(false) }
    AnimatedVisibility(
        visible = player.item != null,
        enter = slideInVertically(tween(220)) { it } + fadeIn(tween(220)),
        exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(180)),
    ) {
        MiniPlayer(onOpen = { nowPlaying = true }, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp))
    }
    if (nowPlaying && player.item != null) NowPlayingSheet(player, onDismiss = { nowPlaying = false })
}

/**
 * Radio, for everyone, signed in or not: **Party** (play songs in sync on phones nearby) and **Live
 * stations** (SyncUp's AudioSync broadcasts, while the admin has them on; the tab is hidden when the
 * admin has them off).
 */
@Composable
fun RadioScreen(
    liveStations: Boolean,
    partyTab: Boolean,
    onTab: (party: Boolean) -> Unit,
    loadStations: suspend () -> Result<RadioChannelsResponse>,
    onBack: () -> Unit,
) {
    val player = LocalPlayer.current ?: return
    val cs = MaterialTheme.colorScheme
    var nowPlaying by rememberSaveable { mutableStateOf(false) }
    // Files (stations' shared folders) moved to Tools → Cloud → Shared (user, 26 Nov 2026): see StationFilesPane.
    val tab = if (!liveStations || partyTab) 0 else 1
    val mini: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = player.item != null,
            enter = slideInVertically(tween(220)) { it } + fadeIn(tween(220)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(180)),
        ) {
            MiniPlayer(onOpen = { nowPlaying = true }, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp))
        }
    }

    // Stations play in the Music player: the volume keys go on into its boost (not on Party).
    if (tab != 0) MusicVolumeKeys()
    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        ToolTopBar("Radio", onBack)
        if (liveStations) {
            PillTabs(
                listOf("Party", "Live stations"),
                selected = tab,
                onSelect = { onTab(it == 0) },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp),
            )
        }
        Box(Modifier.weight(1f).then(if (liveStations) Modifier.swipeTabs(2, tab) { onTab(it == 0) } else Modifier)) {
            when (tab) {
                0 -> com.agani.syncup.party.PartyTab()
                else -> Column {
                    NoteBox(
                        Icons.Rounded.Info,
                        "Private broadcasts via this organization's own AudioSync only — not public radio stations.",
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    )
                    RadioTab(player, loadStations, onOpenPlayer = { nowPlaying = true })
                }
            }
            if (tab != 0 && !nowPlaying) MusicVolumeBar(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp))
        }
        mini()
    }

    if (nowPlaying && player.item != null) NowPlayingSheet(player, onDismiss = { nowPlaying = false })
}

/**
 * Stations' shared folders (AudioSync), in Tools → Cloud → Shared since 26 Nov 2026 (they were Radio's Files tab).
 * Files play in the Music player. [header]: Cloud's own top bar and tabs, above the list of stations' folders; a
 * folder opens full screen with its own bar.
 */
@Composable
fun StationFilesPane(
    header: @Composable () -> Unit,
    contentModifier: Modifier = Modifier,
    /** Inside a station's folder, in its top bar (Cloud's copies & uploads bell). */
    folderTop: @Composable () -> Unit = {},
    /** Copy station files to Cloud (when the account has Cloud): see [StationFolderScreen]. */
    toCloud: ((com.agani.syncup.stationfiles.FolderRef, List<Pair<String, com.agani.syncup.stationfiles.StationFile>>) -> Unit)? = null,
) {
    val player = LocalPlayer.current ?: return
    val cs = MaterialTheme.colorScheme
    var nowPlaying by rememberSaveable { mutableStateOf(false) }
    var folders by rememberSaveable(stateSaver = FolderStackSaver) { mutableStateOf(emptyList<FolderRef>()) }
    val mini: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = player.item != null,
            enter = slideInVertically(tween(220)) { it } + fadeIn(tween(220)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(180)),
        ) {
            MiniPlayer(onOpen = { nowPlaying = true }, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp))
        }
    }
    MusicVolumeKeys()
    if (folders.isNotEmpty()) {
        BackHandler { folders = folders.dropLast(1) }
        Box(Modifier.fillMaxSize()) {
            StationFolderScreen(
                folders.last(), onBack = { folders = folders.dropLast(1) }, onOpen = { folders = folders + it }, bottom = mini,
                top = folderTop, toCloud = toCloud,
            )
            if (!nowPlaying) MusicVolumeBar(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp))
        }
    } else {
        Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
            header()
            Box(Modifier.weight(1f).then(contentModifier)) {
                FilesTab(onOpen = { folders = listOf(it) })
                if (!nowPlaying) MusicVolumeBar(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp))
            }
            mini()
        }
    }
    if (nowPlaying && player.item != null) NowPlayingSheet(player, onDismiss = { nowPlaying = false })
}

// ============================================================================ songs
@Composable
private fun SongsTab(player: PlayerHandle, online: Boolean, onOpenPlayer: () -> Unit, onOpenParty: () -> Unit) {
    if (online) {
        OnlineSongs(player, onOpenPlayer, onOpenParty)
        return
    }
    val context = LocalContext.current
    var granted by remember { mutableStateOf(LocalSongs.canRead(context)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        asked = true
    }
    var songs by remember { mutableStateOf<List<Song>?>(null) } // null while loading

    // Re-read on every return to the app: picks up songs added meanwhile, and access given in Settings.
    var reload by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = LocalSongs.canRead(context)
                reload++
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(granted, reload) {
        if (granted) songs = withContext(Dispatchers.IO) { runCatching { LocalSongs.load(context) }.getOrDefault(emptyList()) }
    }

    if (!granted) {
        // Denied for good ("don't ask again"): the system won't show the prompt, so send them to Settings.
        val blocked = asked && context.findActivity()?.let { !ActivityCompat.shouldShowRequestPermissionRationale(it, LocalSongs.permission) } == true
        EmptyState(
            Icons.Rounded.LibraryMusic,
            "Play the songs on this phone",
            if (blocked) "Music access is off for SyncUp. Turn it on in Settings → Permissions."
            else "Allow access to your music. Your songs stay on this phone — nothing is uploaded.",
            action = if (blocked) "Open settings" else "Allow access",
            actionIcon = if (blocked) Icons.Rounded.Settings else null,
            onAction = { if (blocked) openAppSettings(context) else ask.launch(LocalSongs.permission) },
        )
        return
    }

    val all = songs
    when {
        all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        all.isEmpty() -> EmptyState(Icons.Rounded.MusicOff, "No songs on this phone", "Songs you download or copy to this phone show up here")
        else -> SongList(player, all, online = false, onOpenPlayer = onOpenPlayer, onOpenParty = onOpenParty)
    }
}

/**
 * Music → Online: SyncUp's own songs ([OwnSongs]), streamed, for everyone. Looked at again on every return to the
 * app and when the connection comes or goes; with no connection only the songs kept whole on the phone show (they
 * play offline).
 */
@Composable
private fun OnlineSongs(player: PlayerHandle, onOpenPlayer: () -> Unit, onOpenParty: () -> Unit) {
    val context = LocalContext.current
    var songs by remember { mutableStateOf<List<Song>?>(null) } // null while the first load runs
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) reload++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // The connection going or coming back while the tab is open: the list is looked at again.
    val connected by com.agani.syncup.ui.rememberIsOnline()
    LaunchedEffect(reload, connected) {
        OwnSongs.load(context)
            .onSuccess {
                songs = it
                failed = false
            }
            .onFailure {
                // No connection (or SyncUp can't be reached): only the songs kept whole on this phone, the ones
                // that play now (user, 5 Dec 2026: "so users don't get stuck on songs that aren't available").
                failed = true
                songs = withContext(Dispatchers.IO) { runCatching { OwnSongs.keptWhole(context, OwnSongs.lastList(context)) }.getOrDefault(emptyList()) }
            }
    }
    val all = songs
    when {
        all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        all.isEmpty() && failed -> EmptyState(
            Icons.Rounded.CloudOff, "No internet",
            "Songs you've listened to all the way stay on this phone and show here offline. Connect to hear the rest.",
            action = "Try again", onAction = { reload++ },
        )
        all.isEmpty() -> EmptyState(Icons.Rounded.LibraryMusic, "No songs yet", "New songs show up here")
        else -> SongList(player, all, online = true, offline = failed, onRetry = { reload++ }, onOpenPlayer = onOpenPlayer, onOpenParty = onOpenParty)
    }
}

/** The songs, with search, Play / Shuffle, Sort and (the phone's songs) Folders. [offline]: online songs from the last list. */
@Composable
private fun SongList(
    player: PlayerHandle,
    all: List<Song>,
    online: Boolean,
    offline: Boolean = false,
    onRetry: () -> Unit = {},
    onOpenPlayer: () -> Unit,
    onOpenParty: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    // Folders: the songs by the folder they're in; [openFolder] is the one open (its path).
    var byFolder by rememberSaveable { mutableStateOf(false) }
    var openFolder by rememberSaveable { mutableStateOf<String?>(null) }
    // Online: the admin's two sets. Opens on Released; the Demos button (where Local has Folders) shows the demos.
    // With only one set there's no button, and that set shows.
    var demos by rememberSaveable { mutableStateOf(false) }
    val hasDemos = online && all.any { it.demo }
    val hasReleased = online && all.any { !it.demo }
    val setSwitch = hasDemos && hasReleased
    val showDemos = online && (if (setSwitch) demos else hasDemos)
    // Online songs open newest first, the order they're added in.
    var sort by rememberSortOrder(if (online) "music_online" else "music", SongSort.values(), if (online) SongSort.NEWEST else SongSort.NAME_AZ)
    val q = query.trim()
    val list = remember(all, q, sort, online, showDemos) {
        val inSet = if (online) all.filter { it.demo == showDemos } else all
        sort.sort(
            if (q.isEmpty()) inSet
            else inSet.filter { it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) },
        )
    }
    val folder = openFolder.takeIf { byFolder }
    val shown = remember(list, folder) { if (folder == null) list else list.filter { it.folder == folder } }
    val folders = remember(list, sort) { sort.folders(list.groupBy { it.folder }.toList(), ::folderName) }
    val showFolders = byFolder && folder == null
    if (folder != null) BackHandler { openFolder = null }
    // While this phone hosts a party, Music adds to it instead of playing on its own (the phone's songs only:
    // guests get the host's files, and an online song isn't one).
    val hosting = !online && Party.role == PartyRole.HOST
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) {
        if (Party.active) {
            item(key = "party") {
                // In a party: a soft pink bar back to it.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(PartyTint.tile)
                        .clickable(onClick = onOpenParty).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                ) {
                    Icon(Icons.Rounded.Groups, null, tint = PartyTint.icon, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        (if (Party.role == PartyRole.HOST) "You're hosting " else "You're in ") + Party.roomName + " · ${Party.people.size} ${if (Party.people.size == 1) "person" else "people"}",
                        color = cs.onSurface, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    Text(
                        "Open", color = PartyTint.onSolid, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(PartyTint.icon).padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }
        item(key = "search") {
            val pill = RoundedCornerShape(50)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp).appCard(pill)
                    .then(if (query.isNotEmpty()) Modifier.border(2.dp, cs.primary, pill) else Modifier)
                    .padding(start = 16.dp, end = 4.dp),
            ) {
                Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 15.sp, color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text("Search songs, artists, albums", color = cs.onSurfaceVariant, fontSize = 15.sp)
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                if (query.isNotEmpty()) PillButton(Icons.Rounded.Close, "Clear", size = 40.dp) { query = "" }
            }
        }
        if (offline) {
            item(key = "offline") {
                // No connection: only the songs kept whole on the phone (they play offline); the rest come back online.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 6.dp, top = 10.dp)) {
                    Icon(Icons.Rounded.CloudOff, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Offline · the songs on this phone", fontSize = 13.sp, color = cs.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRetry) { Text("Try again") }
                }
            }
        }
        val playAll = list.isNotEmpty() && (hosting || !Party.active)
        // The set switch stays when nothing can be played from the row (a search that finds none, a party), so the
        // other set is always one tap away.
        if (playAll || setSwitch) {
            item(key = "actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    val small = PaddingValues(horizontal = 10.dp)
                    if (!playAll) {
                        Spacer(Modifier.weight(2f))
                    } else if (hosting) {
                        Button(
                            onClick = { Party.addSongs(shown.filterNot { Party.isQueued(it.uri) }) },
                            colors = ButtonDefaults.buttonColors(containerColor = PartyTint.tile, contentColor = PartyTint.icon),
                            contentPadding = small, modifier = Modifier.weight(2f).height(40.dp),
                        ) { ButtonLabel(Icons.Rounded.Add, "Add all to party") }
                    } else {
                        Button(onClick = { player.playSongs(shown, 0) }, contentPadding = small, modifier = Modifier.weight(1f).height(40.dp)) {
                            ButtonLabel(Icons.Rounded.PlayArrow, "Play")
                        }
                        FilledTonalButton(onClick = { player.playSongs(shown, 0, shuffled = true) }, contentPadding = small, modifier = Modifier.weight(1f).height(40.dp)) {
                            ButtonLabel(Icons.Rounded.Shuffle, "Shuffle")
                        }
                    }
                    // Songs by folder (on: tinted). Online songs aren't in folders.
                    if (!online) FilledTonalButton(
                        onClick = {
                            byFolder = !byFolder
                            openFolder = null
                        },
                        colors = if (byFolder) ButtonDefaults.filledTonalButtonColors(containerColor = cs.primaryContainer, contentColor = cs.primary)
                        else ButtonDefaults.filledTonalButtonColors(),
                        contentPadding = small, modifier = Modifier.weight(1f).height(40.dp),
                    ) { ButtonLabel(Icons.Rounded.Folder, "Folders") }
                    // Online: Released ⇄ Demos (on: tinted, like Folders).
                    if (setSwitch) FilledTonalButton(
                        onClick = { demos = !demos },
                        colors = if (demos) ButtonDefaults.filledTonalButtonColors(containerColor = cs.primaryContainer, contentColor = cs.primary)
                        else ButtonDefaults.filledTonalButtonColors(),
                        contentPadding = small, modifier = Modifier.weight(1f).height(40.dp),
                    ) { ButtonLabel(Icons.Rounded.Mic, "Demos") }
                }
            }
        }
        item(key = "count") {
            // Sort sits by the count (nothing to sort when the search matches nothing).
            val sortButton: @Composable () -> Unit = {
                if (list.isNotEmpty()) SortButton(SongSort.values().toList(), sort) { sort = it }
            }
            when {
                folder != null -> FolderHead(folder, shown.size, onBack = { openFolder = null }, trailing = sortButton)
                showFolders -> SectionHead("${folders.size} folder${if (folders.size == 1) "" else "s"}") { sortButton() }
                showDemos -> SectionHead("${list.size} demo${if (list.size == 1) "" else "s"}") { sortButton() }
                else -> SectionHead("${list.size} song${if (list.size == 1) "" else "s"}") { sortButton() }
            }
        }
        if (list.isEmpty()) {
            item(key = "none") {
                Text(
                    "No songs match “$q”", fontSize = 14.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                )
            }
        }
        if (showFolders) {
            itemsIndexed(folders, key = { _, f -> "folder:${f.first}" }) { index, (path, inIt) ->
                FolderRow(path, inIt.size, Modifier.cardSlice(first = index == 0, last = index == folders.lastIndex)) { openFolder = path }
            }
        } else {
            itemsIndexed(shown, key = { _, s -> s.mediaId }) { index, song ->
                val slice = Modifier.cardSlice(first = index == 0, last = index == shown.lastIndex)
                if (hosting) {
                    val queued = Party.isQueued(song.uri)
                    SongRow(song, slice, current = false, playing = false, partyAdded = queued) { if (!queued) Party.addSongs(listOf(song)) }
                } else {
                    val current = song.mediaId == player.item?.mediaId
                    SongRow(song, slice, current, playing = current && player.isPlaying) {
                        if (current) onOpenPlayer() else player.playSongs(shown, index)
                    }
                }
            }
        }
    }
}

/** A folder's name from its path ("Music/Tamil" → "Tamil"). */
private fun folderName(path: String) = path.substringAfterLast('/').ifBlank { "Other songs" }

/** A folder of songs: one slice of the list's card. */
@Composable
private fun FolderRow(path: String, count: Int, slice: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = slice.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 66.dp).padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Folder, null, tint = cs.primary)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(folderName(path), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "$count song${if (count == 1) "" else "s"}" + if (path.isNotBlank() && path != folderName(path)) " · $path" else "",
                fontSize = 12.5.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
    }
}

/** Above an open folder's songs: back to the folders, its name and how many. */
@Composable
private fun FolderHead(path: String, count: Int, onBack: () -> Unit, trailing: @Composable () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    // end = 4 dp: the Sort button lines up with the one by the list's count (SectionHead).
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(end = 4.dp, top = 10.dp, bottom = 6.dp)) {
        IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "All folders") }
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(folderName(path), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$count song${if (count == 1) "" else "s"}", fontSize = 12.5.sp, color = cs.onSurfaceVariant)
        }
        trailing()
    }
}

/** A pill button's icon + label, sized for the three-across row. */
@Composable
private fun ButtonLabel(icon: ImageVector, text: String) {
    Icon(icon, null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(text, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** A song: one slice of the list's card ([slice]); the playing one on soft blue. */
@Composable
private fun SongRow(song: Song, slice: Modifier, current: Boolean, playing: Boolean, partyAdded: Boolean? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = slice
            .fillMaxWidth()
            .then(if (current) Modifier.background(cs.primaryContainer) else Modifier)
            .clickable(onClick = onClick)
            .heightIn(min = 66.dp)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        ArtworkTile(song.artUri, radio = false, modifier = Modifier.size(48.dp), radius = 14.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
                color = if (current) cs.primary else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${song.artist} · ${formatTime(song.durationMs)}", fontSize = 12.5.sp, lineHeight = 17.sp,
                color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (current) {
            Spacer(Modifier.width(8.dp))
            if (playing) EqBars() else Icon(Icons.Rounded.Pause, "Paused", tint = cs.primary, modifier = Modifier.size(18.dp))
        }
        // Hosting a party: + adds the song to it; ✓ = already in the party.
        if (partyAdded != null) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(if (partyAdded) PartyTint.icon else PartyTint.tile),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (partyAdded) Icons.Rounded.CheckCircle else Icons.Rounded.Add, if (partyAdded) "In the party" else "Add to party",
                    tint = if (partyAdded) PartyTint.onSolid else PartyTint.icon, modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

// ============================================================================ radio
@Composable
private fun RadioTab(player: PlayerHandle, loadStations: suspend () -> Result<RadioChannelsResponse>, onOpenPlayer: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var stations by remember { mutableStateOf<List<RadioChannel>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var listError by remember { mutableStateOf<String?>(null) }
    val owner = LocalLifecycleOwner.current
    // Stations come and go (a broadcaster goes on / off air), so the list refreshes while it's on screen,
    // and sooner when the live socket of the station being played says it stopped.
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                loadStations().fold(
                    onSuccess = {
                        Stations.accept(it) // so a station played from here can use its own Wi-Fi
                        stations = it.channels
                        listError = null
                    },
                    onFailure = { listError = it.message ?: "Couldn't load stations." },
                )
                loading = false
                withTimeoutOrNull(15_000) {
                    RadioLive.changed.receive()
                    delay(2_000) // the station's goodbye reaches the server a moment after its socket says so
                }
            }
        }
    }
    // The station being played shows what its live socket says; the others, what the list says.
    val liveNow = RadioLive.now
    val shown = stations.map { s -> if (liveNow != null && player.isOn(s)) s.copy(nowPlaying = liveNow.title, listeners = liveNow.listeners) else s }

    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        stations.isEmpty() -> EmptyState(
            Icons.Rounded.Radio,
            if (listError != null) "Couldn't load stations" else "No stations on air",
            listError?.let { "Check your connection. Trying again shortly." } ?: "Live stations show up here when they go on air",
        )
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            item(key = "head") { SectionHead("Live stations", count = stations.size.toString()) }
            if (player.isRadio && player.error != null) {
                item(key = "error") {
                    Text(
                        player.error.orEmpty(), fontSize = 13.sp, color = cs.error,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                    )
                }
            }
            itemsIndexed(shown, key = { _, s -> s.id }) { index, station ->
                val active = player.isOn(station)
                StationRow(station, Modifier.cardSlice(first = index == 0, last = index == shown.lastIndex), active, playing = active && player.isPlaying, onWifi = active && station.streamUrl == Stations.directRadio) {
                    if (active) onOpenPlayer() else player.playRadio(shown, index)
                }
            }
        }
    }
}

/** Stations' letter tiles, each in a soft colour picked from its name. */
private val STATION_TINTS = listOf(ToolTint.ORANGE, ToolTint.ROSE, ToolTint.VIOLET, ToolTint.CYAN, ToolTint.GREEN, ToolTint.BLUE, ToolTint.AMBER)

@Composable
private fun StationRow(station: RadioChannel, slice: Modifier, active: Boolean, playing: Boolean, onWifi: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val tint = STATION_TINTS[(station.name.hashCode() and 0x7fffffff) % STATION_TINTS.size]
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = slice
            .fillMaxWidth()
            .then(if (active) Modifier.background(cs.primaryContainer) else Modifier)
            .clickable(onClick = onClick)
            .heightIn(min = 66.dp)
            .padding(start = 14.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(tint.tile), contentAlignment = Alignment.Center) {
            Text(
                station.name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase(),
                fontSize = 14.sp, fontWeight = FontWeight.Bold, color = tint.icon,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                station.name, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
                color = if (active) cs.primary else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append(station.nowPlaying.ifBlank { "Live radio" })
                    if (station.listeners > 0) append(" · ${station.listeners} listening")
                },
                fontSize = 12.5.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (onWifi) {
            WifiTag()
            Spacer(Modifier.width(8.dp))
        }
        if (playing) EqBars() else Icon(if (active) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (active) "Paused" else "Play", tint = cs.primary)
    }
}

/** How the station's song and listeners reach the phone: WS (its live socket) or HTTP (the regular list check). */
@Composable
private fun RadioLinkTag(ws: Boolean) {
    val cs = MaterialTheme.colorScheme
    Text(
        if (ws) "WS" else "HTTP", fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold,
        color = if (ws) ToolTint.GREEN.icon else cs.onSurfaceVariant,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (ws) ToolTint.GREEN.tile else cs.surfaceContainer)
            .semantics { contentDescription = if (ws) "Live updates: WebSocket" else "Updates: HTTP" }
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

// ============================================================================ now playing
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingSheet(player: PlayerHandle, onDismiss: () -> Unit, onPlayAtParty: (() -> Unit)? = null) {
    // The full Lyrics page, over Now playing (Back comes back here).
    var lyricsOpen by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        MusicVolumeKeys()
        Box {
            NowPlaying(player, onPlayAtParty, onLyrics = { lyricsOpen = true })
            MusicVolumeBar(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp))
        }
        if (lyricsOpen && player.item != null && !player.isRadio) MusicLyricsPage(player, onClose = { lyricsOpen = false })
    }
}

/** Music's Lyrics page: the playing song's lyrics (from its file — [NowLyrics]), with the player's controls. */
@Composable
private fun MusicLyricsPage(player: PlayerHandle, onClose: () -> Unit) {
    val id = player.item?.mediaId
    LyricsPage(
        title = player.title, subtitle = player.subtitle,
        lyrics = NowLyrics.of(id), known = NowLyrics.knownFor(id),
        look = rememberLyricsLook(player.artUri),
        position = { player.position }, playing = player.isPlaying,
        onSeek = { player.seekTo(it) },
        onClose = onClose, musicKeys = true,
    ) {
        Column {
            SeekBar(player)
            PlayControls(player)
        }
    }
}

@Composable
private fun NowPlaying(player: PlayerHandle, onPlayAtParty: (() -> Unit)? = null, onLyrics: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    val radio = player.isRadio
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
    ) {
        // The square: the cover, swipe for the waves, and once more for the lyrics when the song's file has them —
        // their top-right button opening them full screen (user, 5 Dec 2026). Waves.kt.
        val songLyrics = if (radio) null else NowLyrics.of(player.item?.mediaId)
        CoverPager(
            player, Modifier.fillMaxWidth(.78f),
            lyrics = songLyrics?.let { lyrics ->
                @Composable {
                    LyricsSquare(
                        lyrics, rememberLyricsLook(player.artUri), position = { player.position }, playing = player.isPlaying,
                        onSeek = { player.seekTo(it) }, onFull = onLyrics, modifier = Modifier.fillMaxSize(),
                    )
                }
            },
        ) {
            if (radio) LiveBadge()
        }
        Spacer(Modifier.height(14.dp))
        Text(
            player.title.ifBlank { if (radio) "Radio" else "Music" }, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium,
            color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            player.subtitle, fontSize = 14.sp, lineHeight = 20.sp, color = cs.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        NowPlayingRest(player, onPlayAtParty)
    }
}

/** A station's LIVE badge, top left on Now playing's square. */
@Composable
private fun BoxScope.LiveBadge() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(14.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFDC2626))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White))
        Spacer(Modifier.width(6.dp))
        Text("LIVE", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp, color = Color.White)
    }
}

/** Under the title: the Wi-Fi tag, the seek bar (a station: Live), the controls, Play at a party. */
@Composable
private fun NowPlayingRest(player: PlayerHandle, onPlayAtParty: (() -> Unit)?) {
    val cs = MaterialTheme.colorScheme
    val radio = player.isRadio
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        // A song from a station's files that's coming straight from its PC.
        val fileKey = player.item?.mediaId?.takeIf { it.startsWith(FILE_ID) }?.let { id -> Stations.onSameWifi.firstOrNull { id.startsWith(FILE_ID + it) } }
        if (fileKey != null) {
            Spacer(Modifier.height(6.dp))
            WifiTag()
        }
        Spacer(Modifier.height(14.dp))
        if (radio) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(64.dp)) {
                Icon(Icons.Rounded.GraphicEq, null, tint = cs.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (player.buffering) "Connecting…" else "Live — no rewinding", fontSize = 13.sp, color = cs.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                RadioLinkTag(ws = player.liveSocketOn)
                if (player.item?.mediaMetadata?.extras?.getString(EXTRA_STREAM_URL).let { it != null && it == Stations.directRadio }) {
                    Spacer(Modifier.width(6.dp))
                    WifiTag()
                }
            }
        } else {
            SeekBar(player)
        }
        Spacer(Modifier.height(6.dp))
        PlayControls(player)
        player.error?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, fontSize = 13.sp, color = cs.error, textAlign = TextAlign.Center)
        }
        if (!radio && onPlayAtParty != null) {
            // Carry on as a party: this song from where it is, the rest of the list next.
            var at by remember { mutableLongStateOf(player.position) }
            LaunchedEffect(player.item, player.isPlaying, player.seeks) {
                while (true) {
                    at = player.position
                    if (!player.isPlaying) break
                    delay(1_000)
                }
            }
            // In the song's own colours, from its cover.
            val colors = rememberCoverColors(player.artUri, player.isRadio)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 18.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(colors.tile).clickable(onClick = onPlayAtParty).padding(14.dp),
            ) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(colors.solid), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Groups, null, tint = colors.onSolid)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Play at a party", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
                    Text("Everyone nearby hears this, from ${formatTime(at)}", fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

/** Shuffle · previous · play / pause · next · repeat (a station: previous · play · next). Now playing and Lyrics. */
@Composable
private fun PlayControls(player: PlayerHandle) {
    val cs = MaterialTheme.colorScheme
    val radio = player.isRadio
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (radio) Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally) else Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (!radio) {
            ModeButton(Icons.Rounded.Shuffle, if (player.shuffle) "Shuffle on" else "Shuffle off", player.shuffle) { player.updateShuffle(!player.shuffle) }
        }
        IconButton(onClick = { player.previous() }, enabled = !radio || player.hasPrevious, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipPrevious, if (radio) "Previous station" else "Previous song", modifier = Modifier.size(36.dp))
        }
        Box(
            Modifier.size(74.dp).clip(RoundedCornerShape(26.dp)).background(cs.primary).clickable { player.toggle() },
            contentAlignment = Alignment.Center,
        ) {
            if (player.buffering) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp, color = cs.onPrimary)
            } else {
                Icon(
                    if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (player.isPlaying) "Pause" else "Play",
                    tint = cs.onPrimary, modifier = Modifier.size(36.dp),
                )
            }
        }
        IconButton(onClick = { player.next() }, enabled = player.hasNext, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipNext, if (radio) "Next station" else "Next song", modifier = Modifier.size(36.dp))
        }
        if (!radio) {
            val repeat = player.repeat
            ModeButton(
                if (repeat == androidx.media3.common.Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                when (repeat) {
                    androidx.media3.common.Player.REPEAT_MODE_ALL -> "Repeat all"
                    androidx.media3.common.Player.REPEAT_MODE_ONE -> "Repeat this song"
                    else -> "Repeat off"
                },
                repeat != androidx.media3.common.Player.REPEAT_MODE_OFF,
            ) { player.cycleRepeat() }
        }
    }
}

/** Shuffle / repeat: tinted with a dot underneath while on. */
@Composable
private fun ModeButton(icon: ImageVector, description: String, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, description, tint = if (on) cs.primary else cs.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Box(Modifier.size(5.dp).clip(CircleShape).background(if (on) cs.primary else Color.Transparent))
        }
    }
}

@Composable
private fun SeekBar(player: PlayerHandle) {
    val cs = MaterialTheme.colorScheme
    val duration = player.durationMs
    var position by remember { mutableLongStateOf(player.position) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(player.item, player.isPlaying, player.seeks) {
        while (true) {
            if (dragging == null) position = player.position
            if (!player.isPlaying) break
            delay(500)
        }
    }
    val fraction = dragging ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxWidth().height(64.dp), verticalArrangement = Arrangement.Center) {
        Slider(
            value = fraction,
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let {
                    position = (it * duration).toLong()
                    player.seekTo(position)
                }
                dragging = null
            },
            enabled = duration > 0,
            colors = SliderDefaults.colors(inactiveTrackColor = cs.outlineVariant),
            modifier = Modifier.height(32.dp),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(formatTime((fraction * duration).toLong()), fontSize = 12.sp, color = cs.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(formatTime(duration), fontSize = 12.sp, color = cs.onSurfaceVariant)
        }
    }
}

private fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
