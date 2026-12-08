package com.ishaan.shotbin

import android.app.Application
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.platform.OverlayPopupBounds
import com.ishaan.shotbin.platform.OverlayPopupController
import com.ishaan.shotbin.platform.OverlayPopupDisplayOptions
import com.ishaan.shotbin.platform.OverlayPopupPalette
import com.ishaan.shotbin.platform.PopupScreenMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FloatingPopupRedesignRobolectricTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun sampleEntity(id: Long = 10L) = ScreenshotEntity(
        mediaStoreId = id,
        contentUri = "shotbin://preview",
        displayName = "Screenshot_Sample.png",
        relativePath = "Pictures/Screenshots/",
        dateAddedMillis = 1_770_000_000_000L,
        detectedAtMillis = 1_770_000_000_000L,
        lifecycleState = LifecycleState.PENDING_DECISION
    )

    // -------------------------------------------------------------------------
    // 1. Centered placement & clamping across phone, landscape, foldable, and IME open
    // -------------------------------------------------------------------------
    @Test
    fun `default popup placement is centered within usable bounds on phone portrait`() {
        val phonePortrait = PopupScreenMetrics(
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            insetLeftPx = 0,
            insetTopPx = 120,     // status bar + display cutout
            insetRightPx = 0,
            insetBottomPx = 132,  // gesture nav bar
            density = 3f
        )
        val placement = OverlayPopupBounds.computePlacement(phonePortrait, cardHeightPx = 900)
        val expectedX = phonePortrait.usableLeftPx + (phonePortrait.usableWidthPx - placement.cardWidthPx) / 2
        val expectedY = phonePortrait.usableTopPx + (phonePortrait.usableHeightPx - 900) / 2

        assertEquals(expectedX, placement.x, 1)
        assertEquals(expectedY, placement.y, 1)
        assertTrue(placement.x >= phonePortrait.usableLeftPx)
        assertTrue(placement.x + placement.cardWidthPx <= phonePortrait.usableRightPx)
        assertTrue(placement.y >= phonePortrait.usableTopPx)
        assertTrue(placement.y + 900 <= phonePortrait.usableBottomPx)
    }

    @Test
    fun `popup stays above open IME keyboard and within screen bounds`() {
        val withKeyboardOpen = PopupScreenMetrics(
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            insetLeftPx = 0,
            insetTopPx = 120,
            insetRightPx = 0,
            insetBottomPx = 940,  // IME keyboard visible
            density = 3f
        )
        val cardHeight = 840
        // Even if the user previously saved the popup near the bottom (yFraction = 1.0f),
        // opening the keyboard must clamp the popup cleanly above the keyboard.
        val placement = OverlayPopupBounds.computePlacement(
            metrics = withKeyboardOpen,
            cardHeightPx = cardHeight,
            savedCenterXFraction = 0.5f,
            savedCenterYFraction = 1.0f
        )

        assertTrue(placement.y >= withKeyboardOpen.usableTopPx)
        assertTrue(placement.y + cardHeight <= withKeyboardOpen.usableBottomPx)
    }

    @Test
    fun `popup caps width on tablet and foldable and re-clamps safely across rotation`() {
        val portrait = PopupScreenMetrics(
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            insetLeftPx = 0,
            insetTopPx = 100,
            insetRightPx = 0,
            insetBottomPx = 120,
            density = 3f
        )
        val landscape = PopupScreenMetrics(
            screenWidthPx = 2400,
            screenHeightPx = 1080,
            insetLeftPx = 100,
            insetTopPx = 60,
            insetRightPx = 100,
            insetBottomPx = 80,
            density = 3f
        )
        val tablet = PopupScreenMetrics(
            screenWidthPx = 2200,
            screenHeightPx = 1800,
            insetLeftPx = 0,
            insetTopPx = 64,
            insetRightPx = 0,
            insetBottomPx = 96,
            density = 2f
        )

        // Tablet card width capped at 344dp = 688px at 2x density
        val tabletPlacement = OverlayPopupBounds.computePlacement(tablet, cardHeightPx = 620)
        assertEquals(688, tabletPlacement.cardWidthPx)

        // Save position near bottom-right in portrait -> restore in landscape stays strictly inside bounds
        val (xFrac, yFrac) = OverlayPopupBounds.toNormalizedFractions(
            metrics = portrait,
            x = portrait.usableRightPx - 900,
            y = portrait.usableBottomPx - 800,
            cardWidthPx = 900,
            cardHeightPx = 800
        )
        val rotated = OverlayPopupBounds.computePlacement(
            metrics = landscape,
            cardHeightPx = 650,
            savedCenterXFraction = xFrac,
            savedCenterYFraction = yFrac
        )
        assertTrue(rotated.x >= landscape.usableLeftPx)
        assertTrue(rotated.x + rotated.cardWidthPx <= landscape.usableRightPx)
        assertTrue(rotated.y >= landscape.usableTopPx)
        assertTrue(rotated.y + 650 <= landscape.usableBottomPx)
    }

    @Test
    fun `drag clamping prevents popup from leaving usable display bounds`() {
        val metrics = PopupScreenMetrics(1080, 2400, 0, 120, 0, 132, 3f)
        val (clampedMinX, clampedMinY) = OverlayPopupBounds.clampPosition(metrics, -500, -900, 960, 800)
        assertEquals(metrics.usableLeftPx, clampedMinX)
        assertEquals(metrics.usableTopPx, clampedMinY)

        val (clampedMaxX, clampedMaxY) = OverlayPopupBounds.clampPosition(metrics, 5000, 8000, 960, 800)
        assertEquals(metrics.usableRightPx - 960, clampedMaxX)
        assertEquals(metrics.usableBottomPx - 800, clampedMaxY)
    }

    // -------------------------------------------------------------------------
    // 2. Window flags (keyboard-safe, non-focus-stealing)
    // -------------------------------------------------------------------------
    @Test
    fun `overlay layout params never steal focus or dismiss keyboard`() {
        val controller = OverlayPopupController(app, overlayPermissionCheck = { true })
        val metrics = PopupScreenMetrics(1080, 2400, 0, 100, 0, 120, 3f)
        val params = controller.createLayoutParams(metrics, OverlayPopupDisplayOptions())

        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL) != 0)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN) != 0)
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED, params.softInputMode)
    }

    // -------------------------------------------------------------------------
    // 3. Full Theme Adaptation (all 6 curated themes + Material You + Light/Dark)
    // -------------------------------------------------------------------------
    @Test
    fun `overlay palette adapts dynamically to every ShotBin theme preset and light or dark mode`() {
        val lightPalettes = ThemePreset.entries.associateWith { preset ->
            OverlayPopupPalette.fromShotBinTheme(app, preset, ThemeMode.LIGHT)
        }
        val darkPalettes = ThemePreset.entries.associateWith { preset ->
            OverlayPopupPalette.fromShotBinTheme(app, preset, ThemeMode.DARK)
        }

        // Light and Dark card surfaces must differ for every theme preset
        for (preset in ThemePreset.entries) {
            val light = lightPalettes[preset]!!
            val dark = darkPalettes[preset]!!
            assertNotEquals("Light vs Dark surface should differ for $preset", light.cardSurface, dark.cardSurface)
            assertNotEquals("Text and surface must contrast for $preset light", light.cardSurface, light.titleText)
            assertNotEquals("Text and surface must contrast for $preset dark", dark.cardSurface, dark.titleText)
        }

        // All 6 curated themes must have distinct primary/accent progress colors
        val curatedProgressColors = ThemePreset.entries
            .filter { it != ThemePreset.MATERIAL_YOU }
            .map { lightPalettes[it]!!.progressFill }
            .toSet()
        assertEquals(6, curatedProgressColors.size)
    }

    // -------------------------------------------------------------------------
    // 4. Dragging via dedicated drag handle persists position without blocking actions
    // -------------------------------------------------------------------------
    @Test
    fun `dragging the top drag handle updates position and persists normalized fractions without triggering actions`() {
        val controller = OverlayPopupController(app, overlayPermissionCheck = { true })
        var savedPosition: Pair<Float, Float>? = null
        var keptId: Long? = null

        val callbacks = object : OverlayPopupController.Callbacks {
            override fun onKeep(mediaStoreId: Long) { keptId = mediaStoreId }
            override fun onDelete(mediaStoreId: Long) = Unit
            override fun onSelectTimer(mediaStoreId: Long, durationMillis: Long, isCustomSelection: Boolean) = Unit
            override fun onPopupTimeout(mediaStoreId: Long) = Unit
            override fun onPopupManualDismiss(mediaStoreId: Long) = Unit
            override fun onPositionSaved(centerXFraction: Float, centerYFraction: Float) {
                savedPosition = centerXFraction to centerYFraction
            }
        }

        assertTrue(
            controller.showForScreenshot(
                entity = sampleEntity(55L),
                options = OverlayPopupDisplayOptions(
                    themePreset = ThemePreset.OCEAN_MIST,
                    themeMode = ThemeMode.DARK
                ),
                callbacks = callbacks
            )
        )
        shadowOf(Looper.getMainLooper()).idle()

        val root = controller.currentViewForTesting()!!
        val dragHandle = root.findViewWithTag<View>(OverlayPopupController.TAG_DRAG_HANDLE)
        assertNotNull(dragHandle)

        // Dispatch synthetic drag gesture on drag handle
        val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 200f, 300f, 0)
        val move = MotionEvent.obtain(0L, 40L, MotionEvent.ACTION_MOVE, 240f, 460f, 0)
        val up = MotionEvent.obtain(0L, 80L, MotionEvent.ACTION_UP, 240f, 460f, 0)

        dragHandle.dispatchTouchEvent(down)
        dragHandle.dispatchTouchEvent(move)
        dragHandle.dispatchTouchEvent(up)
        down.recycle()
        move.recycle()
        up.recycle()
        shadowOf(Looper.getMainLooper()).idle()

        val saved = savedPosition
        assertNotNull("Dragging handle should persist normalized popup position", saved)
        assertTrue(saved!!.first in 0f..1f)
        assertTrue(saved.second in 0f..1f)
        assertEquals("Dragging should never accidentally trigger Keep", null, keptId)

        // Now tapping Keep works cleanly after drag
        root.findViewWithTag<View>(OverlayPopupController.TAG_KEEP_BUTTON).performClick()
        shadowOf(Looper.getMainLooper()).runToEndOfTasks()
        assertEquals(55L, keptId)
        assertFalse(controller.isShowing())
    }

    // -------------------------------------------------------------------------
    // 5. Inline Custom Duration editor inside the same overlay
    // -------------------------------------------------------------------------
    @Test
    fun `timer panel toggles cleanly and custom timer opens inline editor inside same overlay without dismissing`() {
        val controller = OverlayPopupController(app, overlayPermissionCheck = { true })
        var selectedTimer: Pair<Long, Long>? = null

        var selectedIsCustom: Boolean? = null

        val callbacks = object : OverlayPopupController.Callbacks {
            override fun onKeep(mediaStoreId: Long) = Unit
            override fun onDelete(mediaStoreId: Long) = Unit
            override fun onSelectTimer(mediaStoreId: Long, durationMillis: Long, isCustomSelection: Boolean) {
                selectedTimer = mediaStoreId to durationMillis
                selectedIsCustom = isCustomSelection
            }
            override fun onPopupTimeout(mediaStoreId: Long) = Unit
            override fun onPopupManualDismiss(mediaStoreId: Long) = Unit
        }

        controller.showForScreenshot(
            entity = sampleEntity(88L),
            options = OverlayPopupDisplayOptions(defaultTimerMillis = TimerPresets.TWENTY_FOUR_HOURS_MILLIS),
            callbacks = callbacks
        )
        shadowOf(Looper.getMainLooper()).idle()

        val root = controller.currentViewForTesting()!!
        val timerBtn = root.findViewWithTag<View>(OverlayPopupController.TAG_TIMER_BUTTON)
        val timerPanel = root.findViewWithTag<View>(OverlayPopupController.TAG_TIMER_PANEL)
        val customPanel = root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_EDITOR_PANEL)
        val backBtn = root.findViewWithTag<View>(OverlayPopupController.TAG_TIMER_BACK_BUTTON)
        val customBtn = root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_TIMER_BUTTON)
        val customBackBtn = root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_BACK_BUTTON)
        val customConfirmBtn = root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_CONFIRM_BUTTON)
        val daysVal = root.findViewWithTag<android.widget.TextView>(OverlayPopupController.TAG_CUSTOM_DAYS_VALUE)
        val hoursVal = root.findViewWithTag<android.widget.TextView>(OverlayPopupController.TAG_CUSTOM_HOURS_VALUE)
        val minsVal = root.findViewWithTag<android.widget.TextView>(OverlayPopupController.TAG_CUSTOM_MINUTES_VALUE)
        val summaryView = root.findViewWithTag<android.widget.TextView>(OverlayPopupController.TAG_CUSTOM_DURATION_SUMMARY)

        // Open timer panel -> pauses countdown
        timerBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, timerPanel.visibility)
        assertEquals(View.GONE, customPanel.visibility)
        assertFalse(controller.isCountdownActive())

        // Tap Back to actions -> closes panel & resumes countdown
        backBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, timerPanel.visibility)
        assertTrue(controller.isCountdownActive())

        // Open Timer -> Custom… -> switches to inline Custom Duration editor inside same overlay
        timerBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        customBtn.performClick()
        shadowOf(Looper.getMainLooper()).runToEndOfTasks()

        assertTrue("Overlay must stay attached when opening Custom…", controller.isShowing())
        assertEquals(View.GONE, timerPanel.visibility)
        assertEquals(View.VISIBLE, customPanel.visibility)
        assertFalse("Countdown must stay paused inside inline custom editor", controller.isCountdownActive())
        assertEquals("1", daysVal.text.toString())
        assertEquals("0", hoursVal.text.toString())
        assertEquals("0", minsVal.text.toString())
        assertEquals("Expires in 1d", summaryView.text.toString())
        assertEquals(null, shadowOf(app).nextStartedActivity)

        // Back in custom editor returns to preset panel while keeping countdown paused
        customBackBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(controller.isShowing())
        assertEquals(View.GONE, customPanel.visibility)
        assertEquals(View.VISIBLE, timerPanel.visibility)
        assertFalse("Returning from custom editor to presets must keep countdown paused", controller.isCountdownActive())

        // Re-open Custom…, adjust steppers (1d + 2h + 15m), and confirm
        customBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val hoursPlus = root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_HOURS_PLUS)
        val minsPlus = root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_MINUTES_PLUS)
        hoursPlus.performClick()
        hoursPlus.performClick()
        repeat(3) { minsPlus.performClick() }
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("1", daysVal.text.toString())
        assertEquals("2", hoursVal.text.toString())
        assertEquals("15", minsVal.text.toString())
        assertEquals("Expires in 1d 2h 15m", summaryView.text.toString())

        customConfirmBtn.performClick()
        shadowOf(Looper.getMainLooper()).runToEndOfTasks()

        val expectedMillis = ((1L * 24L * 60L) + (2L * 60L) + 15L) * 60_000L
        assertEquals(88L to expectedMillis, selectedTimer)
        assertEquals(true, selectedIsCustom)
        assertFalse(controller.isShowing())
    }

    @Test
    fun `inline custom editor enforces stepper bounds, rejects zero duration, and initializes cleanly from defaults`() {
        assertEquals(Triple(0, 1, 0), OverlayPopupController.normalizeCustomTimerComponents(TimerPresets.ONE_HOUR_MILLIS))
        assertEquals(Triple(7, 0, 0), OverlayPopupController.normalizeCustomTimerComponents(TimerPresets.SEVEN_DAYS_MILLIS))
        assertEquals(Triple(0, 0, 15), OverlayPopupController.normalizeCustomTimerComponents(15L * 60_000L))
        assertEquals(Triple(0, 0, 5), OverlayPopupController.normalizeCustomTimerComponents(0L))
        assertEquals(Triple(90, 23, 55), OverlayPopupController.normalizeCustomTimerComponents(100L * 24L * 60L * 60_000L))
        assertEquals(null, OverlayPopupController.computeCustomDurationMillis(0, 0, 0))
        assertEquals(null, OverlayPopupController.computeCustomDurationMillis(-1, 0, 5))
        assertEquals(null, OverlayPopupController.computeCustomDurationMillis(91, 0, 0))

        val controller = OverlayPopupController(app, overlayPermissionCheck = { true })
        var selectedTimer: Long? = null
        var manualDismissId: Long? = null

        controller.showForScreenshot(
            entity = sampleEntity(99L),
            options = OverlayPopupDisplayOptions(defaultTimerMillis = 5L * 60_000L),
            callbacks = object : OverlayPopupController.Callbacks {
                override fun onKeep(mediaStoreId: Long) = Unit
                override fun onDelete(mediaStoreId: Long) = Unit
                override fun onSelectTimer(mediaStoreId: Long, durationMillis: Long, isCustomSelection: Boolean) {
                    selectedTimer = durationMillis
                }
                override fun onPopupTimeout(mediaStoreId: Long) = Unit
                override fun onPopupManualDismiss(mediaStoreId: Long) {
                    manualDismissId = mediaStoreId
                }
            }
        )
        shadowOf(Looper.getMainLooper()).idle()

        val root = controller.currentViewForTesting()!!
        root.findViewWithTag<View>(OverlayPopupController.TAG_TIMER_BUTTON).performClick()
        root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_TIMER_BUTTON).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val daysMinus = root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_DAYS_MINUS)
        val hoursMinus = root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_HOURS_MINUS)
        val minsMinus = root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_MINUTES_MINUS)
        val minsPlus = root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_MINUTES_PLUS)
        val minsVal = root.findViewWithTag<android.widget.TextView>(OverlayPopupController.TAG_CUSTOM_MINUTES_VALUE)
        val summaryView = root.findViewWithTag<android.widget.TextView>(OverlayPopupController.TAG_CUSTOM_DURATION_SUMMARY)
        val confirmBtn = root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_CONFIRM_BUTTON)

        // Initialized at 5m; decrement once -> 0d 0h 0m -> disabled & non-confirmable
        assertEquals("5", minsVal.text.toString())
        minsMinus.performClick()
        daysMinus.performClick()
        hoursMinus.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("0", minsVal.text.toString())
        assertFalse(confirmBtn.isEnabled)
        assertEquals("Select at least 1 minute", summaryView.text.toString())

        // Even programmatic click on disabled Set Timer must NOT confirm 0 or dismiss overlay
        confirmBtn.performClick()
        shadowOf(Looper.getMainLooper()).runToEndOfTasks()
        assertEquals(null, selectedTimer)
        assertTrue(controller.isShowing())

        // Increment back to 5m, verify cap at 55m
        repeat(15) { minsPlus.performClick() }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("55", minsVal.text.toString())
        assertTrue(confirmBtn.isEnabled)

        // Manual close button still triggers onPopupManualDismiss cleanly from inline editor
        root.findViewWithTag<View>(OverlayPopupController.TAG_CLOSE_BUTTON).performClick()
        shadowOf(Looper.getMainLooper()).runToEndOfTasks()
        assertEquals(99L, manualDismissId)
        assertEquals(null, selectedTimer)
        assertFalse(controller.isShowing())
    }

    private fun assertEquals(expected: Int, actual: Int, delta: Int) {
        assertTrue(
            "Expected $expected ± $delta, but was $actual",
            kotlin.math.abs(expected - actual) <= delta
        )
    }
}
