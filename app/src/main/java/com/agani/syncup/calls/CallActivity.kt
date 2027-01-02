package com.agani.syncup.calls

import android.Manifest
import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color as AColor
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.agani.syncup.pesu.PesuPersonDto
import com.agani.syncup.ui.theme.AgHubTheme
import kotlinx.coroutines.launch

/**
 * The call screen: ringing (also over the lock screen), calling, and the call itself. A window of its own, so SyncUp
 * stays usable next to it; a video call shrinks to a small window when it's left. The call lives in [Calls] — closing
 * this screen doesn't end it.
 */
class CallActivity : ComponentActivity() {
    private var small by mutableStateOf(false)
    private var shown by mutableStateOf(false)
    /** What to do once the permissions are answered. */
    private var then: ((camera: Boolean) -> Unit)? = null
    private var wantCamera = false
    private var near: PowerManager.WakeLock? = null

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Calls.init(this)
        enableEdgeToEdge(SystemBarStyle.dark(AColor.TRANSPARENT), SystemBarStyle.dark(AColor.TRANSPARENT))
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_VOICE_CALL
        setContent {
            AgHubTheme(darkTheme = true) {
                val c = Calls.now
                // No call (any more): this screen has nothing to show.
                LaunchedEffect(c == null, pending) { if (c == null && !pending) finishAndRemoveTask() }
                val video = c != null && !c.over && (c.cam != null || (c.up && c.farCam))
                val ear = c != null && !c.over && !c.ringingHere && !video && shown && Calls.audio.route == CallRoute.EARPIECE
                DisposableEffect(ear) {
                    if (ear) near(true)
                    onDispose { near(false) }
                }
                LaunchedEffect(video, c?.ringingHere) {
                    val on = video || c?.ringingHere == true
                    if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    volumeControlStream = if (c?.ringingHere == true) AudioManager.STREAM_RING else AudioManager.STREAM_VOICE_CALL
                    pip(video && c?.up == true)
                }
                BackHandler { leave() }
                if (c != null) CallScreen(
                    c, small = small,
                    onAnswer = { camera -> allow(camera) { cam -> Calls.answer(cam) } },
                    onCamera = { on -> if (!on) Calls.setCam(false) else allow(true) { cam -> if (cam) Calls.setCam(true)?.let(::say) else say("Allow the camera for SyncUp to show yourself.") } },
                    onLeave = ::leave,
                )
            }
        }
        if (savedInstanceState == null) read(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)
    }

    /** Something is on its way (a permission question, the server asked who's ringing): don't close yet. */
    private var pending by mutableStateOf(false)

    private fun read(i: Intent) {
        when (i.getStringExtra(DO)) {
            "call" -> {
                i.removeExtra(DO)
                if (Calls.busy) return
                val video = i.getBooleanExtra(VIDEO, false)
                val who = PesuPersonDto(code = i.getStringExtra(CODE).orEmpty(), shown = i.getStringExtra(SHOWN).orEmpty(), name = i.getStringExtra(NAME).orEmpty())
                val chat = i.getLongExtra(CHAT, 0)
                val support = i.getBooleanExtra(SUPPORT, false)
                allow(video) { cam -> Calls.start(this, chat, who, video, cam, support) }
            }
            "show", "answer" -> {
                val id = i.getStringExtra(ID) ?: return
                val answer = i.getStringExtra(DO) == "answer"
                val support = i.getBooleanExtra(SUPPORT, false)
                i.removeExtra(DO)
                if (Calls.now?.id == id) { if (answer) answerNow() ; return }
                pending = true
                lifecycleScope.launch {
                    val there = Calls.known(this@CallActivity, id, support)
                    if (!there) say("The call has ended.") else if (answer) answerNow()
                    if (then == null) pending = false
                }
            }
        }
    }

    private fun answerNow() {
        val c = Calls.now?.takeIf { it.ringingHere } ?: return
        allow(c.video) { cam -> Calls.answer(cam) }
    }

    // ------------------------------------------------------------------------------------------------ permissions
    private fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    /** [go] once the microphone is allowed; without the camera, the call goes on without it. */
    private fun allow(camera: Boolean, go: (camera: Boolean) -> Unit) {
        then = go
        wantCamera = camera
        val need = buildList {
            if (!has(Manifest.permission.RECORD_AUDIO)) add(Manifest.permission.RECORD_AUDIO)
            if (camera && !has(Manifest.permission.CAMERA)) add(Manifest.permission.CAMERA)
        }
        if (need.isEmpty()) { allowed(); return }
        pending = true
        val lock = getSystemService(KeyguardManager::class.java)
        // Android asks only on an unlocked phone.
        if (Build.VERSION.SDK_INT >= 26 && lock.isKeyguardLocked) lock.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { ask.launch(need.toTypedArray()) }
            override fun onDismissCancelled() { then = null; pending = false }
            override fun onDismissError() { then = null; pending = false }
        }) else ask.launch(need.toTypedArray())
    }

    private fun allowed() {
        val go = then ?: return
        then = null
        if (has(Manifest.permission.RECORD_AUDIO)) go(wantCamera && has(Manifest.permission.CAMERA))
        else {
            say("Allow the microphone for SyncUp to talk.")
            // Refused for good: Android doesn't ask again, only the settings page helps.
            if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO))
                runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
        }
        pending = false
    }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    // ------------------------------------------------------------------------------------------------ leaving the screen
    private fun canShrink() = Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun pip(on: Boolean) {
        if (!canShrink() || Build.VERSION.SDK_INT < 31) return
        runCatching { setPictureInPictureParams(PictureInPictureParams.Builder().setAspectRatio(Rational(3, 4)).setAutoEnterEnabled(on).build()) }
    }

    /** Back to SyncUp (or whatever was in front): a video call stays as a small window, a voice call in the strip. */
    private fun leave() {
        val c = Calls.now
        if (c == null || c.over) { finishAndRemoveTask(); return }
        if (c.ringingHere) { moveTaskToBack(true); return }
        if (!shrink(c)) moveTaskToBack(true)
    }

    private fun shrink(c: TalkCall): Boolean {
        if (!canShrink() || !c.up || (c.cam == null && !c.farCam)) return false
        return Build.VERSION.SDK_INT >= 26 && runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(3, 4)).build()) }.getOrDefault(false)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31) Calls.now?.let { if (!it.over && then == null) shrink(it) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        small = isInPictureInPictureMode
    }

    /** A volume key while it rings turns the ring off. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = Calls.volumeKey(event, seen = true) || super.dispatchKeyEvent(event)

    /** In front with the screen on since (0: not now). */
    private var litAt = 0L

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && litAt == 0L && getSystemService(PowerManager::class.java).isInteractive) litAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        shown = true
        Calls.screen(true)
    }

    override fun onStop() {
        shown = false
        // The screen doesn't go dark by itself while it rings here: it was the power key. That turns the ring off too.
        if (litAt > 0 && SystemClock.elapsedRealtime() - litAt > 700 && !getSystemService(PowerManager::class.java).isInteractive) Calls.quiet(seen = true)
        litAt = 0
        Calls.screen(false)
        super.onStop()
    }

    override fun onDestroy() {
        near(false)
        super.onDestroy()
    }

    /** At the ear: the screen goes dark and doesn't feel the cheek. */
    private fun near(on: Boolean) {
        if (on) {
            val p = getSystemService(PowerManager::class.java)
            if (!p.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
            if (near == null) near = p.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "syncup:call").apply { setReferenceCounted(false) }
            runCatching { near?.acquire(4 * 60 * 60 * 1000L) }
        } else runCatching { if (near?.isHeld == true) near?.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
    }

    companion object {
        private const val DO = "do"
        private const val ID = "id"
        private const val CHAT = "chat"
        private const val VIDEO = "video"
        private const val CODE = "code"
        private const val SHOWN = "shown"
        private const val NAME = "name"
        private const val SUPPORT = "support"

        private fun intent(context: Context) = Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)

        /** The call that's on; [ringing]: one that rings (this run of SyncUp may not know it any more when it's tapped). */
        fun show(context: Context, ringing: TalkCall? = null): Intent =
            intent(context).apply { if (ringing != null) putExtra(DO, "show").putExtra(ID, ringing.id).putExtra(SUPPORT, ringing.support) }

        internal fun answer(context: Context, c: TalkCall): Intent = intent(context).putExtra(DO, "answer").putExtra(ID, c.id).putExtra(SUPPORT, c.support)

        /** Call the other person in a chat; [support]: see [Calls.start]. */
        fun call(context: Context, chat: Long, peer: PesuPersonDto, video: Boolean, support: Boolean = false): Intent = intent(context)
            .putExtra(DO, "call").putExtra(CHAT, chat).putExtra(VIDEO, video).putExtra(SUPPORT, support)
            .putExtra(CODE, peer.code).putExtra(SHOWN, peer.shown).putExtra(NAME, peer.name)
    }
}
