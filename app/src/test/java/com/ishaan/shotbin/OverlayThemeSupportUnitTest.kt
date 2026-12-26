package com.ishaan.shotbin

import androidx.compose.ui.graphics.toArgb
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.platform.OverlayPopupPalette
import com.ishaan.shotbin.ui.theme.CuratedThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayThemeSupportUnitTest {

    @Test
    fun `OverlayPopupPalette maps light and dark tokens accurately for all curated presets`() {
        val curated = ThemePreset.entries.filterNot { it.isDynamic }
        assertTrue(curated.size >= 6)

        curated.forEach { preset ->
            val lightScheme = CuratedThemes.colorSchemeFor(preset, isDark = false)
            val darkScheme = CuratedThemes.colorSchemeFor(preset, isDark = true)

            val lightPalette = OverlayPopupPalette.fromColorScheme(lightScheme)
            val darkPalette = OverlayPopupPalette.fromColorScheme(darkScheme)

            // Light vs Dark card surfaces are distinct
            assertNotEquals("Card surface must differ for $preset", lightPalette.cardSurface, darkPalette.cardSurface)

            // Exact token propagation: bright crisp hierarchy in Light, elevated hierarchy in Dark
            assertEquals(lightScheme.surface.toArgb(), lightPalette.cardSurface)
            assertEquals(lightScheme.surfaceContainerLow.toArgb(), lightPalette.previewBg)
            assertEquals(lightScheme.surfaceContainer.toArgb(), lightPalette.chipBg)
            assertEquals(lightScheme.onSurface.toArgb(), lightPalette.titleText)
            assertEquals(lightScheme.primary.toArgb(), lightPalette.progressFill)
            assertEquals(lightScheme.primary.toArgb(), lightPalette.timerBg)
            assertEquals(lightScheme.onPrimary.toArgb(), lightPalette.timerText)
            assertEquals(lightScheme.errorContainer.toArgb(), lightPalette.deleteBg)
            assertEquals(lightScheme.onErrorContainer.toArgb(), lightPalette.deleteText)

            assertEquals(darkScheme.surfaceContainerHigh.toArgb(), darkPalette.cardSurface)
            assertEquals(darkScheme.surfaceContainer.toArgb(), darkPalette.previewBg)
            assertEquals(darkScheme.surfaceContainerHighest.toArgb(), darkPalette.chipBg)
            assertEquals(darkScheme.onSurface.toArgb(), darkPalette.titleText)
            assertEquals(darkScheme.primary.toArgb(), darkPalette.progressFill)
            assertEquals(darkScheme.primary.toArgb(), darkPalette.timerBg)
            assertEquals(darkScheme.onPrimary.toArgb(), darkPalette.timerText)

            // Unselected chips never use near-black surfaceContainerLowest in dark mode
            assertNotEquals(darkScheme.surfaceContainerLowest.toArgb(), darkPalette.chipBg)
        }
    }

    @Test
    fun `different accent presets produce distinct overlay accent colors`() {
        val accents = ThemePreset.entries
            .filterNot { it.isDynamic }
            .map { preset ->
                OverlayPopupPalette.fromColorScheme(
                    CuratedThemes.colorSchemeFor(preset, isDark = false)
                ).timerBg
            }
            .toSet()

        assertEquals("Every curated preset should have its own overlay accent", 6, accents.size)
    }

    @Test
    fun `light overlay surface has higher luminance than dark overlay surface`() {
        val light = OverlayPopupPalette.fromColorScheme(CuratedThemes.LavenderPulseLight)
        val dark = OverlayPopupPalette.fromColorScheme(CuratedThemes.LavenderPulseDark)

        assertTrue(relativeLuminance(light.cardSurface) > relativeLuminance(dark.cardSurface))
        assertTrue(relativeLuminance(light.titleText) < relativeLuminance(dark.titleText))
    }

    private fun relativeLuminance(argb: Int): Double {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
}
