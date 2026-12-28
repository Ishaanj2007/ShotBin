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
    fun `nextPreset cycles through all four and wraps from 24h back to 1h`() {
        val p24 = QuickRingPresets.defaultPreset
        val p1 = QuickRingPresets.nextPreset(p24)
        val p6 = QuickRingPresets.nextPreset(p1)
        val p12 = QuickRingPresets.nextPreset(p6)
        val wrapped = QuickRingPresets.nextPreset(p12)

        assertEquals("1h", p1.id)
        assertEquals("6h", p6.id)
        assertEquals("12h", p12.id)
        assertEquals("24h", wrapped.id)
    }

    @Test
    fun `selection state distinguishes preview cycling from hold confirmation`() {
        val initial = QuickRingSelectionState.initial(mediaStoreId = 100L)
        assertEquals("24h", initial.selectedPreset.id)
        assertNull(initial.confirmedPreset)
        assertFalse(initial.isCurrentSelectionConfirmed)

        val cycled = initial.cycleNext().cycleNext() // 24h -> 1h -> 6h
        assertEquals("6h", cycled.selectedPreset.id)
        assertNull(cycled.confirmedPreset)
        assertFalse(cycled.isCurrentSelectionConfirmed)

        val confirmed = cycled.confirmCurrent()
        assertNotNull(confirmed.confirmedPreset)
        assertEquals("6h", confirmed.confirmedPreset?.id)
        assertTrue(confirmed.isCurrentSelectionConfirmed)

        // Cycling after confirmation un-matches current confirmation until held again
        val cycledAgain = confirmed.cycleNext()
        assertEquals("12h", cycledAgain.selectedPreset.id)
        assertEquals("6h", cycledAgain.confirmedPreset?.id)
        assertFalse(cycledAgain.isCurrentSelectionConfirmed)
    }

    @Test
    fun `resetForScreenshot resets to 24h and clears confirmation when active id changes`() {
        val shotA = QuickRingSelectionState.initial(1L).cycleNext().confirmCurrent()
        assertEquals("1h", shotA.selectedPreset.id)
        assertEquals("1h", shotA.confirmedPreset?.id)

        // Same screenshot preserves state
        val sameShot = shotA.resetForScreenshot(1L)
        assertEquals("1h", sameShot.selectedPreset.id)
        assertEquals("1h", sameShot.confirmedPreset?.id)

        // New screenshot resets strictly to 24h and clears confirmation
        val shotB = shotA.resetForScreenshot(2L)
        assertEquals(2L, shotB.mediaStoreId)
        assertEquals("24h", shotB.selectedPreset.id)
        assertNull(shotB.confirmedPreset)
        assertFalse(shotB.isCurrentSelectionConfirmed)
    }
}
