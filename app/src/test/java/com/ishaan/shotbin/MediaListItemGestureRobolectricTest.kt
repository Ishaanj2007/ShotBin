package com.ishaan.shotbin

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.ui.components.MediaListItem
import com.ishaan.shotbin.ui.components.evaluateListSwipeAction
import com.ishaan.shotbin.ui.components.toMediaUiModel
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaListItemGestureRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleEntity(
        id: Long,
        lifecycleState: LifecycleState = LifecycleState.PENDING_DECISION,
        deletionState: DeletionState = DeletionState.NONE
    ) = ScreenshotEntity(
        mediaStoreId = id,
        contentUri = "shotbin://sample/$id",
        displayName = "Screenshot_$id.png",
        relativePath = "Pictures/Screenshots/",
        dateAddedMillis = 1_700_000_000_000L,
        detectedAtMillis = 1_700_000_000_000L,
        lifecycleState = lifecycleState,
        deletionState = deletionState,
        trashedAtMillis = if (lifecycleState == LifecycleState.IN_APP_TRASH || lifecycleState == LifecycleState.DELETED) {
            1_700_000_000_000L
        } else null
    )

    @Test
    fun `evaluateListSwipeAction enforces strict 50 percent row width threshold`() {
        assertNull(
            evaluateListSwipeAction(
                offsetX = 149.9f,
                rowWidthPx = 300,
                enableStartToEnd = true,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.KEEP,
                swipeLeftAction = SwipeAction.DELETE
            )
        )
        assertEquals(
            SwipeAction.KEEP,
            evaluateListSwipeAction(
                offsetX = 150.0f,
                rowWidthPx = 300,
                enableStartToEnd = true,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.KEEP,
                swipeLeftAction = SwipeAction.DELETE
            )
        )
        assertNull(
            evaluateListSwipeAction(
                offsetX = -149.9f,
                rowWidthPx = 300,
                enableStartToEnd = true,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.KEEP,
                swipeLeftAction = SwipeAction.DELETE
            )
        )
        assertEquals(
            SwipeAction.DELETE,
            evaluateListSwipeAction(
                offsetX = -150.0f,
                rowWidthPx = 300,
                enableStartToEnd = true,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.KEEP,
                swipeLeftAction = SwipeAction.DELETE
            )
        )
        assertNull(
            evaluateListSwipeAction(
                offsetX = 250f,
                rowWidthPx = 300,
                enableStartToEnd = false,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.KEEP,
                swipeLeftAction = SwipeAction.DELETE
            )
        )
        assertNull(
            evaluateListSwipeAction(
                offsetX = 250f,
                rowWidthPx = 0,
                enableStartToEnd = true,
                enableEndToStart = true,
                swipeRightAction = SwipeAction.KEEP,
                swipeLeftAction = SwipeAction.DELETE
            )
        )
    }

    @Test
    fun `short drags and high velocity short flicks below 50 percent do not trigger actions`() {
        val triggered = mutableListOf<SwipeAction>()

        composeRule.setContent {
            ShotBinTheme(useDynamicColor = false) {
                Box(modifier = Modifier.width(360.dp).padding(16.dp)) {
                    MediaListItem(
                        item = sampleEntity(101L).toMediaUiModel(),
                        nowMillis = 1_700_000_000_000L,
                        isSelected = false,
                        isSelectionMode = false,
                        swipeRightAction = SwipeAction.KEEP,
                        swipeLeftAction = SwipeAction.DELETE,
                        onClick = {},
                        onLongClick = {},
                        onSwipeAction = { triggered.add(it) },
                        onKeep = {},
                        onSetTimer = {},
                        onDelete = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val rowNode = composeRule.onNodeWithTag("media_list_item_101")
        val rowWidthPx = with(composeRule.density) {
            val bounds = rowNode.getUnclippedBoundsInRoot()
            (bounds.right - bounds.left).toPx()
        }
        assertTrue(rowWidthPx > 100f)

        // Slow drag 25% right -> no action, background cleared after spring-back
        rowNode.performTouchInput {
            down(center)
            moveBy(Offset(rowWidthPx * 0.25f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue(triggered.isEmpty())
        composeRule.onNodeWithTag("media_list_swipe_bg_101").assertDoesNotExist()

        // Drag 45% right -> no action
        rowNode.performTouchInput {
            down(center)
            moveBy(Offset(rowWidthPx * 0.45f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue(triggered.isEmpty())

        // High-velocity short flick right (~30% in 20ms) -> MUST NOT bypass 50% requirement
        rowNode.performTouchInput {
            down(center)
            advanceEventTime(10L)
            moveBy(Offset(rowWidthPx * 0.15f, 0f))
            advanceEventTime(10L)
            moveBy(Offset(rowWidthPx * 0.15f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue(triggered.isEmpty())

        // Drag 45% left -> no action
        rowNode.performTouchInput {
            down(center)
            moveBy(Offset(-rowWidthPx * 0.45f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue(triggered.isEmpty())

        // High-velocity short flick left (~30% in 20ms) -> MUST NOT bypass 50% requirement
        rowNode.performTouchInput {
            down(center)
            advanceEventTime(10L)
            moveBy(Offset(-rowWidthPx * 0.15f, 0f))
            advanceEventTime(10L)
            moveBy(Offset(-rowWidthPx * 0.15f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue(triggered.isEmpty())
    }

    @Test
    fun `horizontal drag at or beyond 50 percent triggers right and left configured actions once`() {
        val triggered = mutableListOf<SwipeAction>()
        var recomposeTick by mutableIntStateOf(0)

        composeRule.setContent {
            ShotBinTheme(useDynamicColor = false) {
                // Force recomposition while animating to ensure zero duplicate callbacks
                val tick = recomposeTick
                Box(modifier = Modifier.width(360.dp).padding(16.dp)) {
                    MediaListItem(
                        item = sampleEntity(102L).toMediaUiModel(),
                        nowMillis = 1_700_000_000_000L + tick,
                        isSelected = false,
                        isSelectionMode = false,
                        swipeRightAction = SwipeAction.KEEP,
                        swipeLeftAction = SwipeAction.CHANGE_TIMER,
                        onClick = {},
                        onLongClick = {},
                        onSwipeAction = {
                            triggered.add(it)
                            recomposeTick++
                        },
                        onKeep = {},
                        onSetTimer = {},
                        onDelete = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val rowNode = composeRule.onNodeWithTag("media_list_item_102")
        val rowWidthPx = with(composeRule.density) {
            val bounds = rowNode.getUnclippedBoundsInRoot()
            (bounds.right - bounds.left).toPx()
        }

        // Right drag >= 50% triggers KEEP once
        rowNode.performTouchInput {
            down(centerLeft + Offset(24f, 0f))
            moveBy(Offset(rowWidthPx * 0.56f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(listOf(SwipeAction.KEEP), triggered)
        composeRule.onNodeWithTag("media_list_swipe_bg_102").assertDoesNotExist()

        // Left drag >= 50% triggers CHANGE_TIMER once
        rowNode.performTouchInput {
            down(centerRight - Offset(24f, 0f))
            moveBy(Offset(-rowWidthPx * 0.56f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(listOf(SwipeAction.KEEP, SwipeAction.CHANGE_TIMER), triggered)
    }

    @Test
    fun `threshold scales proportionally with narrow vs wide row width`() {
        val narrowTriggered = mutableListOf<SwipeAction>()
        val wideTriggered = mutableListOf<SwipeAction>()
        var useWideRow by mutableStateOf(false)

        composeRule.setContent {
            ShotBinTheme(useDynamicColor = false) {
                Box(modifier = Modifier.width(if (useWideRow) 480.dp else 240.dp)) {
                    val itemId = if (useWideRow) 104L else 103L
                    MediaListItem(
                        item = sampleEntity(itemId).toMediaUiModel(),
                        nowMillis = 1_700_000_000_000L,
                        isSelected = false,
                        isSelectionMode = false,
                        swipeRightAction = SwipeAction.KEEP,
                        swipeLeftAction = SwipeAction.DELETE,
                        onClick = {},
                        onLongClick = {},
                        onSwipeAction = { action ->
                            if (useWideRow) wideTriggered.add(action) else narrowTriggered.add(action)
                        },
                        onKeep = {},
                        onSetTimer = {},
                        onDelete = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val dragPx = with(composeRule.density) { 145.dp.toPx() }
        // 145dp > 50% of 240dp -> commits
        composeRule.onNodeWithTag("media_list_item_103").performTouchInput {
            down(centerLeft + Offset(12f, 0f))
            moveBy(Offset(dragPx, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(listOf(SwipeAction.KEEP), narrowTriggered)

        useWideRow = true
        composeRule.waitForIdle()
        // Same 145dp < 50% of 480dp -> must NOT commit
        composeRule.onNodeWithTag("media_list_item_104").performTouchInput {
            down(centerLeft + Offset(12f, 0f))
            moveBy(Offset(dragPx, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue(wideTriggered.isEmpty())
    }

    @Test
    fun `disabled direction selection mode and deleted items reject horizontal swipes`() {
        val triggered = mutableListOf<SwipeAction>()
        var isSelectionMode by mutableStateOf(false)
        var rightAction by mutableStateOf(SwipeAction.NONE)
        var leftAction by mutableStateOf(SwipeAction.DELETE)
        var deletedRestored = 0

        composeRule.setContent {
            ShotBinTheme(useDynamicColor = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    androidx.compose.foundation.layout.Column {
                        MediaListItem(
                            item = sampleEntity(105L).toMediaUiModel(),
                            nowMillis = 1_700_000_000_000L,
                            isSelected = false,
                            isSelectionMode = isSelectionMode,
                            swipeRightAction = rightAction,
                            swipeLeftAction = leftAction,
                            onClick = {},
                            onLongClick = {},
                            onSwipeAction = { triggered.add(it) },
                            onKeep = {},
                            onSetTimer = {},
                            onDelete = {}
                        )
                        MediaListItem(
                            item = sampleEntity(106L, LifecycleState.IN_APP_TRASH).toMediaUiModel(),
                            nowMillis = 1_700_000_000_000L,
                            isSelected = false,
                            isSelectionMode = false,
                            swipeRightAction = SwipeAction.KEEP,
                            swipeLeftAction = SwipeAction.DELETE,
                            onClick = {},
                            onLongClick = {},
                            onSwipeAction = { triggered.add(it) },
                            onKeep = {},
                            onSetTimer = {},
                            onDelete = {},
                            onRestore = { deletedRestored++ }
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        val row105 = composeRule.onNodeWithTag("media_list_item_105")
        val widthPx = with(composeRule.density) {
            val bounds = row105.getUnclippedBoundsInRoot()
            (bounds.right - bounds.left).toPx()
        }

        // Right is NONE -> full right drag does nothing
        row105.performTouchInput {
            down(centerLeft + Offset(16f, 0f))
            moveBy(Offset(widthPx * 0.7f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue(triggered.isEmpty())

        // Left is DELETE -> full left drag commits DELETE
        row105.performTouchInput {
            down(centerRight - Offset(16f, 0f))
            moveBy(Offset(-widthPx * 0.65f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(listOf(SwipeAction.DELETE), triggered)

        // Selection mode -> both directions disabled
        rightAction = SwipeAction.KEEP
        isSelectionMode = true
        composeRule.waitForIdle()
        row105.performTouchInput {
            down(centerLeft + Offset(16f, 0f))
            moveBy(Offset(widthPx * 0.7f, 0f))
            up()
        }
        row105.performTouchInput {
            down(centerRight - Offset(16f, 0f))
            moveBy(Offset(-widthPx * 0.7f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(1, triggered.size)

        // Deleted item -> horizontal swipe disabled, Restore button works normally
        val row106 = composeRule.onNodeWithTag("media_list_item_106")
        row106.performTouchInput {
            down(centerLeft + Offset(16f, 0f))
            moveBy(Offset(widthPx * 0.7f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(1, triggered.size)
        composeRule.onNodeWithTag("deleted_restore_106").performClick()
        composeRule.waitForIdle()
        assertEquals(1, deletedRestored)
    }

    @Test
    fun `vertical scroll diagonal gesture ordinary tap long press and overflow menu work without accidental swipes`() {
        val itemsList = (200L..215L).map { sampleEntity(it).toMediaUiModel() }
        val clickedIds = mutableListOf<Long>()
        val longClickedIds = mutableListOf<Long>()
        val swipedActions = mutableListOf<SwipeAction>()
        val keptFromMenuIds = mutableListOf<Long>()

        composeRule.setContent {
            ShotBinTheme(useDynamicColor = false) {
                Box(modifier = Modifier.width(360.dp).height(420.dp)) {
                    LazyColumn(modifier = Modifier.fillMaxWidth().testTag("test_lazy_column")) {
                        items(itemsList, key = { it.id }) { item ->
                            MediaListItem(
                                item = item,
                                nowMillis = 1_700_000_000_000L,
                                isSelected = false,
                                isSelectionMode = false,
                                swipeRightAction = SwipeAction.KEEP,
                                swipeLeftAction = SwipeAction.DELETE,
                                onClick = { clickedIds.add(item.id) },
                                onLongClick = { longClickedIds.add(item.id) },
                                onSwipeAction = { swipedActions.add(it) },
                                onKeep = { keptFromMenuIds.add(item.id) },
                                onSetTimer = {},
                                onDelete = {}
                            )
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        val firstRow = composeRule.onNodeWithTag("media_list_item_200")
        val widthPx = with(composeRule.density) {
            val bounds = firstRow.getUnclippedBoundsInRoot()
            (bounds.right - bounds.left).toPx()
        }

        // Ordinary tap triggers onClick, not swipe
        firstRow.performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(200L), clickedIds)
        assertTrue(swipedActions.isEmpty())

        // Long press triggers onLongClick, not swipe
        firstRow.performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals(listOf(200L), longClickedIds)
        assertTrue(swipedActions.isEmpty())

        // Overflow menu action still works cleanly
        composeRule.onNodeWithTag("media_list_overflow_200").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save screenshot").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(200L), keptFromMenuIds)
        assertTrue(swipedActions.isEmpty())

        // Predominantly vertical scroll inside LazyColumn does not fire swipe
        composeRule.onNodeWithTag("media_list_item_201").performTouchInput {
            down(center)
            moveBy(Offset(20f, -260f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue(swipedActions.isEmpty())

        // Diagonal drag (dy >= dx) does not lock or fire horizontal action
        composeRule.onNodeWithTag("test_lazy_column").let { listNode ->
            val target = composeRule.onNodeWithTag("media_list_item_203")
            target.performTouchInput {
                down(centerLeft + Offset(24f, 0f))
                moveBy(Offset(widthPx * 0.3f, -widthPx * 0.4f))
                up()
            }
        }
        composeRule.waitForIdle()
        assertTrue(swipedActions.isEmpty())
    }
}
