package com.agani.syncup.pesu

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agani.syncup.cloud.CloudHttp
import com.agani.syncup.cloud.UploadSource
import com.agani.syncup.data.ApiClient
import com.agani.syncup.downloads.DownloadRequest
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A chat to send to: a 1:1 chat or a group chat, with its name. */
data class TalkTarget(val chat: Long? = null, val group: Long? = null, val title: String = "")

/** One version of a GIF to pick from: its words, link, "image" (a .gif) or "video" (an MP4 that plays like a GIF), size. */
data class GifVersion(val label: String, val url: String, val kind: String, val bytes: Long = -1)

/** Something from a web page to send to Talk: its link, kind ("image", "video", "audio"), GIF or not, and how to fetch it. */
data class SendItem(val url: String, val kind: String, val gif: Boolean, val name: String, val request: DownloadRequest)

/**
 * Send to Talk from the browser (user, 11 Dec 2026). The file never stays on the phone: a public file is fetched by
 * Cloudinary itself (a signed upload with file = its link); otherwise the phone downloads it into its private cache,
 * uploads it and deletes the copy at once. Only Save puts a file in Downloads / the gallery.
 */
object TalkSend {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val http by lazy {
        okhttp3.OkHttpClient.Builder().connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()
    }
    const val GIF_MOST = 10L * 1024 * 1024

    /** What's going up right now ("Sending 2 of 3…"), or null. */
    var status by mutableStateOf<String?>(null)
        internal set

    /**
     * Send [items] to [targets] (the file, or with [asLink] just its link). Runs on after the sheet closes. [caption]: words
     * typed with it (user, 11 Dec 2026: any attachment can carry a message); [replyTo]: the message it answers.
     */
    fun send(context: Context, items: List<SendItem>, targets: List<TalkTarget>, asLink: Boolean, done: (() -> Unit)? = null,
             caption: String = "", replyTo: Long? = null) {
        val app = context.applicationContext
        scope.launch {
            var failed: String? = null
            items.forEachIndexed { i, item ->
                status = if (items.size > 1) "Sending ${i + 1} of ${items.size} to Talk…" else "Sending to Talk…"
                val err = runCatching {
                    if (asLink) {
                        targets.forEach { t -> post(app, t, JsonObject().apply { addProperty("text", item.url) }) }
                    } else {
                        val body = upload(app, item)
                        if (i == 0 && caption.isNotBlank()) body.addProperty("text", caption.trim())
                        if (i == 0 && replyTo != null) body.addProperty("reply_to", replyTo)
                        // The first chat gets the upload; the others the same file again (Forward — nothing goes up twice).
                        val first = targets.first()
                        val sent = post(app, first, body)
                        val rest = targets.drop(1)
                        if (rest.isNotEmpty() && sent != null) {
                            Pesu.forward(app, sent, first.chat, first.group, rest.mapNotNull { it.chat }, rest.mapNotNull { it.group })?.let { throw PesuException(it) }
                        }
                    }
                }.exceptionOrNull()?.let { it.message ?: "Couldn't send it." }
                if (err != null) failed = err
            }
            status = null
            Toast.makeText(app, failed ?: if (targets.size == 1) "Sent to ${targets.first().title}" else "Sent to ${targets.size} chats", Toast.LENGTH_LONG).show()
            Pesu.refreshSoon(app, 200)
            done?.invoke()
        }
    }

    /** The message body for [item]: uploaded by Cloudinary from its link, else through the phone's cache. */
    private suspend fun upload(context: Context, item: SendItem): JsonObject {
        val name = item.name.ifBlank { "file" }
        // A GIF picture goes up as a video: Cloudinary keeps it as a looping MP4 (user, 11 Dec 2026: saves space).
        val kind = if (item.gif && item.kind == "image") "video" else item.kind
        val signed = Pesu.call(context) { a, k ->
            ApiClient.service.pesuMedia(a, k, JsonObject().apply { addProperty("kind", kind); addProperty("name", name); if (item.gif) addProperty("gif", true) })
        }
        val most = if (item.gif) minOf(GIF_MOST, signed.maxBytes) else signed.maxBytes
        // 1) Public: Cloudinary fetches it itself — nothing comes down to the phone.
        val byLink = runCatching {
            withContext(Dispatchers.IO) { CloudHttp.postForm(signed.url, signed.params + ("file" to item.url)) }
        }.getOrNull()?.takeIf { it.optString("public_id").isNotBlank() }
        val result = byLink ?: run {
            // 2) Behind the site's cookies / referer: into the private cache, up, and the copy deleted.
            val tmp = withContext(Dispatchers.IO) { download(context, item.request, most) }
            try {
                val source = UploadSource.stream(context, name, mimeOf(item), tmp.length()) { tmp.inputStream() }
                CloudHttp.upload(signed.url, signed.params, source) {}
            } finally {
                tmp.delete()
            }
        }
        val bytes = result.optLong("bytes", 0)
        if (bytes > most) throw PesuException("That's too big to send (up to ${most / (1024 * 1024)} MB).")
        return JsonObject().apply {
            addProperty("text", "")
            add("media", JsonObject().apply {
                addProperty("kind", kind)
                if (item.gif) addProperty("gif", true)
                add("result", JsonParser.parseString(result.toString()))
            })
        }
    }

    private fun mimeOf(item: SendItem): String = when {
        item.kind == "video" -> "video/mp4"
        item.kind == "audio" -> "audio/mpeg"
        item.kind == "file" -> "application/octet-stream"
        item.gif -> "image/gif"
        else -> "image/jpeg"
    }

    /** [r] into the app's private cache (never the gallery), at most [most] bytes. */
    private fun download(context: Context, r: DownloadRequest, most: Long): File {
        val dir = File(context.cacheDir, "talk-send").apply { mkdirs() }
        val f = File.createTempFile("send", ".bin", dir)
        val req = okhttp3.Request.Builder().url(r.url).apply {
            if (r.userAgent.isNotBlank()) header("User-Agent", r.userAgent)
            if (r.referer.isNotBlank()) header("Referer", r.referer)
            r.cookies?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
        }.build()
        try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw PesuException("The site didn't let SyncUp fetch that file.")
                val body = resp.body ?: throw PesuException("Couldn't fetch that file.")
                body.byteStream().use { input ->
                    f.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > most) throw PesuException("That's too big to send (up to ${most / (1024 * 1024)} MB).")
                            out.write(buf, 0, n)
                        }
                    }
                }
            }
            return f
        } catch (e: Exception) {
            f.delete()
            throw e
        }
    }

    /** Post [body] to a chat or a group chat; the message as sent. */
    internal suspend fun post(context: Context, t: TalkTarget, body: JsonObject): PesuMessageDto? {
        if (t.group != null) {
            return groupPost(context, "pesu/groups/${t.group}/send", body).getAsJsonObject("message")
                ?.let { com.google.gson.Gson().fromJson(it, PesuMessageDto::class.java) }
        }
        return Pesu.call(context) { a, k -> ApiClient.service.pesuSend(a, k, t.chat!!, body) }.message
    }

    // ------------------------------------------------------------------------------------------- GIF versions
    /** A Giphy GIF's ID from any of its links: giphy.com/gifs/name-ID, media*.giphy.com/media/ID/…, i.giphy.com/ID.gif. */
    fun giphyId(url: String): String? {
        val u = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return null
        val host = u.host.orEmpty().lowercase()
        if (!host.endsWith("giphy.com")) return null
        val segs = u.pathSegments
        val id = when {
            segs.firstOrNull() == "gifs" || segs.firstOrNull() == "stickers" || segs.firstOrNull() == "clips" ->
                segs.getOrNull(1)?.substringAfterLast('-')
            "media" in segs -> segs.getOrNull(segs.indexOf("media") + 1)
            host.startsWith("i.") -> segs.lastOrNull()?.substringBeforeLast('.')
            else -> null
        }
        return id?.takeIf { it.length in 8..40 && it.all { c -> c.isLetterOrDigit() } }
    }

    /** A Giphy GIF's versions, from its ID (Giphy's own file names), with their sizes. */
    suspend fun giphyVersions(id: String): List<GifVersion> = sized(
        listOf(
            GifVersion("Original GIF", "https://media.giphy.com/media/$id/giphy.gif", "image"),
            GifVersion("MP4 · plays like a GIF", "https://media.giphy.com/media/$id/giphy.mp4", "video"),
            GifVersion("Smaller GIF", "https://media.giphy.com/media/$id/giphy-downsized.gif", "image"),
            GifVersion("Medium GIF (200 px)", "https://media.giphy.com/media/$id/200.gif", "image"),
            GifVersion("Small GIF (100 px)", "https://media.giphy.com/media/$id/100.gif", "image"),
        ),
    )

    /**
     * A Gifer GIF's ID from its page (gifer.com/en/ID) or file (i.gifer.com/ID.gif). Gifer is the spare GIF site for
     * when a network blocks Giphy and Tenor (user, 11 Dec 2026). Its IDs are short codes with a capital or digit
     * ("2GU"), which keeps its own words (gifs, top, search…) out.
     */
    fun giferId(url: String): String? {
        val u = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return null
        val host = u.host.orEmpty().lowercase()
        val segs = u.pathSegments
        val id = when {
            host == "i.gifer.com" -> segs.singleOrNull()?.substringBeforeLast('.')
            host == "gifer.com" || host == "www.gifer.com" -> segs.takeIf { it.size == 2 && it[0].length == 2 }?.get(1)
            else -> null
        }
        return id?.takeIf { it.length in 2..10 && it.all { c -> c.isLetterOrDigit() } && it.any { c -> c.isDigit() || c.isUpperCase() } }
    }

    /** A Gifer GIF's versions (its MP4 and GIF share the ID), with their sizes. */
    suspend fun giferVersions(id: String): List<GifVersion> = sized(
        listOf(
            GifVersion("MP4 · plays like a GIF", "https://i.gifer.com/$id.mp4", "video"),
            GifVersion("Original GIF", "https://i.gifer.com/$id.gif", "image"),
        ),
    )

    /**
     * Where a file of Gifer's page really is, or null for anything else. The page takes its script, styles and icons
     * from a delivery address which Gifer's own firewall refuses (403 since its update of 30 Dec 2026), and without
     * them it opens empty in every browser. gifer.com has the same files.
     */
    fun giferOwnFile(url: String): String? = url.takeIf { it.startsWith(GIFER_DELIVERY) }?.let { "https://gifer.com/" + it.removePrefix(GIFER_DELIVERY) }
    private const val GIFER_DELIVERY = "https://gifer.b-cdn.net/"

    // Its script is big (800 KB) and never changes under the same name: kept, so the next opening is quick.
    @Volatile private var giferHttp: okhttp3.OkHttpClient? = null
    private fun giferClient(context: Context): okhttp3.OkHttpClient = giferHttp ?: synchronized(this) {
        giferHttp ?: http.newBuilder().cache(okhttp3.Cache(java.io.File(context.cacheDir, "gifer_page"), 4L * 1024 * 1024)).build().also { giferHttp = it }
    }

    /** For the GIF screen's page: a Gifer file from where it really is ([giferOwnFile]); null = the page gets it itself. Waits: never on the main thread. */
    fun giferFile(context: Context, url: String, userAgent: String?): android.webkit.WebResourceResponse? {
        val from = giferOwnFile(url) ?: return null
        return runCatching {
            val r = giferClient(context.applicationContext).newCall(okhttp3.Request.Builder().url(from).header("User-Agent", userAgent ?: com.agani.syncup.ui.BROWSER_UA).build()).execute()
            val body = r.body
            if (!r.isSuccessful || body == null) { r.close(); return null }
            val type = body.contentType()
            // Its icon font is asked for from another address than the page's: the page must be told that's fine.
            android.webkit.WebResourceResponse(type?.let { "${it.type}/${it.subtype}" } ?: "application/octet-stream", type?.charset()?.name() ?: "utf-8",
                200, "OK", mapOf("Access-Control-Allow-Origin" to "*"), body.byteStream())
        }.getOrNull()
    }

    /** A Tenor GIF's versions: what its page says (share tags and the files it plays) — never guessed. */
    suspend fun tenorVersions(found: List<com.agani.syncup.browser.DetectedFile>): List<GifVersion> {
        val tenor = found.filter { it.gif && (it.url.contains("tenor.com") || it.url.contains("tenor.co")) }
        val list = (tenor.filter { it.meta } + tenor.filter { !it.meta }).distinctBy { it.url }.take(6).map { f ->
            val video = f.kind == com.agani.syncup.downloads.FileKind.VIDEO
            GifVersion(if (video) "MP4 · plays like a GIF" else if (f.url.endsWith(".webp")) "Animated WebP" else "GIF", f.url, if (video) "video" else "image")
        }
        return sized(list)
    }

    /**
     * A Tenor GIF's versions from its page as Tenor sends it (the page's own list: the GIF, medium, small, MP4) —
     * the in-app page fills in later, so it can't be read there.
     */
    suspend fun tenorPageVersions(pageUrl: String): List<GifVersion> = withContext(Dispatchers.IO) {
        val html = runCatching {
            http.newCall(okhttp3.Request.Builder().url(pageUrl).header("User-Agent", com.agani.syncup.ui.BROWSER_UA).build()).execute()
                .use { if (it.isSuccessful) it.body?.string() else null }
        }.getOrNull() ?: return@withContext emptyList()
        val main = Regex("""property="og:image" content="([^"]+)"""").find(html)?.groupValues?.get(1) ?: return@withContext emptyList()
        // The file name's ID part, without its 4-letter format code: every version of this GIF shares it.
        val id = main.substringBeforeLast('/').substringAfterLast('/').dropLast(4).takeIf { it.length >= 6 } ?: return@withContext emptyList()
        val found = Regex(""""(gif|mp4|mediumgif|tinygif)":\{"url":"([^"]+)"""").findAll(html)
            .map { it.groupValues[1] to it.groupValues[2].replace("\\u002F", "/") }
            .filter { (_, u) -> u.contains(id) }
            .distinctBy { it.first }.toMap()
        val order = listOf("gif" to "Original GIF", "mp4" to "MP4 · plays like a GIF", "mediumgif" to "Medium GIF", "tinygif" to "Small GIF")
        sized(order.mapNotNull { (k, label) -> found[k]?.let { GifVersion(label, it, if (k == "mp4") "video" else "image") } }
            .ifEmpty { listOf(GifVersion("Original GIF", main, "image")) })
    }

    /** Each version's size (a HEAD each); missing ones (404) dropped. */
    suspend fun sized(list: List<GifVersion>): List<GifVersion> = withContext(Dispatchers.IO) {
        list.mapNotNull { v ->
            val r = runCatching { http.newCall(okhttp3.Request.Builder().url(v.url).head().header("User-Agent", com.agani.syncup.ui.BROWSER_UA).build()).execute().use { it.code to (it.header("Content-Length")?.toLongOrNull() ?: -1L) } }.getOrNull()
            when {
                r == null -> v
                r.first == 404 || r.first == 403 -> null
                else -> v.copy(bytes = r.second)
            }
        }
    }

    /**
     * The version to send (user, 11 Dec 2026: every GIF goes as MP4 — it plays the same and is far smaller): the MP4
     * when there is one, else the biggest GIF that fits (the server turns that into MP4 too).
     */
    fun bestFit(list: List<GifVersion>): GifVersion? = list.firstOrNull { it.kind == "video" && it.bytes <= GIF_MOST }
        ?: list.firstOrNull { it.bytes in 1..GIF_MOST } ?: list.firstOrNull { it.bytes < 0 }
}

/** Giphy / Tenor pages, for 📎 → GIF's own picking screen (TalkGifPicker.kt). */
object TalkGifPick {
    /** Is [url] one GIF's own page (where a tap on Giphy / Tenor / Gifer lands)? */
    fun isGifPage(url: String): Boolean {
        val u = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return false
        val host = u.host.orEmpty().lowercase()
        val first = u.pathSegments.firstOrNull()
        return (host.endsWith("giphy.com") && (first == "gifs" || first == "stickers") && TalkSend.giphyId(url) != null) ||
            (host.endsWith("tenor.com") && u.pathSegments.any { it == "view" }) ||
            (!host.startsWith("i.") && host.endsWith("gifer.com") && TalkSend.giferId(url) != null)
    }
}
