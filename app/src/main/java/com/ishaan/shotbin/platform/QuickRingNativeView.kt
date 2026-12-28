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
import kotlin.math.roundToInt

/**
 * Lightweight native Canvas implementation of ShotBin's circular Quick Ring control for the
 * background [android.view.WindowManager] overlay when `OverlayLayoutStyle.QUICK_RING` is active.
 *
 * Reuses [QuickRingPresets] and [QuickRingGestureStateMachine] so tap-to-cycle and ~1s
 * hold-to-confirm behave identically to the Compose foreground popup.
 */
internal class QuickRingNativeView(
    context: Context,
    palette: OverlayPopupPalette,
    var onCyclePreset: () -> Unit,
    var onConfirmPreset: () -> Unit
) : View(context) {

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val ringHandler = Handler(Looper.getMainLooper())
    private val gestureMachine = QuickRingGestureStateMachine(QuickRingPresets.HOLD_CONFIRM_DURATION_MILLIS)

    private var currentPreset: QuickRingPreset = QuickRingPresets.defaultPreset
    private var isConfirmed: Boolean = false
    private var holdProgress: Float = 0f
    private var animatedPresetFraction: Float = computePresetFraction(QuickRingPresets.defaultPreset)
    private var bloomProgress: Float = 0f

    private var presetAnimator: ValueAnimator? = null
    private var holdResetAnimator: ValueAnimator? = null
    private var bloomAnimator: ValueAnimator? = null

    private var trackColor: Int = withAlpha(palette.cardStroke, 180)
    private var accentColor: Int = palette.progressFill
    private var confirmedFillColor: Int = withAlpha(palette.badgeBg, 155)
    private var normalTextColor: Int = palette.titleText
    private var confirmedTextColor: Int = palette.badgeIcon

    private val strokePx = 3f * density
    private val holdStrokePx = 4.5f * density
    private val ringDiameterPx = 46f * density
    private val arcRect = RectF()
    private val smoothInterpolator = DecelerateInterpolator(1.5f)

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
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            12f,
            context.resources.displayMetrics
        )
    }

    private var downX = 0f
    private var downY = 0f
    private var confirmedDuringGesture = false
    private var cancelledDuringGesture = false

    private val holdTickRunnable = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow || confirmedDuringGesture || cancelledDuringGesture) return
            val outcome = gestureMachine.onAdvance(16L)
            holdProgress = gestureMachine.holdProgress
            if (outcome == QuickRingGestureStateMachine.Outcome.HOLD_CONFIRM) {
                confirmedDuringGesture = true
                holdProgress = 1f
                performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                startConfirmationBloom()
                onConfirmPreset()
                invalidate()
                return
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

    fun bindState(preset: QuickRingPreset, confirmed: Boolean) {
        val targetFraction = computePresetFraction(preset)
        val changedPreset = currentPreset.id != preset.id
        currentPreset = preset
        isConfirmed = confirmed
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

    fun updateTheme(palette: OverlayPopupPalette) {
        trackColor = withAlpha(palette.cardStroke, 180)
        accentColor = palette.progressFill
        confirmedFillColor = withAlpha(palette.badgeBg, 155)
        normalTextColor = palette.titleText
        confirmedTextColor = palette.badgeIcon
        invalidate()
    }

    fun cancelForDismissOrSwitch() {
        cancelledDuringGesture = true
        ringHandler.removeCallbacks(holdTickRunnable)
        presetAnimator?.cancel()
        holdResetAnimator?.cancel()
        bloomAnimator?.cancel()
        bloomProgress = 0f
        gestureMachine.reset()
        holdProgress = 0f
        invalidate()
    }

    private fun computePresetFraction(preset: QuickRingPreset): Float {
        val totalPresets = QuickRingPresets.availablePresets().size.coerceAtLeast(1)
        return (QuickRingPresets.indexOf(preset) + 1).toFloat() / totalPresets.toFloat()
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
            invalidate()
            return
        }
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

    private fun updateContentDescription() {
        contentDescription = if (isConfirmed) {
            "Expiry timer ${currentPreset.displayLabel}, confirmed"
        } else {
            "Expiry timer ${currentPreset.displayLabel}. Tap to cycle, hold to confirm."
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val target = (48f * density).roundToInt()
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
        val radius = (effectiveSize - strokePx) / 2f
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        if (isConfirmed) {
            fillPaint.color = confirmedFillColor
            canvas.drawCircle(cx, cy, (effectiveSize - strokePx * 1.4f) / 2f, fillPaint)
        }

        trackPaint.color = trackColor
        canvas.drawArc(arcRect, 0f, 360f, false, trackPaint)

        arcPaint.color = if (isConfirmed) accentColor else withAlpha(accentColor, 184)
        canvas.drawArc(arcRect, -90f, 360f * animatedPresetFraction, false, arcPaint)

        val clampedHold = holdProgress.coerceIn(0f, 1f)
        if (clampedHold > 0.01f) {
            holdPaint.color = accentColor
            canvas.drawArc(arcRect, -90f, 360f * clampedHold, false, holdPaint)
        }

        if (bloomProgress > 0.005f) {
            val extraRadius = 7f * density * bloomProgress
            val bloomAlpha = ((1f - bloomProgress) * 0.42f * 255f).roundToInt().coerceIn(0, 255)
            bloomPaint.color = withAlpha(accentColor, bloomAlpha)
            bloomPaint.strokeWidth = (2f * (1f - bloomProgress * 0.5f)) * density
            canvas.drawCircle(cx, cy, radius + extraRadius, bloomPaint)
        }

        textPaint.color = if (isConfirmed) confirmedTextColor else normalTextColor
        val fm = textPaint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText(currentPreset.displayLabel, cx, baseline, textPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                holdResetAnimator?.cancel()
                downX = event.x
                downY = event.y
                confirmedDuringGesture = false
                cancelledDuringGesture = false
                holdProgress = 0f
                gestureMachine.onPointerDown()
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
                val dx = event.x - downX
                val dy = event.y - downY
                if ((dx * dx + dy * dy) > (touchSlop * 2.5f) * (touchSlop * 2.5f)) {
                    cancelActiveGesture()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                ringHandler.removeCallbacks(holdTickRunnable)
                if (!cancelledDuringGesture) {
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
                cancelActiveGesture()
                return true
            }
            else -> return super.onTouchEvent(event)
        }
    }

    override fun performClick(): Boolean = super.performClick()

    private fun cancelActiveGesture() {
        cancelledDuringGesture = true
        ringHandler.removeCallbacks(holdTickRunnable)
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
