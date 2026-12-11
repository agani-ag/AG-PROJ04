package com.agani.syncup.browser

import android.net.Uri
import com.agani.syncup.downloads.FileKind
import com.agani.syncup.downloads.Files

/**
 * A file the page plays, shows or links that can be saved as a whole file. Pictures (11 Dec 2026): [width] ×
 * [height] as the page shows them (0 = not known); [gif] a GIF — a .gif, or a Giphy / Tenor MP4 that plays like one;
 * [meta] it came from the page's own share tags (og:image / og:video — a Tenor GIF's versions).
 */
data class DetectedFile(
    val url: String, val name: String, val kind: FileKind, val playing: Boolean,
    val width: Int = 0, val height: Int = 0, val gif: Boolean = false, val meta: Boolean = false,
) {
    /** Hidden unless "Include small pictures" is ticked: a picture known to be under 200 × 200. */
    val small: Boolean get() = kind == FileKind.IMAGE && !gif && width in 1..199 && height in 1..199
}

/**
 * Finds videos, music and files on a page that can be downloaded as whole files:
 * - media the page plays straight from a file (what a `<video>` / `<audio>` element loads, seen on
 *   the network or in the page), and
 * - links to files (pdf, zip, apk, mp3, mp4 …).
 *
 * By design it never offers: YouTube (Play policy), streamed video (players that feed `blob:`
 * sources — which is also how DRM-protected video plays), or pieces of a stream (.ts / .m4s / .m3u8).
 */
object MediaDetector {
    private val MEDIA_EXT = setOf("mp4", "m4v", "webm", "mov", "mkv", "3gp", "mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac")
    private val FILE_EXT = MEDIA_EXT + setOf(
        "pdf", "zip", "rar", "7z", "apk", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "epub", "iso", "tar", "gz",
    )
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "bmp", "heic")
    private val NEVER = listOf("youtube.com", "youtu.be", "youtube-nocookie.com", "googlevideo.com", "ytimg.com")
    private const val MAX_PER_PAGE = 60
    private const val MAX_PICTURES = 150

    /** A Giphy / Tenor file (their GIFs are .gif, .webp or an MP4 that loops). */
    fun gifHost(host: String): Boolean = host.endsWith("giphy.com") || host.endsWith("tenor.com") || host.endsWith("tenor.co") || host.endsWith("gifer.com")

    /** May the detector work on a page from [pageHost]? Never on YouTube. */
    fun allowedOn(pageHost: String): Boolean = NEVER.none { pageHost == it || pageHost.endsWith(".$it") }

    /**
     * A request the page made (WebView thread). Media elements ask for `Range: bytes=0-` first —
     * that tells a played file apart from a player fetching pieces of a stream.
     */
    fun fromRequest(url: String, range: String?): DetectedFile? {
        if (range == null || !range.trim().lowercase().startsWith("bytes=0-")) return null
        val file = check(url, playing = true, name = null) ?: return null
        return file.takeIf { it.kind == FileKind.VIDEO || it.kind == FileKind.MUSIC }
    }

    /** Something the page script found (a playing media element, or a link to a file). */
    fun fromPage(url: String, name: String?, playing: Boolean): DetectedFile? = check(url, playing, name)

    /**
     * A picture the page shows ([img]: an <img>, with its natural size) or names in its share tags ([meta]); also a
     * looping Giphy / Tenor MP4 ([video] from the tags or a <video>) — a GIF.
     */
    fun picture(url: String, w: Int, h: Int, meta: Boolean, video: Boolean): DetectedFile? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (!allowedOn(host)) return null
        val last = uri.lastPathSegment.orEmpty()
        val ext = last.substringAfterLast('.', "").lowercase()
        if (video) {
            if (!gifHost(host) || ext != "mp4") return null
            return DetectedFile(url, Files.cleanName(gifName(uri, "mp4")), FileKind.VIDEO, playing = false, width = w, height = h, gif = true, meta = meta)
        }
        // An <img> without a file ending is still a picture (many sites serve them so); a tag's link must look like one.
        if (ext !in IMAGE_EXT && (meta || ext.isNotEmpty() && ext.length <= 4 && ext !in setOf("php", "aspx", "jsp", "cgi"))) return null
        if (ext == "svg") return null
        val isGif = ext == "gif" || (gifHost(host) && ext == "webp")
        val name = if (gifHost(host)) gifName(uri, if (ext.isNotEmpty()) ext else "gif") else last.ifBlank { "picture" }.let { if (it.contains('.')) it else "$it.jpg" }
        return DetectedFile(url, Files.cleanName(name), FileKind.IMAGE, playing = false, width = w, height = h, gif = isGif, meta = meta)
    }

    /** "dancing-cat-giphy.gif" from a Giphy / Tenor link (their files are all called giphy.gif / tenor.gif). */
    private fun gifName(uri: Uri, ext: String): String {
        val segs = uri.pathSegments
        val id = segs.getOrNull(segs.size - 2).orEmpty()
        val base = segs.lastOrNull().orEmpty().substringBeforeLast('.')
        val host = if (uri.host.orEmpty().contains("giphy")) "giphy" else "tenor"
        return (if (base == "giphy" || base == "tenor" || base.isBlank()) "$host-$id" else base) + ".$ext"
    }

    private fun check(url: String, playing: Boolean, name: String?): DetectedFile? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (!allowedOn(host)) return null
        val last = uri.lastPathSegment.orEmpty()
        val ext = last.substringAfterLast('.', "").lowercase()
        // A playing element's file may have no extension; a link must end in a file type.
        if (ext !in FILE_EXT && !(playing && ext.isEmpty())) return null
        val fileName = Files.cleanName(
            name?.takeIf { it.isNotBlank() && it.contains('.') } ?: last.ifBlank { "media" }.let { if (it.contains('.')) it else "$it.mp4" },
        )
        return DetectedFile(url, fileName, FileKind.of(fileName, ""), playing)
    }

    /** Add [file] to [tab]'s list (main thread). */
    fun add(tab: BrowserTab, file: DetectedFile) {
        if (!allowedOn(tab.pageHost)) return
        val i = tab.detected.indexOfFirst { it.url == file.url }
        val limit = if (file.kind == FileKind.IMAGE) MAX_PER_PAGE + MAX_PICTURES else MAX_PER_PAGE
        when {
            i >= 0 -> {
                val old = tab.detected[i]
                if (file.playing && !old.playing) tab.detected[i] = file
                else if (old.width == 0 && file.width > 0) tab.detected[i] = old.copy(width = file.width, height = file.height)
                else if (file.meta && !old.meta) tab.detected[i] = old.copy(meta = true)
            }
            tab.detected.size < limit -> if (file.playing) tab.detected.add(0, file) else tab.detected.add(file)
        }
    }

    /** Runs in every page: reports playing media and links to files to [BRIDGE]. */
    const val BRIDGE = "SyncUpDetect"

    val SCAN_JS = """
        (function () {
          if (window.__syncupDetect) return;
          var port = window.$BRIDGE;
          if (!port) return;
          window.__syncupDetect = true;
          var sent = {};
          var EXT = /\.(mp4|m4v|webm|mov|mkv|3gp|mp3|m4a|aac|ogg|oga|opus|wav|flac|pdf|zip|rar|7z|apk|docx?|xlsx?|pptx?|csv|epub|iso|tar|gz)$/i;
          function send(u, name, playing) {
            if (!u || u.indexOf('http') !== 0 || sent[u]) return;
            sent[u] = 1;
            try { port.postMessage(JSON.stringify({ url: u, name: name || '', playing: !!playing })); } catch (e) {}
          }
          // Pictures, GIFs (Giphy / Tenor play theirs as looping MP4s too) and the page's share tags.
          var pics = {};
          function pic(u, w, h, meta, video) {
            if (!u || u.indexOf('http') !== 0) return;
            var key = u + '|' + (w || 0);
            if (pics[key]) return;
            pics[key] = 1;
            try { port.postMessage(JSON.stringify({ pic: 1, url: u, w: w || 0, h: h || 0, meta: !!meta, video: !!video })); } catch (e) {}
          }
          function scan() {
            try {
              var media = document.querySelectorAll('video, audio');
              for (var i = 0; i < media.length; i++) {
                var m = media[i];
                send(m.currentSrc || m.src, '', true);
                var srcs = m.querySelectorAll('source');
                for (var j = 0; j < srcs.length; j++) send(srcs[j].src, '', true);
              }
              var imgs = document.images;
              for (var p = 0; p < imgs.length && p < 600; p++) {
                var im = imgs[p];
                if (!im.complete || !im.naturalWidth) continue;
                pic(im.currentSrc || im.src, im.naturalWidth, im.naturalHeight, false, false);
              }
              var vids = document.querySelectorAll('video');
              for (var v = 0; v < vids.length; v++) {
                var vs = vids[v].currentSrc || vids[v].src;
                if (vs && /(giphy|tenor)\.com/i.test(vs)) pic(vs, vids[v].videoWidth, vids[v].videoHeight, false, true);
              }
              var tags = document.querySelectorAll('meta[property="og:image"], meta[name="twitter:image"], meta[property="og:video"], ' +
                'meta[property="og:video:url"], meta[property="og:video:secure_url"], meta[name="twitter:player:stream"], link[rel="image_src"]');
              for (var t = 0; t < tags.length; t++) {
                var el = tags[t], tu = el.getAttribute('content') || el.getAttribute('href') || '';
                var isVid = /video|stream/.test(el.getAttribute('property') || el.getAttribute('name') || '');
                try { tu = new URL(tu, location.href).href; } catch (e) {}
                pic(tu, 0, 0, true, isVid);
              }
              var links = document.querySelectorAll('a[href]');
              for (var k = 0; k < links.length && k < 3000; k++) {
                var a = links[k], h = a.href.split('#')[0], path = h.split('?')[0];
                if (EXT.test(path)) send(h, a.getAttribute('download') || '', false);
              }
            } catch (e) {}
          }
          var timer = null;
          function soon() {
            if (timer) return;
            timer = setTimeout(function () { timer = null; scan(); }, 1500);
          }
          document.addEventListener('DOMContentLoaded', scan);
          window.addEventListener('load', scan);
          document.addEventListener('play', soon, true);
          document.addEventListener('load', function (e) { if (e.target && e.target.tagName === 'IMG') soon(); }, true);
          document.addEventListener('loadedmetadata', soon, true);
          try { new MutationObserver(soon).observe(document.documentElement, { childList: true, subtree: true }); } catch (e) {}
        })();
    """.trimIndent()
}
