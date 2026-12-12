package com.ishaan.shotbin

import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.domain.ScreenshotClassification
import com.ishaan.shotbin.domain.ScreenshotClassifier
import com.ishaan.shotbin.platform.DetectionDiagnostics
import com.ishaan.shotbin.platform.DetectionSignalCoordinator
import com.ishaan.shotbin.platform.PopupDeliveryCoordinator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class DetectionArchitectureUnitTest {

    @Test
    fun `ScreenshotClassifier handles OEM folders, casing, camera exclusion, pending, and zero-byte`() {
        assertTrue(
            ScreenshotClassifier.classify("Pictures/Screenshots/", "IMG_001.png")
                is ScreenshotClassification.Match
        )
        assertTrue(
            ScreenshotClassifier.classify("DCIM/Screenshots/", "shot.jpg")
                is ScreenshotClassification.Match
        )
        assertTrue(
            ScreenshotClassifier.classify("MIUI/Screenshots/", "screen.png")
                is ScreenshotClassification.Match
        )
        assertTrue(
            ScreenshotClassifier.classify("Pictures/Other/", "SCREENSHOT_2026.PNG")
                is ScreenshotClassification.Match
        )
        assertTrue(
            ScreenshotClassifier.classify("DCIM/Camera/", "IMG_2026.jpg")
                is ScreenshotClassification.Rejected
        )
        assertTrue(
            ScreenshotClassifier.classify(
                "DCIM/Camera/",
                "IMG_2026.jpg",
                customFolders = setOf("DCIM/Camera")
            ) is ScreenshotClassification.Match
        )
        assertTrue(
            ScreenshotClassifier.classify("Pictures/Screenshots/", "shot.png", isPending = true)
                is ScreenshotClassification.Pending
        )
        assertTrue(
            ScreenshotClassifier.classify("Pictures/Screenshots/", "shot.png", sizeBytes = 0L)
                is ScreenshotClassification.Pending
        )
        assertTrue(
            ScreenshotClassifier.classify("Pictures/Screenshots/", "shot.png", isTrashed = true)
                is ScreenshotClassification.Rejected
        )
    }

    @Test
    fun `DetectionSignalCoordinator coalesces bursts and runs follow-up when signal arrives mid-reconcile`() = runTest {
        val diagnostics = DetectionDiagnostics()
        val reconcileCount = AtomicInteger(0)
        val firstStarted = CompletableDeferred<Unit>()
        val allowFirstFinish = CompletableDeferred<Unit>()

        val coordinator = DetectionSignalCoordinator(
            scope = this,
            diagnostics = diagnostics,
            debounceMillis = 100L
        ) {
            val count = reconcileCount.incrementAndGet()
            if (count == 1) {
                firstStarted.complete(Unit)
                allowFirstFinish.await()
            }
        }

        // Burst of 3 signals coalesced into 1st reconcile
        coordinator.submitSignal("external_primary", null)
        coordinator.submitSignal("external_primary", null)
        coordinator.submitSignal("external_primary", null)
        advanceTimeBy(120L)
        firstStarted.await()
        assertEquals(1, reconcileCount.get())

        // Signal arriving during 1st reconcile triggers follow-up pass
        coordinator.submitSignal("external_primary", null)
        allowFirstFinish.complete(Unit)
        advanceUntilIdle()

        assertEquals(2, reconcileCount.get())
        coordinator.cancel()
    }

    @Test
    fun `PopupDeliveryCoordinator prioritizes foreground host and clears safely on pause`() {
        val diagnostics = DetectionDiagnostics()
        val delivery = PopupDeliveryCoordinator(diagnostics)
        val entity = ScreenshotEntity(
            mediaStoreId = 501L,
            contentUri = "content://media/external/images/media/501",
            displayName = "Screenshot_501.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = 1_700_000_000_000L,
            detectedAtMillis = 1_700_000_000_000L
        )

        assertFalse(delivery.showInForeground(entity, queueTotal = 1, defaultTimerMillis = 3_600_000L, correlationId = "c1"))

        delivery.setForegroundResumed(true)
        assertTrue(delivery.showInForeground(entity, queueTotal = 2, defaultTimerMillis = 3_600_000L, correlationId = "c1"))
        assertNotNull(delivery.foregroundPopupState.value)
        assertEquals(501L, delivery.foregroundPopupState.value?.entity?.mediaStoreId)

        delivery.setForegroundResumed(false)
        assertNull(delivery.foregroundPopupState.value)
    }
}
