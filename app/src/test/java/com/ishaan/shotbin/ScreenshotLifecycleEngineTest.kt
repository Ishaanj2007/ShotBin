package com.ishaan.shotbin

import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.DetectionResult
import com.ishaan.shotbin.domain.ExpiryEvaluationResult
import com.ishaan.shotbin.domain.ExpiryScheduler
import com.ishaan.shotbin.domain.NotificationCleaner
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.domain.ScreenshotStore
import com.ishaan.shotbin.domain.ShotBinClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotLifecycleEngineTest {

    private class FakeClock(var currentMillis: Long) : ShotBinClock {
        override fun nowMillis(): Long = currentMillis
    }

    private class FakeScheduler : ExpiryScheduler {
        val scheduledExpiries = mutableMapOf<Long, Long>()
        val cancelledIds = mutableListOf<Long>()

        override fun scheduleExpiry(mediaStoreId: Long, triggerAtMillis: Long) {
            scheduledExpiries[mediaStoreId] = triggerAtMillis
        }

        override fun scheduleDeletionRetry(mediaStoreId: Long, delayMillis: Long) = Unit

        override fun cancelForItem(mediaStoreId: Long) {
            scheduledExpiries.remove(mediaStoreId)
            cancelledIds.add(mediaStoreId)
        }
    }

    private class FakeNotificationCleaner : NotificationCleaner {
        val dismissedIds = mutableListOf<Long>()
        override fun dismissNotification(mediaStoreId: Long) {
            dismissedIds.add(mediaStoreId)
        }
    }

    private class InMemoryScreenshotStore : ScreenshotStore {
        private val items = MutableStateFlow<Map<Long, ScreenshotEntity>>(emptyMap())

        override fun observePending(): Flow<List<ScreenshotEntity>> = items.map { map ->
            map.values.filter {
                it.lifecycleState == LifecycleState.PENDING_DECISION ||
                    it.lifecycleState == LifecycleState.TIMED
            }
        }

        override fun observeKept(): Flow<List<ScreenshotEntity>> = items.map { map ->
            map.values.filter { it.lifecycleState == LifecycleState.KEPT }
        }

        override fun observeDeleted(): Flow<List<ScreenshotEntity>> = items.map { map ->
            map.values.filter {
                it.lifecycleState == LifecycleState.IN_APP_TRASH ||
                    (it.lifecycleState == LifecycleState.DELETED &&
                        it.deletionState == DeletionState.TRASHED_RECOVERABLE)
            }
        }

        override suspend fun getById(mediaStoreId: Long): ScreenshotEntity? =
            items.value[mediaStoreId]

        override suspend fun getByIds(ids: List<Long>): List<ScreenshotEntity> =
            ids.mapNotNull { items.value[it] }

        override suspend fun getAllTimed(): List<ScreenshotEntity> =
            items.value.values.filter { it.lifecycleState == LifecycleState.TIMED }

        override suspend fun getAllInAppTrash(): List<ScreenshotEntity> =
            items.value.values.filter { it.lifecycleState == LifecycleState.IN_APP_TRASH }

        override suspend fun getAllActive(): List<ScreenshotEntity> =
            items.value.values.filter {
                it.lifecycleState in setOf(
                    LifecycleState.PENDING_DECISION,
                    LifecycleState.TIMED,
                    LifecycleState.KEPT,
                    LifecycleState.IN_APP_TRASH,
                    LifecycleState.EXPIRED
                )
            }

        override suspend fun insertIfAbsent(entity: ScreenshotEntity): Boolean {
            if (entity.mediaStoreId in items.value) return false
            items.value = items.value + (entity.mediaStoreId to entity)
            return true
        }

        override suspend fun update(entity: ScreenshotEntity): Int {
            if (entity.mediaStoreId !in items.value) return 0
            items.value = items.value + (entity.mediaStoreId to entity)
            return 1
        }
    }

    private fun sampleCandidate(id: Long = 101L) = DetectedScreenshot(
        mediaStoreId = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "Screenshot_$id.png",
        relativePath = "Pictures/Screenshots/",
        sizeBytes = 250_000L,
        dateAddedMillis = 1_700_000_000_000L
    )

    @Test
    fun `popup timeout permanently keeps screenshot and cancels any expiry timer`() = runTest {
        val store = InMemoryScreenshotStore()
        val scheduler = FakeScheduler()
        val cleaner = FakeNotificationCleaner()
        val clock = FakeClock(1_000_000L)
        val engine = ScreenshotLifecycleEngine(store, scheduler, cleaner, clock)

        engine.onNewScreenshotDetected(sampleCandidate(1L))
        engine.assignTimer(1L, TimerPresets.ONE_HOUR_MILLIS, isCustomOverride = false)
        assertTrue(scheduler.scheduledExpiries.containsKey(1L))

        val kept = engine.onPopupTimeout(1L)
        assertEquals(LifecycleState.KEPT, kept?.lifecycleState)
        assertNull(kept?.expiresAtMillis)
        assertFalse(scheduler.scheduledExpiries.containsKey(1L))
        assertTrue(1L in scheduler.cancelledIds)
    }

    @Test
    fun `manual popup and notification dismissals permanently keep screenshot`() = runTest {
        val store = InMemoryScreenshotStore()
        val scheduler = FakeScheduler()
        val cleaner = FakeNotificationCleaner()
        val clock = FakeClock(1_000_000L)
        val engine = ScreenshotLifecycleEngine(store, scheduler, cleaner, clock)

        engine.onNewScreenshotDetected(sampleCandidate(2L))
        assertEquals(LifecycleState.KEPT, engine.onPopupDismissed(2L)?.lifecycleState)

        engine.onNewScreenshotDetected(sampleCandidate(3L))
        engine.assignTimer(3L, TimerPresets.TWENTY_FOUR_HOURS_MILLIS, isCustomOverride = false)
        val kept = engine.onNotificationDismissed(3L)
        assertEquals(LifecycleState.KEPT, kept?.lifecycleState)
        assertNull(kept?.expiresAtMillis)
        assertFalse(scheduler.scheduledExpiries.containsKey(3L))
        assertTrue(3L in cleaner.dismissedIds)
    }

    @Test
    fun `kept and restored screenshots are immune to stale or delayed expiry jobs`() = runTest {
        val store = InMemoryScreenshotStore()
        val scheduler = FakeScheduler()
        val cleaner = FakeNotificationCleaner()
        val clock = FakeClock(1_000_000L)
        val engine = ScreenshotLifecycleEngine(store, scheduler, cleaner, clock)

        // Kept screenshot immunity
        engine.onNewScreenshotDetected(sampleCandidate(4L))
        engine.assignTimer(4L, TimerPresets.ONE_HOUR_MILLIS, isCustomOverride = false)
        engine.markKept(4L)

        clock.currentMillis += TimerPresets.SEVEN_DAYS_MILLIS
        val keptEval = engine.evaluateExpiry(4L)
        assertTrue(keptEval is ExpiryEvaluationResult.Ignored)
        assertEquals(LifecycleState.KEPT, store.getById(4L)?.lifecycleState)

        // Restored screenshot immunity: timed -> Deleted queue -> Restored to Pending
        engine.onNewScreenshotDetected(sampleCandidate(40L))
        engine.assignTimer(40L, TimerPresets.ONE_HOUR_MILLIS, isCustomOverride = false)
        engine.moveToInAppTrash(40L)
        val restored = engine.restoreFromInAppTrash(40L)
        assertEquals(LifecycleState.PENDING_DECISION, restored?.lifecycleState)
        assertNull(restored?.expiresAtMillis)
        assertNull(restored?.trashedAtMillis)
        assertNull(restored?.purgeAtMillis)

        clock.currentMillis += TimerPresets.SEVEN_DAYS_MILLIS
        val restoredEval = engine.evaluateExpiry(40L)
        assertTrue(restoredEval is ExpiryEvaluationResult.Ignored)
        assertEquals(LifecycleState.PENDING_DECISION, store.getById(40L)?.lifecycleState)
    }

    @Test
    fun `timer persists absolute timestamp across restart and expires cleanly into IN_APP_TRASH`() = runTest {
        val sharedStore = InMemoryScreenshotStore()
        val scheduler1 = FakeScheduler()
        val cleaner1 = FakeNotificationCleaner()
        val clock = FakeClock(5_000_000L)

        val engineBeforeRestart = ScreenshotLifecycleEngine(sharedStore, scheduler1, cleaner1, clock)
        engineBeforeRestart.onNewScreenshotDetected(sampleCandidate(5L), popupPresentedAtMillis = 5_000_000L)
        clock.currentMillis = 5_003_000L
        val timed = engineBeforeRestart.assignTimer(5L, TimerPresets.ONE_HOUR_MILLIS, isCustomOverride = false)
        assertEquals(5_000_000L + TimerPresets.ONE_HOUR_MILLIS, timed?.expiresAtMillis)

        val scheduler2 = FakeScheduler()
        val engineAfterRestart = ScreenshotLifecycleEngine(sharedStore, scheduler2, FakeNotificationCleaner(), clock)

        // Before expiry: re-arms scheduler cleanly
        clock.currentMillis = 5_000_000L + TimerPresets.ONE_HOUR_MILLIS - 10_000L
        val earlyExpired = engineAfterRestart.reconcileTimers()
        assertTrue(earlyExpired.isEmpty())
        assertEquals(5_000_000L + TimerPresets.ONE_HOUR_MILLIS, scheduler2.scheduledExpiries[5L])

        // After expiry: moves directly into ShotBin internal Deleted queue (IN_APP_TRASH) with 30-day retention
        clock.currentMillis = 5_000_000L + TimerPresets.ONE_HOUR_MILLIS + 1_000L
        val trashedList = engineAfterRestart.reconcileTimers()
        assertEquals(1, trashedList.size)
        val trashed = trashedList.first()
        assertEquals(LifecycleState.IN_APP_TRASH, trashed.lifecycleState)
        assertEquals(DeletionState.NONE, trashed.deletionState)
        assertNull(trashed.expiresAtMillis)
        assertEquals(clock.currentMillis, trashed.trashedAtMillis)
        assertEquals(clock.currentMillis + ScreenshotLifecycleEngine.DEFAULT_TRASH_RETENTION_MILLIS, trashed.purgeAtMillis)
    }

    @Test
    fun `deleting cancels active timer and retention deadline fires batch notification once`() = runTest {
        val store = InMemoryScreenshotStore()
        val scheduler = FakeScheduler()
        val cleaner = FakeNotificationCleaner()
        val clock = FakeClock(1_000_000L)
        val engine = ScreenshotLifecycleEngine(store, scheduler, cleaner, clock)

        engine.onNewScreenshotDetected(sampleCandidate(6L))
        engine.assignTimer(6L, TimerPresets.ONE_HOUR_MILLIS, isCustomOverride = true)
        assertTrue(scheduler.scheduledExpiries.containsKey(6L))

        val deleted = engine.moveToInAppTrash(6L)
        assertNotNull(deleted)
        assertEquals(LifecycleState.IN_APP_TRASH, deleted?.lifecycleState)
        assertFalse(scheduler.scheduledExpiries.containsKey(6L))
        assertTrue(6L in scheduler.cancelledIds)
        assertTrue(6L in cleaner.dismissedIds)

        // Timer assignment is refused while inside Deleted queue
        assertNull(engine.assignTimer(6L, TimerPresets.ONE_HOUR_MILLIS, isCustomOverride = false))

        // Before 30 days: no items due for purge
        clock.currentMillis += TimerPresets.SEVEN_DAYS_MILLIS
        assertTrue(engine.reconcileRetentionDeadlines().isEmpty())

        // After 30 days: marks AWAITING_CONFIRMATION once without auto-deleting
        clock.currentMillis += ScreenshotLifecycleEngine.DEFAULT_TRASH_RETENTION_MILLIS
        val dueFirstPass = engine.reconcileRetentionDeadlines()
        assertEquals(1, dueFirstPass.size)
        assertEquals(LifecycleState.IN_APP_TRASH, dueFirstPass.first().lifecycleState)
        assertEquals(DeletionState.AWAITING_CONFIRMATION, dueFirstPass.first().deletionState)

        // Second check does not re-emit duplicate notifications for already-marked items
        assertTrue(engine.reconcileRetentionDeadlines().isEmpty())
    }

    @Test
    fun `duplicate MediaStore events are ignored without overwriting state`() = runTest {
        val store = InMemoryScreenshotStore()
        val engine = ScreenshotLifecycleEngine(store, FakeScheduler(), FakeNotificationCleaner(), FakeClock(10_000L))

        val first = engine.onNewScreenshotDetected(sampleCandidate(7L))
        assertTrue(first is DetectionResult.NewlyTracked)
        engine.markKept(7L)

        val duplicate = engine.onNewScreenshotDetected(sampleCandidate(7L))
        assertTrue(duplicate is DetectionResult.AlreadyTracked)
        assertEquals(LifecycleState.KEPT, store.getById(7L)?.lifecycleState)
    }

    @Test
    fun `deletion cancellation never marks deleted and Android trash restore waits for confirmation`() = runTest {
        val store = InMemoryScreenshotStore()
        val scheduler = FakeScheduler()
        val clock = FakeClock(10_000L)
        val engine = ScreenshotLifecycleEngine(store, scheduler, FakeNotificationCleaner(), clock)

        engine.onNewScreenshotDetected(sampleCandidate(8L))
        engine.moveToInAppTrash(8L)

        // User cancels Android confirmation dialog -> stays IN_APP_TRASH, never DELETED
        val cancelled = engine.recordDeletionCancelledByUser(8L)
        assertEquals(LifecycleState.IN_APP_TRASH, cancelled?.lifecycleState)
        assertEquals(DeletionState.CANCELLED_BY_USER, cancelled?.deletionState)

        // Confirmed Android Trash -> DELETED + TRASHED_RECOVERABLE
        val deleted = engine.recordDeletionConfirmed(8L, trashedRecoverable = true)
        assertEquals(LifecycleState.DELETED, deleted?.lifecycleState)
        assertEquals(DeletionState.TRASHED_RECOVERABLE, deleted?.deletionState)

        // Restore from Android Trash after RESULT_OK -> back to PENDING_DECISION
        val restoredCount = engine.recordAndroidTrashRestoredToPending(listOf(8L))
        assertEquals(1, restoredCount)
        assertEquals(LifecycleState.PENDING_DECISION, store.getById(8L)?.lifecycleState)
        assertEquals(DeletionState.NONE, store.getById(8L)?.deletionState)
    }

    @Test
    fun `external deletion from Gallery reconciles pending timed and in-app-trash items cleanly`() = runTest {
        val store = InMemoryScreenshotStore()
        val scheduler = FakeScheduler()
        val cleaner = FakeNotificationCleaner()
        val engine = ScreenshotLifecycleEngine(store, scheduler, cleaner, FakeClock(10_000L))

        engine.onNewScreenshotDetected(sampleCandidate(10L))
        engine.assignTimer(10L, TimerPresets.ONE_HOUR_MILLIS, isCustomOverride = false)
        engine.onNewScreenshotDetected(sampleCandidate(11L))
        engine.onNewScreenshotDetected(sampleCandidate(12L))
        engine.moveToInAppTrash(12L)

        // Gallery deleted ID 10 and ID 12 externally; only ID 11 remains in MediaStore
        val reconciled = engine.reconcileExternalDeletions(existingMediaStoreIds = setOf(11L))

        assertEquals(2, reconciled)
        assertEquals(LifecycleState.REMOVED_EXTERNALLY, store.getById(10L)?.lifecycleState)
        assertEquals(LifecycleState.REMOVED_EXTERNALLY, store.getById(12L)?.lifecycleState)
        assertEquals(LifecycleState.PENDING_DECISION, store.getById(11L)?.lifecycleState)
        assertTrue(10L in scheduler.cancelledIds)
        assertTrue(10L in cleaner.dismissedIds)
    }

    @Test
    fun `recordUndoFromTrash restores item from Android Trash back into IN_APP_TRASH and preserves retention deadline`() = runTest {
        val store = InMemoryScreenshotStore()
        val scheduler = FakeScheduler()
        val clock = FakeClock(20_000L)
        val engine = ScreenshotLifecycleEngine(store, scheduler, FakeNotificationCleaner(), clock)

        engine.onNewScreenshotDetected(sampleCandidate(15L))
        val inAppTrashed = engine.moveToInAppTrash(15L)
        assertNotNull(inAppTrashed)
        val originalTrashedAt = inAppTrashed!!.trashedAtMillis
        val originalPurgeAt = inAppTrashed.purgeAtMillis
        assertEquals(LifecycleState.IN_APP_TRASH, inAppTrashed.lifecycleState)
        assertEquals(LifecycleState.PENDING_DECISION, inAppTrashed.previousLifecycleState)

        // Move from IN_APP_TRASH to Android Trash
        clock.currentMillis = 35_000L
        val androidTrashed = engine.recordDeletionConfirmed(15L, trashedRecoverable = true)
        assertEquals(LifecycleState.DELETED, androidTrashed?.lifecycleState)
        assertEquals(DeletionState.TRASHED_RECOVERABLE, androidTrashed?.deletionState)

        // Undo from Android Trash restores back to IN_APP_TRASH (never KEPT) and preserves retention deadline
        clock.currentMillis = 50_000L
        val undoneCount = engine.recordUndoFromTrash(listOf(15L))
        assertEquals(1, undoneCount)
        val undone = store.getById(15L)
        assertNotNull(undone)
        assertEquals(LifecycleState.IN_APP_TRASH, undone?.lifecycleState)
        assertEquals(DeletionState.NONE, undone?.deletionState)
        assertEquals(originalTrashedAt, undone?.trashedAtMillis)
        assertEquals(originalPurgeAt, undone?.purgeAtMillis)
        assertEquals(LifecycleState.PENDING_DECISION, undone?.previousLifecycleState)
    }

    @Test
    fun `assignTimer on stale PENDING_DECISION anchors to now instead of historical detection or popup time`() = runTest {
        val store = InMemoryScreenshotStore()
        val scheduler = FakeScheduler()
        val cleaner = FakeNotificationCleaner()
        val initialTime = 1_000_000_000L
        val clock = FakeClock(initialTime)
        val engine = ScreenshotLifecycleEngine(store, scheduler, cleaner, clock)

        engine.onNewScreenshotDetected(
            candidate = sampleCandidate(20L),
            popupPresentedAtMillis = initialTime
        )

        // User opens Inbox 6 hours later and applies a 1h timer
        clock.currentMillis = initialTime + 6L * TimerPresets.ONE_HOUR_MILLIS
        val timed = engine.assignTimer(
            mediaStoreId = 20L,
            durationMillis = TimerPresets.ONE_HOUR_MILLIS,
            isCustomOverride = false
        )

        assertNotNull(timed)
        assertEquals(LifecycleState.TIMED, timed?.lifecycleState)
        assertEquals(clock.currentMillis + TimerPresets.ONE_HOUR_MILLIS, timed?.expiresAtMillis)
        assertTrue((timed?.expiresAtMillis ?: 0L) > clock.currentMillis)
        assertEquals(timed?.expiresAtMillis, scheduler.scheduledExpiries[20L])
        // Reconciling timers right after assignment must NOT prematurely expire into IN_APP_TRASH
        val newlyTrashed = engine.reconcileTimers()
        assertTrue(newlyTrashed.isEmpty())
        assertEquals(LifecycleState.TIMED, store.getById(20L)?.lifecycleState)
    }

    @Test
    fun `assignTimer returns null and skips expiry scheduling when store update affects zero rows`() = runTest {
        val zeroUpdateStore = object : ScreenshotStore {
            private val row = ScreenshotEntity(
                mediaStoreId = 21L,
                contentUri = "content://media/external/images/media/21",
                displayName = "Screenshot_21.png",
                relativePath = "Pictures/Screenshots/",
                dateAddedMillis = 100_000L,
                detectedAtMillis = 100_000L,
                lifecycleState = LifecycleState.PENDING_DECISION
            )

            override fun observePending(): Flow<List<ScreenshotEntity>> = MutableStateFlow(listOf(row))
            override fun observeKept(): Flow<List<ScreenshotEntity>> = MutableStateFlow(emptyList())
            override fun observeDeleted(): Flow<List<ScreenshotEntity>> = MutableStateFlow(emptyList())
            override suspend fun getById(mediaStoreId: Long): ScreenshotEntity? =
                if (mediaStoreId == 21L) row else null
            override suspend fun getByIds(ids: List<Long>): List<ScreenshotEntity> =
                if (21L in ids) listOf(row) else emptyList()
            override suspend fun getAllTimed(): List<ScreenshotEntity> = emptyList()
            override suspend fun getAllInAppTrash(): List<ScreenshotEntity> = emptyList()
            override suspend fun getAllActive(): List<ScreenshotEntity> = listOf(row)
            override suspend fun insertIfAbsent(entity: ScreenshotEntity): Boolean = false
            override suspend fun update(entity: ScreenshotEntity): Int = 0
        }
        val scheduler = FakeScheduler()
        val clock = FakeClock(500_000L)
        val engine = ScreenshotLifecycleEngine(zeroUpdateStore, scheduler, FakeNotificationCleaner(), clock)

        val result = engine.assignTimer(
            mediaStoreId = 21L,
            durationMillis = TimerPresets.ONE_HOUR_MILLIS,
            isCustomOverride = false,
            anchorToCurrentTime = true
        )

        assertNull(result)
        assertFalse(scheduler.scheduledExpiries.containsKey(21L))
    }
}

