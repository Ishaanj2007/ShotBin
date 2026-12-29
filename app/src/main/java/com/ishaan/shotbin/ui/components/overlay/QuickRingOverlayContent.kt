package com.ishaan.shotbin.ui.components.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.preferences.QuickRingSelectionState

/**
 * Standalone floating circular **Quick Ring** overlay for the foreground Compose host.
 *
 * Renders ONLY a single compact circular ring (~54dp visual circle) with the selected duration
 * inside it. Zero cards, headers, close icons, preview thumbnails, Keep/Delete buttons, or
 * countdown bars.
 */
@Composable
fun QuickRingOverlayContent(
    itemKey: Long,
    quickRingState: QuickRingSelectionState,
    countdownProgress: Float?,
    onQuickRingCycle: () -> Unit,
    onQuickRingConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    val discColor = MaterialTheme.colorScheme.surface
    val discBorder = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(72.dp)
            .testTag("overlay_layout_quick_ring")
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .shadow(elevation = 8.dp, shape = CircleShape, clip = false)
                .background(color = discColor, shape = CircleShape)
                .border(width = 1.dp, color = discBorder, shape = CircleShape)
        )
        QuickRing(
            selectedPreset = quickRingState.selectedPreset,
            isConfirmed = quickRingState.isCurrentSelectionConfirmed,
            onCyclePreset = onQuickRingCycle,
            onConfirmPreset = onQuickRingConfirm,
            itemKey = itemKey,
            ringSize = 54.dp,
            touchTargetSize = 72.dp,
            strokeWidth = 3.25.dp,
            countdownProgress = countdownProgress,
            isSaveSelected = quickRingState.isSaveSelected,
            holdToConfirmEnabled = quickRingState.isSaveSelected
        )
    }
}
