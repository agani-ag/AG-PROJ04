package com.agani.syncup.calls

import android.content.Context
import android.view.OrientationEventListener
import android.view.WindowManager
import org.webrtc.VideoFrame
import org.webrtc.VideoProcessor
import org.webrtc.VideoSink
import kotlin.math.abs

/** How the phone is held, as a display's rotation (0, 90, 180, 270), from its sensor's [degrees]. [last] stays while
 *  it's in between two sides or lies flat; -1: not known yet. */
internal fun heldAs(degrees: Int, last: Int): Int {
    if (degrees < 0) return last
    val side = (degrees + 45) / 90 % 4 * 90
    val off = abs((degrees - side + 540) % 360 - 180)
    return if (off <= 30) (360 - side) % 360 else last
}

/** What a camera picture's rotation needs on top, when the phone is [held] another way than its [screen] is turned. */
internal fun turnBy(held: Int, screen: Int, front: Boolean): Int =
    if (held < 0) 0 else ((if (front) held - screen else screen - held) + 360) % 360

/**
 * My camera's picture, the right way up for the other side however I hold the phone. The library turns it with the
 * screen, and the screen stays as it is when rotation is locked: held sideways, they saw me lying on my side.
 */
internal class Upright(private val c: TalkCall, context: Context) : OrientationEventListener(context), VideoProcessor {
    @Suppress("DEPRECATION")
    private val screen = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
    @Volatile private var held = -1
    @Volatile private var out: VideoSink? = null

    override fun onOrientationChanged(degrees: Int) { held = heldAs(degrees, held) }
    override fun setSink(sink: VideoSink?) { out = sink }
    override fun onCapturerStarted(success: Boolean) {}
    override fun onCapturerStopped() {}

    override fun onFrameCaptured(frame: VideoFrame) {
        val by = turnBy(held, screen.rotation * 90, c.front)
        c.tilt = by
        out?.onFrame(frame.turned(by))
    }
}

/** The same picture with another rotation; it shares the picture, so there's nothing to give back. */
internal fun VideoFrame.turned(by: Int): VideoFrame = if (by == 0) this else VideoFrame(buffer, (rotation + by + 360) % 360, timestampNs)
