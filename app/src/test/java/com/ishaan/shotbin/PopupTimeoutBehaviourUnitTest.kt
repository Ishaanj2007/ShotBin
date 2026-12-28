package com.ishaan.shotbin

import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.OverlayLayoutStyle
import com.ishaan.shotbin.data.preferences.PopupTimeoutBehaviour
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.ExpiryScheduler
import com.ishaan.shotbin.domain.NotificationCleaner
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.domain.ScreenshotStore
import com.ishaan.shotbin.domain.ShotBinClock
import com.ishaan.shotbin.platform.OverlayPopupContent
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

class PopupTimeoutBehaviourUnitTest {

    private class FakeClock(var now: Long) : ShotBinClock {
        override fun nowMillis(): Long = now
    }

    private class FakeScheduler : ExpiryScheduler {
        val scheduled = mutableMapOf<Long, Long>()
        var scheduleCalls = 0
        override fun scheduleExpiry(mediaStoreId: Long, triggerAtMillis: Long) {
            scheduleCalls++
            scheduled[mediaStoreId] = triggerAtMillis
        }
        override fun scheduleDeletionRetry(mediaStoreId: Long, delayMillis: Long) = Unit
        override fun cancelForItem(mediaStoreId: Long) {
            scheduled.remove(mediaStoreId)
        }
    }

    private class FakeCleaner : NotificationCleaner {
        override fun dismissNotification(mediaStoreId: Long) = Unit
    }

    private class FakeStore : ScreenshotStore {
        private val items = MutableStateFlow<Map<Long, ScreenshotEntity>>(emptyMap())
        override fun observePending(): Flow<List<ScreenshotEntity>> = items.map { it.values.toList() }
        override fun observeKept(): Flow<List<ScreenshotEntity>> = items.map { it.values.toList() }
        override fun observeDeleted(): Flow<List<ScreenshotEntity>> = items.map { it.values.toList() }
        override suspend fun getById(mediaStoreId: Long): ScreenshotEntity? = items.value[mediaStoreId]
        override suspend fun getByIds(ids: List<Long>): List<ScreenshotEntity> = ids.mapNotNull { items.value[it] }
        override suspend fun getAllTimed(): List<ScreenshotEntity> = items.value.values.filter { it.lifecycleState == LifecycleState.TIMED }
        override suspend fun getAllInAppTrash(): List<ScreenshotEntity> = items.value.values.filter { it.lifecycleState == LifecycleState.IN_APP_TRASH }
        override suspend fun getAllActive(): List<ScreenshotEntity> = items.value.values.filter { it.deletionState != DeletionState.DELETED_PERMANENT }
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

    private fun candidate(id: Long) = DetectedScreenshot(
        mediaStoreId = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "Screenshot_$id.png",
        relativePath = "Pictures/Screenshots/",
        sizeBytes = 100_000L,
        dateAddedMillis = 1_700_000_000_000L
    )

    @Test
    fun `default timeout behaviour is KEEP and never offers automatic delete`() {
        assertEquals(PopupTimeoutBehaviour.KEEP, PopupTimeoutBehaviour.DEFAULT)
        assertEquals(2, PopupTimeoutBehaviour.entries.size)
        assertEquals(
            setOf("KEEP", "APPLY_DEFAULT_TIMER"),
            PopupTimeoutBehaviour.entries.map { it.storedValue }.toSet()
        )
    }

    @Test
    fun `fromStoredValue handles valid values case-insensitively and falls back to KEEP`() {
        assertEquals(PopupTimeoutBehaviour.KEEP, PopupTimeoutBehaviour.fromStoredValue("keep"))
        assertEquals(
            PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER,
            PopupTimeoutBehaviour.fromStoredValue("APPLY_DEFAULT_TIMER")
        )
        assertEquals(
            PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER,
            PopupTimeoutBehaviour.fromStoredValue("apply_default_timer")
        )
        // Missing, blank, or invalid (including DELETE) safely resolve to KEEP
        assertEquals(PopupTimeoutBehaviour.KEEP, PopupTimeoutBehaviour.fromStoredValue(null))
        assertEquals(PopupTimeoutBehaviour.KEEP, PopupTimeoutBehaviour.fromStoredValue(""))
        assertEquals(PopupTimeoutBehaviour.KEEP, PopupTimeoutBehaviour.fromStoredValue("DELETE"))
        assertEquals(PopupTimeoutBehaviour.KEEP, PopupTimeoutBehaviour.fromStoredValue("unknown_value"))
    }

    @Test
    fun `timeout with KEEP transitions screenshot to KEPT without scheduling a timer`() = runTest {
        val store = FakeStore()
        val scheduler = FakeScheduler()
        val clock = FakeClock(1_000_000L)
        val engine = ScreenshotLifecycleEngine(store, scheduler, FakeCleaner(), clock)

        engine.onNewScreenshotDetected(candidate(10L))
        val result = engine.onPopupTimeout(
            mediaStoreId = 10L,
            timeoutBehaviour = PopupTimeoutBehaviour.KEEP,
            defaultTimerMillis = TimerPresets.SIX_HOURS_MILLIS
        )
        assertEquals(LifecycleState.KEPT, result?.lifecycleState)
        assertNull(result?.expiresAtMillis)
        assertFalse(scheduler.scheduled.containsKey(10L))
        assertEquals(0, scheduler.scheduleCalls)
    }

    @Test
    fun `timeout with APPLY_DEFAULT_TIMER schedules screenshot using exact configured duration`() = runTest {
        val store = FakeStore()
        val scheduler = FakeScheduler()
        val clock = FakeClock(1_000_000L)
        val engine = ScreenshotLifecycleEngine(store, scheduler, FakeCleaner(), clock)

        val defaultDuration = TimerPresets.SIX_HOURS_MILLIS
        engine.onNewScreenshotDetected(candidate(20L))
        val result = engine.onPopupTimeout(
            mediaStoreId = 20L,
            timeoutBehaviour = PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER,
            defaultTimerMillis = defaultDuration
        )
        assertEquals(LifecycleState.TIMED, result?.lifecycleState)
        assertEquals(clock.now + defaultDuration, result?.expiresAtMillis)
        assertEquals(clock.now + defaultDuration, scheduler.scheduled[20L])
        assertEquals(1, scheduler.scheduleCalls)
    }

    @Test
    fun `explicit dismissal always keeps screenshot even when timeout is APPLY_DEFAULT_TIMER`() = runTest {
        val store = FakeStore()
        val scheduler = FakeScheduler()
        val engine = ScreenshotLifecycleEngine(store, scheduler, FakeCleaner(), FakeClock(1_000_000L))

        engine.onNewScreenshotDetected(candidate(30L))
        val dismissed = engine.onPopupDismissed(30L)
        assertEquals(LifecycleState.KEPT, dismissed?.lifecycleState)
        assertNull(dismissed?.expiresAtMillis)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `multiple screenshots are processed independently with separate expiry timestamps`() = runTest {
        val store = FakeStore()
        val scheduler = FakeScheduler()
        val clock = FakeClock(1_000_000L)
        val engine = ScreenshotLifecycleEngine(store, scheduler, FakeCleaner(), clock)

        engine.onNewScreenshotDetected(candidate(41L))
        engine.onNewScreenshotDetected(candidate(42L))

        val kept = engine.onPopupTimeout(41L, PopupTimeoutBehaviour.KEEP, TimerPresets.ONE_HOUR_MILLIS)
        val timed = engine.onPopupTimeout(42L, PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER, TimerPresets.ONE_HOUR_MILLIS)

        assertEquals(LifecycleState.KEPT, kept?.lifecycleState)
        assertEquals(LifecycleState.TIMED, timed?.lifecycleState)
        assertNull(scheduler.scheduled[41L])
        assertNotNull(scheduler.scheduled[42L])
        assertEquals(clock.now + TimerPresets.ONE_HOUR_MILLIS, scheduler.scheduled[42L])
    }

    @Test
    fun `OverlayPopupContent formats timeout summary label across all four layouts`() {
        val entity = ScreenshotEntity(
            mediaStoreId = 99L,
            contentUri = "content://media/external/images/media/99",
            displayName = "Shot.png",
            relativePath = "Pictures/Screenshots/",
            sizeBytes = 1000L,
            dateAddedMillis = 1L,
            detectedAtMillis = 1L
        )
        OverlayLayoutStyle.entries.forEach { style ->
            val keepContent = OverlayPopupContent.fromEntity(
                entity = entity,
                timerChoicesMillis = TimerPresets.defaultCombination.durations,
                defaultTimerMillis = TimerPresets.ONE_HOUR_MILLIS,
                layoutStyle = style,
                timeoutBehaviour = PopupTimeoutBehaviour.KEEP
            )
            assertEquals("No action = Keep", keepContent.timeoutSummaryLabel)

            val timerContent = OverlayPopupContent.fromEntity(
                entity = entity,
                timerChoicesMillis = TimerPresets.defaultCombination.durations,
                defaultTimerMillis = TimerPresets.SIX_HOURS_MILLIS,
                layoutStyle = style,
                timeoutBehaviour = PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER
            )
            assertEquals("No action = Apply 6h timer", timerContent.timeoutSummaryLabel)
        }
    }
}
