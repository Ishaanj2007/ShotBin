package com.ishaan.shotbin

import com.ishaan.shotbin.ReconciliationTrigger
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.domain.CaptureEligibilityEvaluator
import com.ishaan.shotbin.domain.CaptureEligibilityReason
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.DetectionWatermarkState
import com.ishaan.shotbin.domain.ScreenshotClassification
import com.ishaan.shotbin.domain.ScreenshotClassifier
import com.ishaan.shotbin.platform.CaptureEventContext
import com.ishaan.shotbin.platform.DetectionDiagnostics
import com.ishaan.shotbin.platform.DetectionEventType
import com.ishaan.shotbin.platform.ObserverScanOutcome
import com.ishaan.shotbin.platform.PopupDeliveryCoordinator
import com.ishaan.shotbin.platform.ScreenshotContentObserver
import com.ishaan.shotbin.platform.WorkManagerExpiryScheduler
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun `WorkManagerExpiryScheduler alternates trigger work names across slots so re-arm never self-cancels`() {
        val slot0 = WorkManagerExpiryScheduler.mediaTriggerWorkName(0)
        val slot1 = WorkManagerExpiryScheduler.mediaTriggerWorkName(1)
        val wrapped = WorkManagerExpiryScheduler.mediaTriggerWorkName(2)
        assertNotEquals(slot0, slot1)
        assertEquals(slot0, wrapped)
    }

    @Test
    fun `PopupDeliveryCoordinator prioritizes foreground host and notifies handoff on pause`() {
        val diagnostics = DetectionDiagnostics()
        val delivery = PopupDeliveryCoordinator(diagnostics)
        val handedOffIds = mutableListOf<Long>()
        delivery.onHostClearedWithoutDecision = { id -> handedOffIds.add(id) }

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
        assertTrue(
            delivery.showInForeground(
                entity = entity,
                queueTotal = 2,
                defaultTimerMillis = 3L * 3_600_000L,
                correlationId = "c1",
                timerChoicesMillis = listOf(6L * 3_600_000L, 42L * 3_600_000L, 15L * 86_400_000L),
                selectedPresetName = "Preset 2"
            )
        )
        assertNotNull(delivery.foregroundPopupState.value)
        assertEquals(501L, delivery.foregroundPopupState.value?.entity?.mediaStoreId)
        assertEquals(3L * 3_600_000L, delivery.foregroundPopupState.value?.defaultTimerMillis)
        assertEquals(listOf(6L * 3_600_000L, 42L * 3_600_000L, 15L * 86_400_000L), delivery.foregroundPopupState.value?.timerChoicesMillis)
        assertEquals("Preset 2", delivery.foregroundPopupState.value?.selectedPresetName)

        delivery.setForegroundResumed(false)
        assertNull(delivery.foregroundPopupState.value)
        assertEquals(listOf(501L), handedOffIds)
    }

    @Test
    fun `PopupDeliveryCoordinator prevents overlapping foreground popups and ignores stale dismiss`() {
        val diagnostics = DetectionDiagnostics()
        val delivery = PopupDeliveryCoordinator(diagnostics)
        delivery.setForegroundResumed(true)

        val first = ScreenshotEntity(
            mediaStoreId = 601L,
            contentUri = "content://media/external/images/media/601",
            displayName = "Screenshot_601.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = 1_700_000_000_000L,
            detectedAtMillis = 1_700_000_000_000L
        )
        val second = first.copy(mediaStoreId = 602L, contentUri = "content://media/external/images/media/602")

        assertTrue(delivery.showInForeground(first, queueTotal = 2, defaultTimerMillis = 3_600_000L, correlationId = "c1"))
        assertFalse(delivery.showInForeground(second, queueTotal = 2, defaultTimerMillis = 3_600_000L, correlationId = "c2"))
        assertEquals(601L, delivery.foregroundPopupState.value?.entity?.mediaStoreId)

        // Stale dismiss for another ID must not clear active foreground popup
        delivery.dismissForegroundIfShowing(602L)
        assertTrue(delivery.isForegroundShowing())
        assertEquals(601L, delivery.foregroundPopupState.value?.entity?.mediaStoreId)

        delivery.dismissForegroundIfShowing(601L)
        assertFalse(delivery.isForegroundShowing())
        assertNull(delivery.foregroundPopupState.value)
    }

    @Test
    fun `CaptureEligibilityEvaluator excludes historical screenshots and allows recent WorkManager recovery`() {
        val now = 1_700_000_000_000L
        val watermark = DetectionWatermarkState(
            baselineCompleted = true,
            lastSuccessfulScanMillis = now - 60_000L,
            highestKnownMediaStoreId = 100L
        )
        val historical = DetectedScreenshot(
            mediaStoreId = 50L,
            contentUri = "content://media/external/images/media/50",
            displayName = "Screenshot_50.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = now - 86_400_000L,
            sizeBytes = 1024L
        )
        val recent = DetectedScreenshot(
            mediaStoreId = 105L,
            contentUri = "content://media/external/images/media/105",
            displayName = "Screenshot_105.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = now - 10_000L,
            sizeBytes = 1024L
        )

        val historicalResult = CaptureEligibilityEvaluator.evaluate(
            candidate = historical,
            trigger = ReconciliationTrigger.WORK_MANAGER,
            watermark = watermark,
            nowMillis = now,
            captureContext = null
        )
        assertFalse(historicalResult.eligibleForPopup)

        val recentResult = CaptureEligibilityEvaluator.evaluate(
            candidate = recent,
            trigger = ReconciliationTrigger.WORK_MANAGER,
            watermark = watermark,
            nowMillis = now,
            captureContext = null
        )
        assertTrue(recentResult.eligibleForPopup)
        assertEquals(CaptureEligibilityReason.ELIGIBLE_RECENT_RECOVERY, recentResult.reason)
    }

    @Test
    fun `ScreenshotContentObserver does not suppress pending items and wakes retry immediately on completion signal`() = runBlocking {
        val diagnostics = DetectionDiagnostics()
        var now = 1_780_000_000_000L
        var isPending = true
        val attempts = mutableListOf<Int>()
        val firstAttemptDone = CompletableDeferred<Unit>()
        val resolvedDone = CompletableDeferred<Unit>()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        val observer = ScreenshotContentObserver(
            context = null,
            scope = testScope,
            diagnostics = diagnostics,
            pendingBackoffMillis = listOf(5_000L, 10_000L),
            clockMillis = { now },
            onItemMediaChanged = { ctx ->
                attempts.add(ctx.attemptNumber)
                if (isPending) {
                    if (!firstAttemptDone.isCompleted) firstAttemptDone.complete(Unit)
                    ObserverScanOutcome(
                        hasPendingRecords = true,
                        newMatchesCount = 0,
                        mediaAccessAvailable = true,
                        pendingMediaIds = setOf(19927L)
                    )
                } else {
                    if (!resolvedDone.isCompleted) resolvedDone.complete(Unit)
                    ObserverScanOutcome(
                        hasPendingRecords = false,
                        newMatchesCount = 1,
                        mediaAccessAvailable = true,
                        resolvedMediaIds = setOf(19927L)
                    )
                }
            }
        )

        observer.onItemChangedForTest(19927L, volumeName = "external_primary")
        withTimeout(2_000L) { firstAttemptDone.await() }

        // Simulate MediaStore publishing IS_PENDING=0 while retry is sleeping on 5_000ms backoff
        now += 9_445L
        isPending = false
        observer.onItemChangedForTest(19927L, volumeName = "external_primary")
        withTimeout(2_000L) { resolvedDone.await() }
        observer.stop()
        testScope.cancel()

        assertEquals(listOf(1, 2), attempts)
        val events = diagnostics.snapshot()
        assertTrue(events.any { it.type == DetectionEventType.OBSERVER_EVENT_RECEIVED && it.detail.contains("skippedRecent=false") })
        assertTrue(events.any { it.type == DetectionEventType.CAPTURE_RETRY_WOKEN })
        assertTrue(events.any { it.type == DetectionEventType.CAPTURE_BECAME_VISIBLE })
    }

    @Test
    fun `ScreenshotContentObserver stop is idempotent when never started`() {
        val diagnostics = DetectionDiagnostics()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val observer = ScreenshotContentObserver(
            context = null,
            scope = testScope,
            diagnostics = diagnostics
        )
        assertFalse(observer.isRegistered())
        observer.start()
        assertFalse(observer.isRegistered())
        observer.stop()
        observer.stop()
        assertFalse(observer.isRegistered())
        testScope.cancel()
    }
}
