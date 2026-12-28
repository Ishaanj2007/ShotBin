package com.ishaan.shotbin.ui.components.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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

/**
 * Compact, Play/Pause-sized circular expiry selector for ShotBin overlays.
 *
 * Displays only:
 * - A minimal circular ring track & selected-preset arc.
 * - The active preset label centered inside (`1h`, `6h`, `12h`, `24h`).
 * - A circular hold-confirmation progress indicator when held.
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
    ringSize: Dp = 46.dp,
    touchTargetSize: Dp = 48.dp,
    strokeWidth: Dp = 3.dp,
    holdProgress: Float = 0f
) {
    val totalPresets = QuickRingPresets.availablePresets().size.coerceAtLeast(1)
    val presetFraction = (QuickRingPresets.indexOf(selectedPreset) + 1).toFloat() / totalPresets.toFloat()

    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val accentColor = MaterialTheme.colorScheme.primary
    val confirmedFill = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
    val labelColor = if (isConfirmed) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(touchTargetSize)
            .testTag("quick_ring")
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "Expiry timer ${selectedPreset.displayLabel}"
                stateDescription = if (isConfirmed) {
                    "Confirmed ${selectedPreset.displayLabel}"
                } else {
                    "Selected ${selectedPreset.displayLabel}. Tap to cycle, hold to confirm."
                }
                onClick(label = "Next expiry preset") {
                    onCyclePreset()
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction(label = "Confirm ${selectedPreset.displayLabel}") {
                        onConfirmPreset()
                        true
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.size(ringSize)) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)

            // Soft fill when the currently displayed duration has been confirmed
            if (isConfirmed) {
                drawCircle(
                    color = confirmedFill,
                    radius = (size.minDimension - strokePx * 1.4f) / 2f
                )
            }

            // Minimal base track
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Subtle segment representing the selected preset (1/4 .. 4/4)
            drawArc(
                color = accentColor.copy(alpha = if (isConfirmed) 1f else 0.72f),
                startAngle = -90f,
                sweepAngle = 360f * presetFraction,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Active hold confirmation progress ring
            val clampedHold = holdProgress.coerceIn(0f, 1f)
            if (clampedHold > 0.01f) {
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = 360f * clampedHold,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx + 1.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        Text(
            text = selectedPreset.displayLabel,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            ),
            color = labelColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            modifier = Modifier.testTag("quick_ring_label")
        )
    }
}
