package com.ishaan.shotbin.platform

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import com.ishaan.shotbin.data.preferences.QuickRingPreset
import com.ishaan.shotbin.data.preferences.QuickRingPresets
import com.ishaan.shotbin.ui.components.overlay.QuickRingGestureStateMachine
import com.ishaan.shotbin.ui.components.overlay.QuickRingHapticProgression
import com.ishaan.shotbin.ui.components.overlay.computeBalloonInflationScale
import com.ishaan.shotbin.ui.components.overlay.computeClockwiseDrainArc
import kotlin.math.roundToInt

/**
 * Standalone floating circular Quick Ring overlay view for `OverlayLayoutStyle.QUICK_RING`.
 *
 * Renders ONLY a single compact circular ring (~54dp visual diameter inside a transparent 72dp
 * touch/bloom box) displaying the currently selected duration (e.g. `24h`). No card, buttons,
 * headers, close icon, preview thumbnail, or countdown bar.
 *
 * Interactions:
 * - **Tap**: cycles through the four fixed presets (`1h`, `6h`, `12h`, `24h`).
 * - **Hold (~1s)**: fills the border progress arc and confirms once with a subtle expanding bloom
 *   and a single `HapticFeedbackConstants.CONFIRM` haptic.
 * - **Drag**: moves the floating circle freely and persists its last position when released.
 */
internal class QuickRingNativeView(
    context: Context,
    palette: OverlayPopupPalette,
    var onCyclePreset: () -> Unit,
    var onConfirmPreset: () -> Unit,
    var onDragStart: () -> Unit = {},
    var onDragBy: (dx: Float, dy: Float) -> Unit = { _, _ -> },
    var onDragEnd: () -> Unit = {}
) : View(context) {

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val ringHandler = Handler(Looper.getMainLooper())
    private val gestureMachine = QuickRingGestureStateMachine(QuickRingPresets.HOLD_CONFIRM_DURATION_MILLIS)
    private val hapticProgression = QuickRingHapticProgression()

    private var currentPreset: QuickRingPreset =
        QuickRingPresets.fromDurations(emptyList()).first()
    private var isConfirmed: Boolean = false
    private var isSaveSelected: Boolean = false
    private var countdownVisible: Boolean = true
    private var holdProgress: Float = 0f
    private var inflationScale: Float = 1f
    private var countdownProgress: Float = 1f
    private var animatedPresetFraction: Float = computePresetFraction(currentPreset)
    private var bloomProgress: Float = 0f

    private var presetAnimator: ValueAnimator? = null
    private var holdResetAnimator: ValueAnimator? = null
    private var deflateAnimator: ValueAnimator? = null
    private var bloomAnimator: ValueAnimator? = null

    private var discColor: Int = palette.cardSurface
    private var discStrokeColor: Int = withAlpha(palette.cardStroke, 190)
    private var trackColor: Int = withAlpha(palette.cardStroke, 140)
    private var accentColor: Int = palette.progressFill
    private var confirmedFillColor: Int = withAlpha(palette.badgeBg, 195)
    private var normalTextColor: Int = palette.titleText
    private var confirmedTextColor: Int = palette.badgeIcon

    private val strokePx = 3.25f * density
    private val holdStrokePx = 4f * density
    private val ringDiameterPx = 54f * density
    private val arcRect = RectF()
    private val holdArcRect = RectF()
    private val smoothInterpolator = DecelerateInterpolator(1.5f)

    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val discStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = strokePx
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = strokePx
    }
    private val holdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = holdStrokePx
    }
    private val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val durationTextSizePx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        13f,
        context.resources.displayMetrics
    )
    private val saveTextSizePx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        11f,
        context.resources.displayMetrics
    )
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = durationTextSizePx
    }

    private var downRawX = 0f
    private var downRawY = 0f
    private var isDragging = false
    private var confirmedDuringGesture = false
    private var cancelledDuringGesture = false
    private var activeGestureGeneration = 0
    private var runningTickGeneration = -1

    private val holdTickRunnable = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow ||
                isDragging ||
                confirmedDuringGesture ||
                cancelledDuringGesture ||
                runningTickGeneration != activeGestureGeneration
            ) return
            val outcome = gestureMachine.onAdvance(16L)
            holdProgress = gestureMachine.holdProgress
            inflationScale = if (ValueAnimator.areAnimatorsEnabled()) {
                computeBalloonInflationScale(holdProgress)
            } else {
                1f
            }
            if (outcome == QuickRingGestureStateMachine.Outcome.HOLD_CONFIRM) {
                confirmedDuringGesture = true
                holdProgress = 1f
                inflationScale = if (ValueAnimator.areAnimatorsEnabled()) {
                    computeBalloonInflationScale(1f)
                } else {
                    1f
                }
                performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                startConfirmationBloom()
                onConfirmPreset()
                invalidate()
                return
            }
            if (holdProgress > 0f && hapticProgression.nextPulseForProgress(holdProgress) != null) {
                performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK)
            }
            invalidate()
            ringHandler.postDelayed(this, 16L)
        }
    }

    init {
        isClickable = true
        isFocusable = false
        updateContentDescription()
    }

    fun bindState(
        preset: QuickRingPreset,
        confirmed: Boolean,
        saveSelected: Boolean = false
    ) {
        val targetFraction = computePresetFraction(preset)
        val changedPreset = currentPreset.id != preset.id
        currentPreset = preset
        isConfirmed = confirmed
        isSaveSelected = saveSelected
        updateContentDescription()
        if (changedPreset && isAttachedToWindow) {
            presetAnimator?.cancel()
            val startFraction = animatedPresetFraction
            presetAnimator = ValueAnimator.ofFloat(startFraction, targetFraction).apply {
                duration = 200L
                interpolator = smoothInterpolator
                addUpdateListener { anim ->
                    animatedPresetFraction = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            presetAnimator?.cancel()
            animatedPresetFraction = targetFraction
            invalidate()
        }
    }

    fun setCountdownVisible(visible: Boolean) {
        if (countdownVisible == visible) return
        countdownVisible = visible
        invalidate()
    }

    fun setCountdownProgress(progress: Float) {
        val clamped = progress.coerceIn(0f, 1f)
        if (kotlin.math.abs(clamped - countdownProgress) < 0.001f) return
        countdownProgress = clamped
        invalidate()
    }

    fun updateTheme(palette: OverlayPopupPalette) {
        discColor = palette.cardSurface
        discStrokeColor = withAlpha(palette.cardStroke, 190)
        trackColor = withAlpha(palette.cardStroke, 140)
        accentColor = palette.progressFill
        confirmedFillColor = withAlpha(palette.badgeBg, 195)
        normalTextColor = palette.titleText
        confirmedTextColor = palette.badgeIcon
        invalidate()
    }

    fun cancelForDismissOrSwitch() {
        activeGestureGeneration++
        cancelledDuringGesture = true
        isDragging = false
        ringHandler.removeCallbacks(holdTickRunnable)
        presetAnimator?.cancel()
        holdResetAnimator?.cancel()
        deflateAnimator?.cancel()
        bloomAnimator?.cancel()
        bloomProgress = 0f
        gestureMachine.reset()
        hapticProgression.reset()
        holdProgress = 0f
        inflationScale = 1f
        invalidate()
    }

    private fun computePresetFraction(preset: QuickRingPreset): Float {
        val defaults = QuickRingPresets.fromDurations(emptyList())
        return (QuickRingPresets.indexOf(preset, defaults) + 1).toFloat() / defaults.size.coerceAtLeast(1).toFloat()
    }

    private fun startConfirmationBloom() {
        bloomAnimator?.cancel()
        bloomAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 360L
            interpolator = smoothInterpolator
            addUpdateListener { anim ->
                bloomProgress = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun animateHoldProgressToIdle() {
        val start = holdProgress
        holdResetAnimator?.cancel()
        if (start <= 0.01f) {
            holdProgress = 0f
        } else {
            holdResetAnimator = ValueAnimator.ofFloat(start, 0f).apply {
                duration = 180L
                interpolator = smoothInterpolator
                addUpdateListener { anim ->
                    holdProgress = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
        animateBalloonDeflateToIdle()
    }

    private fun animateBalloonDeflateToIdle() {
        val startScale = inflationScale
        deflateAnimator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled() || startScale <= 1.002f) {
            inflationScale = 1f
            invalidate()
            return
        }
        deflateAnimator = ValueAnimator.ofFloat(startScale, 1f).apply {
            duration = 220L
            interpolator = DecelerateInterpolator(1.8f)
            addUpdateListener { anim ->
                inflationScale = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun updateContentDescription() {
        contentDescription = if (isSaveSelected) {
            "Save permanently without a timer. Tap to cycle timer options, hold to keep, drag to move."
        } else if (isConfirmed) {
            "Quick Ring ${currentPreset.displayLabel}, confirmed. Drag to move."
        } else {
            "Quick Ring ${currentPreset.displayLabel}. Tap to cycle, hold to schedule, drag to move."
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val target = (72f * density).roundToInt()
        setMeasuredDimension(
            resolveSize(target, widthMeasureSpec),
            resolveSize(target, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val effectiveSize = minOf(ringDiameterPx, minOf(width, height).toFloat())
        val discRadius = effectiveSize / 2f
        val arcRadius = (effectiveSize - strokePx) / 2f
        arcRect.set(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius)

        // Subtle confirmation bloom expanding outward inside the transparent padding
        if (bloomProgress > 0.005f) {
            val extraRadius = 8f * density * bloomProgress
            val bloomAlpha = ((1f - bloomProgress) * 0.45f * 255f).roundToInt().coerceIn(0, 255)
            bloomPaint.color = withAlpha(accentColor, bloomAlpha)
            bloomPaint.strokeWidth = (2.2f * (1f - bloomProgress * 0.45f)) * density
            canvas.drawCircle(cx, cy, discRadius * inflationScale + extraRadius, bloomPaint)
        }

        canvas.save()
        canvas.scale(inflationScale, inflationScale, cx, cy)

        // Solid circular backdrop so the ring reads cleanly over any app or wallpaper
        discPaint.color = discColor
        canvas.drawCircle(cx, cy, discRadius, discPaint)
        discStrokePaint.color = discStrokeColor
        canvas.drawCircle(cx, cy, discRadius, discStrokePaint)

        if (isConfirmed || isSaveSelected) {
            fillPaint.color = if (isSaveSelected) withAlpha(confirmedFillColor, 235) else confirmedFillColor
            canvas.drawCircle(cx, cy, (effectiveSize - strokePx * 1.4f) / 2f, fillPaint)
        }

        // Base track
        trackPaint.color = trackColor
        canvas.drawArc(arcRect, 0f, 360f, false, trackPaint)

        if (isSaveSelected) {
            // Solid accent ring clearly distinguishes SAVE as an action rather than a duration
            arcPaint.color = accentColor
            canvas.drawArc(arcRect, 0f, 360f, false, arcPaint)
        } else if (countdownVisible) {
            // Outer 5-second auto-Keep ring draining smoothly clockwise from full (1f) to empty (0f)
            val (drainStart, drainSweep) = computeClockwiseDrainArc(countdownProgress)
            if (drainSweep > 0.5f) {
                arcPaint.color = if (isConfirmed) accentColor else withAlpha(accentColor, 225)
                canvas.drawArc(arcRect, drainStart, drainSweep, false, arcPaint)
            }
        }

        // Inner hold-confirmation progress border arc while holding (~1s) on any option
        val clampedHold = holdProgress.coerceIn(0f, 1f)
        if (clampedHold > 0.01f) {
            val holdRadius = (arcRadius - strokePx * 1.45f).coerceAtLeast(1f)
            holdArcRect.set(cx - holdRadius, cy - holdRadius, cx + holdRadius, cy + holdRadius)
            holdPaint.color = accentColor
            canvas.drawArc(holdArcRect, -90f, 360f * clampedHold, false, holdPaint)
        }

        // Selected duration or SAVE label centered in the circle
        textPaint.color = if (isConfirmed || isSaveSelected) confirmedTextColor else normalTextColor
        textPaint.textSize = if (isSaveSelected) saveTextSizePx else durationTextSizePx
        val fm = textPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        val centerText = if (isSaveSelected) QuickRingPresets.SAVE_LABEL else currentPreset.displayLabel
        canvas.drawText(centerText, cx, baseline, textPaint)

        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                holdResetAnimator?.cancel()
                deflateAnimator?.cancel()
                downRawX = event.rawX
                downRawY = event.rawY
                isDragging = false
                confirmedDuringGesture = false
                cancelledDuringGesture = false
                holdProgress = 0f
                inflationScale = 1f
                runningTickGeneration = ++activeGestureGeneration
                gestureMachine.onPointerDown()
                hapticProgression.reset()
                if (hapticProgression.nextPulseForProgress(0f) == QuickRingHapticProgression.Pulse.START) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                ringHandler.removeCallbacks(holdTickRunnable)
                ringHandler.postDelayed(holdTickRunnable, 16L)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount > 1) {
                    cancelActiveGesture()
                    return true
                }
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!isDragging && !confirmedDuringGesture && (dx * dx + dy * dy) > (touchSlop * touchSlop)) {
                    isDragging = true
                    ringHandler.removeCallbacks(holdTickRunnable)
                    gestureMachine.onCancel()
                    animateHoldProgressToIdle()
                    onDragStart()
                }
                if (isDragging) {
                    onDragBy(dx, dy)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                activeGestureGeneration++
                ringHandler.removeCallbacks(holdTickRunnable)
                hapticProgression.reset()
                if (isDragging) {
                    isDragging = false
                    onDragEnd()
                } else if (!cancelledDuringGesture) {
                    val outcome = gestureMachine.onPointerUp()
                    if (outcome == QuickRingGestureStateMachine.Outcome.TAP_CYCLE && !confirmedDuringGesture) {
                        onCyclePreset()
                        performClick()
                    }
                } else {
                    gestureMachine.onCancel()
                }
                animateHoldProgressToIdle()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    isDragging = false
                    onDragEnd()
                }
                cancelActiveGesture()
                return true
            }
            else -> return super.onTouchEvent(event)
        }
    }

    override fun performClick(): Boolean = super.performClick()

    private fun cancelActiveGesture() {
        activeGestureGeneration++
        cancelledDuringGesture = true
        ringHandler.removeCallbacks(holdTickRunnable)
        hapticProgression.reset()
        gestureMachine.onCancel()
        animateHoldProgressToIdle()
    }

    override fun onDetachedFromWindow() {
        cancelForDismissOrSwitch()
        super.onDetachedFromWindow()
    }

    private fun withAlpha(argb: Int, alpha: Int): Int =
        (alpha.coerceIn(0, 255) shl 24) or (argb and 0x00FFFFFF)
}
