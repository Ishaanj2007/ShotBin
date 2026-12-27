package com.ishaan.shotbin

import androidx.compose.ui.graphics.toArgb
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.platform.OverlayPopupPalette
import com.ishaan.shotbin.ui.theme.OverlayThemeResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedOverlayThemeUnitTest {

    @Test
    fun `resolveEffectiveIsDark honors explicit Light and Dark over system appearance`() {
        assertFalse(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.LIGHT, systemIsDark = true))
        assertFalse(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.LIGHT, systemIsDark = false))
        assertTrue(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.DARK, systemIsDark = false))
        assertTrue(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.DARK, systemIsDark = true))
        assertTrue(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.SYSTEM, systemIsDark = true))
        assertFalse(OverlayThemeResolver.resolveEffectiveIsDark(ThemeMode.SYSTEM, systemIsDark = false))
    }

    @Test
    fun `foreground ColorScheme and background OverlayPopupPalette share identical ARGB values`() {
        val curated = ThemePreset.entries.filterNot { it.isDynamic }
        curated.forEach { preset ->
            listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.SYSTEM).forEach { mode ->
                listOf(false, true).forEach { systemDark ->
                    val config = OverlayThemeResolver.resolveCurated(
                        preset = preset,
                        requestedMode = mode,
                        systemIsDark = systemDark,
                        revision = 7L
                    )
                    val fgScheme = config.toComposeColorScheme()
                    val bgPalette = OverlayPopupPalette.fromThemeConfig(config)

                    assertEquals(config.primary, fgScheme.primary.toArgb())
                    assertEquals(config.primary, bgPalette.progressFill)
                    assertEquals(config.primary, bgPalette.timerBg)
                    assertEquals(config.onPrimary, fgScheme.onPrimary.toArgb())
                    assertEquals(config.onPrimary, bgPalette.timerText)
                    assertEquals(config.onSurface, fgScheme.onSurface.toArgb())
                    assertEquals(config.onSurface, bgPalette.titleText)
                    assertEquals(config.secondaryContainer, fgScheme.secondaryContainer.toArgb())
                    assertEquals(config.secondaryContainer, bgPalette.keepBg)
                    assertEquals(config.errorContainer, fgScheme.errorContainer.toArgb())
                    assertEquals(config.errorContainer, bgPalette.deleteBg)
                    assertEquals(config.cardSurface, bgPalette.cardSurface)
                    assertEquals(config.previewSurface, bgPalette.previewBg)
                    assertEquals(config.chipSurface, bgPalette.chipBg)
                }
            }
        }
    }

    @Test
    fun `light mode resolves light card surface even when system is dark`() {
        val config = OverlayThemeResolver.resolveCurated(
            preset = ThemePreset.OCEAN_MIST,
            requestedMode = ThemeMode.LIGHT,
            systemIsDark = true,
            revision = 1L
        )
        assertFalse(config.effectiveIsDark)
        assertEquals(config.surface, config.cardSurface)
        assertEquals(config.surfaceContainerLow, config.previewSurface)
        assertEquals(config.surfaceContainer, config.chipSurface)
        assertTrue(luminance(config.cardSurface) > 0.7)
    }

    @Test
    fun `hasSameVisualValuesAs detects preset and light-dark transitions`() {
        val lightLavender = OverlayThemeResolver.resolveCurated(ThemePreset.LAVENDER_PULSE, ThemeMode.LIGHT, false, 1L)
        val lightLavenderRev2 = OverlayThemeResolver.resolveCurated(ThemePreset.LAVENDER_PULSE, ThemeMode.LIGHT, false, 2L)
        val darkLavender = OverlayThemeResolver.resolveCurated(ThemePreset.LAVENDER_PULSE, ThemeMode.DARK, false, 3L)
        val lightOcean = OverlayThemeResolver.resolveCurated(ThemePreset.OCEAN_MIST, ThemeMode.LIGHT, false, 4L)

        assertTrue(lightLavender.hasSameVisualValuesAs(lightLavenderRev2))
        assertFalse(lightLavender.hasSameVisualValuesAs(darkLavender))
        assertFalse(lightLavender.hasSameVisualValuesAs(lightOcean))
        assertNotEquals(lightLavender.primary, lightOcean.primary)
    }

    @Test
    fun `debug log includes renderer mode revision and omits sensitive paths`() {
        val config = OverlayThemeResolver.resolveCurated(
            preset = ThemePreset.LAVENDER_PULSE,
            requestedMode = ThemeMode.LIGHT,
            systemIsDark = true,
            revision = 3L
        )
        val line = config.toDebugLogString(renderer = "BACKGROUND", layoutId = "split_view")
        assertTrue(line.contains("renderer=BACKGROUND"))
        assertTrue(line.contains("preset=LAVENDER_PULSE"))
        assertTrue(line.contains("requestedMode=LIGHT"))
        assertTrue(line.contains("effectiveMode=LIGHT"))
        assertTrue(line.contains("isDark=false"))
        assertTrue(line.contains("rev=3"))
        assertTrue(line.contains("layout=split_view"))
        assertFalse(line.contains("/storage"))
        assertFalse(line.contains(".png"))
    }

    private fun luminance(argb: Int): Double {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
}
