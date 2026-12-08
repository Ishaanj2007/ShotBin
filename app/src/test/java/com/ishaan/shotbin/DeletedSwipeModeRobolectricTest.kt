package com.ishaan.shotbin

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.DeletionMode
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.platform.DeletionAttemptResult
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.platform.MediaDeletionCoordinator
import com.ishaan.shotbin.ui.DeletedActionStatus
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinEffect
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.ShotBinViewModel
import com.ishaan.shotbin.ui.TrashFilter
import com.ishaan.shotbin.ui.screens.HomeScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeletedSwipeModeRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: ShotBinApplication
    private lateinit var container: ShotBinContainer
    private lateinit var originalCoordinator: MediaDeletionCoordinator

    private class FakeMediaDeletionCoordinator(
        private val context: Context
    ) : MediaDeletionCoordinator(context) {

        var trashRequestCalls = 0
        var permanentDeleteCalls = 0
        var untrashCalls = 0
        var nextTrashResult: ((List<Long>, List<Uri>) -> DeletionAttemptResult)? = null
        var nextPermanentDeleteResult: ((List<Long>, List<Uri>) -> DeletionAttemptResult)? = null
        var nextUntrashReturnsIntent: Boolean = true

        fun fakePendingIntent(): PendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent("com.ishaan.shotbin.TEST_CONSENT"),
            PendingIntent.FLAG_IMMUTABLE
        )

        override fun requestDeletion(
            mediaIds: List<Long>,
            uris: List<Uri>,
            mode: DeletionMode
        ): DeletionAttemptResult {
            return when (mode) {
                DeletionMode.MOVE_TO_TRASH -> {
                    trashRequestCalls++
                    nextTrashResult?.invoke(mediaIds, uris)
                        ?: DeletionAttemptResult.RequiresUserApproval(
                            pendingIntent = fakePendingIntent(),
                            mediaIds = mediaIds,
                            mode = DeletionMode.MOVE_TO_TRASH
                        )
                }
                DeletionMode.PERMANENT_DELETE -> {
                    permanentDeleteCalls++
                    nextPermanentDeleteResult?.invoke(mediaIds, uris)
                        ?: DeletionAttemptResult.RequiresUserApproval(
                            pendingIntent = fakePendingIntent(),
                            mediaIds = mediaIds,
                            mode = DeletionMode.PERMANENT_DELETE
                        )
                }
            }
        }

        override fun createUntrashRequest(uris: List<Uri>): PendingIntent? {
            untrashCalls++
            return if (nextUntrashReturnsIntent) fakePendingIntent() else null
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        container = app.container
        originalCoordinator = container.deletionCoordinator
        runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            container.database.clearAllTables()
            container.preferencesRepository.setViewMode(ViewMode.SWIPE)
        }
    }

    @After
    fun tearDown() {
        container.deletionCoordinator = originalCoordinator
        runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            container.database.clearAllTables()
        }
    }

    private fun deletedEntity(
        id: Long,
        inShotBinQueue: Boolean = true
    ): ScreenshotEntity {
        val now = System.currentTimeMillis()
        return ScreenshotEntity(
            mediaStoreId = id,
            contentUri = "content://media/external/images/media/$id",
            displayName = "Screenshot_$id.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = now - id * 1000L,
            detectedAtMillis = now - id * 1000L,
            lifecycleState = if (inShotBinQueue) LifecycleState.IN_APP_TRASH else LifecycleState.DELETED,
            deletionState = if (inShotBinQueue) DeletionState.NONE else DeletionState.TRASHED_RECOVERABLE,
            trashedAtMillis = now - 60_000L,
            purgeAtMillis = now + 29L * 24L * 3_600_000L
        )
    }

    private fun seedEntities(vararg entities: ScreenshotEntity) {
        runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            val dao = container.database.screenshotDao()
            entities.forEach { entity ->
                val rowId = dao.insertIfAbsent(entity)
                if (rowId == -1L) {
                    dao.update(entity)
                }
            }
        }
    }

    private fun mountDeletedSwipeScreen(
        viewModel: ShotBinViewModel,
        emittedMessages: MutableList<String>,
        consentRequests: MutableList<ShotBinEffect.LaunchDeletionConsent>,
        onStateUpdate: (ShotBinUiState) -> Unit
    ) {
        viewModel.setViewMode(ViewMode.SWIPE)
        viewModel.selectTab(HomeTab.DELETED)

        composeRule.setContent {
            val uiState by viewModel.uiState.collectAsState()
            onStateUpdate(uiState)

            LaunchedEffect(Unit) {
                launch {
                    viewModel.effects.collect { effect ->
                        when (effect) {
                            is ShotBinEffect.ShowMessage -> emittedMessages.add(effect.message)
                            is ShotBinEffect.LaunchDeletionConsent -> consentRequests.add(effect)
                            else -> Unit
                        }
                    }
                }
            }

            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                HomeScreen(
                    uiState = uiState.copy(
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = true
                        )
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
                    onSelectTab = viewModel::selectTab,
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
                    onApplyDefaultTimer = viewModel::applyDefaultTimer,
                    onKeepSingle = viewModel::markKept,
                    onSetTimerSingle = {},
                    onStageDeleteSingle = { viewModel.stageForDeletion(listOf(it)) },
                    onRestoreSingle = { viewModel.restoreFromDeleted(listOf(it)) },
                    onMoveSingleToAndroidTrash = { viewModel.moveDeletedToAndroidTrash(listOf(it)) },
                    onPermanentDeleteSingle = { viewModel.permanentlyDeleteFromDeleted(listOf(it)) },
                    onUndoTrash = viewModel::triggerUndoFromTrash,
                    onSelectAll = viewModel::selectAllInActiveTab,
                    onClearSelection = viewModel::clearSelection,
                    onBulkKeep = viewModel::markSelectedKept,
                    onBulkSetTimer = {},
                    onBulkStageDelete = viewModel::stageSelectedForDeletion,
                    onBulkRestoreDeleted = viewModel::restoreSelectedFromDeleted,
                    onBulkMoveDeletedToAndroidTrash = viewModel::moveSelectedDeletedToAndroidTrash,
                    onBulkPermanentDelete = viewModel::permanentlyDeleteSelectedFromDeleted,
                    onTestPopup = {},
                    onDismissDeletedInlineError = viewModel::clearDeletedInlineError
                )
            }
        }
    }

    @Test
    fun `swipe right restores in-app queue item advances to next item and emits zero snackbars`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app)
        container.deletionCoordinator = fakeCoordinator
        seedEntities(
            deletedEntity(1001L, inShotBinQueue = true),
            deletedEntity(1002L, inShotBinQueue = true)
        )

        val viewModel = ShotBinViewModel(container)
        val messages = mutableListOf<String>()
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        lateinit var latestState: ShotBinUiState

        mountDeletedSwipeScreen(viewModel, messages, consents) { latestState = it }

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.preferencesLoaded &&
                latestState.activeTab == HomeTab.DELETED &&
                latestState.swipeItemsForTab(HomeTab.DELETED).size == 2
        }

        val firstId = latestState.swipeItemsForTab(HomeTab.DELETED).first().mediaStoreId
        val secondId = latestState.swipeItemsForTab(HomeTab.DELETED)[1].mediaStoreId

        composeRule.onNodeWithTag("deleted_swipe_card_$firstId").assertIsDisplayed()
        composeRule.onNodeWithTag("deleted_swipe_card_$firstId").performTouchInput { swipeRight() }

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).map { it.mediaStoreId } == listOf(secondId)
        }

        val restoredInDb = runBlocking { container.database.screenshotDao().getById(firstId) }
        assertEquals(LifecycleState.PENDING_DECISION, restoredInDb?.lifecycleState)
        composeRule.onNodeWithTag("deleted_swipe_card_$secondId").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_action_restore").assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("swipe_action_android_trash").assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("swipe_action_permanent_delete").assertIsDisplayed().assertIsEnabled()
        assertTrue("Expected zero snackbars, got $messages", messages.isEmpty())
    }

    @Test
    fun `swipe right on android trash item waits for untrash consent RESULT_OK and cancels cleanly`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app)
        container.deletionCoordinator = fakeCoordinator
        seedEntities(deletedEntity(2001L, inShotBinQueue = false))

        val viewModel = ShotBinViewModel(container)
        val messages = mutableListOf<String>()
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        lateinit var latestState: ShotBinUiState

        mountDeletedSwipeScreen(viewModel, messages, consents) { latestState = it }
        viewModel.selectTrashFilter(TrashFilter.IN_ANDROID_TRASH)

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).any { it.mediaStoreId == 2001L }
        }

        // Swipe right launches Android untrash consent (no ShotBin extra dialog)
        composeRule.onNodeWithTag("deleted_swipe_card_2001").performTouchInput { swipeRight() }
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 1 && latestState.isDeletedOperationInProgress
        }

        // Card is NOT optimistically removed while awaiting Android consent; buttons are locked
        composeRule.onNodeWithTag("deleted_swipe_card_2001").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_action_restore").assertIsNotEnabled()
        composeRule.onNodeWithTag("swipe_action_permanent_delete").assertIsNotEnabled()
        val beforeConsent = runBlocking { container.database.screenshotDao().getById(2001L) }
        assertEquals(LifecycleState.DELETED, beforeConsent?.lifecycleState)

        // Cancel Android consent -> item remains visible, buttons re-enable, zero snackbars
        viewModel.onDeletionConsentResult(approved = false)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            !latestState.isDeletedOperationInProgress &&
                latestState.deletedActionOutcome?.status == DeletedActionStatus.CANCELLED
        }
        composeRule.onNodeWithTag("deleted_swipe_card_2001").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_action_restore").assertIsEnabled()
        assertTrue(messages.isEmpty())

        // Swipe right again and approve Android consent -> transitions to Pending & empty Deleted state
        composeRule.onNodeWithTag("deleted_swipe_card_2001").performTouchInput { swipeRight() }
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 2
        }
        viewModel.onDeletionConsentResult(approved = true)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).isEmpty()
        }

        val afterConsent = runBlocking { container.database.screenshotDao().getById(2001L) }
        assertEquals(LifecycleState.PENDING_DECISION, afterConsent?.lifecycleState)
        composeRule.onNodeWithTag("swipe_mode_empty_state").assertIsDisplayed()
        assertTrue("Expected zero snackbars after untrash, got $messages", messages.isEmpty())
    }

    @Test
    fun `swipe down moves queue item to android trash only after RESULT_OK and handles cancel cleanly`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app)
        container.deletionCoordinator = fakeCoordinator
        seedEntities(
            deletedEntity(3001L, inShotBinQueue = true),
            deletedEntity(3002L, inShotBinQueue = true)
        )

        val viewModel = ShotBinViewModel(container)
        val messages = mutableListOf<String>()
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        lateinit var latestState: ShotBinUiState

        mountDeletedSwipeScreen(viewModel, messages, consents) { latestState = it }

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).size == 2
        }

        val firstId = latestState.swipeItemsForTab(HomeTab.DELETED).first().mediaStoreId
        val secondId = latestState.swipeItemsForTab(HomeTab.DELETED)[1].mediaStoreId

        // Swipe down launches Android Trash consent directly (no extra ShotBin confirmation dialog)
        composeRule.onNodeWithTag("deleted_swipe_card_$firstId").performTouchInput { swipeDown() }
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 1 && latestState.isDeletedOperationInProgress
        }
        composeRule.onNodeWithTag("permanent_delete_confirm_dialog").assertDoesNotExist()

        // While awaiting consent, rapid repeated swipe down & button taps do NOT duplicate requests
        composeRule.onNodeWithTag("deleted_swipe_card_$firstId").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(1, fakeCoordinator.trashRequestCalls)
        composeRule.onNodeWithTag("deleted_swipe_card_$firstId").assertIsDisplayed()

        // Cancel Android consent -> stays on firstId, DB unchanged, buttons re-enable, zero snackbars
        viewModel.onDeletionConsentResult(approved = false)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            !latestState.isDeletedOperationInProgress &&
                latestState.deletedActionOutcome?.status == DeletedActionStatus.CANCELLED
        }
        assertEquals(
            LifecycleState.IN_APP_TRASH,
            runBlocking { container.database.screenshotDao().getById(firstId) }?.lifecycleState
        )
        composeRule.onNodeWithTag("deleted_swipe_card_$firstId").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_action_android_trash").assertIsEnabled()
        assertTrue(messages.isEmpty())

        // Swipe down again and approve Android Trash -> updates DB, advances deck to secondId, zero snackbars
        composeRule.onNodeWithTag("deleted_swipe_card_$firstId").performTouchInput { swipeDown() }
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 2
        }
        viewModel.onDeletionConsentResult(approved = true)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).map { it.mediaStoreId } == listOf(secondId)
        }

        val trashedInDb = runBlocking { container.database.screenshotDao().getById(firstId) }
        assertEquals(LifecycleState.DELETED, trashedInDb?.lifecycleState)
        assertEquals(DeletionState.TRASHED_RECOVERABLE, trashedInDb?.deletionState)
        composeRule.onNodeWithTag("deleted_swipe_card_$secondId").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_action_restore").assertIsDisplayed().assertIsEnabled()
        assertTrue("Expected zero snackbars after Android Trash, got $messages", messages.isEmpty())
    }

    @Test
    fun `swipe down on item already in android trash does not re-trash and hides trash button`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app)
        container.deletionCoordinator = fakeCoordinator
        seedEntities(deletedEntity(4001L, inShotBinQueue = false))

        val viewModel = ShotBinViewModel(container)
        val messages = mutableListOf<String>()
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        lateinit var latestState: ShotBinUiState

        mountDeletedSwipeScreen(viewModel, messages, consents) { latestState = it }
        viewModel.selectTrashFilter(TrashFilter.IN_ANDROID_TRASH)

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).any { it.mediaStoreId == 4001L }
        }

        composeRule.onNodeWithTag("swipe_action_android_trash").assertDoesNotExist()
        composeRule.onNodeWithTag("deleted_swipe_hint_trash").assertDoesNotExist()
        composeRule.onNodeWithTag("deleted_swipe_card_4001").performTouchInput { swipeDown() }
        composeRule.waitForIdle()

        assertEquals(0, fakeCoordinator.trashRequestCalls)
        assertTrue(consents.isEmpty())
        assertTrue(messages.isEmpty())
        composeRule.onNodeWithTag("deleted_swipe_card_4001").assertIsDisplayed()
    }

    @Test
    fun `failed trash or restore shows restrained inline error above card without blocking buttons`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app).apply {
            nextTrashResult = { _, _ ->
                DeletionAttemptResult.Failed("MediaStore rejected trash request")
            }
        }
        container.deletionCoordinator = fakeCoordinator
        seedEntities(deletedEntity(5001L, inShotBinQueue = true))

        val viewModel = ShotBinViewModel(container)
        val messages = mutableListOf<String>()
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        lateinit var latestState: ShotBinUiState

        mountDeletedSwipeScreen(viewModel, messages, consents) { latestState = it }

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).any { it.mediaStoreId == 5001L }
        }

        composeRule.onNodeWithTag("deleted_swipe_card_5001").performTouchInput { swipeDown() }
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.deletedInlineError != null &&
                latestState.deletedActionOutcome?.status == DeletedActionStatus.FAILED
        }

        // Card stays visible; inline error sits ABOVE card/action bar (never overlapping buttons); zero snackbars
        composeRule.onNodeWithTag("deleted_swipe_card_5001").assertIsDisplayed()
        composeRule.onNodeWithTag("deleted_inline_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_action_restore").assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("swipe_action_android_trash").assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("swipe_action_permanent_delete").assertIsDisplayed().assertIsEnabled()

        val errorBounds = composeRule.onNodeWithTag("deleted_inline_error_banner").getUnclippedBoundsInRoot()
        val actionBarBounds = composeRule.onNodeWithTag("swipe_media_action_bar").getUnclippedBoundsInRoot()
        assertTrue(
            "Inline error banner must sit well above action bar (error bottom=${errorBounds.bottom}, bar top=${actionBarBounds.top})",
            errorBounds.bottom <= actionBarBounds.top
        )
        assertTrue("Expected zero snackbars on Deleted error, got $messages", messages.isEmpty())

        // Dismiss inline error cleanly
        composeRule.onNodeWithTag("deleted_inline_error_dismiss").performClick()
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.deletedInlineError == null
        }
        assertNull(latestState.deletedInlineError)
    }

    @Test
    fun `swipe left permanently deletes directly bypassing ShotBin dialog while preserving Android consent cancel and duplicate guard`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app)
        container.deletionCoordinator = fakeCoordinator
        seedEntities(
            deletedEntity(6001L, inShotBinQueue = true),
            deletedEntity(6002L, inShotBinQueue = false)
        )

        val viewModel = ShotBinViewModel(container)
        val messages = mutableListOf<String>()
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        lateinit var latestState: ShotBinUiState

        mountDeletedSwipeScreen(viewModel, messages, consents) { latestState = it }

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.preferencesLoaded &&
                latestState.preferences.viewMode == ViewMode.SWIPE &&
                latestState.activeTab == HomeTab.DELETED &&
                latestState.swipeItemsForTab(HomeTab.DELETED).map { it.mediaStoreId } == listOf(6001L)
        }
        composeRule.waitForIdle()

        // Swipe up never triggers any action
        composeRule.onNodeWithTag("deleted_swipe_card_6001").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        assertEquals(0, fakeCoordinator.permanentDeleteCalls)
        assertEquals(0, fakeCoordinator.trashRequestCalls)
        assertTrue(consents.isEmpty())

        // Short accidental left drag below deliberate destructive threshold (~60px) springs back cleanly
        composeRule.onNodeWithTag("deleted_swipe_card_6001").performTouchInput {
            swipe(
                start = Offset(centerX, centerY),
                end = Offset(centerX - 60f, centerY),
                durationMillis = 350L
            )
        }
        composeRule.waitForIdle()
        assertEquals(0, fakeCoordinator.permanentDeleteCalls)
        assertTrue(consents.isEmpty())
        composeRule.onNodeWithTag("deleted_swipe_card_6001").assertIsDisplayed()

        // Deliberate full swipe left directly invokes permanent delete WITHOUT ShotBin confirmation dialog
        composeRule.onNodeWithTag("deleted_swipe_card_6001").performTouchInput { swipeLeft() }
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 1 && fakeCoordinator.permanentDeleteCalls == 1
        }
        composeRule.onNodeWithTag("permanent_delete_confirm_dialog").assertDoesNotExist()
        assertEquals(DeletionMode.PERMANENT_DELETE, consents.first().request.mode)
        assertEquals(listOf(6001L), consents.first().request.mediaIds)

        // Rapid repeated left swipes / concurrent calls while operation is in progress do not duplicate requests
        composeRule.onNodeWithTag("deleted_swipe_card_6001").performTouchInput { swipeLeft() }
        viewModel.permanentlyDeleteFromDeleted(listOf(6001L))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, fakeCoordinator.permanentDeleteCalls)

        // Cancelling Android system delete consent preserves item 6001 and re-enables buttons
        viewModel.onDeletionConsentResult(approved = false)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            !latestState.isDeletedOperationInProgress &&
                latestState.deletedActionOutcome?.status == DeletedActionStatus.CANCELLED
        }
        composeRule.onNodeWithTag("deleted_swipe_card_6001").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_action_permanent_delete").assertIsEnabled()
        composeRule.onNodeWithTag("swipe_action_android_trash").assertIsEnabled()
        composeRule.onNodeWithTag("swipe_action_restore").assertIsEnabled()
        val preserved = runBlocking { container.database.screenshotDao().getById(6001L) }
        assertEquals(LifecycleState.IN_APP_TRASH, preserved?.lifecycleState)

        // Second swipe left + approving Android system consent permanently deletes 6001, then switch to Android Trash for 6002
        composeRule.onNodeWithTag("deleted_swipe_card_6001").performTouchInput { swipeLeft() }
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 2 && fakeCoordinator.permanentDeleteCalls == 2
        }
        viewModel.onDeletionConsentResult(approved = true)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).isEmpty()
        }
        viewModel.selectTrashFilter(TrashFilter.IN_ANDROID_TRASH)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).map { it.mediaStoreId } == listOf(6002L)
        }
        composeRule.onNodeWithTag("deleted_swipe_card_6002").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_action_permanent_delete").assertIsEnabled()
        composeRule.onNodeWithTag("swipe_action_restore").assertIsEnabled()

        // Swipe left on final item (already in Android Trash) + approve -> transitions cleanly to empty state
        composeRule.onNodeWithTag("deleted_swipe_card_6002").performTouchInput { swipeLeft() }
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 3 && fakeCoordinator.permanentDeleteCalls == 3
        }
        viewModel.onDeletionConsentResult(approved = true)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).isEmpty()
        }
        composeRule.onNodeWithTag("swipe_mode_empty_state").assertIsDisplayed()
        assertTrue("Expected zero snackbars after permanent delete swipe, got $messages", messages.isEmpty())
    }

    @Test
    fun `explicit delete button and bulk delete actions still require ShotBin confirmation dialog`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app)
        container.deletionCoordinator = fakeCoordinator
        seedEntities(deletedEntity(6101L, inShotBinQueue = true))

        val viewModel = ShotBinViewModel(container)
        val messages = mutableListOf<String>()
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        lateinit var latestState: ShotBinUiState

        mountDeletedSwipeScreen(viewModel, messages, consents) { latestState = it }

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).any { it.mediaStoreId == 6101L }
        }

        // Explicit Delete button STILL opens ShotBin confirmation dialog first
        composeRule.onNodeWithTag("swipe_action_permanent_delete").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permanent_delete_confirm_dialog").assertIsDisplayed()
        assertEquals(0, fakeCoordinator.permanentDeleteCalls)

        // Cancel confirmation dialog -> no deletion
        composeRule.onNodeWithTag("permanent_delete_cancel_button").performClick()
        composeRule.waitForIdle()
        assertEquals(0, fakeCoordinator.permanentDeleteCalls)

        // Confirm confirmation dialog -> launches Android delete consent -> RESULT_OK removes item
        composeRule.onNodeWithTag("swipe_action_permanent_delete").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permanent_delete_confirm_button").performClick()

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 1 && fakeCoordinator.permanentDeleteCalls == 1
        }
        viewModel.onDeletionConsentResult(approved = true)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).isEmpty()
        }
        composeRule.onNodeWithTag("swipe_mode_empty_state").assertIsDisplayed()
        assertTrue("Expected zero snackbars after button permanent delete, got $messages", messages.isEmpty())
    }

    @Test
    fun `deleted direction hints status chip and action bar have zero arrows zero overlap and directional alignment`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app)
        container.deletionCoordinator = fakeCoordinator
        seedEntities(deletedEntity(6201L, inShotBinQueue = true))

        val viewModel = ShotBinViewModel(container)
        val messages = mutableListOf<String>()
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        lateinit var latestState: ShotBinUiState

        mountDeletedSwipeScreen(viewModel, messages, consents) { latestState = it }

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.swipeItemsForTab(HomeTab.DELETED).any { it.mediaStoreId == 6201L }
        }

        // Direction hints have zero Unicode arrows and no "Button only" wording
        composeRule.onNodeWithTag("deleted_swipe_hint_delete").assertIsDisplayed()
        composeRule.onNodeWithTag("deleted_swipe_hint_trash").assertIsDisplayed()
        composeRule.onNodeWithTag("deleted_swipe_hint_restore").assertIsDisplayed()
        composeRule.onNodeWithText("Delete permanently").assertIsDisplayed()
        composeRule.onNodeWithText("Android Trash").assertIsDisplayed()
        composeRule.onNodeWithText("Restore →").assertDoesNotExist()
        composeRule.onNodeWithText("↓ Android Trash").assertDoesNotExist()
        composeRule.onNodeWithText("Button only").assertDoesNotExist()
        composeRule.onNodeWithText("← Delete").assertDoesNotExist()
        composeRule.onNodeWithText("In ShotBin queue", substring = true).assertDoesNotExist()
        composeRule.onNodeWithTag("deleted_card_status_chip").assertIsDisplayed()
        composeRule.onNodeWithText("Ready for removal · still in Gallery").assertIsDisplayed()

        // Hints & buttons follow Left=Delete < Middle=Trash < Right=Restore alignment
        val deleteHint = composeRule.onNodeWithTag("deleted_swipe_hint_delete").getUnclippedBoundsInRoot()
        val trashHint = composeRule.onNodeWithTag("deleted_swipe_hint_trash").getUnclippedBoundsInRoot()
        val restoreHint = composeRule.onNodeWithTag("deleted_swipe_hint_restore").getUnclippedBoundsInRoot()
        assertTrue(deleteHint.left < trashHint.left)
        assertTrue(trashHint.left < restoreHint.left)

        val deleteBtn = composeRule.onNodeWithTag("swipe_action_permanent_delete").getUnclippedBoundsInRoot()
        val trashBtn = composeRule.onNodeWithTag("swipe_action_android_trash").getUnclippedBoundsInRoot()
        val restoreBtn = composeRule.onNodeWithTag("swipe_action_restore").getUnclippedBoundsInRoot()
        assertTrue(deleteBtn.left < trashBtn.left)
        assertTrue(trashBtn.left < restoreBtn.left)

        // Status chip never overlaps the preview image AND never overlaps the bottom action bar
        val previewBounds = composeRule
            .onNodeWithTag("deleted_swipe_media_preview_6201", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val statusBounds = composeRule.onNodeWithTag("deleted_card_status_chip").getUnclippedBoundsInRoot()
        val actionBarBounds = composeRule.onNodeWithTag("swipe_media_action_bar").getUnclippedBoundsInRoot()
        assertTrue(
            "Status chip must sit below preview (preview bottom=${previewBounds.bottom}, status top=${statusBounds.top})",
            previewBounds.bottom <= statusBounds.top
        )
        assertTrue(
            "Status chip must sit above action bar (status bottom=${statusBounds.bottom}, bar top=${actionBarBounds.top})",
            statusBounds.bottom <= actionBarBounds.top
        )
    }

    @Test
    fun `deleted list and grid modes keep bulk permanent delete confirmation dialog intact`() {
        var viewMode by mutableStateOf(ViewMode.LIST)
        val bulkDeletedConfirmed = mutableListOf<Boolean>()

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                HomeScreen(
                    uiState = ShotBinUiState(
                        deleted = listOf(
                            deletedEntity(6301L, inShotBinQueue = true),
                            deletedEntity(6302L, inShotBinQueue = true)
                        ),
                        activeTab = HomeTab.DELETED,
                        preferences = UserPreferences(viewMode = viewMode),
                        preferencesLoaded = true,
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = true
                        )
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
                    onSelectTab = {},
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
                    onPermanentDeleteAllDeleted = { bulkDeletedConfirmed.add(true) },
                    onTestPopup = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deleted_purge_all_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("permanent_delete_confirm_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("permanent_delete_confirm_button").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(true), bulkDeletedConfirmed)

        // Switch to Grid view and confirm Deleted items still render cleanly
        viewMode = ViewMode.GRID
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deleted_purge_all_button").assertIsDisplayed()
    }

    @Test
    fun `stable mediaStoreId preserves active deleted item across state refreshes and pending mode stays unchanged`() {
        var deletedList by mutableStateOf(
            listOf(
                deletedEntity(7001L, inShotBinQueue = true),
                deletedEntity(7002L, inShotBinQueue = true)
            )
        )
        var activeTab by mutableStateOf(HomeTab.DELETED)
        val pendingSwipes = mutableListOf<Pair<Long, SwipeAction>>()

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                HomeScreen(
                    uiState = ShotBinUiState(
                        pending = listOf(
                            ScreenshotEntity(
                                mediaStoreId = 8001L,
                                contentUri = "shotbin://sample/8001",
                                displayName = "Pending_8001.png",
                                relativePath = "Pictures/Screenshots/",
                                dateAddedMillis = 1_700_000_000_000L,
                                detectedAtMillis = 1_700_000_000_000L,
                                lifecycleState = LifecycleState.PENDING_DECISION
                            )
                        ),
                        deleted = deletedList,
                        activeTab = activeTab,
                        preferences = UserPreferences(
                            viewMode = ViewMode.SWIPE,
                            swipeLeftAction = SwipeAction.DELETE,
                            swipeRightAction = SwipeAction.KEEP
                        ),
                        preferencesLoaded = true,
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = true
                        )
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
                    onSelectTab = { activeTab = it },
                    onSelectViewMode = {},
                    onOpenSettings = {},
                    onScanNow = {},
                    onImportPhotoPicker = {},
                    onRequestMediaPermission = {},
                    onRequestNotificationPermission = {},
                    onCardClick = {},
                    onCardLongClick = {},
                    onCardSwipe = { entity, action -> pendingSwipes.add(entity.mediaStoreId to action) },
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
        composeRule.onNodeWithTag("deleted_swipe_card_7001").assertIsDisplayed()

        // Prepend a newly deleted item ahead of 7001 -> stable mediaStoreId keeps 7001 focused!
        deletedList = listOf(deletedEntity(7000L, inShotBinQueue = true)) + deletedList
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deleted_swipe_card_7001").assertIsDisplayed()

        // Switch to Pending Swipe Mode -> exact original Pending gesture mapping works identically, with arrow-free hints
        activeTab = HomeTab.PENDING
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_swipe_card_8001").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_hint_left").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_hint_down").assertIsDisplayed()
        composeRule.onNodeWithTag("swipe_hint_right").assertIsDisplayed()
        composeRule.onNodeWithText("← Delete").assertDoesNotExist()
        composeRule.onNodeWithText("Keep →").assertDoesNotExist()
        composeRule.onNodeWithTag("media_swipe_card_8001").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        assertEquals(listOf(8001L to SwipeAction.KEEP), pendingSwipes)
    }
}
