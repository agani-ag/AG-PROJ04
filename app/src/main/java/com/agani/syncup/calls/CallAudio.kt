package com.agani.syncup.calls

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Where a call is heard. */
enum class CallRoute(val label: String) { EARPIECE("Phone"), SPEAKER("Speaker"), WIRED("Headset"), BLUETOOTH("Bluetooth") }

/**
 * A call's sound on this phone: the phone's "in a call" mode, music and radio paused meanwhile, and where it's heard.
 * A headset that gets connected is used at once; otherwise a video call starts on the speaker, a voice call at the ear.
 */
@Suppress("DEPRECATION")  // the old ways are for Android 11 and older
class CallAudio(context: Context) {
    private val app = context.applicationContext
    private val am = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var on = false
    private var video = false
    private var focus: AudioFocusRequest? = null
    private var tone: ToneGenerator? = null

    var route by mutableStateOf(CallRoute.EARPIECE)
        private set
    var routes by mutableStateOf(listOf(CallRoute.SPEAKER))
        private set

    /** A phone call (the SIM's) is going on over this one. */
    val phoneCall: Boolean get() = am.mode == AudioManager.MODE_IN_CALL

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = look()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = look()
    }
    private val listener = AudioManager.OnAudioFocusChangeListener { }

    fun start(video: Boolean) {
        if (on) return
        on = true
        this.video = video
        if (Build.VERSION.SDK_INT >= 26) {
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setOnAudioFocusChangeListener(listener, main).build().also { runCatching { am.requestAudioFocus(it) } }
        } else am.requestAudioFocus(listener, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        routes = emptyList()
        am.registerAudioDeviceCallback(devices, main)
        look()
    }

    fun stop() {
        tone(null)
        if (!on) return
        on = false
        am.unregisterAudioDeviceCallback(devices)
        if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice()
        else {
            runCatching { am.isBluetoothScoOn = false; am.stopBluetoothSco() }
            am.isSpeakerphoneOn = false
        }
        am.mode = AudioManager.MODE_NORMAL
        if (Build.VERSION.SDK_INT >= 26) focus?.let { am.abandonAudioFocusRequest(it) } else am.abandonAudioFocus(listener)
        focus = null
    }

    private fun kind(d: AudioDeviceInfo): CallRoute? = when (d.type) {
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> CallRoute.EARPIECE
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> CallRoute.SPEAKER
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> CallRoute.WIRED
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID -> CallRoute.BLUETOOTH
        else -> null
    }

    private fun all(): List<AudioDeviceInfo> =
        if (Build.VERSION.SDK_INT >= 31) am.availableCommunicationDevices else am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

    /** What there is now: something newly connected is used at once, something gone is given up. */
    private fun look() {
        if (!on) return
        val now = all().mapNotNull(::kind).distinct().let { l -> if (CallRoute.WIRED in l) l - CallRoute.EARPIECE else l }.sorted().ifEmpty { listOf(CallRoute.SPEAKER) }
        val before = routes
        if (now == before) return
        routes = now
        val headset = listOf(CallRoute.BLUETOOTH, CallRoute.WIRED).firstOrNull { it in now && it !in before }
        when {
            headset != null -> pick(headset)
            before.isEmpty() || route !in now -> pick(usual(now))
        }
    }

    private fun usual(now: List<CallRoute>) = when {
        CallRoute.BLUETOOTH in now -> CallRoute.BLUETOOTH
        CallRoute.WIRED in now -> CallRoute.WIRED
        !video && CallRoute.EARPIECE in now -> CallRoute.EARPIECE
        else -> CallRoute.SPEAKER
    }

    /** The camera was turned on in a voice call: held in front of the face, so the speaker. */
    fun nowVideo() {
        video = true
        if (on && route == CallRoute.EARPIECE) pick(CallRoute.SPEAKER)
    }

    fun pick(r: CallRoute) {
        if (!on) return
        route = r
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                all().firstOrNull { kind(it) == r }?.let { am.setCommunicationDevice(it) }
            } else {
                if (r == CallRoute.BLUETOOTH) { am.startBluetoothSco(); am.isBluetoothScoOn = true }
                else if (am.isBluetoothScoOn) { am.isBluetoothScoOn = false; am.stopBluetoothSco() }
                am.isSpeakerphoneOn = r == CallRoute.SPEAKER
            }
        }
    }

    /** ToneGenerator.TONE_SUP_RINGTONE ("it's ringing there"), a busy tone, a beep at the end… null: quiet. */
    fun tone(which: Int?, ms: Int = -1) {
        runCatching { tone?.stopTone(); tone?.release() }
        tone = null
        if (which == null) return
        runCatching { tone = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70).also { it.startTone(which, ms) } }
    }
}
