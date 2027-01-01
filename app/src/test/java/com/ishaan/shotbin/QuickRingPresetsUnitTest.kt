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

    @Test
    fun `QuickRingPresets exposes exactly four unique fixed presets with 24h default`() {
        val presets = QuickRingPresets.presets
        assertEquals(4, presets.size)
        assertEquals(4, presets.map { it.id }.toSet().size)
        assertEquals(4, presets.map { it.durationMillis }.toSet().size)
        assertEquals(
            listOf(
                TimerPresets.ONE_HOUR_MILLIS,
                TimerPresets.SIX_HOURS_MILLIS,
                TimerPresets.TWELVE_HOURS_MILLIS,
                TimerPresets.TWENTY_FOUR_HOURS_MILLIS
            ),
            presets.map { it.durationMillis }
        )
        assertEquals(listOf("1h", "6h", "12h", "24h"), presets.map { it.displayLabel })
        assertTrue(presets.none { it.id.equals("custom", ignoreCase = true) })
        assertEquals(TimerPresets.TWENTY_FOUR_HOURS_MILLIS, QuickRingPresets.defaultPreset.durationMillis)
        assertEquals("24h", QuickRingPresets.defaultPreset.id)
    }

    @Test
    fun `cycleNext starts at 24h, goes to 1h on first tap, and places SAVE at the end`() {
        val initial = QuickRingSelectionState.initial(mediaStoreId = 100L)
        assertEquals("24h", initial.displayLabel)
        assertFalse(initial.isManualMode)
        assertFalse(initial.isSaveSelected)
        assertFalse(initial.isSaved)

        // First tap cancels auto-Keep and advances 24h -> 1h (NOT SAVE)
        val step1 = initial.cycleNext()
        assertTrue(step1.isManualMode)
        assertFalse(step1.isSaveSelected)
        assertEquals("1h", step1.displayLabel)

        val step2 = step1.cycleNext()
        assertEquals("6h", step2.displayLabel)
        assertFalse(step2.isSaveSelected)

        val step3 = step2.cycleNext()
        assertEquals("12h", step3.displayLabel)
        assertFalse(step3.isSaveSelected)

        val step4 = step3.cycleNext()
        assertTrue(step4.isManualMode)
        assertTrue(step4.isSaveSelected)
        assertEquals("SAVE", step4.displayLabel)
        assertFalse(step4.isSaved)

        // Tapping SAVE wraps back to 24h without saving
        val step5 = step4.cycleNext()
        assertTrue(step5.isManualMode)
        assertFalse(step5.isSaveSelected)
        assertEquals("24h", step5.displayLabel)
        assertFalse(step5.isSaved)
    }

    @Test
    fun `tryExecuteHoldAction schedules duration on all four presets and Keeps permanently on SAVE`() {
        // Hold directly on default 24h
        val hold24 = QuickRingSelectionState.initial(10L).tryExecuteHoldAction()
        assertNotNull(hold24)
        assertTrue(hold24!!.first.isSaved)
        assertEquals(
            QuickRingHoldAction.ScheduleDuration(QuickRingPresets.findById("24h")!!),
            hold24.second
        )
        // Duplicate hold is rejected
        assertNull(hold24.first.tryExecuteHoldAction())

        // Hold on 1h
        val hold1 = QuickRingSelectionState.initial(11L).cycleNext().tryExecuteHoldAction()
        assertNotNull(hold1)
        assertEquals(
            QuickRingHoldAction.ScheduleDuration(QuickRingPresets.findById("1h")!!),
            hold1!!.second
        )

        // Hold on SAVE -> KeepPermanently (no expiry timer)
        val onSave = QuickRingSelectionState.initial(12L)
            .cycleNext() // 1h
            .cycleNext() // 6h
            .cycleNext() // 12h
            .cycleNext() // SAVE
        assertTrue(onSave.isSaveSelected)
        val holdSave = onSave.tryExecuteHoldAction()
        assertNotNull(holdSave)
        assertTrue(holdSave!!.first.isSaved)
        assertEquals(QuickRingHoldAction.KeepPermanently, holdSave.second)
        // Duplicate hold is rejected
        assertNull(holdSave.first.tryExecuteHoldAction())
    }

    @Test
    fun `resetForScreenshot clears manual mode, SAVE selection, and saved state for new screenshot`() {
        val savedA = QuickRingSelectionState.initial(1L)
            .cycleNext() // 1h
            .cycleNext() // 6h
            .cycleNext() // 12h
            .cycleNext() // SAVE
            .tryExecuteHoldAction()!!
            .first
        assertTrue(savedA.isManualMode)
        assertTrue(savedA.isSaveSelected)
        assertTrue(savedA.isSaved)

        // Same screenshot preserves state
        assertEquals(savedA, savedA.resetForScreenshot(1L))

        // New screenshot resets strictly to 24h, auto-Keep mode, not SAVE, not saved
        val freshB = savedA.resetForScreenshot(2L)
        assertEquals(2L, freshB.mediaStoreId)
        assertEquals("24h", freshB.selectedPreset.id)
        assertFalse(freshB.isManualMode)
        assertFalse(freshB.isSaveSelected)
        assertFalse(freshB.isHolding)
        assertFalse(freshB.isSaved)
        assertNull(freshB.confirmedPreset)
    }

    @Test
    fun `cycleSteps and cycleSummary stay consistent with actual QuickRingSelectionState cycle`() {
        val steps = QuickRingPresets.cycleSteps()
        assertEquals(5, steps.size)
        assertEquals(listOf(1, 2, 3, 4, 5), steps.map { it.order })
        assertEquals(listOf("24h", "1h", "6h", "12h", "SAVE"), steps.map { it.label })

        // First step is default 24h; last step is SAVE action
        assertTrue(steps.first().isDefault)
        assertEquals(1, steps.count { it.isDefault })
        assertTrue(steps.last().isSaveAction)
        assertEquals(1, steps.count { it.isSaveAction })
        assertEquals("Keep permanently", steps.last().holdActionLabel)
        assertTrue(steps.dropLast(1).all { it.holdActionLabel == "Schedule expiry" })

        // Summary matches walking QuickRingSelectionState.cycleNext() end to end
        var state = QuickRingSelectionState.initial(99L)
        val walked = mutableListOf(state.displayLabel)
        repeat(steps.size) {
            state = state.cycleNext()
            walked.add(state.displayLabel)
        }
        assertEquals(walked.joinToString(" → "), QuickRingPresets.cycleSummary())
    }
}
