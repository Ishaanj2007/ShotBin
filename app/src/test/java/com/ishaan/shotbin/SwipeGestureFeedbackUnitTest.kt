package com.ishaan.shotbin

import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.ui.components.DragAxis
import com.ishaan.shotbin.ui.components.SWIPE_GRADIENT_MAX_ALPHA
import com.ishaan.shotbin.ui.components.SwipeFeedbackKind
import com.ishaan.shotbin.ui.components.SwipePreviewDirection
import com.ishaan.shotbin.ui.components.classifySwipeDirection
import com.ishaan.shotbin.ui.components.computeSwipeFeedbackAlpha
import com.ishaan.shotbin.ui.components.evaluateListSwipeAction
import com.ishaan.shotbin.ui.components.resolveSwipeFeedbackKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM regression tests for Phase 5 directional swipe feedback helpers and
 * unchanged swipe threshold / axis-locking semantics.
 */
class SwipeGestureFeedbackUnitTest {

    @Test
    fun `resolveSwipeFeedbackKind maps every SwipeAction to expected color semantic`() {
        assertEquals(SwipeFeedbackKind.SAVE_GREEN, resolveSwipeFeedbackKind(SwipeAction.KEEP))
        assertEquals(SwipeFeedbackKind.DELETE_RED, resolveSwipeFeedbackKind(SwipeAction.DELETE))
        assertEquals(SwipeFeedbackKind.TIMER_YELLOW, resolveSwipeFeedbackKind(SwipeAction.CHANGE_TIMER))
        assertEquals(SwipeFeedbackKind.NONE, resolveSwipeFeedbackKind(SwipeAction.NONE))
    }

    @Test
    fun `computeSwipeFeedbackAlpha progresses smoothly and clears to zero at rest`() {
        val a0 = computeSwipeFeedbackAlpha(0f)
        val a25 = computeSwipeFeedbackAlpha(0.25f)
        val a50 = computeSwipeFeedbackAlpha(0.50f)
        val a75 = computeSwipeFeedbackAlpha(0.75f)
        val a100 = computeSwipeFeedbackAlpha(1f)

        assertEquals(0f, a0, 0.0001f)
        assertEquals(SWIPE_GRADIENT_MAX_ALPHA, a100, 0.0001f)
        assertTrue(a0 < a25 && a25 < a50 && a50 < a75 && a75 < a100)

        // Clamping out-of-range inputs
        assertEquals(0f, computeSwipeFeedbackAlpha(-0.4f), 0.0001f)
        assertEquals(SWIPE_GRADIENT_MAX_ALPHA, computeSwipeFeedbackAlpha(2.0f), 0.0001f)
    }

    @Test
    fun `classifySwipeDirection preserves existing thresholds and axis locking`() {
        val threshold = 100f

        // Below threshold never triggers any action
        assertEquals(
            SwipePreviewDirection.NONE,
            classifySwipeDirection(dx = 99f, dy = 0f, thresholdPx = threshold, lockedAxis = DragAxis.HORIZONTAL)
        )
        assertEquals(
            SwipePreviewDirection.NONE,
            classifySwipeDirection(dx = -99f, dy = 0f, thresholdPx = threshold, lockedAxis = DragAxis.HORIZONTAL)
        )
        assertEquals(
            SwipePreviewDirection.NONE,
            classifySwipeDirection(dx = 0f, dy = 99f, thresholdPx = threshold, lockedAxis = DragAxis.VERTICAL_DOWN)
        )

        // At threshold resolves exact direction
        assertEquals(
            SwipePreviewDirection.RIGHT,
            classifySwipeDirection(dx = 100f, dy = 10f, thresholdPx = threshold, lockedAxis = DragAxis.HORIZONTAL)
        )
        assertEquals(
            SwipePreviewDirection.LEFT,
            classifySwipeDirection(dx = -100f, dy = 10f, thresholdPx = threshold, lockedAxis = DragAxis.HORIZONTAL)
        )
        assertEquals(
            SwipePreviewDirection.DOWN_DEFAULT_TIMER,
            classifySwipeDirection(dx = 10f, dy = 100f, thresholdPx = threshold, lockedAxis = DragAxis.VERTICAL_DOWN)
        )

        // Axis lock prevents horizontal drag from accidentally triggering vertical timer
        assertEquals(
            SwipePreviewDirection.NONE,
            classifySwipeDirection(dx = 0f, dy = 200f, thresholdPx = threshold, lockedAxis = DragAxis.HORIZONTAL)
        )
        assertEquals(
            SwipePreviewDirection.NONE,
            classifySwipeDirection(dx = 200f, dy = 0f, thresholdPx = threshold, lockedAxis = DragAxis.VERTICAL_DOWN)
        )
    }

    @Test
    fun `evaluateListSwipeAction preserves 50 percent threshold and respects disabled directions`() {
        val width = 400

        // Below 50% (200px) does not execute
        assertNull(
            evaluateListSwipeAction(
                offsetX = 199f,
                rowWidthPx = width,
                enableStartToEnd = true,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.KEEP,
                swipeLeftAction = SwipeAction.DELETE
            )
        )
        assertNull(
            evaluateListSwipeAction(
                offsetX = -199f,
                rowWidthPx = width,
                enableStartToEnd = true,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.KEEP,
                swipeLeftAction = SwipeAction.DELETE
            )
        )

        // At 50% executes configured action
        assertEquals(
            SwipeAction.KEEP,
            evaluateListSwipeAction(
                offsetX = 200f,
                rowWidthPx = width,
                enableStartToEnd = true,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.KEEP,
                swipeLeftAction = SwipeAction.DELETE
            )
        )
        assertEquals(
            SwipeAction.DELETE,
            evaluateListSwipeAction(
                offsetX = -200f,
                rowWidthPx = width,
                enableStartToEnd = true,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.KEEP,
                swipeLeftAction = SwipeAction.DELETE
            )
        )
        assertEquals(
            SwipeAction.CHANGE_TIMER,
            evaluateListSwipeAction(
                offsetX = 220f,
                rowWidthPx = width,
                enableStartToEnd = true,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.CHANGE_TIMER,
                swipeLeftAction = SwipeAction.DELETE
            )
        )

        // Disabled direction or SwipeAction.NONE returns null
        assertNull(
            evaluateListSwipeAction(
                offsetX = 250f,
                rowWidthPx = width,
                enableStartToEnd = false,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.KEEP,
                swipeLeftAction = SwipeAction.DELETE
            )
        )
        assertNull(
            evaluateListSwipeAction(
                offsetX = 250f,
                rowWidthPx = width,
                enableStartToEnd = true,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.NONE,
                swipeLeftAction = SwipeAction.DELETE
            )
        )
    }
}
