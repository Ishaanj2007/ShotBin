package com.ishaan.shotbin

import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.OverlayLayoutStyle
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.platform.OverlayPopupBounds
import com.ishaan.shotbin.platform.OverlayPopupContent
import com.ishaan.shotbin.platform.PopupScreenMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayLayoutPresetsUnitTest {

    @Test
    fun `OverlayLayoutStyle exposes five distinct presets with Quick Ring as fifth style`() {
        val styles = OverlayLayoutStyle.entries
        assertEquals(5, styles.size)
        assertEquals(
            setOf("minimal", "split_view", "preview_focus", "bottom_dock", "quick_ring"),
            styles.map { it.id }.toSet()
        )
        assertEquals(OverlayLayoutStyle.PREVIEW_FOCUS, OverlayLayoutStyle.DEFAULT)
    }

    @Test
    fun `fromStoredValue resolves valid ids case-insensitively and falls back safely`() {
        assertEquals(OverlayLayoutStyle.MINIMAL, OverlayLayoutStyle.fromStoredValue("minimal"))
        assertEquals(OverlayLayoutStyle.SPLIT_VIEW, OverlayLayoutStyle.fromStoredValue("SPLIT_VIEW"))
        assertEquals(OverlayLayoutStyle.PREVIEW_FOCUS, OverlayLayoutStyle.fromStoredValue("Preview_Focus"))
        assertEquals(OverlayLayoutStyle.BOTTOM_DOCK, OverlayLayoutStyle.fromStoredValue("bottom_dock"))
        assertEquals(OverlayLayoutStyle.QUICK_RING, OverlayLayoutStyle.fromStoredValue("quick_ring"))
        assertEquals(OverlayLayoutStyle.QUICK_RING, OverlayLayoutStyle.fromStoredValue("QUICK_RING"))

        // Safe fallback for missing, blank, or unknown stored identifiers
        assertEquals(OverlayLayoutStyle.DEFAULT, OverlayLayoutStyle.fromStoredValue(null))
        assertEquals(OverlayLayoutStyle.DEFAULT, OverlayLayoutStyle.fromStoredValue(""))
        assertEquals(OverlayLayoutStyle.DEFAULT, OverlayLayoutStyle.fromStoredValue("   "))
        assertEquals(OverlayLayoutStyle.DEFAULT, OverlayLayoutStyle.fromStoredValue("legacy_standard"))
    }

    @Test
    fun `OverlayPopupContent forwards active three timer choices across all layouts`() {
        val entity = ScreenshotEntity(
            mediaStoreId = 42L,
            contentUri = "content://media/external/images/media/42",
            displayName = "Screenshot_20261226.png",
            relativePath = "Pictures/Screenshots/",
            sizeBytes = 123_456L,
            dateAddedMillis = 1_700_000_000_000L,
            detectedAtMillis = 1_700_000_000_000L
        )
        val customChoices = listOf(
            TimerPresets.FIFTEEN_MINUTES_MILLIS,
            TimerPresets.THREE_HOURS_MILLIS,
            TimerPresets.TWO_DAYS_MILLIS
        )

        OverlayLayoutStyle.entries.forEach { style ->
            val content = OverlayPopupContent.fromEntity(
                entity = entity,
                timerChoicesMillis = customChoices,
                defaultTimerMillis = TimerPresets.THREE_HOURS_MILLIS,
                selectedPresetName = "Custom",
                layoutStyle = style,
                queuePosition = 2,
                queueTotal = 5,
                isPreviewDemo = false
            )
            assertEquals(style, content.layoutStyle)
            assertEquals(customChoices, content.resolvedTimerChoices())
            assertEquals(2, content.queuePosition)
            assertEquals(5, content.queueTotal)
            assertTrue(content.hasMultipleQueued)
            assertEquals("Screenshot captured", content.headingLabel)
        }
    }

    @Test
    fun `OverlayPopupContent falls back to default combination only when empty`() {
        val entity = ScreenshotEntity(
            mediaStoreId = 7L,
            contentUri = "shotbin://preview",
            displayName = "Preview.png",
            relativePath = "Pictures/Screenshots/",
            sizeBytes = 1L,
            dateAddedMillis = 1L,
            detectedAtMillis = 1L
        )
        val content = OverlayPopupContent.fromEntity(
            entity = entity,
            timerChoicesMillis = emptyList(),
            defaultTimerMillis = TimerPresets.ONE_HOUR_MILLIS,
            isPreviewDemo = true
        )
        assertEquals(TimerPresets.defaultCombination.durations, content.resolvedTimerChoices())
        assertFalse(content.hasMultipleQueued)
        assertEquals("Popup preview", content.headingLabel)
    }

    @Test
    fun `computeBottomDockPlacement anchors above bottom inset and stays inside bounds`() {
        val portrait = PopupScreenMetrics(
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            insetLeftPx = 0,
            insetTopPx = 120,
            insetRightPx = 0,
            insetBottomPx = 140,
            density = 2.75f
        )
        val cardHeight = 760
        val placement = OverlayPopupBounds.computeBottomDockPlacement(portrait, cardHeight)
        assertEquals(portrait.usableBottomPx - cardHeight, placement.y)
        assertTrue(placement.x >= portrait.usableLeftPx)
        assertTrue(placement.x + placement.cardWidthPx <= portrait.usableRightPx)
        assertTrue(placement.y >= portrait.usableTopPx)
        assertTrue(placement.y + cardHeight <= portrait.usableBottomPx)
    }

    @Test
    fun `computeBottomDockPlacement clamps safely on short landscape screens`() {
        val landscapeShort = PopupScreenMetrics(
            screenWidthPx = 2400,
            screenHeightPx = 900,
            insetLeftPx = 120,
            insetTopPx = 40,
            insetRightPx = 120,
            insetBottomPx = 60,
            density = 2.75f
        )
        val tallCardHeight = 950
        val placement = OverlayPopupBounds.computeBottomDockPlacement(landscapeShort, tallCardHeight)
        assertEquals(landscapeShort.usableTopPx, placement.y)
        assertTrue(placement.x >= landscapeShort.usableLeftPx)
        assertTrue(placement.x + placement.cardWidthPx <= landscapeShort.usableRightPx)
    }

    @Test
    fun `OverlayLayoutStyle descriptions match required Settings copy`() {
        assertEquals("Compact controls without a screenshot preview.", OverlayLayoutStyle.MINIMAL.description)
        assertEquals("Screenshot preview and actions side by side.", OverlayLayoutStyle.SPLIT_VIEW.description)
        assertEquals("Large screenshot preview with actions below.", OverlayLayoutStyle.PREVIEW_FOCUS.description)
        assertEquals("A compact floating panel near the bottom of the screen.", OverlayLayoutStyle.BOTTOM_DOCK.description)
        assertEquals("Minimal circular ring timer. Tap to cycle, hold to confirm.", OverlayLayoutStyle.QUICK_RING.description)
    }
}
