package com.ishaan.shotbin.platform

import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.OverlayLayoutStyle
import com.ishaan.shotbin.data.preferences.TimerPresets

/**
 * Shared stateless presentation contract consumed by all four overlay layout styles
 * across both foreground Compose and background WindowManager popup hosts.
 *
 * Contains no database, filesystem, or timer scheduling logic.
 */
data class OverlayPopupContent(
    val mediaStoreId: Long,
    val displayName: String,
    val contentUri: String,
    val queuePosition: Int,
    val queueTotal: Int,
    val timerChoicesMillis: List<Long>,
    val defaultTimerMillis: Long,
    val selectedPresetName: String?,
    val layoutStyle: OverlayLayoutStyle,
    val isPreviewDemo: Boolean
) {
    /**
     * Always yields exactly the active 3 preset durations (falling back to the built-in
     * default combination only if empty).
     */
    fun resolvedTimerChoices(): List<Long> =
        timerChoicesMillis.take(3).ifEmpty { TimerPresets.defaultCombination.durations }

    val headingLabel: String
        get() = if (isPreviewDemo) "Popup preview" else "Screenshot captured"

    val hasMultipleQueued: Boolean
        get() = queueTotal > 1

    companion object {
        fun fromEntity(
            entity: ScreenshotEntity,
            timerChoicesMillis: List<Long>,
            defaultTimerMillis: Long,
            selectedPresetName: String? = null,
            layoutStyle: OverlayLayoutStyle = OverlayLayoutStyle.DEFAULT,
            queuePosition: Int = 1,
            queueTotal: Int = 1,
            isPreviewDemo: Boolean = false
        ): OverlayPopupContent = OverlayPopupContent(
            mediaStoreId = entity.mediaStoreId,
            displayName = entity.displayName,
            contentUri = entity.contentUri,
            queuePosition = queuePosition.coerceAtLeast(1),
            queueTotal = queueTotal.coerceAtLeast(1),
            timerChoicesMillis = timerChoicesMillis.take(3).ifEmpty { TimerPresets.defaultCombination.durations },
            defaultTimerMillis = defaultTimerMillis,
            selectedPresetName = selectedPresetName,
            layoutStyle = layoutStyle,
            isPreviewDemo = isPreviewDemo
        )
    }
}
