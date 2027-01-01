package com.ishaan.shotbin

import com.ishaan.shotbin.data.preferences.QuickRingHoldAction
import com.ishaan.shotbin.data.preferences.QuickRingPresets
import com.ishaan.shotbin.data.preferences.QuickRingSelectionState
import com.ishaan.shotbin.data.preferences.TimerPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickRingPresetsUnitTest {

    private fun cycleAllLabels(durations: List<Long>, defaultMillis: Long? = null): List<String> {
        var state = QuickRingSelectionState.initial(
            mediaStoreId = 100L,
            timerChoicesMillis = durations,
            defaultTimerMillis = defaultMillis
        )
        val seen = mutableListOf(state.displayLabel)
        // 3 durations + SAVE + wrap back to first duration
        repeat(4) {
            state = state.cycleNext()
            seen.add(state.displayLabel)
        }
        return seen
    }

    @Test
    fun `Quick Cleanup cycles 15m - 1h - 6h - SAVE - 15m`() {
        val combo = listOf(
            TimerPresets.FIFTEEN_MINUTES_MILLIS,
            TimerPresets.ONE_HOUR_MILLIS,
            TimerPresets.SIX_HOURS_MILLIS
        )
        assertEquals(listOf("15m", "1h", "6h", "SAVE", "15m"), cycleAllLabels(combo))
    }

    @Test
    fun `Everyday cycles 1h - 6h - 24h - SAVE - 1h`() {
        val combo = listOf(
            TimerPresets.ONE_HOUR_MILLIS,
            TimerPresets.SIX_HOURS_MILLIS,
            TimerPresets.TWENTY_FOUR_HOURS_MILLIS
        )
        assertEquals(listOf("1h", "6h", "24h", "SAVE", "1h"), cycleAllLabels(combo))
    }

    @Test
    fun `Extended cycles 6h - 24h - 3d - SAVE - 6h`() {
        val combo = listOf(
            TimerPresets.SIX_HOURS_MILLIS,
            TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
            3L * 24L * 60L * 60_000L
        )
        assertEquals(listOf("6h", "24h", "3d", "SAVE", "6h"), cycleAllLabels(combo))
    }

    @Test
    fun `Long-Term cycles 24h - 7d - 30d - SAVE - 24h`() {
        val combo = listOf(
            TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
            TimerPresets.SEVEN_DAYS_MILLIS,
            TimerPresets.THIRTY_DAYS_MILLIS
        )
        assertEquals(listOf("24h", "7d", "30d", "SAVE", "24h"), cycleAllLabels(combo))
    }

    @Test
    fun `Custom combination uses exact user-configured durations and falls back to first when default absent`() {
        val custom = listOf(
            20L * 60_000L,
            2L * 60L * 60_000L,
            12L * 60L * 60_000L
        )
        // Default 24h is not in custom combo -> initial selection falls back to first (20m)
        assertEquals(
            listOf("20m", "2h", "12h", "SAVE", "20m"),
            cycleAllLabels(custom, defaultMillis = TimerPresets.TWENTY_FOUR_HOURS_MILLIS)
        )
        // Default 2h IS in custom combo -> starts at 2h
        val startingAtDefault = QuickRingSelectionState.initial(
            mediaStoreId = 5L,
            timerChoicesMillis = custom,
            defaultTimerMillis = 2L * 60L * 60_000L
        )
        assertEquals("2h", startingAtDefault.displayLabel)
    }

    @Test
    fun `tryExecuteHoldAction schedules duration on active presets and Keeps permanently on SAVE`() {
        val quickCleanup = listOf(
            TimerPresets.FIFTEEN_MINUTES_MILLIS,
            TimerPresets.ONE_HOUR_MILLIS,
            TimerPresets.SIX_HOURS_MILLIS
        )
        val initial = QuickRingSelectionState.initial(10L, quickCleanup)
        val hold15m = initial.tryExecuteHoldAction()
        assertNotNull(hold15m)
        assertTrue(hold15m!!.first.isSaved)
        assertEquals(
            QuickRingHoldAction.ScheduleDuration(initial.availablePresets.first()),
            hold15m.second
        )
        // Duplicate hold rejected
        assertNull(hold15m.first.tryExecuteHoldAction())

        // Reach SAVE (15m -> 1h -> 6h -> SAVE)
        val onSave = initial.cycleNext().cycleNext().cycleNext()
        assertTrue(onSave.isSaveSelected)
        val holdSave = onSave.tryExecuteHoldAction()
        assertNotNull(holdSave)
        assertEquals(QuickRingHoldAction.KeepPermanently, holdSave!!.second)
        assertNull(holdSave.first.tryExecuteHoldAction())
    }

    @Test
    fun `resetForScreenshot updates options when active combination changes`() {
        val everyday = listOf(
            TimerPresets.ONE_HOUR_MILLIS,
            TimerPresets.SIX_HOURS_MILLIS,
            TimerPresets.TWENTY_FOUR_HOURS_MILLIS
        )
        val extended = listOf(
            TimerPresets.SIX_HOURS_MILLIS,
            TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
            3L * 24L * 60L * 60_000L
        )
        val stateA = QuickRingSelectionState.initial(1L, everyday).cycleNext() // 6h, manual mode
        assertTrue(stateA.isManualMode)
        assertEquals("6h", stateA.displayLabel)

        // Switching combination resets to the new combination without stale durations
        val switched = stateA.resetForScreenshot(1L, extended)
        assertEquals(listOf("6h", "24h", "3d"), switched.availablePresets.map { it.displayLabel })
        assertFalse(switched.isManualMode)
        assertFalse(switched.isSaved)
    }

    @Test
    fun `fromDurations falls back safely when empty`() {
        val fallback = QuickRingPresets.fromDurations(emptyList())
        assertEquals(TimerPresets.defaultCombination.durations, fallback.map { it.durationMillis })
    }
}
