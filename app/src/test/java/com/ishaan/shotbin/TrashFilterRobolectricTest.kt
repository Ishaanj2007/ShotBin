package com.ishaan.shotbin

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.DeletionMode
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.platform.DeletionAttemptResult
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.platform.MediaDeletionCoordinator
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.InboxFilter
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.ShotBinViewModel
import com.ishaan.shotbin.ui.TrashFilter
import com.ishaan.shotbin.ui.screens.HomeScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TrashFilterRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun entity(
        id: Long,
        state: LifecycleState,
        deletionState: DeletionState = DeletionState.NONE,
        trashedAt: Long? = 1_700_000_000_000L,
        purgeAt: Long? = 1_702_592_000_000L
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
    fun `trash filter defaults to Ready for removal and isolates categories across List Grid and Swipe`() {
        val readyItem = entity(9101L, LifecycleState.IN_APP_TRASH, DeletionState.NONE)
        val androidItem = entity(9102L, LifecycleState.DELETED, DeletionState.TRASHED_RECOVERABLE)
        val pendingItem = entity(9103L, LifecycleState.PENDING_DECISION)

        var activeTab by mutableStateOf(HomeTab.DELETED)
        var viewMode by mutableStateOf(ViewMode.LIST)
        var trashFilter by mutableStateOf(TrashFilter.READY_FOR_REMOVAL)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    HomeScreen(
                        uiState = ShotBinUiState(
                            pending = listOf(pendingItem),
                            deleted = listOf(readyItem, androidItem),
                            activeTab = activeTab,
                            deletedFilter = trashFilter,
                            preferences = UserPreferences(viewMode = viewMode),
                            preferencesLoaded = true,
                            permissionHealth = PermissionHealth(
                                mediaAccessLevel = MediaAccessLevel.FULL,
                                notificationsGranted = true,
                                overlayGranted = false
                            )
                        ),
                        snackbarHostState = remember { SnackbarHostState() },
                        onSelectTab = { activeTab = it },
                        onSelectTrashFilter = { trashFilter = it },
                        onSelectViewMode = { viewMode = it },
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
        }

        composeRule.waitForIdle()
        // Default Ready for removal (1) in List mode
        composeRule.onNodeWithTag("trash_filter_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("trash_filter_ready_for_removal").assertIsSelected()
        composeRule.onNodeWithText("Ready for removal (1)").assertIsDisplayed()
        composeRule.onNodeWithText("Android Trash (1)").assertIsDisplayed()
        composeRule.onNodeWithTag("deleted_move_all_android_trash").assertIsDisplayed()
        composeRule.onNodeWithTag("deleted_purge_all_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_list_view").performScrollToNode(hasTestTag("media_list_item_9101"))
        composeRule.onNodeWithTag("media_list_item_9101").assertIsDisplayed()
        composeRule.onNodeWithTag("media_list_item_9102").assertDoesNotExist()

        // Switch to Android Trash (1) in List mode -> Move-to-Android-Trash banner button hidden
        composeRule.onNodeWithTag("trash_filter_android_trash").performClick()
        composeRule.waitForIdle()
        assertEquals(TrashFilter.IN_ANDROID_TRASH, trashFilter)
        composeRule.onNodeWithTag("home_list_view").performScrollToNode(hasTestTag("deleted_queue_banner"))
        composeRule.onNodeWithTag("deleted_move_all_android_trash").assertDoesNotExist()
        composeRule.onNodeWithTag("deleted_purge_all_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_list_view").performScrollToNode(hasTestTag("media_list_item_9102"))
        composeRule.onNodeWithTag("media_list_item_9102").assertIsDisplayed()
        composeRule.onNodeWithTag("media_list_item_9101").assertDoesNotExist()

        // Filter persists into Grid mode
        viewMode = ViewMode.GRID
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trash_filter_android_trash").assertIsSelected()
        composeRule.onNodeWithTag("home_grid_view").performScrollToNode(hasTestTag("media_grid_item_9102"))
        composeRule.onNodeWithTag("media_grid_item_9102").assertIsDisplayed()
        composeRule.onNodeWithTag("media_grid_item_9101").assertDoesNotExist()

        // Filter persists into Swipe mode
        viewMode = ViewMode.SWIPE
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trash_filter_android_trash").assertIsSelected()
        composeRule.onNodeWithTag("deleted_swipe_card_9102").assertIsDisplayed()
        composeRule.onNodeWithTag("deleted_swipe_card_9101").assertDoesNotExist()

        // Switch back to Ready for removal in Swipe mode
        composeRule.onNodeWithTag("trash_filter_ready_for_removal").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deleted_swipe_card_9101").assertIsDisplayed()
        composeRule.onNodeWithTag("deleted_swipe_card_9102").assertDoesNotExist()

        // TrashFilterBar hidden on Inbox and Saved tabs
        activeTab = HomeTab.PENDING
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trash_filter_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("inbox_filter_bar").assertIsDisplayed()

        activeTab = HomeTab.KEPT
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trash_filter_bar").assertDoesNotExist()
    }

    @Test
    fun `trash empty states distinguish empty Ready for removal empty Android Trash and empty Trash`() {
        val readyItem = entity(9201L, LifecycleState.IN_APP_TRASH, DeletionState.NONE)
        val androidItem = entity(9202L, LifecycleState.DELETED, DeletionState.TRASHED_RECOVERABLE)

        var deletedList by mutableStateOf(listOf(androidItem))
        var trashFilter by mutableStateOf(TrashFilter.READY_FOR_REMOVAL)
        var viewMode by mutableStateOf(ViewMode.LIST)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    HomeScreen(
                        uiState = ShotBinUiState(
                            deleted = deletedList,
                            activeTab = HomeTab.DELETED,
                            deletedFilter = trashFilter,
                            preferences = UserPreferences(viewMode = viewMode),
                            preferencesLoaded = true,
                            permissionHealth = PermissionHealth(
                                mediaAccessLevel = MediaAccessLevel.FULL,
                                notificationsGranted = true,
                                overlayGranted = false
                            )
                        ),
                        snackbarHostState = remember { SnackbarHostState() },
                        onSelectTab = {},
                        onSelectTrashFilter = { trashFilter = it },
                        onSelectViewMode = { viewMode = it },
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
        }

        // Case 1: Ready for removal empty while Android Trash has 1 item (List mode + quick switch)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trash_filter_bar").assertIsDisplayed()
        composeRule.onNodeWithText("Nothing ready for removal").assertIsDisplayed()
        composeRule.onNodeWithTag("empty_view_android_trash_button").performClick()
        composeRule.waitForIdle()
        assertEquals(TrashFilter.IN_ANDROID_TRASH, trashFilter)
        composeRule.onNodeWithTag("home_list_view").performScrollToNode(hasTestTag("media_list_item_9202"))
        composeRule.onNodeWithTag("media_list_item_9202").assertIsDisplayed()

        // Case 2: Android Trash empty while Ready for removal has 1 item (Swipe mode + quick switch)
        deletedList = listOf(readyItem)
        viewMode = ViewMode.SWIPE
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No items in Android Trash").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_empty_switch_trash_filter").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(TrashFilter.READY_FOR_REMOVAL, trashFilter)
        composeRule.onNodeWithTag("deleted_swipe_card_9201").assertIsDisplayed()

        // Case 3: Both categories empty
        deletedList = emptyList()
        viewMode = ViewMode.LIST
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Your Trash is empty").assertIsDisplayed()
    }

    @Test
    fun `trash filter bar hides in selection mode and bulk delete dialog counts active filter only`() {
        val readyItem = entity(9301L, LifecycleState.IN_APP_TRASH, DeletionState.NONE)
        val androidItem1 = entity(9302L, LifecycleState.DELETED, DeletionState.TRASHED_RECOVERABLE)
        val androidItem2 = entity(9303L, LifecycleState.DELETED, DeletionState.TRASHED_RECOVERABLE)

        var selectedIds by mutableStateOf(emptySet<Long>())
        var trashFilter by mutableStateOf(TrashFilter.READY_FOR_REMOVAL)
        var bulkPurgeCalled = 0

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    HomeScreen(
                        uiState = ShotBinUiState(
                            deleted = listOf(readyItem, androidItem1, androidItem2),
                            activeTab = HomeTab.DELETED,
                            deletedFilter = trashFilter,
                            selectedIds = selectedIds,
                            preferences = UserPreferences(viewMode = ViewMode.LIST),
                            preferencesLoaded = true,
                            permissionHealth = PermissionHealth(
                                mediaAccessLevel = MediaAccessLevel.FULL,
                                notificationsGranted = true,
                                overlayGranted = false
                            )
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
                        onRestoreSingle = {},
                        onMoveSingleToAndroidTrash = {},
                        onPermanentDeleteSingle = {},
                        onUndoTrash = {},
                        onSelectAll = {},
                        onClearSelection = { selectedIds = emptySet() },
                        onBulkKeep = {},
                        onBulkSetTimer = {},
                        onBulkStageDelete = {},
                        onBulkRestoreDeleted = {},
                        onBulkMoveDeletedToAndroidTrash = {},
                        onBulkPermanentDelete = {},
                        onPermanentDeleteAllDeleted = { bulkPurgeCalled++ },
                        onTestPopup = {}
                    )
                }
            }
        }

        // Delete all prompt in Ready for removal (1 item, not 3)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deleted_purge_all_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete 1 item?").assertIsDisplayed()
        composeRule.onNodeWithTag("permanent_delete_cancel_button").performClick()
        composeRule.waitForIdle()

        // Selection mode hides TrashFilterBar
        selectedIds = setOf(9301L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trash_filter_bar").assertDoesNotExist()
        selectedIds = emptySet()
        composeRule.waitForIdle()

        // Switch to Android Trash -> Delete all prompt reports 2 items, not 3
        composeRule.onNodeWithTag("trash_filter_android_trash").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deleted_purge_all_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Delete 2 items?").assertIsDisplayed()
        composeRule.onNodeWithTag("permanent_delete_confirm_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, bulkPurgeCalled)
    }

    @Test
    fun `viewModel selectTrashFilter selectAll and bulk delete remain strictly scoped to active category`() {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val originalCoordinator = container.deletionCoordinator
        val now = System.currentTimeMillis()
        val recordedCalls = mutableListOf<Pair<DeletionMode, List<Long>>>()

        container.deletionCoordinator = object : MediaDeletionCoordinator(app) {
            override fun requestDeletion(
                mediaIds: List<Long>,
                uris: List<Uri>,
                mode: DeletionMode
            ): DeletionAttemptResult {
                recordedCalls.add(mode to mediaIds.sorted())
                val pi = PendingIntent.getActivity(
                    app,
                    mode.ordinal,
                    Intent("shotbin.TEST_TRASH_FILTER"),
                    PendingIntent.FLAG_IMMUTABLE
                )
                return DeletionAttemptResult.RequiresUserApproval(pi, mediaIds, mode)
            }
        }

        try {
            runBlocking(Dispatchers.IO) {
                container.database.clearAllTables()
                container.preferencesRepository.setViewMode(ViewMode.LIST)
                val dao = container.database.screenshotDao()
                dao.insertIfAbsent(entity(9401L, LifecycleState.IN_APP_TRASH, DeletionState.NONE, now, now + 86_400_000L))
                dao.insertIfAbsent(entity(9402L, LifecycleState.IN_APP_TRASH, DeletionState.NONE, now, now + 86_400_000L))
                dao.insertIfAbsent(entity(9403L, LifecycleState.DELETED, DeletionState.TRASHED_RECOVERABLE, now, now + 86_400_000L))
            }

            val viewModel = ShotBinViewModel(container)
            lateinit var latestState: ShotBinUiState
            composeRule.setContent {
                val state by viewModel.uiState.collectAsState()
                latestState = state
                ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                    HomeScreen(
                        uiState = state,
                        snackbarHostState = remember { SnackbarHostState() },
                        onSelectTab = viewModel::selectTab,
                        onSelectInboxFilter = viewModel::selectInboxFilter,
                        onSelectTrashFilter = viewModel::selectTrashFilter,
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
                        onStageDeleteSingle = {},
                        onRestoreSingle = { viewModel.restoreFromDeleted(listOf(it)) },
                        onMoveSingleToAndroidTrash = { viewModel.moveDeletedToAndroidTrash(listOf(it)) },
                        onPermanentDeleteSingle = { viewModel.permanentlyDeleteFromDeleted(listOf(it)) },
                        onUndoTrash = {},
                        onSelectAll = viewModel::selectAllInActiveTab,
                        onClearSelection = viewModel::clearSelection,
                        onBulkKeep = viewModel::markSelectedKept,
                        onBulkSetTimer = {},
                        onBulkStageDelete = viewModel::stageSelectedForDeletion,
                        onBulkRestoreDeleted = viewModel::restoreSelectedFromDeleted,
                        onBulkMoveDeletedToAndroidTrash = viewModel::moveSelectedDeletedToAndroidTrash,
                        onBulkPermanentDelete = viewModel::permanentlyDeleteSelectedFromDeleted,
                        onMoveAllQueueToAndroidTrash = viewModel::moveAllInQueueToAndroidTrash,
                        onPermanentDeleteAllDeleted = viewModel::permanentlyDeleteAllDeleted,
                        onTestPopup = {}
                    )
                }
            }

            viewModel.selectTab(HomeTab.DELETED)
            viewModel.selectInboxFilter(InboxFilter.SCHEDULED)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                latestState.activeTab == HomeTab.DELETED && latestState.deleted.size == 3
            }

            // Default is READY_FOR_REMOVAL; total Trash count stays 3
            assertEquals(TrashFilter.READY_FOR_REMOVAL, latestState.deletedFilter)
            assertEquals(3, latestState.deleted.size)
            composeRule.onNodeWithTag("workspace_destination_count").assertTextEquals("3")
            assertEquals(listOf(9401L, 9402L), latestState.itemsForTab().map { it.mediaStoreId }.sorted())

            // Select All selects ONLY Ready for removal items
            viewModel.selectAllInActiveTab()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                latestState.selectedIds == setOf(9401L, 9402L)
            }

            // Switching to Android Trash clears selection & leaves InboxFilter untouched
            viewModel.selectTrashFilter(TrashFilter.IN_ANDROID_TRASH)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                latestState.deletedFilter == TrashFilter.IN_ANDROID_TRASH && latestState.selectedIds.isEmpty()
            }
            assertEquals(InboxFilter.SCHEDULED, latestState.inboxFilter)
            assertEquals(listOf(9403L), latestState.itemsForTab().map { it.mediaStoreId })

            // Select All on Android Trash selects ONLY Android Trash item
            viewModel.selectAllInActiveTab()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                latestState.selectedIds == setOf(9403L)
            }
            viewModel.clearSelection()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                latestState.selectedIds.isEmpty()
            }

            // moveAllInQueueToAndroidTrash must do nothing while viewing Android Trash
            viewModel.moveAllInQueueToAndroidTrash()
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.waitForIdle()
            assertTrue(recordedCalls.isEmpty())

            // permanentlyDeleteAllDeleted while on Android Trash touches ONLY 9403L
            viewModel.permanentlyDeleteAllDeleted()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                recordedCalls.size == 1
            }
            assertEquals(DeletionMode.PERMANENT_DELETE to listOf(9403L), recordedCalls.last())
            viewModel.onDeletionConsentResult(false)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                !latestState.isDeletedOperationInProgress
            }

            // Switch back to Ready for removal -> moveAllInQueue touches ONLY 9401 & 9402
            viewModel.selectTrashFilter(TrashFilter.READY_FOR_REMOVAL)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                latestState.deletedFilter == TrashFilter.READY_FOR_REMOVAL
            }
            viewModel.moveAllInQueueToAndroidTrash()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                recordedCalls.size == 2
            }
            assertEquals(DeletionMode.MOVE_TO_TRASH to listOf(9401L, 9402L), recordedCalls.last())
            viewModel.onDeletionConsentResult(false)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                !latestState.isDeletedOperationInProgress
            }

            // permanentlyDeleteAllDeleted while on Ready for removal touches ONLY 9401 & 9402
            viewModel.permanentlyDeleteAllDeleted()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                recordedCalls.size == 3
            }
            assertEquals(DeletionMode.PERMANENT_DELETE to listOf(9401L, 9402L), recordedCalls.last())
            viewModel.onDeletionConsentResult(false)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                !latestState.isDeletedOperationInProgress
            }

            // Switching tabs preserves selected TrashFilter
            viewModel.selectTrashFilter(TrashFilter.IN_ANDROID_TRASH)
            viewModel.selectTab(HomeTab.PENDING)
            composeRule.waitForIdle()
            viewModel.selectTab(HomeTab.DELETED)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                latestState.activeTab == HomeTab.DELETED && latestState.deletedFilter == TrashFilter.IN_ANDROID_TRASH
            }
            assertEquals(TrashFilter.IN_ANDROID_TRASH, latestState.deletedFilter)
        } finally {
            container.deletionCoordinator = originalCoordinator
            runBlocking(Dispatchers.IO) {
                container.database.clearAllTables()
            }
        }
    }
}
