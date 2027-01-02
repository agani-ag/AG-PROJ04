package com.agani.syncup

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.agani.syncup.auth.AuthViewModel
import com.agani.syncup.data.AppPrefs
import com.agani.syncup.data.SecurityStore
import com.agani.syncup.data.ThemeMode
import com.agani.syncup.push.AppBootstrap
import com.agani.syncup.push.DeviceRegistrar
import com.agani.syncup.reminders.ReminderContract
import com.agani.syncup.reminders.ReminderSync
import com.agani.syncup.reminders.ReminderSyncWorker
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.agani.syncup.ui.AnnouncementScreen
import com.agani.syncup.ui.ConnectivityBanner
import com.agani.syncup.ui.ForceUpdateScreen
import com.agani.syncup.ui.LockScreen
import com.agani.syncup.ui.ProfileScreen
import com.agani.syncup.ui.theme.AgHubTheme
import com.agani.syncup.web.WebViewActivity
import com.agani.syncup.browser.BrowserAccount
import com.agani.syncup.browser.BrowserActions
import com.agani.syncup.browser.BrowserDb
import com.agani.syncup.browser.BrowserScreen
import com.agani.syncup.browser.LibraryPage
import com.agani.syncup.browser.LibraryScreen
import com.agani.syncup.browser.Section
import com.agani.syncup.browser.TabManager
import com.agani.syncup.browser.WebPlatform
import com.agani.syncup.data.SyncTab
import com.agani.syncup.music.LocalPlayer
import com.agani.syncup.music.MusicScreen
import com.agani.syncup.music.rememberPlayerHandle
import com.agani.syncup.sync.BrowserSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private enum class AppScreen { ForceUpdate, Welcome, Announcement, Home, Browser, Settings, Profile, SiteSettings, Dns, Music, Radio, Library, Partners, Notifications, Tools }

class MainActivity : FragmentActivity() {

    private val security by lazy { SecurityStore(this) }
    private val appPrefs by lazy { AppPrefs(this) }
    private val lockedState = mutableStateOf(false)

    // The browser: web-platform bridge (registers result launchers → must be a property
    // initializer), on-device history/bookmarks/downloads, and the tabs of all three sections.
    private val webPlatform = WebPlatform(this)
    private val browserDb by lazy { BrowserDb.get(this) }
    private lateinit var tabManager: TabManager

    // A link a notification/reminder tap wants opened — honored once unlocked (and, for a Work
    // link, logged in). Broadcast links open in a Normal tab, signed in or not.
    // fromOtherApp: a link tapped in another app (SyncUp as its browser) — Back on its first page goes back there.
    private data class PendingLink(val url: String, val title: String, val normal: Boolean = false, val fromOtherApp: Boolean = false, val channels: Boolean = false)
    private val pendingLink = mutableStateOf<PendingLink?>(null)

    // A channel list was pushed and tapped: Channels opens with it filled in.
    private val channelPrefill = mutableStateOf<com.agani.syncup.video.ChannelPrefill?>(null)

    // Set when a chat entry point (button / bubble / push tap) asks us to open the chat screen.
    private val openChatRequest = mutableStateOf(false)
    // A support agent's chat push: whose chat to open in the inbox.
    private val openChatWith = mutableStateOf<Long?>(null)
    // Chat was opened: refresh the unread badge when we're back.
    private var chatOpened = false

    // Set when the media notification is tapped — open the Music player.
    private val openMusicRequest = mutableStateOf(false)

    // Set when the party's notification is tapped — open Radio → Party.
    private val openPartyRequest = mutableStateOf(false)

    // Set when the Walkie Talkie card is tapped — open Tools → Walkie Talkie.
    private val openWalkieRequest = mutableStateOf(false)

    // Watch Party: its card tapped (open the tab), or "Watch together" from the Video player (start with that video).
    private val openWatchPartyRequest = mutableStateOf(false)
    private val watchTogether = mutableStateOf<com.agani.syncup.watchparty.WatchSource?>(null)

    // Set when a download notification is tapped — open Downloads; or a link shared to SyncUp to download.
    private val openDownloadsRequest = mutableStateOf(false)
    private val downloadLink = mutableStateOf<String?>(null)

    // Id of a partner verification prompt to open (from an action push tap).
    private val pendingActionId = mutableStateOf<String?>(null)

    // Set when a "partner added you" push is tapped — open the Partners page.
    private val openPartnersRequest = mutableStateOf(false)

    // Set by "Share → SyncUp Share" from another app or a SyncUp Share notification tap — open SyncUp Share.
    private val openQuickShareRequest = mutableStateOf(false)
    /** A Calendar reminder was tapped: open that to-do ("" = just the Calendar). */
    private val openCalendarRequest = mutableStateOf<String?>(null)
    /** A Wellbeing notification: (ToolsPage name, its argument — "eye", "morning", "checkin"…). */
    private val openToolRequest = mutableStateOf<Pair<String, String?>?>(null)

    // A launcher shortcut (long-press the app icon): "new_tab", "incognito".
    private val shortcutRequest = mutableStateOf<String?>(null)

    // On a TV (or a debug build previewing one): the TV main page instead of the phone's (home/TvMode).
    private val tvMode = mutableStateOf(false)

    // A tapped push's Push Log id: marked read on the Notifications page once the server address is set.
    private val pushReadId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Started on Theme.AGHub.Launch (the launch screen on older phones); the app's own theme from here.
        setTheme(R.style.Theme_AGHub)
        super.onCreate(savedInstanceState)
        // The websites that get a SyncUp page token, saved from the last sync — before any tab loads.
        com.agani.syncup.browser.PageTokens.init(applicationContext)
        com.agani.syncup.browser.UaTokens.init(applicationContext)
        // "Continue with SyncUp" was removed (23 Oct 2026): drop what it kept on the phone.
        applicationContext.deleteSharedPreferences("syncup_sign_in")
        // The server address known already, so the first screen's calls go to the right place.
        AppBootstrap.applyKnownBaseUrl()
        // Draw behind the status and navigation bars on every Android version (15+ already does),
        // so each screen paints its own bars — Incognito dark, a page's theme colour, and so on —
        // instead of the window's fixed colour. No grey contrast scrim over the button nav bar.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        lockedState.value = security.hasPin() // lock on cold start if a PIN is set
        com.agani.syncup.browser.BrowserSettings.init(this)
        com.agani.syncup.downloads.Downloads.init(this) // carries on downloads the app was closed in the middle of
        com.agani.syncup.stationfiles.Stations.init(this)
        com.agani.syncup.cloud.CloudTransfers.init(this) // before uploads: Cloud → Shared moves finish after a restart too
        com.agani.syncup.stationfiles.StationUploads.init(this) // and uploads to stations
        com.agani.syncup.quickshare.QuickShare.init(this)
        com.agani.syncup.party.Party.init(this)
        com.agani.syncup.walkie.Walkie.init(this)
        com.agani.syncup.watchparty.WatchParty.init(this)
        com.agani.syncup.group.GroupLink.init(this)
        // Tools → Calendar: its to-dos and their reminders (re-set on every start).
        com.agani.syncup.calendar.CalendarStore.init(this)
        com.agani.syncup.calendar.CalendarReminders.reschedule(this)
        // Tools → Wellbeing: Water, Steps, Breaks, Sleep, Habits, Mood (their reminders re-set on every start).
        com.agani.syncup.wellbeing.Wellbeing.init(this)
        // Tools → Shopping: its lists (and their sync with the account).
        com.agani.syncup.shopping.ShoppingStore.init(this)
        // Tools → Channels: the saved lists (and their sync with the account).
        com.agani.syncup.video.SavedPlaylists.init(this)
        com.agani.syncup.browser.SitePermissions.init(this)
        com.agani.syncup.browser.AdBlocker.init(this) // loads the filter lists; refreshes them weekly
        // The home page's shortcut catalogue (backend; refreshed once the server address is known) and the sites' icons.
        com.agani.syncup.browser.ShortcutCatalog.init(this)
        // The admin's links for everyone — a signed-out phone's SyncUp section (kept on the phone).
        com.agani.syncup.browser.GeneralLinks.init(this)
        com.agani.syncup.browser.SiteIcons.init(this)
        // Saved tabs from an earlier run = SyncUp was used on this phone before (restore() always makes a
        // first tab, so its count can't tell a fresh install).
        val usedBefore = getSharedPreferences("browser_tabs", MODE_PRIVATE).contains("normal")
        tabManager = TabManager(this, webPlatform, browserDb).also { it.restore() }
        // SyncUp Home: what the app opens to, its cards, the welcome page (a fresh install only).
        com.agani.syncup.home.HomePrefs.init(this, existingUser = usedBefore)
        // Browser sync: publishes the open Normal tabs and uploads changes shortly after they happen.
        BrowserSync.init(this, browserDb)
        BrowserSync.tabsProvider = {
            tabManager.tabsIn(Section.NORMAL).filter { !it.isHome }.map { SyncTab(it.title, it.url) }
        }
        tabManager.onNormalTabsChanged = { BrowserSync.requestSync() }
        // Back on the first page of a link another app opened: back to that app, like Chrome.
        tabManager.onBackToOtherApp = { moveTaskToBack(true) }
        readDeepLink(intent)
        ReminderSyncWorker.schedulePeriodic(this) // daily safety-net reminder sync

        setContent {
            var themeMode by remember { mutableStateOf(appPrefs.themeMode()) }
            // A theme chosen on the user's other device (browser sync) applies live.
            DisposableEffect(Unit) {
                BrowserSync.onRemoteTheme = { themeMode = it }
                onDispose { BrowserSync.onRemoteTheme = null }
            }
            // Light or Dark (pure black) — AppPrefs turns any older System / Black choice into one of them.
            val dark = themeMode == ThemeMode.DARK || themeMode == ThemeMode.BLACK
            // Android 13+: the next launch screen (only the icon) matches the theme — light grey or pure black.
            LaunchedEffect(dark) {
                if (Build.VERSION.SDK_INT >= 33) {
                    runCatching {
                        splashScreen.setSplashScreenTheme(if (dark) R.style.Theme_AGHub_SplashDark else android.content.res.Resources.ID_NULL)
                    }
                }
            }
            AgHubTheme(darkTheme = dark) {
                // Verification prompts (OTP / code / number) are handled at the top level so they
                // can appear ON TOP of the lock screen — the app PIN is skipped for these only,
                // and the app stays locked underneath once the prompt is closed.
                val actionVm: AuthViewModel = viewModel()
                var activeAction by remember { mutableStateOf<com.agani.syncup.data.ActionDto?>(null) }
                LaunchedEffect(pendingActionId.value, actionVm.state.isLoggedIn) {
                    val aid = pendingActionId.value
                    if (aid != null && actionVm.state.isLoggedIn) {
                        val result = actionVm.fetchAction(aid)
                        result.onSuccess { activeAction = it }
                            .onFailure {
                                android.widget.Toast.makeText(
                                    this@MainActivity, it.message ?: "This verification is no longer available.",
                                    android.widget.Toast.LENGTH_LONG,
                                ).show()
                            }
                        pendingActionId.value = null
                    }
                }
                com.agani.syncup.calls.WithCallStrip {
                    // Crash trace is always saved silently; only devs see the raw-trace dialog.
                    if (com.agani.syncup.BuildConfig.DEBUG) {
                        com.agani.syncup.ui.CrashReportDialog()
                    }
                    if (lockedState.value) {
                        LockScreen(
                            biometricEnabled = appPrefs.biometricEnabled(),
                            onCheckPin = { security.checkPin(it) },
                            onUnlock = { lockedState.value = false },
                            onBiometric = { promptBiometric { lockedState.value = false } },
                            onForgotPin = {
                                // No admin PIN recovery — clear the on-device PIN + session and restart to Login.
                                security.clearPin()
                                appPrefs.setBiometricEnabled(false)
                                com.agani.syncup.data.TokenStore(this@MainActivity).clear()
                                BrowserSync.onSignedOut()
                                com.agani.syncup.sync.ItemSync.signedOutAll()
                                tabManager.wipeWork()
                                lockedState.value = false
                                recreate()
                            },
                        )
                    } else {
                        AppContent(
                            themeMode = themeMode,
                            onThemeChange = {
                                appPrefs.setThemeMode(it)
                                themeMode = it
                                BrowserSync.themeChanged()
                            },
                        )
                    }
                    // Live "you're offline" strip across all app screens.
                    ConnectivityBanner(Modifier.align(Alignment.BottomCenter))

                    // Verification prompt — drawn last so it overlays everything, including the
                    // lock screen (so the user isn't blocked by the app PIN for a time-sensitive code).
                    activeAction?.let { act ->
                        com.agani.syncup.ui.ActionScreen(
                            action = act,
                            onSubmit = { value -> actionVm.respondAction(act.id, value) },
                            onClose = { activeAction = null },
                            // A notice's optional CTA opens in the in-app browser.
                            onOpenLink = { url ->
                                startActivity(WebViewActivity.intent(this@MainActivity, url, act.title))
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()  // runs ProcessLifecycleOwner.onStart → AppLock.onForeground() first
        // Re-lock only when the app was away longer than the grace (AppLock decides), never on
        // rotation or a quick round-trip to a picker/camera/external link.
        if (AppLock.pendingLock) {
            AppLock.pendingLock = false
            if (security.hasPin()) lockedState.value = true
        }
    }

    override fun onPause() {
        tabManager.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        tabManager.onResume()
    }

    override fun onDestroy() {
        // The sync engine outlives the Activity; don't let it hold on to this one.
        BrowserSync.tabsProvider = null
        tabManager.onNormalTabsChanged = null
        tabManager.onBackToOtherApp = null
        tabManager.destroyAll()
        super.onDestroy()
    }

    /**
     * A ringing call gets the volume keys first (quiet); then Walkie Talkie's volume-key talk (hold a volume key to
     * talk); then the Music pages, where they go on past full volume into the Music player's boost.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        com.agani.syncup.calls.Calls.volumeKey(event) || com.agani.syncup.walkie.Walkie.onVolumeKey(event) || com.agani.syncup.group.GroupWalkie.onVolumeKey(event) ||
            com.agani.syncup.music.MusicBoost.onVolumeKey(this, event) || super.dispatchKeyEvent(event)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readDeepLink(intent)
    }

    /** Pull a link (from a reminder/push tap) off the launch intent so we can open it after unlock. */
    private fun readDeepLink(intent: Intent?) {
        // A QR code or link (qr/Qr.kt): syncup://decide|drop|pesu/<code> — join the room, fetch the file, message them.
        intent?.data?.takeIf { it.scheme == "syncup" }?.let { uri ->
            intent.data = null
            com.agani.syncup.qr.Qr.parse(uri.toString())?.let { (kind, code) -> openQrLink(kind, code) }
        }
        // Debug builds can look like a TV on a phone: --ez tv_preview true / false (home/TvMode).
        readTvPreview(intent)
    }

    /** A SyncUp QR / link's [kind] and [code]: Decide joins the room, Share fetches the file, Pesu starts the chat. */
    private fun openQrLink(kind: String, code: String) {
                when (kind) {
                    com.agani.syncup.qr.Qr.DECIDE -> {
                        if (!com.agani.syncup.decide.TogetherOnline.join(code)) {
                            android.widget.Toast.makeText(this, "That room code isn't right — ask for the QR again.", android.widget.Toast.LENGTH_LONG).show()
                        }
                        com.agani.syncup.decide.TogetherOnline.sheetOpen = true
                        openToolRequest.value = com.agani.syncup.tools.ToolsPage.DECIDE.name to null
                    }
                    com.agani.syncup.qr.Qr.DROP -> {
                        com.agani.syncup.devices.Drops.pendingCode = code
                        openToolRequest.value = com.agani.syncup.tools.ToolsPage.QUICK_SHARE.name to null
                    }
                    com.agani.syncup.qr.Qr.PESU -> {
                        com.agani.syncup.pesu.Pesu.pendingCode = code
                        openToolRequest.value = com.agani.syncup.tools.ToolsPage.PESU.name to null
                    }
                    // People: someone's connect code or a group's — People opens on it.
                    com.agani.syncup.qr.Qr.PEOPLE -> {
                        com.agani.syncup.people.People.pendingCode = code
                        openToolRequest.value = com.agani.syncup.tools.ToolsPage.PEOPLE.name to null
                    }
                    // A SyncUp Group's invite: ask the host, wherever they are (the Group page shows the 4 digits).
                    com.agani.syncup.qr.Qr.GROUP -> {
                        com.agani.syncup.group.GroupLink.joinFar(code)
                        openToolRequest.value = com.agani.syncup.tools.ToolsPage.GROUP.name to null
                    }
                    // A computer's (or phone's) share code: connect to it, files go straight.
                    com.agani.syncup.qr.Qr.P2P -> {
                        com.agani.syncup.p2p.P2p.pendingCode = code
                        openToolRequest.value = com.agani.syncup.tools.ToolsPage.QUICK_SHARE.name to null
                    }
                }
    }

    private fun readTvPreview(intent: Intent?) {
        if (BuildConfig.DEBUG && intent?.hasExtra("tv_preview") == true) {
            com.agani.syncup.home.TvMode.setPreview(this, intent.getBooleanExtra("tv_preview", false))
            intent.removeExtra("tv_preview")
        }
        tvMode.value = com.agani.syncup.home.TvMode.isTv(this)
        // A push was tapped: it's read on the Notifications page now ("log_id" — our extra when the app
        // was open, or the push's own data when the system tray showed it).
        intent?.getStringExtra(EXTRA_LOG_ID)?.takeIf { it.isNotBlank() }?.let {
            pushReadId.value = it
            intent.removeExtra(EXTRA_LOG_ID)
        }
        val url = intent?.getStringExtra(ReminderContract.EXTRA_LINK_URL)
        if (!url.isNullOrBlank()) {
            // "open_in" = our own extra, or the FCM data key when the system tray showed the push.
            val openIn = intent.getStringExtra(EXTRA_OPEN_IN)
            pendingLink.value = PendingLink(url, intent.getStringExtra(ReminderContract.EXTRA_LINK_TITLE) ?: "", openIn == "normal", channels = openIn == "channels")
            // Consume it so a config change / re-onStart doesn't reopen the link.
            intent.removeExtra(ReminderContract.EXTRA_LINK_URL)
            intent.removeExtra(ReminderContract.EXTRA_LINK_TITLE)
            intent.removeExtra(EXTRA_OPEN_IN)
        }
        // A link tapped in another app, SyncUp being its browser (OpenLinkActivity): a new Normal tab.
        intent?.getStringExtra(EXTRA_OPEN_LINK)?.takeIf { it.isNotBlank() }?.let {
            pendingLink.value = PendingLink(it, "", normal = true, fromOtherApp = true)
            intent.removeExtra(EXTRA_OPEN_LINK)
        }
        // A partner added this user: our foreground extra, or the tray's data payload (type=partners).
        if (intent?.getBooleanExtra(EXTRA_OPEN_PARTNERS, false) == true || intent?.getStringExtra("type") == "partners") {
            openPartnersRequest.value = true
            intent.removeExtra(EXTRA_OPEN_PARTNERS)
            intent.removeExtra("type")
        }
        intent?.getStringExtra(EXTRA_SHORTCUT)?.let {
            when (it) {
                "calendar" -> openCalendarRequest.value = ""
                "walkie" -> openWalkieRequest.value = true
                else -> shortcutRequest.value = it
            }
            intent.removeExtra(EXTRA_SHORTCUT)
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_MUSIC, false) == true) {
            openMusicRequest.value = true
            intent.removeExtra(EXTRA_OPEN_MUSIC)
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_PARTY, false) == true) {
            openPartyRequest.value = true
            intent.removeExtra(EXTRA_OPEN_PARTY)
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_WALKIE, false) == true) {
            openWalkieRequest.value = true
            intent.removeExtra(EXTRA_OPEN_WALKIE)
        }
        intent?.getStringExtra(EXTRA_OPEN_CALENDAR)?.let {
            openCalendarRequest.value = it
            intent.removeExtra(EXTRA_OPEN_CALENDAR)
        }
        intent?.getStringExtra(EXTRA_OPEN_TOOL)?.let {
            openToolRequest.value = it to intent.getStringExtra(EXTRA_TOOL_ARG)
            intent.removeExtra(EXTRA_OPEN_TOOL)
            intent.removeExtra(EXTRA_TOOL_ARG)
        }
        if (intent?.getBooleanExtra(EXTRA_GROUP_SWITCH, false) == true) {
            // The group's notification: Switch (host).
            com.agani.syncup.group.GroupLink.requestSwitch()
            intent.removeExtra(EXTRA_GROUP_SWITCH)
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_GROUP, false) == true) {
            // The group's notification: whatever the group is doing now.
            com.agani.syncup.group.GroupLink.requestOpen()
            intent.removeExtra(EXTRA_OPEN_GROUP)
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_WATCH_PARTY, false) == true) {
            openWatchPartyRequest.value = true
            intent.removeExtra(EXTRA_OPEN_WATCH_PARTY)
        }
        intent?.getStringExtra(EXTRA_WATCH_TOGETHER_URI)?.takeIf { it.isNotBlank() }?.let { uri ->
            watchTogether.value = com.agani.syncup.watchparty.WatchSource(
                uri, intent.getStringExtra(EXTRA_WATCH_TOGETHER_TITLE).orEmpty(), intent.getLongExtra(EXTRA_WATCH_TOGETHER_POS, 0L),
            )
            openWatchPartyRequest.value = true
            intent.removeExtra(EXTRA_WATCH_TOGETHER_URI)
            intent.removeExtra(EXTRA_WATCH_TOGETHER_TITLE)
            intent.removeExtra(EXTRA_WATCH_TOGETHER_POS)
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false) == true) {
            openDownloadsRequest.value = true
            intent.removeExtra(EXTRA_OPEN_DOWNLOADS)
        }
        intent?.getStringExtra(EXTRA_DOWNLOAD_LINK)?.let {
            downloadLink.value = it
            openDownloadsRequest.value = true
            intent.removeExtra(EXTRA_DOWNLOAD_LINK)
        }
        // SyncUp Share: files shared in from another app (in the ClipData, with read access), or a
        // tap on the SyncUp Share notification (no files).
        if (intent?.getBooleanExtra(EXTRA_QUICK_SHARE, false) == true) {
            val clip = intent.clipData
            val uris = if (clip == null) emptyList() else (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
            if (uris.isNotEmpty()) com.agani.syncup.quickshare.QuickShare.sharedIn = uris
            // Text shared in: Send text, filled in.
            intent.getStringExtra(EXTRA_QUICK_SHARE_TEXT)?.let { com.agani.syncup.quickshare.QuickShare.sharedText = it }
            // The Quick Settings tile: go straight to Receive.
            if (intent.getBooleanExtra(EXTRA_QUICK_SHARE_RECEIVE, false)) com.agani.syncup.quickshare.QuickShare.receiveRequested = true
            openQuickShareRequest.value = true
            intent.removeExtra(EXTRA_QUICK_SHARE)
            intent.removeExtra(EXTRA_QUICK_SHARE_RECEIVE)
            intent.removeExtra(EXTRA_QUICK_SHARE_TEXT)
            intent.clipData = null
        }
        // EXTRA_OPEN_CHAT = our own foreground path (SyncUpMessagingService / bubble).
        // "type" == "chat" = the FCM data payload delivered by the system tray when the app was
        // backgrounded (onMessageReceived isn't called then, so our extra isn't set).
        if (intent?.getBooleanExtra(EXTRA_OPEN_CHAT, false) == true || intent?.getStringExtra("type") == "chat") {
            openChatWith.value = intent.getLongExtra(EXTRA_CHAT_WITH, 0L).takeIf { it > 0 }
                ?: intent.getStringExtra("account_id")?.toLongOrNull()
            openChatRequest.value = true
            intent.removeExtra(EXTRA_OPEN_CHAT)
            intent.removeExtra(EXTRA_CHAT_WITH)
            intent.removeExtra("account_id")
            intent.removeExtra("type")
        }
        // A verification prompt: our foreground extra, or the system-tray data payload when the
        // app was backgrounded (type=action + action_id).
        val actionId = intent?.getStringExtra(EXTRA_ACTION_ID)
            ?: intent?.takeIf { it.getStringExtra("type") == "action" }?.getStringExtra("action_id")
        if (!actionId.isNullOrBlank()) {
            pendingActionId.value = actionId
            intent?.removeExtra(EXTRA_ACTION_ID)
            intent?.removeExtra("type")
            intent?.removeExtra("action_id")
        }
    }

    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Composable
    private fun AppContent(themeMode: ThemeMode, onThemeChange: (ThemeMode) -> Unit) {
        val vm: AuthViewModel = viewModel()
        // The Music player's state (songs + Radio), shared by every screen through LocalPlayer.
        val player = rememberPlayerHandle()
        // Tools → Sensors → Wave to control: a wave over the phone pauses / skips songs (when switched on).
        com.agani.syncup.sensors.WaveEffect { action ->
            if (player.item == null) return@WaveEffect
            when (action) {
                com.agani.syncup.sensors.WaveControl.Action.PLAY_PAUSE -> player.toggle()
                com.agani.syncup.sensors.WaveControl.Action.NEXT -> player.next()
                com.agani.syncup.sensors.WaveControl.Action.PREVIOUS -> player.previous()
                com.agani.syncup.sensors.WaveControl.Action.NOTHING -> Unit
            }
        }

        var booted by remember { mutableStateOf(false) }
        var forceUpdate by remember { mutableStateOf(false) }
        // A settings page (SettingsPage.*), opened from the account sheet or a search result; null = none.
        var profilePage by remember { mutableStateOf<String?>(null) }
        // The page last opened: what the settings screen keeps showing while it fades out.
        var lastProfilePage by remember { mutableStateOf(com.agani.syncup.home.SettingsPage.ABOUT) }
        // The account sheet (the main page's picture).
        var showAccountSheet by remember { mutableStateOf(false) }
        var showSiteSettings by remember { mutableStateOf(false) }
        var showDns by remember { mutableStateOf(false) }
        var showMusic by remember { mutableStateOf(false) }
        var showRadio by remember { mutableStateOf(false) }
        // Radio's tab: Party (true) or Live stations.
        var radioOnParty by remember { mutableStateOf(true) }
        var showLogin by remember { mutableStateOf(false) }
        var showPartners by remember { mutableStateOf(false) }
        // People was opened from Settings: Back returns there.
        var peopleFromSettings by remember { mutableStateOf(false) }
        var showNotifications by remember { mutableStateOf(false) }
        var signupEnabled by remember { mutableStateOf(false) }
        // The server's config arrived (or couldn't): the welcome page knows whether sign-up is on.
        var configLoaded by remember { mutableStateOf(false) }
        var libraryPage by remember { mutableStateOf<LibraryPage?>(null) }
        var toolsPage by remember { mutableStateOf<com.agani.syncup.tools.ToolsPage?>(null) }
        // The main page, or the browser with a website open (tools, settings and the rest open over either).
        var mainTab by rememberSaveable { mutableStateOf(com.agani.syncup.home.HomePrefs.startTab) }
        val mainPage = remember { com.agani.syncup.home.MainPageState() }
        val authForm = remember { com.agani.syncup.browser.AuthFormState() }
        var announcement by remember { mutableStateOf<com.agani.syncup.data.AnnouncementDto?>(null) }
        var supportEmail by remember { mutableStateOf("") }
        var supportPhone by remember { mutableStateOf("") }
        var privacyUrl by remember { mutableStateOf("") }
        var chatEnabled by remember { mutableStateOf(true) }
        var radioEnabled by remember { mutableStateOf(false) }

        // Apply a freshly-fetched server config to the screen state (force-update, announcement,
        // support contacts, privacy URL, chat toggle).
        fun applyConfig(cfg: com.agani.syncup.data.ConfigResponse) {
            forceUpdate = cfg.minSupportedVersion > BuildConfig.VERSION_CODE
            announcement = cfg.announcement
            supportEmail = cfg.supportEmail
            supportPhone = cfg.supportPhone
            privacyUrl = cfg.privacyPolicyUrl
            chatEnabled = cfg.chatEnabled
            radioEnabled = cfg.radioEnabled
            signupEnabled = cfg.signupEnabled
            com.agani.syncup.pesu.Pesu.setConfig(this@MainActivity, cfg.pesuEnabled, cfg.pesuTermsUrl, cfg.childSafetyUrl)
            com.agani.syncup.live.Live.setUrl(this@MainActivity, cfg.liveUrl)
        }

        // One refresh that pulls everything the server can change. Two calls total: a combined
        // GET /sync (user details + links + chat badge + config) and the separate reminders sync
        // (it has its own scheduling/ack flow). Used by pull-to-refresh + foreground return.
        fun runFullRefresh(silent: Boolean) {
            vm.syncAll(silent = silent) { cfg -> applyConfig(cfg) }                          // GET /sync
            lifecycleScope.launch(Dispatchers.IO) { ReminderSync.sync(applicationContext) }  // GET /reminders
            BrowserSync.syncNow()                                                            // POST /browser/sync
            com.agani.syncup.sync.ItemSync.syncAllNow()                                      // Calendar, Shopping
        }

        // Cloud access changed by the admin (silent push): fetch the account again, so the Cloud tile and page follow.
        LaunchedEffect(com.agani.syncup.cloud.CloudEvents.access) {
            if (com.agani.syncup.cloud.CloudEvents.access > 0) runFullRefresh(silent = true)
        }

        // The app shows its first screen at once (the launch screen adds no wait); this sets up the server side behind it.
        LaunchedEffect(Unit) {
            // The fresh base URL from Remote Config — bounded so startup never hangs.
            withTimeoutOrNull(2500) { withContext(Dispatchers.IO) { AppBootstrap.applyBaseUrl() } }
            // A debug build made for a test server says so — on any other phone it can't reach anything.
            if (BuildConfig.DEBUG_API_BASE_URL.isNotBlank()) {
                android.widget.Toast.makeText(
                    this@MainActivity, "Test build — server: ${BuildConfig.DEBUG_API_BASE_URL}", android.widget.Toast.LENGTH_LONG,
                ).show()
            }
            // Every install checks in (signed in or not) so SyncUp can reach it.
            DeviceRegistrar.hello(applicationContext)
            booted = true
            // Server config (announcement + force-update + support contacts) — non-blocking.
            val cfg = withContext(Dispatchers.IO) { AppBootstrap.fetchConfig() }
            if (cfg != null) applyConfig(cfg)
            configLoaded = true
            // The home page's shortcuts from the backend (the server address is known now).
            com.agani.syncup.browser.ShortcutCatalog.refresh(force = true)
            // The DNS services the admin offers, all turned off until the person chooses.
            com.agani.syncup.dns.DnsServices.refresh()
            // The links for everyone (signed in they come with /sync; kept fresh for after sign-out).
            com.agani.syncup.browser.GeneralLinks.refresh()
        }

        val state = vm.state

        // Full-screen announcement: shown when the server marks it full-screen. A blocking one has
        // no dismiss and reappears every launch; a normal one shows once per unique content
        // (identified by a content hash stored in AppPrefs).
        var announcementDismissed by remember { mutableStateOf(false) }
        val ann = announcement
        val annHash = if (ann != null) "${ann.title}\n${ann.message}".hashCode().toString() else ""
        val showAnnouncement = ann != null && ann.active && ann.fullscreen &&
            !announcementDismissed &&
            (ann.blocking || annHash != appPrefs.acknowledgedAnnouncement())

        // Once booted (base URL applied) and logged in: pull fresh links + sync reminders.
        // This makes newly added/removed links appear on app open without tapping Refresh.
        LaunchedEffect(booted, state.isLoggedIn) {
            if (booted && state.isLoggedIn) {
                // The combined /sync: links, chat badge, partners badge and THIS user's config
                // (chat is per-user; the config fetched at launch is the global one).
                vm.syncAll(silent = true) { cfg -> applyConfig(cfg) }
                withContext(Dispatchers.IO) { ReminderSync.sync(applicationContext) }
            }
        }

        // Signed in (fresh sign-in or restored session): start browser sync. A different account than
        // the last one on this phone gets a clean Normal section (never merged with the previous
        // person's data).
        LaunchedEffect(booted, state.user?.id) {
            val id = state.user?.id
            if (booted && id != null) {
                if (BrowserSync.onSignedIn(id)) tabManager.resetNormalForNewAccount()
                BrowserSync.syncNow()
                // Calendar and Shopping sync on their own (same account, same switches).
                com.agani.syncup.sync.ItemSync.signedInAll(id)
                com.agani.syncup.sync.ItemSync.syncAllNow()
            }
        }

        // Also refresh links every time the app returns to the foreground (not just cold start),
        // so a link added while the app was backgrounded shows up when the user comes back.
        val lifecycleOwner = LocalLifecycleOwner.current
        val bootedNow by rememberUpdatedState(booted)
        val loggedInNow by rememberUpdatedState(state.isLoggedIn)
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START && bootedNow && loggedInNow) {
                    runFullRefresh(silent = true)
                }
                // Signed out: the Notifications bell and the links for everyone (signed in, the /sync above brings both).
                if (event == Lifecycle.Event.ON_START && bootedNow && !loggedInNow) {
                    com.agani.syncup.notifications.Inbox.refreshCount(this@MainActivity)
                    lifecycleScope.launch { com.agani.syncup.browser.GeneralLinks.refresh() }
                }
                // Leaving the app: publish the open tabs to the user's other devices now.
                if (event == Lifecycle.Event.ON_STOP && loggedInNow) BrowserSync.requestSync(0)
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        // A reminder/push tap wants a link opened — do it once unlocked (this branch only
        // composes when unlocked) and logged in.
        LaunchedEffect(pendingLink.value, state.isLoggedIn, state.user) {
            val link = pendingLink.value
            if (link != null && !link.fromOtherApp && (link.channels || com.agani.syncup.video.M3uPlaylist.isChannelLink(link.url))) {
                // A channel list: Channels opens with its name and link filled in, for the person to save.
                pendingLink.value = null
                profilePage = null
                showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
                showSiteSettings = false
                showDns = false
                showMusic = false
                showRadio = false
                showPartners = false
                showNotifications = false
                libraryPage = null
                channelPrefill.value = com.agani.syncup.video.ChannelPrefill(link.url, link.title)
                toolsPage = com.agani.syncup.tools.ToolsPage.CHANNELS
            } else if (link != null && (link.normal || !state.isLoggedIn)) {
                // A broadcast link: a Normal tab, for everyone. Signed out, any link does (a website's
                // push to this phone) — SyncUp tabs need sign-in. (The session is restored before this runs.)
                pendingLink.value = null
                profilePage = null
                showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
                showSiteSettings = false
                showDns = false
                showMusic = false
                showRadio = false
                showPartners = false
                showNotifications = false
                libraryPage = null
                toolsPage = null
                mainTab = com.agani.syncup.home.MainTab.BROWSE
                tabManager.newTab(Section.NORMAL, link.url).fromOtherApp = link.fromOtherApp
            } else if (link != null && state.isLoggedIn && state.user != null) {
                pendingLink.value = null
                // A link from a SyncUp push/reminder is a work link: open it as a Work tab (address hidden)
                // — the link's own tab when it's one of the user's links and already open.
                profilePage = null
                showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
                showSiteSettings = false
                showDns = false
                showMusic = false
                showRadio = false
                showNotifications = false
                libraryPage = null
                toolsPage = null
                mainTab = com.agani.syncup.home.MainTab.BROWSE
                val item = state.urls.firstOrNull { it.url == link.url }
                tabManager.openWorkLink(item?.title ?: link.title, link.url, item?.id)
            }
        }

        // A tapped push is read now — after boot, so it goes to the server Remote Config chose.
        LaunchedEffect(booted, pushReadId.value) {
            val id = pushReadId.value
            if (booted && id != null) {
                pushReadId.value = null
                com.agani.syncup.notifications.Inbox.markReadFromPush(this@MainActivity, id)
            }
        }

        // Login is optional: close the sign-in screen once it succeeds (and the welcome page with it).
        LaunchedEffect(state.isLoggedIn) {
            if (state.isLoggedIn) {
                showLogin = false
                authForm.clear()
                com.agani.syncup.home.HomePrefs.welcomeDone()
            }
        }

        // Who's signed in and their links: a partner user's links-only Home, their one link (HomePrefs).
        LaunchedEffect(state.user, state.urls) {
            com.agani.syncup.home.HomePrefs.account(state.user, if (state.user != null) state.urls else emptyList())
        }

        // Partners that added this person and wait for its password: a card each on Home.
        var waitingPartners by remember { mutableStateOf<List<com.agani.syncup.data.PartnerDto>>(emptyList()) }
        LaunchedEffect(state.isLoggedIn, state.partnersWaiting) {
            waitingPartners = if (state.isLoggedIn && state.partnersWaiting > 0) {
                vm.partners().getOrNull().orEmpty().filter { it.status == "not_enabled" }
            } else {
                emptyList()
            }
        }

        // One partner, one link: SyncUp opens straight into it — when it starts, and right after signing
        // in — unless the person switched that off (HomePrefs.opensLink). Decided once per run, so turning
        // the switch on later doesn't jump away from where they are.
        var startLinkDecided by rememberSaveable { mutableStateOf(false) }
        // Signed out at some point this run: the next sign-in is a fresh one (it gets the "Signed in —" note).
        var signedOutThisRun by rememberSaveable { mutableStateOf(!state.isLoggedIn) }
        LaunchedEffect(state.isLoggedIn) {
            if (!state.isLoggedIn) {
                startLinkDecided = false
                signedOutThisRun = true
            }
        }
        LaunchedEffect(state.user, state.urls) {
            val user = state.user ?: return@LaunchedEffect
            if (startLinkDecided) return@LaunchedEffect
            startLinkDecided = true
            val fresh = signedOutThisRun
            signedOutThisRun = false
            val one = state.urls.singleOrNull()
            val opens = one != null && user.partnerUser == true
            if (opens && one != null && pendingLink.value == null) {
                tabManager.openWorkLink(one.title, one.url, one.id)
                mainTab = com.agani.syncup.home.MainTab.BROWSE
                val from = one.sourceName?.trim()?.takeIf { one.source == "partner" && it.isNotBlank() }
                if (fresh) android.widget.Toast.makeText(this@MainActivity, "Signed in — opening ${from ?: one.title}", android.widget.Toast.LENGTH_SHORT).show()
            } else if (fresh && user.partnerUser == true) {
                val partners = state.urls.mapNotNull { l -> l.sourceName?.trim()?.takeIf { l.source == "partner" && it.isNotBlank() } }.distinct()
                val what = if (partners.size == 1) "${partners[0]}'s links are ready" else "your links are ready"
                android.widget.Toast.makeText(this@MainActivity, "Signed in — $what", android.widget.Toast.LENGTH_SHORT).show()
                mainTab = com.agani.syncup.home.MainTab.HOME
            }
        }

        // Signing out (logout, account deleted, or the session ended server-side) → close every Work
        // tab and wipe the Work session. Normal browsing is kept. Only on the change itself: a
        // signed-out phone's SyncUp logins (links for everyone) stay across launches, and its SyncUp
        // tabs stay open at sign-in.
        var wasLoggedIn by remember { mutableStateOf(state.isLoggedIn) }
        LaunchedEffect(state.isLoggedIn) {
            if (wasLoggedIn && !state.isLoggedIn) tabManager.wipeWork()
            wasLoggedIn = state.isLoggedIn
        }

        // A failed links refresh (e.g. Work pull-to-refresh while offline) — tell the user once.
        LaunchedEffect(state.message) {
            state.message?.let {
                android.widget.Toast.makeText(this@MainActivity, it, android.widget.Toast.LENGTH_SHORT).show()
                vm.clearMessage()
            }
        }

        // A "partner added you" push was tapped: open the Partners page (once signed in).
        LaunchedEffect(openPartnersRequest.value, state.isLoggedIn) {
            if (openPartnersRequest.value && state.isLoggedIn) {
                openPartnersRequest.value = false
                showMusic = false
                showRadio = false
                showPartners = true
            }
        }

        // The media-notification tap wants whatever's playing — a station opens Radio, a song opens Music.
        LaunchedEffect(openMusicRequest.value) {
            if (openMusicRequest.value) {
                openMusicRequest.value = false
                if (player.isRadio) {
                    radioOnParty = false
                    showRadio = true
                } else {
                    showMusic = true
                }
            }
        }

        // The party's notification: Radio → Party.
        LaunchedEffect(openPartyRequest.value) {
            if (openPartyRequest.value) {
                openPartyRequest.value = false
                showMusic = false
                showPartners = false
                showNotifications = false
                profilePage = null
                showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
                radioOnParty = true
                showRadio = true
            }
        }

        // Watch Party (its card, or "Watch together" in the Video player): Tools → Video player → Watch Party.
        var videoPartyTab by remember { mutableStateOf(false) }
        LaunchedEffect(openWatchPartyRequest.value) {
            if (openWatchPartyRequest.value) {
                openWatchPartyRequest.value = false
                showMusic = false
                showRadio = false
                showPartners = false
                showNotifications = false
                profilePage = null
                showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
                libraryPage = null
                videoPartyTab = true
                toolsPage = com.agani.syncup.tools.ToolsPage.VIDEOS
            }
        }

        // The group: every phone goes where the group is (just joined, the host switched, or "Open").
        val groupGen = com.agani.syncup.group.GroupLink.modeGen
        val groupOpen = com.agani.syncup.group.GroupLink.openRequest
        LaunchedEffect(groupGen, groupOpen) {
            if (!com.agani.syncup.group.GroupLink.inGroup || groupGen == 0) return@LaunchedEffect
            showMusic = false
            showPartners = false
            showNotifications = false
            profilePage = null
            showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
            libraryPage = null
            when (com.agani.syncup.group.GroupLink.mode) {
                com.agani.syncup.group.GroupMode.MUSIC -> {
                    radioOnParty = true
                    showRadio = true
                }
                com.agani.syncup.group.GroupMode.WATCH -> {
                    showRadio = false
                    // Straight into the player (the Watch Party tab opens it).
                    if (com.agani.syncup.watchparty.WatchParty.active) com.agani.syncup.watchparty.WatchParty.wantsPlayer = true
                    videoPartyTab = true
                    toolsPage = com.agani.syncup.tools.ToolsPage.VIDEOS
                }
                // The group's files and photos live in SyncUp Share now (2 in 1, user 2 Dec 2026).
                com.agani.syncup.group.GroupMode.SHARE, com.agani.syncup.group.GroupMode.PHOTOS -> {
                    showRadio = false
                    toolsPage = com.agani.syncup.tools.ToolsPage.QUICK_SHARE
                }
                else -> {
                    showRadio = false
                    toolsPage = com.agani.syncup.tools.ToolsPage.GROUP
                }
            }
        }

        // The Walkie Talkie card: Tools → Walkie Talkie.
        LaunchedEffect(openWalkieRequest.value) {
            if (openWalkieRequest.value) {
                openWalkieRequest.value = false
                showMusic = false
                showRadio = false
                showPartners = false
                showNotifications = false
                profilePage = null
                showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
                libraryPage = null
                toolsPage = com.agani.syncup.tools.ToolsPage.WALKIE
            }
        }

        // A download notification / a link shared to SyncUp: the Download Manager.
        LaunchedEffect(openDownloadsRequest.value) {
            if (openDownloadsRequest.value) {
                openDownloadsRequest.value = false
                showMusic = false
                showRadio = false
                showPartners = false
                showNotifications = false
                profilePage = null
                showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
                libraryPage = LibraryPage.DOWNLOADS
            }
        }

        // A Calendar reminder: Tools → Calendar, at that to-do.
        var calendarTask by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(openCalendarRequest.value) {
            val id = openCalendarRequest.value ?: return@LaunchedEffect
            openCalendarRequest.value = null
            showMusic = false
            showRadio = false
            showPartners = false
            showNotifications = false
            profilePage = null
            showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
            libraryPage = null
            calendarTask = id.ifBlank { null }
            toolsPage = com.agani.syncup.tools.ToolsPage.CALENDAR
        }

        // A Wellbeing notification (Water, Steps, Breaks, Sleep, Habits, Mood): that tool, with its argument.
        var toolArg by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(openToolRequest.value) {
            val (name, arg) = openToolRequest.value ?: return@LaunchedEffect
            openToolRequest.value = null
            val page = runCatching { com.agani.syncup.tools.ToolsPage.valueOf(name) }.getOrNull() ?: return@LaunchedEffect
            showMusic = false
            showRadio = false
            showPartners = false
            showNotifications = false
            profilePage = null
            showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
            libraryPage = null
            toolArg = arg
            toolsPage = page
        }

        // "Share → SyncUp Share" from another app, or the SyncUp Share notification: Tools → SyncUp Share.
        LaunchedEffect(openQuickShareRequest.value) {
            if (openQuickShareRequest.value) {
                openQuickShareRequest.value = false
                showMusic = false
                showRadio = false
                showPartners = false
                showNotifications = false
                profilePage = null
                showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
                libraryPage = null
                toolsPage = com.agani.syncup.tools.ToolsPage.QUICK_SHARE
            }
        }

        // Long-press shortcuts: a new tab ready to type in, or a new Incognito tab.
        LaunchedEffect(shortcutRequest.value) {
            val what = shortcutRequest.value ?: return@LaunchedEffect
            shortcutRequest.value = null
            showMusic = false
            showRadio = false
            showPartners = false
            showNotifications = false
            profilePage = null
            showAccountSheet = false // Settings is a page now: whatever was asked for shows instead
            libraryPage = null
            toolsPage = null
            if (what == "incognito") {
                tabManager.newTab(Section.INCOGNITO)
                mainTab = com.agani.syncup.home.MainTab.BROWSE
            } else {
                // A new tab is the main page: straight into its search.
                mainTab = com.agani.syncup.home.MainTab.HOME
                mainPage.searching = true
            }
        }
        // Any QR scanned anywhere in SyncUp (qr/Qr.kt): a SyncUp code → its tool; a web address → a new tab;
        // anything else (text, a Wi-Fi code) → shown with Copy.
        var scannedText by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            com.agani.syncup.qr.Qr.router = { text ->
                val found = com.agani.syncup.qr.Qr.parse(text)
                when {
                    found != null -> openQrLink(found.first, found.second)
                    text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true) -> {
                        toolsPage = null
                        libraryPage = null
                        mainTab = com.agani.syncup.home.MainTab.BROWSE
                        tabManager.newTab(Section.NORMAL, text.trim())
                    }
                    else -> scannedText = text
                }
            }
        }
        scannedText?.let { text -> com.agani.syncup.qr.ScannedTextDialog(text) { scannedText = null } }

        // SyncUp Live: the remote's Home goes to the main page; an admin switch changed → fetch the config now.
        LaunchedEffect(Unit) {
            com.agani.syncup.devices.MyDevices.onHome = {
                showMusic = false
                showRadio = false
                showPartners = false
                showNotifications = false
                profilePage = null
                showAccountSheet = false
                libraryPage = null
                toolsPage = null
                mainTab = com.agani.syncup.home.MainTab.HOME
            }
            com.agani.syncup.live.LiveRoutes.onConfig = { runFullRefresh(silent = true) }
            com.agani.syncup.live.LiveRoutes.onAccount = { runFullRefresh(silent = true) }
        }

        // "Tools" asked for from anywhere is the main page (every tool is on it).
        LaunchedEffect(toolsPage) {
            if (toolsPage == com.agani.syncup.tools.ToolsPage.HOME) {
                toolsPage = null
                mainTab = com.agani.syncup.home.MainTab.HOME
            }
        }

        // System back: step Music/Radio -> Partners -> Settings instead of exiting the app.
        androidx.activity.compose.BackHandler(enabled = showMusic) { showMusic = false }
        androidx.activity.compose.BackHandler(enabled = showRadio) { showRadio = false }
        androidx.activity.compose.BackHandler(enabled = showPartners && !showMusic && !showRadio) { showPartners = false }
        androidx.activity.compose.BackHandler(enabled = showNotifications && !showMusic && !showRadio && !showPartners) { showNotifications = false }
        androidx.activity.compose.BackHandler(enabled = profilePage != null && !showMusic && !showRadio && !showPartners && !showSiteSettings && !showDns) { profilePage = null }
        androidx.activity.compose.BackHandler(enabled = showDns && !showMusic && !showRadio && !showPartners) { showDns = false }
        androidx.activity.compose.BackHandler(enabled = showSiteSettings && !showMusic && !showRadio && !showPartners) { showSiteSettings = false }
        androidx.activity.compose.BackHandler(enabled = libraryPage != null && profilePage == null) { libraryPage = null }
        // A tool goes back to where it was opened from (the main page, or the browser).
        androidx.activity.compose.BackHandler(enabled = toolsPage != null && !showMusic && !showRadio && libraryPage == null && profilePage == null) {
            toolsPage = null
        }

        // A chat entry point (settings row / push tap) wants Chat: it's its own screen now (ChatActivity, code 16) —
        // a support agent gets the inbox (straight into a person's chat from their push). The unread badge
        // refreshes when we're back.
        LaunchedEffect(openChatRequest.value, state.isLoggedIn, state.user) {
            if (openChatRequest.value && state.isLoggedIn && state.user != null) {
                openChatRequest.value = false
                chatOpened = true
                startActivity(
                    com.agani.syncup.chat.ChatActivity.intent(
                        this@MainActivity, agent = state.user?.chatAgent == true, with = openChatWith.value,
                    ),
                )
                openChatWith.value = null
            }
        }
        val chatLife = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(chatLife) {
            chatLife.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                if (chatOpened) {
                    chatOpened = false
                    vm.refreshChatUnread()
                }
            }
        }

        // The app opens straight into the browser. Login is optional and only adds SyncUp features.
        val loggedIn = state.isLoggedIn && state.user != null
        // Cloud of their own: Talk's 📎 offers "Cloud" (user, 12 Dec 2026).
        val myCloud = loggedIn && state.user?.hasCloudinary == true
        SideEffect { com.agani.syncup.cloud.CloudSession.mine = myCloud }

        // About you (date of birth, gender): the account's when signed in, the phone's otherwise; signing in fills
        // what the account doesn't have yet from the phone.
        LaunchedEffect(state.user) {
            com.agani.syncup.about.AboutYou.onAccountUser = { vm.applyUser(it) }
            com.agani.syncup.about.AboutYou.setAccount(this@MainActivity, state.user.takeIf { loggedIn })
            // Tools → Remote shows once a TV is signed in to this account.
            com.agani.syncup.devices.MyDevices.accountHasTv = loggedIn && state.user?.hasTv == true
            com.agani.syncup.about.AboutYou.fillAccountBlanks(this@MainActivity)
        }

        // Pesu: signing in brings this phone's anonymous ID into the account; signing out forgets the account's.
        var pesuWasIn by remember { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(loggedIn) {
            // People (Settings → People): fetched when signed in; its copy leaves the phone on sign-out.
            com.agani.syncup.people.People.init(this@MainActivity)
            if (loggedIn) com.agani.syncup.people.People.refreshSoon(this@MainActivity, 0)
            else if (pesuWasIn == true) com.agani.syncup.people.People.signedOut(this@MainActivity)
            if (loggedIn) com.agani.syncup.pesu.Pesu.joinAccountIfNeeded(this@MainActivity)
            else if (pesuWasIn == true) com.agani.syncup.pesu.Pesu.signedOut()
            if (pesuWasIn != null && pesuWasIn != loggedIn) com.agani.syncup.live.Live.reconnect()  // rooms of who's signed in
            pesuWasIn = loggedIn
        }

        // Live stations are for everyone, signed in or not, while the admin has them on. When the admin
        // turns them off, a station that's still playing stops. Songs carry on.
        val radioAvailable = radioEnabled
        var radioWasAvailable by remember { mutableStateOf(false) }
        LaunchedEffect(radioAvailable) {
            if (radioWasAvailable && !radioAvailable && player.isRadio) player.stop()
            radioWasAvailable = radioAvailable
        }
        val screen = when {
            forceUpdate -> AppScreen.ForceUpdate
            // A fresh install's first open: the welcome page, until Skip or a sign-in.
            com.agani.syncup.home.HomePrefs.welcomePending && !loggedIn -> AppScreen.Welcome
            loggedIn && showAnnouncement -> AppScreen.Announcement
            showMusic -> AppScreen.Music
            showRadio -> AppScreen.Radio
            showPartners && loggedIn -> AppScreen.Partners
            showNotifications -> AppScreen.Notifications
            showDns -> AppScreen.Dns
            showSiteSettings -> AppScreen.SiteSettings
            profilePage != null -> AppScreen.Profile
            // Settings is a page (not a sheet): a group opened from it sits on top, and Back comes back here.
            showAccountSheet -> AppScreen.Settings
            libraryPage != null -> AppScreen.Library
            toolsPage != null && toolsPage != com.agani.syncup.tools.ToolsPage.HOME -> AppScreen.Tools
            else -> when (mainTab) {
                com.agani.syncup.home.MainTab.HOME -> AppScreen.Home
                com.agani.syncup.home.MainTab.BROWSE -> AppScreen.Browser
            }
        }

        // Back on the main page leaves the app (tabs and all kept).
        androidx.activity.compose.BackHandler(enabled = screen == AppScreen.Home && !mainPage.searching) { moveTaskToBack(true) }

        // A website from the main page: in the Normal tab waiting empty, else a new tab.
        fun openSite(url: String) {
            val t = tabManager.activeTab(Section.NORMAL)
            if (t != null && t.isHome) {
                tabManager.select(t)
                tabManager.load(t, url)
            } else {
                tabManager.newTab(Section.NORMAL, url)
            }
            mainTab = com.agani.syncup.home.MainTab.BROWSE
        }

        // What a settings search result or the account sheet opens.
        fun openSetting(key: String) {
            // Settings stays open underneath, so Back from the group's page comes back to it.
            when (key) {
                com.agani.syncup.home.SettingsPage.DNS -> showDns = true
                com.agani.syncup.home.SettingsPage.SITE_SETTINGS -> showSiteSettings = true
                com.agani.syncup.home.SettingsPage.PARTNERS -> showPartners = true
                com.agani.syncup.home.SettingsPage.CHAT -> openChatRequest.value = true
                com.agani.syncup.home.SettingsPage.INBOX -> showNotifications = true
                // People opens as its own page; Back from it comes back to Settings.
                com.agani.syncup.home.SettingsPage.PEOPLE -> {
                    peopleFromSettings = showAccountSheet
                    openToolRequest.value = com.agani.syncup.tools.ToolsPage.PEOPLE.name to null
                }
                else -> {
                    lastProfilePage = key
                    profilePage = key
                }
            }
        }

        // What Home's cards and tiles open.
        fun openHomeTool(t: com.agani.syncup.home.HomeTool) {
            when (t) {
                com.agani.syncup.home.HomeTool.CALENDAR -> toolsPage = com.agani.syncup.tools.ToolsPage.CALENDAR
                com.agani.syncup.home.HomeTool.FOREST -> toolsPage = com.agani.syncup.tools.ToolsPage.FOREST
                com.agani.syncup.home.HomeTool.SHARE -> toolsPage = com.agani.syncup.tools.ToolsPage.QUICK_SHARE
                com.agani.syncup.home.HomeTool.WALKIE -> toolsPage = com.agani.syncup.tools.ToolsPage.WALKIE
                com.agani.syncup.home.HomeTool.SENSORS -> toolsPage = com.agani.syncup.tools.ToolsPage.SENSORS
                com.agani.syncup.home.HomeTool.VIDEO -> toolsPage = com.agani.syncup.tools.ToolsPage.VIDEOS
                com.agani.syncup.home.HomeTool.WATCH_PARTY -> {
                    videoPartyTab = true
                    toolsPage = com.agani.syncup.tools.ToolsPage.VIDEOS
                }
                com.agani.syncup.home.HomeTool.MUSIC -> showMusic = true
                com.agani.syncup.home.HomeTool.RADIO -> {
                    radioOnParty = com.agani.syncup.party.Party.active || !(player.isRadio && radioAvailable)
                    showRadio = true
                }
                com.agani.syncup.home.HomeTool.PARTY -> {
                    radioOnParty = true
                    showRadio = true
                }
                com.agani.syncup.home.HomeTool.GROUP -> {
                    // No Group tile any more (user, 2 Dec 2026) — this is "You're in a group" (Happening now): what it's
                    // doing now. Not in one: the Group page (never a dead end).
                    if (com.agani.syncup.group.GroupLink.inGroup) com.agani.syncup.group.GroupLink.requestOpen()
                    else toolsPage = com.agani.syncup.tools.ToolsPage.GROUP
                }
                com.agani.syncup.home.HomeTool.CHANNELS -> toolsPage = com.agani.syncup.tools.ToolsPage.CHANNELS
                com.agani.syncup.home.HomeTool.DECIDE -> toolsPage = com.agani.syncup.tools.ToolsPage.DECIDE
                com.agani.syncup.home.HomeTool.SHOPPING -> toolsPage = com.agani.syncup.tools.ToolsPage.SHOPPING
                com.agani.syncup.home.HomeTool.CLOUDINARY -> toolsPage = com.agani.syncup.tools.ToolsPage.CLOUDINARY
                com.agani.syncup.home.HomeTool.WATER -> toolsPage = com.agani.syncup.tools.ToolsPage.WATER
                com.agani.syncup.home.HomeTool.STEPS -> toolsPage = com.agani.syncup.tools.ToolsPage.STEPS
                com.agani.syncup.home.HomeTool.HABITS -> toolsPage = com.agani.syncup.tools.ToolsPage.HABITS
                com.agani.syncup.home.HomeTool.SLEEP -> toolsPage = com.agani.syncup.tools.ToolsPage.SLEEP
                com.agani.syncup.home.HomeTool.BREAKS -> toolsPage = com.agani.syncup.tools.ToolsPage.BREAKS
                com.agani.syncup.home.HomeTool.MOOD -> toolsPage = com.agani.syncup.tools.ToolsPage.MOOD
                com.agani.syncup.home.HomeTool.CYCLE -> toolsPage = com.agani.syncup.tools.ToolsPage.CYCLE
                com.agani.syncup.home.HomeTool.PESU -> toolsPage = com.agani.syncup.tools.ToolsPage.PESU
                com.agani.syncup.home.HomeTool.REMOTE -> toolsPage = com.agani.syncup.tools.ToolsPage.REMOTE
            }
        }

        CompositionLocalProvider(LocalPlayer provides player) {
            Crossfade(targetState = screen, animationSpec = tween(220), label = "screen") { target -> // v7: quick and light
                when (target) {
                    AppScreen.ForceUpdate -> ForceUpdateScreen()
                    AppScreen.Welcome -> com.agani.syncup.home.WelcomeScreen(
                        signupEnabled = signupEnabled,
                        configLoaded = configLoaded,
                        // Sign-up off: the welcome page is the sign-in form itself.
                        signInForm = {
                            com.agani.syncup.browser.SignInSheet(
                                form = authForm,
                                loading = state.loading,
                                error = state.error,
                                supportEmail = supportEmail,
                                supportPhone = supportPhone,
                                signupEnabled = false,
                                privacyUrl = privacyUrl,
                                onLogin = { mode, login, password -> vm.login(mode, login.trim(), password) },
                                onSignup = { _, _, _, _, _ -> },
                                onClearError = { vm.clearError() },
                            )
                        },
                        onSignIn = {
                            authForm.creating = false
                            showLogin = true
                        },
                        onCreate = {
                            authForm.creating = true
                            showLogin = true
                        },
                        onSkip = {
                            com.agani.syncup.home.HomePrefs.welcomeDone()
                            mainTab = com.agani.syncup.home.HomePrefs.startTab
                        },
                    )
                    AppScreen.Announcement -> AnnouncementScreen(
                        title = ann?.title ?: "",
                        message = ann?.message ?: "",
                        blocking = ann?.blocking ?: false,
                        onDismiss = {
                            appPrefs.setAcknowledgedAnnouncement(annHash)
                            announcementDismissed = true
                        },
                    )
                    AppScreen.Profile -> run {
                        ProfileScreen(
                            page = profilePage ?: lastProfilePage,
                            user = state.user,
                            onSignIn = {
                                profilePage = null
                                showLogin = true
                            },
                            appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            themeMode = themeMode,
                            onThemeChange = onThemeChange,
                            supportEmail = supportEmail,
                            supportPhone = supportPhone,
                            privacyPolicyUrl = privacyUrl,
                            chatEnabled = chatEnabled,
                            chatUnread = state.chatUnread,
                            onOpenChat = { openChatRequest.value = true },
                            onBack = { profilePage = null },
                            onLogout = {
                                profilePage = null
                                showAccountSheet = false
                                tabManager.wipeWork()
                                vm.logout()
                            },
                            onChangePassword = { current, new -> vm.changePassword(current, new) },
                            partnersWaiting = state.partnersWaiting,
                            showPartners = state.hasPartners,
                            onOpenPartners = { showPartners = true },
                            onUpdateProfile = { vm.updateProfile(it) },
                            onCheckUsername = { vm.checkUsername(it) },
                            onClearBrowsingData = { history, cookies, cache -> tabManager.clearBrowsingData(history, cookies, cache) },
                            onOpenSiteSettings = { showSiteSettings = true },
                            onOpenDns = { showDns = true },
                            onDeleteAccount = {
                                val result = vm.deleteAccount()
                                if (result.isSuccess) {
                                    profilePage = null
                                    showAccountSheet = false
                                    tabManager.wipeWork()
                                }
                                result
                            },
                        )
                    }
                    AppScreen.Settings -> com.agani.syncup.ui.SettingsHome(
                        user = state.user.takeIf { loggedIn },
                        themeMode = themeMode,
                        appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        chatEnabled = loggedIn && chatEnabled,
                        chatUnread = state.chatUnread,
                        hasPartners = loggedIn && state.hasPartners,
                        partnersWaiting = state.partnersWaiting,
                        onBack = { showAccountSheet = false },
                        onSignIn = {
                            showAccountSheet = false
                            authForm.creating = false
                            showLogin = true
                        },
                        onPage = { openSetting(it) },
                        onSignOut = {
                            showAccountSheet = false
                            tabManager.wipeWork()
                            vm.logout()
                        },
                    )
                    AppScreen.SiteSettings -> com.agani.syncup.browser.SiteSettingsScreen(onBack = { showSiteSettings = false })
                    AppScreen.Dns -> com.agani.syncup.dns.DnsScreen(onBack = { showDns = false })
                    AppScreen.Notifications -> com.agani.syncup.notifications.NotificationsScreen(
                        onBack = { showNotifications = false },
                        onOpen = { item ->
                            val url = item.linkUrl
                            when {
                                // "A partner added you": the Partners page (Back returns here).
                                item.type == "partners" && loggedIn -> showPartners = true
                                // What the push opens: a broadcast link in a Normal tab; a link pushed to
                                // this user in a SyncUp tab, as when the push itself is tapped.
                                !url.isNullOrBlank() -> pendingLink.value =
                                    PendingLink(url, item.linkTitle.orEmpty(), normal = item.openIn == "normal" || !loggedIn, channels = item.openIn == "channels")
                            }
                        },
                    )
                    AppScreen.Partners -> com.agani.syncup.ui.PartnersScreen(
                        load = { vm.partners() },
                        enable = { id, password -> vm.enablePartner(id, password) },
                        disable = { id -> vm.disablePartner(id) },
                        // Enabled/disabled partners' Work links appear/disappear; the badge updates.
                        onChanged = { runFullRefresh(silent = true) },
                        onBack = { showPartners = false },
                    )
                    AppScreen.Music -> {
                        RequestNotificationPermission() // media notification (status bar + lock screen)
                        MusicScreen(
                            onBack = { showMusic = false },
                            // Music → Party: on to Radio → Party (the host screen).
                            onOpenParty = {
                                showMusic = false
                                radioOnParty = true
                                showRadio = true
                            },
                        )
                    }
                    AppScreen.Radio -> {
                        RequestNotificationPermission() // media notification (status bar + lock screen)
                        com.agani.syncup.music.RadioScreen(
                            liveStations = radioEnabled,
                            partyTab = radioOnParty,
                            onTab = { radioOnParty = it },
                            loadStations = { vm.radioChannels() },
                            onBack = { showRadio = false },
                        )
                    }
                    AppScreen.Home -> if (tvMode.value && !mainPage.searching) {
                        // A TV: its own main page, for the remote (Search opens the phone page's search).
                        com.agani.syncup.home.TvHome(
                            signedIn = loggedIn,
                            userName = state.user?.name.takeIf { loggedIn },
                            links = if (loggedIn) state.urls else com.agani.syncup.browser.GeneralLinks.links,
                            radioAvailable = radioAvailable,
                            onTool = { openHomeTool(it) },
                            onOpenLink = { link ->
                                tabManager.openWorkLink(link.title, link.url, link.id)
                                mainTab = com.agani.syncup.home.MainTab.BROWSE
                            },
                            onOpenUrl = { openSite(it) },
                            onSearch = { mainPage.searching = true },
                            onNotifications = { showNotifications = true },
                            onSettings = { showAccountSheet = true },
                            onAccount = {
                                if (loggedIn) {
                                    openSetting(com.agani.syncup.home.SettingsPage.ACCOUNT)
                                } else {
                                    authForm.creating = false
                                    showLogin = true
                                }
                            },
                            refocusKey = showLogin,
                        )
                    } else {
                        // Asked once on first launch for every install (signed in or not) — SyncUp can notify anyone.
                        RequestNotificationPermission(onceOnly = true)
                        OfferSyncUpShareTile()
                        com.agani.syncup.home.MainPage(
                            state = mainPage,
                            signedIn = loggedIn,
                            userName = state.user?.name.takeIf { loggedIn },
                            links = if (loggedIn) state.urls else com.agani.syncup.browser.GeneralLinks.links,
                            refreshing = if (loggedIn) state.refreshing else com.agani.syncup.browser.GeneralLinks.refreshing,
                            onRefresh = {
                                // Pull down: new SyncUp links (and everything else the server can change).
                                if (loggedIn) runFullRefresh(silent = false)
                                else lifecycleScope.launch { com.agani.syncup.browser.GeneralLinks.refresh(spinner = true) }
                                lifecycleScope.launch { com.agani.syncup.browser.ShortcutCatalog.refresh(force = true) }
                            },
                            db = browserDb,
                            tabCount = Section.entries.sumOf { s -> tabManager.cardsIn(s).count { !it.isHome } },
                            radioAvailable = radioAvailable,
                            signupEnabled = signupEnabled,
                            announcement = announcement,
                            cloudinary = (loggedIn && state.user?.hasCloudinary == true) || radioAvailable,
                            chatUnread = if (loggedIn && chatEnabled) state.chatUnread else 0,
                            waitingPartners = if (loggedIn) waitingPartners else emptyList(),
                            onEnablePartner = { id, password -> vm.enablePartner(id, password) },
                            onPartnerEnabled = { name ->
                                android.widget.Toast.makeText(this@MainActivity, "$name enabled", android.widget.Toast.LENGTH_SHORT).show()
                                waitingPartners = waitingPartners.filter { it.partner != name }
                                // Their links arrive and the waiting count drops.
                                runFullRefresh(silent = true)
                            },
                            onTool = { openHomeTool(it) },
                            onOpenUrl = { openSite(it) },
                            onOpenInNewTab = { url ->
                                tabManager.newTab(Section.NORMAL, url, select = false)
                                android.widget.Toast.makeText(this@MainActivity, "Opened in a new tab", android.widget.Toast.LENGTH_SHORT).show()
                            },
                            onOpenLink = { link ->
                                tabManager.openWorkLink(link.title, link.url, link.id)
                                mainTab = com.agani.syncup.home.MainTab.BROWSE
                            },
                            onTabs = {
                                tabManager.openSwitcher = true
                                mainTab = com.agani.syncup.home.MainTab.BROWSE
                            },
                            onLibrary = { libraryPage = it },
                            onIncognito = {
                                val empty = tabManager.tabsIn(Section.INCOGNITO).firstOrNull { it.isHome }
                                if (empty != null) tabManager.select(empty) else tabManager.newTab(Section.INCOGNITO)
                                mainTab = com.agani.syncup.home.MainTab.BROWSE
                            },
                            onNotifications = { showNotifications = true },
                            onAvatar = { showAccountSheet = true },
                            onSignIn = {
                                authForm.creating = false
                                showLogin = true
                            },
                            onCreateAccount = {
                                authForm.creating = true
                                showLogin = true
                            },
                            onSetting = { openSetting(it) },
                        )
                    }
                    AppScreen.Browser -> {
                        // Asked once on first launch for every install (signed in or not) — SyncUp can notify anyone.
                        RequestNotificationPermission(onceOnly = true)
                        OfferSyncUpShareTile()
                        BrowserScreen(
                            tabs = tabManager,
                            web = webPlatform,
                            db = browserDb,
                            account = if (loggedIn) BrowserAccount(
                                user = state.user,
                                links = state.urls,
                                announcement = announcement,
                                refreshing = state.refreshing,
                                partnersWaiting = state.partnersWaiting,
                                hasPartners = state.hasPartners,
                                chatEnabled = chatEnabled,
                                chatUnread = state.chatUnread,
                            ) else BrowserAccount(
                                // Signed out, SyncUp shows the admin's links for everyone.
                                links = com.agani.syncup.browser.GeneralLinks.links,
                                refreshing = com.agani.syncup.browser.GeneralLinks.refreshing,
                                loginLoading = state.loading,
                                loginError = state.error,
                                supportEmail = supportEmail,
                                supportPhone = supportPhone,
                                signupEnabled = signupEnabled,
                                privacyUrl = privacyUrl,
                            ),
                            signInVisible = showLogin && !loggedIn,
                            actions = BrowserActions(
                                onSignIn = { showLogin = true },
                                onDismissSignIn = { showLogin = false },
                                onLogin = { mode, login, password -> vm.login(mode, login.trim(), password) },
                                onSignup = { name, email, phone, password, dob -> vm.signup(name, email, phone, password, dob) },
                                onClearAuthError = { vm.clearError() },
                                onSignOut = {
                                    tabManager.wipeWork()
                                    vm.logout()
                                },
                                onOpenPartners = { showPartners = true },
                                onOpenChat = { openChatRequest.value = true },
                                onOpenNotifications = { showNotifications = true },
                                onOpenSettings = { showAccountSheet = true },
                                onOpenMusic = {
                                    if (player.isRadio) {
                                        radioOnParty = false
                                        showRadio = true
                                    } else {
                                        showMusic = true
                                    }
                                },
                                onHome = { mainTab = com.agani.syncup.home.MainTab.HOME },
                                onOpenYou = { showAccountSheet = true },
                                onOpenSiteSettings = { showSiteSettings = true },
                                onOpenLibrary = { libraryPage = it },
                                onRefreshLinks = {
                                    if (loggedIn) runFullRefresh(silent = false)
                                    else lifecycleScope.launch { com.agani.syncup.browser.GeneralLinks.refresh(spinner = true) }
                                },
                                backToHome = true,
                                linkIsStart = com.agani.syncup.home.HomePrefs.opensLink,
                            ),
                        )
                    }
                    AppScreen.Tools -> when (toolsPage) {
                        com.agani.syncup.tools.ToolsPage.VIDEOS -> com.agani.syncup.video.VideoLibraryScreen(
                            onBack = {
                                videoPartyTab = false
                                toolsPage = null
                            },
                            startWith = watchTogether.value,
                            onStartWithUsed = { watchTogether.value = null },
                            partyTab = videoPartyTab,
                        )
                        com.agani.syncup.tools.ToolsPage.CHANNELS -> com.agani.syncup.video.ChannelsHomeScreen(
                            onBack = { toolsPage = null },
                            prefill = channelPrefill.value,
                            onPrefillUsed = { channelPrefill.value = null },
                        )
                        com.agani.syncup.tools.ToolsPage.GROUP -> com.agani.syncup.group.GroupModeScreen(
                            onBack = { toolsPage = null },
                            // Start or join with music: Radio → Party (it lists every group nearby too).
                            onMusic = {
                                toolsPage = null
                                radioOnParty = true
                                showRadio = true
                            },
                            onWatch = {
                                videoPartyTab = true
                                toolsPage = com.agani.syncup.tools.ToolsPage.VIDEOS
                            },
                        )
                        com.agani.syncup.tools.ToolsPage.WALKIE -> com.agani.syncup.walkie.WalkieScreen(
                            onBack = { toolsPage = null },
                        )
                        com.agani.syncup.tools.ToolsPage.SENSORS -> com.agani.syncup.sensors.SensorsScreen(
                            onBack = { toolsPage = null },
                        )
                        com.agani.syncup.tools.ToolsPage.CALENDAR -> com.agani.syncup.calendar.CalendarScreen(
                            signedIn = loggedIn,
                            onBack = { toolsPage = null },
                            onSignIn = {
                                toolsPage = null
                                showLogin = true
                            },
                            openTaskId = calendarTask,
                            onOpenTaskUsed = { calendarTask = null },
                        )
                        com.agani.syncup.tools.ToolsPage.DECIDE -> com.agani.syncup.decide.DecideScreen(
                            onBack = { toolsPage = null },
                            onOpenGroup = { toolsPage = com.agani.syncup.tools.ToolsPage.GROUP },
                        )
                        com.agani.syncup.tools.ToolsPage.SHOPPING -> com.agani.syncup.shopping.ShoppingScreen(onBack = { toolsPage = null })
                        com.agani.syncup.tools.ToolsPage.CLOUDINARY -> com.agani.syncup.cloud.CloudinaryScreen(
                            onBack = { toolsPage = null },
                            myFiles = loggedIn && state.user?.hasCloudinary == true,
                            sharedFiles = radioAvailable,
                        )
                        com.agani.syncup.tools.ToolsPage.FOREST -> com.agani.syncup.forest.ForestScreen(onBack = { toolsPage = null })
                        com.agani.syncup.tools.ToolsPage.WATER -> com.agani.syncup.wellbeing.WaterScreen(onBack = { toolsPage = null })
                        com.agani.syncup.tools.ToolsPage.STEPS -> com.agani.syncup.wellbeing.StepsScreen(onBack = { toolsPage = null })
                        com.agani.syncup.tools.ToolsPage.HABITS -> com.agani.syncup.wellbeing.HabitsScreen(onBack = { toolsPage = null })
                        com.agani.syncup.tools.ToolsPage.BREAKS -> com.agani.syncup.wellbeing.BreaksScreen(
                            onBack = { toolsPage = null }, start = toolArg, onStartUsed = { toolArg = null },
                        )
                        com.agani.syncup.tools.ToolsPage.SLEEP -> com.agani.syncup.wellbeing.SleepScreen(
                            onBack = { toolsPage = null }, start = toolArg, onStartUsed = { toolArg = null },
                        )
                        com.agani.syncup.tools.ToolsPage.MOOD -> com.agani.syncup.wellbeing.MoodScreen(
                            onBack = { toolsPage = null }, start = toolArg, onStartUsed = { toolArg = null },
                        )
                        com.agani.syncup.tools.ToolsPage.CYCLE -> com.agani.syncup.wellbeing.CycleScreen(
                            onBack = { toolsPage = null }, start = toolArg, onStartUsed = { toolArg = null },
                        )
                        com.agani.syncup.tools.ToolsPage.PESU -> com.agani.syncup.pesu.PesuScreen(
                            onBack = { toolsPage = null }, start = toolArg, onStartUsed = { toolArg = null },
                            // "SyncUp Support" among Talk's chats = the chat with admin (signed in, chat on). Support agents
                            // (accounts the admin assigned to answer chats) don't get it in Talk — they keep their inbox.
                            support = if (loggedIn && chatEnabled && state.user?.chatAgent != true) com.agani.syncup.pesu.TalkSupport(state.chatUnread) else null,
                            onOpenSupport = { openChatRequest.value = true },
                            onSignIn = if (loggedIn) null else ({ showLogin = true }),
                        )
                        com.agani.syncup.tools.ToolsPage.REMOTE -> com.agani.syncup.devices.DevicesScreen(onBack = { toolsPage = null })
                        com.agani.syncup.tools.ToolsPage.PEOPLE -> com.agani.syncup.people.PeopleScreen(
                            signedIn = loggedIn,
                            onBack = {
                                toolsPage = null
                                if (peopleFromSettings) showAccountSheet = true
                                peopleFromSettings = false
                            },
                            onSignIn = {
                                toolsPage = null
                                showLogin = true
                            },
                            start = toolArg, onStartUsed = { toolArg = null },
                        )
                        com.agani.syncup.tools.ToolsPage.QUICK_SHARE -> com.agani.syncup.quickshare.QuickShareScreen(
                            onBack = { toolsPage = null },
                            onOpenDownloads = { libraryPage = LibraryPage.DOWNLOADS },
                            onOpenLink = { url ->
                                // A link that arrived as text: a new Normal tab.
                                toolsPage = null
                                mainTab = com.agani.syncup.home.MainTab.BROWSE
                                tabManager.newTab(Section.NORMAL, url)
                            },
                        )
                        else -> LaunchedEffect(Unit) { toolsPage = null }
                    }
                    AppScreen.Library -> if (libraryPage == LibraryPage.DOWNLOADS) {
                        com.agani.syncup.downloads.DownloadsScreen(
                            link = downloadLink.value,
                            onLinkUsed = { downloadLink.value = null },
                            onBack = { libraryPage = null },
                        )
                    } else LibraryScreen(
                        page = libraryPage ?: LibraryPage.HISTORY,
                        db = browserDb,
                        onOpen = { url ->
                            libraryPage = null
                            mainTab = com.agani.syncup.home.MainTab.BROWSE
                            val t = tabManager.activeTab(Section.NORMAL)
                            if (tabManager.section == Section.NORMAL && t != null && t.isHome) tabManager.load(t, url)
                            else tabManager.newTab(Section.NORMAL, url)
                        },
                        onBack = { libraryPage = null },
                    )
                }
            }
            // The group, whatever screen is open: join requests, "switched to…", ended, notes.
            com.agani.syncup.group.GroupOverlays()
            // Sign-in from Home, You or a tool (the browser shows its own sheet).
            if (showLogin && !loggedIn && booted && screen != AppScreen.Browser) {
                com.agani.syncup.ui.theme.ModalBottomSheet(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLowest,
                    onDismissRequest = {
                        vm.clearError()
                        showLogin = false
                    },
                    sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
                ) {
                    com.agani.syncup.browser.SignInSheet(
                        form = authForm,
                        loading = state.loading,
                        error = state.error,
                        supportEmail = supportEmail,
                        supportPhone = supportPhone,
                        signupEnabled = signupEnabled,
                        privacyUrl = privacyUrl,
                        onLogin = { mode, login, password -> vm.login(mode, login.trim(), password) },
                        onSignup = { name, email, phone, password, dob -> vm.signup(name, email, phone, password, dob) },
                        onClearError = { vm.clearError() },
                    )
                }
            }
        }

        // SyncUp Live: what my other devices send here, and the admin's banner — over every page.
        val openFromLive: (String) -> Unit = { url ->
            toolsPage = null
            libraryPage = null
            mainTab = com.agani.syncup.home.MainTab.BROWSE
            tabManager.newTab(Section.NORMAL, url)
        }
        com.agani.syncup.devices.IncomingFromDevice(onOpenUrl = openFromLive)
        com.agani.syncup.devices.LiveBannerCard(
            onOpenUrl = openFromLive,
            modifier = Modifier.statusBarsPadding(),
        )
    }

    private fun promptBiometric(onSuccess: () -> Unit) {
        val canAuth = BiometricManager.from(this).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK,
        )
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) return
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock SyncUp")
            .setSubtitle("Use your fingerprint or face")
            .setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK,
            )
            .build()
        prompt.authenticate(info)
    }

    @Composable
    private fun RequestNotificationPermission(onceOnly: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        LaunchedEffect(Unit) {
            val granted = ContextCompat.checkSelfPermission(
                this@MainActivity, Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) return@LaunchedEffect
            val prefs = getSharedPreferences("browser_settings", MODE_PRIVATE)
            if (onceOnly && prefs.getBoolean("notif_asked", false)) return@LaunchedEffect
            prefs.edit().putBoolean("notif_asked", true).apply()
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /**
     * Android never lets an app put its tile into Quick Settings by itself, so on the first launch
     * (after install, or after the update that brought the tile) we show Android's own one-tap
     * "Add tile?" popup — once. Waits until any other system question (notifications) is answered.
     */
    @Composable
    private fun OfferSyncUpShareTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        LaunchedEffect(Unit) {
            val qs = com.agani.syncup.quickshare.QuickShare
            qs.init(this@MainActivity)
            val tile = com.agani.syncup.quickshare.SyncUpShareTileService
            if (qs.tileAdded || qs.tileOffered(this@MainActivity) || tile.isTurnedOff(this@MainActivity)) return@LaunchedEffect
            delay(1500)
            // A system dialog (e.g. the notification question) takes our window's focus — wait it out.
            withTimeoutOrNull(60_000) { while (!hasWindowFocus()) delay(300) } ?: return@LaunchedEffect
            delay(700)
            if (!hasWindowFocus()) return@LaunchedEffect
            qs.markTileOffered(this@MainActivity)
            tile.askToAdd(this@MainActivity) {}
        }
    }

    companion object {
        /** Intent extra: when true, MainActivity opens the chat screen (used by chat push taps). */
        const val EXTRA_OPEN_CHAT = "extra_open_chat"
        /** With [EXTRA_OPEN_CHAT], for support agents: the account whose chat to open. */
        const val EXTRA_CHAT_WITH = "extra_chat_with"
        /** A link tapped in another app (OpenLinkActivity): open it in a new Normal tab. */
        const val EXTRA_OPEN_LINK = "extra_open_link"

        /** Intent extra: when true, MainActivity opens the Music player (media-notification tap). */
        const val EXTRA_OPEN_MUSIC = "extra_open_music"

        /** Intent extra: when true, MainActivity opens Tools → Walkie Talkie (its notification tap). */
        const val EXTRA_OPEN_WALKIE = "extra_open_walkie"

        /** A Calendar reminder's tap: the to-do's id. */
        const val EXTRA_OPEN_CALENDAR = "extra_open_calendar"
        /** Open a tool from its notification: a ToolsPage name, plus [EXTRA_TOOL_ARG] for it. */
        const val EXTRA_OPEN_TOOL = "extra_open_tool"
        const val EXTRA_TOOL_ARG = "extra_tool_arg"
        const val EXTRA_SHORTCUT = "extra_shortcut"

        /** Intent extra: when true, MainActivity opens what the group is doing now (the group's notification). */
        const val EXTRA_OPEN_GROUP = "extra_open_group"

        /** Intent extra: when true, MainActivity opens "Switch the group to…" (the group notification's Switch, host). */
        const val EXTRA_GROUP_SWITCH = "extra_group_switch"

        /** Intent extra: when true, MainActivity opens Tools → Video player → Watch Party (its card). */
        const val EXTRA_OPEN_WATCH_PARTY = "extra_open_watch_party"

        /** Intent extras: "Watch together" in the Video player — start a Watch Party with this video from here. */
        const val EXTRA_WATCH_TOGETHER_URI = "extra_watch_together_uri"
        const val EXTRA_WATCH_TOGETHER_TITLE = "extra_watch_together_title"
        const val EXTRA_WATCH_TOGETHER_POS = "extra_watch_together_pos"

        /** Intent extra: when true, MainActivity opens Radio → Party (the party's notification tap). */
        const val EXTRA_OPEN_PARTY = "extra_open_party"

        /** Intent extra: when true, MainActivity opens the Download Manager (download notification tap). */
        const val EXTRA_OPEN_DOWNLOADS = "extra_open_downloads"

        /** Intent extra: a link shared to SyncUp to download (opens Downloads → Add link with it). */
        const val EXTRA_DOWNLOAD_LINK = "extra_download_link"

        /** Intent extra: id of a partner verification prompt to open (used by action push taps). */
        const val EXTRA_ACTION_ID = "extra_action_id"

        /** Intent extra / FCM data key: "normal" = open the push link in a Normal tab (broadcasts). */
        const val EXTRA_OPEN_IN = "open_in"

        /** Intent extra: open the Partners page (a partner added this user). */
        const val EXTRA_OPEN_PARTNERS = "extra_open_partners"

        /** Intent extra: open Tools → SyncUp Share (files to send, if any, ride in the ClipData). */
        const val EXTRA_QUICK_SHARE = "extra_quick_share"

        /** A tapped push's Push Log id — the same key as the push's own data, so both paths match. */
        const val EXTRA_LOG_ID = "log_id"

        /** With [EXTRA_QUICK_SHARE], from the Quick Settings tile: start Receive right away. */
        const val EXTRA_QUICK_SHARE_RECEIVE = "extra_quick_share_receive"
        /** With [EXTRA_QUICK_SHARE]: text shared in from another app — open Send text with it. */
        const val EXTRA_QUICK_SHARE_TEXT = "extra_quick_share_text"
    }
}
