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
    fun `builtInCombinations contains Quick Cleanup, Everyday, Extended, and Long-Term in ascending order`() {
        assertEquals(4, TimerPresets.builtInCombinations.size)

        val quick = TimerPresets.builtInCombinations[0]
        assertEquals("quick_cleanup", quick.id)
        assertEquals("Quick Cleanup", quick.name)
        assertEquals(
            listOf(TimerPresets.FIFTEEN_MINUTES_MILLIS, TimerPresets.ONE_HOUR_MILLIS, TimerPresets.SIX_HOURS_MILLIS),
            quick.durations
        )

        val everyday = TimerPresets.builtInCombinations[1]
        assertEquals("everyday", everyday.id)
        assertEquals("Everyday", everyday.name)
        assertEquals(
            listOf(TimerPresets.ONE_HOUR_MILLIS, TimerPresets.SIX_HOURS_MILLIS, TimerPresets.TWENTY_FOUR_HOURS_MILLIS),
            everyday.durations
        )

        val extended = TimerPresets.builtInCombinations[2]
        assertEquals("extended", extended.id)
        assertEquals("Extended", extended.name)
        assertEquals(
            listOf(TimerPresets.SIX_HOURS_MILLIS, TimerPresets.TWENTY_FOUR_HOURS_MILLIS, TimerPresets.THREE_DAYS_MILLIS),
            extended.durations
        )

        val longTerm = TimerPresets.builtInCombinations[3]
        assertEquals("long_term", longTerm.id)
        assertEquals("Long-Term", longTerm.name)
        assertEquals(
            listOf(TimerPresets.TWENTY_FOUR_HOURS_MILLIS, TimerPresets.SEVEN_DAYS_MILLIS, TimerPresets.THIRTY_DAYS_MILLIS),
            longTerm.durations
        )

        // Strict ascending order on every built-in preset
        TimerPresets.builtInCombinations.forEach { preset ->
            assertTrue(preset.timer1Millis < preset.timer2Millis && preset.timer2Millis < preset.timer3Millis)
        }

        // Everyday is default for new installs; legacy IDs migrate cleanly
        assertEquals("everyday", TimerPresets.resolveActiveCombination(null, emptyList()).id)
        assertEquals("everyday", TimerPresets.resolveActiveCombination("preset_1", emptyList()).id)
        assertEquals("extended", TimerPresets.resolveActiveCombination("preset_2", emptyList()).id)
    }

    @Test
    fun `formatDuration keeps 24h and 42h readable without collapsing to 1d`() {
        assertEquals("15m", TimerPresets.formatDuration(TimerPresets.FIFTEEN_MINUTES_MILLIS))
        assertEquals("1h", TimerPresets.formatDuration(TimerPresets.ONE_HOUR_MILLIS))
        assertEquals("6h", TimerPresets.formatDuration(TimerPresets.SIX_HOURS_MILLIS))
        assertEquals("24h", TimerPresets.formatDuration(TimerPresets.TWENTY_FOUR_HOURS_MILLIS))
        assertEquals("42h", TimerPresets.formatDuration(42L * TimerPresets.ONE_HOUR_MILLIS))
        assertEquals("3d", TimerPresets.formatDuration(TimerPresets.THREE_DAYS_MILLIS))
        assertEquals("7d", TimerPresets.formatDuration(TimerPresets.SEVEN_DAYS_MILLIS))
        assertEquals("30d", TimerPresets.formatDuration(TimerPresets.THIRTY_DAYS_MILLIS))
        assertEquals("1h 30m", TimerPresets.formatDuration(90L * TimerPresets.MIN_DURATION_MILLIS))
    }

    @Test
    fun `validateCustomCombination enforces name, uniqueness, bounds, and strictly ascending durations`() {
        assertTrue(
            TimerPresets.validateCustomCombination("  ", 60_000L, 120_000L, 180_000L, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomCombination("Everyday", 60_000L, 120_000L, 180_000L, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        // Unsorted / duplicate durations rejected
        assertTrue(
            TimerPresets.validateCustomCombination("Unsorted", 180_000L, 120_000L, 240_000L, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomCombination("Duplicate", 120_000L, 120_000L, 240_000L, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomCombination("BadZero", 0L, 120_000L, 180_000L, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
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
        assertEquals("everyday", initial.selectedTimerPresetId)

        // Switching to Extended propagates all 3 durations
        val extended = TimerPresets.builtInCombinations.first { it.id == "extended" }
        repo.selectTimerPreset(extended)
        val afterExtended = repo.preferencesFlow.first()
        assertEquals("extended", afterExtended.selectedTimerPresetId)
        assertEquals(extended.durations, afterExtended.activeTimerCombination.durations)

        // Built-in preset cannot be deleted
        repo.deleteCustomTimerPreset("extended")
        assertEquals("extended", repo.preferencesFlow.first().selectedTimerPresetId)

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

        // Deleting selected custom preset falls back to Everyday
        repo.deleteCustomTimerPreset(saved.preset.id)
        val afterDelete = repo.preferencesFlow.first()
        assertTrue(afterDelete.customTimerPresets.isEmpty())
        assertEquals("everyday", afterDelete.selectedTimerPresetId)
    }

    @Test
    fun `guide card dismissal states migrate Inbox independently from Saved and Trash`() = runBlocking {
        val state = MutableStateFlow(
            preferencesOf(PreferencesRepository.Keys.INBOX_GUIDE_DISMISSED to true)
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
        val migrated = repo.preferencesFlow.first()
        assertTrue(migrated.inboxGuideDismissed)
        assertTrue(!migrated.savedGuideDismissed)
        assertTrue(!migrated.trashGuideDismissed)

        repo.setSavedGuideDismissed(true)
        assertTrue(repo.preferencesFlow.first().savedGuideDismissed)
        assertTrue(!repo.preferencesFlow.first().trashGuideDismissed)

        repo.setTrashGuideDismissed(true)
        assertTrue(repo.preferencesFlow.first().trashGuideDismissed)
    }
}
