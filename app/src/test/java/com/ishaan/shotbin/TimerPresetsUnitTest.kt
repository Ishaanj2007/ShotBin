package com.ishaan.shotbin

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import com.ishaan.shotbin.data.preferences.CustomTimerSaveOutcome
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.data.preferences.TimerPresets
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerPresetsUnitTest {

    @Test
    fun `builtInCombinations contains the four 3-duration presets with Preset 1 default`() {
        assertEquals(4, TimerPresets.builtInCombinations.size)

        val p1 = TimerPresets.builtInCombinations[0]
        assertEquals("preset_1", p1.id)
        assertEquals(
            listOf(TimerPresets.ONE_HOUR_MILLIS, TimerPresets.TWENTY_FOUR_HOURS_MILLIS, TimerPresets.SEVEN_DAYS_MILLIS),
            p1.durations
        )

        val p2 = TimerPresets.builtInCombinations[1]
        assertEquals("preset_2", p2.id)
        assertEquals(
            listOf(6L * TimerPresets.ONE_HOUR_MILLIS, 42L * TimerPresets.ONE_HOUR_MILLIS, 15L * TimerPresets.TWENTY_FOUR_HOURS_MILLIS),
            p2.durations
        )

        val p3 = TimerPresets.builtInCombinations[2]
        assertEquals("preset_3", p3.id)
        assertEquals(
            listOf(12L * TimerPresets.ONE_HOUR_MILLIS, 3L * TimerPresets.TWENTY_FOUR_HOURS_MILLIS, 30L * TimerPresets.TWENTY_FOUR_HOURS_MILLIS),
            p3.durations
        )

        val p4 = TimerPresets.builtInCombinations[3]
        assertEquals("preset_4", p4.id)
        assertEquals(
            listOf(15L * TimerPresets.MIN_DURATION_MILLIS, TimerPresets.ONE_HOUR_MILLIS, 6L * TimerPresets.ONE_HOUR_MILLIS),
            p4.durations
        )

        assertEquals("preset_1", TimerPresets.resolveActiveCombination(null, emptyList()).id)
    }

    @Test
    fun `validateCustomCombination enforces name, uniqueness, and 3 valid durations`() {
        assertTrue(
            TimerPresets.validateCustomCombination("  ", 60_000L, 120_000L, 180_000L, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomCombination("Preset 1", 60_000L, 120_000L, 180_000L, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomCombination("BadZero", 0L, 120_000L, 180_000L, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomCombination(
                "TooLong",
                60_000L,
                120_000L,
                TimerPresets.MAX_DURATION_MILLIS + 60_000L,
                emptyList()
            ) is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomCombination(
                "Sprint",
                15L * TimerPresets.MIN_DURATION_MILLIS,
                2L * TimerPresets.ONE_HOUR_MILLIS,
                12L * TimerPresets.ONE_HOUR_MILLIS,
                emptyList()
            ) is TimerPresets.CustomValidationResult.Valid
        )
    }

    @Test
    fun `custom 3-duration presets persist, switch, edit, delete safely, and preserve legacy default`() = runBlocking {
        val state = MutableStateFlow(
            preferencesOf(PreferencesRepository.Keys.DEFAULT_TIMER_MILLIS to TimerPresets.SEVEN_DAYS_MILLIS)
        )
        val dataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = state
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                val updated = transform(state.value)
                state.value = updated
                return updated
            }
        }
        val repo = PreferencesRepository(dataStore)
        val initial = repo.preferencesFlow.first()
        assertEquals(TimerPresets.SEVEN_DAYS_MILLIS, initial.defaultTimerMillis)
        assertEquals("preset_1", initial.selectedTimerPresetId)

        // Switching to Preset 2 propagates all 3 durations
        repo.selectTimerPreset(TimerPresets.builtInCombinations[1])
        val afterPreset2 = repo.preferencesFlow.first()
        assertEquals("preset_2", afterPreset2.selectedTimerPresetId)
        assertEquals(TimerPresets.builtInCombinations[1].durations, afterPreset2.activeTimerCombination.durations)

        // Built-in preset cannot be deleted
        repo.deleteCustomTimerPreset("preset_2")
        assertEquals("preset_2", repo.preferencesFlow.first().selectedTimerPresetId)

        // Create custom 3-duration preset
        val saved = repo.saveCustomTimerPreset(
            name = "Work Sprint",
            timer1Millis = 30L * TimerPresets.MIN_DURATION_MILLIS,
            timer2Millis = 4L * TimerPresets.ONE_HOUR_MILLIS,
            timer3Millis = 2L * TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
            selectAsDefault = true
        ) as CustomTimerSaveOutcome.Saved

        val afterCreate = repo.preferencesFlow.first()
        assertEquals(saved.preset.id, afterCreate.selectedTimerPresetId)
        assertEquals(
            listOf(
                30L * TimerPresets.MIN_DURATION_MILLIS,
                4L * TimerPresets.ONE_HOUR_MILLIS,
                2L * TimerPresets.TWENTY_FOUR_HOURS_MILLIS
            ),
            afterCreate.activeTimerCombination.durations
        )

        // Edit custom preset
        repo.saveCustomTimerPreset(
            editingId = saved.preset.id,
            name = "Deep Focus",
            timer1Millis = 15L * TimerPresets.MIN_DURATION_MILLIS,
            timer2Millis = 3L * TimerPresets.ONE_HOUR_MILLIS,
            timer3Millis = 5L * TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
            selectAsDefault = true
        )
        val afterEdit = repo.preferencesFlow.first()
        assertEquals("Deep Focus", afterEdit.activeTimerCombination.name)
        assertEquals(3L * TimerPresets.ONE_HOUR_MILLIS, afterEdit.activeTimerCombination.timer2Millis)

        // Deleting selected custom preset falls back to Preset 1
        repo.deleteCustomTimerPreset(saved.preset.id)
        val afterDelete = repo.preferencesFlow.first()
        assertTrue(afterDelete.customTimerPresets.isEmpty())
        assertEquals("preset_1", afterDelete.selectedTimerPresetId)
    }
}
