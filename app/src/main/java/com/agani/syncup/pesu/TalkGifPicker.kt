package com.agani.syncup.pesu

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RemoveModerator
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.agani.syncup.browser.AdBlocker
import com.agani.syncup.browser.BrowserSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** The GIF sites, in the order tried: when one doesn't open (a network blocking it), the next opens by itself. */
private enum class GifSite(val label: String, val home: String, val host: String) {
    GIPHY("Giphy", "https://giphy.com/", "giphy.com"),
    TENOR("Tenor", "https://tenor.com/", "tenor.com"),
    // The spare (user, 11 Dec 2026): for networks that block both Giphy and Tenor.
    GIFER("Gifer", "https://gifer.com/en/", "gifer.com");

    fun owns(url: String?): Boolean {
        val h = android.net.Uri.parse(url.orEmpty()).host.orEmpty().lowercase()
        return h == host || h.endsWith(".$host")
    }

    companion object {
        fun of(url: String?): GifSite? = entries.firstOrNull { it.owns(url) }
    }
}

/**
 * 📎 → GIF (user, 11 Dec 2026): Giphy, Tenor or Gifer on a screen of its own, over the chat — never one of the
 * browser's tabs. Tap a GIF → its MP4 (or the GIF, made MP4 by the server) goes to [target] and the screen closes.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GifPickScreen(target: TalkTarget, onClose: () -> Unit, caption: String = "", replyTo: Long? = null, onSent: () -> Unit = {}) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var web by remember { mutableStateOf<WebView?>(null) }
    var site by remember { mutableStateOf(GifSite.GIPHY) }
    // Moving on to the next site by itself — until the user picks one from the menu.
    var auto by remember { mutableStateOf(true) }
    var siteMenu by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    // The site that has shown pictures: it works, so a search of its own that finds nothing isn't "didn't open".
    var seen by remember { mutableStateOf<GifSite?>(null) }
    var picked by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    // The shield in the top bar (user, 1 Jan 2027): on every time this opens, unless "Block ads" is off in Settings; off = this time only.
    var blockAds by remember { mutableStateOf(BrowserSettings.blockAds) }

    fun open(s: GifSite) {
        site = s
        failed = false
        picked = null
        web?.loadUrl(s.home)
    }

    // The page didn't open: the next site, else the note.
    fun didNotOpen(url: String?) {
        if (!site.owns(url) || failed) return
        val next = GifSite.entries.getOrNull(site.ordinal + 1)
        if (auto && next != null) {
            note = "${site.label} didn't open here — showing ${next.label}"
            web?.stopLoading()
            open(next)
        } else {
            failed = true
            loading = false
        }
    }

    // A page can open and still be empty (its script refused: Gifer, 1 Jan 2027). No picture after a while = it didn't open.
    LaunchedEffect(site, loading) {
        if (loading || failed || seen == site) return@LaunchedEffect
        repeat(12) {
            delay(1_000)
            if (web?.let { showsPictures(it) } == true) { seen = site; return@LaunchedEffect }
        }
        didNotOpen(web?.url)
    }

    fun leaveGifPage() {
        val w = web ?: return
        if (TalkGifPick.isGifPage(w.url.orEmpty()) && w.canGoBack()) w.goBack()
    }

    // A GIF tapped: no versions to choose (user, 11 Dec 2026) — its MP4 goes (same look, far smaller), then close.
    fun onGifPage(url: String) {
        if (picked == url) return
        picked = url
        note = null
        scope.launch {
            val id = TalkSend.giphyId(url)
            val giferId = TalkSend.giferId(url)
            val versions = if (id != null) TalkSend.giphyVersions(id) else if (giferId != null) TalkSend.giferVersions(giferId) else {
                // Tenor: its page's own list of versions; else the files the page shows (a moment to fill in).
                TalkSend.tenorPageVersions(url).ifEmpty {
                    var found = emptyList<GifVersion>()
                    for (attempt in 0 until 4) {
                        found = web?.let { tenorFiles(it) }.orEmpty()
                        if (found.isNotEmpty()) break
                        delay(800)
                    }
                    TalkSend.sized(found)
                }
            }
            if (picked != url) return@launch
            val v = TalkSend.bestFit(versions)
            if (v == null) {
                picked = null
                note = if (versions.isEmpty()) "Couldn't get that GIF. Try another one." else "That GIF is too big to send. Try another one."
                leaveGifPage()
                return@launch
            }
            val ua = web?.settings?.userAgentString.orEmpty()
            TalkSend.send(context, listOf(v.toItem(com.agani.syncup.downloads.DownloadRequest(v.url, userAgent = ua, referer = url))), listOf(target),
                asLink = false, caption = caption, replyTo = replyTo)
            onSent()
            onClose()
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false, decorFitsSystemWindows = false),
    ) {
        BackHandler {
            val w = web
            // The sites that didn't open are in its history too: nothing to go back to from the note.
            if (w != null && w.canGoBack() && !failed) w.goBack() else onClose()
        }
        Surface(Modifier.fillMaxSize(), color = cs.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close") }
                    Column(Modifier.weight(1f)) {
                        Text("Send a GIF to ${target.title}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (caption.isNotBlank()) "With: \"${caption.trim().take(40)}\"" else "Tap a GIF to pick it", fontSize = 12.5.sp,
                            color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = {
                        blockAds = !blockAds
                        note = if (blockAds) "Ads are blocked" else "Ads are allowed this time"
                        if (!failed) web?.reload()
                    }) {
                        Icon(if (blockAds) Icons.Rounded.Shield else Icons.Rounded.RemoveModerator,
                            if (blockAds) "Ads are blocked. Allow them this time" else "Ads are allowed. Block them",
                            tint = if (blockAds) cs.primary else cs.onSurfaceVariant)
                    }
                    Box {
                        TextButton(onClick = { siteMenu = true }) {
                            Text(site.label)
                            Icon(Icons.Rounded.ArrowDropDown, "Choose the GIF site")
                        }
                        DropdownMenu(expanded = siteMenu, onDismissRequest = { siteMenu = false }) {
                            GifSite.entries.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text(s.label) },
                                    trailingIcon = { if (s == site) Icon(Icons.Rounded.Check, null) },
                                    onClick = { siteMenu = false; auto = false; open(s) },
                                )
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.mediaPlaybackRequiresUserGesture = false
                                webViewClient = object : WebViewClient() {
                                    // With a DNS on (Settings → DNS), pages go through SyncUp's own proxy, which asks each page
                                    // who it is. Unanswered, every GIF site failed (OnePlus 5, 1 Jan 2027). The default profile, like Normal tabs.
                                    override fun onReceivedHttpAuthRequest(view: WebView?, handler: android.webkit.HttpAuthHandler?, host: String?, realm: String?) {
                                        if (handler != null && com.agani.syncup.dns.DnsServices.answerProxyAuth(handler, host, realm, "normal")) return
                                        super.onReceivedHttpAuthRequest(view, handler, host, realm)
                                    }

                                    // The page's site, for the ad blocker. WebView's own threads read it.
                                    @Volatile private var pageHost = ""

                                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                        val url = request.url.toString()
                                        if (request.isForMainFrame) {
                                            pageHost = request.url.host.orEmpty().lowercase()
                                            return null
                                        }
                                        TalkSend.giferFile(ctx, url, request.requestHeaders?.get("User-Agent"))?.let { return it }
                                        // Ads: the browser's own blocker (user, 1 Jan 2027: they covered Gifer's page).
                                        val accept = request.requestHeaders?.entries?.firstOrNull { it.key.equals("Accept", ignoreCase = true) }?.value
                                        if (blockAds && AdBlocker.shouldBlock(url, pageHost, accept)) {
                                            AdBlocker.counted()
                                            return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
                                        }
                                        return null
                                    }

                                    private fun hideAds(view: WebView, url: String?) {
                                        if (blockAds) AdBlocker.hideAdsJs(android.net.Uri.parse(url.orEmpty()).host.orEmpty().lowercase())?.let { view.evaluateJavascript(it, null) }
                                    }

                                    override fun onPageCommitVisible(view: WebView, url: String?) = hideAds(view, url)

                                    // "Didn't open" stays until another try: the browser's own error page also starts as a page.
                                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { loading = !failed }
                                    override fun onPageFinished(view: WebView, url: String?) { loading = false; hideAds(view, url) }
                                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                        val u = url.orEmpty()
                                        GifSite.of(u)?.let { site = it }
                                        if (TalkGifPick.isGifPage(u)) onGifPage(u) else picked = null
                                    }
                                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                        if (request.isForMainFrame) didNotOpen(request.url.toString())
                                    }
                                    // A network that swaps the site's certificate (office filters): never let it through — say it didn't open.
                                    override fun onReceivedSslError(view: WebView, handler: android.webkit.SslErrorHandler, error: android.net.http.SslError) {
                                        handler.cancel()
                                        val host = android.net.Uri.parse(error.url.orEmpty()).host.orEmpty().lowercase().removePrefix("www.")
                                        if (host == site.host) didNotOpen(error.url)
                                    }
                                    // Links out of the GIF sites (ads, apps): not here.
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                        GifSite.of(request.url.toString()) == null
                                }
                                loadUrl(site.home)
                                web = this
                            }
                        },
                        // No page (blocked / offline): the empty WebView is hidden so only the note shows.
                        update = { it.visibility = if (failed) android.view.View.INVISIBLE else android.view.View.VISIBLE },
                        onRelease = { it.stopLoading(); it.destroy() },
                    )
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                    // Getting the tapped GIF ready: the page waits under a note.
                    if (picked != null) Surface(Modifier.fillMaxSize(), color = cs.scrim.copy(alpha = .45f)) {
                        Box(contentAlignment = Alignment.Center) {
                            Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), color = cs.surface) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                    Text("Getting the GIF…", modifier = Modifier.padding(start = 14.dp))
                                }
                            }
                        }
                    }
                    note?.let {
                        Surface(Modifier.align(Alignment.BottomCenter).padding(16.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                            color = cs.inverseSurface) {
                            Text(it, color = cs.inverseOnSurface, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                        }
                        LaunchedEffect(it) { delay(3_000); note = null }
                    }
                    if (failed) Surface(Modifier.fillMaxSize(), color = cs.surface) {
                        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            // Tried them all by itself → about all of them; a site picked from the menu → about that one.
                            val all = auto && site == GifSite.entries.last()
                            Text(if (all) "No GIF site opened" else "${site.label} didn't open", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (all) "Giphy, Tenor and Gifer were all tried. Check the internet, or this network may block them."
                                else "Check the internet, or this network may block it. Other sites are in the menu above.",
                                color = cs.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
                            Button(onClick = { if (all) open(GifSite.GIPHY) else { failed = false; web?.reload() } }) { Text("Try again") }
                        }
                    }
                }
            }
        }
    }
}

/** Does the page show any picture of its own? Ads don't count: they sit in frames. */
private suspend fun showsPictures(web: WebView): Boolean {
    val js = "[].some.call(document.querySelectorAll('img,video,canvas'),function(e){return e.clientWidth>60&&e.clientHeight>40})"
    return suspendCancellableCoroutine<String?> { c -> web.evaluateJavascript(js) { if (c.isActive) c.resume(it) } } == "true"
}

/** A Tenor GIF page's own files: its share tags and the GIF / video it shows (never guessed). */
private suspend fun tenorFiles(web: WebView): List<GifVersion> {
    val js = """(function(){var o=[];document.querySelectorAll('meta[property^="og:"],meta[name^="twitter:"],meta[itemprop="contentUrl"]').forEach(function(m){o.push(m.content||'')});
        document.querySelectorAll('video source,video,img').forEach(function(e){o.push(e.src||e.currentSrc||'')});return JSON.stringify(o);})()"""
    val raw = suspendCancellableCoroutine<String?> { c -> web.evaluateJavascript(js) { c.resume(it) } } ?: return emptyList()
    val list = runCatching {
        val inner = com.google.gson.JsonParser.parseString(raw).asString
        com.google.gson.JsonParser.parseString(inner).asJsonArray.map { it.asString }
    }.getOrNull().orEmpty()
    return list.filter { it.startsWith("http") && it.contains("media") && it.contains("tenor.com") }
        .map { it.substringBefore('?') }
        .filter { it.endsWith(".gif") || it.endsWith(".mp4") || it.endsWith(".webp") }
        .distinct().take(6)
        .map { u ->
            when {
                u.endsWith(".mp4") -> GifVersion("MP4 · plays like a GIF", u, "video")
                u.endsWith(".webp") -> GifVersion("Animated WebP", u, "image")
                else -> GifVersion("GIF", u, "image")
            }
        }
}
