package com.ishaan.shotbin

import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.ui.theme.OverlayThemeResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM regression tests covering the Phase 6 theme resolution matrix:
 * System, Manual Light, and Manual Dark under both Android Light and Dark appearances.
 */
class ThemeResolutionUnitTest {

    @Test
    fun `theme matrix resolves exact effective dark state for all modes`() {
        // Test 1: Android Light + ShotBin System -> Light
        assertFalse(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.SYSTEM, systemIsDark = false))
        // Test 2: Android Dark + ShotBin System -> Dark
        assertTrue(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.SYSTEM, systemIsDark = true))
        // Test 3: Android Light + ShotBin Manual Light -> Light
        assertFalse(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.LIGHT, systemIsDark = false))
        // Test 4: Android Dark + ShotBin Manual Light -> Light
        assertFalse(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.LIGHT, systemIsDark = true))
        // Test 5: Android Light + ShotBin Manual Dark -> Dark
        assertTrue(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.DARK, systemIsDark = false))
        // Test 6: Android Dark + ShotBin Manual Dark -> Dark
        assertTrue(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.DARK, systemIsDark = true))
    }

    @Test
    fun `manual light produces identical scheme regardless of Android system theme`() {
        val curatedPresets = ThemePreset.entries.filterNot { it.isDynamic }
        curatedPresets.forEach { preset ->
            val onAndroidLight = OverlayThemeResolver.resolveCurated(
                preset = preset,
                requestedMode = ThemeMode.LIGHT,
                systemIsDark = false
            )
            val onAndroidDark = OverlayThemeResolver.resolveCurated(
                preset = preset,
                requestedMode = ThemeMode.LIGHT,
                systemIsDark = true
            )
            assertFalse("${preset.name} must resolve light on Android Light", onAndroidLight.effectiveIsDark)
            assertFalse("${preset.name} must resolve light on Android Dark", onAndroidDark.effectiveIsDark)
            assertEquals(onAndroidLight.cardSurface, onAndroidDark.cardSurface)
            assertEquals(onAndroidLight.surface, onAndroidDark.surface)
            assertEquals(onAndroidLight.onSurface, onAndroidDark.onSurface)
            assertEquals(onAndroidLight.primary, onAndroidDark.primary)
            assertEquals(onAndroidLight.surfaceContainerLow, onAndroidDark.surfaceContainerLow)
            assertEquals(onAndroidLight.surfaceContainerHigh, onAndroidDark.surfaceContainerHigh)
        }
    }

    @Test
    fun `manual dark produces identical scheme regardless of Android system theme`() {
        val curatedPresets = ThemePreset.entries.filterNot { it.isDynamic }
        curatedPresets.forEach { preset ->
            val onAndroidLight = OverlayThemeResolver.resolveCurated(
                preset = preset,
                requestedMode = ThemeMode.DARK,
                systemIsDark = false
            )
            val onAndroidDark = OverlayThemeResolver.resolveCurated(
                preset = preset,
                requestedMode = ThemeMode.DARK,
                systemIsDark = true
            )
            assertTrue("${preset.name} must resolve dark on Android Light", onAndroidLight.effectiveIsDark)
            assertTrue("${preset.name} must resolve dark on Android Dark", onAndroidDark.effectiveIsDark)
            assertEquals(onAndroidLight.cardSurface, onAndroidDark.cardSurface)
            assertEquals(onAndroidLight.surface, onAndroidDark.surface)
            assertEquals(onAndroidLight.onSurface, onAndroidDark.onSurface)
            assertEquals(onAndroidLight.primary, onAndroidDark.primary)
        }
    }

    @Test
    fun `system mode flips between distinct light and dark surfaces across all curated presets`() {
        ThemePreset.entries.filterNot { it.isDynamic }.forEach { preset ->
            val light = OverlayThemeResolver.resolveCurated(
                preset = preset,
                requestedMode = ThemeMode.SYSTEM,
                systemIsDark = false
            )
            val dark = OverlayThemeResolver.resolveCurated(
                preset = preset,
                requestedMode = ThemeMode.SYSTEM,
                systemIsDark = true
            )
            assertFalse(light.effectiveIsDark)
            assertTrue(dark.effectiveIsDark)
            assertNotEquals(light.cardSurface, dark.cardSurface)
            assertNotEquals(light.onSurface, dark.onSurface)
        }
    }

    @Test
    fun `hasSameVisualValuesAs detects changes in container and outline roles`() {
        val base = OverlayThemeResolver.resolveCurated(
            preset = ThemePreset.LAVENDER_PULSE,
            requestedMode = ThemeMode.LIGHT,
            systemIsDark = false
        )
        assertTrue(base.hasSameVisualValuesAs(base.copy(revision = 99L)))
        assertFalse(base.hasSameVisualValuesAs(base.copy(surfaceContainer = base.surfaceContainer xor 0x001122)))
        assertFalse(base.hasSameVisualValuesAs(base.copy(primaryContainer = base.primaryContainer xor 0x001122)))
        assertFalse(base.hasSameVisualValuesAs(base.copy(outlineVariant = base.outlineVariant xor 0x001122)))
        assertFalse(base.hasSameVisualValuesAs(base.copy(error = base.error xor 0x001122)))
    }

    @Test
    fun `toComposeColorScheme round-trips key ARGB tokens exactly`() {
        val config = OverlayThemeResolver.resolveCurated(
            preset = ThemePreset.OCEAN_MIST,
            requestedMode = ThemeMode.LIGHT,
            systemIsDark = true
        )
        val scheme = config.toComposeColorScheme()
        assertEquals(config.primary, scheme.primary.value.shr(32).toInt())
        assertEquals(config.surface, scheme.surface.value.shr(32).toInt())
        assertEquals(config.surfaceContainer, scheme.surfaceContainer.value.shr(32).toInt())
        assertEquals(config.surfaceContainerLow, scheme.surfaceContainerLow.value.shr(32).toInt())
        assertEquals(config.surfaceContainerHigh, scheme.surfaceContainerHigh.value.shr(32).toInt())
        assertEquals(config.onSurface, scheme.onSurface.value.shr(32).toInt())
    }
}
