package com.betterflix.tv.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View

/**
 * Smooth Fire TV D-Pad virtual mouse cursor overlay.
 * - Moves cursor smoothly with acceleration when holding D-Pad arrows.
 * - Auto-scrolls target view when cursor hits top/bottom/left/right edge.
 * - Dispatches real touch DOWN/UP click events at cursor coordinates on DPAD_CENTER / ENTER.
 */
class VirtualCursorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var targetView: View? = null
    var cursorEnabled: Boolean = true
        set(value) {
            field = value
            if (!value) stopMovement()
            invalidate()
        }

    var cursorX: Float = 640f
        private set
    var cursorY: Float = 360f
        private set

    private var initializedPosition = false
    private var dx = 0
    private var dy = 0
    private var holdFrames = 0
    private var lastInteractionMs = SystemClock.uptimeMillis()

    private val handler = Handler(Looper.getMainLooper())
    private val moveRunnable = object : Runnable {
        override fun run() {
            if (dx == 0 && dy == 0 || !cursorEnabled) return
            holdFrames++
            val speed = (BASE_SPEED + (holdFrames * ACCEL_STEP).coerceAtMost(MAX_EXTRA_SPEED))
            val nextX = cursorX + dx * speed
            val nextY = cursorY + dy * speed

            // Edge auto-scrolling
            if (nextY < EDGE_SCROLL_MARGIN && dy < 0) {
                dispatchScroll(0f, SCROLL_AMOUNT)
            } else if (nextY > height - EDGE_SCROLL_MARGIN && dy > 0) {
                dispatchScroll(0f, -SCROLL_AMOUNT)
            }

            cursorX = nextX.coerceIn(8f, (width - 8).coerceAtLeast(8).toFloat())
            cursorY = nextY.coerceIn(8f, (height - 8).coerceAtLeast(8).toFloat())
            lastInteractionMs = SystemClock.uptimeMillis()
            invalidate()
            handler.postDelayed(this, FRAME_DELAY_MS)
        }
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E50914")
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        strokeJoin = Paint.Join.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(90, 229, 9, 20)
        style = Paint.Style.FILL
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!initializedPosition && w > 0 && h > 0) {
            cursorX = w / 2f
            cursorY = h / 2f
            initializedPosition = true
        }
    }

    fun handleKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!cursorEnabled) return false
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { startDir(-1, dy); true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { startDir(1, dy); true }
            KeyEvent.KEYCODE_DPAD_UP -> { startDir(dx, -1); true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { startDir(dx, 1); true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (event.repeatCount == 0) {
                    dispatchClick(cursorX, cursorY)
                }
                true
            }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                dispatchScroll(0f, 3.5f)
                true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                dispatchScroll(0f, -3.5f)
                true
            }
            else -> false
        }
    }

    fun handleKeyUp(keyCode: Int): Boolean {
        if (!cursorEnabled) return false
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (dx < 0) dx = 0; checkStop(); true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (dx > 0) dx = 0; checkStop(); true }
            KeyEvent.KEYCODE_DPAD_UP -> { if (dy < 0) dy = 0; checkStop(); true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (dy > 0) dy = 0; checkStop(); true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> true
            else -> false
        }
    }

    private fun startDir(newDx: Int, newDy: Int) {
        val wasIdle = (dx == 0 && dy == 0)
        dx = newDx
        dy = newDy
        if (wasIdle) {
            holdFrames = 0
            handler.removeCallbacks(moveRunnable)
            handler.post(moveRunnable)
        }
    }

    private fun checkStop() {
        if (dx == 0 && dy == 0) {
            stopMovement()
        }
    }

    fun stopMovement() {
        dx = 0
        dy = 0
        holdFrames = 0
        handler.removeCallbacks(moveRunnable)
    }

    fun dispatchClick(x: Float, y: Float) {
        val target = targetView ?: return
        val downTime = SystemClock.uptimeMillis()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        val upEvent = MotionEvent.obtain(downTime, downTime + 45, MotionEvent.ACTION_UP, x, y, 0)
        downEvent.source = InputDevice.SOURCE_TOUCHSCREEN
        upEvent.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(downEvent)
        target.dispatchTouchEvent(upEvent)
        downEvent.recycle()
        upEvent.recycle()
        lastInteractionMs = downTime
        invalidate()
    }

    private fun dispatchScroll(hScroll: Float, vScroll: Float) {
        val target = targetView ?: return
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            x = cursorX
            y = cursorY
            setAxisValue(MotionEvent.AXIS_HSCROLL, hScroll)
            setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll)
        })
        val scrollEvent = MotionEvent.obtain(
            now, now, MotionEvent.ACTION_SCROLL,
            1, props, coords,
            0, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_MOUSE, 0
        )
        target.dispatchGenericMotionEvent(scrollEvent)
        scrollEvent.recycle()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!cursorEnabled) return

        // Soft highlight ring around cursor tip
        canvas.drawCircle(cursorX + 4f, cursorY + 4f, 18f, glowPaint)

        // Classic crisp arrow pointer
        val path = Path().apply {
            moveTo(cursorX, cursorY)
            lineTo(cursorX, cursorY + 34f)
            lineTo(cursorX + 9f, cursorY + 26f)
            lineTo(cursorX + 16f, cursorY + 38f)
            lineTo(cursorX + 21f, cursorY + 35f)
            lineTo(cursorX + 14f, cursorY + 23f)
            lineTo(cursorX + 25f, cursorY + 23f)
            close()
        }
        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, strokePaint)
    }

    override fun onDetachedFromWindow() {
        stopMovement()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val FRAME_DELAY_MS = 16L
        private const val BASE_SPEED = 11f
        private const val ACCEL_STEP = 1.6f
        private const val MAX_EXTRA_SPEED = 28f
        private const val EDGE_SCROLL_MARGIN = 72f
        private const val SCROLL_AMOUNT = 1.6f
    }
}
