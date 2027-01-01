package com.ishaan.shotbin.ui.components.overlay

import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ishaan.shotbin.data.preferences.QuickRingPreset
import com.ishaan.shotbin.data.preferences.QuickRingPresets
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.pow

/** Maximum balloon scale factor at 100% hold completion (1.14x, within 1.10x–1.16x). */
const val QUICK_RING_BALLOON_MAX_SCALE: Float = 1.14f

/**
 * Computes the restrained balloon-inflation scale for Quick Ring's hold progress.
 *
 * Uses a gentle ease-out curve so inflation responds immediately on press and smoothly
 * approaches [maxScale] as the hold nears confirmation.
 */
fun computeBalloonInflationScale(
    holdProgress: Float,
    maxScale: Float = QUICK_RING_BALLOON_MAX_SCALE
): Float {
    val clamped = holdProgress.coerceIn(0f, 1f)
    if (clamped == 0f) return 1f
    val eased = 1f - (1f - clamped).pow(1.45f)
    return 1f + (maxScale - 1f) * eased
}

/**
 * Pure-JVM progressive haptic pulse scheduler for Quick Ring's ~1s balloon-inflation hold.
 *
 * Emits a subtle start tick at 0% hold progress followed by gently accelerating ticks
 * (`0.00, 0.20, 0.38, 0.54, 0.68, 0.80, 0.90` — intervals shrinking from 200ms to 100ms)
 * and stops before 100% so the single final `CONFIRM` haptic remains distinct.
 */
class QuickRingHapticProgression(
    private val thresholds: List<Float> = DEFAULT_THRESHOLDS
) {
    enum class Pulse { START, PROGRESS_TICK }

    private var nextIndex: Int = 0

    fun nextPulseForProgress(holdProgress: Float): Pulse? {
        val clamped = holdProgress.coerceIn(0f, 1f)
        if (nextIndex >= thresholds.size || clamped >= 1f) return null
        val threshold = thresholds[nextIndex]
        if (clamped < threshold) return null
        val pulse = if (nextIndex == 0) Pulse.START else Pulse.PROGRESS_TICK
        nextIndex++
        // Skip any thresholds already passed in a single coarse step so pulses never burst
        while (nextIndex < thresholds.size && clamped >= thresholds[nextIndex]) {
            nextIndex++
        }
        return pulse
    }

    fun reset() {
        nextIndex = 0
    }

    companion object {
        val DEFAULT_THRESHOLDS = listOf(0.0f, 0.20f, 0.38f, 0.54f, 0.68f, 0.80f, 0.90f)
    }
}

/**
 * Computes the clockwise-draining outer arc for Quick Ring's 5-second auto-Keep countdown.
 *
 * At `progress = 1f`, the ring is completely filled starting at 12 o'clock (`-90°`, sweep `360°`).
 * As `progress` approaches `0f`, the start angle advances clockwise so the remaining stroke
 * progressively disappears clockwise around the circle.
 */
fun computeClockwiseDrainArc(progress: Float): Pair<Float, Float> {
    val clamped = progress.coerceIn(0f, 1f)
    val startAngle = -90f + 360f * (1f - clamped)
    val sweepAngle = 360f * clamped
    return startAngle to sweepAngle
}

/**
 * Pure gesture state machine for [QuickRing], testable without Android instrumentation.
 *
 * Rules:
 * - Single tap (release before [holdThresholdMillis] without cancel): emits `TAP_CYCLE`.
 * - Sustained hold reaching [holdThresholdMillis]: emits `HOLD_CONFIRM` exactly once.
 * - Release after confirmation: emits `NONE` (never triggers a trailing tap).
 * - Cancel (drag out, pointer cancel, item change): emits `NONE`.
 */
class QuickRingGestureStateMachine(
    private val holdThresholdMillis: Long = QuickRingPresets.HOLD_CONFIRM_DURATION_MILLIS
) {
    enum class Outcome { NONE, TAP_CYCLE, HOLD_CONFIRM }

    private var active: Boolean = false
    private var cancelled: Boolean = false
    private var confirmed: Boolean = false
    private var elapsedMillis: Long = 0L

    val holdProgress: Float
        get() = if (!active || cancelled) 0f else (elapsedMillis.toFloat() / holdThresholdMillis.toFloat()).coerceIn(0f, 1f)

    fun onPointerDown() {
        active = true
        cancelled = false
        confirmed = false
        elapsedMillis = 0L
    }

    fun onAdvance(deltaMillis: Long): Outcome {
        if (!active || cancelled || confirmed) return Outcome.NONE
        elapsedMillis = (elapsedMillis + deltaMillis.coerceAtLeast(0L)).coerceAtMost(holdThresholdMillis)
        return if (elapsedMillis >= holdThresholdMillis) {
            confirmed = true
            Outcome.HOLD_CONFIRM
        } else {
            Outcome.NONE
        }
    }

    fun onPointerUp(): Outcome {
        if (!active) return Outcome.NONE
        val outcome = when {
            cancelled || confirmed -> Outcome.NONE
            else -> Outcome.TAP_CYCLE
        }
        reset()
        return outcome
    }

    fun onCancel() {
        cancelled = true
        reset()
    }

    fun reset() {
        active = false
        cancelled = false
        confirmed = false
        elapsedMillis = 0L
    }
}

/**
 * Compact, Play/Pause-sized circular expiry selector for ShotBin overlays.
 *
 * Interaction model:
 * - **Tap**: Cycles to the next fixed preset (`1h → 6h → 12h → 24h → 1h`).
 * - **Hold (~1s)**: Progresses smoothly around the ring and confirms the selected preset once.
 * - **Early release / drag outside / cancel**: Resets cleanly without confirming or firing a tap.
 *
 * Uses existing Material 3 theme tokens only — zero hardcoded Light/Dark colors.
 */
@Composable
fun QuickRing(
    selectedPreset: QuickRingPreset,
    isConfirmed: Boolean,
    onCyclePreset: () -> Unit,
    onConfirmPreset: () -> Unit,
    modifier: Modifier = Modifier,
    itemKey: Any = Unit,
    ringSize: Dp = 46.dp,
    touchTargetSize: Dp = 48.dp,
    strokeWidth: Dp = 3.dp,
    holdDurationMillis: Long = QuickRingPresets.HOLD_CONFIRM_DURATION_MILLIS,
    externalHoldProgress: Float? = null,
    countdownProgress: Float? = null,
    isSaveSelected: Boolean = false,
    holdToConfirmEnabled: Boolean = true,
    onHoldStateChange: (Boolean) -> Unit = {}
) {
    val currentOnCycle by rememberUpdatedState(onCyclePreset)
    val currentOnConfirm by rememberUpdatedState(onConfirmPreset)
    val currentOnHoldStateChange by rememberUpdatedState(onHoldStateChange)
    val view = LocalView.current
    val context = LocalContext.current
    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }

    val scope = rememberCoroutineScope()
    var internalHoldProgress by remember(itemKey) { mutableFloatStateOf(0f) }
    var isHolding by remember(itemKey) { mutableStateOf(false) }
    val bloomProgress = remember(itemKey) { Animatable(0f) }
    var bloomJob by remember(itemKey) { mutableStateOf<Job?>(null) }

    // Cancel any active hold or bloom when the queue item changes
    val gestureMachine = remember(itemKey, holdDurationMillis) {
        QuickRingGestureStateMachine(holdDurationMillis)
    }
    val hapticProgression = remember(itemKey, holdDurationMillis) {
        QuickRingHapticProgression()
    }
    var holdJob by remember(itemKey) { mutableStateOf<Job?>(null) }

    DisposableEffect(itemKey) {
        onDispose {
            holdJob?.cancel()
            holdJob = null
            bloomJob?.cancel()
            bloomJob = null
            gestureMachine.reset()
            hapticProgression.reset()
            internalHoldProgress = 0f
            isHolding = false
            currentOnHoldStateChange(false)
        }
    }

    LaunchedEffect(itemKey) {
        holdJob?.cancel()
        holdJob = null
        bloomJob?.cancel()
        bloomJob = null
        bloomProgress.snapTo(0f)
        gestureMachine.reset()
        hapticProgression.reset()
        internalHoldProgress = 0f
        isHolding = false
        currentOnHoldStateChange(false)
    }

    val effectiveHoldProgress = externalHoldProgress ?: internalHoldProgress
    val animatedHoldProgress by animateFloatAsState(
        targetValue = effectiveHoldProgress.coerceIn(0f, 1f),
        animationSpec = tween(
            durationMillis = if (isHolding || externalHoldProgress != null) 32 else 180,
            easing = FastOutSlowInEasing
        ),
        label = "quickRingHoldProgress"
    )
    val targetBalloonScale = if (reduceMotion) {
        1f
    } else {
        computeBalloonInflationScale(effectiveHoldProgress)
    }
    val animatedBalloonScale by animateFloatAsState(
        targetValue = targetBalloonScale,
        animationSpec = if (isHolding || externalHoldProgress != null) {
            tween(durationMillis = 48, easing = FastOutSlowInEasing)
        } else {
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "quickRingBalloonScale"
    )
    val totalPresets = QuickRingPresets.fromDurations(emptyList()).size.coerceAtLeast(1)
    val targetPresetFraction = (QuickRingPresets.indexOf(selectedPreset) + 1).toFloat() / totalPresets.toFloat()
    val animatedPresetFraction by animateFloatAsState(
        targetValue = targetPresetFraction,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "quickRingPresetFraction"
    )
    val animatedCountdownProgress by animateFloatAsState(
        targetValue = (countdownProgress ?: 1f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 60, easing = FastOutSlowInEasing),
        label = "quickRingCountdownProgress"
    )

    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val accentColor = MaterialTheme.colorScheme.primary
    val confirmedFill = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
    val labelColor = if (isConfirmed || isSaveSelected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val displayText = if (isSaveSelected) QuickRingPresets.SAVE_LABEL else selectedPreset.displayLabel
    val displayFontSize = if (isSaveSelected) 11.sp else 12.sp

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(touchTargetSize)
            .testTag("quick_ring")
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = if (isSaveSelected) {
                    "Save permanently without a timer"
                } else {
                    "Expiry timer ${selectedPreset.displayLabel}"
                }
                stateDescription = if (isSaveSelected) {
                    "Save selected. Tap to cycle timer options, hold to keep permanently."
                } else if (isConfirmed) {
                    "Confirmed ${selectedPreset.displayLabel}"
                } else {
                    "Selected ${selectedPreset.displayLabel}. Tap to cycle, hold to schedule."
                }
                onClick(label = "Next option") {
                    currentOnCycle()
                    true
                }
                customActions = if (holdToConfirmEnabled) {
                    val actionLabel = if (isSaveSelected) {
                        "Save permanently"
                    } else {
                        "Schedule ${selectedPreset.displayLabel} timer"
                    }
                    listOf(
                        CustomAccessibilityAction(label = actionLabel) {
                            currentOnConfirm()
                            true
                        }
                    )
                } else {
                    emptyList()
                }
            }
            .pointerInput(itemKey, holdDurationMillis, holdToConfirmEnabled) {
                val slopPx = viewConfiguration.touchSlop
                var gestureGeneration = 0
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startPos = down.position
                    val activeGeneration = ++gestureGeneration

                    holdJob?.cancel()
                    gestureMachine.onPointerDown()
                    hapticProgression.reset()
                    isHolding = holdToConfirmEnabled
                    if (holdToConfirmEnabled) {
                        currentOnHoldStateChange(true)
                        if (hapticProgression.nextPulseForProgress(0f) == QuickRingHapticProgression.Pulse.START) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    }
                    internalHoldProgress = 0f

                    var confirmedDuringGesture = false
                    var cancelledDuringGesture = false

                    if (holdToConfirmEnabled) {
                        val stepMs = 16L
                        val gestureItemKey = itemKey
                        holdJob = scope.launch {
                            while (true) {
                                delay(stepMs)
                                if (gestureItemKey != itemKey || activeGeneration != gestureGeneration || cancelledDuringGesture) break
                                val outcome = gestureMachine.onAdvance(stepMs)
                                val nextProgress = gestureMachine.holdProgress
                                internalHoldProgress = nextProgress
                                if (outcome == QuickRingGestureStateMachine.Outcome.HOLD_CONFIRM) {
                                    if (gestureItemKey != itemKey || activeGeneration != gestureGeneration || cancelledDuringGesture) break
                                    confirmedDuringGesture = true
                                    internalHoldProgress = 1f
                                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                    bloomJob?.cancel()
                                    bloomJob = scope.launch {
                                        bloomProgress.snapTo(0f)
                                        bloomProgress.animateTo(
                                            targetValue = 1f,
                                            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
                                        )
                                        bloomProgress.snapTo(0f)
                                    }
                                    currentOnConfirm()
                                    break
                                } else if (!cancelledDuringGesture && nextProgress > 0f &&
                                    activeGeneration == gestureGeneration &&
                                    hapticProgression.nextPulseForProgress(nextProgress) != null
                                ) {
                                    view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK)
                                }
                            }
                        }
                    }

                    // Track until release, cancellation, second pointer, or drag outside slop
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            if (event.changes.size > 1) {
                                cancelledDuringGesture = true
                                gestureMachine.onCancel()
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                cancelledDuringGesture = true
                                gestureMachine.onCancel()
                                break
                            }
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            val distance = (change.position - startPos).getDistance()
                            if (distance > slopPx * 2.5f) {
                                cancelledDuringGesture = true
                                gestureMachine.onCancel()
                                break
                            }
                            change.consume()
                        }
                    } finally {
                        gestureGeneration++
                        holdJob?.cancel()
                        holdJob = null
                        hapticProgression.reset()
                        isHolding = false
                        currentOnHoldStateChange(false)
                        if (!cancelledDuringGesture) {
                            val outcome = gestureMachine.onPointerUp()
                            if (outcome == QuickRingGestureStateMachine.Outcome.TAP_CYCLE && !confirmedDuringGesture) {
                                currentOnCycle()
                            }
                        } else {
                            gestureMachine.onCancel()
                        }
                        internalHoldProgress = 0f
                    }
                }
            }
    ) {
        Canvas(
            modifier = Modifier
                .size(ringSize)
                .graphicsLayer {
                    scaleX = animatedBalloonScale
                    scaleY = animatedBalloonScale
                }
        ) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)

            if (isConfirmed || isSaveSelected) {
                drawCircle(
                    color = confirmedFill.copy(alpha = if (isSaveSelected) 0.92f else 0.6f),
                    radius = (size.minDimension - strokePx * 1.4f) / 2f
                )
            }

            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            if (isSaveSelected) {
                // Solid accent ring clearly identifies SAVE as an actionable confirm step.
                drawArc(
                    color = accentColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            } else if (countdownProgress != null) {
                // Outer 5-second auto-Keep ring draining smoothly clockwise.
                val (drainStart, drainSweep) = computeClockwiseDrainArc(animatedCountdownProgress)
                if (drainSweep > 0.5f) {
                    drawArc(
                        color = accentColor.copy(alpha = if (isConfirmed) 1f else 0.88f),
                        startAngle = drainStart,
                        sweepAngle = drainSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            } else {
                drawArc(
                    color = accentColor.copy(alpha = if (isConfirmed) 1f else 0.72f),
                    startAngle = -90f,
                    sweepAngle = 360f * animatedPresetFraction,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }

            val clampedHold = animatedHoldProgress.coerceIn(0f, 1f)
            if (clampedHold > 0.01f) {
                val holdInset = if (countdownProgress != null) strokePx * 1.45f else 0f
                val holdTopLeft = Offset(inset + holdInset / 2f, inset + holdInset / 2f)
                val holdSize = Size(
                    (arcSize.width - holdInset).coerceAtLeast(1f),
                    (arcSize.height - holdInset).coerceAtLeast(1f)
                )
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = 360f * clampedHold,
                    useCenter = false,
                    topLeft = holdTopLeft,
                    size = holdSize,
                    style = Stroke(width = strokePx + 1.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            val bloom = bloomProgress.value
            if (bloom > 0.005f) {
                val baseRadius = (size.minDimension - strokePx) / 2f
                val extraRadius = 7.dp.toPx() * bloom
                drawCircle(
                    color = accentColor.copy(alpha = (1f - bloom) * 0.42f),
                    radius = baseRadius + extraRadius,
                    style = Stroke(width = (2.dp * (1f - bloom * 0.5f)).toPx())
                )
            }
        }

        AnimatedContent(
            targetState = displayText,
            transitionSpec = {
                (fadeIn(animationSpec = tween(150)) + scaleIn(initialScale = 0.86f, animationSpec = tween(150)))
                    .togetherWith(
                        fadeOut(animationSpec = tween(100)) + scaleOut(targetScale = 0.92f, animationSpec = tween(100))
                    )
            },
            label = "quickRingLabelTransition"
        ) { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = displayFontSize,
                    fontWeight = FontWeight.Bold
                ),
                color = labelColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = animatedBalloonScale
                        scaleY = animatedBalloonScale
                    }
                    .testTag("quick_ring_label")
            )
        }
    }
}
