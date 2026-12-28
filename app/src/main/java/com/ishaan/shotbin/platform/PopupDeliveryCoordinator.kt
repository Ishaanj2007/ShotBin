package com.ishaan.shotbin.platform

import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.OverlayLayoutStyle
import com.ishaan.shotbin.data.preferences.PopupTimeoutBehaviour
import com.ishaan.shotbin.ui.theme.OverlayThemeConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

data class ForegroundPopupState(
    val entity: ScreenshotEntity,
    val queuePosition: Int,
    val queueTotal: Int,
    val defaultTimerMillis: Long,
    val timerChoicesMillis: List<Long> = com.ishaan.shotbin.data.preferences.TimerPresets.defaultCombination.durations,
    val selectedPresetName: String? = null,
    val layoutStyle: OverlayLayoutStyle = OverlayLayoutStyle.DEFAULT,
    val themeConfig: OverlayThemeConfig? = null,
    val timeoutBehaviour: PopupTimeoutBehaviour = PopupTimeoutBehaviour.DEFAULT,
    val correlationId: String?
)

/**
 * Coordinates lifecycle-aware popup presentation host selection:
 * - Priority 1: Foreground Activity Compose host when ShotBin is RESUMED.
 * - Priority 2: Background WindowManager overlay (`TYPE_APPLICATION_OVERLAY`) when permitted.
 * - Priority 3: Notification fallback / in-app Pending recovery.
 */
class PopupDeliveryCoordinator(
    private val diagnostics: DetectionDiagnostics
) {
    private val foregroundResumed = AtomicBoolean(false)
    private val _foregroundPopupState = MutableStateFlow<ForegroundPopupState?>(null)
    val foregroundPopupState: StateFlow<ForegroundPopupState?> = _foregroundPopupState.asStateFlow()

    @Volatile
    var onHostClearedWithoutDecision: ((Long) -> Unit)? = null

    fun setForegroundResumed(resumed: Boolean) {
        foregroundResumed.set(resumed)
        val cleared = _foregroundPopupState.value
        if (!resumed && cleared != null) {
            // Technical lifecycle pause/destruction: clear UI host without marking Kept,
            // and notify DecisionQueueCoordinator so the item re-queues for overlay/notification.
            _foregroundPopupState.value = null
            onHostClearedWithoutDecision?.invoke(cleared.entity.mediaStoreId)
        }
    }

    fun isForegroundResumed(): Boolean = foregroundResumed.get()

    fun isForegroundShowing(): Boolean = _foregroundPopupState.value != null

    fun showInForeground(
        entity: ScreenshotEntity,
        queueTotal: Int,
        defaultTimerMillis: Long,
        correlationId: String?,
        timerChoicesMillis: List<Long> = com.ishaan.shotbin.data.preferences.TimerPresets.defaultCombination.durations,
        selectedPresetName: String? = null,
        layoutStyle: OverlayLayoutStyle = OverlayLayoutStyle.DEFAULT,
        themeConfig: OverlayThemeConfig? = null,
        timeoutBehaviour: PopupTimeoutBehaviour = PopupTimeoutBehaviour.DEFAULT
    ): Boolean {
        if (!foregroundResumed.get()) return false
        val current = _foregroundPopupState.value
        if (current != null && current.entity.mediaStoreId != entity.mediaStoreId) {
            return false
        }
        _foregroundPopupState.value = ForegroundPopupState(
            entity = entity,
            queuePosition = 1,
            queueTotal = queueTotal,
            defaultTimerMillis = defaultTimerMillis,
            timerChoicesMillis = timerChoicesMillis,
            selectedPresetName = selectedPresetName,
            layoutStyle = layoutStyle,
            themeConfig = themeConfig,
            timeoutBehaviour = timeoutBehaviour,
            correlationId = correlationId
        )
        diagnostics.record(
            type = DetectionEventType.POPUP_ATTACHMENT_SUCCEEDED,
            detail = "Foreground Activity host selected for id=${entity.mediaStoreId} (queue=$queueTotal)",
            correlationId = correlationId
        )
        return true
    }

    /**
     * Updates the resolved [OverlayThemeConfig] on an active foreground popup in place
     * without changing its screenshot identity, queue position, or countdown timer.
     */
    fun updateThemeConfig(config: OverlayThemeConfig) {
        val current = _foregroundPopupState.value ?: return
        if (current.themeConfig == config) return
        _foregroundPopupState.value = current.copy(themeConfig = config)
    }

    fun dismissForegroundIfShowing(mediaStoreId: Long? = null) {
        val current = _foregroundPopupState.value ?: return
        if (mediaStoreId == null || current.entity.mediaStoreId == mediaStoreId) {
            _foregroundPopupState.value = null
        }
    }
}
