package com.ishaan.shotbin.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.preferences.OverlayLayoutStyle
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.platform.ForegroundPopupState
import com.ishaan.shotbin.platform.OverlayPopupContent
import kotlinx.coroutines.delay

/**
 * Lifecycle-aware in-app Compose popup host used when ShotBin is in the RESUMED foreground state.
 * Renders the user's selected [OverlayLayoutStyle] using the shared [OverlayPopupContent] contract
 * and starts the 5-second auto-Keep countdown only after the card is laid out and visible.
 *
 * Locking [remember]ed layout style to `mediaStoreId` guarantees that changing the preference in
 * Settings applies to the next newly displayed popup without resetting an active countdown.
 */
@Composable
fun ForegroundDecisionPopupHost(
    state: ForegroundPopupState,
    onKeep: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onSelectTimer: (Long, Long) -> Unit,
    onTimeout: (Long) -> Unit,
    onManualDismiss: (Long) -> Unit,
    onVisible: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeStyle = remember(state.entity.mediaStoreId) { state.layoutStyle }
    var isVisible by remember(state.entity.mediaStoreId) { mutableStateOf(false) }
    var progress by remember(state.entity.mediaStoreId) { mutableFloatStateOf(1f) }
    var showCustomEditor by remember(state.entity.mediaStoreId) { mutableStateOf(false) }
    var customMinutes by remember(state.entity.mediaStoreId) { mutableIntStateOf(60) }

    LaunchedEffect(state.entity.mediaStoreId, isVisible, showCustomEditor) {
        if (!isVisible || showCustomEditor) return@LaunchedEffect
        onVisible(state.entity.mediaStoreId)
        val totalMs = 5_000L
        val stepMs = 50L
        var remainingMs = totalMs
        while (remainingMs > 0L) {
            delay(stepMs)
            remainingMs = (remainingMs - stepMs).coerceAtLeast(0L)
            progress = remainingMs.toFloat() / totalMs.toFloat()
        }
        onTimeout(state.entity.mediaStoreId)
    }

    val content = remember(state, activeStyle) {
        OverlayPopupContent.fromEntity(
            entity = state.entity,
            timerChoicesMillis = state.timerChoicesMillis,
            defaultTimerMillis = state.defaultTimerMillis,
            selectedPresetName = state.selectedPresetName,
            layoutStyle = activeStyle,
            queuePosition = state.queuePosition,
            queueTotal = state.queueTotal,
            isPreviewDemo = false
        )
    }

    val callbacks = remember(state.entity.mediaStoreId, customMinutes) {
        OverlayLayoutCallbacks(
            onKeep = { onKeep(state.entity.mediaStoreId) },
            onDelete = { onDelete(state.entity.mediaStoreId) },
            onSelectTimer = { durationMillis -> onSelectTimer(state.entity.mediaStoreId, durationMillis) },
            onToggleCustomEditor = { showCustomEditor = !showCustomEditor },
            onDismiss = { onManualDismiss(state.entity.mediaStoreId) },
            onCustomMinus = { customMinutes = (customMinutes - 15).coerceAtLeast(15) },
            onCustomPlus = { customMinutes = (customMinutes + 15).coerceAtMost(7 * 24 * 60) },
            onCustomApply = {
                onSelectTimer(
                    state.entity.mediaStoreId,
                    customMinutes * TimerPresets.MIN_DURATION_MILLIS
                )
            }
        )
    }

    val isBottomDock = activeStyle == OverlayLayoutStyle.BOTTOM_DOCK
    val maxCardWidth = if (activeStyle == OverlayLayoutStyle.SPLIT_VIEW) 396.dp else 360.dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(if (isBottomDock) Modifier.navigationBarsPadding() else Modifier)
            .padding(16.dp),
        contentAlignment = if (isBottomDock) Alignment.BottomCenter else Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = maxCardWidth)
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    if (coords.size.width > 0 && coords.size.height > 0 && !isVisible) {
                        isVisible = true
                    }
                }
                .testTag("foreground_decision_popup"),
            shape = ShotBinTokens.HeroShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 8.dp,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        ) {
            when (activeStyle) {
                OverlayLayoutStyle.MINIMAL -> MinimalOverlayContent(
                    content = content,
                    progress = progress,
                    showCustomEditor = showCustomEditor,
                    customMinutes = customMinutes,
                    callbacks = callbacks
                )
                OverlayLayoutStyle.SPLIT_VIEW -> SplitViewOverlayContent(
                    content = content,
                    progress = progress,
                    showCustomEditor = showCustomEditor,
                    customMinutes = customMinutes,
                    callbacks = callbacks
                )
                OverlayLayoutStyle.PREVIEW_FOCUS -> PreviewFocusOverlayContent(
                    content = content,
                    progress = progress,
                    showCustomEditor = showCustomEditor,
                    customMinutes = customMinutes,
                    callbacks = callbacks
                )
                OverlayLayoutStyle.BOTTOM_DOCK -> BottomDockOverlayContent(
                    content = content,
                    progress = progress,
                    showCustomEditor = showCustomEditor,
                    customMinutes = customMinutes,
                    callbacks = callbacks
                )
            }
        }
    }
}
