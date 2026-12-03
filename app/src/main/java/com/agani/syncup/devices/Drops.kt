package com.agani.syncup.devices

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.content.Context
import android.net.Uri
import com.agani.syncup.cloud.CloudException
import com.agani.syncup.cloud.CloudHttp
import com.agani.syncup.cloud.UploadSource
import com.agani.syncup.data.ApiClient
import com.agani.syncup.data.TokenStore
import com.agani.syncup.downloads.DownloadRequest
import com.agani.syncup.downloads.Downloads
import com.agani.syncup.push.DeviceRegistrar
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import org.json.JSONObject
import retrofit2.HttpException
import java.io.IOException

/** A file sent over the internet: fetch it with [code] (shown ABC-DEF) until [expiresMs]. */
data class DropDto(
    val code: String = "",
    val shown: String = "",
    val url: String = "",
    val name: String = "",
    val size: Long = 0,
    val mime: String = "",
    @SerializedName("expires_ms") val expiresMs: Long = 0,
)

/**
 * Share across the internet (user, 2 Dec 2026): a file goes up to Cloudinary with the server's signature and comes
 * back as a DROP — a 6-letter code anyone with SyncUp can use for a day (backend drops.py). Sending to my other
 * device is a drop too, with its code passed through SyncUp Live ([MyDevices.sendFile]).
 */
object Drops {
    /** A code from a QR or link (syncup://drop/…): SyncUp Share opens "Receive with a code" with it. */
    var pendingCode by androidx.compose.runtime.mutableStateOf<String?>(null)

    private fun failure(e: Throwable): String = when (e) {
        is HttpException -> runCatching { JSONObject(e.response()?.errorBody()?.string().orEmpty()).optString("error") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "Something went wrong. Please try again."
        is IOException -> "No connection — check the internet and try again."
        is CloudException -> e.message ?: "Couldn't send it."
        else -> e.message ?: "Couldn't send it."
    }

    private fun auth(context: Context) = TokenStore(context).token()?.let { "Bearer $it" }

    /** Upload [uri] and make its drop. [onProgress]: 0..1. */
    suspend fun send(context: Context, uri: Uri, onProgress: (Float) -> Unit = {}): Result<DropDto> = runCatching {
        val source = UploadSource.of(context, uri)
        val body = JsonObject().apply {
            addProperty("name", source.name)
            addProperty("size", source.size.coerceAtLeast(0))
            addProperty("mime", source.mime)
        }
        val devId = TokenStore(context).deviceId()
        val secret = DeviceRegistrar.deviceSecret(context)
        val signed = ApiClient.service.dropSign(auth(context), devId, secret, body)
        if (source.size > signed.maxBytes) throw CloudException("That's too big to send over the internet (up to ${signed.maxBytes / (1024 * 1024)} MB).")
        val result = CloudHttp.upload(signed.url, signed.params, source) { sent ->
            if (source.size > 0) onProgress((sent.toFloat() / source.size).coerceIn(0f, 1f))
        }
        val made = JsonObject().apply {
            add("result", JsonParser.parseString(result.toString()))
            addProperty("name", source.name)
            addProperty("mime", source.mime)
        }
        ApiClient.service.dropCreate(auth(context), devId, secret, made)
    }.recoverCatching { throw Exception(failure(it)) }

    /** What [code] is (to show before downloading). */
    suspend fun fetch(context: Context, code: String): Result<DropDto> = runCatching {
        ApiClient.service.dropFetch(auth(context), TokenStore(context).deviceId(), DeviceRegistrar.deviceSecret(context),
            com.agani.syncup.qr.Qr.codeOf(code))
    }.recoverCatching { throw Exception(failure(it)) }

    /** Save it to Downloads, through the app's own downloader (notification, Downloads page). */
    fun download(d: DropDto) {
        Downloads.start(DownloadRequest(url = d.url, mime = d.mime.ifBlank { null }), d.name.ifBlank { null })
    }

    fun sizeText(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 * 1024 -> "${(bytes + 1023) / 1024} KB"
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}
