package com.agani.syncup.data

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

/**
 * Encrypted storage for the auth token and session (backed by the Android Keystore). Cheap to create:
 * the encrypted store is opened once for the whole app ([SecurePrefs]), and only when first read.
 */
class TokenStore(context: Context) {
    private val app = context.applicationContext

    // Plain prefs for a stable per-install device id (must survive logout/clear()).
    private val devicePrefs: SharedPreferences
        get() = app.getSharedPreferences("device_prefs", Context.MODE_PRIVATE)

    private val prefs: SharedPreferences
        get() = SecurePrefs.get(app, "auth_prefs")

    fun saveToken(token: String) = prefs.edit().putString(KEY_TOKEN, token).apply()
    fun token(): String? = prefs.getString(KEY_TOKEN, null)

    fun saveSession(json: String) = prefs.edit().putString(KEY_SESSION, json).apply()
    fun session(): String? = prefs.getString(KEY_SESSION, null)

    fun clear() = prefs.edit().clear().apply()

    /** Stable per-install id, generated once and preserved across logout. */
    fun deviceId(): String {
        var id = devicePrefs.getString(KEY_DEVICE_ID, null)
        if (id.isNullOrBlank()) {
            id = UUID.randomUUID().toString()
            devicePrefs.edit().putString(KEY_DEVICE_ID, id).apply()
        }
        return id
    }

    private companion object {
        const val KEY_TOKEN = "token"
        const val KEY_SESSION = "session"
        const val KEY_DEVICE_ID = "device_id"
    }
}
