package com.agani.syncup.browser

import com.agani.syncup.pesu.toItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.MoreHoriz

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import com.agani.syncup.ui.theme.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.agani.syncup.browser.ui.ProgressLine
import com.agani.syncup.browser.ui.SectionTheme
import com.agani.syncup.browser.ui.sectionScheme
import com.agani.syncup.browser.ui.setBarIcons
import com.agani.syncup.data.AnnouncementDto
import com.agani.syncup.data.LoginMode
import com.agani.syncup.sync.BrowserSync
import com.agani.syncup.data.UrlItem
import com.agani.syncup.data.User
import com.agani.syncup.ui.theme.isLight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** SyncUp account data the browser shows (all empty/null when nobody is logged in). */
data class BrowserAccount(
    val user: User? = null,
    val links: List<UrlItem> = emptyList(),
    val announcement: AnnouncementDto? = null,
    val refreshing: Boolean = false,
    val loginLoading: Boolean = false,
    val loginError: String? = null,
    val supportEmail: String = "",
    val supportPhone: String = "",
    val signupEnabled: Boolean = false,
    val privacyUrl: String = "",
    val partnersWaiting: Int = 0,
    val hasPartners: Boolean = false,
    // Chat with admin (switched on by the admin) and its unread replies — on the avatar's sheet.
    val chatEnabled: Boolean = false,
    val chatUnread: Int = 0,
)

enum class LibraryPage { HISTORY, BOOKMARKS, DOWNLOADS }

/** What the browser asks the rest of the app to do. */
class BrowserActions(
    val onSignIn: () -> Unit,
    val onDismissSignIn: () -> Unit,
    val onLogin: (mode: LoginMode, login: String, password: String) -> Unit,
    val onSignup: (name: String, email: String, phone: String, password: String, dob: String?) -> Unit,
    val onClearAuthError: () -> Unit,
    val onSignOut: () -> Unit,
    val onOpenPartners: () -> Unit,
    val onOpenChat: () -> Unit,
    val onOpenNotifications: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onOpenMusic: () -> Unit,
    val onOpenLibrary: (LibraryPage) -> Unit,
    val onRefreshLinks: () -> Unit,
    /**
     * The main page (the ⋮ menu's Home button, Back from a website's first page, a new tab) and the account
     * sheet; [backToHome]: Back from the first page goes to the main page.
     */
    val onHome: () -> Unit = {},
    val onOpenYou: () -> Unit = {},
    val backToHome: Boolean = false,
    /** Settings → Privacy & security → Site settings (from "About this site"). */
    val onOpenSiteSettings: () -> Unit = {},
    /**
     * The user's one link is what SyncUp opens to (HomePrefs.opensLink): on its page the bar names it and
     * has a house button for SyncUp Home, and Back from its first page leaves the app, like Home's Back.
     */
    val linkIsStart: Boolean = false,
)

// ============================================================================ screen
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    tabs: TabManager,
    web: WebPlatform,
    db: BrowserDb,
    account: BrowserAccount,
    actions: BrowserActions,
    signInVisible: Boolean,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val section = tabs.section
    val tab = tabs.activeTab(section)
    LaunchedEffect(section, tab == null) { if (tab == null) tabs.ensureTab(section) }

    var editing by remember { mutableStateOf(false) }
    var editValue by remember { mutableStateOf(TextFieldValue("")) }
    // The main page's Tabs chip opens the browser on its tab switcher; closing it without picking a tab
    // goes back to the main page.
    var showTabs by remember { mutableStateOf(tabs.openSwitcher) }
    var switcherFromMain by remember { mutableStateOf(tabs.openSwitcher) }
    // The section the tab switcher is showing (it can look at another section than the one in use).
    var switcherSection by remember { mutableStateOf(if (tabs.openSwitcher) Section.NORMAL else tabs.section) }
    LaunchedEffect(tabs.openSwitcher) {
        if (!tabs.openSwitcher) return@LaunchedEffect
        tabs.openSwitcher = false
        tabs.captureActive()
        if (!showTabs) {
            switcherSection = Section.NORMAL
            showTabs = true
            switcherFromMain = true
        }
    }
    var showSiteInfo by remember { mutableStateOf(false) }
    // ⋮ → Send to my other device: this page's link and title, while the device list shows.
    var sendPage by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showSections by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showWorkInfo by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    var showDetected by remember { mutableStateOf(false) }
    // Send to Talk (11 Dec 2026): what's going, a GIF waiting for its version, and its versions (null = looking).
    var sendItems by remember { mutableStateOf<List<com.agani.syncup.pesu.SendItem>?>(null) }
    // Share (⋮ and a link's long-press): Talk's send sheet, Instagram-style — chats first, then Copy link / Other apps.
    var shareLink by remember { mutableStateOf<Pair<String, String>?>(null) }
    var gifChoosing by remember { mutableStateOf<DetectedFile?>(null) }
    // The tab group whose page list is open (from the group strip), or null.
    var groupSheet by remember { mutableStateOf<Long?>(null) }
    var previousSection by remember { mutableStateOf(Section.NORMAL) }
    val snackbar = remember { SnackbarHostState() }
    // Sign-in / sign-up typing survives the sheet being closed by accident; cleared once signed in.
    val authForm = remember { AuthFormState() }
    LaunchedEffect(account.user?.id) { if (account.user != null) authForm.clear() }

    val signedIn = account.user != null
    // SyncUp exists when there are links — the user's own and partners', or the admin's links for
    // everyone (all a signed-out phone has) — or SyncUp tabs are still open.
    val hasWork = account.links.isNotEmpty() || tabs.tabsIn(Section.WORK).any { !it.isHome }
    LaunchedEffect(account.links) { KnownLinks.byId = account.links.associateBy { it.id } }

    LaunchedEffect(hasWork, section) {
        if (section == Section.WORK && !hasWork) tabs.switchTo(Section.NORMAL)
    }

    // Incognito: block screenshots / recents previews while it's on screen.
    DisposableEffect(section == Section.INCOGNITO) {
        val secure = section == Section.INCOGNITO
        if (secure) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (secure) activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    fun switchSection(s: Section) {
        if (s != tabs.section) previousSection = tabs.section
        tabs.switchTo(s)
    }

    // Exactly one SyncUp link (signed out: one link for everyone) → straight to it wherever SyncUp is
    // opened (TabManager.directLink).
    val singleLink = account.links.singleOrNull()
    val direct = singleLink?.let { TabManager.DirectLink(it.title, it.url, it.id) }
    LaunchedEffect(direct) {
        tabs.directLink = direct
        // Down to one link while the SyncUp links page is showing: show the website instead.
        if (direct != null && tabs.section == Section.WORK && tabs.activeTab()?.isHome == true) tabs.switchTo(Section.WORK)
    }

    fun startEditing(prefill: String) {
        editValue = TextFieldValue(prefill, TextRange(0, prefill.length))
        editing = true
    }

    // A new Normal tab is the main page (user, 14 Nov 2026): an empty Normal tab on screen — a new tab, Back
    // from a website's first page, the last tab closed — shows the main page instead. Not while the tab
    // switcher or the address bar is open.
    LaunchedEffect(section, tab?.id, tab?.isHome, showTabs, editing) {
        if (section == Section.NORMAL && tab != null && tab.isHome && !showTabs && !editing) actions.onHome()
    }

    // The tab switcher closed without picking a tab: back where it was opened from.
    fun dismissSwitcher() {
        showTabs = false
        if (switcherFromMain) actions.onHome()
        switcherFromMain = false
    }

    fun openInCurrent(url: String) {
        val t = tabs.activeTab() ?: tabs.ensureTab(tabs.section)
        if (t.isWork) tabs.newTab(Section.NORMAL, url) else tabs.load(t, url)
    }

    fun openWorkLink(item: UrlItem) {
        // One tab per link: an open link goes back to its page that was last on screen.
        tabs.linkFront(item.id)?.let {
            tabs.select(it)
            return
        }
        val home = tabs.activeTab(Section.WORK)?.takeIf { it.isHome }
        tabs.openWorkLink(item.title, item.url, item.id)
        home?.let { tabs.close(it) }
    }

    fun offerUndo(message: String, undo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(message, actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) undo()
        }
    }

    // A pop-up the user didn't tap for was blocked: offer it, like Chrome ("Allow" also lets this site
    // open pop-ups from now on).
    val blocked = tabs.blockedPopup
    LaunchedEffect(blocked) {
        blocked ?: return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        val r = snackbar.showSnackbar("Pop-up blocked", actionLabel = "Allow", withDismissAction = true, duration = SnackbarDuration.Long)
        if (r == SnackbarResult.ActionPerformed) tabs.allowBlockedPopup(blocked) else tabs.dismissBlockedPopup()
    }

    // Text size and website darkening reach pages that are already open.
    LaunchedEffect(BrowserSettings.textZoom, BrowserSettings.darkenWebsites) { tabs.applySettings() }

    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) openInCurrent(UrlInput.toUrl(spoken))
    }
    fun voiceSearch() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Search or say a web address")
        try {
            voiceLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Voice search isn't available on this device", Toast.LENGTH_SHORT).show()
        }
    }

    // The user's one link, opened as SyncUp's start (BrowserActions.linkIsStart).
    val linkPage = actions.linkIsStart && section == Section.WORK && tabs.directLink != null
    // Its first page: nothing to go back to inside the link — the system Back leaves the app, as on Home.
    val linkFirstPage = linkPage && tab != null && !tab.canGoBack && tab.openerId == null && !tab.fromOtherApp

    // Back stays in the app: page history → the tab that opened this one → the tab's home →
    // Normal (from the SyncUp or Incognito home) → on Normal's home, a second Back within 2 s
    // sends the app to the background (tabs are kept, like the system's own Back).
    var lastBackAt by remember { mutableLongStateOf(0L) }
    BackHandler(enabled = true) {
        when {
            web.fullscreen -> web.exitFullscreen()
            editing -> editing = false
            finding -> {
                finding = false
                tab?.let { tabs.webView(it).clearMatches() }
            }
            showTabs -> dismissSwitcher()
            linkFirstPage -> activity?.moveTaskToBack(true)
            tabs.back() -> Unit
            section != Section.NORMAL -> switchSection(Section.NORMAL)
            actions.backToHome -> actions.onHome()
            else -> {
                val now = SystemClock.elapsedRealtime()
                if (now - lastBackAt < 2_000) {
                    snackbar.currentSnackbarData?.dismiss()
                    activity?.moveTaskToBack(true)
                } else {
                    lastBackAt = now
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        snackbar.showSnackbar("Press back again to exit", duration = SnackbarDuration.Short)
                    }
                }
            }
        }
    }

    // The app theme's own bar style, restored when the browser leaves the screen.
    val appLightBars = MaterialTheme.colorScheme.background.luminance() > 0.5f
    DisposableEffect(Unit) {
        onDispose { setBarIcons(activity, appLightBars) }
    }

    SectionTheme(section) {
        val cs = MaterialTheme.colorScheme
        val onPage = tab != null && !tab.isHome
        // Work pages have no address bar: the page runs up to the status bar (link info lives in ⋮).
        val showPageBar = onPage && tab?.isWork == false
        val barBottom = BrowserSettings.addressBarBottom
        // The address bar slides away while the page scrolls down (the bottom bar always stays).
        val barHidden = showPageBar && tab?.barHidden == true && !editing && !finding && !showTabs
        // Each system bar takes the colour of what it touches. The navigation bar continues our bottom
        // bar (never the website's colour). The status bar matches the address / find bar under it; only
        // where the website itself reaches the top (SyncUp pages, or the address bar set to the bottom)
        // does it take the site's theme-color — never in Incognito, which stays one dark frame. With the
        // tab switcher open, both take the switcher's section.
        val pageColor = tab?.themeColor
            ?.takeIf { onPage && !editing && !finding && !showTabs && section != Section.INCOGNITO }
            ?.let { Color(it) }
        val siteAtTop = onPage && !editing && !finding && (!showPageBar || barBottom || barHidden)
        val switcherColors = sectionScheme(switcherSection)
        val topTarget = when {
            showTabs -> switcherColors.surface
            siteAtTop -> pageColor ?: cs.surface
            onPage && !editing -> cs.bar
            else -> cs.surface
        }
        val navTarget = when {
            showTabs -> switcherColors.bar
            editing -> cs.surface
            else -> cs.bar
        }
        val topColor by animateColorAsState(topTarget, tween(250), label = "statusBar")
        val navColor by animateColorAsState(navTarget, tween(250), label = "navBar")
        val lightTop = topTarget.luminance() > 0.5f
        val lightNav = navTarget.luminance() > 0.5f
        DisposableEffect(lightTop, lightNav) {
            setBarIcons(activity, lightTop, lightNav)
            onDispose { }
        }

        Column(Modifier.fillMaxSize().background(navColor)) {
        Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(topColor))
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
        ) {
            Column(Modifier.fillMaxSize()) {
                when {
                    tab == null -> Unit
                    editing -> EditBar(
                        value = editValue,
                        incognito = section == Section.INCOGNITO,
                        onValueChange = { editValue = it },
                        onSubmit = {
                            val url = UrlInput.toUrl(editValue.text)
                            editing = false
                            if (url.isNotBlank()) openInCurrent(url)
                        },
                        onCancel = { editing = false },
                    )
                    finding -> FindBar(
                        webViewProvider = { tabs.webView(tab) },
                        onClose = {
                            finding = false
                            tabs.webView(tab).clearMatches()
                        },
                    )
                    showPageBar && !barBottom -> androidx.compose.animation.AnimatedVisibility(
                        visible = !barHidden,
                        enter = expandVertically(tween(160)),
                        exit = shrinkVertically(tween(160)),
                    ) {
                        Column {
                            PageBar(tab, db, atBottom = false, onTap = { startEditing(tab.url) }, onReload = { tabs.reload(tab) }, onStop = { tabs.stop(tab) })
                            ProgressLine(tab.loading, tab.progress, Modifier.background(cs.bar))
                            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                        }
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth().background(cs.surface)) {
                    if (tab != null) {
                        if (tab.isHome) {
                            when (section) {
                                Section.NORMAL -> Unit
                                Section.INCOGNITO -> IncognitoHome(onSearch = { startEditing("") })
                                Section.WORK -> WorkHome(
                                    account = account,
                                    openCount = { tabs.linkPageCount(it.id) },
                                    onOpen = { openWorkLink(it) },
                                    onAvatar = { if (!signedIn) actions.onSignIn() else actions.onOpenYou() },
                                    onRefresh = actions.onRefreshLinks,
                                    onNotifications = actions.onOpenNotifications,
                                )
                            }
                        } else if (tab.error != null) {
                            // The WebView is left out while the error shows (it stays alive for Retry):
                            // with nothing to show, some GPUs let its surface paint over the address bar.
                            ErrorPage(tab.error.orEmpty()) { tabs.reload(tab) }
                        } else {
                            key(tab.id) {
                                AndroidView(factory = { tabs.attachable(tab) }, modifier = Modifier.fillMaxSize())
                            }
                            if (!showPageBar || barHidden) ProgressLine(tab.loading, tab.progress, Modifier.align(Alignment.TopStart))
                            PullIndicator(tab, Modifier.align(Alignment.TopCenter))
                            // Videos, music and files on the page that can be downloaded.
                            // Small pictures (icons, buttons) don't count: they only show when asked for.
                            val found = tab.detected.count { !it.small }
                            if (BrowserSettings.mediaDetector && found > 0 && !editing) {
                                DetectorButton(found, onClick = { showDetected = true }, Modifier.align(Alignment.BottomEnd).padding(12.dp))
                            }
                        }
                    }
                    if (editing && tab != null) {
                        Suggestions(
                            query = editValue.text,
                            section = section,
                            db = db,
                            onPick = { url ->
                                editing = false
                                openInCurrent(url)
                            },
                            onFill = { text -> editValue = TextFieldValue(text, TextRange(text.length)) },
                        )
                    }
                }

                // A tab group's pages, one tap apart, while the page on screen is in a group (user, 17 Nov 2026).
                val group = if (tab != null && !tab.isHome && !editing && !finding) tabs.groupPages(tab.groupId) else emptyList()
                if (tab != null && group.size > 1) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !barHidden,
                        enter = expandVertically(tween(160)),
                        exit = shrinkVertically(tween(160)),
                    ) {
                        Column {
                            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                            GroupStrip(group, tab, onPick = { tabs.select(it) }, onAll = { groupSheet = tab.groupId })
                        }
                    }
                }

                val bottomPageBar = tab != null && showPageBar && barBottom && !editing && !finding
                if (tab != null && bottomPageBar) {
                    // Address bar at the bottom: it and the bottom bar read as one block under one line.
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !barHidden,
                        enter = expandVertically(tween(160)),
                        exit = shrinkVertically(tween(160)),
                    ) {
                        Column {
                            HorizontalDivider(thickness = 1.dp, color = cs.outlineVariant)
                            ProgressLine(tab.loading, tab.progress, Modifier.background(cs.bar))
                            PageBar(tab, db, atBottom = true, onTap = { startEditing(tab.url) }, onReload = { tabs.reload(tab) }, onStop = { tabs.stop(tab) })
                        }
                    }
                }
                if (tab != null && !editing) {
                    BottomBar(
                        divider = !bottomPageBar || barHidden,
                        tab = tab,
                        section = section,
                        tabCount = tabs.cardsIn(section).size,
                        onBack = { tabs.back() },
                        onForward = { tabs.forward() },
                        onSection = { showSections = true },
                        onSectionLong = {
                            val target = previousSection.takeIf { it != section && (it != Section.WORK || hasWork) } ?: Section.NORMAL
                            if (target != section) switchSection(target)
                        },
                        onTabs = {
                            tabs.captureActive()
                            switcherSection = section
                            switcherFromMain = false
                            showTabs = true
                        },
                        onMenu = { showMenu = true },
                        // The one link as SyncUp's start: its name on the key, and SyncUp Home in place of the
                        // tab count while it has a single page (pages its site opened bring the count back).
                        canBack = !linkFirstPage && (tab.canGoBack || !tab.isHome),
                        sectionLabel = if (linkPage) singleLink?.let { l -> l.sourceName?.trim()?.takeIf { l.source == "partner" && it.isNotBlank() } ?: l.title } else null,
                        onHome = if (linkPage && tabs.cardsIn(section).size <= 1 && tabs.groupPages(tab.groupId).size <= 1) actions.onHome else null,
                    )
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = showTabs,
                enter = fadeIn(tween(200)) + scaleIn(tween(220), initialScale = .96f),
                exit = fadeOut(tween(150)) + scaleOut(tween(200), targetScale = .98f),
            ) {
                TabSwitcher(
                    tabs = tabs,
                    shown = switcherSection,
                    onShow = { switcherSection = it },
                    signedIn = signedIn,
                    hasWork = hasWork,
                    // Open Normal tabs on the user's other devices (browser sync).
                    otherDevices = if (signedIn && BrowserSync.enabled && BrowserSync.isOn(com.agani.syncup.sync.SyncType.TABS)) BrowserSync.otherDevices else emptyList(),
                    onOpenOther = { url ->
                        showTabs = false
                        tabs.newTab(Section.NORMAL, url)
                    },
                    onSignIn = actions.onSignIn,
                    onUndo = ::offerUndo,
                    onClose = {
                        showTabs = false
                        switcherFromMain = false
                    },
                    onDismiss = { dismissSwitcher() },
                )
            }

            // A site asks for the camera, microphone, location or notifications.
            SitePermissions.prompt?.let { p ->
                SitePermissionCard(p, Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp))
            }

            SnackbarHost(
                snackbar,
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 80.dp),
            ) { data ->
                // The design's toast: dark on a light page, light on a dark one.
                val light = cs.isLight
                Snackbar(
                    data,
                    shape = MaterialTheme.shapes.small,
                    containerColor = if (light) Color(0xFF1F2937) else Color(0xFFE8ECF2),
                    contentColor = if (light) Color(0xFFF9FAFB) else Color(0xFF0B0F17),
                    actionColor = if (light) Color(0xFF93C5FD) else Color(0xFF1D4ED8),
                    dismissActionContentColor = if (light) Color(0xFFCBD5E1) else Color(0xFF475569),
                )
            }
        }
        }

        // A page started a download and "Ask before each download" is on.
        com.agani.syncup.downloads.Downloads.prompt?.let { req ->
            com.agani.syncup.downloads.DownloadPromptSheet(req) { com.agani.syncup.downloads.Downloads.prompt = null }
        }

        // The group's full page list, from the strip's last button.
        groupSheet?.let { g ->
            LinkPagesSheet(
                tabs = tabs,
                groupId = g,
                onOpen = { page ->
                    groupSheet = null
                    tabs.select(page)
                },
                onCloseLink = { name ->
                    groupSheet = null
                    val closed = tabs.closeGroup(g)
                    offerUndo("$name closed (${closed.size} pages)") { tabs.reopen(closed) }
                },
                onDismiss = { groupSheet = null },
            )
        }

        // Long-press on a link or an image.
        tabs.pressed?.let { p ->
            val from = tabs.tabs.firstOrNull { it.id == p.tabId }
            if (from == null) {
                tabs.dismissPressed()
            } else {
                PressMenuSheet(p.target, from, onDismiss = { tabs.dismissPressed() }, onAction = { action ->
                    tabs.dismissPressed()
                    val link = p.target.link.orEmpty()
                    val image = p.target.image.orEmpty()
                    val wv = tabs.viewOf(from)
                    when (action) {
                        PressAction.OPEN_NEW, PressAction.OPEN_IMAGE, PressAction.OPEN_IN_GROUP -> {
                            // A tab of its own, or a page in this page's group; either way in the background.
                            val url = if (action == PressAction.OPEN_IMAGE) image else link
                            val inGroup = action == PressAction.OPEN_IN_GROUP
                            val opened = if (inGroup) tabs.openInBackground(from, url) else tabs.openInNewTab(from, url)
                            scope.launch {
                                snackbar.currentSnackbarData?.dismiss()
                                val r = snackbar.showSnackbar(
                                    if (inGroup) "Opened in this tab group" else "Opened in a new tab",
                                    actionLabel = "Switch", duration = SnackbarDuration.Short,
                                )
                                if (r == SnackbarResult.ActionPerformed && tabs.tabs.contains(opened)) tabs.select(opened)
                            }
                        }
                        PressAction.OPEN_INCOGNITO -> tabs.newTab(Section.INCOGNITO, link)
                        PressAction.COPY_LINK, PressAction.COPY_IMAGE_LINK -> {
                            val text = if (action == PressAction.COPY_LINK) link else image
                            (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                                .setPrimaryClip(android.content.ClipData.newPlainText("Link", text))
                            Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                        }
                        PressAction.SHARE_LINK -> shareLink = link to ""
                        PressAction.DOWNLOAD_LINK -> wv?.let { web.downloadUrl(it, from, link, suggestedName = null) }
                        PressAction.DOWNLOAD_IMAGE -> wv?.let { web.downloadUrl(it, from, image) }
                        PressAction.SHARE_IMAGE -> wv?.let { web.shareImage(it, from, image) }
                    }
                })
            }
        }

        // A GIF to send (user, 11 Dec 2026): no versions to choose — its MP4 when it has one (same look, far smaller),
        // else the GIF itself (the server keeps it as MP4); then Send to Talk.
        fun chooseGif(f: DetectedFile) {
            if (gifChoosing != null) return
            gifChoosing = f
            android.widget.Toast.makeText(context, "Getting the GIF…", android.widget.Toast.LENGTH_SHORT).show()
            scope.launch {
                val id = com.agani.syncup.pesu.TalkSend.giphyId(f.url) ?: tab?.url?.let { com.agani.syncup.pesu.TalkSend.giphyId(it) }
                val giferId = com.agani.syncup.pesu.TalkSend.giferId(f.url) ?: tab?.url?.let { com.agani.syncup.pesu.TalkSend.giferId(it) }
                val versions = when {
                    id != null -> com.agani.syncup.pesu.TalkSend.giphyVersions(id)
                    giferId != null -> com.agani.syncup.pesu.TalkSend.giferVersions(giferId)
                    else -> {
                        val page = tab?.url.orEmpty()
                        (if (com.agani.syncup.pesu.TalkGifPick.isGifPage(page)) com.agani.syncup.pesu.TalkSend.tenorPageVersions(page) else emptyList()).ifEmpty {
                            com.agani.syncup.pesu.TalkSend.tenorVersions(tab?.detected?.toList().orEmpty())
                        }.ifEmpty {
                            com.agani.syncup.pesu.TalkSend.sized(listOf(com.agani.syncup.pesu.GifVersion("GIF", f.url, if (f.kind == com.agani.syncup.downloads.FileKind.VIDEO) "video" else "image")))
                        }
                    }
                }
                gifChoosing = null
                val v = com.agani.syncup.pesu.TalkSend.bestFit(versions)
                if (v == null) {
                    android.widget.Toast.makeText(context, "That GIF is too big to send.", android.widget.Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val wv = tab?.let { tabs.viewOf(it) }
                val r = if (wv != null && tab != null) web.downloadRequest(wv, tab, v.url) else com.agani.syncup.downloads.DownloadRequest(v.url)
                sendItems = listOf(v.toItem(r))
            }
        }
        sendItems?.let { items -> com.agani.syncup.pesu.SendToTalkSheet(items, onDismiss = { sendItems = null }) }
        shareLink?.let { (url, title) ->
            val close = { shareLink = null }
            com.agani.syncup.pesu.TalkShareSheet(
                payload = com.agani.syncup.pesu.TalkSharePayload(text = url, title = title, isPage = true),
                onDismiss = close,
                actions = buildList {
                    add(com.agani.syncup.pesu.ShareAction(Icons.Rounded.ContentCopy, "Copy link") {
                        (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                            .setPrimaryClip(android.content.ClipData.newPlainText("Link", url))
                        Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                        close()
                    })
                    if (com.agani.syncup.devices.MyDevices.available && tab?.section == Section.NORMAL) {
                        add(com.agani.syncup.pesu.ShareAction(Icons.Rounded.Devices, "My other device") { close(); sendPage = url to title })
                    }
                    add(com.agani.syncup.pesu.ShareAction(Icons.Rounded.MoreHoriz, "Other apps") {
                        close()
                        runCatching {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), "Share"))
                        }
                    })
                },
            )
        }

        // The detector's list: videos, music, pictures, GIFs and files on this page.
        if (showDetected && tab != null && tab.detected.isNotEmpty()) {
            val wv = tabs.viewOf(tab)
            DetectedSheet(
                files = tab.detected.toList(),
                requestFor = { url -> if (wv != null) web.downloadRequest(wv, tab, url) else com.agani.syncup.downloads.DownloadRequest(url) },
                onSave = { list ->
                    showDetected = false
                    list.forEach { f -> wv?.let { web.downloadUrl(it, tab, f.url, f.name, ask = false) } }
                    Toast.makeText(context, if (list.size == 1) "Downloading ${list[0].name}" else "Downloading ${list.size} files", Toast.LENGTH_SHORT).show()
                },
                onSendToTalk = { list ->
                    showDetected = false
                    val one = list.singleOrNull()
                    if (one != null && one.gif && (MediaDetector.gifHost(android.net.Uri.parse(one.url).host.orEmpty()) || com.agani.syncup.pesu.TalkSend.giphyId(tab.url) != null || com.agani.syncup.pesu.TalkSend.giferId(tab.url) != null)) {
                        chooseGif(one)  // the sender picks the version
                    } else sendItems = list.map { f ->
                        val r = if (wv != null) web.downloadRequest(wv, tab, f.url) else com.agani.syncup.downloads.DownloadRequest(f.url)
                        com.agani.syncup.pesu.SendItem(f.url, when (f.kind) {
                            com.agani.syncup.downloads.FileKind.VIDEO -> "video"
                            com.agani.syncup.downloads.FileKind.MUSIC -> "audio"
                            else -> "image"
                        }, f.gif, f.name, r)
                    }
                },
                onPlay = { f ->
                    // A video found on the page plays in SyncUp's video player (same cookies and referer as the page).
                    val r = if (wv != null) web.downloadRequest(wv, tab, f.url) else com.agani.syncup.downloads.DownloadRequest(f.url)
                    showDetected = false
                    context.startActivity(
                        com.agani.syncup.video.VideoPlayerActivity.intent(context, r.url, f.name, "Video link", r.userAgent, r.referer, r.cookies),
                    )
                },
                onDismiss = { showDetected = false },
            )
        } else if (showDetected) {
            showDetected = false
        }

        if (showSections) {
            ModalBottomSheet(onDismissRequest = { showSections = false }, containerColor = cs.sheet) {
                SectionSheet(
                    current = section,
                    tabs = tabs,
                    signedIn = signedIn,
                    hasWork = hasWork,
                    workCount = account.links.size,
                    singleLinkName = singleLink?.title,
                    onPick = { s ->
                        showSections = false
                        switchSection(s)
                    },
                    onSignIn = {
                        showSections = false
                        actions.onSignIn()
                    },
                )
            }
        }

        if (showMenu && tab != null) {
            ModalBottomSheet(onDismissRequest = { showMenu = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = cs.sheet) {
                MenuSheet(
                    tab = tab,
                    db = db,
                    account = account,
                    hasWork = hasWork,
                    onAction = { action ->
                        showMenu = false
                        when (action) {
                            MenuAction.NEW_TAB -> if (section == Section.INCOGNITO) tabs.newTab(Section.INCOGNITO) else {
                                // A new tab is the main page.
                                tabs.newTab(Section.NORMAL)
                                actions.onHome()
                            }
                            MenuAction.NEW_INCOGNITO -> tabs.newTab(Section.INCOGNITO)
                            MenuAction.RELOAD -> tabs.reload(tab)
                            MenuAction.BOOKMARK -> scope.launch {
                                val added = withContext(Dispatchers.IO) { db.toggleBookmark(tab.url, tab.title) }
                                Toast.makeText(context, if (added) "Bookmarked" else "Bookmark removed", Toast.LENGTH_SHORT).show()
                            }
                            MenuAction.SHARE -> shareLink = tab.url to tab.title
                            MenuAction.FIND -> finding = true
                            MenuAction.DESKTOP -> tabs.setDesktop(tab, !tab.desktop)
                            MenuAction.ADS -> {
                                AdBlocker.setAllowed(tab.pageHost, !AdBlocker.isAllowed(tab.pageHost))
                                tabs.reload(tab)
                            }
                            MenuAction.OPEN_IN_CHROME -> openInBrowserApp(context, tab.url)
                            MenuAction.SEND_TO_DEVICE -> sendPage = tab.url to tab.title
                            MenuAction.SCAN_QR -> com.agani.syncup.qr.Qr.scanAndOpen(context)
                            MenuAction.HOME -> actions.onHome()
                            MenuAction.WORK -> switchSection(Section.WORK)
                            MenuAction.WORK_INFO -> showWorkInfo = true
                            MenuAction.SITE_INFO -> showSiteInfo = true
                            MenuAction.BOOKMARKS -> actions.onOpenLibrary(LibraryPage.BOOKMARKS)
                            MenuAction.HISTORY -> actions.onOpenLibrary(LibraryPage.HISTORY)
                            MenuAction.DOWNLOADS -> actions.onOpenLibrary(LibraryPage.DOWNLOADS)
                            MenuAction.SETTINGS -> actions.onOpenSettings()
                        }
                    },
                )
            }
        }

        sendPage?.let { (url, title) ->
        com.agani.syncup.devices.DevicePickerSheet("Send this page to…", onPick = { d ->
            val ok = com.agani.syncup.devices.MyDevices.openPage(d, url, title)
            android.widget.Toast.makeText(context, if (ok) "Sent to ${d.name}" else "Not connected — check the internet.", android.widget.Toast.LENGTH_SHORT).show()
            sendPage = null
        }, onDismiss = { sendPage = null })
    }
    if (showSiteInfo && tab != null) {
            ModalBottomSheet(onDismissRequest = { showSiteInfo = false }, containerColor = cs.sheet) {
                SiteInfoSheet(
                    tab = tab,
                    onSiteSettings = {
                        showSiteInfo = false
                        actions.onOpenSiteSettings()
                    },
                )
            }
        }

        if (showWorkInfo && tab != null) {
            ModalBottomSheet(onDismissRequest = { showWorkInfo = false }, containerColor = cs.sheet) {
                WorkInfoSheet(
                    tab = tab,
                    onReload = {
                        showWorkInfo = false
                        tabs.reload(tab)
                    },
                    onSearchNormal = {
                        showWorkInfo = false
                        switchSection(Section.NORMAL)
                        startEditing("")
                    },
                )
            }
        }
    }

    // The sign-in sheet uses the app theme, not the section tint.
    if (signInVisible && account.user == null) {
        ModalBottomSheet(
            onDismissRequest = {
                actions.onClearAuthError()
                actions.onDismissSignIn()
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.sheet,
        ) {
            SignInSheet(
                form = authForm,
                loading = account.loginLoading,
                error = account.loginError,
                supportEmail = account.supportEmail,
                supportPhone = account.supportPhone,
                signupEnabled = account.signupEnabled,
                privacyUrl = account.privacyUrl,
                onLogin = actions.onLogin,
                onSignup = actions.onSignup,
                onClearError = actions.onClearAuthError,
            )
        }
    }
}

/** Chrome's package: "Open in Chrome" hands it the page (e.g. Google sign-in, which apps can't host). */
internal const val CHROME_PACKAGE = "com.android.chrome"

/** Hand [url] to Chrome, or to another browser app when the phone has no Chrome. */
private fun openInBrowserApp(context: Context, url: String) {
    val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    val opened = runCatching { context.startActivity(Intent(view).setPackage(CHROME_PACKAGE)) }.isSuccess ||
        runCatching { context.startActivity(Intent.createChooser(view, "Open with")) }.isSuccess
    if (!opened) Toast.makeText(context, "No browser app found", Toast.LENGTH_SHORT).show()
}

