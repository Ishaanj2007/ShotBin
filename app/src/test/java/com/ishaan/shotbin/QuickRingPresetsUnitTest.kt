package com.ishaan.shotbin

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
    fun `cycleNext enters manual mode and cycles 1h - 6h - 12h - 24h - SAVE - 1h`() {
        val initial = QuickRingSelectionState.initial(mediaStoreId = 100L)
        assertEquals("24h", initial.displayLabel)
        assertFalse(initial.isManualMode)
        assertFalse(initial.isSaveSelected)
        assertFalse(initial.isSaved)

        // First tap enters manual mode and moves 24h -> SAVE (retaining 24h as selectedPreset)
        val step1 = initial.cycleNext()
        assertTrue(step1.isManualMode)
        assertTrue(step1.isSaveSelected)
        assertEquals("SAVE", step1.displayLabel)
        assertEquals("24h", step1.selectedPreset.id)
        assertFalse(step1.isSaved)

        // Tapping SAVE does NOT save; wraps back to 1h
        val step2 = step1.cycleNext()
        assertTrue(step2.isManualMode)
        assertFalse(step2.isSaveSelected)
        assertEquals("1h", step2.displayLabel)
        assertFalse(step2.isSaved)

        val step3 = step2.cycleNext()
        assertEquals("6h", step3.displayLabel)

        val step4 = step3.cycleNext()
        assertEquals("12h", step4.displayLabel)

        val step5 = step4.cycleNext()
        assertEquals("24h", step5.displayLabel)

        val step6 = step5.cycleNext()
        assertTrue(step6.isSaveSelected)
        assertEquals("SAVE", step6.displayLabel)
        assertEquals("24h", step6.selectedPreset.id)
    }

    @Test
    fun `tryExecuteSave succeeds only when SAVE is selected and prevents duplicate saves`() {
        val initial = QuickRingSelectionState.initial(mediaStoreId = 10L)
        // Holding on duration preset (24h) must NOT save
        assertNull(initial.tryExecuteSave())

        val on1h = initial.cycleNext().cycleNext() // 24h -> SAVE -> 1h
        assertEquals("1h", on1h.selectedPreset.id)
        assertNull(on1h.tryExecuteSave())

        // Reach SAVE (with 24h retained as selectedPreset)
        val onSave = initial.cycleNext()
        assertTrue(onSave.isSaveSelected)
        val saved = onSave.tryExecuteSave()
        assertNotNull(saved)
        assertTrue(saved!!.isSaved)
        assertEquals("24h", saved.selectedPreset.id)

        // Second save attempt is rejected (no duplicate Keep/expiry jobs)
        assertNull(saved.tryExecuteSave())

        // Further taps after saving do not mutate state
        assertEquals(saved, saved.cycleNext())
    }

    @Test
    fun `resetForScreenshot clears manual mode, SAVE selection, and saved state for new screenshot`() {
        val savedA = QuickRingSelectionState.initial(1L).cycleNext().tryExecuteSave()!!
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
}
