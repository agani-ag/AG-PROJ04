package com.agani.syncup.pesu

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.fragment.app.FragmentActivity
import com.agani.syncup.MainActivity
import com.agani.syncup.data.AppPrefs
import com.agani.syncup.data.SecurityStore
import com.agani.syncup.data.ThemeMode
import com.agani.syncup.ui.LockScreen
import com.agani.syncup.ui.theme.AgHubTheme

/**
 * "Share → Talk" from any app (user, 12 Dec 2026): photos from the gallery (one or many), any file, a WhatsApp message
 * or several, any text. Talk's send sheet opens over that app — pick chats, Send — and closes, so the person carries on
 * there. Shown in the share menu as "Talk" with a small SyncUp mark on its icon. SyncUp's App lock (if set) is asked first.
 */
class TalkShareActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val payload = payloadOf(intent)
        if (payload == null) {
            finish()
            return
        }
        val prefs = AppPrefs(this)
        val security = SecurityStore(this)
        val dark = prefs.themeMode().let { it == ThemeMode.DARK || it == ThemeMode.BLACK }
        setContent {
            AgHubTheme(darkTheme = dark) {
                var locked by remember { mutableStateOf(security.hasPin()) }
                if (locked) {
                    LockScreen(
                        biometricEnabled = prefs.biometricEnabled(),
                        onCheckPin = { security.checkPin(it) },
                        onUnlock = { locked = false },
                        onBiometric = { biometric { locked = false } },
                        // Forgetting the PIN is done in SyncUp itself.
                        onForgotPin = { openSyncUp(); finish() },
                    )
                } else {
                    TalkShareSheet(
                        payload = payload,
                        onDismiss = { finish() },
                        onOpenTalk = {
                            startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_TOOL, "PESU")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                            finish()
                        },
                    )
                }
            }
        }
    }

    private fun openSyncUp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The files and / or words shared; null (with a note) when there's nothing SyncUp can read. */
    private fun payloadOf(intent: Intent?): TalkSharePayload? {
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        val text = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            .ifEmpty { intent?.getStringArrayListExtra(Intent.EXTRA_TEXT)?.joinToString("\n")?.trim().orEmpty() }
        // Only files we can really open (some apps share files without letting the receiver read them).
        val readable = uris.filter { u -> runCatching { contentResolver.openAssetFileDescriptor(u, "r")?.use { true } ?: false }.getOrDefault(false) }
        if (readable.size < uris.size) {
            val skipped = uris.size - readable.size
            Toast.makeText(this, if (readable.isEmpty() && text.isEmpty()) "SyncUp can't open what was shared"
                else "$skipped file${if (skipped == 1) "" else "s"} couldn't be opened and won't be sent", Toast.LENGTH_SHORT).show()
        }
        if (readable.isEmpty() && text.isEmpty()) {
            if (uris.isEmpty()) Toast.makeText(this, "Nothing to send in what was shared", Toast.LENGTH_SHORT).show()
            return null
        }
        return TalkSharePayload(uris = readable, text = text.take(4000))
    }

    private fun biometric(onSuccess: () -> Unit) {
        val can = BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
        if (can != BiometricManager.BIOMETRIC_SUCCESS) return
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        }).authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock SyncUp")
                .setSubtitle("Use your fingerprint or face")
                .setNegativeButtonText("Use PIN")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
                .build(),
        )
    }
}
