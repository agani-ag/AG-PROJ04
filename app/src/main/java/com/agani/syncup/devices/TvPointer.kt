package com.agani.syncup.devices

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import java.lang.ref.WeakReference

/**
 * The remote's pointer on the TV (user, 3 Dec 2026): Remote → Swipe → Pointer on the phone moves a cursor here,
 * like a mouse. A tap on the phone clicks where it points, a hold long-presses, and two fingers scroll the part
 * under it. The cursor is drawn over SyncUp's own screen and the touches are made at its tip (MyDevices runs the
 * messages on the main thread). It fades after a while without moving and comes back on the next move.
 */
object TvPointer {
    /** A slow swipe across the whole pad moves the cursor this much of the TV's width (fast swipes go further). */
    private const val GAIN = 0.9f
    private const val SCROLL_GAIN = 1.2f
    private const val IDLE_MS = 15_000L

    private val main = Handler(Looper.getMainLooper())
    private var cursor: WeakReference<CursorView>? = null
    private var x = -1f  // the tip, in the window's pixels (-1: not placed yet → the middle)
    private var y = -1f
    private var lastMove = 0L

    private val fade = Runnable { cursor?.get()?.animate()?.alpha(0f)?.setDuration(300)?.start() }

    /** The phone turned the pointer on or off. */
    fun set(a: Activity?, on: Boolean) {
        if (!on) {
            endDrag()
            main.removeCallbacks(fade)
            cursor?.get()?.let { (it.parent as? ViewGroup)?.removeView(it) }
            cursor = null
            return
        }
        a?.let { show(it) }
    }

    /** Move by a share of the phone pad's width ([fx], [fy]). */
    fun move(a: Activity?, fx: Float, fy: Float) {
        val v = a?.let { show(it) } ?: return
        val root = a.window.decorView
        val w = root.width.toFloat()
        val h = root.height.toFloat()
        if (w <= 0f || h <= 0f) return
        x = (x + fx * w * GAIN).coerceIn(0f, w - 1f)
        y = (y + fy * w * GAIN).coerceIn(0f, h - 1f)
        // Glide to the new place over the time since the last move (one batch: a frame on the same Wi-Fi, more through
        // SyncUp Live), so the cursor moves smoothly without trailing behind.
        val now = SystemClock.uptimeMillis()
        val glide = (now - lastMove).coerceIn(12L, 50L)
        lastMove = now
        v.animate().translationX(x - v.tip).translationY(y - v.tip).setDuration(glide).setInterpolator(LinearInterpolator()).start()
    }

    /** Click (or long-press) where the cursor points. */
    fun click(a: Activity?, long: Boolean) {
        val v = a?.let { show(it) } ?: return
        endDrag()
        v.animate().cancel()
        v.translationX = x - v.tip
        v.translationY = y - v.tip
        v.scaleX = .78f
        v.scaleY = .78f
        v.animate().scaleX(1f).scaleY(1f).setDuration(if (long) 650 else 160).start()
        val (cx, cy) = x to y
        val down = SystemClock.uptimeMillis()
        val target = WeakReference(a)
        touch(a, MotionEvent.ACTION_DOWN, down, cx, cy)
        main.postDelayed({ target.get()?.let { touch(it, MotionEvent.ACTION_UP, down, cx, cy) } }, if (long) 700L else 60L)
    }

    // ---- scrolling: one long finger drag that starts at the cursor and follows the phone's two fingers
    private var dragDown = 0L
    private var dragIn: WeakReference<Activity>? = null
    private var dx = 0f
    private var dy = 0f
    private val dragDone = Runnable { endDrag() }

    fun scroll(a: Activity?, fx: Float, fy: Float, end: Boolean) {
        if (a == null) return
        if (dragDown == 0L && fx == 0f && fy == 0f) return
        show(a) ?: return
        val w = a.window.decorView.width.toFloat()
        if (dragDown == 0L || dragIn?.get() !== a) {
            endDrag()
            dragDown = SystemClock.uptimeMillis()
            dragIn = WeakReference(a)
            dx = x
            dy = y
            touch(a, MotionEvent.ACTION_DOWN, dragDown, dx, dy)
        }
        dx += fx * w * SCROLL_GAIN
        dy += fy * w * SCROLL_GAIN
        touch(a, MotionEvent.ACTION_MOVE, dragDown, dx, dy)
        main.removeCallbacks(dragDone)
        // Fingers lifted on the phone: let go here too (a quick flick keeps gliding, like a touch screen).
        if (end) endDrag() else main.postDelayed(dragDone, 400)
    }

    private fun endDrag() {
        main.removeCallbacks(dragDone)
        val a = dragIn?.get()
        if (dragDown != 0L && a != null) touch(a, MotionEvent.ACTION_UP, dragDown, dx, dy)
        dragDown = 0L
        dragIn = null
    }

    /** The cursor, on the screen that's showing now (it moves along when another SyncUp screen opens). */
    private fun show(a: Activity): CursorView? {
        val decor = a.window?.decorView as? ViewGroup ?: return null
        var v = cursor?.get()
        if (v == null || v.parent !== decor) {
            (v?.parent as? ViewGroup)?.removeView(v)
            v = CursorView(a)
            decor.addView(v, FrameLayout.LayoutParams(v.sizePx, v.sizePx, Gravity.TOP or Gravity.START))
            cursor = WeakReference(v)
            if (x < 0f || x >= decor.width || y >= decor.height) {
                x = decor.width / 2f
                y = decor.height / 2f
            }
            v.translationX = x - v.tip
            v.translationY = y - v.tip
        }
        if (v.alpha < 1f) v.animate().alpha(1f).setDuration(120).start()
        main.removeCallbacks(fade)
        main.postDelayed(fade, IDLE_MS)
        return v
    }

    /** A finger on SyncUp's screen at ([px], [py]), as the touch screen would send it. */
    private fun touch(a: Activity, action: Int, downTime: Long, px: Float, py: Float) {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { x = px; y = py; pressure = 1f; size = 1f })
        val e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 1, props, coords, 0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_TOUCHSCREEN, 0)
        runCatching { a.dispatchTouchEvent(e) }
        e.recycle()
    }
}

/** A mouse arrow: white with a dark edge and a soft shadow, its tip at ([tip], [tip]). Touches pass through it. */
@SuppressLint("ViewConstructor")
private class CursorView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val unit = 1.8f * d  // the arrow is 20 units tall ≈ 36 dp
    val tip = 4f * d
    val sizePx = (tip * 2 + 21 * unit).toInt()
    private val arrow = Path().apply {
        moveTo(0f, 0f); lineTo(0f, 17f * unit); lineTo(4.2f * unit, 13.2f * unit); lineTo(6.9f * unit, 19.4f * unit)
        lineTo(9.7f * unit, 18.2f * unit); lineTo(7.1f * unit, 12.1f * unit); lineTo(12.6f * unit, 12.1f * unit); close()
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.FILL
        setShadowLayer(3f * d, 0f, 1.5f * d, 0x66000000)
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF1F2937.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * d
        strokeJoin = Paint.Join.ROUND
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)  // for the shadow
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        outlineProvider = null
        elevation = 1000f  // above everything on SyncUp's screen
        pivotX = tip
        pivotY = tip
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(tip, tip)
        canvas.drawPath(arrow, fill)
        canvas.drawPath(arrow, edge)
        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false
}
