package com.ronide.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.TextWatcher
import android.text.method.ArrowKeyMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.OverScroller
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import com.ronide.R
import com.ronide.data.model.CodeLanguage
import com.ronide.data.model.DiagnosticIssue
import com.ronide.data.model.EditorFontChoice
import com.ronide.data.model.EditorSettings
import com.ronide.editor.SyntaxHighlighter
import com.ronide.ui.theme.SyntaxPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private class SyntaxFgSpan(color: Int) : ForegroundColorSpan(color)
private class SyntaxBgSpan(color: Int) : BackgroundColorSpan(color)
private class SyntaxStyleSpan(style: Int) : StyleSpan(style)

internal data class NativeHighlightSpan(
    val start: Int,
    val end: Int,
    val fgArgb: Int,
    val bgArgb: Int,
    val isBold: Boolean = false,
    val isItalic: Boolean = false
)

/**
 * Hardware-accelerated native Android [EditText] code editor with a built-in sticky line-number
 * gutter and active-line highlight drawn directly on [Canvas] for visible lines only.
 *
 * Runs entirely in AOT-compiled Android framework code (`framework.jar` / `libhwui`) so scrolling,
 * flinging, cursor movement, and typing stay 60-120 FPS with zero Compose pointer/layout overhead
 * even on debug APKs and low-end devices.
 */
class NativeCodeEditText(context: Context) : EditText(context) {

    private val gutterBgPaint = Paint()
    private val gutterDividerPaint = Paint()
    private val gutterTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gutterActiveTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val activeLinePaint = Paint()
    private val indentGuidePaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }
    private val errorSquigglePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFFEF4444.toInt()
    }
    private val warnSquigglePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFFF59E0B.toInt()
    }
    private val errorDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFEF4444.toInt()
    }
    private val warnDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFF59E0B.toInt()
    }
    private val zoomPillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xDD111827.toInt()
    }
    private val zoomPillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
        color = 0xFF38BDF8.toInt()
    }
    private val zoomPillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF8FAFC.toInt()
        textAlign = Paint.Align.CENTER
        textSize = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_SP,
            12f,
            resources.displayMetrics
        )
        isFakeBoldText = true
    }
    private val squigglePath = Path()
    private val zoomPillRect = RectF()

    var showLineNumbers: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                updateEditorPadding()
                invalidate()
            }
        }

    var highlightActiveLine: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var showErrorUnderlines: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var showIndentGuides: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var tabSizeSpaces: Int = 2
        set(value) {
            val clamped = value.coerceIn(2, 8)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }

    var pinchToZoomEnabled: Boolean = true

    var diagnostics: List<DiagnosticIssue> = emptyList()
        set(value) {
            if (field != value) {
                field = value
                diagnosticsByLine = value.groupBy { it.line }
                invalidate()
            }
        }
    private var diagnosticsByLine: Map<Int, List<DiagnosticIssue>> = emptyMap()

    var onUserTextOrSelectionChanged: ((TextFieldValue) -> Unit)? = null
    var onZoomFontSizeChanged: ((Int) -> Unit)? = null

    private var suppressCallbacks = false
    private var gutterWidthPx = 0
    private val density = resources.displayMetrics.density
    private val topBottomPadPx = (10f * density).toInt()
    private val codeLeftPadPx = (10f * density).toInt()
    private val codeRightPadPx = (14f * density).toInt()
    private val gutterRightPadPx = (8f * density)

    // Debounced selection-only sync so tapping/scrolling never stalls Compose state
    private val selectionSyncRunnable = Runnable {
        if (!suppressCallbacks) {
            emitCurrentValue()
        }
    }
    private val hideZoomBadgeRunnable = Runnable {
        showZoomBadge = false
        invalidate()
    }

    private var cachedLineCount = 1
    private var cachedMaxLineWidthPx = -1
    private var appliedPalette: SyntaxPalette? = null
    private var appliedFontSizeSp: Int = -1
    private var appliedFontChoice: EditorFontChoice? = null
    private var appliedWordWrap: Boolean? = null
    private var appliedLineHeightMult: Float = 1.48f
    private val fontCache = HashMap<EditorFontChoice, Typeface>(3)

    // Pinch-to-zoom state (8sp .. 36sp)
    private var liveZoomSp: Float = 14f
    private var isZooming = false
    private var showZoomBadge = false
    private val scaleGestureDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                if (!pinchToZoomEnabled) return false
                isZooming = true
                isDragging = false
                if (!overScroller.isFinished) overScroller.abortAnimation()
                liveZoomSp = (appliedFontSizeSp.takeIf { it > 0 } ?: 14).toFloat()
                showZoomBadge = true
                removeCallbacks(hideZoomBadgeRunnable)
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (!pinchToZoomEnabled) return false
                val next = (liveZoomSp * detector.scaleFactor).coerceIn(8f, 36f)
                if (abs(next - liveZoomSp) >= 0.15f) {
                    liveZoomSp = next
                    applyLiveFontSizeSp(liveZoomSp)
                }
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                isZooming = false
                val committed = liveZoomSp.roundToInt().coerceIn(8, 36)
                appliedFontSizeSp = committed
                applyLiveFontSizeSp(committed.toFloat())
                onZoomFontSizeChanged?.invoke(committed)
                removeCallbacks(hideZoomBadgeRunnable)
                postDelayed(hideZoomBadgeRunnable, 850L)
            }
        }
    )

    // Real native Android kinetic scroller (smooth momentum fling, zero sticky dead-stop)
    private val overScroller = OverScroller(context).apply {
        setFriction(ViewConfiguration.getScrollFriction() * 0.85f)
    }
    private val viewConfig = ViewConfiguration.get(context)
    private val touchSlopPx = viewConfig.scaledTouchSlop.toFloat()
    private val minFlingVelocity = viewConfig.scaledMinimumFlingVelocity
    private val maxFlingVelocity = viewConfig.scaledMaximumFlingVelocity
    private var velocityTracker: VelocityTracker? = null
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var scrollRemX = 0f
    private var scrollRemY = 0f
    private var isDragging = false
    private var wasFlingingOnDown = false

    init {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        background = null
        gravity = Gravity.TOP or Gravity.START
        includeFontPadding = false
        isVerticalScrollBarEnabled = true
        isHorizontalScrollBarEnabled = true
        scrollBarStyle = SCROLLBARS_INSIDE_OVERLAY
        movementMethod = ArrowKeyMovementMethod.getInstance()
        inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        }
        setLineSpacing(0f, 1.48f)

        gutterTextPaint.textAlign = Paint.Align.RIGHT
        gutterActiveTextPaint.textAlign = Paint.Align.RIGHT
        gutterActiveTextPaint.isFakeBoldText = true

        updateGutterWidthForLines(1)

        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (suppressCallbacks) return
                cachedMaxLineWidthPx = -1
                val textStr = s?.toString().orEmpty()
                val newLines = countNewlines(textStr) + 1
                if (newLines != cachedLineCount) {
                    cachedLineCount = newLines
                    updateGutterWidthForLines(newLines)
                }
                removeCallbacks(selectionSyncRunnable)
                emitCurrentValue()
            }
        })
    }

    private fun resolveTypeface(choice: EditorFontChoice): Typeface {
        fontCache[choice]?.let { return it }
        val loaded = when (choice) {
            EditorFontChoice.JETBRAINS_MONO ->
                runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull()
                    ?: Typeface.MONOSPACE
            EditorFontChoice.ROBOTO_MONO ->
                runCatching { ResourcesCompat.getFont(context, R.font.roboto_mono) }.getOrNull()
                    ?: Typeface.MONOSPACE
            EditorFontChoice.SYSTEM_MONO -> Typeface.MONOSPACE
        }
        fontCache[choice] = loaded
        return loaded
    }

    private fun applyLiveFontSizeSp(sp: Float) {
        val targetTextPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            sp,
            resources.displayMetrics
        )
        if (abs(textSize - targetTextPx) > 0.4f) {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        }
        gutterTextPaint.textSize = targetTextPx * 0.92f
        gutterActiveTextPaint.textSize = targetTextPx * 0.92f
        cachedMaxLineWidthPx = -1
        updateGutterWidthForLines(cachedLineCount)
        invalidate()
    }

    fun applyThemeAndTypography(
        palette: SyntaxPalette,
        fontSizeSp: Int,
        fontChoice: EditorFontChoice,
        wordWrap: Boolean,
        lineHeightMultiplier: Float = 1.48f
    ) {
        if (appliedPalette == palette &&
            appliedFontSizeSp == fontSizeSp &&
            appliedFontChoice == fontChoice &&
            appliedWordWrap == wordWrap &&
            abs(appliedLineHeightMult - lineHeightMultiplier) < 0.01f
        ) {
            return
        }
        appliedPalette = palette
        appliedFontSizeSp = fontSizeSp
        appliedFontChoice = fontChoice
        appliedWordWrap = wordWrap
        appliedLineHeightMult = lineHeightMultiplier
        if (!isZooming) {
            liveZoomSp = fontSizeSp.toFloat()
        }

        val tf = resolveTypeface(fontChoice)
        if (typeface != tf) {
            typeface = tf
        }
        val targetTextPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            fontSizeSp.toFloat(),
            resources.displayMetrics
        )
        if (abs(textSize - targetTextPx) > 0.5f) {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp.toFloat())
        }
        setLineSpacing(0f, lineHeightMultiplier.coerceIn(1.1f, 2.0f))

        setBackgroundColor(palette.editorBg.toArgb())
        setTextColor(palette.textPrimary.toArgb())
        highlightColor = palette.accent.copy(alpha = 0.28f).toArgb()

        gutterBgPaint.color = palette.gutterBg.toArgb()
        gutterDividerPaint.color = palette.borderSubtle.toArgb()
        indentGuidePaint.color = palette.borderSubtle.copy(alpha = 0.45f).toArgb()
        gutterTextPaint.color = palette.gutterText.toArgb()
        gutterTextPaint.typeface = tf
        gutterTextPaint.textSize = targetTextPx * 0.92f
        gutterActiveTextPaint.color = palette.accent.toArgb()
        gutterActiveTextPaint.typeface = tf
        gutterActiveTextPaint.textSize = targetTextPx * 0.92f
        activeLinePaint.color = palette.activeLineBg.toArgb()
        errorSquigglePaint.color = palette.diffRemoveText.toArgb()
        errorDotPaint.color = palette.diffRemoveText.toArgb()
        zoomPillBgPaint.color = palette.surfaceElevated.copy(alpha = 0.94f).toArgb()
        zoomPillBorderPaint.color = palette.accent.toArgb()
        zoomPillTextPaint.color = palette.textPrimary.toArgb()

        setHorizontallyScrolling(!wordWrap)
        cachedMaxLineWidthPx = -1
        updateGutterWidthForLines(cachedLineCount)
        invalidate()
    }

    private var pendingHighlightText: String? = null
    private var pendingHighlightSpans: List<NativeHighlightSpan>? = null

    fun syncExternalValue(external: TextFieldValue, filePathChanged: Boolean) {
        val currentEditable = text
        val currentText = currentEditable?.toString().orEmpty()
        val extText = external.text
        val targetStart = external.selection.start.coerceIn(0, extText.length)
        val targetEnd = external.selection.end.coerceIn(0, extText.length)

        val textDiffers = currentText != extText
        val selDiffers = selectionStart != targetStart || selectionEnd != targetEnd

        if (!textDiffers && !selDiffers && !filePathChanged) return

        suppressCallbacks = true
        try {
            if (textDiffers || filePathChanged) {
                if (!overScroller.isFinished) overScroller.abortAnimation()
                setText(extText)
                cachedMaxLineWidthPx = -1
                cachedLineCount = countNewlines(extText) + 1
                updateGutterWidthForLines(cachedLineCount)
                if (filePathChanged) {
                    scrollTo(0, 0)
                }
                val cachedSpans = pendingHighlightSpans
                if (cachedSpans != null && pendingHighlightText == extText) {
                    applySpansToEditable(text, cachedSpans)
                }
            }
            val safeLen = text?.length ?: 0
            setSelection(
                targetStart.coerceIn(0, safeLen),
                targetEnd.coerceIn(0, safeLen)
            )
            if (filePathChanged || textDiffers || (selDiffers && !isDragging && overScroller.isFinished)) {
                bringPointIntoView(targetStart.coerceIn(0, safeLen))
            }
        } finally {
            suppressCallbacks = false
        }
    }

    internal fun applyHighlightSpans(expectedText: String, spans: List<NativeHighlightSpan>) {
        pendingHighlightText = expectedText
        pendingHighlightSpans = spans
        val editable = text ?: return
        if (editable.length != expectedText.length || editable.toString() != expectedText) {
            return
        }
        applySpansToEditable(editable, spans)
    }

    private fun applySpansToEditable(editable: Editable?, spans: List<NativeHighlightSpan>) {
        if (editable == null) return
        val oldFg = editable.getSpans(0, editable.length, SyntaxFgSpan::class.java)
        for (span in oldFg) editable.removeSpan(span)
        val oldBg = editable.getSpans(0, editable.length, SyntaxBgSpan::class.java)
        for (span in oldBg) editable.removeSpan(span)
        val oldStyle = editable.getSpans(0, editable.length, SyntaxStyleSpan::class.java)
        for (span in oldStyle) editable.removeSpan(span)

        val len = editable.length
        for (item in spans) {
            val s = item.start.coerceIn(0, len)
            val e = item.end.coerceIn(s, len)
            if (e <= s) continue
            if (item.fgArgb != 0) {
                editable.setSpan(SyntaxFgSpan(item.fgArgb), s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (item.bgArgb != 0) {
                editable.setSpan(SyntaxBgSpan(item.bgArgb), s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (item.isBold || item.isItalic) {
                val style = when {
                    item.isBold && item.isItalic -> Typeface.BOLD_ITALIC
                    item.isBold -> Typeface.BOLD
                    else -> Typeface.ITALIC
                }
                editable.setSpan(SyntaxStyleSpan(style), s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cachedMaxLineWidthPx = -1
    }

    private fun computeMaxScrollY(): Int {
        val textLayout = layout ?: return 0
        return max(0, textLayout.height + totalPaddingTop + totalPaddingBottom - height)
    }

    private fun computeMaxScrollX(): Int {
        if (appliedWordWrap == true) return 0
        val textLayout = layout ?: return 0
        if (cachedMaxLineWidthPx < 0) {
            var maxW = 0f
            val count = textLayout.lineCount
            for (i in 0 until count) {
                val w = textLayout.getLineRight(i)
                if (w > maxW) maxW = w
            }
            cachedMaxLineWidthPx = maxW.toInt()
        }
        val visibleCodeWidth = (width - totalPaddingLeft - totalPaddingRight).coerceAtLeast(0)
        return max(0, cachedMaxLineWidthPx - visibleCodeWidth + codeRightPadPx)
    }

    private fun recycleVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (pinchToZoomEnabled) {
            scaleGestureDetector.onTouchEvent(event)
            if (isZooming || scaleGestureDetector.isInProgress) {
                if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.onTouchEvent(cancel)
                    cancel.recycle()
                }
                isDragging = false
                wasFlingingOnDown = false
                recycleVelocityTracker()
                return true
            }
        }

        val action = event.actionMasked

        if (action == MotionEvent.ACTION_DOWN) {
            recycleVelocityTracker()
            velocityTracker = VelocityTracker.obtain()
        }
        velocityTracker?.addMovement(event)

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                wasFlingingOnDown = !overScroller.isFinished
                if (wasFlingingOnDown) {
                    overScroller.abortAnimation()
                }
                activePointerId = event.getPointerId(0)
                downX = event.x
                downY = event.y
                lastX = downX
                lastY = downY
                scrollRemX = 0f
                scrollRemY = 0f
                isDragging = false
                if (wasFlingingOnDown) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                return super.onTouchEvent(event)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (pinchToZoomEnabled && event.pointerCount >= 2) {
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.onTouchEvent(cancel)
                    cancel.recycle()
                    isDragging = false
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                val index = event.actionIndex
                activePointerId = event.getPointerId(index)
                lastX = event.getX(index)
                lastY = event.getY(index)
                return if (isDragging) true else super.onTouchEvent(event)
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val pointerIndex = event.actionIndex
                if (event.getPointerId(pointerIndex) == activePointerId) {
                    val newIndex = if (pointerIndex == 0) 1 else 0
                    if (newIndex < event.pointerCount) {
                        activePointerId = event.getPointerId(newIndex)
                        lastX = event.getX(newIndex)
                        lastY = event.getY(newIndex)
                    }
                }
                return if (isDragging) true else super.onTouchEvent(event)
            }

            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return if (isDragging) true else super.onTouchEvent(event)
                val x = event.getX(idx)
                val y = event.getY(idx)

                if (!isDragging) {
                    val dist = hypot((x - downX).toDouble(), (y - downY).toDouble()).toFloat()
                    if (dist > touchSlopPx) {
                        isDragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        if (!wasFlingingOnDown) {
                            val cancel = MotionEvent.obtain(event)
                            cancel.action = MotionEvent.ACTION_CANCEL
                            super.onTouchEvent(cancel)
                            cancel.recycle()
                        }
                        lastX = x
                        lastY = y
                        return true
                    }
                    return if (wasFlingingOnDown) true else super.onTouchEvent(event)
                }

                val maxX = computeMaxScrollX()
                val maxY = computeMaxScrollY()
                val rawDx = (lastX - x) + scrollRemX
                val rawDy = (lastY - y) + scrollRemY
                val stepX = rawDx.roundToInt()
                val stepY = rawDy.roundToInt()
                scrollRemX = rawDx - stepX
                scrollRemY = rawDy - stepY

                val targetX = if (maxX > 0) (scrollX + stepX).coerceIn(0, maxX) else 0
                val targetY = (scrollY + stepY).coerceIn(0, maxY)
                if (targetX != scrollX || targetY != scrollY) {
                    scrollTo(targetX, targetY)
                    awakenScrollBars()
                }
                lastX = x
                lastY = y
                return true
            }

            MotionEvent.ACTION_UP -> {
                val handledDrag = isDragging
                val stoppedFling = wasFlingingOnDown
                if (handledDrag) {
                    val vt = velocityTracker
                    if (vt != null) {
                        vt.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                        val maxX = computeMaxScrollX()
                        val maxY = computeMaxScrollY()
                        var vx = if (maxX > 0) -vt.getXVelocity(activePointerId).toInt() else 0
                        var vy = if (maxY > 0) -vt.getYVelocity(activePointerId).toInt() else 0

                        // Lock dominant axis during fast flings so vertical scrolls never drift sideways
                        if (abs(vy) > abs(vx) * 2.2f) {
                            vx = 0
                        } else if (abs(vx) > abs(vy) * 2.2f) {
                            vy = 0
                        }

                        if (abs(vx) >= minFlingVelocity || abs(vy) >= minFlingVelocity) {
                            overScroller.fling(scrollX, scrollY, vx, vy, 0, maxX, 0, maxY)
                            awakenScrollBars()
                            postInvalidateOnAnimation()
                        }
                    }
                }
                isDragging = false
                wasFlingingOnDown = false
                activePointerId = MotionEvent.INVALID_POINTER_ID
                recycleVelocityTracker()
                parent?.requestDisallowInterceptTouchEvent(false)
                if (handledDrag || stoppedFling) {
                    return true
                }
                return super.onTouchEvent(event)
            }

            MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                wasFlingingOnDown = false
                activePointerId = MotionEvent.INVALID_POINTER_ID
                recycleVelocityTracker()
                parent?.requestDisallowInterceptTouchEvent(false)
                return super.onTouchEvent(event)
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if ((event.source and InputDevice.SOURCE_CLASS_POINTER) != 0 &&
            event.action == MotionEvent.ACTION_SCROLL
        ) {
            val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            val hScroll = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
            if (vScroll != 0f || hScroll != 0f) {
                if (!overScroller.isFinished) overScroller.abortAnimation()
                val stepPx = (lineHeight.coerceAtLeast(24) * 3)
                val maxX = computeMaxScrollX()
                val maxY = computeMaxScrollY()
                val targetX = (scrollX + (hScroll * stepPx).roundToInt()).coerceIn(0, maxX)
                val targetY = (scrollY - (vScroll * stepPx).roundToInt()).coerceIn(0, maxY)
                if (targetX != scrollX || targetY != scrollY) {
                    scrollTo(targetX, targetY)
                    awakenScrollBars()
                }
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    override fun computeScroll() {
        super.computeScroll()
        if (overScroller.computeScrollOffset()) {
            val maxX = computeMaxScrollX()
            val maxY = computeMaxScrollY()
            val targetX = overScroller.currX.coerceIn(0, maxX)
            val targetY = overScroller.currY.coerceIn(0, maxY)
            if (scrollX != targetX || scrollY != targetY) {
                scrollTo(targetX, targetY)
            }
            awakenScrollBars()
            postInvalidateOnAnimation()
        }
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        if (suppressCallbacks) return
        if (highlightActiveLine || showLineNumbers) {
            invalidate()
        }
        removeCallbacks(selectionSyncRunnable)
        postDelayed(selectionSyncRunnable, 90L)
    }

    override fun onDraw(canvas: Canvas) {
        val textLayout = layout
        val seq = text ?: ""
        val padTop = totalPaddingTop
        val padLeft = totalPaddingLeft

        // 1. Active line background highlight (1 single rect, <0.05ms)
        if (highlightActiveLine && textLayout != null && selectionStart >= 0) {
            val safeSel = selectionStart.coerceIn(0, seq.length)
            val activeLine = textLayout.getLineForOffset(safeSel)
            val top = (textLayout.getLineTop(activeLine) + padTop).toFloat()
            val bottom = (textLayout.getLineBottom(activeLine) + padTop).toFloat()
            val left = (scrollX + if (showLineNumbers) gutterWidthPx else 0).toFloat()
            val right = (scrollX + width).toFloat()
            canvas.drawRect(left, top, right, bottom, activeLinePaint)
        }

        val firstVis = if (textLayout != null) textLayout.getLineForVertical(max(0, scrollY - padTop)) else 0
        val lastVis = if (textLayout != null) {
            min(textLayout.lineCount - 1, textLayout.getLineForVertical(max(0, scrollY + height - padTop)))
        } else -1

        // 1b. Subtle vertical indent guides on visible lines
        if (showIndentGuides && textLayout != null && lastVis >= firstVis) {
            val spaceW = paint.measureText(" ")
            val stepPx = spaceW * tabSizeSpaces
            if (stepPx >= 4f) {
                for (vLine in firstVis..lastVis) {
                    val start = textLayout.getLineStart(vLine)
                    val end = textLayout.getLineEnd(vLine)
                    var spaces = 0
                    var i = start
                    while (i < end && i < seq.length) {
                        val c = seq[i]
                        if (c == ' ') spaces++
                        else if (c == '\t') spaces += tabSizeSpaces
                        else break
                        i++
                    }
                    val levels = spaces / tabSizeSpaces
                    if (levels > 0) {
                        val top = (textLayout.getLineTop(vLine) + padTop).toFloat()
                        val bottom = (textLayout.getLineBottom(vLine) + padTop).toFloat()
                        for (lvl in 1..levels) {
                            val gx = padLeft + (lvl - 1) * stepPx + 1f
                            canvas.drawLine(gx, top, gx, bottom, indentGuidePaint)
                        }
                    }
                }
            }
        }

        // 2. Native AOT text rendering
        super.onDraw(canvas)

        // 2b. VS Code-style wavy code error/warning highlight underlines on visible lines
        if (showErrorUnderlines && diagnosticsByLine.isNotEmpty() && textLayout != null && lastVis >= firstVis) {
            val firstOffset = textLayout.getLineStart(firstVis)
            var logicalLine = 1
            for (i in 0 until min(firstOffset, seq.length)) {
                if (seq[i] == '\n') logicalLine++
            }
            val waveStep = 3.2f * density
            val waveAmp = 1.8f * density
            val charWidth = paint.measureText("M").coerceAtLeast(6f * density)

            for (vLine in firstVis..lastVis) {
                val lineStart = textLayout.getLineStart(vLine)
                val isLogicalStart = (vLine == 0) || (lineStart > 0 && lineStart <= seq.length && seq[lineStart - 1] == '\n')
                if (isLogicalStart && vLine > firstVis) {
                    logicalLine++
                }
                val lineIssues = diagnosticsByLine[logicalLine] ?: continue
                val lineEnd = textLayout.getLineEnd(vLine)
                val baseline = (textLayout.getLineBaseline(vLine) + padTop + 2.5f * density)

                for (issue in lineIssues) {
                    val issuePaint = if (issue.isError) errorSquigglePaint else warnSquigglePaint
                    var trimStart = lineStart
                    while (trimStart < lineEnd && trimStart < seq.length && (seq[trimStart] == ' ' || seq[trimStart] == '\t')) {
                        trimStart++
                    }
                    var trimEnd = lineEnd
                    while (trimEnd > trimStart && trimEnd - 1 < seq.length && (seq[trimEnd - 1] == '\n' || seq[trimEnd - 1] == '\r' || seq[trimEnd - 1] == ' ')) {
                        trimEnd--
                    }

                    val startOff: Int
                    val endOff: Int
                    if (issue.length > 0 && isLogicalStart) {
                        val colOff = (lineStart + (issue.column - 1).coerceAtLeast(0)).coerceIn(lineStart, lineEnd)
                        startOff = colOff.coerceIn(0, seq.length)
                        endOff = (colOff + issue.length).coerceIn(startOff, min(lineEnd, seq.length))
                    } else {
                        startOff = trimStart.coerceIn(0, seq.length)
                        endOff = trimEnd.coerceIn(startOff, seq.length)
                    }

                    val xStart = padLeft + textLayout.getPrimaryHorizontal(startOff)
                    val xEnd = if (endOff > startOff) {
                        max(padLeft + textLayout.getPrimaryHorizontal(endOff), xStart + charWidth * 1.5f)
                    } else {
                        xStart + charWidth * 2.5f
                    }

                    drawWavyUnderline(canvas, xStart, xEnd, baseline, waveStep, waveAmp, issuePaint)
                }
            }
        }

        // 3. Sticky line-number gutter drawn ONLY for visible viewport lines
        if (showLineNumbers && textLayout != null && gutterWidthPx > 0 && lastVis >= firstVis) {
            val sx = scrollX.toFloat()
            val sy = scrollY
            val gutterRight = sx + gutterWidthPx

            canvas.drawRect(sx, sy.toFloat(), gutterRight, (sy + height).toFloat(), gutterBgPaint)
            canvas.drawLine(
                gutterRight - density,
                sy.toFloat(),
                gutterRight - density,
                (sy + height).toFloat(),
                gutterDividerPaint
            )

            val safeSel = selectionStart.coerceIn(0, seq.length)
            val cursorVisualLine = if (safeSel >= 0) textLayout.getLineForOffset(safeSel) else -1

            // Compute logical line number of firstVis once
            val firstOffset = textLayout.getLineStart(firstVis)
            var logicalLine = 1
            for (i in 0 until min(firstOffset, seq.length)) {
                if (seq[i] == '\n') logicalLine++
            }

            val textX = gutterRight - gutterRightPadPx
            val dotRadius = 2.6f * density
            for (vLine in firstVis..lastVis) {
                val lineStart = textLayout.getLineStart(vLine)
                val isLogicalStart = (vLine == 0) || (lineStart > 0 && lineStart <= seq.length && seq[lineStart - 1] == '\n')
                if (isLogicalStart) {
                    if (vLine > firstVis) logicalLine++
                    val baseline = (textLayout.getLineBaseline(vLine) + padTop).toFloat()
                    val lineIssues = if (showErrorUnderlines) diagnosticsByLine[logicalLine] else null
                    val paint = if (highlightActiveLine && vLine == cursorVisualLine) {
                        gutterActiveTextPaint
                    } else {
                        gutterTextPaint
                    }
                    canvas.drawText(logicalLine.toString(), textX, baseline, paint)
                    if (!lineIssues.isNullOrEmpty()) {
                        val hasErr = lineIssues.any { it.isError }
                        val cy = (textLayout.getLineTop(vLine) + textLayout.getLineBottom(vLine)) * 0.5f + padTop
                        canvas.drawCircle(sx + 6.5f * density, cy, dotRadius, if (hasErr) errorDotPaint else warnDotPaint)
                    }
                }
            }
        }

        // 4. Floating zoom size pill while pinch-zooming
        if (showZoomBadge) {
            val label = "${liveZoomSp.roundToInt()} sp"
            val pillW = 64f * density
            val pillH = 28f * density
            val right = scrollX + width - 14f * density
            val top = scrollY + 12f * density
            zoomPillRect.set(right - pillW, top, right, top + pillH)
            val radius = 14f * density
            canvas.drawRoundRect(zoomPillRect, radius, radius, zoomPillBgPaint)
            canvas.drawRoundRect(zoomPillRect, radius, radius, zoomPillBorderPaint)
            val textY = zoomPillRect.centerY() - (zoomPillTextPaint.descent() + zoomPillTextPaint.ascent()) * 0.5f
            canvas.drawText(label, zoomPillRect.centerX(), textY, zoomPillTextPaint)
        }
    }

    private fun drawWavyUnderline(
        canvas: Canvas,
        startX: Float,
        endX: Float,
        baseY: Float,
        step: Float,
        amp: Float,
        paint: Paint
    ) {
        if (endX <= startX) return
        squigglePath.reset()
        squigglePath.moveTo(startX, baseY)
        var x = startX
        var up = true
        while (x < endX) {
            val nextX = min(x + step, endX)
            val midX = (x + nextX) * 0.5f
            val peakY = if (up) baseY - amp else baseY + amp
            squigglePath.quadTo(midX, peakY, nextX, baseY)
            x = nextX
            up = !up
        }
        canvas.drawPath(squigglePath, paint)
    }

    private fun updateGutterWidthForLines(lines: Int) {
        val digits = when {
            lines >= 10_000 -> 5
            lines >= 1_000 -> 4
            lines >= 100 -> 3
            else -> 2
        }
        val measured = gutterTextPaint.measureText("9".repeat(digits))
        val target = if (showLineNumbers) {
            max((40f * density).toInt(), (measured + 20f * density).toInt())
        } else 0
        if (target != gutterWidthPx) {
            gutterWidthPx = target
            updateEditorPadding()
        }
    }

    private fun updateEditorPadding() {
        val left = if (showLineNumbers) gutterWidthPx + codeLeftPadPx else codeLeftPadPx
        setPadding(left, topBottomPadPx, codeRightPadPx, topBottomPadPx * 2)
    }

    private fun emitCurrentValue() {
        val str = text?.toString().orEmpty()
        val start = selectionStart.coerceIn(0, str.length)
        val end = selectionEnd.coerceIn(0, str.length)
        onUserTextOrSelectionChanged?.invoke(
            TextFieldValue(
                text = str,
                selection = TextRange(start, end)
            )
        )
    }

    private fun countNewlines(s: String): Int {
        var count = 0
        for (i in 0 until s.length) {
            if (s[i] == '\n') count++
        }
        return count
    }

    fun cleanup() {
        if (!overScroller.isFinished) overScroller.abortAnimation()
        recycleVelocityTracker()
        removeCallbacks(selectionSyncRunnable)
        removeCallbacks(hideZoomBadgeRunnable)
        onUserTextOrSelectionChanged = null
        onZoomFontSizeChanged = null
    }
}

@Composable
fun NativeCodeEditorSurface(
    fileKey: String,
    value: TextFieldValue,
    language: CodeLanguage,
    settings: EditorSettings,
    palette: SyntaxPalette,
    diagnostics: List<DiagnosticIssue> = emptyList(),
    searchHighlightQuery: String,
    searchCaseSensitive: Boolean,
    searchUseRegex: Boolean = false,
    onValueChange: (TextFieldValue) -> Unit,
    onZoomFontSizeChanged: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val editorHolder = remember { arrayOfNulls<NativeCodeEditText>(1) }
    var attachedEditor by remember { mutableStateOf<NativeCodeEditText?>(null) }
    val lastFileKey = remember { arrayOfNulls<String>(1) }
    val latestOnValueChange = remember { arrayOf(onValueChange) }
    latestOnValueChange[0] = onValueChange
    val latestOnZoom = remember { arrayOf(onZoomFontSizeChanged) }
    latestOnZoom[0] = onZoomFontSizeChanged

    // Run syntax highlighting off the UI thread so typing & scrolling never stall
    LaunchedEffect(
        attachedEditor,
        fileKey,
        value.text,
        language,
        palette,
        searchHighlightQuery,
        searchCaseSensitive,
        searchUseRegex
    ) {
        val targetEditor = attachedEditor ?: editorHolder[0] ?: return@LaunchedEffect
        val code = value.text
        if (code.length > 6_000) {
            delay(30L)
        }
        val computedSpans = withContext(Dispatchers.Default) {
            val annotated = SyntaxHighlighter.highlight(
                code = code,
                language = language,
                palette = palette,
                searchQuery = searchHighlightQuery,
                caseSensitive = searchCaseSensitive,
                useRegex = searchUseRegex
            )
            annotated.spanStyles.map { range ->
                val fg = if (range.item.color != Color.Unspecified) range.item.color.toArgb() else 0
                val bg = if (range.item.background != Color.Unspecified) range.item.background.toArgb() else 0
                val isBold = range.item.fontWeight == FontWeight.Bold || range.item.fontWeight == FontWeight.SemiBold
                val isItalic = range.item.fontStyle == FontStyle.Italic
                NativeHighlightSpan(range.start, range.end, fg, bg, isBold, isItalic)
            }
        }
        targetEditor.applyHighlightSpans(code, computedSpans)
    }

    DisposableEffect(Unit) {
        onDispose {
            editorHolder[0]?.cleanup()
            editorHolder[0] = null
            attachedEditor = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            NativeCodeEditText(ctx).apply {
                editorHolder[0] = this
                attachedEditor = this
                showLineNumbers = settings.showLineNumbers
                highlightActiveLine = settings.highlightActiveLine
                showErrorUnderlines = settings.showErrorUnderlines
                showIndentGuides = settings.showIndentGuides
                tabSizeSpaces = settings.tabSize
                pinchToZoomEnabled = settings.pinchToZoom
                this.diagnostics = diagnostics
                applyThemeAndTypography(
                    palette = palette,
                    fontSizeSp = settings.fontSizeSp,
                    fontChoice = settings.fontChoice,
                    wordWrap = settings.wordWrap,
                    lineHeightMultiplier = settings.lineHeightMultiplier
                )
                onUserTextOrSelectionChanged = { latestOnValueChange[0](it) }
                this.onZoomFontSizeChanged = { latestOnZoom[0](it) }
                syncExternalValue(value, filePathChanged = true)
                lastFileKey[0] = fileKey
            }
        },
        update = { view ->
            editorHolder[0] = view
            view.onUserTextOrSelectionChanged = { latestOnValueChange[0](it) }
            view.onZoomFontSizeChanged = { latestOnZoom[0](it) }
            view.showLineNumbers = settings.showLineNumbers
            view.highlightActiveLine = settings.highlightActiveLine
            view.showErrorUnderlines = settings.showErrorUnderlines
            view.showIndentGuides = settings.showIndentGuides
            view.tabSizeSpaces = settings.tabSize
            view.pinchToZoomEnabled = settings.pinchToZoom
            view.diagnostics = diagnostics
            view.applyThemeAndTypography(
                palette = palette,
                fontSizeSp = settings.fontSizeSp,
                fontChoice = settings.fontChoice,
                wordWrap = settings.wordWrap,
                lineHeightMultiplier = settings.lineHeightMultiplier
            )
            val fileChanged = lastFileKey[0] != fileKey
            if (fileChanged) {
                lastFileKey[0] = fileKey
            }
            view.syncExternalValue(value, filePathChanged = fileChanged)
        }
    )
}
