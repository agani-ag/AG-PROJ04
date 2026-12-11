package com.agani.syncup.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Links in chats (user, 11 Dec 2026 — every chat, the chat with admin too): a picture / GIF / video / audio link shows
 * a card with "Tap to load" (nothing is fetched before the tap); any other link stays as it is (tappable, opens in
 * SyncUp's browser) with a "Show link info" button — the page's own name, or what kind of link it is. All from the
 * phone; nothing goes through our server.
 */

/** What a link's file ending says it is: "image", "gif", "video", "audio" — or null. */
fun linkMediaKind(url: String): String? {
    val path = runCatching { android.net.Uri.parse(url).path }.getOrNull().orEmpty().lowercase()
    val ext = path.substringAfterLast('.', "").take(5)
    return when (ext) {
        "jpg", "jpeg", "png", "webp", "bmp", "heic", "heif", "avif" -> "image"
        "gif" -> "gif"
        "mp4", "webm", "mov", "m4v", "3gp", "mkv" -> "video"
        "mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac" -> "audio"
        else -> null
    }
}

/** What "Show link info" found: the page's name (if it has one), what kind of link it is, and — a file — its kind. */
data class LinkInfo(val title: String?, val kind: String, val media: String? = null)

/** Sites like Wikimedia refuse plain app requests (403): pictures, GIFs and link looks go out as a phone browser. */
const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

object LinkInfos {
    /** url → what was found (this run only). */
    val found = mutableStateMapOf<String, LinkInfo>()

    private val http by lazy {
        okhttp3.OkHttpClient.Builder().connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(12, java.util.concurrent.TimeUnit.SECONDS).followRedirects(true).build()
    }
    private const val MOST = 256 * 1024
    private const val UA = BROWSER_UA

    /** Look the link up: a HEAD first (what it is), then the start of the page (its name) — at most 256 KB. */
    suspend fun look(url: String): LinkInfo = withContext(Dispatchers.IO) {
        found[url]?.let { return@withContext it }
        val byHost = kindOf(url, null)
        val info = runCatching {
            var type = runCatching {
                http.newCall(okhttp3.Request.Builder().url(url).head().header("User-Agent", UA).build()).execute().use { it.header("Content-Type") }
            }.getOrNull().orEmpty().lowercase()
            val media = mediaOf(type)
            if (media != null) return@runCatching LinkInfo(null, kindOf(url, type), media)
            var title: String? = null
            http.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", UA).header("Range", "bytes=0-${MOST - 1}").build()).execute().use { r ->
                if (type.isBlank()) type = r.header("Content-Type").orEmpty().lowercase()
                mediaOf(type)?.let { return@runCatching LinkInfo(null, kindOf(url, type), it) }
                if (type.isBlank() || "html" in type) {
                    val bytes = r.body?.byteStream()?.use { readUpTo(it, MOST) } ?: ByteArray(0)
                    title = titleOf(String(bytes, Charsets.UTF_8))
                }
            }
            LinkInfo(title, kindOf(url, type))
        }.getOrElse { LinkInfo(null, byHost) }
        found[url] = info
        info
    }

    private fun readUpTo(input: java.io.InputStream, most: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < most) {
            val n = input.read(buf, 0, minOf(buf.size, most - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun mediaOf(type: String): String? = when {
        type.startsWith("image/gif") -> "gif"
        type.startsWith("image/") -> "image"
        type.startsWith("video/") -> "video"
        type.startsWith("audio/") -> "audio"
        else -> null
    }

    /** og:title, else twitter:title, else <title> — tidied, at most 160 letters. */
    private fun titleOf(html: String): String? {
        fun meta(name: String): String? = Regex("""<meta[^>]+(?:property|name)\s*=\s*["']$name["'][^>]*>""", RegexOption.IGNORE_CASE).find(html)?.value
            ?.let { Regex("""content\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
        val raw = meta("og:title") ?: meta("twitter:title")
            ?: Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)?.groupValues?.get(1)
        val t = raw?.let { android.text.Html.fromHtml(it, android.text.Html.FROM_HTML_MODE_LEGACY).toString() }?.replace(Regex("\\s+"), " ")?.trim()
        return t?.takeIf { it.isNotBlank() }?.take(160)
    }

    /** What kind of link, in words, when the page has no name: "YouTube video", "PDF document", "Web page"… */
    fun kindOf(url: String, type: String?): String {
        val u = runCatching { android.net.Uri.parse(url) }.getOrNull()
        val host = u?.host.orEmpty().lowercase().removePrefix("www.").removePrefix("m.")
        val path = u?.path.orEmpty().lowercase()
        return when {
            type?.contains("pdf") == true || path.endsWith(".pdf") -> "PDF document"
            host == "youtu.be" || host.endsWith("youtube.com") -> if ("/shorts/" in path) "YouTube Short" else "YouTube video"
            host.endsWith("instagram.com") -> if ("/reel" in path) "Instagram reel" else "Instagram post"
            host.endsWith("facebook.com") || host == "fb.watch" -> "Facebook post"
            host == "x.com" || host.endsWith("twitter.com") -> "Post on X"
            host == "maps.app.goo.gl" || host.startsWith("maps.google.") || (host.startsWith("google.") && path.startsWith("/maps")) -> "Map location"
            host == "drive.google.com" -> "Google Drive file"
            host == "docs.google.com" -> when {
                "/spreadsheets" in path -> "Google Sheet"
                "/presentation" in path -> "Google Slides"
                "/forms" in path -> "Google Form"
                else -> "Google Doc"
            }
            host == "wa.me" || host.endsWith("whatsapp.com") -> "WhatsApp link"
            host == "t.me" -> "Telegram link"
            host.endsWith("spotify.com") -> "Spotify link"
            host.endsWith("giphy.com") -> "GIPHY GIF"
            host.endsWith("tenor.com") -> "Tenor GIF"
            host.endsWith("play.google.com") -> "Play Store app"
            host.endsWith("amazon.in") || host.endsWith("amazon.com") || host == "amzn.to" || host == "amzn.in" -> "Amazon product"
            type?.startsWith("image/") == true -> "Picture"
            type?.startsWith("video/") == true -> "Video"
            type?.startsWith("audio/") == true -> "Audio"
            type != null && (type.contains("zip") || type.contains("octet-stream")) -> "File download"
            else -> "Web page"
        }
    }
}

/** The host of [url] for a card ("example.com"). */
fun linkHost(url: String): String = runCatching { android.net.Uri.parse(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")

/**
 * Under a message with a link (its first link): a media card ("Tap to load") or "Show link info". [onOpen]: open the
 * link in SyncUp's browser; [onPicture]: a loaded picture tapped (full screen); [onVideo]: play a video link.
 */
@Composable
fun LinkCard(text: String, fg: Color, onOpen: (String) -> Unit, onPicture: (String) -> Unit, onVideo: (String) -> Unit) {
    val url = remember(text) { firstLink(text) } ?: return
    val scope = rememberCoroutineScope()
    val info = LinkInfos.found[url]
    val media = linkMediaKind(url) ?: info?.media
    var load by remember(url) { mutableStateOf(false) }
    var looking by remember(url) { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(12.dp)
    val cardMod = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp).width(250.dp).clip(cardShape).background(fg.copy(alpha = .10f))
    when {
        media != null && load -> when (media) {
            "gif" -> AnimatedGif(url, cardMod.aspectRatio(1.3f).clickable { onPicture(url) })
            "image" -> AsyncImage(model = browserImage(androidx.compose.ui.platform.LocalContext.current, url), contentDescription = "Picture from the link", contentScale = ContentScale.Crop,
                modifier = cardMod.aspectRatio(1.3f).clickable { onPicture(url) })
            "video" -> Box(cardMod.aspectRatio(16f / 9).background(Color.Black).clickable { onVideo(url) }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PlayArrow, "Play the video", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Text(linkHost(url), color = Color.White.copy(alpha = .8f), fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
            else -> {
                val on = com.agani.syncup.pesu.VoicePlayer.playing == url
                Row(verticalAlignment = Alignment.CenterVertically, modifier = cardMod.clickable { com.agani.syncup.pesu.VoicePlayer.toggle(url) }.padding(10.dp)) {
                    Icon(if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (on) "Stop" else "Play", tint = fg, modifier = Modifier.size(28.dp))
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(fileName(url) ?: "Audio", color = fg, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(linkHost(url), color = fg.copy(alpha = .7f), fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
        media != null -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = cardMod.clickable(onClickLabel = "Load it") { load = true }.padding(10.dp),
        ) {
            Icon(when (media) { "video" -> Icons.Rounded.Movie; "audio" -> Icons.Rounded.AudioFile; else -> Icons.Rounded.Image }, null, tint = fg, modifier = Modifier.size(28.dp))
            Column(Modifier.padding(start = 10.dp)) {
                Text(when (media) { "gif" -> "GIF"; "video" -> "Video"; "audio" -> "Audio"; else -> "Picture" } + " · Tap to load",
                    color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(linkHost(url), color = fg.copy(alpha = .7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        info != null -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = cardMod.clickable(onClickLabel = "Open the link") { onOpen(url) }.padding(10.dp),
        ) {
            Icon(Icons.Rounded.Language, null, tint = fg, modifier = Modifier.size(24.dp))
            Column(Modifier.padding(start = 10.dp)) {
                Text(info.title ?: info.kind, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(info.kind.takeIf { info.title != null }, linkHost(url)).joinToString(" · "),
                    color = fg.copy(alpha = .7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        else -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp).clip(RoundedCornerShape(14.dp))
                .clickable(enabled = !looking, onClickLabel = "Show link info") {
                    looking = true
                    scope.launch { LinkInfos.look(url); looking = false }
                }.padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            if (looking) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = fg)
            else Icon(Icons.Rounded.Info, null, tint = fg.copy(alpha = .8f), modifier = Modifier.size(16.dp))
            Text(if (looking) "Looking…" else "Show link info", color = fg.copy(alpha = .85f), fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

private fun fileName(url: String): String? =
    runCatching { android.net.Uri.parse(url).lastPathSegment }.getOrNull()?.takeIf { it.isNotBlank() }?.let { android.net.Uri.decode(it) }

/** A Coil request that looks like the phone's browser (some sites refuse anything else); [referer] = the page it was on. */
fun browserImage(context: android.content.Context, url: String, userAgent: String = "", referer: String = ""): coil.request.ImageRequest =
    coil.request.ImageRequest.Builder(context).data(url)
        .addHeader("User-Agent", userAgent.ifBlank { BROWSER_UA })
        .apply { if (referer.isNotBlank()) addHeader("Referer", referer) }
        .crossfade(true).build()
