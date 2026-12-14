package com.ishaan.shotbin

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.preferences.DeletionMode
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.ui.theme.CuratedThemes
import com.ishaan.shotbin.ui.theme.DynamicThemeProvider
import com.ishaan.shotbin.ui.theme.semanticColorsFrom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.max
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThemeSystemTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = foreground.luminance().toDouble()
        val l2 = background.luminance().toDouble()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun `curated themes define exactly six distinct light and dark schemes with AA contrast and no pure black`() {
        val curated = CuratedThemes.curatedPresets()
        assertEquals(6, curated.size)
        assertEquals(7, ThemePreset.entries.size)
        assertTrue(ThemePreset.LAVENDER_PULSE.isDefault)
        assertTrue(ThemePreset.MATERIAL_YOU.isDynamic)

        val lightPrimaries = mutableSetOf<Color>()
        val darkPrimaries = mutableSetOf<Color>()

        curated.forEach { preset ->
            val light = CuratedThemes.colorSchemeFor(preset, isDark = false)
            val dark = CuratedThemes.colorSchemeFor(preset, isDark = true)

            lightPrimaries.add(light.primary)
            darkPrimaries.add(dark.primary)

            // No pure black dark mode backgrounds
            assertNotEquals("${preset.name} dark background must not be pure black", Color.Black, dark.background)
            assertNotEquals("${preset.name} dark surface must not be pure black", Color.Black, dark.surface)

            // Light backgrounds stay bright; dark backgrounds stay deep and tinted
            assertTrue("${preset.name} light bg luminance", light.background.luminance() > 0.85f)
            assertTrue("${preset.name} dark bg luminance", dark.background.luminance() in 0.002f..0.08f)

            // Surface hierarchy is genuinely layered (not flat identical surfaces)
            assertNotEquals(light.surfaceContainerLowest, light.surfaceContainerHigh)
            assertNotEquals(dark.surfaceContainerLowest, dark.surfaceContainerHigh)

            // Accessible contrast ratios (>= 4.5:1) for key text/container pairs
            listOf(light to "light", dark to "dark").forEach { (scheme, label) ->
                assertTrue(
                    "${preset.name} $label onBackground/background contrast",
                    contrastRatio(scheme.onBackground, scheme.background) >= 4.5
                )
                assertTrue(
                    "${preset.name} $label onSurface/surface contrast",
                    contrastRatio(scheme.onSurface, scheme.surface) >= 4.5
                )
                assertTrue(
                    "${preset.name} $label onPrimary/primary contrast",
                    contrastRatio(scheme.onPrimary, scheme.primary) >= 4.5
                )
                assertTrue(
                    "${preset.name} $label onPrimaryContainer/primaryContainer contrast",
                    contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5
                )
                assertTrue(
                    "${preset.name} $label onSecondaryContainer/secondaryContainer contrast",
                    contrastRatio(scheme.onSecondaryContainer, scheme.secondaryContainer) >= 4.5
                )
                assertTrue(
                    "${preset.name} $label onErrorContainer/errorContainer contrast",
                    contrastRatio(scheme.onErrorContainer, scheme.errorContainer) >= 4.5
                )

                val semantic = semanticColorsFrom(scheme)
                assertEquals(scheme.primary, semantic.timer)
                assertEquals(scheme.secondary, semantic.kept)
                assertEquals(scheme.tertiary, semantic.expired)
            }
        }

        // All 6 curated themes have distinct primary visual identities
        assertEquals(6, lightPrimaries.size)
        assertEquals(6, darkPrimaries.size)
    }

    @Test
    fun `dynamic theme provider handles supported SDK and falls back to Lavender Pulse when unsupported`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertFalse(DynamicThemeProvider.isDynamicColorSupported(sdkInt = 30))
        assertTrue(DynamicThemeProvider.isDynamicColorSupported(sdkInt = 31))
        assertTrue(DynamicThemeProvider.isDynamicColorSupported(sdkInt = 36))

        // Unsupported Android version (< 12) must fall back deterministically to Lavender Pulse
        assertEquals(
            CuratedThemes.LavenderPulseLight,
            DynamicThemeProvider.resolveColorScheme(
                context = context,
                preset = ThemePreset.MATERIAL_YOU,
                isDark = false,
                sdkInt = 30
            )
        )
        assertEquals(
            CuratedThemes.LavenderPulseDark,
            DynamicThemeProvider.resolveColorScheme(
                context = context,
                preset = ThemePreset.MATERIAL_YOU,
                isDark = true,
                sdkInt = 30
            )
        )

        // Supported Android 12+ SDK resolves safely without crashing in Light & Dark modes
        val dynamicLight = DynamicThemeProvider.resolveColorScheme(
            context = context,
            preset = ThemePreset.MATERIAL_YOU,
            isDark = false,
            sdkInt = 36
        )
        val dynamicDark = DynamicThemeProvider.resolveColorScheme(
            context = context,
            preset = ThemePreset.MATERIAL_YOU,
            isDark = true,
            sdkInt = 36
        )
        assertNotEquals(dynamicLight.background, dynamicDark.background)
    }

    @Test
    fun `fresh install defaults to Lavender Pulse and System mode and persists all 21 combinations`() = runBlocking {
        val file = File(tempFolder.newFolder("ds_fresh"), "shotbin_prefs.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
            val repository = PreferencesRepository(dataStore)

            val initial = repository.preferencesFlow.first()
            assertEquals(ThemePreset.LAVENDER_PULSE, initial.themePreset)
            assertEquals(ThemeMode.SYSTEM, initial.themeMode)
            assertFalse(initial.useDynamicColor)

            // Set unrelated user preferences to verify theme changes never disturb them
            repository.setDefaultTimerMillis(TimerPresets.SEVEN_DAYS_MILLIS)
            repository.setDeletionMode(DeletionMode.PERMANENT_DELETE)
            repository.setSwipeRightAction(SwipeAction.CHANGE_TIMER)
            repository.addCustomFolder("Pictures/Receipts")

            // Exercise all 7 themes x 3 appearance modes = 21 combinations
            for (preset in ThemePreset.entries) {
                repository.setThemePreset(preset)
                for (mode in ThemeMode.entries) {
                    repository.setThemeMode(mode)
                    val saved = repository.themePreferencesFlow.first()
                    assertEquals(preset, saved.preset)
                    assertEquals(mode, saved.mode)
                }
            }

            // Verify unrelated preferences stayed completely intact
            val finalPrefs = repository.preferencesFlow.first()
            assertEquals(TimerPresets.SEVEN_DAYS_MILLIS, finalPrefs.defaultTimerMillis)
            assertEquals(DeletionMode.PERMANENT_DELETE, finalPrefs.deletionMode)
            assertEquals(SwipeAction.CHANGE_TIMER, finalPrefs.swipeRightAction)
            assertEquals(setOf("Pictures/Receipts"), finalPrefs.customFolders)
            assertEquals(ThemePreset.MATERIAL_YOU, finalPrefs.themePreset)
            assertTrue(finalPrefs.useDynamicColor)
            assertEquals(ThemeMode.DARK, finalPrefs.themeMode)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `invalid stored identifiers fall back safely and legacy preferences migrate cleanly`() = runBlocking {
        // Pure migration resolver tests
        assertEquals(
            ThemePreset.LAVENDER_PULSE,
            PreferencesRepository.resolveStoredThemePreset(rawPreset = null, legacyDynamicFlag = null)
        )
        assertEquals(
            ThemePreset.MATERIAL_YOU,
            PreferencesRepository.resolveStoredThemePreset(rawPreset = null, legacyDynamicFlag = true)
        )
        assertEquals(
            ThemePreset.PEACH_EMBER,
            PreferencesRepository.resolveStoredThemePreset(rawPreset = null, legacyDynamicFlag = false)
        )
        assertEquals(
            ThemePreset.LAVENDER_PULSE,
            PreferencesRepository.resolveStoredThemePreset(rawPreset = "UNKNOWN_CORRUPTED", legacyDynamicFlag = true)
        )
        assertEquals(
            ThemePreset.OCEAN_MIST,
            PreferencesRepository.resolveStoredThemePreset(rawPreset = "OCEAN_MIST", legacyDynamicFlag = false)
        )

        // End-to-end DataStore invalid-value resilience
        val file = File(tempFolder.newFolder("ds_invalid"), "shotbin_invalid.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
            dataStore.edit { prefs ->
                prefs[PreferencesRepository.Keys.THEME_PRESET] = "DOES_NOT_EXIST"
                prefs[PreferencesRepository.Keys.THEME_MODE] = "INVALID_MODE"
            }
            val repository = PreferencesRepository(dataStore)
            val resolved = repository.preferencesFlow.first()
            assertEquals(ThemePreset.LAVENDER_PULSE, resolved.themePreset)
            assertEquals(ThemeMode.SYSTEM, resolved.themeMode)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `preferencesFlow falls back safely to default theme when DataStore read throws IOException`() = runBlocking {
        val failingDataStore = object : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> {
            override val data: kotlinx.coroutines.flow.Flow<androidx.datastore.preferences.core.Preferences> =
                kotlinx.coroutines.flow.flow { throw java.io.IOException("Simulated disk error") }

            override suspend fun updateData(
                transform: suspend (t: androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences
            ): androidx.datastore.preferences.core.Preferences = androidx.datastore.preferences.core.emptyPreferences()
        }
        val repository = PreferencesRepository(failingDataStore)
        val resolved = repository.preferencesFlow.first()
        assertEquals(ThemePreset.LAVENDER_PULSE, resolved.themePreset)
        assertEquals(ThemeMode.SYSTEM, resolved.themeMode)
    }
}
