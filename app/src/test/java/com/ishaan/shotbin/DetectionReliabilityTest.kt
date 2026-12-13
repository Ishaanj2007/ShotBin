package com.ishaan.shotbin

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.domain.CaptureEligibilityEvaluator
import com.ishaan.shotbin.domain.CaptureEligibilityReason
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.DetectionWatermarkState
import com.ishaan.shotbin.domain.FolderMatcher
import com.ishaan.shotbin.platform.CaptureEventContext
import com.ishaan.shotbin.platform.DetectionDiagnostics
import com.ishaan.shotbin.platform.DetectionEventType
import com.ishaan.shotbin.platform.ObserverScanOutcome
import com.ishaan.shotbin.platform.ScreenshotContentObserver
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DetectionReliabilityTest {

    private lateinit var app: Application
    private lateinit var diagnostics: DetectionDiagnostics
    private val baseNow = 1_780_000_000_000L

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        diagnostics = DetectionDiagnostics()
    }

    private fun candidate(
        id: Long,
        dateAddedMillis: Long = baseNow,
        relativePath: String = "Pictures/Screenshots/"
    ) = DetectedScreenshot(
        mediaStoreId = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "Screenshot_$id.png",
        relativePath = relativePath,
        sizeBytes = 240_000L,
        dateAddedMillis = dateAddedMillis
    )

    // -------------------------------------------------------------------------
    // 1. Baseline & trigger eligibility separation
    // -------------------------------------------------------------------------
    @Test
    fun `before baseline completes no trigger queues popups for historical screenshots`() {
        val noBaseline = DetectionWatermarkState(
            baselineCompleted = false,
            lastSuccessfulScanMillis = 0L,
            highestKnownMediaStoreId = 0L
        )

        for (trigger in ReconciliationTrigger.entries) {
            val decision = CaptureEligibilityEvaluator.evaluate(
                candidate = candidate(id = 10L, dateAddedMillis = baseNow),
                trigger = trigger,
                watermark = noBaseline,
                nowMillis = baseNow
            )
            assertFalse("Trigger $trigger must not queue popups before baseline", decision.eligibleForPopup)
            assertEquals(CaptureEligibilityReason.BASELINE_NOT_ESTABLISHED, decision.reason)
        }
    }

    @Test
    fun `startup and manual scans track missing files without triggering popup storms`() {
        val watermark = DetectionWatermarkState(
            baselineCompleted = true,
            lastSuccessfulScanMillis = baseNow - 60_000L,
            highestKnownMediaStoreId = 100L
        )
        val fresh = candidate(id = 105L, dateAddedMillis = baseNow - 5_000L)

        val startup = CaptureEligibilityEvaluator.evaluate(fresh, ReconciliationTrigger.STARTUP, watermark, baseNow)
        val manual = CaptureEligibilityEvaluator.evaluate(fresh, ReconciliationTrigger.MANUAL_SCAN, watermark, baseNow)

        assertFalse(startup.eligibleForPopup)
        assertEquals(CaptureEligibilityReason.NON_LIVE_TRIGGER, startup.reason)
        assertFalse(manual.eligibleForPopup)
        assertEquals(CaptureEligibilityReason.NON_LIVE_TRIGGER, manual.reason)
    }

    @Test
    fun `observer event and observer retry both preserve popup eligibility for delayed IS_PENDING captures`() {
        val watermark = DetectionWatermarkState(
            baselineCompleted = true,
            lastSuccessfulScanMillis = baseNow - 30_000L,
            highestKnownMediaStoreId = 500L
        )
        val ctx = CaptureEventContext(
            correlationId = "cap-1",
            firstEventTimeMillis = baseNow - 12_000L,
            latestEventTimeMillis = baseNow - 12_000L,
            targetMediaStoreIds = setOf(501L),
            attemptNumber = 4,
            isRetry = true
        )
        // Screenshot timestamp was recorded 12s ago when IS_PENDING started, now resolved on retry #4
        val delayedShot = candidate(id = 501L, dateAddedMillis = baseNow - 12_000L)

        val retryDecision = CaptureEligibilityEvaluator.evaluate(
            candidate = delayedShot,
            trigger = ReconciliationTrigger.OBSERVER_RETRY,
            watermark = watermark,
            nowMillis = baseNow,
            captureContext = ctx
        )
        assertTrue(retryDecision.eligibleForPopup)
        assertEquals(CaptureEligibilityReason.ELIGIBLE_CORRELATED_ITEM_URI, retryDecision.reason)

        // Also works even when observer only received collection URI (no item ID) and timestamp is 3 minutes old
        val collectionCtx = CaptureEventContext(
            correlationId = "cap-2",
            firstEventTimeMillis = baseNow - 180_000L,
            latestEventTimeMillis = baseNow - 10_000L,
            targetMediaStoreIds = emptySet(),
            hasCollectionEvent = true,
            attemptNumber = 3,
            isRetry = true
        )
        val delayedCollectionShot = candidate(id = 502L, dateAddedMillis = baseNow - 180_000L)
        val collectionDecision = CaptureEligibilityEvaluator.evaluate(
            candidate = delayedCollectionShot,
            trigger = ReconciliationTrigger.OBSERVER_RETRY,
            watermark = watermark,
            nowMillis = baseNow,
            captureContext = collectionCtx
        )
        assertTrue(collectionDecision.eligibleForPopup)
        assertEquals(CaptureEligibilityReason.ELIGIBLE_POST_BASELINE_OBSERVER, collectionDecision.reason)
    }

    @Test
    fun `app foreground and work manager recover recent post-baseline captures without replaying old files`() {
        val watermark = DetectionWatermarkState(
            baselineCompleted = true,
            lastSuccessfulScanMillis = baseNow - 10L * 60_000L,
            highestKnownMediaStoreId = 1_000L
        )
        val recentMissed = candidate(id = 1_001L, dateAddedMillis = baseNow - 4L * 60_000L)
        val oldHistorical = candidate(id = 950L, dateAddedMillis = baseNow - 60L * 60_000L)

        val fgRecent = CaptureEligibilityEvaluator.evaluate(recentMissed, ReconciliationTrigger.APP_FOREGROUND, watermark, baseNow)
        val wmRecent = CaptureEligibilityEvaluator.evaluate(recentMissed, ReconciliationTrigger.WORK_MANAGER, watermark, baseNow)
        val fgOld = CaptureEligibilityEvaluator.evaluate(oldHistorical, ReconciliationTrigger.APP_FOREGROUND, watermark, baseNow)
        val wmOld = CaptureEligibilityEvaluator.evaluate(oldHistorical, ReconciliationTrigger.WORK_MANAGER, watermark, baseNow)

        assertTrue(fgRecent.eligibleForPopup)
        assertEquals(CaptureEligibilityReason.ELIGIBLE_RECENT_RECOVERY, fgRecent.reason)
        assertTrue(wmRecent.eligibleForPopup)
        assertEquals(CaptureEligibilityReason.ELIGIBLE_RECENT_RECOVERY, wmRecent.reason)

        assertFalse(fgOld.eligibleForPopup)
        assertEquals(CaptureEligibilityReason.MISSED_ELIGIBILITY_WINDOW, fgOld.reason)
        assertFalse(wmOld.eligibleForPopup)
        assertEquals(CaptureEligibilityReason.MISSED_ELIGIBILITY_WINDOW, wmOld.reason)
    }

    @Test
    fun `newly captured screenshot in custom path follows identical live capture eligibility rules`() {
        val watermark = DetectionWatermarkState(
            baselineCompleted = true,
            lastSuccessfulScanMillis = baseNow - 60_000L,
            highestKnownMediaStoreId = 200L
        )
        val customShot = candidate(
            id = 201L,
            dateAddedMillis = baseNow - 2_000L,
            relativePath = "Pictures/MyCustomShots/Sub/"
        )
        val live = CaptureEligibilityEvaluator.evaluate(
            candidate = customShot,
            trigger = ReconciliationTrigger.OBSERVER_EVENT,
            watermark = watermark,
            nowMillis = baseNow
        )
        val manual = CaptureEligibilityEvaluator.evaluate(
            candidate = customShot,
            trigger = ReconciliationTrigger.MANUAL_SCAN,
            watermark = watermark,
            nowMillis = baseNow
        )
        assertTrue(live.eligibleForPopup)
        assertFalse(manual.eligibleForPopup)
    }

    // -------------------------------------------------------------------------
    // 2. Observer burst resilience, context preservation, queryFailed & permission checks
    // -------------------------------------------------------------------------
    @Test
    fun `observer preserves unresolved item IDs across overlapping bursts without dropping earlier captures`() = runTest {
        val seenAttemptsById = linkedMapOf<Long, MutableList<String>>()
        val resolvedOrder = mutableListOf<Long>()
        val id500Attempts = AtomicInteger(0)

        val observer = ScreenshotContentObserver(
            context = app,
            scope = this,
            diagnostics = diagnostics,
            debounceDelayMillis = 200L,
            pendingBackoffMillis = listOf(500L, 1_000L, 2_000L),
            maxRetryDurationMillis = 10_000L,
            clockMillis = { baseNow }
        ) { ctx ->
            val id = ctx.targetMediaStoreIds.single()
            seenAttemptsById.getOrPut(id) { mutableListOf() }.add(ctx.correlationId)

            if (id == 500L && id500Attempts.incrementAndGet() == 1) {
                // First capture (500) is still IS_PENDING
                ObserverScanOutcome(
                    hasPendingRecords = true,
                    newMatchesCount = 0,
                    mediaAccessAvailable = true,
                    pendingMediaIds = setOf(500L)
                )
            } else {
                resolvedOrder.add(id)
                ObserverScanOutcome(
                    hasPendingRecords = false,
                    newMatchesCount = 1,
                    mediaAccessAvailable = true,
                    resolvedMediaIds = setOf(id)
                )
            }
        }

        // Capture #1 arrives -> starts immediately with 0ms debounce (attempt 1: pending)
        observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/500"))
        runCurrent()
        assertEquals(1, seenAttemptsById[500L]?.size)

        // Capture #2 arrives during retry sleep for Capture #1 -> resolves IMMEDIATELY without waiting for 500
        advanceTimeBy(150L)
        observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/501"))
        runCurrent()
        assertEquals(listOf(501L), resolvedOrder)

        // Capture #1 retry completes on schedule without being dropped by 501
        advanceTimeBy(400L)
        assertEquals(listOf(501L, 500L), resolvedOrder)
        assertEquals(2, seenAttemptsById[500L]?.size)
        assertEquals(
            "Correlation ID preserved across retries for 500",
            seenAttemptsById[500L]!![0],
            seenAttemptsById[500L]!![1]
        )
        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.CAPTURE_BECAME_VISIBLE })

        // Stops cleanly after all IDs resolve
        advanceTimeBy(15_000L)
        assertEquals(2, seenAttemptsById[500L]?.size)
        assertEquals(1, seenAttemptsById[501L]?.size)
    }

    @Test
    fun `observer treats queryFailed as transient error instead of empty result and retries boundedly`() = runTest {
        val attempts = AtomicInteger(0)
        val seenTargets = mutableListOf<Set<Long>>()

        val observer = ScreenshotContentObserver(
            context = app,
            scope = this,
            diagnostics = diagnostics,
            debounceDelayMillis = 200L,
            pendingBackoffMillis = listOf(400L, 800L),
            maxRetryDurationMillis = 5_000L,
            clockMillis = { baseNow }
        ) { ctx ->
            seenTargets.add(ctx.targetMediaStoreIds)
            val n = attempts.incrementAndGet()
            if (n == 1) {
                ObserverScanOutcome(
                    hasPendingRecords = false,
                    newMatchesCount = 0,
                    mediaAccessAvailable = true,
                    queryFailed = true
                )
            } else {
                ObserverScanOutcome(
                    hasPendingRecords = false,
                    newMatchesCount = 1,
                    mediaAccessAvailable = true,
                    resolvedMediaIds = setOf(888L)
                )
            }
        }

        observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/888"))
        advanceTimeBy(2_000L)

        assertEquals(2, attempts.get())
        assertEquals(setOf(888L), seenTargets[0])
        assertEquals(setOf(888L), seenTargets[1])
        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.CAPTURE_RETRY_SCHEDULED })
    }

    @Test
    fun `observer checks mediaAccessCheck before each retry and stops immediately when revoked`() = runTest {
        val hasAccess = AtomicBoolean(true)
        val attempts = AtomicInteger(0)

        val observer = ScreenshotContentObserver(
            context = app,
            scope = this,
            diagnostics = diagnostics,
            debounceDelayMillis = 200L,
            pendingBackoffMillis = listOf(500L, 1_000L, 2_000L),
            maxRetryDurationMillis = 10_000L,
            clockMillis = { baseNow },
            mediaAccessCheck = { hasAccess.get() }
        ) {
            attempts.incrementAndGet()
            ObserverScanOutcome(
                hasPendingRecords = true,
                newMatchesCount = 0,
                mediaAccessAvailable = true,
                pendingMediaIds = setOf(901L)
            )
        }

        observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/901"))
        advanceTimeBy(250L)
        assertEquals(1, attempts.get())

        // Revoke permission while waiting for retry
        hasAccess.set(false)
        advanceTimeBy(15_000L)

        // Zero additional scans executed after permission revoked
        assertEquals(1, attempts.get())
    }

    @Test
    fun `diagnostic events retain correlation IDs and never leak private filenames or content URIs`() = runTest {
        val observer = ScreenshotContentObserver(
            context = app,
            scope = this,
            diagnostics = diagnostics,
            debounceDelayMillis = 150L,
            clockMillis = { baseNow }
        ) {
            ObserverScanOutcome(
                hasPendingRecords = false,
                newMatchesCount = 1,
                mediaAccessAvailable = true,
                resolvedMediaIds = setOf(444L)
            )
        }

        observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/444"))
        advanceTimeBy(500L)

        val events = diagnostics.snapshot()
        assertTrue(events.isNotEmpty())
        assertTrue(events.any { it.type == DetectionEventType.CAPTURE_EVENT_CORRELATED })
        assertNotNull(events.first { it.type == DetectionEventType.OBSERVER_EVENT_RECEIVED }.correlationId)
        assertTrue(events.none { it.detail.contains("content://") || it.detail.contains(".png") || it.detail.contains(".jpg") })
    }

    @Test
    fun `observer start records OBSERVER_REGISTERED, prevents duplicates, and stops cleanly`() = runTest {
        val observer = ScreenshotContentObserver(
            context = app,
            scope = this,
            diagnostics = diagnostics
        )
        observer.start()
        observer.start()
        assertTrue(observer.isRegistered())
        assertEquals(1, diagnostics.snapshot().count { it.type == DetectionEventType.OBSERVER_REGISTERED })
        observer.stop()
        assertFalse(observer.isRegistered())
    }

    @Test
    fun `collection fallback wakes retry sleep immediately when new MediaStore signal arrives`() = runTest {
        val attempts = AtomicInteger(0)
        val observer = ScreenshotContentObserver(
            context = app,
            scope = this,
            diagnostics = diagnostics,
            debounceDelayMillis = 50L,
            pendingBackoffMillis = listOf(5_000L, 5_000L),
            maxRetryDurationMillis = 15_000L,
            clockMillis = { baseNow }
        ) {
            val n = attempts.incrementAndGet()
            if (n == 1) {
                ObserverScanOutcome(hasPendingRecords = true, newMatchesCount = 0, mediaAccessAvailable = true)
            } else {
                ObserverScanOutcome(hasPendingRecords = false, newMatchesCount = 1, mediaAccessAvailable = true)
            }
        }

        observer.onMediaStoreChanged(null)
        advanceTimeBy(100L)
        assertEquals(1, attempts.get())

        // Fire a second collection event well before the 5,000ms backoff expires
        observer.onMediaStoreChanged(null)
        advanceTimeBy(100L)
        assertEquals(2, attempts.get())
    }

    @Test
    fun `observer records PERMISSION_CHANGED when mediaAccessCheck denies access`() = runTest {
        val observer = ScreenshotContentObserver(
            context = app,
            scope = this,
            diagnostics = diagnostics,
            mediaAccessCheck = { false }
        ) {
            ObserverScanOutcome(hasPendingRecords = false, newMatchesCount = 0, mediaAccessAvailable = false)
        }

        observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/777"))
        advanceTimeBy(100L)

        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.PERMISSION_CHANGED && it.isError })
    }

    @Test
    fun `FolderMatcher distinguishes excluded camera paths from OEM staging paths`() {
        assertTrue(FolderMatcher.isExcludedCameraPath("DCIM/Camera/"))
        assertTrue(FolderMatcher.isExcludedCameraPath("Pictures/Camera/Burst"))
        assertFalse(FolderMatcher.isExcludedCameraPath("Pictures/.pending-173-shot.png"))
        assertFalse(FolderMatcher.isExcludedCameraPath("Pictures/Screenshots/"))
    }

    @Test
    fun `item retry limit logs RETRY_LIMIT_REACHED and subsequent new signal still processes`() = runTest {
        val attempts = AtomicInteger(0)
        val observer = ScreenshotContentObserver(
            context = app,
            scope = this,
            diagnostics = diagnostics,
            pendingBackoffMillis = listOf(100L),
            maxRetryDurationMillis = 150L,
            clockMillis = { baseNow }
        ) {
            val n = attempts.incrementAndGet()
            if (n <= 2) {
                ObserverScanOutcome(hasPendingRecords = true, newMatchesCount = 0, mediaAccessAvailable = true, pendingMediaIds = setOf(888L))
            } else {
                ObserverScanOutcome(hasPendingRecords = false, newMatchesCount = 1, mediaAccessAvailable = true, resolvedMediaIds = setOf(888L))
            }
        }

        observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/888"))
        advanceTimeBy(500L)
        assertEquals(2, attempts.get())
        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.RETRY_LIMIT_REACHED })

        // Subsequent new event for the same item after retry limit still succeeds
        observer.onMediaStoreChanged(Uri.parse("content://media/external_primary/images/media/888"))
        advanceTimeBy(50L)
        assertEquals(3, attempts.get())
    }
}
