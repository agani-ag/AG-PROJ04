package com.agani.syncup.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.view.View
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * GIFs that move, with the phone's own decoder (user, 11 Dec 2026 — no coil-gif): AnimatedImageDrawable on Android 9+,
 * Movie on 7–8. The file is kept in the app's cache (never in the gallery).
 */
object GifCache {
    private val http by lazy {
        okhttp3.OkHttpClient.Builder().connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    /** [url] in the cache (downloaded once; up to 15 MB), or null. */
    /** [userAgent] / [referer]: the page's own (the browser's detector) — many sites refuse a GIF asked for without them. */
    suspend fun file(context: Context, url: String, userAgent: String = "", referer: String = ""): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "gif").apply { mkdirs() }
        val ext = if (url.substringBefore('?').endsWith(".mp4")) ".mp4" else ".gif"
        val f = File(dir, Integer.toHexString(url.hashCode()) + "_" + url.length + ext)
        if (f.length() > 0) return@withContext f
        runCatching {
            val req = okhttp3.Request.Builder().url(url).header("User-Agent", userAgent.ifBlank { BROWSER_UA })
                .header("Accept", "image/gif,image/webp,video/mp4,image/*;q=0.8,*/*;q=0.5")
                .apply { if (referer.isNotBlank()) header("Referer", referer) }.build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@runCatching null
                // A page instead of the picture (a refusal, a login): not a GIF.
                if (r.header("Content-Type").orEmpty().startsWith("text/")) return@runCatching null
                val body = r.body ?: return@runCatching null
                val tmp = File(dir, f.name + ".part")
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(32 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > 15L * 1024 * 1024) { tmp.delete(); return@runCatching null }
                            out.write(buf, 0, n)
                        }
                    }
                }
                tmp.renameTo(f)
                f
            }
        }.getOrNull()?.also { trim(dir) }
    }

    /** Keep the cache under 60 MB (oldest first out). */
    private fun trim(dir: File) {
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total < 60L * 1024 * 1024) break
            total -= f.length()
            f.delete()
        }
    }
}

/** A GIF from [url] (or a [file] on the phone), moving. "GIF" in the corner when [badge]. */
@Composable
fun AnimatedGif(url: String?, modifier: Modifier = Modifier, file: File? = null, badge: Boolean = true,
                fallback: (@Composable () -> Unit)? = null, userAgent: String = "", referer: String = "") {
    val context = LocalContext.current
    var local by remember(url, file) { mutableStateOf(file) }
    var failed by remember(url, file) { mutableStateOf(false) }
    LaunchedEffect(url, file) {
        if (local == null && url != null) {
            local = GifCache.file(context, url, userAgent, referer)
            if (local == null) failed = true
        }
    }
    Box(modifier.background(Color.Black.copy(alpha = .06f)), contentAlignment = Alignment.Center) {
        val f = local
        when {
            f != null && !failed -> GifFileView(f, Modifier.fillMaxSize()) {
                // Not a picture the phone can open (a broken or odd file): drop it, show the still instead.
                f.delete(); local = null; failed = true
            }
            failed && fallback != null -> fallback()  // too big (over 15 MB) or refused: the caller's still instead
            failed -> Text("Couldn't load the GIF", fontSize = 12.sp, color = Color.Gray)
            else -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
        if (badge) GifBadge(Modifier.align(Alignment.BottomStart))
    }
}

/** The small "GIF" mark on a GIF. */
@Composable
fun GifBadge(modifier: Modifier = Modifier) {
    Text("GIF", color = Color.White, fontSize = 10.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        modifier = modifier.padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = .55f)).padding(horizontal = 4.dp, vertical = 1.dp))
}

@Composable
private fun GifFileView(f: File, modifier: Modifier, onBad: () -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        var drawable by remember(f) { mutableStateOf<android.graphics.drawable.Drawable?>(null) }
        LaunchedEffect(f) {
            val d = withContext(Dispatchers.IO) {
                runCatching { android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(f)) }.getOrNull()
            }
            if (d == null) onBad() else drawable = d
        }
        AndroidView(
            factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
            // Started once it's on the view (started before, some phones showed only the first frame), and looped.
            update = { v ->
                val d = drawable
                if (v.drawable !== d) {
                    v.setImageDrawable(d)
                    (d as? AnimatedImageDrawable)?.let { a -> a.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE; a.start() }
                }
            },
            onRelease = { v -> (v.drawable as? AnimatedImageDrawable)?.stop() },
            modifier = modifier,
        )
    } else {
        AndroidView(factory = { MovieView(it) }, update = { it.load(f) }, modifier = modifier)
    }
}

/** Android 7–8: a GIF drawn frame by frame with [android.graphics.Movie]. */
@Suppress("DEPRECATION")
private class MovieView(context: Context) : View(context) {
    private var movie: android.graphics.Movie? = null
    private var path: String? = null
    private var start = 0L

    fun load(f: File) {
        if (path == f.path) return
        path = f.path
        movie = runCatching { android.graphics.Movie.decodeFile(f.path) }.getOrNull()
        start = 0L
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val m = movie ?: return
        val now = android.os.SystemClock.uptimeMillis()
        if (start == 0L) start = now
        val dur = m.duration().takeIf { it > 0 } ?: 1000
        m.setTime(((now - start) % dur).toInt())
        val sx = width.toFloat() / m.width().coerceAtLeast(1)
        val sy = height.toFloat() / m.height().coerceAtLeast(1)
        val s = maxOf(sx, sy)
        canvas.save()
        canvas.scale(s, s)
        m.draw(canvas, (width / s - m.width()) / 2f, (height / s - m.height()) / 2f)
        canvas.restore()
        postInvalidateOnAnimation()
    }
}

/** An MP4 that plays like a GIF: looped, silent, no buttons (Cloudinary video with the GIF mark). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun GifVideo(url: String, modifier: Modifier = Modifier, badge: Boolean = true, userAgent: String = "", referer: String = "") {
    val context = LocalContext.current
    // Played from the phone (user, 11 Dec 2026: "not moving continuously"): streamed, every loop fetched it again
    // and it stalled at each restart. Downloaded once into the cache, it loops without a pause; the link only if
    // that fails.
    var source by remember(url) { mutableStateOf<String?>(null) }
    LaunchedEffect(url) { source = GifCache.file(context, url, userAgent, referer)?.let { android.net.Uri.fromFile(it).toString() } ?: url }
    val player = remember(url) {
        androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply {
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL
            volume = 0f
            playWhenReady = true
        }
    }
    LaunchedEffect(source) {
        val s = source ?: return@LaunchedEffect
        player.setMediaItem(androidx.media3.common.MediaItem.fromUri(s))
        player.prepare()
    }
    DisposableEffect(player) { onDispose { player.release() } }
    Box(modifier.background(Color.Black)) {
        AndroidView(
            factory = {
                androidx.media3.ui.PlayerView(it).apply {
                    useController = false
                    resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (badge) GifBadge(Modifier.align(Alignment.BottomStart))
    }
}
