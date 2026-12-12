package com.agani.syncup.pesu

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.agani.syncup.data.ApiClient
import com.agani.syncup.ui.PIN_LENGTH
import com.agani.syncup.ui.PinInput
import com.agani.syncup.ui.theme.dialogSurface
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.launch
import java.security.MessageDigest

/**
 * Locked chats in Talk (user, 12 Dec 2026). A person hides chats in a secret place, opened with Talk's own PIN (not
 * SyncUp's App lock) or — if they turn it on — this phone's fingerprint. Nothing in the list shows they exist: pull
 * down on the chat list, or type the PIN in Talk's search, and "Locked chats" appears. Their notifications say only
 * "You got 1 new message". Forgot the PIN: resetting it brings every locked chat back to the list.
 *
 * The PIN lives on the server (a password hash — the web asks for the same PIN); this phone keeps a salted hash of it
 * too, so the search trick works without asking the server at each key, and the fingerprint switch.
 */
object TalkLock {
    private const val PREFS = "talk_lock"

    /** Opened (PIN or fingerprint) since Talk was last left: locked chats can be seen. */
    var open by mutableStateOf(false)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun biometric(context: Context): Boolean = prefs(context).getBoolean("bio", false)
    fun setBiometric(context: Context, on: Boolean) = prefs(context).edit().putBoolean("bio", on).apply()

    fun canBiometric(context: Context): Boolean = runCatching {
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)

    private fun hash(context: Context, pin: String): String {
        val p = prefs(context)
        val salt = p.getString("salt", null) ?: java.util.UUID.randomUUID().toString().also { p.edit().putString("salt", it).apply() }
        return MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun remember(context: Context, pin: String) = prefs(context).edit().putString("pin", hash(context, pin)).apply()

    /** The search trick: is [typed] this phone's PIN (as last set or used here)? No server call. */
    fun isPin(context: Context, typed: String): Boolean {
        if (!typed.matches(Regex("\\d{4}"))) return false
        val kept = prefs(context).getString("pin", null) ?: return false
        return kept == hash(context, typed)
    }

    /** Talk was left (or the app went to the background): the locked chats close again. */
    fun close() { open = false }

    private suspend fun post(context: Context, what: String, body: JsonObject): JsonObject =
        Pesu.call(context) { a, k -> ApiClient.service.pesuLock(a, k, what, body) }

    private suspend fun tookMe(context: Context, r: JsonObject) {
        r.getAsJsonObject("me")?.let { Pesu.took(context, Gson().fromJson(it, PesuMeDto::class.java)) }
    }

    /** Set (or change, with [old]) the PIN. Null when done, else what went wrong. */
    suspend fun setPin(context: Context, pin: String, old: String?): String? = runCatching {
        tookMe(context, post(context, "pin", JsonObject().apply { addProperty("pin", pin); old?.let { addProperty("old_pin", it) } }))
        remember(context, pin)
        open = true
        null
    }.getOrElse { it.message }

    /** The PIN typed to open the locked chats. Null when right. [keepOpen] false: only checked (the share sheet's
     *  "Show locked chats" — for that one share; Talk's locked chats stay closed). */
    suspend fun check(context: Context, pin: String, keepOpen: Boolean = true): String? = runCatching {
        post(context, "check", JsonObject().apply { addProperty("pin", pin) })
        remember(context, pin)
        if (keepOpen) open = true
        null
    }.getOrElse { it.message }

    /** Forgot the PIN: it goes, and every locked chat comes back to the list. */
    suspend fun reset(context: Context): String? = runCatching {
        tookMe(context, post(context, "reset", JsonObject()))
        prefs(context).edit().remove("pin").remove("bio").apply()
        open = false
        Pesu.refresh(context)
        null
    }.getOrElse { it.message }

    /** Lock or unlock one chat. Null when done. */
    suspend fun lockChat(context: Context, chatId: Long, on: Boolean): String? = runCatching {
        Pesu.call(context) { a, k -> ApiClient.service.pesuChatAction(a, k, chatId, "lock", JsonObject().apply { addProperty("locked", on) }) }
        if (on) open = true
        Pesu.refresh(context)
        null
    }.getOrElse { it.message }
}

private tailrec fun Context.lockActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.lockActivity()
    else -> null
}

/**
 * Opening the locked chats: the fingerprint first when it's turned on (and the phone has one), else — or "Use PIN" —
 * the Talk chat PIN: 4 numbers in 4 boxes, like SyncUp's own PIN; it checks itself once the 4th is typed.
 */
@Composable
internal fun UnlockDialog(onDismiss: () -> Unit, keepOpen: Boolean = true, onOpen: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val bio = remember { TalkLock.biometric(context) && TalkLock.canBiometric(context) && context.lockActivity() != null }
    var showPin by remember { mutableStateOf(!bio) }

    fun fingerprint() {
        val activity = context.lockActivity() ?: run { showPin = true; return }
        BiometricPrompt(activity, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (keepOpen) TalkLock.open = true
                onOpen()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { showPin = true }
        }).authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle("Locked chats")
            .setSubtitle("Confirm it's you")
            .setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .build())
    }
    LaunchedEffect(Unit) { if (bio) fingerprint() }

    fun go(typed: String) {
        if (busy || typed.length != PIN_LENGTH) return
        busy = true
        scope.launch {
            val err = TalkLock.check(context, typed, keepOpen)
            busy = false
            if (err == null) onOpen() else { error = err; pin = "" }
        }
    }
    if (!showPin) return
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.dialogSurface,
        onDismissRequest = onDismiss,
        title = { Text("Locked chats") },
        text = {
            Column {
                Text("Enter your 4-digit Talk chat PIN", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                PinInput(
                    value = pin,
                    onValueChange = { pin = it; error = null; if (it.length == PIN_LENGTH) go(it) },
                    isError = error != null,
                    autoFocus = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                PinError(error)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        dismissButton = {
            if (bio) TextButton(onClick = { showPin = false; fingerprint() }) {
                Icon(Icons.Rounded.Fingerprint, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text("Fingerprint")
            }
        },
    )
}

/**
 * Set the PIN ([hasPin]: change it — the old one first). One 4-box PIN at a time, like SyncUp's own: current PIN →
 * new PIN → the new one again; each step moves on by itself once the 4th number is typed.
 */
@Composable
internal fun SetPinDialog(hasPin: Boolean, onDismiss: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(if (hasPin) 0 else 1) }   // 0 current, 1 new, 2 again
    var old by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun save(again: String) {
        if (busy) return
        if (again != pin) { error = "The two PINs aren't the same. Try again."; pin = ""; typed = ""; step = 1; return }
        busy = true
        scope.launch {
            val err = TalkLock.setPin(context, pin, if (hasPin) old else null)
            busy = false
            if (err == null) onDone() else {
                error = err; typed = ""; pin = ""; old = ""
                step = if (hasPin) 0 else 1
            }
        }
    }
    fun next(value: String) {
        typed = value
        if (value.isNotEmpty()) error = null
        if (value.length != PIN_LENGTH) return
        when (step) {
            0 -> { old = value; typed = ""; step = 1 }
            1 -> { pin = value; typed = ""; step = 2 }
            else -> save(value)
        }
    }
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.dialogSurface,
        onDismissRequest = onDismiss,
        title = { Text(if (hasPin) "Change chat lock PIN" else "Set a chat lock PIN") },
        text = {
            Column {
                Text(
                    when (step) {
                        0 -> "Enter your current 4-digit PIN"
                        1 -> "Enter a new 4-digit PIN"
                        else -> "Enter the new PIN again"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                key(step) {
                    PinInput(
                        value = typed,
                        onValueChange = { next(it) },
                        isError = error != null,
                        autoFocus = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                PinError(error)
                Spacer(Modifier.height(10.dp))
                Text(
                    "Only for Talk's locked chats — not your phone's or SyncUp's lock. Use it on Talk in a browser too.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            if (step > (if (hasPin) 0 else 1)) TextButton(enabled = !busy, onClick = { error = null; typed = ""; step -= 1 }) { Text("Back") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PinError(error: String?) {
    if (error == null) return
    Spacer(Modifier.height(10.dp))
    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}
