package com.agani.syncup.pesu

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 📎 → Location in Talk (user, 11 Dec 2026): for now, the current coordinates only. It goes as an ordinary message —
 * "📍 Location" and a Google Maps link — so older apps still get a working link; this app shows it as a location card.
 * The phone's location is read once, when the person asks, never in the background.
 */
object TalkLocation {
    private const val HEAD = "📍 Location"
    // The words typed with it (user, 11 Dec 2026) follow after a blank line.
    private val LINK = Regex("""^📍 Location\nhttps://maps\.google\.com/\?q=(-?\d{1,2}\.\d+),(-?\d{1,3}\.\d+)(?:\n\n([\s\S]+))?$""")

    /** The message for [lat], [lng] (5 decimals ≈ 1 m), with [caption] under it. */
    fun text(lat: Double, lng: Double, caption: String = ""): String =
        "$HEAD\nhttps://maps.google.com/?q=${fmt(lat)},${fmt(lng)}" + caption.trim().let { if (it.isEmpty()) "" else "\n\n$it" }

    /** A location message: where, and the words sent with it. */
    data class Place(val lat: Double, val lng: Double, val caption: String)

    /** A location message's place and words, or null for any other message. */
    fun parse(text: String?): Place? {
        val m = LINK.find(text?.trim() ?: return null) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lng = m.groupValues[2].toDoubleOrNull() ?: return null
        return if (lat in -90.0..90.0 && lng in -180.0..180.0) Place(lat, lng, m.groupValues[3].trim()) else null
    }

    fun fmt(v: Double): String = String.format(Locale.US, "%.5f", v)

    fun allowed(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Where the phone is now (one fresh fix, up to 20 s), else its last known place; null when Location is off. */
    @SuppressLint("MissingPermission")
    suspend fun current(context: Context): Location? {
        if (!allowed(context)) return null
        val client = LocationServices.getFusedLocationProviderClient(context)
        val fresh = withTimeoutOrNull(20_000) {
            suspendCancellableCoroutine<Location?> { c ->
                val cancel = CancellationTokenSource()
                c.invokeOnCancellation { cancel.cancel() }
                client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancel.token)
                    .addOnSuccessListener { c.resume(it) }
                    .addOnFailureListener { c.resume(null) }
            }
        }
        if (fresh != null) return fresh
        return suspendCancellableCoroutine { c ->
            client.lastLocation.addOnSuccessListener { c.resume(it) }.addOnFailureListener { c.resume(null) }
        }
    }

    /** Open the place in a maps app (any that takes geo: links), else in the browser. */
    fun open(context: Context, lat: Double, lng: Double) {
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:${fmt(lat)},${fmt(lng)}?q=${fmt(lat)},${fmt(lng)}"))
        runCatching { context.startActivity(geo) }.onFailure {
            com.agani.syncup.ui.openInSyncUp(context, "https://maps.google.com/?q=${fmt(lat)},${fmt(lng)}")
        }
    }
}

/**
 * "Send your current location?": asks for the location permission if needed, finds the phone, shows the coordinates
 * (and how close they are), and [onSend] gets the message text.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationSendSheet(to: String, onSend: (String) -> Unit, onDismiss: () -> Unit, caption: String = "") {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var allowed by remember { mutableStateOf(TalkLocation.allowed(context)) }
    var asked by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Location?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        asked = true
        allowed = r.values.any { it } || TalkLocation.allowed(context)
    }
    LaunchedEffect(Unit) {
        if (!allowed) ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    LaunchedEffect(allowed, attempt) {
        if (!allowed) return@LaunchedEffect
        failed = false
        found = null
        found = TalkLocation.current(context)
        failed = found == null
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            Text("Send your current location?", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Text("To $to · only where you are right now, once.", fontSize = 13.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            if (caption.isNotBlank()) Text("With: \"${caption.trim()}\"", fontSize = 13.5.sp, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.LocationOn, null, tint = cs.onPrimaryContainer)
                }
                Spacer(Modifier.width(14.dp))
                val loc = found
                Column(Modifier.weight(1f)) {
                    when {
                        !allowed -> {
                            Text("Location isn't allowed", fontWeight = FontWeight.Medium)
                            Text(if (asked) "Allow it to send where you are." else "Asking…", fontSize = 13.sp, color = cs.onSurfaceVariant)
                        }
                        loc != null -> {
                            Text("${TalkLocation.fmt(loc.latitude)}, ${TalkLocation.fmt(loc.longitude)}", fontWeight = FontWeight.Medium,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 15.sp)
                            if (loc.hasAccuracy()) Text("Accurate to about ${loc.accuracy.toInt().coerceAtLeast(1)} m", fontSize = 13.sp, color = cs.onSurfaceVariant)
                        }
                        failed -> {
                            Text("Couldn't find where you are", fontWeight = FontWeight.Medium)
                            Text("Turn on Location, then try again.", fontSize = 13.sp, color = cs.onSurfaceVariant)
                        }
                        else -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("  Finding where you are…", color = cs.onSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                val loc = found
                when {
                    !allowed && asked -> Button(onClick = {
                        runCatching {
                            context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                        }
                    }) { Text("Open settings") }
                    failed -> Button(onClick = {
                        runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                        attempt++
                    }) { Text("Turn on Location") }
                    else -> Button(enabled = loc != null, onClick = { loc?.let { onSend(TalkLocation.text(it.latitude, it.longitude, caption)); onDismiss() } }) {
                        Text("Send")
                    }
                }
            }
        }
    }
}

/** A location message in a bubble: a pin, "Location", the coordinates; tap opens it in a maps app. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun LocationCard(lat: Double, lng: Double, fg: Color, mine: Boolean, onLongPress: (() -> Unit)? = null) {
    val context = LocalContext.current
    val tap = Modifier.combinedClickable(onClickLabel = "Open in Maps", onLongClickLabel = "Message options", onLongClick = onLongPress,
        onClick = { TalkLocation.open(context, lat, lng) })
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.width(250.dp).then(tap).padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(if (mine) fg.copy(alpha = .18f) else MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.LocationOn, null, tint = if (mine) fg else MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(26.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Location", color = fg, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text("${TalkLocation.fmt(lat)}, ${TalkLocation.fmt(lng)}", color = fg.copy(alpha = .8f), fontSize = 12.5.sp, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                Icon(Icons.Rounded.OpenInNew, null, tint = fg.copy(alpha = .8f), modifier = Modifier.size(13.dp))
                Text(" Open in Maps", color = fg.copy(alpha = .8f), fontSize = 12.5.sp)
            }
        }
    }
}

