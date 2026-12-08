package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.InputType
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.example.data.terminal.RfbVncClient
import com.termux.x11.LorieView
import com.termux.x11.X11KeySymMapper
import kotlin.math.hypot
import kotlin.math.min

/**
 * High-performance native Android Canvas view rendering a live [RfbVncClient] framebuffer
 * with Direct Touch & Trackpad pointer modes, pinch-to-zoom, soft/hardware keyboard input,
 * and automatic viewport scaling.
 */
class VncDisplayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var client: RfbVncClient? = null
    private var touchMode: LorieView.TouchMode = LorieView.TouchMode.DIRECT_TOUCH
    private var autoFit: Boolean = true

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val cursorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val cursorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val drawRect = RectF()
    private val matrix = Matrix()
    private var userZoom = 1f
    private var panX = 0f
    private var panY = 0f

    private var cursorX = 320f
    private var cursorY = 240f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var downTouchX = 0f
    private var downTouchY = 0f
    private var downTimeMs = 0L
    private var buttonMask = 0
    private var twoFingerGesture = false

    private val clientListener = object : RfbVncClient.Listener {
        override fun onConnected(width: Int, height: Int, desktopName: String) {
            cursorX = width / 2f
            cursorY = height / 2f
            postInvalidate()
        }

        override fun onFrameUpdated(width: Int, height: Int, hasVisibleWindowContent: Boolean) {
            postInvalidateOnAnimation()
        }
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                userZoom = (userZoom * detector.scaleFactor).coerceIn(1f, 3.5f)
                if (userZoom <= 1.02f) {
                    userZoom = 1f
                    panX = 0f
                    panY = 0f
                }
                invalidate()
                return true
            }
        }
    )

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(0xFF090D16.toInt())
    }

    fun attachClient(newClient: RfbVncClient?) {
        if (client === newClient) return
        client?.removeListener(clientListener)
        client = newClient
        newClient?.addListener(clientListener)
        invalidate()
    }

    fun setTouchMode(mode: LorieView.TouchMode) {
        touchMode = mode
        invalidate()
    }

    fun setAutoFitDisplaySize(enabled: Boolean) {
        autoFit = enabled
        if (enabled) {
            userZoom = 1f
            panX = 0f
            panY = 0f
        }
        invalidate()
    }

    fun resetZoom() {
        userZoom = 1f
        panX = 0f
        panY = 0f
        invalidate()
    }

    fun getCursorX(): Int = cursorX.toInt()
    fun getCursorY(): Int = cursorY.toInt()

    override fun onDetachedFromWindow() {
        client?.removeListener(clientListener)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val activeClient = client ?: return
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return

        activeClient.withBitmap { bmp ->
            if (bmp == null) return@withBitmap
            val bw = bmp.width.toFloat().coerceAtLeast(1f)
            val bh = bmp.height.toFloat().coerceAtLeast(1f)

            val baseScale = min(vw / bw, vh / bh)
            val scale = baseScale * userZoom
            val scaledW = bw * scale
            val scaledH = bh * scale

            val maxPanX = ((scaledW - vw) / 2f).coerceAtLeast(0f)
            val maxPanY = ((scaledH - vh) / 2f).coerceAtLeast(0f)
            panX = panX.coerceIn(-maxPanX, maxPanX)
            panY = panY.coerceIn(-maxPanY, maxPanY)

            val left = (vw - scaledW) / 2f + panX
            val top = (vh - scaledH) / 2f + panY
            drawRect.set(left, top, left + scaledW, top + scaledH)

            matrix.reset()
            matrix.postScale(scale, scale)
            matrix.postTranslate(left, top)
            canvas.drawBitmap(bmp, matrix, bitmapPaint)

            if (touchMode == LorieView.TouchMode.TOUCHPAD) {
                val cx = left + cursorX * scale
                val cy = top + cursorY * scale
                canvas.drawCircle(cx, cy, 8f, cursorFillPaint)
                canvas.drawCircle(cx, cy, 8f, cursorStrokePaint)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val activeClient = client ?: return false
        if (!activeClient.isConnected()) return false
        requestFocus()

        scaleDetector.onTouchEvent(event)
        if (scaleDetector.isInProgress) {
            twoFingerGesture = true
            return true
        }

        val fbW = activeClient.framebufferWidth.coerceAtLeast(1)
        val fbH = activeClient.framebufferHeight.coerceAtLeast(1)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                twoFingerGesture = false
                downTouchX = event.x
                downTouchY = event.y
                lastTouchX = event.x
                lastTouchY = event.y
                downTimeMs = SystemClock.uptimeMillis()

                if (touchMode == LorieView.TouchMode.DIRECT_TOUCH) {
                    mapViewToFramebuffer(event.x, event.y, fbW, fbH)
                    buttonMask = 1
                    activeClient.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), buttonMask)
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount == 2) {
                    twoFingerGesture = true
                    if (buttonMask != 0) {
                        buttonMask = 0
                        activeClient.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                    }
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                lastTouchX = event.x
                lastTouchY = event.y

                if (twoFingerGesture && event.pointerCount >= 2) {
                    if (userZoom > 1.02f) {
                        panX += dx
                        panY += dy
                        invalidate()
                    } else if (kotlin.math.abs(dy) > 12f) {
                        // Two-finger vertical scroll -> X11 wheel button 4 (up) / 5 (down)
                        val wheelMask = if (dy > 0) (1 shl 3) else (1 shl 4)
                        activeClient.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), wheelMask)
                        activeClient.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                    }
                    return true
                }

                if (touchMode == LorieView.TouchMode.TOUCHPAD) {
                    val scaleX = fbW.toFloat() / width.coerceAtLeast(1)
                    val scaleY = fbH.toFloat() / height.coerceAtLeast(1)
                    cursorX = (cursorX + dx * scaleX * 1.4f).coerceIn(0f, (fbW - 1).toFloat())
                    cursorY = (cursorY + dy * scaleY * 1.4f).coerceIn(0f, (fbH - 1).toFloat())
                    activeClient.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), buttonMask)
                    invalidate()
                } else {
                    mapViewToFramebuffer(event.x, event.y, fbW, fbH)
                    activeClient.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), buttonMask)
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (twoFingerGesture && event.pointerCount == 2) {
                    val elapsed = SystemClock.uptimeMillis() - downTimeMs
                    val moved = hypot((event.x - downTouchX).toDouble(), (event.y - downTouchY).toDouble())
                    if (elapsed < 280L && moved < 24.0) {
                        // Two-finger quick tap -> Right click (button 3 -> mask bit 2)
                        activeClient.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 1 shl 2)
                        activeClient.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!twoFingerGesture) {
                    if (touchMode == LorieView.TouchMode.TOUCHPAD) {
                        val elapsed = SystemClock.uptimeMillis() - downTimeMs
                        val moved = hypot((event.x - downTouchX).toDouble(), (event.y - downTouchY).toDouble())
                        if (elapsed < 260L && moved < 18.0) {
                            activeClient.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 1)
                            activeClient.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                        }
                    } else {
                        mapViewToFramebuffer(event.x, event.y, fbW, fbH)
                        buttonMask = 0
                        activeClient.sendPointerEvent(cursorX.toInt(), cursorY.toInt(), 0)
                    }
                }
                twoFingerGesture = false
                buttonMask = 0
            }
        }
        return true
    }

    private fun mapViewToFramebuffer(vx: Float, vy: Float, fbW: Int, fbH: Int) {
        if (drawRect.width() <= 0f || drawRect.height() <= 0f) return
        val nx = ((vx - drawRect.left) / drawRect.width()).coerceIn(0f, 1f)
        val ny = ((vy - drawRect.top) / drawRect.height()).coerceIn(0f, 1f)
        cursorX = nx * (fbW - 1)
        cursorY = ny * (fbH - 1)
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val activeClient = client ?: return false
                text?.forEach { ch ->
                    val sym = charToRfbKeySym(ch)
                    if (sym > 0) {
                        activeClient.sendKeyEvent(sym, true)
                        activeClient.sendKeyEvent(sym, false)
                    }
                }
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                val activeClient = client ?: return false
                repeat(beforeLength.coerceAtLeast(1)) {
                    activeClient.sendKeyEvent(X11KeySymMapper.XK_BackSpace, true)
                    activeClient.sendKeyEvent(X11KeySymMapper.XK_BackSpace, false)
                }
                return true
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val activeClient = client ?: return super.onKeyDown(keyCode, event)
        val sym = androidKeyToRfbKeySym(keyCode, event.unicodeChar)
        if (sym > 0) {
            activeClient.sendKeyEvent(sym, true)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val activeClient = client ?: return super.onKeyUp(keyCode, event)
        val sym = androidKeyToRfbKeySym(keyCode, event.unicodeChar)
        if (sym > 0) {
            activeClient.sendKeyEvent(sym, false)
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun charToRfbKeySym(ch: Char): Int {
        val code = ch.code
        return when {
            code == '\n'.code || code == '\r'.code -> X11KeySymMapper.XK_Return
            code == '\t'.code -> X11KeySymMapper.XK_Tab
            code in 0x20..0x7E -> code
            code in 0xA0..0xFF -> code
            code > 0xFF -> 0x01000000 or code
            else -> 0
        }
    }

    private fun androidKeyToRfbKeySym(keyCode: Int, unicodeChar: Int): Int {
        return when (keyCode) {
            KeyEvent.KEYCODE_DEL -> X11KeySymMapper.XK_BackSpace
            KeyEvent.KEYCODE_TAB -> X11KeySymMapper.XK_Tab
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> X11KeySymMapper.XK_Return
            KeyEvent.KEYCODE_ESCAPE -> X11KeySymMapper.XK_Escape
            KeyEvent.KEYCODE_FORWARD_DEL -> X11KeySymMapper.XK_Delete
            KeyEvent.KEYCODE_MOVE_HOME -> X11KeySymMapper.XK_Home
            KeyEvent.KEYCODE_MOVE_END -> X11KeySymMapper.XK_End
            KeyEvent.KEYCODE_PAGE_UP -> X11KeySymMapper.XK_Page_Up
            KeyEvent.KEYCODE_PAGE_DOWN -> X11KeySymMapper.XK_Page_Down
            KeyEvent.KEYCODE_DPAD_LEFT -> X11KeySymMapper.XK_Left
            KeyEvent.KEYCODE_DPAD_UP -> X11KeySymMapper.XK_Up
            KeyEvent.KEYCODE_DPAD_RIGHT -> X11KeySymMapper.XK_Right
            KeyEvent.KEYCODE_DPAD_DOWN -> X11KeySymMapper.XK_Down
            KeyEvent.KEYCODE_INSERT -> X11KeySymMapper.XK_Insert
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> X11KeySymMapper.XK_Shift_L
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> X11KeySymMapper.XK_Control_L
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> X11KeySymMapper.XK_Alt_L
            KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> X11KeySymMapper.XK_Super_L
            KeyEvent.KEYCODE_F1 -> X11KeySymMapper.XK_F1
            KeyEvent.KEYCODE_F2 -> X11KeySymMapper.XK_F2
            KeyEvent.KEYCODE_F3 -> X11KeySymMapper.XK_F3
            KeyEvent.KEYCODE_F4 -> X11KeySymMapper.XK_F4
            KeyEvent.KEYCODE_F5 -> X11KeySymMapper.XK_F5
            KeyEvent.KEYCODE_F6 -> X11KeySymMapper.XK_F6
            KeyEvent.KEYCODE_F7 -> X11KeySymMapper.XK_F7
            KeyEvent.KEYCODE_F8 -> X11KeySymMapper.XK_F8
            KeyEvent.KEYCODE_F9 -> X11KeySymMapper.XK_F9
            KeyEvent.KEYCODE_F10 -> X11KeySymMapper.XK_F10
            KeyEvent.KEYCODE_F11 -> X11KeySymMapper.XK_F11
            KeyEvent.KEYCODE_F12 -> X11KeySymMapper.XK_F12
            else -> {
                if (unicodeChar > 0) {
                    charToRfbKeySym(unicodeChar.toChar())
                } else {
                    val xkc = X11KeySymMapper.xKeyCodeFromAndroid(keyCode, 0)
                    if (xkc > 0) X11KeySymMapper.getKeySym(xkc, 0) else 0
                }
            }
        }
    }
}
