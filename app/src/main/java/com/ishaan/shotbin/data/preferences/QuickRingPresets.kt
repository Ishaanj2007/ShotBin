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
 * Per-screenshot selection & interaction state bound strictly to a single [mediaStoreId].
 *
 * Cycle order: `1h → 6h → 12h → 24h → SAVE → 1h`
 *
 * Rules:
 * - New screenshots start at `24h` with [isManualMode] = `false` and the 5s auto-Keep active.
 * - First tap sets [isManualMode] = `true` (stops auto-Keep immediately) and advances selection.
 * - When [isSaveSelected] = `true`, [selectedPreset] retains the last duration selected before
 *   entering `SAVE`.
 * - Holding on `SAVE` marks [isSaved] = `true` and executes Keep/schedule with [selectedPreset].
 * - Holding on a duration preset never saves the screenshot.
 */
@Immutable
data class QuickRingSelectionState(
    val mediaStoreId: Long,
    val selectedPreset: QuickRingPreset = QuickRingPresets.defaultPreset,
    val confirmedPreset: QuickRingPreset? = null,
    val isManualMode: Boolean = false,
    val isSaveSelected: Boolean = false,
    val isHolding: Boolean = false,
    val isSaved: Boolean = false
) {
    val isCurrentSelectionConfirmed: Boolean
        get() = confirmedPreset?.id == selectedPreset.id

    val displayLabel: String
        get() = if (isSaveSelected) QuickRingPresets.SAVE_LABEL else selectedPreset.displayLabel

    /**
     * Enters manual mode (cancelling auto-Keep) and advances one step through:
     * `1h → 6h → 12h → 24h → SAVE → 1h`.
     */
    fun cycleNext(): QuickRingSelectionState {
        if (isSaved) return this
        val presets = QuickRingPresets.availablePresets()
        if (presets.isEmpty()) return copy(isManualMode = true)
        return if (isSaveSelected) {
            // Tapping SAVE does NOT save; wraps back to the first duration preset.
            copy(
                selectedPreset = presets.first(),
                isManualMode = true,
                isSaveSelected = false
            )
        } else {
            val idx = presets.indexOfFirst { it.id == selectedPreset.id }
            if (idx == presets.lastIndex) {
                // Reached end of durations (24h) -> enter SAVE while retaining selectedPreset.
                copy(
                    isManualMode = true,
                    isSaveSelected = true
                )
            } else {
                val nextIndex = if (idx < 0) 0 else idx + 1
                copy(
                    selectedPreset = presets[nextIndex],
                    isManualMode = true,
                    isSaveSelected = false
                )
            }
        }
    }

    fun confirmCurrent(): QuickRingSelectionState = copy(
        confirmedPreset = selectedPreset
    )

    fun withHolding(holding: Boolean): QuickRingSelectionState =
        if (isHolding == holding || isSaved) this else copy(isHolding = holding)

    /**
     * Transitions to saved state **only** when `SAVE` is explicitly selected and not yet saved.
     * Returns `null` if saving is not permitted (e.g., holding on a duration or duplicate call).
     */
    fun tryExecuteSave(): QuickRingSelectionState? {
        if (!isSaveSelected || isSaved) return null
        return copy(
            confirmedPreset = selectedPreset,
            isHolding = false,
            isSaved = true
        )
    }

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
            confirmedPreset = null,
            isManualMode = false,
            isSaveSelected = false,
            isHolding = false,
            isSaved = false
        )
    }
}

/**
 * Single centralized source of truth for Quick Ring's four fixed expiry presets plus `SAVE`.
 */
object QuickRingPresets {
    const val DEFAULT_PRESET_ID = "24h"
    const val SAVE_LABEL = "SAVE"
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
     * Advances to the next available duration preset, wrapping around after the fourth choice.
     */
    fun nextPreset(current: QuickRingPreset): QuickRingPreset {
        val list = availablePresets()
        if (list.isEmpty()) return defaultPreset
        val currentIndex = list.indexOfFirst { it.id == current.id }
        val nextIndex = if (currentIndex == -1) 0 else (currentIndex + 1) % list.size
        return list[nextIndex]
    }
}
