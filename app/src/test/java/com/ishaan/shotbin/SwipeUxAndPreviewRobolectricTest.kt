package com.ishaan.shotbin

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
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
import com.ishaan.shotbin.platform.WorkManagerExpiryScheduler
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.InboxFilter
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinEffect
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.ShotBinViewModel
import com.ishaan.shotbin.ui.TrashFilter
import com.ishaan.shotbin.ui.components.AdaptiveMediaPreview
import com.ishaan.shotbin.ui.components.ScreenshotDetailBottomSheet
import com.ishaan.shotbin.ui.components.TimerPickerBottomSheet
import com.ishaan.shotbin.ui.screens.HomeScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
class SwipeUxAndPreviewRobolectricTest {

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
    fun `dynamic swipe buttons and aligned hints mirror Settings swap with no duplicate Keep`() {
        var leftAction by mutableStateOf(SwipeAction.DELETE)
        var rightAction by mutableStateOf(SwipeAction.KEEP)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                HomeScreen(
                    uiState = ShotBinUiState(
                        pending = listOf(entity(1L), entity(2L)),
                        activeTab = HomeTab.PENDING,
                        preferences = UserPreferences(
                            viewMode = ViewMode.SWIPE,
                            swipeLeftAction = leftAction,
                            swipeRightAction = rightAction,
                            defaultTimerMillis = TimerPresets.ONE_HOUR_MILLIS
                        ),
                        preferencesLoaded = true,
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = true
                        )
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
                    onSelectTab = {},
                    onSelectViewMode = {},
                    onOpenSettings = {},
                    onScanNow = {},
                    onImportPhotoPicker = {},
                    onRequestMediaPermission = {},
                    onRequestNotificationPermission = {},
                    onCardClick = {},
                    onCardLongClick = {},
                    onCardSwipe = { _, _ -> },
                    onApplyDefaultTimer = {},
                    onKeepSingle = {},
                    onSetTimerSingle = {},
                    onStageDeleteSingle = {},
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

        composeRule.waitForIdle()

        // Only one directional hint strip, zero redundant Unicode arrows & zero "↓ Keep" duplicate
        assertEquals(0, composeRule.onAllNodesWithText("↓ Keep").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("← Delete").assertDoesNotExist()
        composeRule.onNodeWithText("↓ 1h").assertDoesNotExist()
        composeRule.onNodeWithText("Keep →").assertDoesNotExist()
        composeRule.onNodeWithTag("swipe_hint_left").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_hint_down").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_hint_right").assertIsDisplayed()
        composeRule.onNodeWithText("1h").assertIsDisplayed()

        // Default positions: Delete (left) < Timer (center) < Keep (right)
        val deleteBoundsDefault = composeRule.onNodeWithTag("swipe_action_delete").getUnclippedBoundsInRoot()
        val timerBoundsDefault = composeRule.onNodeWithTag("swipe_action_timer").getUnclippedBoundsInRoot()
        val keepBoundsDefault = composeRule.onNodeWithTag("swipe_action_keep").getUnclippedBoundsInRoot()
        assertTrue(deleteBoundsDefault.left < timerBoundsDefault.left)
        assertTrue(timerBoundsDefault.left < keepBoundsDefault.left)

        // Swap Settings: Left = Keep, Right = Delete
        leftAction = SwipeAction.KEEP
        rightAction = SwipeAction.DELETE
        composeRule.waitForIdle()

        composeRule.onNodeWithText("← Keep").assertDoesNotExist()
        composeRule.onNodeWithText("Delete →").assertDoesNotExist()
        val hintLeftSwapped = composeRule.onNodeWithTag("swipe_hint_left").getUnclippedBoundsInRoot()
        val hintRightSwapped = composeRule.onNodeWithTag("swipe_hint_right").getUnclippedBoundsInRoot()
        assertTrue(hintLeftSwapped.left < hintRightSwapped.left)

        val keepBoundsSwapped = composeRule.onNodeWithTag("swipe_action_keep").getUnclippedBoundsInRoot()
        val timerBoundsSwapped = composeRule.onNodeWithTag("swipe_action_timer").getUnclippedBoundsInRoot()
        val deleteBoundsSwapped = composeRule.onNodeWithTag("swipe_action_delete").getUnclippedBoundsInRoot()
        assertTrue(keepBoundsSwapped.left < timerBoundsSwapped.left)
        assertTrue(timerBoundsSwapped.left < deleteBoundsSwapped.left)
    }

    @Test
    fun `swipe down applies custom default timer immediately advances deck and keeps preference unchanged`() {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val viewModel = ShotBinViewModel(container)
        val customDefaultMs = 5L * 60_000L // 5m custom default
        val emittedMessages = mutableListOf<String>()

        runBlocking {
            container.lifecycleEngine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = 9501L,
                    contentUri = "shotbin://test/9501",
                    displayName = "Test_9501.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 500L,
                    dateAddedMillis = System.currentTimeMillis()
                )
            )
            container.lifecycleEngine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = 9502L,
                    contentUri = "shotbin://test/9502",
                    displayName = "Test_9502.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 500L,
                    dateAddedMillis = System.currentTimeMillis()
                )
            )
        }
        viewModel.setDefaultTimer(customDefaultMs)
        viewModel.setViewMode(ViewMode.SWIPE)
        viewModel.selectTab(HomeTab.PENDING)

        lateinit var latestState: ShotBinUiState
        composeRule.setContent {
            val uiState by viewModel.uiState.collectAsState()
            latestState = uiState
            androidx.compose.runtime.LaunchedEffect(Unit) {
                launch {
                    viewModel.effects.collect { effect ->
                        if (effect is ShotBinEffect.ShowMessage) {
                            emittedMessages.add(effect.message)
                        }
                    }
                }
            }
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                HomeScreen(
                    uiState = uiState,
                    snackbarHostState = remember { SnackbarHostState() },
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
                    onApplyDefaultTimer = viewModel::applyDefaultTimer,
                    onKeepSingle = viewModel::markKept,
                    onSetTimerSingle = {
                        viewModel.openTimerPickerFor(listOf(it.mediaStoreId))
                    },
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
                latestState.preferences.defaultTimerMillis == customDefaultMs &&
                latestState.swipeItemsForTab(HomeTab.PENDING).any { it.mediaStoreId == 9501L }
        }

        val firstVisibleId = latestState.swipeItemsForTab(HomeTab.PENDING).first().mediaStoreId
        composeRule.onNodeWithTag("media_swipe_card_$firstVisibleId").performTouchInput { swipeDown() }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.PENDING).none { it.mediaStoreId == firstVisibleId } &&
                latestState.swipeConfirmation != null
        }

        val timedItem = runBlocking { container.database.screenshotDao().getById(firstVisibleId) }
        assertEquals(LifecycleState.TIMED, timedItem?.lifecycleState)
        assertEquals(customDefaultMs, timedItem?.timerDurationMillis)
        assertFalse(timedItem?.isCustomTimerOverride ?: true)
        assertEquals(customDefaultMs, latestState.preferences.defaultTimerMillis)
        assertTrue(latestState.swipeConfirmation?.message?.contains("5m") == true)
        assertTrue("Expected zero snackbars, got $emittedMessages", emittedMessages.isEmpty())
    }

    @Test
    fun `timer picker supports cancel clear and confirm without unintended mutation`() {
        var dismissedCount = 0
        val confirmedSelections = mutableListOf<Pair<Long, Boolean>>()

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                TimerPickerBottomSheet(
                    title = "Set expiry timer",
                    subtitle = "Choose duration",
                    initialDurationMillis = TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
                    onDismiss = { dismissedCount++ },
                    onConfirmDuration = { millis, isCustom -> confirmedSelections.add(millis to isCustom) }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_timer_button").assertIsEnabled()

        // Clear resets selection & disables confirm until a preset/custom value is picked
        composeRule.onNodeWithTag("clear_timer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_timer_button").assertIsNotEnabled()
        assertTrue(confirmedSelections.isEmpty())

        // Cancel dismisses without confirming
        composeRule.onNodeWithTag("cancel_timer_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, dismissedCount)
        assertTrue(confirmedSelections.isEmpty())

        // Re-select preset 7d and Confirm -> reports standard preset (isCustomSelection = false)
        composeRule.onNodeWithTag("timer_preset_7d").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_timer_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(TimerPresets.SEVEN_DAYS_MILLIS to false), confirmedSelections)
    }

    @Test
    fun `deleted swipe mode executes real restore android trash and permanent delete swipe actions`() {
        val now = 1_700_000_000_000L
        var deletedList by mutableStateOf(
            listOf(
                entity(701L, LifecycleState.IN_APP_TRASH, trashedAt = now - 10_000L, purgeAt = now + 86_400_000L),
                entity(702L, LifecycleState.IN_APP_TRASH, trashedAt = now - 20_000L, purgeAt = now + 86_400_000L),
                entity(
                    703L,
                    LifecycleState.DELETED,
                    DeletionState.TRASHED_RECOVERABLE,
                    trashedAt = now - 30_000L,
                    purgeAt = now + 86_400_000L
                )
            )
        )
        var outcome by mutableStateOf<com.ishaan.shotbin.ui.DeletedActionOutcome?>(null)
        var trashFilter by mutableStateOf(TrashFilter.READY_FOR_REMOVAL)
        var eventSeq = 0L
        val restored = mutableListOf<Long>()
        val trashed = mutableListOf<Long>()
        val permanent = mutableListOf<Long>()

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                HomeScreen(
                    uiState = ShotBinUiState(
                        deleted = deletedList,
                        activeTab = HomeTab.DELETED,
                        deletedFilter = trashFilter,
                        preferences = UserPreferences(viewMode = ViewMode.SWIPE),
                        preferencesLoaded = true,
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = true
                        ),
                        deletedActionOutcome = outcome
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
                    onSelectTab = {},
                    onSelectTrashFilter = { trashFilter = it },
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
                    onRestoreSingle = { id ->
                        restored.add(id)
                        deletedList = deletedList.filterNot { it.mediaStoreId == id }
                        outcome = com.ishaan.shotbin.ui.DeletedActionOutcome(
                            eventId = ++eventSeq,
                            mediaIds = setOf(id),
                            action = com.ishaan.shotbin.ui.DeletedActionType.RESTORE,
                            status = com.ishaan.shotbin.ui.DeletedActionStatus.SUCCEEDED
                        )
                    },
                    onMoveSingleToAndroidTrash = { id ->
                        trashed.add(id)
                        deletedList = deletedList.filterNot { it.mediaStoreId == id }
                        outcome = com.ishaan.shotbin.ui.DeletedActionOutcome(
                            eventId = ++eventSeq,
                            mediaIds = setOf(id),
                            action = com.ishaan.shotbin.ui.DeletedActionType.MOVE_TO_ANDROID_TRASH,
                            status = com.ishaan.shotbin.ui.DeletedActionStatus.SUCCEEDED
                        )
                    },
                    onPermanentDeleteSingle = { id ->
                        permanent.add(id)
                        deletedList = deletedList.filterNot { it.mediaStoreId == id }
                        outcome = com.ishaan.shotbin.ui.DeletedActionOutcome(
                            eventId = ++eventSeq,
                            mediaIds = setOf(id),
                            action = com.ishaan.shotbin.ui.DeletedActionType.PERMANENT_DELETE,
                            status = com.ishaan.shotbin.ui.DeletedActionStatus.SUCCEEDED
                        )
                    },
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
        composeRule.onNodeWithTag("deleted_swipe_card_701").assertIsDisplayed()
        composeRule.onNodeWithText("1 of 2").assertIsDisplayed()
        composeRule.onNodeWithText("← Delete").assertDoesNotExist()
        composeRule.onNodeWithText("Keep →").assertDoesNotExist()
        composeRule.onNodeWithText("Restore →").assertDoesNotExist()
        composeRule.onNodeWithText("↓ Android Trash").assertDoesNotExist()
        composeRule.onNodeWithText("Button only").assertDoesNotExist()
        composeRule.onNodeWithTag("deleted_swipe_hint_delete").assertIsDisplayed()
        composeRule.onNodeWithTag("deleted_swipe_hint_trash").assertIsDisplayed()
        composeRule.onNodeWithTag("deleted_swipe_hint_restore").assertIsDisplayed()

        // Swipe right restores 701 and advances cleanly to 702
        composeRule.onNodeWithTag("deleted_swipe_card_701").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        assertEquals(listOf(701L), restored)
        composeRule.onNodeWithTag("deleted_swipe_card_702").assertIsDisplayed()
        composeRule.onNodeWithText("1 of 1").assertIsDisplayed()

        // Swipe down moves 702 to Android Trash -> Ready for removal is empty, switch to Android Trash for 703
        composeRule.onNodeWithTag("deleted_swipe_card_702").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(listOf(702L), trashed)
        composeRule.onNodeWithTag("trash_filter_android_trash").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deleted_swipe_card_703").assertIsDisplayed()

        // Item 703 is already in Android Trash -> swipe down does NOT re-trash and trash hint is hidden
        composeRule.onNodeWithTag("deleted_swipe_hint_trash").assertDoesNotExist()
        composeRule.onNodeWithTag("deleted_swipe_card_703").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(listOf(702L), trashed)
        assertTrue(permanent.isEmpty())

        // Swipe left permanently deletes 703 directly (no ShotBin confirmation dialog) -> empty state
        composeRule.onNodeWithTag("deleted_swipe_card_703").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permanent_delete_confirm_dialog").assertDoesNotExist()
        assertEquals(listOf(703L), permanent)
        composeRule.onNodeWithTag("swipe_mode_empty_state").assertIsDisplayed()
    }

    @Test
    fun `deleted detail sheet supports horizontal item navigation and clean hierarchy`() {
        val now = 1_700_000_000_000L
        val deletedItems = listOf(
            entity(801L, LifecycleState.IN_APP_TRASH, trashedAt = now - 5_000L, purgeAt = now + 10L * 86_400_000L),
            entity(802L, LifecycleState.IN_APP_TRASH, trashedAt = now - 15_000L, purgeAt = now + 20L * 86_400_000L)
        )
        var selectedId by mutableStateOf(801L)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                val activeItem = deletedItems.first { it.mediaStoreId == selectedId }
                ScreenshotDetailBottomSheet(
                    item = activeItem,
                    deletedItems = deletedItems,
                    onSelectItem = { selectedId = it },
                    onDismiss = {},
                    onKeep = {},
                    onChangeTimer = {},
                    onStageDelete = {},
                    onRestoreFromDeleted = {},
                    onMoveToAndroidTrash = {},
                    onPermanentDelete = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_media_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_filename").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_status_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_retention_info").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_metadata_line").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_restore_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_android_trash_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_permanent_delete_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("detail_media_preview").performScrollTo()
        composeRule.onNodeWithTag("detail_deleted_position_indicator").assertIsDisplayed()
        composeRule.onNodeWithText("1 of 2").assertIsDisplayed()

        // Swipe left inside preview navigates to second Deleted item
        composeRule.onNodeWithTag("detail_media_preview").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(802L, selectedId)
        composeRule.onNodeWithText("2 of 2").assertIsDisplayed()

        // Swipe right navigates back to first Deleted item
        composeRule.onNodeWithTag("detail_media_preview").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        assertEquals(801L, selectedId)
        composeRule.onNodeWithText("1 of 2").assertIsDisplayed()
    }

    @Test
    fun `adaptive media preview preserves portrait landscape square and tall proportions without forced 16_10 crop`() {
        var aspectRatio by mutableStateOf(9f / 19.5f)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                Box(modifier = Modifier.width(340.dp)) {
                    AdaptiveMediaPreview(
                        contentUri = "shotbin://sample/aspect",
                        contentDescription = "Aspect test",
                        aspectRatioOverride = aspectRatio,
                        maxHeight = 400.dp,
                        previewTag = "aspect_preview"
                    )
                }
            }
        }

        // Portrait 9:19.5 -> height > width
        composeRule.waitForIdle()
        val portraitBounds = composeRule.onNodeWithTag("aspect_preview").getUnclippedBoundsInRoot()
        val portraitW = portraitBounds.right.value - portraitBounds.left.value
        val portraitH = portraitBounds.bottom.value - portraitBounds.top.value
        assertTrue("Expected portrait height > width ($portraitW x $portraitH)", portraitH > portraitW)

        // Landscape 16:9 -> width > height
        aspectRatio = 16f / 9f
        composeRule.waitForIdle()
        val landscapeBounds = composeRule.onNodeWithTag("aspect_preview").getUnclippedBoundsInRoot()
        val landscapeW = landscapeBounds.right.value - landscapeBounds.left.value
        val landscapeH = landscapeBounds.bottom.value - landscapeBounds.top.value
        assertTrue("Expected landscape width > height ($landscapeW x $landscapeH)", landscapeW > landscapeH)

        // Square 1:1 -> width == height (within 2dp)
        aspectRatio = 1f
        composeRule.waitForIdle()
        val squareBounds = composeRule.onNodeWithTag("aspect_preview").getUnclippedBoundsInRoot()
        val squareW = squareBounds.right.value - squareBounds.left.value
        val squareH = squareBounds.bottom.value - squareBounds.top.value
        assertTrue("Expected square proportions ($squareW x $squareH)", kotlin.math.abs(squareW - squareH) < 2f)

        // Very tall screenshot 9:30 -> bounded height > width, no clipping distortion
        aspectRatio = 9f / 30f
        composeRule.waitForIdle()
        val tallBounds = composeRule.onNodeWithTag("aspect_preview").getUnclippedBoundsInRoot()
        val tallW = tallBounds.right.value - tallBounds.left.value
        val tallH = tallBounds.bottom.value - tallBounds.top.value
        assertTrue("Expected tall height > width ($tallW x $tallH)", tallH > tallW)
    }

    @Test
    fun `inbox needs review swipe down schedules item and updates scheduled count while keeping user in needs review`() {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val viewModel = ShotBinViewModel(container)

        runBlocking(Dispatchers.IO) {
            container.database.clearAllTables()
            val now = System.currentTimeMillis()
            container.lifecycleEngine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = 9601L,
                    contentUri = "shotbin://test/9601",
                    displayName = "Review_9601.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 500L,
                    dateAddedMillis = now - 2_000L
                )
            )
            container.lifecycleEngine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = 9602L,
                    contentUri = "shotbin://test/9602",
                    displayName = "Review_9602.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 500L,
                    dateAddedMillis = now - 1_000L
                )
            )
        }
        viewModel.setDefaultTimer(TimerPresets.ONE_HOUR_MILLIS)
        viewModel.setViewMode(ViewMode.SWIPE)
        viewModel.selectTab(HomeTab.PENDING)
        viewModel.selectInboxFilter(InboxFilter.NEEDS_REVIEW)

        lateinit var latestState: ShotBinUiState
        composeRule.setContent {
            val uiState by viewModel.uiState.collectAsState()
            latestState = uiState
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                HomeScreen(
                    uiState = uiState,
                    snackbarHostState = remember { SnackbarHostState() },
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
                    onApplyDefaultTimer = viewModel::applyDefaultTimer,
                    onKeepSingle = viewModel::markKept,
                    onSetTimerSingle = {
                        viewModel.openTimerPickerFor(
                            ids = listOf(it.mediaStoreId),
                            initialDurationMillis = it.timerDurationMillis ?: uiState.preferences.defaultTimerMillis
                        )
                    },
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
                    onSelectInboxFilter = viewModel::selectInboxFilter,
                    onTestPopup = {}
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.preferencesLoaded &&
                latestState.preferences.viewMode == ViewMode.SWIPE &&
                latestState.preferences.defaultTimerMillis == TimerPresets.ONE_HOUR_MILLIS &&
                latestState.inboxFilter == InboxFilter.NEEDS_REVIEW &&
                latestState.inboxNeedsReviewItems.size == 2 &&
                latestState.swipeItemsForTab(HomeTab.PENDING).size == 2
        }
        composeRule.waitForIdle()

        val firstId = latestState.swipeItemsForTab(HomeTab.PENDING).first().mediaStoreId
        val secondId = latestState.swipeItemsForTab(HomeTab.PENDING).last().mediaStoreId

        composeRule.onNodeWithTag("media_swipe_card_$firstId").performTouchInput { swipeDown() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.inboxNeedsReviewItems.size == 1 &&
                latestState.inboxScheduledItems.size == 1 &&
                latestState.swipeItemsForTab(HomeTab.PENDING).firstOrNull()?.mediaStoreId == secondId
        }

        assertEquals(InboxFilter.NEEDS_REVIEW, latestState.inboxFilter)
        assertTrue(latestState.inboxScheduledItems.any { it.mediaStoreId == firstId })

        // Switch to Scheduled -> shows newly scheduled card cleanly
        composeRule.onNodeWithTag("inbox_filter_scheduled").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.inboxFilter == InboxFilter.SCHEDULED &&
                latestState.swipeItemsForTab(HomeTab.PENDING).any { it.mediaStoreId == firstId }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_swipe_card_$firstId").assertIsDisplayed()
        composeRule.onNodeWithText("Edit Timer").assertIsDisplayed()
    }

    @Test
    fun `inbox scheduled swipe down opens change timer preselected, cancel preserves state, confirm updates expiry`() {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val viewModel = ShotBinViewModel(container)
        val initialDuration = TimerPresets.ONE_HOUR_MILLIS

        runBlocking(Dispatchers.IO) {
            container.database.clearAllTables()
            val now = System.currentTimeMillis()
            container.lifecycleEngine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = 9701L,
                    contentUri = "shotbin://test/9701",
                    displayName = "Scheduled_9701.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 500L,
                    dateAddedMillis = now - 2_000L
                )
            )
            container.lifecycleEngine.assignTimer(9701L, initialDuration, isCustomOverride = false)
            container.lifecycleEngine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = 9702L,
                    contentUri = "shotbin://test/9702",
                    displayName = "Scheduled_9702.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 500L,
                    dateAddedMillis = now - 1_000L
                )
            )
            container.lifecycleEngine.assignTimer(9702L, TimerPresets.TWENTY_FOUR_HOURS_MILLIS, isCustomOverride = false)
        }
        viewModel.setDefaultTimer(TimerPresets.TWENTY_FOUR_HOURS_MILLIS)
        viewModel.setSwipeLeftAction(SwipeAction.DELETE)
        viewModel.setSwipeRightAction(SwipeAction.KEEP)
        viewModel.setViewMode(ViewMode.SWIPE)
        viewModel.selectTab(HomeTab.PENDING)
        viewModel.selectInboxFilter(InboxFilter.SCHEDULED)

        lateinit var latestState: ShotBinUiState
        composeRule.setContent {
            val uiState by viewModel.uiState.collectAsState()
            latestState = uiState
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                HomeScreen(
                    uiState = uiState,
                    snackbarHostState = remember { SnackbarHostState() },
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
                    onApplyDefaultTimer = viewModel::applyDefaultTimer,
                    onKeepSingle = viewModel::markKept,
                    onSetTimerSingle = {
                        viewModel.openTimerPickerFor(
                            ids = listOf(it.mediaStoreId),
                            initialDurationMillis = it.timerDurationMillis ?: uiState.preferences.defaultTimerMillis
                        )
                    },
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
                    onSelectInboxFilter = viewModel::selectInboxFilter,
                    onTestPopup = {}
                )

                if (uiState.timerPickerTargetIds.isNotEmpty()) {
                    TimerPickerBottomSheet(
                        title = "Schedule cleanup timer",
                        subtitle = "Choose duration",
                        initialDurationMillis = uiState.timerPickerInitialMillis,
                        onDismiss = viewModel::closeTimerPicker,
                        onConfirmDuration = { durationMillis, isCustomSelection ->
                            viewModel.applyTimer(uiState.timerPickerTargetIds, durationMillis, isCustomSelection)
                        }
                    )
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.preferencesLoaded &&
                latestState.preferences.viewMode == ViewMode.SWIPE &&
                latestState.preferences.swipeLeftAction == SwipeAction.DELETE &&
                latestState.preferences.swipeRightAction == SwipeAction.KEEP &&
                latestState.inboxFilter == InboxFilter.SCHEDULED &&
                latestState.swipeItemsForTab(HomeTab.PENDING).firstOrNull()?.mediaStoreId == 9701L
        }
        composeRule.waitForIdle()

        val initialExpiry = latestState.inboxScheduledItems.first { it.mediaStoreId == 9701L }.expiresAtMillis

        // Swipe down on Scheduled card -> opens Change Timer picker (does NOT apply default timer or dismiss card)
        composeRule.onNodeWithTag("media_swipe_card_9701").performTouchInput { swipeDown() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            latestState.timerPickerTargetIds == listOf(9701L)
        }
        composeRule.onNodeWithTag("timer_picker_sheet").assertIsDisplayed()
        assertEquals(initialDuration, latestState.timerPickerInitialMillis)
        assertTrue(latestState.swipeItemsForTab(HomeTab.PENDING).any { it.mediaStoreId == 9701L })

        // Cancel picker -> preserves timer and expiry unchanged
        composeRule.onNodeWithTag("cancel_timer_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            latestState.timerPickerTargetIds.isEmpty()
        }
        val afterCancel = runBlocking { container.database.screenshotDao().getById(9701L)!! }
        assertEquals(initialDuration, afterCancel.timerDurationMillis)
        assertEquals(initialExpiry, afterCancel.expiresAtMillis)

        // Swipe down again and confirm 7d -> updates duration while staying in Scheduled
        composeRule.onNodeWithTag("media_swipe_card_9701").performTouchInput { swipeDown() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            latestState.timerPickerTargetIds == listOf(9701L)
        }
        composeRule.onNodeWithTag("timer_preset_7d").performClick()
        composeRule.onNodeWithTag("confirm_timer_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.timerPickerTargetIds.isEmpty() &&
                latestState.inboxScheduledItems.any {
                    it.mediaStoreId == 9701L && it.timerDurationMillis == TimerPresets.SEVEN_DAYS_MILLIS
                } &&
                latestState.swipeItemsForTab(HomeTab.PENDING).firstOrNull()?.mediaStoreId == 9702L
        }
        composeRule.waitForIdle()
        assertEquals(InboxFilter.SCHEDULED, latestState.inboxFilter)
        assertTrue(latestState.swipeItemsForTab(HomeTab.PENDING).any { it.mediaStoreId == 9701L })

        // Scheduled orders by earliest expiry first: 9702 (24h) is now on top, followed by 9701 (7d).
        // Swipe right on 9702 moves it to Saved, revealing 9701; swipe left on 9701 moves it to Trash.
        composeRule.onNodeWithTag("media_swipe_card_9702").performTouchInput { swipeRight() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.kept.any { it.mediaStoreId == 9702L && it.lifecycleState == LifecycleState.KEPT } &&
                latestState.swipeItemsForTab(HomeTab.PENDING).firstOrNull()?.mediaStoreId == 9701L
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_swipe_card_9701").performTouchInput { swipeLeft() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.deleted.any { it.mediaStoreId == 9701L && it.lifecycleState == LifecycleState.IN_APP_TRASH } &&
                latestState.inboxScheduledItems.isEmpty()
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h915dp")
    fun `inbox needs review swipe down on stale and negative-id items persists TIMED, survives reconcile and restart, and schedules future WorkManager expiry`() {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val viewModel = ShotBinViewModel(container)
        val now = System.currentTimeMillis()
        val staleDetectedAt = now - 8L * TimerPresets.ONE_HOUR_MILLIS

        val staleQueuedId = 9801L
        val negativePickerId = -9802L

        runBlocking(Dispatchers.IO) {
            container.database.clearAllTables()
            container.database.screenshotDao().insertIfAbsent(
                ScreenshotEntity(
                    mediaStoreId = staleQueuedId,
                    contentUri = "shotbin://test/$staleQueuedId",
                    displayName = "Stale_9801.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 640L,
                    dateAddedMillis = staleDetectedAt,
                    detectedAtMillis = staleDetectedAt,
                    popupPresentedAtMillis = staleDetectedAt,
                    lifecycleState = LifecycleState.PENDING_DECISION,
                    decisionQueueState = DecisionQueueState.QUEUED,
                    decisionQueuedAtMillis = staleDetectedAt
                )
            )
            container.database.screenshotDao().insertIfAbsent(
                ScreenshotEntity(
                    mediaStoreId = negativePickerId,
                    contentUri = "content://media/picker/0/com.android.providers.media.photopicker/media/9802",
                    displayName = "Imported_9802.png",
                    relativePath = "Imported via Photo Picker",
                    sizeBytes = 640L,
                    dateAddedMillis = now - 1_000L,
                    detectedAtMillis = now - 1_000L,
                    lifecycleState = LifecycleState.PENDING_DECISION
                )
            )
        }
        viewModel.setDefaultTimer(TimerPresets.ONE_HOUR_MILLIS)
        viewModel.setViewMode(ViewMode.SWIPE)
        viewModel.selectTab(HomeTab.PENDING)
        viewModel.selectInboxFilter(InboxFilter.NEEDS_REVIEW)

        lateinit var latestState: ShotBinUiState
        composeRule.setContent {
            val uiState by viewModel.uiState.collectAsState()
            latestState = uiState
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                HomeScreen(
                    uiState = uiState,
                    snackbarHostState = remember { SnackbarHostState() },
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
                    onApplyDefaultTimer = viewModel::applyDefaultTimer,
                    onKeepSingle = viewModel::markKept,
                    onSetTimerSingle = {
                        viewModel.openTimerPickerFor(
                            ids = listOf(it.mediaStoreId),
                            initialDurationMillis = it.timerDurationMillis ?: uiState.preferences.defaultTimerMillis
                        )
                    },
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
                    onSelectInboxFilter = viewModel::selectInboxFilter,
                    onTestPopup = {}
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.preferencesLoaded &&
                latestState.preferences.viewMode == ViewMode.SWIPE &&
                latestState.preferences.defaultTimerMillis == TimerPresets.ONE_HOUR_MILLIS &&
                latestState.inboxNeedsReviewItems.size == 2 &&
                latestState.swipeItemsForTab(HomeTab.PENDING).firstOrNull()?.mediaStoreId == negativePickerId
        }
        composeRule.waitForIdle()

        // Swipe down on negative Photo Picker ID first
        composeRule.onNodeWithTag("media_swipe_card_$negativePickerId").performTouchInput { swipeDown() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.inboxNeedsReviewItems.size == 1 &&
                latestState.inboxScheduledItems.any { it.mediaStoreId == negativePickerId } &&
                latestState.swipeItemsForTab(HomeTab.PENDING).firstOrNull()?.mediaStoreId == staleQueuedId
        }
        composeRule.waitForIdle()

        // Swipe down on 8-hour-old queued item -> must become TIMED with future expiry, NOT expire immediately into Trash
        composeRule.onNodeWithTag("media_swipe_card_$staleQueuedId").performTouchInput { swipeDown() }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.inboxNeedsReviewItems.isEmpty() &&
                latestState.inboxScheduledItems.size == 2
        }

        // User stays on Needs review with empty state while Scheduled holds both items
        assertEquals(InboxFilter.NEEDS_REVIEW, latestState.inboxFilter)
        assertTrue(latestState.deleted.isEmpty())
        assertTrue(latestState.reviewedSwipeIds.isEmpty())

        // Verify Room persistence, WorkManager scheduling, and immunity against timer reconciliation
        runBlocking(Dispatchers.IO) {
            val reconciledTrash = container.lifecycleEngine.reconcileTimers()
            assertTrue(reconciledTrash.isEmpty())

            val afterNow = System.currentTimeMillis()
            val dao = container.database.screenshotDao()
            listOf(negativePickerId, staleQueuedId).forEach { id ->
                val persisted = dao.getById(id)
                assertNotNull(persisted)
                assertEquals(LifecycleState.TIMED, persisted!!.lifecycleState)
                assertEquals(TimerPresets.ONE_HOUR_MILLIS, persisted.timerDurationMillis)
                assertFalse(persisted.isCustomTimerOverride)
                assertEquals(DecisionQueueState.COMPLETED, persisted.decisionQueueState)
                assertTrue(
                    "Expected future expiresAtMillis for id=$id, got ${persisted.expiresAtMillis} <= $afterNow",
                    (persisted.expiresAtMillis ?: 0L) > afterNow
                )
                val workInfos = WorkManager.getInstance(app)
                    .getWorkInfosForUniqueWork(WorkManagerExpiryScheduler.expiryWorkName(id))
                    .get()
                assertTrue(workInfos.any { it.state == WorkInfo.State.ENQUEUED })
            }
        }

        // Simulated restart with fresh ViewModel -> both items remain in Inbox -> Scheduled
        val restartedViewModel = ShotBinViewModel(container)
        runBlocking {
            val collectJob = launch { restartedViewModel.uiState.collect {} }
            try {
                var attempts = 0
                while (attempts < 80) {
                    shadowOf(Looper.getMainLooper()).idle()
                    val s = restartedViewModel.uiState.value
                    if (s.preferencesLoaded && s.inboxScheduledItems.size == 2) {
                        break
                    }
                    kotlinx.coroutines.delay(25L)
                    attempts++
                }
                val restartedState = restartedViewModel.uiState.value
                assertTrue(restartedState.preferencesLoaded)
                assertEquals(2, restartedState.inboxScheduledItems.size)
                assertTrue(restartedState.inboxNeedsReviewItems.isEmpty())
                assertTrue(restartedState.inboxScheduledItems.any { it.mediaStoreId == staleQueuedId })
                assertTrue(restartedState.inboxScheduledItems.any { it.mediaStoreId == negativePickerId })
            } finally {
                collectJob.cancel()
            }
        }
    }

    @Test
    fun `applyDefaultTimer on missing screenshot emits error message without modifying unrelated items`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val viewModel = ShotBinViewModel(container)
        val messages = mutableListOf<String>()
        val collectJob = launch {
            viewModel.effects.collect { effect ->
                if (effect is ShotBinEffect.ShowMessage) {
                    messages.add(effect.message)
                }
            }
        }

        try {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                container.database.clearAllTables()
            }
            viewModel.applyDefaultTimer(999_999L)

            var attempts = 0
            while (attempts < 40 && messages.isEmpty()) {
                shadowOf(Looper.getMainLooper()).idle()
                kotlinx.coroutines.delay(25L)
                attempts++
            }
            assertTrue(messages.isNotEmpty())
            val timedRows = kotlinx.coroutines.withContext(Dispatchers.IO) {
                container.database.screenshotDao().getAllTimed()
            }
            assertTrue(timedRows.isEmpty())
        } finally {
            collectJob.cancel()
        }
    }
}
