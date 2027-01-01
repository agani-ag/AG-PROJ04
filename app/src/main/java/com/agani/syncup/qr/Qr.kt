package com.agani.syncup.qr

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agani.syncup.data.ApiClient
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * QR codes for sharing and joining (user, 2 Dec 2026): a Decide room, a Share code, a Pesu ID. A QR holds a link to
 * the server's /go/<kind>/<code> page — any camera opens it (with "Open in SyncUp"); SyncUp's own scanner reads the
 * kind and code straight away. Opening SyncUp from the page uses syncup://<kind>/<code> (MainActivity).
 */
object Qr {
    const val DECIDE = "decide"
    const val DROP = "drop"
    const val PESU = "pesu"
    /** People: someone's connect code, or a group's invitation (8 characters, like a Talk ID). */
    const val PEOPLE = "people"
    /** A SyncUp Group to join over the internet (the host's invite, 6 letters). */
    const val GROUP = "group"
    /** Files straight to or from a computer (or phone) that shows this code: its /share/<code>/ page (p2p/P2p.kt). */
    const val P2P = "p2p"

    /** MainActivity: where any scanned QR goes (a SyncUp QR → its tool; a web address → a new tab; else its text). */
    var router: ((String) -> Unit)? = null

    /** Open what a QR (or a link to our /go/ page, or syncup://…) holds — from anywhere in the app. */
    fun open(text: String) { router?.invoke(text) }

    /** A link to our own /go/ page or syncup://… — SyncUp opens it itself instead of showing the page. */
    fun isOurs(url: String): Boolean {
        val found = parse(url) ?: return false
        if (url.startsWith("syncup:", ignoreCase = true)) return found.first.isNotEmpty()
        return ourSite(runCatching { java.net.URI(url).host }.getOrNull())
    }

    private fun ourSite(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "microman2000.pythonanywhere.com" || h == runCatching { java.net.URI(ApiClient.siteRoot).host }.getOrNull()?.lowercase()
    }

    /** Scan, then open whatever it was (the main page's and browser menu's "Scan QR code"). */
    fun scanAndOpen(context: Context) = scan(context, onCode = { open(it) }, onError = {
        android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
    })

    /**
     * A code as typed, pasted or read out — "SYNC-GZ2-CQH", "sync gz2cqh", "GZ2-CQH" — down to its letters
     * ("GZ2CQH"). SYNC is taken off only when what's left is a code's length (6, or 8 for a Talk ID).
     */
    fun codeOf(text: String): String {
        val s = text.filter { it.isLetterOrDigit() }.uppercase()
        return if (s.startsWith("SYNC") && (s.length == 10 || s.length == 12)) s.drop(4) else s
    }

    /** How every SyncUp code is shown (user, 3 Dec 2026): "SYNC-GZ2-CQH", "SYNC-XS7Q-YZSC" — type it in search to go there. */
    fun syncShown(code: String): String {
        val c = codeOf(code)
        return when (c.length) {
            6 -> "SYNC-${c.take(3)}-${c.drop(3)}"
            8 -> "SYNC-${c.take(4)}-${c.drop(4)}"
            else -> code
        }
    }

    /** The code in [text] when it's a SYNC code (it starts with SYNC), else null — the main search finds these. */
    fun syncCodeIn(text: String): String? {
        val t = text.trim()
        if (!t.startsWith("sync", ignoreCase = true)) return null
        val c = codeOf(t)
        return c.takeIf { (it.length == 6 || it.length == 8) && it != t.filter { ch -> ch.isLetterOrDigit() }.uppercase() }
    }

    fun link(kind: String, code: String): String = ApiClient.siteRoot + (if (kind == P2P) "share/" else "go/$kind/") + code.filter { it.isLetterOrDigit() }.uppercase() + "/"

    /** (kind, code) from a scanned QR or a link: our /go/… links and syncup://… — else null. */
    fun parse(text: String): Pair<String, String>? {
        // java.net.URI (not android.net.Uri): the same on the phone and in tests.
        val uri = runCatching { java.net.URI(text.trim()) }.getOrNull() ?: return null
        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotBlank() }
        val parts = when (uri.scheme?.lowercase()) {
            "syncup" -> listOfNotNull(uri.host) + segments
            // /share/<code> is a name other sites use too: only on ours.
            "http", "https" -> if (segments.size == 2 && segments[0] == "share" && ourSite(uri.host)) listOf(P2P, segments[1]) else segments.dropWhile { it != "go" }.drop(1)
            else -> emptyList()
        }
        val kind = parts.getOrNull(0) ?: return null
        val code = parts.getOrNull(1)?.filter { it.isLetterOrDigit() }?.uppercase() ?: return null
        if (kind !in setOf(DECIDE, DROP, PESU, PEOPLE, GROUP, P2P) || code.length !in 6..8) return null
        return kind to code
    }

    /**
     * Scan a QR with SyncUp's own scanner ([QrScanActivity]: the camera in SyncUp, or a photo; read on the phone,
     * nothing kept). [onCode] gets the raw text; [onError] a message to show.
     */
    fun scan(context: Context, onCode: (String) -> Unit, onError: (String) -> Unit = {}) {
        pending = onCode
        runCatching {
            context.startActivity(Intent(context, QrScanActivity::class.java)
                .apply { if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        }.onFailure {
            pending = null
            onError("Couldn't open the scanner.")
        }
    }

    private var pending: ((String) -> Unit)? = null

    /** The scanner read [text]: to whoever asked. */
    internal fun deliver(text: String) {
        val to = pending
        pending = null
        to?.invoke(text)
    }

    /** Closed without a code. */
    internal fun cancelled() { pending = null }

    /** The QR as a bitmap ([px] square), black on white with a quiet border. */
    fun bitmap(text: String, px: Int = 600): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2))
        val pixels = IntArray(m.width * m.height) { i -> if (m.get(i % m.width, i / m.width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return Bitmap.createBitmap(pixels, m.width, m.height, Bitmap.Config.ARGB_8888)
    }
}

/** A QR code on white (so it scans in dark theme too). */
@Composable
fun QrImage(text: String, size: Dp = 220.dp, modifier: Modifier = Modifier) {
    val bmp = remember(text) { runCatching { Qr.bitmap(text) }.getOrNull() }
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp), contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp.asImageBitmap(), "QR code", modifier = Modifier.size(size), filterQuality = FilterQuality.None)
    }
}

/** "Scan this": the QR, the code under it, and Share (sends the link). */
@Composable
fun QrDialog(title: String, kind: String, code: String, shown: String, hint: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val link = remember(kind, code) { Qr.link(kind, code) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                QrImage(link)
                Text(shown, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                Text(hint, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                runCatching {
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "$shown — open in SyncUp: $link"), "Share"))
                }
            }) { Text("Share link") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/** A QR that isn't a SyncUp code or a web address: its text (a Wi-Fi code shows the network and password). */
@Composable
fun ScannedTextDialog(text: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // WIFI:T:WPA;S:Home;P:secret;; -> the network and its password.
    val wifi = text.startsWith("WIFI:", ignoreCase = true)
    val fields = if (wifi) text.drop(5).split(';').mapNotNull { f -> f.split(':', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap() else emptyMap()
    val network = fields["S"]
    val password = fields["P"]?.takeIf { it.isNotEmpty() }
    val copy = password ?: text
    val body = if (wifi) listOfNotNull(network?.let { "Network: $it" }, password?.let { "Password: $it" }).joinToString(separator = "\n") else text
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (wifi) "Wi-Fi network" else "QR code") },
        text = { Text(body, maxLines = 12) },
        confirmButton = {
            TextButton(onClick = {
                context.getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("QR code", copy))
                android.widget.Toast.makeText(context, if (password != null) "Password copied" else "Copied", android.widget.Toast.LENGTH_SHORT).show()
                onDismiss()
            }) { Text(if (password != null) "Copy password" else "Copy") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
