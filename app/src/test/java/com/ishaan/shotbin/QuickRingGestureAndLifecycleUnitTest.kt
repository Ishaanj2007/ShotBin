package com.ishaan.shotbin

import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.QuickRingPresets
import com.ishaan.shotbin.data.preferences.QuickRingSelectionState
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.DetectionResult
import com.ishaan.shotbin.domain.ExpiryScheduler
import com.ishaan.shotbin.domain.NotificationCleaner
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.domain.ScreenshotStore
import com.ishaan.shotbin.domain.ShotBinClock
import com.ishaan.shotbin.ui.components.overlay.QuickRingGestureStateMachine
import com.ishaan.shotbin.ui.components.overlay.computeClockwiseDrainArc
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

/**
 * Pure-JVM tests for [QuickRingGestureStateMachine], per-screenshot reset semantics,
 * and integration with [ScreenshotLifecycleEngine.assignTimer].
 */
class QuickRingGestureAndLifecycleUnitTest {

    private class FakeClock(var now: Long) : ShotBinClock {
        override fun nowMillis(): Long = now
    }

    private class FakeScheduler : ExpiryScheduler {
        val scheduled = mutableMapOf<Long, Long>()
        override fun scheduleExpiry(mediaStoreId: Long, triggerAtMillis: Long) {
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

    private class InMemoryStore : ScreenshotStore {
        private val items = MutableStateFlow<Map<Long, ScreenshotEntity>>(emptyMap())
        override fun observePending(): Flow<List<ScreenshotEntity>> = items.map { it.values.toList() }
        override fun observeKept(): Flow<List<ScreenshotEntity>> = items.map { it.values.toList() }
        override fun observeDeleted(): Flow<List<ScreenshotEntity>> = items.map { it.values.toList() }
        override suspend fun getById(mediaStoreId: Long): ScreenshotEntity? = items.value[mediaStoreId]
        override suspend fun getByIds(ids: List<Long>): List<ScreenshotEntity> = ids.mapNotNull { items.value[it] }
        override suspend fun getAllTimed(): List<ScreenshotEntity> =
            items.value.values.filter { it.lifecycleState == LifecycleState.TIMED }
        override suspend fun getAllInAppTrash(): List<ScreenshotEntity> =
            items.value.values.filter { it.lifecycleState == LifecycleState.IN_APP_TRASH }
        override suspend fun getAllActive(): List<ScreenshotEntity> = items.value.values.toList()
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

    @Test
    fun `short tap cycles through active three durations and SAVE without saving`() {
        val machine = QuickRingGestureStateMachine(QuickRingPresets.HOLD_CONFIRM_DURATION_MILLIS)
        var state = QuickRingSelectionState.initial(
            mediaStoreId = 10L,
            timerChoicesMillis = TimerPresets.defaultCombination.durations
        )
        val seen = mutableListOf(state.displayLabel)

        repeat(4) {
            machine.onPointerDown()
            assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onAdvance(120L))
            assertEquals(QuickRingGestureStateMachine.Outcome.TAP_CYCLE, machine.onPointerUp())
            state = state.cycleNext()
            seen.add(state.displayLabel)
        }

        assertEquals(listOf("1h", "6h", "24h", "SAVE", "1h"), seen)
        assertTrue(state.isManualMode)
        assertFalse(state.isSaved)
        assertNull(state.confirmedPreset)
    }

    @Test
    fun `sustained hold confirms once and releasing afterward never triggers trailing tap`() {
        val machine = QuickRingGestureStateMachine(holdThresholdMillis = 1_000L)
        machine.onPointerDown()

        assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onAdvance(500L))
        assertEquals(0.5f, machine.holdProgress, 0.001f)

        assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onAdvance(499L))
        assertEquals(0.999f, machine.holdProgress, 0.001f)

        assertEquals(QuickRingGestureStateMachine.Outcome.HOLD_CONFIRM, machine.onAdvance(1L))
        assertEquals(1f, machine.holdProgress, 0.001f)

        // Advancing further while finger remains down must not emit duplicate confirmations
        assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onAdvance(500L))

        // Release after confirmation must not emit a trailing tap
        assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onPointerUp())
        assertEquals(0f, machine.holdProgress, 0.001f)
    }

    @Test
    fun `cancel or drag-out resets progress and suppresses both confirm and tap`() {
        val machine = QuickRingGestureStateMachine(holdThresholdMillis = 1_000L)
        machine.onPointerDown()
        assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onAdvance(750L))
        assertTrue(machine.holdProgress > 0.7f)

        machine.onCancel()
        assertEquals(0f, machine.holdProgress, 0.001f)
        assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onAdvance(500L))
        assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onPointerUp())
    }

    @Test
    fun `rapid screenshot switch resets in-flight hold so screenshot A cannot confirm screenshot B`() {
        val machine = QuickRingGestureStateMachine(holdThresholdMillis = 1_000L)
        var state = QuickRingSelectionState.initial(mediaStoreId = 1L).cycleNext() // 1h

        // Start holding on screenshot A
        machine.onPointerDown()
        assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onAdvance(850L))

        // Screenshot B arrives: reset gesture machine and selection state
        machine.reset()
        state = state.resetForScreenshot(2L)

        // Completing remaining time from A's hold must do nothing on B
        assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onAdvance(300L))
        assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onPointerUp())
        assertEquals(2L, state.mediaStoreId)
        assertEquals("1h", state.selectedPreset.id)
        assertNull(state.confirmedPreset)
        assertFalse(state.isCurrentSelectionConfirmed)
    }

    @Test
    fun `confirmation itself does not schedule expiry until Keep applies confirmed duration`() = runTest {
        val clock = FakeClock(1_700_000_000_000L)
        val store = InMemoryStore()
        val scheduler = FakeScheduler()
        val engine = ScreenshotLifecycleEngine(store, scheduler, FakeCleaner(), clock)

        val candidate = DetectedScreenshot(
            mediaStoreId = 42L,
            contentUri = "content://media/external/images/media/42",
            displayName = "Screenshot_42.png",
            relativePath = "Pictures/Screenshots/",
            sizeBytes = 102_400L,
            dateAddedMillis = clock.now
        )
        val detected = engine.onNewScreenshotDetected(candidate, queueForDecisionPopup = true)
        assertTrue(detected is DetectionResult.NewlyTracked)

        // Tap once (1h -> 6h) and hold to confirm
        val confirmedState = QuickRingSelectionState.initial(42L)
            .cycleNext()
            .confirmCurrent()
        assertEquals("6h", confirmedState.confirmedPreset?.id)

        // Still pending and unscheduled until Keep is explicitly tapped
        assertEquals(LifecycleState.PENDING_DECISION, store.getById(42L)?.lifecycleState)
        assertTrue(scheduler.scheduled.isEmpty())

        // Keep dispatches confirmed preset duration into existing assignTimer path
        val confirmed = confirmedState.confirmedPreset
        assertNotNull(confirmed)
        val scheduled = engine.assignTimer(
            mediaStoreId = 42L,
            durationMillis = confirmed!!.durationMillis,
            isCustomOverride = false
        )
        assertNotNull(scheduled)
        assertEquals(LifecycleState.TIMED, scheduled?.lifecycleState)
        assertEquals(TimerPresets.SIX_HOURS_MILLIS, scheduled?.timerDurationMillis)
        assertEquals(clock.now + TimerPresets.SIX_HOURS_MILLIS, scheduler.scheduled[42L])
    }

    @Test
    fun `unconfirmed Keep does not schedule any expiry timer`() = runTest {
        val clock = FakeClock(1_700_000_000_000L)
        val store = InMemoryStore()
        val scheduler = FakeScheduler()
        val engine = ScreenshotLifecycleEngine(store, scheduler, FakeCleaner(), clock)

        val candidate = DetectedScreenshot(
            mediaStoreId = 77L,
            contentUri = "content://media/external/images/media/77",
            displayName = "Screenshot_77.png",
            relativePath = "Pictures/Screenshots/",
            sizeBytes = 102_400L,
            dateAddedMillis = clock.now
        )
        engine.onNewScreenshotDetected(candidate, queueForDecisionPopup = true)

        // User taps to preview 1h without holding to confirm
        val unconfirmed = QuickRingSelectionState.initial(77L).cycleNext()
        assertNull(unconfirmed.confirmedPreset)

        // Keep runs normal markKept path with no expiry timer
        val kept = engine.markKept(77L)
        assertEquals(LifecycleState.KEPT, kept?.lifecycleState)
        assertNull(kept?.timerDurationMillis)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `computeClockwiseDrainArc drains smoothly clockwise from 12 oclock to empty`() {
        val (s1, w1) = computeClockwiseDrainArc(1f)
        assertEquals(-90f, s1, 0.001f)
        assertEquals(360f, w1, 0.001f)

        val (s75, w75) = computeClockwiseDrainArc(0.75f)
        assertEquals(0f, s75, 0.001f)
        assertEquals(270f, w75, 0.001f)

        val (s50, w50) = computeClockwiseDrainArc(0.5f)
        assertEquals(90f, s50, 0.001f)
        assertEquals(180f, w50, 0.001f)

        val (s25, w25) = computeClockwiseDrainArc(0.25f)
        assertEquals(180f, s25, 0.001f)
        assertEquals(90f, w25, 0.001f)

        val (s0, w0) = computeClockwiseDrainArc(0f)
        assertEquals(270f, s0, 0.001f)
        assertEquals(0f, w0, 0.001f)

        // Clamping out-of-range inputs
        assertEquals(computeClockwiseDrainArc(0f), computeClockwiseDrainArc(-0.5f))
        assertEquals(computeClockwiseDrainArc(1f), computeClockwiseDrainArc(1.5f))
    }

    @Test
    fun `rapid taps and interrupted hold emit no duplicate confirmations or stale state`() {
        val machine = QuickRingGestureStateMachine(holdThresholdMillis = 1_000L)
        var state = QuickRingSelectionState.initial(99L)

        // Rapid taps cycle cleanly through 1h -> 6h -> 24h -> SAVE -> 1h -> 6h -> 24h
        repeat(6) {
            machine.onPointerDown()
            assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onAdvance(80L))
            assertEquals(QuickRingGestureStateMachine.Outcome.TAP_CYCLE, machine.onPointerUp())
            state = state.cycleNext()
        }
        assertTrue(state.isManualMode)
        assertFalse(state.isSaveSelected)
        assertFalse(state.isSaved)
        assertEquals("24h", state.displayLabel)
        assertEquals("24h", state.selectedPreset.id)

        // Interrupted hold resets cleanly without saving
        machine.onPointerDown()
        assertEquals(QuickRingGestureStateMachine.Outcome.NONE, machine.onAdvance(600L))
        machine.onCancel()
        assertEquals(0f, machine.holdProgress, 0.001f)
        assertFalse(state.isSaved)
    }
}
