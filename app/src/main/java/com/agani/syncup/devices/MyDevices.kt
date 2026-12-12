package com.agani.syncup.devices

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agani.syncup.MainActivity
import com.agani.syncup.home.TvMode
import com.agani.syncup.live.Live
import com.agani.syncup.live.LiveMessage
import org.json.JSONObject
import java.lang.ref.WeakReference

/** Another device signed in to the same account, with SyncUp open now. */
data class OtherDevice(val dev: String, val name: String, val model: String, val tv: Boolean, val seenMs: Long,
                       /** A TV on a home network: where the remote can reach it straight (LocalLink). */
                       val lan: LocalLink.Info? = null)

/** Something another of my devices sent here, waiting for an answer on screen. */
data class Incoming(val from: String, val kind: String, val text: String = "", val url: String = "", val title: String = "",
                    val code: String = "", val name: String = "", val size: Long = 0)

/**
 * My devices (user, 2 Dec 2026): every device signed in to the same account meets in its account room on SyncUp Live
 * (live/Live.kt) while SyncUp is open. Each says "here" (its name, and whether it's a TV) when it connects or is asked
 * ("roll"); then any of them can send another one:
 *  - the remote's keys (arrows, OK, Back, play / pause…, typing), volume and Home — run on that device's screen;
 *  - the remote's pointer (a cursor that clicks and scrolls, TvPointer);
 *  - text or a link, a page to continue there, or a file (a drop's code) — shown there to open, copy or download.
 * Messages carry "to" (the device's own room name), so a device only acts on what's for it. Same account only:
 * nothing reaches anyone else's devices.
 */
object MyDevices {
    private const val BEAT_MS = 60_000L
    private const val STALE_MS = 150_000L
    private val DPAD_KEYS = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
    )
    val online = mutableStateListOf<OtherDevice>()
    /** A TV of mine has SyncUp open right now (user, 12 Dec 2026: the Remote shows only then). */
    val tvOnline: Boolean get() = online.any { it.tv }
    /** The account has a TV (from the server's user, or one that said "here" just now). */
    var accountHasTv by mutableStateOf(false)
    var incoming by mutableStateOf<Incoming?>(null)
    /** MainActivity: go to the main page (the remote's Home). */
    var onHome: (() -> Unit)? = null

    private lateinit var app: Context
    private var current: WeakReference<Activity>? = null

    /** Signed in and on Live: the account's room exists. Compose state (follows [Live.state]). */
    val available: Boolean get() = Live.state == Live.State.ON && acctRoom != null

    private val acctRoom: String? get() = Live.rooms.firstOrNull { it.startsWith("acct:") }
    private val myDev: String? get() = Live.rooms.firstOrNull { it.startsWith("dev:") }

    fun init(application: Application) {
        if (::app.isInitialized) return
        app = application
        // The screen on top: the remote's keys go to it.
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) { current = WeakReference(activity) }
            override fun onActivityPaused(activity: Activity) { if (current?.get() === activity) current = null }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        // Going to the background: my other devices hear "bye" (their Remote goes at once), and this list starts again.
        Live.onClosing {
            acctRoom?.let { Live.publish(it, base("bye")) }
            online.clear()
        }
        // While open: "here" again every minute, and devices not heard from for a while are dropped — a TV switched
        // off or off the internet can't say "bye".
        val beat = android.os.Handler(android.os.Looper.getMainLooper())
        beat.postDelayed(object : Runnable {
            override fun run() {
                if (available) announce()
                val stale = System.currentTimeMillis() - STALE_MS
                online.removeAll { it.seenMs < stale }
                beat.postDelayed(this, BEAT_MS)
            }
        }, BEAT_MS)
        // Same Wi-Fi: the remote's messages that came straight here (the key is this TV's own, so they're for it).
        LocalLink.onMessage = { d -> if (d.optString("op") == "cmd") run(d) }
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
                LocalLink.stop()
                TvPointer.set(null, false)
            }
        })
    }

    /** This device's name as others see it: "Living room TV", "Pixel 8"… */
    fun myName(): String {
        val named = runCatching { Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
        return named?.takeIf { it.isNotBlank() } ?: Build.MODEL.orEmpty().ifBlank { "Android device" }
    }

    private fun base(op: String) = JSONObject().put("kind", "dev").put("op", op).put("from", myDev).put("fromName", myName())

    /** Say "I'm here" to my other devices. */
    fun announce() {
        val room = acctRoom ?: return
        val tv = TvMode.isTv(app)
        val here = base("here").put("model", Build.MODEL).put("tv", tv)
        // A TV says where on the home network its remote can reach it straight (only my own devices hear this).
        if (tv) LocalLink.serve()?.let { i ->
            here.put("lan", JSONObject().put("ips", org.json.JSONArray(i.ips)).put("port", i.port).put("key", i.key))
        }
        Live.publish(room, here)
    }

    /** Ask my other devices to say they're here (the list starts again). */
    fun roll() {
        val room = acctRoom ?: return
        online.clear()
        Live.publish(room, base("roll"))
        announce()
    }

    /** Signed out, or Live went away: nobody to talk to. */
    fun clear() = online.clear()

    // ------------------------------------------------------------------ sending
    private fun cmd(to: OtherDevice, cmd: String, extra: JSONObject.() -> Unit = {}): Boolean {
        val data = base("cmd").put("to", to.dev).put("cmd", cmd).apply(extra)
        // Same Wi-Fi: straight to it; otherwise (or if that line breaks) through SyncUp Live.
        if (LocalLink.send(to.dev, data) { relay(it) }) return true
        return relay(data)
    }

    private fun relay(data: JSONObject): Boolean {
        val room = acctRoom ?: return false
        return Live.publish(room, data)
    }

    /** The remote opened for [to]: a straight line to it when it's on a home network (tried quietly). */
    fun openDirect(to: OtherDevice) {
        val lan = to.lan ?: return
        LocalLink.open(to.dev, lan, base("hi"))
    }

    fun closeDirect() = LocalLink.close()

    fun key(to: OtherDevice, code: Int) = cmd(to, "key") { put("code", code) }
    fun type(to: OtherDevice, text: String) = cmd(to, "type") { put("text", text.take(500)) }
    /** Live typing: [n] letters deleted (Backspace [n] times there). */
    fun delete(to: OtherDevice, n: Int) = cmd(to, "del") { put("n", n.coerceIn(1, 500)) }
    fun volume(to: OtherDevice, dir: String) = cmd(to, "volume") { put("dir", dir) }
    fun home(to: OtherDevice) = cmd(to, "home")
    fun sendText(to: OtherDevice, text: String) = cmd(to, "text") { put("text", text.take(4000)) }
    fun openPage(to: OtherDevice, url: String, title: String) = cmd(to, "open") { put("url", url.take(2000)); put("title", title.take(200)) }
    fun sendFile(to: OtherDevice, code: String, name: String, size: Long) =
        cmd(to, "drop") { put("code", code); put("name", name.take(120)); put("size", size) }

    // The pointer (TvPointer): moves are shares of the phone pad's width, so any pad fits any TV.
    fun pointer(to: OtherDevice, on: Boolean) = cmd(to, "pointer") { put("on", on) }
    fun pointerMove(to: OtherDevice, fx: Float, fy: Float) = cmd(to, "move") { put("x", short(fx)); put("y", short(fy)) }
    fun click(to: OtherDevice, long: Boolean = false) = cmd(to, "click") { if (long) put("long", true) }
    fun scroll(to: OtherDevice, fx: Float, fy: Float, end: Boolean) =
        cmd(to, "scroll") { put("x", short(fx)); put("y", short(fy)); if (end) put("end", true) }
    private fun short(f: Float): Double = Math.round(f * 10_000.0) / 10_000.0

    // ------------------------------------------------------------------ receiving (LiveRoutes, main thread)
    fun handle(m: LiveMessage) {
        val d = m.data
        val from = d.optString("from")
        if (from.isBlank() || from == myDev) return
        when (d.optString("op")) {
            "here" -> {
                val lan = d.optJSONObject("lan")?.let { o ->
                    val ips = o.optJSONArray("ips")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty().filter { it.isNotBlank() }
                    LocalLink.Info(ips.take(4), o.optInt("port"), o.optString("key"))
                        .takeIf { ips.isNotEmpty() && it.port in 1..65535 && it.key.length >= 16 }
                }
                val dev = OtherDevice(from, d.optString("fromName").ifBlank { "A device" }, d.optString("model"), d.optBoolean("tv"),
                    System.currentTimeMillis(), lan)
                val i = online.indexOfFirst { it.dev == from }
                if (i >= 0) online[i] = dev else online += dev
                if (dev.tv) accountHasTv = true
                online.sortWith(compareByDescending<OtherDevice> { it.tv }.thenBy { it.name.lowercase() })
            }
            "roll" -> announce()
            "bye" -> online.removeAll { it.dev == from }
            "cmd" -> if (d.optString("to") == myDev) run(d)
        }
    }

    private fun run(d: JSONObject) {
        val fromName = d.optString("fromName").ifBlank { "your other device" }
        when (d.optString("cmd")) {
            "key" -> press(d.optInt("code"))
            "del" -> repeat(d.optInt("n").coerceIn(0, 500)) { press(KeyEvent.KEYCODE_DEL) }
            "type" -> typeHere(d.optString("text"))
            "volume" -> {
                val am = app.getSystemService(AudioManager::class.java) ?: return
                val dir = when (d.optString("dir")) {
                    "up" -> AudioManager.ADJUST_RAISE
                    "down" -> AudioManager.ADJUST_LOWER
                    else -> AudioManager.ADJUST_TOGGLE_MUTE
                }
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
            }
            "home" -> {
                onHome?.invoke() ?: app.startActivity(Intent(app, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            "text" -> incoming = Incoming(fromName, "text", text = d.optString("text"))
            "open" -> incoming = Incoming(fromName, "open", url = d.optString("url"), title = d.optString("title"))
            "drop" -> incoming = Incoming(fromName, "drop", code = d.optString("code"), name = d.optString("name"), size = d.optLong("size"))
            "pointer" -> TvPointer.set(current?.get(), d.optBoolean("on"))
            "move" -> TvPointer.move(current?.get(), d.optDouble("x", 0.0).toFloat(), d.optDouble("y", 0.0).toFloat())
            "click" -> TvPointer.click(current?.get(), d.optBoolean("long"))
            "scroll" -> TvPointer.scroll(current?.get(), d.optDouble("x", 0.0).toFloat(), d.optDouble("y", 0.0).toFloat(), d.optBoolean("end"))
        }
    }

    /** A remote key on whatever SyncUp shows now (arrows and OK move focus like a TV remote's). */
    private fun press(code: Int) {
        val a = current?.get() ?: return
        a.runOnUiThread {
            if (code == KeyEvent.KEYCODE_BACK) {
                (a as? ComponentActivity)?.onBackPressedDispatcher?.onBackPressed()
                return@runOnUiThread
            }
            // A real remote's key first takes the screen out of touch mode, so arrows move a visible focus; keys
            // sent here don't, so do it the same way (the content view asks for focus "from touch").
            if (KeyEvent.isGamepadButton(code) || code in DPAD_KEYS) {
                val root = a.findViewById<android.view.ViewGroup>(android.R.id.content)?.getChildAt(0)
                if (root != null && root.isInTouchMode) root.requestFocusFromTouch()
            }
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0)
            val handled = a.dispatchKeyEvent(down)
            a.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
            // Play / pause and next / previous: the screen didn't take it — the music player (its media session) does.
            if (!handled && KeyEvent.isMediaSessionKey(code)) {
                app.getSystemService(AudioManager::class.java)?.let { am ->
                    am.dispatchMediaKeyEvent(down)
                    am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
                }
            }
        }
    }

    /** Typing from the remote: into the box that has the focus; when it can't be typed key by key, it's copied. */
    private fun typeHere(text: String) {
        val a = current?.get() ?: return
        a.runOnUiThread {
            val events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray())
            if (events != null) {
                events.forEach { a.dispatchKeyEvent(it) }
            } else {
                app.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("From your phone", text))
                Toast.makeText(app, "Text from your phone is copied — paste it.", Toast.LENGTH_LONG).show()
            }
        }
    }
}
