package com.agani.syncup.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.concurrent.ConcurrentHashMap

/**
 * The app's encrypted stores (sign-in, app-lock PIN, Talk key, station PINs), each opened ONCE and kept.
 *
 * Opening one unlocks its keys through the Android Keystore: 50–500 ms on older phones (OnePlus 5), and
 * the encryption library lets only one thread do it at a time. Opened on every `TokenStore(context)`,
 * the screens and the background jobs queued behind each other for seconds after start and on taps.
 */
object SecurePrefs {
    private val opened = ConcurrentHashMap<String, SharedPreferences>()
    @Volatile private var masterKey: MasterKey? = null

    fun get(context: Context, file: String): SharedPreferences =
        opened[file] ?: synchronized(this) {
            opened[file] ?: open(context.applicationContext, file).also { opened[file] = it }
        }

    private fun open(app: Context, file: String): SharedPreferences {
        val key = masterKey ?: MasterKey.Builder(app)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
            .also { masterKey = it }
        return EncryptedSharedPreferences.create(
            app,
            file,
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }
}
