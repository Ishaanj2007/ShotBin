package com.ishaan.shotbin

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.ishaan.shotbin.data.preferences.CustomTimerSaveOutcome
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.data.preferences.TimerPresets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TimerPresetsUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `builtInPresets contains all 12 expected presets with 24h default`() {
        assertEquals(12, TimerPresets.builtInPresets.size)
        val expectedDurations = listOf(
            TimerPresets.FIFTEEN_MINUTES_MILLIS,
            TimerPresets.THIRTY_MINUTES_MILLIS,
            TimerPresets.ONE_HOUR_MILLIS,
            TimerPresets.THREE_HOURS_MILLIS,
            TimerPresets.SIX_HOURS_MILLIS,
            TimerPresets.TWELVE_HOURS_MILLIS,
            TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
            TimerPresets.TWO_DAYS_MILLIS,
            TimerPresets.THREE_DAYS_MILLIS,
            TimerPresets.SEVEN_DAYS_MILLIS,
            TimerPresets.FOURTEEN_DAYS_MILLIS,
            TimerPresets.THIRTY_DAYS_MILLIS
        )
        assertEquals(expectedDurations, TimerPresets.builtInPresets.map { it.durationMillis })
        assertEquals(
            TimerPresets.DEFAULT_BUILTIN_PRESET_ID,
            TimerPresets.resolveSelectedPreset(null, TimerPresets.TWENTY_FOUR_HOURS_MILLIS, emptyList())?.id
        )
    }

    @Test
    fun `validateCustomPreset enforces non-empty, length, uniqueness, and duration bounds`() {
        assertTrue(
            TimerPresets.validateCustomPreset("   ", TimerPresets.ONE_HOUR_MILLIS, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomPreset("x".repeat(25), TimerPresets.ONE_HOUR_MILLIS, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomPreset("Zero", 0L, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomPreset("Too long", TimerPresets.MAX_DURATION_MILLIS + 60_000L, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomPreset("24 hours", TimerPresets.FIVE_HOURS_OR_TEST, emptyList())
                is TimerPresets.CustomValidationResult.Invalid
        )
        val existing = listOf(
            TimerPresets.TimerPresetItem("custom_abc", "Work", "5h", 5L * TimerPresets.ONE_HOUR_MILLIS, isCustom = true)
        )
        assertTrue(
            TimerPresets.validateCustomPreset("work", TimerPresets.ONE_HOUR_MILLIS, existing)
                is TimerPresets.CustomValidationResult.Invalid
        )
        assertTrue(
            TimerPresets.validateCustomPreset("work", TimerPresets.THREE_HOURS_MILLIS, existing, editingId = "custom_abc")
                is TimerPresets.CustomValidationResult.Valid
        )
    }

    @Test
    fun `custom presets persist, edit, fall back safely on delete, and retain legacy duration`() = runBlocking {
        val state = kotlinx.coroutines.flow.MutableStateFlow(
            androidx.datastore.preferences.core.preferencesOf(
                PreferencesRepository.Keys.DEFAULT_TIMER_MILLIS to TimerPresets.SEVEN_DAYS_MILLIS
            )
        )
        val dataStore = object : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> {
            override val data: kotlinx.coroutines.flow.Flow<androidx.datastore.preferences.core.Preferences> = state
            override suspend fun updateData(
                transform: suspend (t: androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences
            ): androidx.datastore.preferences.core.Preferences {
                val updated = transform(state.value)
                state.value = updated
                return updated
            }
        }
        val repo = PreferencesRepository(dataStore)
        val legacyPrefs = repo.preferencesFlow.first()
        assertEquals(TimerPresets.SEVEN_DAYS_MILLIS, legacyPrefs.defaultTimerMillis)
        assertEquals("builtin_7d", legacyPrefs.selectedTimerPresetId)

        // Create and select custom preset
        val created = repo.saveCustomTimerPreset(
            name = "Work review",
            durationMillis = 5L * TimerPresets.ONE_HOUR_MILLIS,
            selectAsDefault = true
        ) as CustomTimerSaveOutcome.Saved

        val afterCreate = repo.preferencesFlow.first()
        assertEquals(1, afterCreate.customTimerPresets.size)
        assertEquals(created.preset.id, afterCreate.selectedTimerPresetId)
        assertEquals(5L * TimerPresets.ONE_HOUR_MILLIS, afterCreate.defaultTimerMillis)

        // Edit custom preset updates selected duration cleanly
        repo.saveCustomTimerPreset(
            editingId = created.preset.id,
            name = "Sprint review",
            durationMillis = 4L * TimerPresets.ONE_HOUR_MILLIS,
            selectAsDefault = false
        )
        val afterEdit = repo.preferencesFlow.first()
        assertEquals("Sprint review", afterEdit.customTimerPresets.single().name)
        assertEquals(4L * TimerPresets.ONE_HOUR_MILLIS, afterEdit.defaultTimerMillis)

        // Deleting selected custom preset falls back to 24h safely
        repo.deleteCustomTimerPreset(created.preset.id)
        val afterDelete = repo.preferencesFlow.first()
        assertTrue(afterDelete.customTimerPresets.isEmpty())
        assertEquals(TimerPresets.DEFAULT_BUILTIN_PRESET_ID, afterDelete.selectedTimerPresetId)
        assertEquals(TimerPresets.TWENTY_FOUR_HOURS_MILLIS, afterDelete.defaultTimerMillis)

        // Ad-hoc duration without matching preset clears selectedTimerPresetId
        repo.setDefaultTimerMillis(11L * TimerPresets.MIN_DURATION_MILLIS)
        val adHoc = repo.preferencesFlow.first()
        assertNull(adHoc.selectedTimerPresetId)
        assertEquals(11L * TimerPresets.MIN_DURATION_MILLIS, adHoc.defaultTimerMillis)
    }

    private companion object {
        val TimerPresets.FIVE_HOURS_OR_TEST: Long get() = 5L * ONE_HOUR_MILLIS
    }
}
