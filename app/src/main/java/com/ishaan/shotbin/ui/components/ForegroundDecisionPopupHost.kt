package com.ishaan.shotbin.ui.components

import android.provider.Settings
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.BuildConfig
import com.ishaan.shotbin.data.preferences.OverlayLayoutStyle
import com.ishaan.shotbin.data.preferences.QuickRingHoldAction
import com.ishaan.shotbin.data.preferences.QuickRingSelectionState
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.platform.ForegroundPopupState
import com.ishaan.shotbin.platform.OverlayPopupContent
import com.ishaan.shotbin.ui.components.overlay.QuickRingOverlayContent
import com.ishaan.shotbin.ui.theme.LocalShotBinColors
import com.ishaan.shotbin.ui.theme.ShotBinShapes
import com.ishaan.shotbin.ui.theme.ShotBinTypography
import com.ishaan.shotbin.ui.theme.semanticColorsFrom
import kotlinx.coroutines.delay

/**
 * Lifecycle-aware in-app Compose popup host used when ShotBin is in the RESUMED foreground state.
 *
 * Explicitly applies [ForegroundPopupState.themeConfig] (the exact same resolved
 * [com.ishaan.shotbin.ui.theme.OverlayThemeConfig] consumed by the background WindowManager overlay)
 * instead of relying solely on ambient Activity theme inheritance.
 *
 * Locking [remember]ed layout style to `mediaStoreId` guarantees that changing preferences in
 * Settings never resets an active 5-second countdown.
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
    var quickRingState by remember(
        state.entity.mediaStoreId,
        state.timerChoicesMillis,
        state.defaultTimerMillis
    ) {
        mutableStateOf(
            QuickRingSelectionState.initial(
                mediaStoreId = state.entity.mediaStoreId,
                timerChoicesMillis = state.timerChoicesMillis,
                defaultTimerMillis = state.defaultTimerMillis
            )
        )
    }
    var ringDismissedAfterConfirm by remember(state.entity.mediaStoreId) { mutableStateOf(false) }
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) <= 0f
        }.getOrDefault(false)
    }

    val themeConfig = state.themeConfig
    LaunchedEffect(activeStyle, themeConfig?.revision, themeConfig?.primary, themeConfig?.effectiveIsDark) {
        if (BuildConfig.DEBUG && themeConfig != null) {
            Log.d("ShotBinOverlayTheme", themeConfig.toDebugLogString("FOREGROUND", activeStyle.id))
        }
    }

    // Countdown key strictly excludes themeConfig and layoutStyle so live theme updates never reset it.
    // For Quick Ring, entering manual mode or saving immediately cancels the 5-second auto-Keep countdown.
    LaunchedEffect(
        state.entity.mediaStoreId,
        isVisible,
        showCustomEditor,
        quickRingState.isManualMode,
        quickRingState.isSaved
    ) {
        if (!isVisible || showCustomEditor || quickRingState.isManualMode || quickRingState.isSaved) {
            return@LaunchedEffect
        }
        onVisible(state.entity.mediaStoreId)
        val totalMs = 5_000L
        val stepMs = 50L
        var remainingMs = totalMs
        while (remainingMs > 0L) {
            delay(stepMs)
            remainingMs = (remainingMs - stepMs).coerceAtLeast(0L)
            progress = remainingMs.toFloat() / totalMs.toFloat()
        }
        if (quickRingState.isManualMode || quickRingState.isSaved) return@LaunchedEffect
        onTimeout(state.entity.mediaStoreId)
    }

    val content = remember(state.entity, state.timerChoicesMillis, state.defaultTimerMillis, state.selectedPresetName, state.queuePosition, state.queueTotal, state.timeoutBehaviour, activeStyle) {
        OverlayPopupContent.fromEntity(
            entity = state.entity,
            timerChoicesMillis = state.timerChoicesMillis,
            defaultTimerMillis = state.defaultTimerMillis,
            selectedPresetName = state.selectedPresetName,
            layoutStyle = activeStyle,
            queuePosition = state.queuePosition,
            queueTotal = state.queueTotal,
            isPreviewDemo = false,
            timeoutBehaviour = state.timeoutBehaviour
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

    val renderPopupBody: @Composable () -> Unit = {
        if (activeStyle == OverlayLayoutStyle.QUICK_RING) {
            // Standalone floating circle only — NO Surface card, header, buttons, or countdown bar.
            LaunchedEffect(state.entity.mediaStoreId) {
                isVisible = true
            }
            val enterMs = if (reducedMotion) 0 else 210
            val exitMs = if (reducedMotion) 0 else 120
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedVisibility(
                    visible = isVisible && !ringDismissedAfterConfirm,
                    enter = fadeIn(tween(enterMs, easing = FastOutSlowInEasing)) +
                        scaleIn(initialScale = 0.84f, animationSpec = tween(enterMs, easing = FastOutSlowInEasing)),
                    exit = fadeOut(tween(exitMs, easing = FastOutSlowInEasing)) +
                        scaleOut(targetScale = 0.88f, animationSpec = tween(exitMs, easing = FastOutSlowInEasing)),
                    modifier = Modifier.testTag("foreground_decision_popup")
                ) {
                    QuickRingOverlayContent(
                        itemKey = state.entity.mediaStoreId,
                        quickRingState = quickRingState,
                        countdownProgress = if (quickRingState.isManualMode) null else progress,
                        onQuickRingCycle = {
                            if (!ringDismissedAfterConfirm &&
                                !quickRingState.isSaved &&
                                quickRingState.mediaStoreId == state.entity.mediaStoreId
                            ) {
                                quickRingState = quickRingState.cycleNext()
                            }
                        },
                        onQuickRingConfirm = {
                            if (!ringDismissedAfterConfirm &&
                                quickRingState.mediaStoreId == state.entity.mediaStoreId
                            ) {
                                val (nextState, holdAction) = quickRingState.tryExecuteHoldAction()
                                    ?: return@QuickRingOverlayContent
                                quickRingState = nextState
                                ringDismissedAfterConfirm = true
                                when (holdAction) {
                                    is QuickRingHoldAction.ScheduleDuration ->
                                        onSelectTimer(state.entity.mediaStoreId, holdAction.preset.durationMillis)
                                    QuickRingHoldAction.KeepPermanently ->
                                        onKeep(state.entity.mediaStoreId)
                                }
                            }
                        }
                    )
                }
            }
        } else {
            val isBottomDock = activeStyle == OverlayLayoutStyle.BOTTOM_DOCK
            val maxCardWidth = if (activeStyle == OverlayLayoutStyle.SPLIT_VIEW) 396.dp else 360.dp
            val cardColor = themeConfig?.let { Color(it.cardSurface) }
                ?: MaterialTheme.colorScheme.surfaceContainerHigh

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
                    color = cardColor,
                    tonalElevation = if (themeConfig?.effectiveIsDark == false) 3.dp else 8.dp,
                    shadowElevation = 10.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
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
                        OverlayLayoutStyle.QUICK_RING -> Unit // Handled standalone above
                    }
                }
            }
        }
    }

    if (themeConfig != null) {
        val explicitScheme = remember(themeConfig) { themeConfig.toComposeColorScheme() }
        val explicitSemantic = remember(explicitScheme) { semanticColorsFrom(explicitScheme) }
        CompositionLocalProvider(LocalShotBinColors provides explicitSemantic) {
            MaterialTheme(
                colorScheme = explicitScheme,
                typography = ShotBinTypography,
                shapes = ShotBinShapes,
                content = renderPopupBody
            )
        }
    } else {
        renderPopupBody()
    }
}
