package com.ishaan.shotbin

import android.app.Application
import android.os.Looper
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.local.DecisionQueueState
import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.InboxFilter
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinEffect
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.ShotBinViewModel
import com.ishaan.shotbin.ui.TrashFilter
import com.ishaan.shotbin.ui.components.MediaSwipeCard
import com.ishaan.shotbin.ui.components.toMediaUiModel
import com.ishaan.shotbin.ui.screens.HomeScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SwipeEngineAndFeedbackRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun entity(
        id: Long,
        state: LifecycleState = LifecycleState.PENDING_DECISION,
        deletionState: DeletionState = DeletionState.NONE,
        trashedAt: Long? = null,
        purgeAt: Long? = null
    ) = ScreenshotEntity(
        mediaStoreId = id,
        contentUri = "shotbin://sample/$id",
        displayName = "Screenshot_$id.png",
        relativePath = "Pictures/Screenshots/",
        dateAddedMillis = 1_700_000_000_000L,
        detectedAtMillis = 1_700_000_000_000L,
        lifecycleState = state,
        deletionState = deletionState,
        trashedAtMillis = trashedAt,
        purgeAtMillis = purgeAt
    )

    @Test
    fun `swipe left right and down execute live configured actions without stale closures`() {
        var leftAction by mutableStateOf(SwipeAction.DELETE)
        var rightAction by mutableStateOf(SwipeAction.KEEP)
        var defaultTimerMs by mutableStateOf(TimerPresets.TWENTY_FOUR_HOURS_MILLIS)
        val executed = mutableListOf<Pair<Long, SwipeAction>>()
        val appliedDefaultTimers = mutableListOf<Long>()

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                MediaSwipeCard(
                    item = entity(1L).toMediaUiModel(),
                    nextItem = entity(2L).toMediaUiModel(),
                    currentIndex = 0,
                    totalCount = 2,
                    nowMillis = 1_700_000_000_000L,
                    swipeLeftAction = leftAction,
                    swipeRightAction = rightAction,
                    defaultTimerMillis = defaultTimerMs,
                    onOpenDetail = {},
                    onApplyDefaultTimer = { item -> appliedDefaultTimers.add(item.id) },
                    onExecuteSwipeAction = { item, action ->
                        executed.add(item.id to action)
                    }
                )
            }
        }

        // Verify initial dynamic hint labels with zero redundant arrows or duplicate Keep instructions
        composeRule.onNodeWithTag("swipe_hint_left").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_hint_down").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_hint_right").assertIsDisplayed()
        composeRule.onNodeWithText("Delete").assertIsDisplayed()
        composeRule.onNodeWithText("1d").assertIsDisplayed()
        composeRule.onNodeWithText("Keep").assertIsDisplayed()
        composeRule.onNodeWithText("← Delete").assertDoesNotExist()
        composeRule.onNodeWithText("↓ 1d").assertDoesNotExist()
        composeRule.onNodeWithText("Keep →").assertDoesNotExist()
        composeRule.onNodeWithText("↓ Keep").assertDoesNotExist()

        // Swipe left executes DELETE
        composeRule.onNodeWithTag("media_swipe_card_1").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(listOf(1L to SwipeAction.DELETE), executed)

        // Remap Settings actions & default timer dynamically -> hints & callbacks update live
        leftAction = SwipeAction.NONE
        rightAction = SwipeAction.CHANGE_TIMER
        defaultTimerMs = TimerPresets.ONE_HOUR_MILLIS
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Off").assertIsDisplayed()
        composeRule.onNodeWithText("1h").assertIsDisplayed()
        composeRule.onNodeWithText("Timer").assertIsDisplayed()
        composeRule.onNodeWithText("← Off").assertDoesNotExist()
        composeRule.onNodeWithText("↓ 1h").assertDoesNotExist()
        composeRule.onNodeWithText("Timer →").assertDoesNotExist()

        // Swipe left with NONE must NOT execute any action
        composeRule.onNodeWithTag("media_swipe_card_1").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(1, executed.size)

        // Swipe right now executes CHANGE_TIMER
        composeRule.onNodeWithTag("media_swipe_card_1").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        assertEquals(1L to SwipeAction.CHANGE_TIMER, executed.last())

        // Swipe down always applies default timer regardless of horizontal mapping
        composeRule.onNodeWithTag("media_swipe_card_1").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(listOf(1L), appliedDefaultTimers)
    }

    @Test
    fun `below threshold drag cancels cleanly without triggering action`() {
        val executed = mutableListOf<Pair<Long, SwipeAction>>()
        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                MediaSwipeCard(
                    item = entity(10L).toMediaUiModel(),
                    nextItem = null,
                    currentIndex = 0,
                    totalCount = 1,
                    nowMillis = 1_700_000_000_000L,
                    swipeLeftAction = SwipeAction.DELETE,
                    swipeRightAction = SwipeAction.KEEP,
                    onOpenDetail = {},
                    onExecuteSwipeAction = { item, action -> executed.add(item.id to action) }
                )
            }
        }

        composeRule.onNodeWithTag("media_swipe_card_10").performTouchInput {
            down(center)
            moveBy(androidx.compose.ui.geometry.Offset(24f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertTrue(executed.isEmpty())
    }

    @Test
    fun `deleted tab shows ShotBin queue vs Android Trash distinction and restores item`() {
        val now = 1_700_000_000_000L
        val deletedList = listOf(
            entity(
                id = 51L,
                state = LifecycleState.IN_APP_TRASH,
                trashedAt = now - 60_000L,
                purgeAt = now + (29L * 24L * 3_600_000L)
            ),
            entity(
                id = 52L,
                state = LifecycleState.DELETED,
                deletionState = DeletionState.TRASHED_RECOVERABLE,
                trashedAt = now - 120_000L,
                purgeAt = now + (28L * 24L * 3_600_000L)
            )
        )
        val restoredCalls = mutableListOf<Long>()
        var activeTrashFilter by mutableStateOf(TrashFilter.READY_FOR_REMOVAL)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                val snackbar = remember { SnackbarHostState() }
                HomeScreen(
                    uiState = ShotBinUiState(
                        deleted = deletedList,
                        activeTab = HomeTab.DELETED,
                        deletedFilter = activeTrashFilter,
                        preferences = UserPreferences(viewMode = ViewMode.LIST),
                        preferencesLoaded = true,
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = true
                        )
                    ),
                    snackbarHostState = snackbar,
                    onSelectTab = {},
                    onSelectTrashFilter = { activeTrashFilter = it },
                    onSelectViewMode = {},
                    onOpenSettings = {},
                    onScanNow = {},
                    onImportPhotoPicker = {},
                    onRequestMediaPermission = {},
                    onRequestNotificationPermission = {},
                    onCardClick = {},
                    onCardLongClick = {},
                    onCardSwipe = { _, _ -> },
                    onKeepSingle = {},
                    onSetTimerSingle = {},
                    onStageDeleteSingle = {},
                    onRestoreSingle = { restoredCalls.add(it) },
                    onMoveSingleToAndroidTrash = {},
                    onPermanentDeleteSingle = {},
                    onUndoTrash = {},
                    onSelectAll = {},
                    onClearSelection = {},
                    onBulkKeep = {},
                    onBulkSetTimer = {},
                    onBulkStageDelete = {},
                    onBulkRestoreDeleted = {},
                    onBulkMoveDeletedToAndroidTrash = {},
                    onBulkPermanentDelete = {},
                    onTestPopup = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trash_filter_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("deleted_queue_banner").assertIsDisplayed()
        composeRule.onNodeWithText("1 ready for removal · 1 in Android Trash").assertIsDisplayed()
        composeRule.onNodeWithTag("home_list_view")
            .performScrollToNode(hasTestTag("media_list_item_51"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_list_item_52").assertDoesNotExist()
        composeRule.onNodeWithTag("deleted_restore_51").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(51L), restoredCalls)

        composeRule.onNodeWithTag("trash_filter_android_trash").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_list_view")
            .performScrollToNode(hasTestTag("media_list_item_52"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trash_section_android_trash").assertIsDisplayed()
        composeRule.onNodeWithTag("media_list_item_52").assertIsDisplayed()
        composeRule.onNodeWithTag("media_list_item_51").assertDoesNotExist()
    }

    @Test
    fun `routine keep timer stageDelete and scan produce zero routine snackbar messages`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val viewModel = ShotBinViewModel(container)

        val emittedMessages = mutableListOf<String>()
        val collectJob = backgroundScope.launch {
            viewModel.effects.collect { effect ->
                if (effect is ShotBinEffect.ShowMessage) {
                    emittedMessages.add(effect.message)
                }
            }
        }

        // Seed two synthetic screenshots directly into DB via lifecycle engine
        container.lifecycleEngine.onNewScreenshotDetected(
            DetectedScreenshot(
                mediaStoreId = 9001L,
                contentUri = "shotbin://test/9001",
                displayName = "Test_9001.png",
                relativePath = "Pictures/Screenshots/",
                sizeBytes = 500L,
                dateAddedMillis = System.currentTimeMillis()
            )
        )
        container.lifecycleEngine.onNewScreenshotDetected(
            DetectedScreenshot(
                mediaStoreId = 9002L,
                contentUri = "shotbin://test/9002",
                displayName = "Test_9002.png",
                relativePath = "Pictures/Screenshots/",
                sizeBytes = 500L,
                dateAddedMillis = System.currentTimeMillis()
            )
        )

        viewModel.scanNow()
        viewModel.markKept(9001L)
        viewModel.applyTimer(listOf(9002L), TimerPresets.ONE_HOUR_MILLIS)

        // Wait for KEEP and TIMED to persist before staging 9002 for deletion
        var attempts = 0
        while (attempts < 40) {
            val item1 = container.database.screenshotDao().getById(9001L)
            val item2 = container.database.screenshotDao().getById(9002L)
            if (item1?.lifecycleState == LifecycleState.KEPT &&
                item2?.lifecycleState == LifecycleState.TIMED
            ) {
                break
            }
            Thread.sleep(25)
            attempts++
        }
        assertEquals(LifecycleState.KEPT, container.database.screenshotDao().getById(9001L)?.lifecycleState)
        assertEquals(LifecycleState.TIMED, container.database.screenshotDao().getById(9002L)?.lifecycleState)

        // Expired timers hold items in IN_APP_TRASH; restoring from Trash returns to Inbox without routine snackbars
        container.lifecycleEngine.moveToInAppTrash(9002L)
        assertEquals(LifecycleState.IN_APP_TRASH, container.database.screenshotDao().getById(9002L)?.lifecycleState)

        // Restore safety-held item back to Inbox cleanly
        viewModel.restoreFromDeleted(listOf(9002L))
        attempts = 0
        while (attempts < 40) {
            if (container.database.screenshotDao().getById(9002L)?.lifecycleState ==
                LifecycleState.PENDING_DECISION
            ) {
                break
            }
            Thread.sleep(25)
            attempts++
        }
        assertEquals(
            LifecycleState.PENDING_DECISION,
            container.database.screenshotDao().getById(9002L)?.lifecycleState
        )

        // Confirm NO routine snackbars were emitted during scan, keep, timer, stage delete, or restore
        assertTrue(
            "Expected zero routine snackbars, got: $emittedMessages",
            emittedMessages.isEmpty()
        )
        collectJob.cancel()
    }

    @Test
    fun `change timer swipe opens picker and advances deck only after confirming timer`() {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val viewModel = ShotBinViewModel(container)

        runBlocking {
            container.lifecycleEngine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = 9101L,
                    contentUri = "shotbin://test/9101",
                    displayName = "Test_9101.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 500L,
                    dateAddedMillis = System.currentTimeMillis()
                )
            )
        }
        viewModel.setViewMode(ViewMode.SWIPE)
        viewModel.setSwipeRightAction(SwipeAction.CHANGE_TIMER)

        lateinit var latestState: ShotBinUiState
        composeRule.setContent {
            val uiState by viewModel.uiState.collectAsState()
            latestState = uiState
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                val snackbar = remember { SnackbarHostState() }
                HomeScreen(
                    uiState = uiState,
                    snackbarHostState = snackbar,
                    onSelectTab = viewModel::selectTab,
                    onSelectViewMode = viewModel::setViewMode,
                    onOpenSettings = {},
                    onScanNow = {},
                    onImportPhotoPicker = {},
                    onRequestMediaPermission = {},
                    onRequestNotificationPermission = {},
                    onCardClick = {},
                    onCardLongClick = {},
                    onCardSwipe = viewModel::handleCardSwipe,
                    onKeepSingle = viewModel::markKept,
                    onSetTimerSingle = {},
                    onStageDeleteSingle = { viewModel.stageForDeletion(listOf(it)) },
                    onRestoreSingle = {},
                    onMoveSingleToAndroidTrash = {},
                    onPermanentDeleteSingle = {},
                    onUndoTrash = {},
                    onSelectAll = {},
                    onClearSelection = {},
                    onBulkKeep = {},
                    onBulkSetTimer = {},
                    onBulkStageDelete = {},
                    onBulkRestoreDeleted = {},
                    onBulkMoveDeletedToAndroidTrash = {},
                    onBulkPermanentDelete = {},
                    onTestPopup = {}
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            latestState.preferencesLoaded &&
                latestState.preferences.viewMode == ViewMode.SWIPE &&
                latestState.preferences.swipeRightAction == SwipeAction.CHANGE_TIMER &&
                latestState.swipeItemsForTab(HomeTab.PENDING).any { it.mediaStoreId == 9101L }
        }

        composeRule.onNodeWithTag("media_swipe_card_9101").performTouchInput { swipeRight() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            latestState.timerPickerTargetIds == listOf(9101L)
        }
        assertTrue(latestState.swipeItemsForTab(HomeTab.PENDING).any { it.mediaStoreId == 9101L })

        viewModel.applyTimer(listOf(9101L), TimerPresets.SEVEN_DAYS_MILLIS)
        runCatching {
            composeRule.waitUntil(timeoutMillis = 5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                latestState.timerPickerTargetIds.isEmpty() &&
                    latestState.pending.any { it.mediaStoreId == 9101L && it.lifecycleState == LifecycleState.TIMED } &&
                    latestState.swipeItemsForTab(HomeTab.PENDING).none { it.mediaStoreId == 9101L }
            }
        }.onFailure { err ->
            val dbItem = runBlocking { container.database.screenshotDao().getById(9101L) }
            val vmState = viewModel.uiState.value
            throw AssertionError(
                "Timed out waiting for applyTimer; dbItem=$dbItem, " +
                    "latest(timer=${latestState.timerPickerTargetIds}, reviewed=${latestState.reviewedSwipeIds}, pending=${latestState.pending.map { it.mediaStoreId to it.lifecycleState }}), " +
                    "vm(timer=${vmState.timerPickerTargetIds}, reviewed=${vmState.reviewedSwipeIds}, pending=${vmState.pending.map { it.mediaStoreId to it.lifecycleState }})",
                err
            )
        }

        assertTrue(latestState.timerPickerTargetIds.isEmpty())
        assertTrue(latestState.pending.any { it.mediaStoreId == 9101L && it.lifecycleState == LifecycleState.TIMED })
        assertTrue(latestState.swipeItemsForTab(HomeTab.PENDING).none { it.mediaStoreId == 9101L })
        runBlocking { container.preferencesRepository.setSwipeRightAction(SwipeAction.KEEP) }
    }

    @Test
    fun `swipe down routes by lifecycle state PENDING applies default timer, TIMED opens Change Timer, KEPT ignored`() {
        var currentState by mutableStateOf(LifecycleState.PENDING_DECISION)
        val executed = mutableListOf<Pair<Long, SwipeAction>>()
        val appliedDefaults = mutableListOf<Long>()

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                MediaSwipeCard(
                    item = entity(id = 40L, state = currentState).copy(
                        timerDurationMillis = if (currentState == LifecycleState.TIMED) 7_200_000L else null,
                        expiresAtMillis = if (currentState == LifecycleState.TIMED) 1_700_007_200_000L else null
                    ).toMediaUiModel(),
                    nextItem = null,
                    currentIndex = 0,
                    totalCount = 1,
                    nowMillis = 1_700_000_000_000L,
                    swipeLeftAction = SwipeAction.DELETE,
                    swipeRightAction = SwipeAction.KEEP,
                    defaultTimerMillis = TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
                    onOpenDetail = {},
                    onApplyDefaultTimer = { appliedDefaults.add(it.id) },
                    onExecuteSwipeAction = { item, action -> executed.add(item.id to action) }
                )
            }
        }

        // 1. PENDING_DECISION -> Swipe down applies default timer
        composeRule.onNodeWithTag("swipe_hint_down").assertIsDisplayed()
        composeRule.onNodeWithText("1d").assertIsDisplayed()
        composeRule.onNodeWithTag("media_swipe_card_40").performTouchInput { swipeDown() }
        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.waitForIdle()
        assertEquals(listOf(40L), appliedDefaults)
        assertTrue(executed.isEmpty())

        // 2. TIMED -> Hint updates to Change timer, swipe down opens CHANGE_TIMER without applyDefaultTimer
        currentState = LifecycleState.TIMED
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Change timer").assertIsDisplayed()
        composeRule.onNodeWithTag("media_swipe_card_40").performTouchInput { swipeDown() }
        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.waitForIdle()
        assertEquals(listOf(40L), appliedDefaults)
        assertEquals(listOf(40L to SwipeAction.CHANGE_TIMER), executed)

        // 3. KEPT -> Swipe down performs neither default timer nor change timer
        currentState = LifecycleState.KEPT
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_swipe_card_40").performTouchInput { swipeDown() }
        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.waitForIdle()
        assertEquals(1, appliedDefaults.size)
        assertEquals(1, executed.size)
    }

    @Test
    fun `applyDefaultTimer never overwrites an already TIMED item and applyTimer preserves Scheduled state cleanly`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val viewModel = ShotBinViewModel(container)
        val collectJob = launch { viewModel.uiState.collect {} }

        try {
            val existingCustomDuration = 3L * 60L * 60_000L // 3h
            val entity = ScreenshotEntity(
                mediaStoreId = 9201L,
                contentUri = "shotbin://test/9201",
                displayName = "Test_9201.png",
                relativePath = "Pictures/Screenshots/",
                sizeBytes = 500L,
                dateAddedMillis = System.currentTimeMillis(),
                detectedAtMillis = System.currentTimeMillis(),
                lifecycleState = LifecycleState.TIMED,
                timerDurationMillis = existingCustomDuration,
                isCustomTimerOverride = true,
                expiresAtMillis = System.currentTimeMillis() + existingCustomDuration,
                decisionQueueState = DecisionQueueState.COMPLETED
            )
            container.database.screenshotDao().insertIfAbsent(entity)
            viewModel.setDefaultTimer(TimerPresets.ONE_HOUR_MILLIS)
            viewModel.selectTab(HomeTab.PENDING)
            viewModel.selectInboxFilter(InboxFilter.SCHEDULED)
            viewModel.setViewMode(ViewMode.SWIPE)

            var syncAttempts = 0
            while (syncAttempts < 40) {
                shadowOf(Looper.getMainLooper()).idle()
                val state = viewModel.uiState.value
                if (state.preferencesLoaded &&
                    state.preferences.defaultTimerMillis == TimerPresets.ONE_HOUR_MILLIS &&
                    state.inboxFilter == InboxFilter.SCHEDULED
                ) {
                    break
                }
                Thread.sleep(25L)
                syncAttempts++
            }

            // Attempt applyDefaultTimer directly on a TIMED item -> must be ignored
            viewModel.applyDefaultTimer(9201L)
            Thread.sleep(150L)
            shadowOf(Looper.getMainLooper()).idle()
            val afterDefaultAttempt = container.database.screenshotDao().getById(9201L)!!
            assertEquals(LifecycleState.TIMED, afterDefaultAttempt.lifecycleState)
            assertEquals(existingCustomDuration, afterDefaultAttempt.timerDurationMillis)
            assertTrue(afterDefaultAttempt.isCustomTimerOverride)

            // Open timer picker for TIMED item and cancel -> nothing changes
            viewModel.openTimerPickerFor(listOf(9201L), afterDefaultAttempt.timerDurationMillis)
            var pickerAttempts = 0
            while (pickerAttempts < 40 && viewModel.uiState.value.timerPickerTargetIds != listOf(9201L)) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(20L)
                pickerAttempts++
            }
            assertEquals(existingCustomDuration, viewModel.uiState.value.timerPickerInitialMillis)
            viewModel.closeTimerPicker()
            Thread.sleep(100L)
            shadowOf(Looper.getMainLooper()).idle()
            val afterCancel = container.database.screenshotDao().getById(9201L)!!
            assertEquals(existingCustomDuration, afterCancel.timerDurationMillis)
            assertEquals(afterDefaultAttempt.expiresAtMillis, afterCancel.expiresAtMillis)

            // Confirm new custom timer (5h) -> updates timer and expiry, keeps item in Scheduled swipe deck
            val newDuration = 5L * 60L * 60_000L
            viewModel.applyTimer(listOf(9201L), newDuration)
            var attempts = 0
            while (attempts < 40) {
                shadowOf(Looper.getMainLooper()).idle()
                val row = container.database.screenshotDao().getById(9201L)
                if (row?.timerDurationMillis == newDuration) break
                Thread.sleep(25L)
                attempts++
            }
            shadowOf(Looper.getMainLooper()).idle()
            val afterEdit = container.database.screenshotDao().getById(9201L)!!
            assertEquals(LifecycleState.TIMED, afterEdit.lifecycleState)
            assertEquals(newDuration, afterEdit.timerDurationMillis)
            assertNotNull(afterEdit.expiresAtMillis)
            assertFalse(9201L in viewModel.uiState.value.reviewedSwipeIds)
            assertEquals(InboxFilter.SCHEDULED, viewModel.uiState.value.inboxFilter)
        } finally {
            collectJob.cancel()
        }
    }
}
