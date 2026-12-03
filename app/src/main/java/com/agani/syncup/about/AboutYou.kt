package com.agani.syncup.about

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agani.syncup.data.ApiClient
import com.agani.syncup.data.TokenStore
import com.agani.syncup.data.User
import com.google.gson.JsonObject
import org.json.JSONObject
import retrofit2.HttpException
import java.io.IOException
import java.util.Calendar

/**
 * About the person (user, 2 Dec 2026): date of birth and gender, asked the first time Pesu (18+) or Cycle (whose
 * diary) opens. Signed in, they're the account's (saved on the server, the same on every phone); signed out, this
 * phone keeps its own. Signing in fills what the account doesn't have yet from the phone. Both can be changed any
 * time, by the person, no admin needed (user, 3 Dec 2026): Settings → About you, the account page, Cycle's settings.
 */
object AboutYou {
    private const val PREFS = "about_you"
    const val FEMALE = "female"
    const val MALE = "male"
    const val OTHER = "other"

    var signedIn by mutableStateOf(false)
        private set
    private var accountId: String? = null
    private var accountDob by mutableStateOf<String?>(null)
    private var accountGender by mutableStateOf("")
    private var localDob by mutableStateOf<String?>(null)
    private var localGender by mutableStateOf("")
    private var started = false

    /** MainActivity: the account's user changed (from a save, a sync, a sign-in). */
    var onAccountUser: ((User) -> Unit)? = null

    fun init(context: Context) {
        if (started) return
        started = true
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        localDob = p.getString("dob", null)
        localGender = p.getString("gender", "").orEmpty()
    }

    /** "YYYY-MM-DD", or null when not given yet. */
    val dob: String? get() = if (signedIn) accountDob else localDob
    /** "female", "male", "other" or "". */
    val gender: String get() = if (signedIn) accountGender else localGender

    /** Whole years old today (null = no date of birth yet). */
    val age: Int? get() = dob?.let { ageOf(it) }

    fun ageOf(dob: String, today: Calendar = Calendar.getInstance()): Int? {
        val parts = dob.split("-").mapNotNull { it.toIntOrNull() }
        if (parts.size != 3) return null
        val (y, m, d) = parts
        val ty = today.get(Calendar.YEAR)
        val tm = today.get(Calendar.MONTH) + 1
        val td = today.get(Calendar.DAY_OF_MONTH)
        return ty - y - if (tm < m || (tm == m && td < d)) 1 else 0
    }

    /** The signed-in user (null = signed out). Keeps a value saved here a moment ago if a slower answer lacks it. */
    fun setAccount(context: Context, user: User?) {
        init(context)
        if (user == null) {
            signedIn = false
            accountId = null
            accountDob = null
            accountGender = ""
            return
        }
        val same = user.id == accountId
        accountId = user.id
        accountDob = user.dateOfBirth?.takeIf { it.isNotBlank() } ?: if (same) accountDob else null
        accountGender = user.gender?.takeIf { it.isNotBlank() } ?: if (same) accountGender else ""
        signedIn = true
    }

    /** Signed in: what the account doesn't have yet comes from this phone (asked while signed out). */
    suspend fun fillAccountBlanks(context: Context) {
        if (!signedIn) return
        val dob = localDob.takeIf { accountDob == null }
        val gender = localGender.takeIf { accountGender.isBlank() && it.isNotBlank() }
        if (dob != null || gender != null) save(context, dob, gender)
    }

    /** Save what was asked for (null = unchanged). An error to show, or null. */
    suspend fun save(context: Context, dob: String?, gender: String?): String? {
        init(context)
        if (!signedIn) {
            val e = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            if (dob != null) { localDob = dob; e.putString("dob", dob) }
            if (gender != null) { localGender = gender; e.putString("gender", gender) }
            e.apply()
            return null
        }
        val token = TokenStore(context).token() ?: return "Please sign in again."
        val body = JsonObject().apply {
            dob?.let { addProperty("date_of_birth", it) }
            gender?.let { addProperty("gender", it) }
        }
        return try {
            val user = ApiClient.service.aboutUpdate("Bearer $token", body).user ?: return "Couldn't save. Please try again."
            accountDob = user.dateOfBirth?.takeIf { it.isNotBlank() } ?: accountDob
            accountGender = user.gender ?: accountGender
            onAccountUser?.invoke(user)
            null
        } catch (e: HttpException) {
            runCatching { JSONObject(e.response()?.errorBody()?.string().orEmpty()).optString("message") }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: "Couldn't save. Please try again."
        } catch (e: IOException) {
            "No connection — check the internet and try again."
        }
    }
}
