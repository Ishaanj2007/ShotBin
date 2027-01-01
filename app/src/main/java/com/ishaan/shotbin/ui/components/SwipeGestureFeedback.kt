package com.ishaan.shotbin.ui.components

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.ishaan.shotbin.data.preferences.SwipeAction
import kotlin.math.pow

/** Semantic color category for directional swipe feedback gradients. */
enum class SwipeFeedbackKind {
    NONE,
    SAVE_GREEN,
    DELETE_RED,
    TIMER_YELLOW,
    TRASH_NEUTRAL
}

/** Edge from which the directional feedback gradient radiates inward. */
enum class SwipeFeedbackEdge {
    LEFT,
    RIGHT,
    TOP
}

/**
 * Restrained maximum alpha for directional swipe gradients so screenshot content
 * stays crisp and readable even at full threshold commitment.
 */
const val SWIPE_GRADIENT_MAX_ALPHA: Float = 0.36f

/** Restrained green hue used for Save / Keep / Restore directional swipe feedback. */
val SwipeSaveGreenColor = Color(0xFF2E7D32)

/** Restrained warm amber-yellow hue used for Timer directional swipe feedback. */
val SwipeTimerYellowColor = Color(0xFFE6A100)

/** Maps an existing [SwipeAction] to its directional feedback category. */
fun resolveSwipeFeedbackKind(action: SwipeAction): SwipeFeedbackKind = when (action) {
    SwipeAction.KEEP -> SwipeFeedbackKind.SAVE_GREEN
    SwipeAction.DELETE -> SwipeFeedbackKind.DELETE_RED
    SwipeAction.CHANGE_TIMER -> SwipeFeedbackKind.TIMER_YELLOW
    SwipeAction.NONE -> SwipeFeedbackKind.NONE
}

/**
 * Computes progressive gradient alpha from normalized swipe progress (`0f..1f`).
 *
 * Uses a gentle ease-out curve so feedback appears smoothly as the finger moves,
 * increases steadily toward the existing commit threshold, and clears to `0f` at rest.
 */
fun computeSwipeFeedbackAlpha(
    progress: Float,
    maxAlpha: Float = SWIPE_GRADIENT_MAX_ALPHA
): Float {
    val clamped = progress.coerceIn(0f, 1f)
    if (clamped <= 0.01f) return 0f
    val eased = 1f - (1f - clamped).pow(1.35f)
    return (maxAlpha * eased).coerceIn(0f, maxAlpha)
}

/** Resolves the base tint color for a [SwipeFeedbackKind]. */
fun resolveSwipeFeedbackColor(
    kind: SwipeFeedbackKind,
    colorScheme: ColorScheme
): Color = when (kind) {
    SwipeFeedbackKind.SAVE_GREEN -> SwipeSaveGreenColor
    SwipeFeedbackKind.DELETE_RED -> colorScheme.error
    SwipeFeedbackKind.TIMER_YELLOW -> SwipeTimerYellowColor
    SwipeFeedbackKind.TRASH_NEUTRAL -> colorScheme.secondary
    SwipeFeedbackKind.NONE -> Color.Transparent
}

/**
 * Builds a lightweight directional gradient fading from the swiped edge inward to transparent.
 */
fun swipeDirectionalGradientBrush(
    color: Color,
    alpha: Float,
    edge: SwipeFeedbackEdge
): Brush {
    val clampedAlpha = alpha.coerceIn(0f, 1f)
    val startColor = color.copy(alpha = clampedAlpha)
    val midColor = color.copy(alpha = clampedAlpha * 0.42f)
    val endColor = Color.Transparent

    return when (edge) {
        SwipeFeedbackEdge.LEFT -> Brush.horizontalGradient(
            0f to startColor,
            0.55f to midColor,
            1f to endColor
        )
        SwipeFeedbackEdge.RIGHT -> Brush.horizontalGradient(
            0f to endColor,
            0.45f to midColor,
            1f to startColor
        )
        SwipeFeedbackEdge.TOP -> Brush.verticalGradient(
            0f to startColor,
            0.55f to midColor,
            1f to endColor
        )
    }
}
