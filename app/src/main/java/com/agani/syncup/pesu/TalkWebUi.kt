package com.agani.syncup.pesu

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.agani.syncup.MainActivity
import com.agani.syncup.R
import com.agani.syncup.data.ApiClient
import com.agani.syncup.data.AppPrefs
import com.agani.syncup.data.SecurityStore
import com.agani.syncup.music.ToolTopBar
import com.agani.syncup.push.SyncUpMessagingService
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.launch

/*
 * Talk on the web (user, 12 Dec 2026; server: AG-PROJ01 mobileapi/talk_web.py). A computer opens <site>/talk and
 * shows a QR + a code that change every 2 minutes; here the person scans it (or types the code) and taps Approve —
 * behind the App lock when it's on. The phone lists the linked browsers, logs them out, and sets how long one stays
 * linked without being used. Only this page links: the code is never taken from any other scanner.
 */

data class TalkWebLinkDto(
    val id: Long = 0,
    val browser: String = "",
    val state: String = "",
    @SerializedName("linked_ms") val linkedMs: Long = 0,
    @SerializedName("last_used_ms") val lastUsedMs: Long = 0,
)

data class TalkWebLinkResponse(val link: TalkWebLinkDto? = null)

data class TalkWebLinksResponse(
    val links: List<TalkWebLinkDto> = emptyList(),
    @SerializedName("stay_days") val stayDays: Int = 30,
)

internal object TalkWeb {
    /** 1, 7, 30 days without being used — or 0, until it's logged out. */
    val STAYS = listOf(1, 7, 30, 0)

    suspend fun find(context: Context, code: String): Result<TalkWebLinkDto> = runCatching {
        val body = JsonObject().apply { addProperty("code", code) }
        Pesu.call(context) { a, k -> ApiClient.service.pesuWebFind(a, k, body) }.link ?: error("Something went wrong. Please try again.")
    }

    suspend fun answer(context: Context, id: Long, approve: Boolean): Result<TalkWebLinkDto> = runCatching {
        val body = JsonObject().apply { addProperty("approve", approve) }
        Pesu.call(context) { a, k -> ApiClient.service.pesuWebAnswer(a, k, id, body) }.link ?: error("Something went wrong. Please try again.")
    }

    suspend fun links(context: Context): Result<TalkWebLinksResponse> = runCatching {
        Pesu.call(context) { a, k -> ApiClient.service.pesuWebLinks(a, k) }
    }

    suspend fun logOut(context: Context, id: Long?): Result<Unit> = runCatching {
        Pesu.call(context) { a, k ->
            if (id == null) ApiClient.service.pesuWebLogoutAll(a, k, JsonObject()) else ApiClient.service.pesuWebLogout(a, k, id, JsonObject())
        }
        Unit
    }

    suspend fun setStay(context: Context, days: Int): Result<Unit> = runCatching {
        val body = JsonObject().apply { addProperty("stay_days", days) }
        Pesu.call(context) { a, k -> ApiClient.service.pesuWebSettings(a, k, body) }
        Unit
    }

    fun stayText(days: Int): String = when (days) {
        0 -> "Until I log out"
        1 -> "1 day"
        else -> "$days days"
    }

    /** Where the person opens Talk on a computer, as they'd type it ("microman2000.pythonanywhere.com/talk"). */
    fun address(): String = ApiClient.siteRoot.removePrefix("https://").removePrefix("http://").removeSuffix("/") + "/talk"

    /** Just linked: "Talk is now linked on Chrome on Windows — Not you? Tap to log it out" (opens Linked devices). */
    fun notifyLinked(context: Context, link: TalkWebLinkDto) {
        val app = context.applicationContext
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        val mgr = app.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mgr.createNotificationChannel(NotificationChannel(SyncUpMessagingService.PESU_CHANNEL_ID, "Talk messages", NotificationManager.IMPORTANCE_HIGH))
        }
        val open = PendingIntent.getActivity(app, 0x5E7_0000 + (link.id % 0xFFFF).toInt(),
            Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
                .putExtra(MainActivity.EXTRA_OPEN_TOOL, "PESU").putExtra(MainActivity.EXTRA_TOOL_ARG, "web")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(app, SyncUpMessagingService.PESU_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_talk)
            .setContentTitle("Talk is now linked on ${link.browser.ifBlank { "a browser" }}")
            .setContentText("Not you? Tap to log it out.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Your Talk was just linked to ${link.browser.ifBlank { "a browser" }}. Not you? Tap to log it out."))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { mgr.notify("talk-web", link.id.toInt(), n) }
    }
}

private tailrec fun Context.fragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.fragmentActivity()
    else -> null
}

private fun agoText(ms: Long): String {
    if (ms <= 0) return ""
    val min = ((System.currentTimeMillis() - ms) / 60_000).coerceAtLeast(0)
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        min < 24 * 60 -> "${min / 60} h ago"
        else -> "${min / (24 * 60)} days ago".replace("1 days", "1 day")
    }
}

// ============================================================================================== the page
@Composable
internal fun LinkedDevicesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var links by remember { mutableStateOf<List<TalkWebLinkDto>?>(null) }
    var stay by remember { mutableStateOf(30) }
    var error by remember { mutableStateOf<String?>(null) }
    var typing by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<TalkWebLinkDto?>(null) }
    var busy by remember { mutableStateOf(false) }
    var loggingOut by remember { mutableStateOf<TalkWebLinkDto?>(null) }
    var loggingOutAll by remember { mutableStateOf(false) }
    val toast = { m: String -> Toast.makeText(context, m, Toast.LENGTH_LONG).show() }

    suspend fun reload() {
        TalkWeb.links(context).onSuccess { links = it.links; stay = it.stayDays; error = null }.onFailure { error = it.message }
    }
    LaunchedEffect(Unit) { reload() }

    // A code from the camera or typed in: that browser now waits for Approve here.
    fun found(code: String) {
        if (busy) return
        busy = true
        scope.launch {
            TalkWeb.find(context, code).onSuccess { asking = it }.onFailure { toast(it.message ?: "Something went wrong.") }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
        ToolTopBar("Linked devices", onBack)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            // ---- link one
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.primaryContainer).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(cs.surface), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Laptop, null, tint = cs.primary, modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.height(10.dp))
                Text("Use Talk on a computer", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = cs.onPrimaryContainer)
                Spacer(Modifier.height(4.dp))
                Text("On the computer, open", fontSize = 14.sp, color = cs.onPrimaryContainer.copy(alpha = .85f))
                Text(TalkWeb.address(), fontSize = 15.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, color = cs.onPrimaryContainer)
                Text("then scan the QR code it shows.", fontSize = 14.sp, color = cs.onPrimaryContainer.copy(alpha = .85f))
                Spacer(Modifier.height(14.dp))
                Button(onClick = {
                    com.agani.syncup.qr.Qr.scan(context, onCode = { found(it) }, onError = { toast(it) })
                }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = cs.onPrimary)
                    else Icon(Icons.Rounded.QrCodeScanner, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Link a device")
                }
                TextButton(onClick = { typing = true }, enabled = !busy) {
                    Icon(Icons.Rounded.Keyboard, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Enter code instead")
                }
            }

            // ---- the linked ones
            Spacer(Modifier.height(18.dp))
            Text("Linked browsers", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.primary, modifier = Modifier.padding(bottom = 4.dp))
            val list = links
            when {
                list == null && error != null -> Text(error.orEmpty(), fontSize = 14.sp, color = cs.error, modifier = Modifier.padding(vertical = 8.dp))
                list == null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) }
                list.isEmpty() -> Text("None. Talk isn't open on any computer.", fontSize = 14.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                else -> list.forEach { l ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Box(Modifier.size(42.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Laptop, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(22.dp))
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(l.browser.ifBlank { "A browser" }, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text("Last active ${agoText(l.lastUsedMs)} · linked ${agoText(l.linkedMs)}", fontSize = 13.sp, color = cs.onSurfaceVariant)
                        }
                        TextButton(onClick = { loggingOut = l }) { Text("Log out", color = cs.error) }
                    }
                }
            }
            if (!list.isNullOrEmpty()) {
                OutlinedButton(onClick = { loggingOutAll = true }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(if (list.size == 1) "Log out" else "Log out of all ${list.size}", color = cs.error)
                }
            }

            // ---- how long one stays
            Spacer(Modifier.height(22.dp))
            Text("Stay linked for", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = cs.primary)
            Text("A browser that isn't used for this long logs itself out.", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            TalkWeb.STAYS.forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                    if (d == stay) return@clickable
                    val before = stay
                    stay = d
                    scope.launch { TalkWeb.setStay(context, d).onFailure { stay = before; toast(it.message ?: "Couldn't change it.") } }
                }) {
                    RadioButton(selected = stay == d, onClick = null, modifier = Modifier.padding(10.dp))
                    Text(TalkWeb.stayText(d) + if (d == 30) " (recommended)" else "", fontSize = 15.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("A linked browser can read and send your Talk messages. Your phone doesn't need to stay on. " +
                "Log out any browser you don't recognise.", fontSize = 13.sp, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
        }
    }

    if (typing) CodeDialog(onDismiss = { typing = false }) { typing = false; found(it) }

    asking?.let { link ->
        ApproveDialog(link, onDone = { approved ->
            asking = null
            scope.launch {
                TalkWeb.answer(context, link.id, approved).onSuccess {
                    if (approved) {
                        toast("Linked — Talk is open on ${it.browser.ifBlank { "the computer" }}.")
                        TalkWeb.notifyLinked(context, it)
                        reload()
                    }
                }.onFailure { toast(it.message ?: "Something went wrong.") }
            }
        })
    }

    loggingOut?.let { l ->
        AlertDialog(onDismissRequest = { loggingOut = null },
            title = { Text("Log out ${l.browser.ifBlank { "this browser" }}?") },
            text = { Text("Talk closes on it at once. To use it there again, link it with this phone.") },
            confirmButton = { TextButton(onClick = {
                loggingOut = null
                scope.launch { TalkWeb.logOut(context, l.id).onSuccess { reload() }.onFailure { toast(it.message ?: "Couldn't log it out.") } }
            }) { Text("Log out", color = cs.error) } },
            dismissButton = { TextButton(onClick = { loggingOut = null }) { Text("Cancel") } })
    }
    if (loggingOutAll) {
        AlertDialog(onDismissRequest = { loggingOutAll = false },
            title = { Text("Log out of every browser?") },
            text = { Text("Talk closes on all linked computers at once.") },
            confirmButton = { TextButton(onClick = {
                loggingOutAll = false
                scope.launch { TalkWeb.logOut(context, null).onSuccess { reload() }.onFailure { toast(it.message ?: "Couldn't log out.") } }
            }) { Text("Log out all", color = cs.error) } },
            dismissButton = { TextButton(onClick = { loggingOutAll = false }) { Text("Cancel") } })
    }
}

/** The code typed instead of scanned: SYNC-XXXX-XXXX (dashes and spaces don't matter). */
@Composable
private fun CodeDialog(onDismiss: () -> Unit, onCode: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val clean = text.uppercase().filter { it.isLetterOrDigit() }.removePrefix("SYNC")
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Enter the code") },
        text = {
            Column {
                Text("Type the code shown under the QR on the computer.", fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = text, onValueChange = { if (it.length <= 16) text = it }, singleLine = true,
                    placeholder = { Text("SYNC-XXXX-XXXX") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 18.sp))
            }
        },
        confirmButton = { TextButton(onClick = { onCode(clean) }, enabled = clean.length == 8) { Text("Next") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

/**
 * "Link this browser to your Talk?" — Approve goes through the App lock first when it's on (fingerprint / face if
 * that's switched on, else the PIN). [onDone] true = approved, false = denied.
 */
@Composable
private fun ApproveDialog(link: TalkWebLinkDto, onDone: (Boolean) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val locked = remember { runCatching { SecurityStore(context).hasPin() }.getOrDefault(false) }
    var askPin by remember { mutableStateOf(false) }

    fun approve() {
        if (!locked) return onDone(true)
        val activity = context.fragmentActivity()
        val canBio = AppPrefs(context).biometricEnabled() && activity != null &&
            BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
        if (!canBio) { askPin = true; return }
        val prompt = BiometricPrompt(activity!!, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onDone(true)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                // "Use PIN" (or anything but a plain cancel): the PIN instead.
                if (errorCode != BiometricPrompt.ERROR_USER_CANCELED && errorCode != BiometricPrompt.ERROR_CANCELED) askPin = true
            }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle("Approve linking")
            .setSubtitle("Confirm it's you to link ${link.browser.ifBlank { "this browser" }}")
            .setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .build())
    }

    if (askPin) {
        PinDialog(onDismiss = { askPin = false }, onOk = { askPin = false; onDone(true) })
        return
    }
    AlertDialog(onDismissRequest = {},
        icon = { Icon(Icons.Rounded.Laptop, null, tint = cs.primary) },
        title = { Text("Link this browser to your Talk?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(link.browser.ifBlank { "A browser" }, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text("Asked just now", fontSize = 13.sp, color = cs.onSurfaceVariant)
                Text("It will be able to read and send your Talk messages. Only approve a computer you are using yourself, right now.",
                    fontSize = 14.sp)
                Text("If someone asked you to scan a code, tap Deny.", fontSize = 14.sp, color = cs.error)
            }
        },
        confirmButton = { Button(onClick = { approve() }) { Text("Approve") } },
        dismissButton = { TextButton(onClick = { onDone(false) }) { Text("Deny") } })
}

/** The App lock's PIN, to approve linking. */
@Composable
private fun PinDialog(onDismiss: () -> Unit, onOk: () -> Unit) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(0) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Enter your PIN") },
        text = {
            Column {
                Text("Your SyncUp PIN, to approve linking.", fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = pin, onValueChange = { v -> if (v.length <= 12 && v.all { it.isDigit() }) pin = v }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), isError = wrong > 0,
                    supportingText = if (wrong > 0) ({ Text("That PIN isn't right.") }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            }
        },
        confirmButton = { TextButton(enabled = pin.length >= 4, onClick = {
            if (SecurityStore(context).checkPin(pin)) onOk()
            else {
                wrong++; pin = ""
                if (wrong >= 5) { Toast.makeText(context, "Too many wrong tries.", Toast.LENGTH_LONG).show(); onDismiss() }
            }
        }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
