package com.ishaan.shotbin.data.preferences

import androidx.compose.runtime.Immutable

/**
 * Fixed expiry preset displayed inside ShotBin's circular [com.ishaan.shotbin.ui.components.overlay.QuickRing] control.
 * Custom durations are intentionally excluded from Quick Ring.
 */
@Immutable
data class QuickRingPreset(
    val id: String,
    val durationMillis: Long,
    val displayLabel: String,
    val isAvailable: Boolean = true
)

/**
 * Per-screenshot selection vs. confirmation state bound strictly to a single [mediaStoreId].
 * A tap updates [selectedPreset]; a completed ~1s hold sets [confirmedPreset].
 */
@Immutable
data class QuickRingSelectionState(
    val mediaStoreId: Long,
    val selectedPreset: QuickRingPreset = QuickRingPresets.defaultPreset,
    val confirmedPreset: QuickRingPreset? = null
) {
    val isCurrentSelectionConfirmed: Boolean
        get() = confirmedPreset?.id == selectedPreset.id

    fun cycleNext(): QuickRingSelectionState = copy(
        selectedPreset = QuickRingPresets.nextPreset(selectedPreset)
    )

    fun confirmCurrent(): QuickRingSelectionState = copy(
        confirmedPreset = selectedPreset
    )

    fun resetForScreenshot(newMediaStoreId: Long): QuickRingSelectionState =
        if (newMediaStoreId == mediaStoreId) {
            this
        } else {
            initial(newMediaStoreId)
        }

    companion object {
        fun initial(mediaStoreId: Long): QuickRingSelectionState = QuickRingSelectionState(
            mediaStoreId = mediaStoreId,
            selectedPreset = QuickRingPresets.defaultPreset,
            confirmedPreset = null
        )
    }
}

/**
 * Single centralized source of truth for Quick Ring's four fixed expiry presets.
 *
 * Uses existing constants from [TimerPresets]:
 * - Default Everyday combination: `1h`, `6h`, `24h`
 * - Existing supported intermediate constant: `12h` ([TimerPresets.TWELVE_HOURS_MILLIS])
 * - Default selection for every new screenshot: `24h`
 */
object QuickRingPresets {
    const val DEFAULT_PRESET_ID = "24h"
    const val HOLD_CONFIRM_DURATION_MILLIS: Long = 1_000L

    val presets: List<QuickRingPreset> = listOf(
        QuickRingPreset(
            id = "1h",
            durationMillis = TimerPresets.ONE_HOUR_MILLIS,
            displayLabel = TimerPresets.formatDuration(TimerPresets.ONE_HOUR_MILLIS)
        ),
        QuickRingPreset(
            id = "6h",
            durationMillis = TimerPresets.SIX_HOURS_MILLIS,
            displayLabel = TimerPresets.formatDuration(TimerPresets.SIX_HOURS_MILLIS)
        ),
        QuickRingPreset(
            id = "12h",
            durationMillis = TimerPresets.TWELVE_HOURS_MILLIS,
            displayLabel = TimerPresets.formatDuration(TimerPresets.TWELVE_HOURS_MILLIS)
        ),
        QuickRingPreset(
            id = "24h",
            durationMillis = TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
            displayLabel = TimerPresets.formatDuration(TimerPresets.TWENTY_FOUR_HOURS_MILLIS)
        )
    )

    val defaultPreset: QuickRingPreset =
        presets.first { it.id == DEFAULT_PRESET_ID }

    fun availablePresets(): List<QuickRingPreset> =
        presets.filter { it.isAvailable }

    fun findById(id: String?): QuickRingPreset? =
        if (id.isNullOrBlank()) null else presets.firstOrNull { it.id == id }

    fun indexOf(preset: QuickRingPreset): Int =
        availablePresets().indexOfFirst { it.id == preset.id }.takeIf { it >= 0 } ?: presets.indexOf(defaultPreset)

    /**
     * Advances to the next available preset, wrapping around after the fourth choice.
     */
    fun nextPreset(current: QuickRingPreset): QuickRingPreset {
        val list = availablePresets()
        if (list.isEmpty()) return defaultPreset
        val currentIndex = list.indexOfFirst { it.id == current.id }
        val nextIndex = if (currentIndex == -1) 0 else (currentIndex + 1) % list.size
        return list[nextIndex]
    }
}
