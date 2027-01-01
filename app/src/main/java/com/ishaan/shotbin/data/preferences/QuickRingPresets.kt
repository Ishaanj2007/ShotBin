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
 * Read-only step descriptor derived directly from [QuickRingPresets] so Settings and UI
 * documentation never hardcode duplicate cycle sequences or hold-action descriptions.
 */
@Immutable
data class QuickRingCycleStep(
    val order: Int,
    val label: String,
    val holdActionLabel: String,
    val isSaveAction: Boolean = false,
    val isDefault: Boolean = false
)

/**
 * Action produced when the user holds Quick Ring for ~1 second on any of the five options.
 */
sealed interface QuickRingHoldAction {
    /** Hold on `1h`, `6h`, `12h`, or `24h`: schedule that exact expiry immediately. */
    data class ScheduleDuration(val preset: QuickRingPreset) : QuickRingHoldAction

    /** Hold on `SAVE`: permanently Keep the screenshot in Saved with no expiry timer. */
    data object KeepPermanently : QuickRingHoldAction
}

/**
 * Per-screenshot selection & interaction state bound strictly to a single [mediaStoreId].
 *
 * Cycle order (starting at default `24h`):
 * `24h → 1h → 6h → 12h → SAVE → 24h`
 *
 * Rules:
 * - New screenshots start at `24h` with [isManualMode] = `false` and the 5s auto-Keep active.
 * - First tap sets [isManualMode] = `true` (stops auto-Keep immediately) and moves to `1h`.
 * - Holding (~1s) works on **all five options**:
 *   - Holding a duration (`1h`, `6h`, `12h`, `24h`) schedules that duration immediately.
 *   - Holding `SAVE` permanently Keeps the screenshot in Saved (no expiry timer).
 * - Tapping `SAVE` does NOT save; it wraps back to `24h`.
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
     * `24h → 1h → 6h → 12h → SAVE → 24h`.
     */
    fun cycleNext(): QuickRingSelectionState {
        if (isSaved) return this
        val cycleOrder = QuickRingPresets.durationCycleOrder()
        if (cycleOrder.isEmpty()) return copy(isManualMode = true)
        return if (isSaveSelected) {
            // Tapping SAVE does NOT save; wraps back to the starting default (24h).
            copy(
                selectedPreset = cycleOrder.first(),
                isManualMode = true,
                isSaveSelected = false
            )
        } else {
            val idx = cycleOrder.indexOfFirst { it.id == selectedPreset.id }
            if (idx == cycleOrder.lastIndex) {
                // Reached end of durations (12h) -> enter SAVE.
                copy(
                    isManualMode = true,
                    isSaveSelected = true
                )
            } else {
                val nextIndex = if (idx < 0) 0 else idx + 1
                copy(
                    selectedPreset = cycleOrder[nextIndex],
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
     * Executes the hold action for whichever option is currently selected (any of the 4 durations
     * or `SAVE`). Returns `null` if this screenshot has already been decided/saved.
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

    /**
     * Quick Ring tap order starting at `24h` so the first tap always goes to `1h` and `SAVE`
     * appears at the end after cycling through all four durations:
     * `24h → 1h → 6h → 12h (→ SAVE → 24h)`.
     */
    fun durationCycleOrder(): List<QuickRingPreset> {
        val available = availablePresets()
        if (available.isEmpty()) return emptyList()
        val defaultIdx = available.indexOfFirst { it.id == DEFAULT_PRESET_ID }.coerceAtLeast(0)
        return available.subList(defaultIdx, available.size) + available.subList(0, defaultIdx)
    }

    /**
     * Full user-facing tap sequence derived directly from [durationCycleOrder] plus [SAVE_LABEL].
     * Keeping this centralised avoids duplicated hardcoded preset lists across Settings and overlay UI.
     */
    fun cycleSteps(): List<QuickRingCycleStep> {
        val durationSteps = durationCycleOrder().mapIndexed { index, preset ->
            QuickRingCycleStep(
                order = index + 1,
                label = preset.displayLabel,
                holdActionLabel = "Schedule expiry",
                isSaveAction = false,
                isDefault = preset.id == DEFAULT_PRESET_ID
            )
        }
        val saveStep = QuickRingCycleStep(
            order = durationSteps.size + 1,
            label = SAVE_LABEL,
            holdActionLabel = "Keep permanently",
            isSaveAction = true,
            isDefault = false
        )
        return durationSteps + saveStep
    }

    /**
     * Concise single-line representation of the wrap-around tap sequence:
     * `24h → 1h → 6h → 12h → SAVE → 24h`.
     */
    fun cycleSummary(): String {
        val steps = cycleSteps()
        if (steps.isEmpty()) return ""
        val first = steps.first().label
        return (steps.map { it.label } + first).joinToString(" → ")
    }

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
