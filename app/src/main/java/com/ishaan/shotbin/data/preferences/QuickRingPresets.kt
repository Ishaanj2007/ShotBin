package com.ishaan.shotbin.data.preferences

import androidx.compose.runtime.Immutable

/**
 * Expiry preset displayed inside ShotBin's circular [com.ishaan.shotbin.ui.components.overlay.QuickRing] control.
 * Derived dynamically from the user's active [TimerPresets.TimerCombinationPreset].
 */
@Immutable
data class QuickRingPreset(
    val id: String,
    val durationMillis: Long,
    val displayLabel: String,
    val isAvailable: Boolean = true
)

/**
 * Action produced when the user holds Quick Ring for ~1 second on any option.
 */
sealed interface QuickRingHoldAction {
    /** Hold on a duration option: schedule that exact expiry immediately. */
    data class ScheduleDuration(val preset: QuickRingPreset) : QuickRingHoldAction

    /** Hold on `SAVE`: permanently Keep the screenshot in Saved with no expiry timer. */
    data object KeepPermanently : QuickRingHoldAction
}

/**
 * Per-screenshot selection & interaction state bound strictly to a single [mediaStoreId]
 * and the currently active timer preset combination ([availablePresets]).
 *
 * Cycle order for active 3-duration combination `[d1, d2, d3]`:
 * `d1 → d2 → d3 → SAVE → d1`
 *
 * Rules:
 * - Initial selection uses the configured default duration if it belongs to [availablePresets],
 *   otherwise falls back to the first duration in [availablePresets].
 * - First tap sets [isManualMode] = `true` (stops the 5s auto-Keep countdown) and advances.
 * - Holding (~1s) works on every option:
 *   - Holding a duration schedules that exact duration immediately.
 *   - Holding `SAVE` permanently Keeps the screenshot in Saved (no expiry timer).
 * - Tapping `SAVE` does NOT save; it wraps back to the first duration in [availablePresets].
 */
@Immutable
data class QuickRingSelectionState(
    val mediaStoreId: Long,
    val availablePresets: List<QuickRingPreset> = QuickRingPresets.fromDurations(
        TimerPresets.defaultCombination.durations
    ),
    val selectedPreset: QuickRingPreset = availablePresets.first(),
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
     * `d1 → d2 → d3 → SAVE → d1`.
     */
    fun cycleNext(): QuickRingSelectionState {
        if (isSaved) return this
        if (availablePresets.isEmpty()) return copy(isManualMode = true)
        return if (isSaveSelected) {
            // Tapping SAVE does NOT save; wraps back to the first duration in the active combination.
            copy(
                selectedPreset = availablePresets.first(),
                isManualMode = true,
                isSaveSelected = false
            )
        } else {
            val idx = availablePresets.indexOfFirst { it.id == selectedPreset.id }
            if (idx == availablePresets.lastIndex) {
                copy(
                    isManualMode = true,
                    isSaveSelected = true
                )
            } else {
                val nextIndex = if (idx < 0) 0 else idx + 1
                copy(
                    selectedPreset = availablePresets[nextIndex],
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
     * Executes the hold action for whichever option is currently selected (any duration
     * in the active combination or `SAVE`). Returns `null` if already decided/saved.
     */
    fun tryExecuteHoldAction(): Pair<QuickRingSelectionState, QuickRingHoldAction>? {
        if (isSaved) return null
        val action = if (isSaveSelected) {
            QuickRingHoldAction.KeepPermanently
        } else {
            QuickRingHoldAction.ScheduleDuration(selectedPreset)
        }
        val nextState = copy(
            confirmedPreset = if (isSaveSelected) null else selectedPreset,
            isHolding = false,
            isSaved = true
        )
        return nextState to action
    }

    fun resetForScreenshot(
        newMediaStoreId: Long,
        timerChoicesMillis: List<Long> = availablePresets.map { it.durationMillis },
        defaultTimerMillis: Long? = null
    ): QuickRingSelectionState =
        if (newMediaStoreId == mediaStoreId &&
            availablePresets.map { it.durationMillis } == QuickRingPresets.fromDurations(timerChoicesMillis).map { it.durationMillis }
        ) {
            this
        } else {
            initial(
                mediaStoreId = newMediaStoreId,
                timerChoicesMillis = timerChoicesMillis,
                defaultTimerMillis = defaultTimerMillis
            )
        }

    companion object {
        fun initial(
            mediaStoreId: Long,
            timerChoicesMillis: List<Long> = TimerPresets.defaultCombination.durations,
            defaultTimerMillis: Long? = null
        ): QuickRingSelectionState {
            val presets = QuickRingPresets.fromDurations(timerChoicesMillis)
            val initialPreset = defaultTimerMillis
                ?.let { target -> presets.firstOrNull { it.durationMillis == target } }
                ?: presets.first()
            return QuickRingSelectionState(
                mediaStoreId = mediaStoreId,
                availablePresets = presets,
                selectedPreset = initialPreset,
                confirmedPreset = null,
                isManualMode = false,
                isSaveSelected = false,
                isHolding = false,
                isSaved = false
            )
        }
    }
}

/**
 * Helper object converting the active [TimerPresets.TimerCombinationPreset] durations into
 * Quick Ring options. Holds NO separate hardcoded duration list.
 */
object QuickRingPresets {
    const val SAVE_LABEL = "SAVE"
    const val HOLD_CONFIRM_DURATION_MILLIS: Long = 1_000L

    /**
     * Converts the active combination's durations into [QuickRingPreset] options, preserving
     * order and falling back to [TimerPresets.defaultCombination] only when empty/invalid.
     */
    fun fromDurations(durationsMillis: List<Long>): List<QuickRingPreset> {
        val valid = durationsMillis
            .filter { it >= TimerPresets.MIN_DURATION_MILLIS }
            .distinct()
            .take(3)
            .ifEmpty { TimerPresets.defaultCombination.durations }
        return valid.map { ms ->
            val label = TimerPresets.formatDuration(ms)
            QuickRingPreset(
                id = label,
                durationMillis = ms,
                displayLabel = label
            )
        }
    }

    fun indexOf(
        preset: QuickRingPreset,
        presets: List<QuickRingPreset> = fromDurations(TimerPresets.defaultCombination.durations)
    ): Int = presets.indexOfFirst { it.id == preset.id }.takeIf { it >= 0 } ?: 0
}
