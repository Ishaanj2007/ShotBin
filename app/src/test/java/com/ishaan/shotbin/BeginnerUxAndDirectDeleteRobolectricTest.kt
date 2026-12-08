package com.ishaan.shotbin

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.DeletionMode
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.domain.ExpiryScheduler
import com.ishaan.shotbin.domain.NotificationCleaner
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.domain.ScreenshotStore
import com.ishaan.shotbin.domain.ShotBinClock
import com.ishaan.shotbin.platform.DeletionAttemptResult
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.platform.MediaDeletionCoordinator
import com.ishaan.shotbin.platform.NotificationActionReceiver
import com.ishaan.shotbin.platform.ShotBinNotificationManager
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.InboxFilter
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinEffect
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.TrashFilter
import com.ishaan.shotbin.ui.ShotBinViewModel
import com.ishaan.shotbin.ui.components.MediaActionBar
import com.ishaan.shotbin.ui.components.ScreenshotDetailBottomSheet
import com.ishaan.shotbin.ui.screens.HomeDashboardScreen
import com.ishaan.shotbin.ui.screens.HomeScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * End-to-end Robolectric verification for ShotBin's restored internal Deleted queue (`IN_APP_TRASH`)
 * on Inbox/Saved Delete, zero OS consent prompts on Inbox Delete, Deleted-only Undo chip restoring
 * `IN_APP_TRASH` with preserved retention deadline, stable Inbox MediaActionBar button widths,
 * explicit Deleted Swipe Mode actions, and beginner-friendly copy/navigation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BeginnerUxAndDirectDeleteRobolectricTest {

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
        val requestedTrashMediaIdBatches = mutableListOf<List<Long>>()
        val requestedTrashUriBatches = mutableListOf<List<Uri>>()
        val requestedUntrashUriBatches = mutableListOf<List<Uri>>()
        var nextTrashResult: ((List<Long>, List<Uri>) -> DeletionAttemptResult)? = null
        var nextUntrashReturnsNull: Boolean = false

        fun fakePendingIntent(): PendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent("com.ishaan.shotbin.TEST_DELETED_CONSENT"),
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
                    requestedTrashMediaIdBatches.add(mediaIds)
                    requestedTrashUriBatches.add(uris)
                    nextTrashResult?.invoke(mediaIds, uris)
                        ?: DeletionAttemptResult.RequiresUserApproval(
                            pendingIntent = fakePendingIntent(),
                            mediaIds = mediaIds,
                            mode = DeletionMode.MOVE_TO_TRASH
                        )
                }
                DeletionMode.PERMANENT_DELETE -> {
                    permanentDeleteCalls++
                    DeletionAttemptResult.RequiresUserApproval(
                        pendingIntent = fakePendingIntent(),
                        mediaIds = mediaIds,
                        mode = DeletionMode.PERMANENT_DELETE
                    )
                }
            }
        }

        override fun createUntrashRequest(uris: List<Uri>): PendingIntent? {
            untrashCalls++
            requestedUntrashUriBatches.add(uris)
            if (nextUntrashReturnsNull) return null
            return fakePendingIntent()
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        container = app.container
        originalCoordinator = container.deletionCoordinator
        runBlocking(Dispatchers.IO) {
            container.database.clearAllTables()
            container.preferencesRepository.setInboxGuideDismissed(false)
            container.preferencesRepository.setViewMode(ViewMode.SWIPE)
        }
    }

    @After
    fun tearDown() {
        container.deletionCoordinator = originalCoordinator
        runBlocking(Dispatchers.IO) {
            container.database.clearAllTables()
            container.preferencesRepository.setInboxGuideDismissed(false)
        }
    }

    private fun seedEntities(vararg items: ScreenshotEntity) = runBlocking(Dispatchers.IO) {
        items.forEach { container.database.screenshotDao().insertIfAbsent(it) }
    }

    private fun entity(
        id: Long,
        lifecycleState: LifecycleState,
        deletionState: DeletionState = DeletionState.NONE,
        expiresAt: Long? = null,
        timerDurationMillis: Long? = null,
        trashedAt: Long? = null,
        purgeAt: Long? = null,
        previousLifecycleState: LifecycleState? = null,
        sizeBytes: Long = 240_000L
    ): ScreenshotEntity {
        val now = System.currentTimeMillis()
        return ScreenshotEntity(
            mediaStoreId = id,
            contentUri = "content://media/external/images/media/$id",
            displayName = "Screenshot_$id.png",
            relativePath = "Pictures/Screenshots/",
            sizeBytes = sizeBytes,
            dateAddedMillis = now - 60_000L,
            detectedAtMillis = now - 55_000L,
            lifecycleState = lifecycleState,
            deletionState = deletionState,
            timerDurationMillis = timerDurationMillis,
            expiresAtMillis = expiresAt,
            trashedAtMillis = trashedAt,
            purgeAtMillis = purgeAt,
            previousLifecycleState = previousLifecycleState,
            updatedAtMillis = now
        )
    }

    // -------------------------------------------------------------------------
    // 1. Inbox & Saved Standard Delete -> ShotBin internal Deleted queue (IN_APP_TRASH)
    //    NEVER calls MediaDeletionCoordinator or emits LaunchDeletionConsent or shows Undo in Inbox
    // -------------------------------------------------------------------------
    @Test
    fun `inbox swipe and button Delete move screenshot into IN_APP_TRASH with zero OS consent calls and no Undo in Inbox`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app)
        container.deletionCoordinator = fakeCoordinator
        val futureExpiry = System.currentTimeMillis() + TimerPresets.ONE_HOUR_MILLIS
        seedEntities(
            entity(8101L, LifecycleState.PENDING_DECISION),
            entity(
                8102L,
                LifecycleState.TIMED,
                expiresAt = futureExpiry,
                timerDurationMillis = TimerPresets.ONE_HOUR_MILLIS
            )
        )

        val viewModel = ShotBinViewModel(container)
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        val messages = mutableListOf<ShotBinEffect.ShowMessage>()
        lateinit var latestState: ShotBinUiState

        composeRule.setContent {
            val uiState by viewModel.uiState.collectAsState()
            latestState = uiState
            LaunchedEffect(viewModel) {
                launch {
                    viewModel.effects.collect { effect ->
                        when (effect) {
                            is ShotBinEffect.LaunchDeletionConsent -> consents.add(effect)
                            is ShotBinEffect.ShowMessage -> messages.add(effect)
                            else -> Unit
                        }
                    }
                }
            }
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                HomeScreen(
                    uiState = uiState,
                    snackbarHostState = remember { SnackbarHostState() },
                    onSelectTab = viewModel::selectTab,
                    onSelectInboxFilter = viewModel::selectInboxFilter,
                    onDismissInboxGuide = viewModel::dismissInboxGuide,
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
                    onCancelTimerSingle = viewModel::cancelTimer,
                    onStageDeleteSingle = { viewModel.stageForDeletion(listOf(it)) },
                    onRestoreSingle = { viewModel.restoreFromDeleted(listOf(it)) },
                    onMoveSingleToAndroidTrash = { viewModel.moveDeletedToAndroidTrash(listOf(it)) },
                    onPermanentDeleteSingle = { viewModel.permanentlyDeleteFromDeleted(listOf(it)) },
                    onUndoTrash = viewModel::triggerUndoFromTrash,
                    onDismissUndoTrash = viewModel::dismissUndoTrash,
                    onSelectAll = {},
                    onClearSelection = {},
                    onBulkKeep = {},
                    onBulkSetTimer = {},
                    onBulkStageDelete = viewModel::stageSelectedForDeletion,
                    onBulkRestoreDeleted = {},
                    onBulkMoveDeletedToAndroidTrash = {},
                    onBulkPermanentDelete = {},
                    onTestPopup = {}
                )
            }
        }

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.inboxNeedsReviewItems.size == 1 &&
                latestState.inboxScheduledItems.size == 1
        }

        // 1. Swipe left on 8101 -> moves immediately into IN_APP_TRASH
        composeRule.onNodeWithTag("media_swipe_card_8101").performTouchInput { swipeLeft() }

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            runBlocking { container.database.screenshotDao().getById(8101L)?.lifecycleState } ==
                LifecycleState.IN_APP_TRASH
        }

        val trashed8101 = runBlocking { container.database.screenshotDao().getById(8101L) }
        assertNotNull(trashed8101)
        assertEquals(LifecycleState.IN_APP_TRASH, trashed8101?.lifecycleState)
        assertEquals(DeletionState.NONE, trashed8101?.deletionState)
        assertNotNull(trashed8101?.trashedAtMillis)
        assertNotNull(trashed8101?.purgeAtMillis)
        assertTrue((trashed8101?.purgeAtMillis ?: 0L) > (trashed8101?.trashedAtMillis ?: 0L))
        assertEquals(LifecycleState.PENDING_DECISION, trashed8101?.previousLifecycleState)

        // Rapid duplicate swipe/call for already staged item does not re-stage or overwrite trashedAtMillis
        val firstTrashedAt = trashed8101?.trashedAtMillis
        viewModel.handleCardSwipe(trashed8101!!, SwipeAction.DELETE)
        viewModel.stageForDeletion(listOf(8101L))
        shadowOf(Looper.getMainLooper()).idle()
        val afterDuplicate = runBlocking { container.database.screenshotDao().getById(8101L) }
        assertEquals(firstTrashedAt, afterDuplicate?.trashedAtMillis)

        // 2. Switch to Scheduled filter and tap Delete action button on 8102 -> moves into IN_APP_TRASH and cancels timer
        viewModel.selectInboxFilter(InboxFilter.SCHEDULED)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.inboxFilter == InboxFilter.SCHEDULED
        }
        composeRule.onNodeWithTag("swipe_action_delete").performClick()

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            runBlocking { container.database.screenshotDao().getById(8102L)?.lifecycleState } ==
                LifecycleState.IN_APP_TRASH &&
                latestState.inboxAllItems.isEmpty() &&
                latestState.deleted.size == 2
        }

        val trashed8102 = runBlocking { container.database.screenshotDao().getById(8102L) }
        assertEquals(LifecycleState.IN_APP_TRASH, trashed8102?.lifecycleState)
        assertNull("Active timer must be cancelled when moved to IN_APP_TRASH", trashed8102?.expiresAtMillis)
        assertNull(trashed8102?.timerDurationMillis)
        assertNotNull(trashed8102?.purgeAtMillis)

        // Both items disappeared from Inbox and appeared in Deleted under Ready for removal
        assertTrue(latestState.inboxAllItems.isEmpty())
        assertEquals(setOf(8101L, 8102L), latestState.deleted.map { it.mediaStoreId }.toSet())

        // Zero calls to MediaDeletionCoordinator.requestDeletion() and zero LaunchDeletionConsent effects
        assertEquals(0, fakeCoordinator.trashRequestCalls)
        assertEquals(0, fakeCoordinator.permanentDeleteCalls)
        assertTrue(consents.isEmpty())

        // Inbox never displays an Undo button, Undo chip, or Undo snackbar
        assertTrue(messages.none { it.showUndoTrash })
        assertTrue(composeRule.onAllNodesWithTag("swipe_undo_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("deleted_undo_chip").fetchSemanticsNodes().isEmpty())
        assertNull(latestState.undoTrashState)
    }

    @Test
    fun `bulk Delete in Inbox, Saved standard Delete, Detail Sheet Delete, and Popup Delete all stage into IN_APP_TRASH without OS consent`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app)
        container.deletionCoordinator = fakeCoordinator
        seedEntities(
            entity(8201L, LifecycleState.PENDING_DECISION),
            entity(8202L, LifecycleState.PENDING_DECISION),
            entity(8203L, LifecycleState.KEPT),
            entity(8204L, LifecycleState.PENDING_DECISION),
            entity(8205L, LifecycleState.PENDING_DECISION)
        )

        val viewModel = ShotBinViewModel(container)
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        val collectJob = CoroutineScope(Dispatchers.Main.immediate).launch {
            launch { viewModel.uiState.collect {} }
            launch {
                viewModel.effects.collect {
                    if (it is ShotBinEffect.LaunchDeletionConsent) consents.add(it)
                }
            }
        }

        try {
            // 1. Multi-select bulk Delete in Inbox (8201, 8202)
            viewModel.toggleSelection(8201L)
            viewModel.toggleSelection(8202L)
            viewModel.stageSelectedForDeletion()

            composeRule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                runBlocking {
                    listOf(8201L, 8202L).all {
                        container.database.screenshotDao().getById(it)?.lifecycleState == LifecycleState.IN_APP_TRASH
                    }
                } && viewModel.uiState.value.selectedIds.isEmpty()
            }
            assertTrue(viewModel.uiState.value.selectedIds.isEmpty())

            // 2. Standard Delete from Saved (8203)
            viewModel.selectTab(HomeTab.KEPT)
            viewModel.stageForDeletion(listOf(8203L))
            composeRule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                runBlocking { container.database.screenshotDao().getById(8203L)?.lifecycleState } ==
                    LifecycleState.IN_APP_TRASH
            }
            val trashedFromSaved = runBlocking { container.database.screenshotDao().getById(8203L) }
            assertEquals(LifecycleState.KEPT, trashedFromSaved?.previousLifecycleState)

            // 3. ScreenshotDetailBottomSheet Delete (8204)
            viewModel.openDetailSheet(8204L)
            viewModel.stageForDeletion(listOf(8204L))
            composeRule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                runBlocking { container.database.screenshotDao().getById(8204L)?.lifecycleState } ==
                    LifecycleState.IN_APP_TRASH && viewModel.uiState.value.detailSheetItem == null
            }
            assertNull("Detail sheet must close when its item is staged for deletion", viewModel.uiState.value.detailSheetItem)

            // 4. Floating popup Delete / Notification ACTION_MOVE_TO_DELETED (8205)
            val receiver = NotificationActionReceiver()
            val deleteIntent = Intent(app, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_MOVE_TO_DELETED
                putExtra(ShotBinNotificationManager.EXTRA_MEDIA_ID, 8205L)
            }
            receiver.onReceive(app, deleteIntent)
            composeRule.waitUntil(5_000) {
                shadowOf(Looper.getMainLooper()).idle()
                runBlocking { container.database.screenshotDao().getById(8205L)?.lifecycleState } ==
                    LifecycleState.IN_APP_TRASH
            }

            // Verify zero OS consent calls across all 5 deletions
            assertEquals(0, fakeCoordinator.trashRequestCalls)
            assertEquals(0, fakeCoordinator.permanentDeleteCalls)
            assertTrue(consents.isEmpty())
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    fun `if database staging fails during moveToInAppTrash the screenshot remains in its previous state`() = runBlocking {
        val initialEntity = entity(8299L, LifecycleState.PENDING_DECISION)
        val stateFlow = MutableStateFlow(mapOf(8299L to initialEntity))

        val failingStore = object : ScreenshotStore {
            override fun observePending(): Flow<List<ScreenshotEntity>> = MutableStateFlow(listOf(initialEntity))
            override fun observeKept(): Flow<List<ScreenshotEntity>> = MutableStateFlow(emptyList())
            override fun observeDeleted(): Flow<List<ScreenshotEntity>> = MutableStateFlow(emptyList())
            override suspend fun getById(mediaStoreId: Long): ScreenshotEntity? = stateFlow.value[mediaStoreId]
            override suspend fun getByIds(ids: List<Long>): List<ScreenshotEntity> = ids.mapNotNull { stateFlow.value[it] }
            override suspend fun getAllTimed(): List<ScreenshotEntity> = emptyList()
            override suspend fun getAllInAppTrash(): List<ScreenshotEntity> = emptyList()
            override suspend fun getAllActive(): List<ScreenshotEntity> = stateFlow.value.values.toList()
            override suspend fun insertIfAbsent(entity: ScreenshotEntity): Boolean = false
            override suspend fun update(entity: ScreenshotEntity): Int {
                throw IllegalStateException("Simulated database write failure")
            }
        }

        val engine = ScreenshotLifecycleEngine(
            store = failingStore,
            scheduler = object : ExpiryScheduler {
                override fun scheduleExpiry(mediaStoreId: Long, triggerAtMillis: Long) = Unit
                override fun scheduleDeletionRetry(mediaStoreId: Long, delayMillis: Long) = Unit
                override fun cancelForItem(mediaStoreId: Long) = Unit
            },
            notificationCleaner = object : NotificationCleaner {
                override fun dismissNotification(mediaStoreId: Long) = Unit
            },
            clock = object : ShotBinClock {
                override fun nowMillis(): Long = 100_000L
            }
        )

        val result = runCatching { engine.moveToInAppTrash(8299L) }
        assertTrue(result.isFailure)
        assertEquals(LifecycleState.PENDING_DECISION, failingStore.getById(8299L)?.lifecycleState)
    }

    // -------------------------------------------------------------------------
    // 2. Undo Placement (Deleted Section Only), Stable Action Bar Widths & Restoration to IN_APP_TRASH
    // -------------------------------------------------------------------------
    @Test
    fun `inbox MediaActionBar button widths and positions remain identical regardless of canUndoTrash`() {
        var canUndo by mutableStateOf(false)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    MediaActionBar(
                        isAlreadyKept = false,
                        hasActiveTimer = false,
                        isDeletedItem = false,
                        isInShotBinQueue = false,
                        canUndoTrash = canUndo,
                        swipeLeftAction = SwipeAction.DELETE,
                        swipeRightAction = SwipeAction.KEEP,
                        onKeep = {},
                        onStartTimer = {},
                        onDelete = {},
                        onRestore = {},
                        onMoveToAndroidTrash = {},
                        onPermanentDelete = {},
                        onUndo = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val leftBoundsBefore = composeRule.onNodeWithTag("swipe_action_delete").fetchSemanticsNode().boundsInRoot
        val timerBoundsBefore = composeRule.onNodeWithTag("swipe_action_timer").fetchSemanticsNode().boundsInRoot
        val rightBoundsBefore = composeRule.onNodeWithTag("swipe_action_keep").fetchSemanticsNode().boundsInRoot
        assertTrue(composeRule.onAllNodesWithTag("swipe_undo_button").fetchSemanticsNodes().isEmpty())

        canUndo = true
        composeRule.waitForIdle()
        val leftBoundsAfter = composeRule.onNodeWithTag("swipe_action_delete").fetchSemanticsNode().boundsInRoot
        val timerBoundsAfter = composeRule.onNodeWithTag("swipe_action_timer").fetchSemanticsNode().boundsInRoot
        val rightBoundsAfter = composeRule.onNodeWithTag("swipe_action_keep").fetchSemanticsNode().boundsInRoot

        assertTrue(composeRule.onAllNodesWithTag("swipe_undo_button").fetchSemanticsNodes().isEmpty())
        assertEquals(leftBoundsBefore, leftBoundsAfter)
        assertEquals(timerBoundsBefore, timerBoundsAfter)
        assertEquals(rightBoundsBefore, rightBoundsAfter)
    }

    @Test
    fun `deleted section displays single Undo chip after Move to Android Trash, clears on tab switch, and restores item to IN_APP_TRASH with preserved retention deadline`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app)
        container.deletionCoordinator = fakeCoordinator
        val now = System.currentTimeMillis()
        val originalTrashedAt = now - 120_000L
        val originalPurgeAt = originalTrashedAt + ScreenshotLifecycleEngine.DEFAULT_TRASH_RETENTION_MILLIS

        seedEntities(
            entity(
                8351L,
                LifecycleState.IN_APP_TRASH,
                DeletionState.NONE,
                trashedAt = originalTrashedAt,
                purgeAt = originalPurgeAt,
                previousLifecycleState = LifecycleState.PENDING_DECISION
            ),
            entity(
                8352L,
                LifecycleState.IN_APP_TRASH,
                DeletionState.NONE,
                trashedAt = originalTrashedAt,
                purgeAt = originalPurgeAt,
                previousLifecycleState = LifecycleState.TIMED
            )
        )

        val viewModel = ShotBinViewModel(container)
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        val messages = mutableListOf<ShotBinEffect.ShowMessage>()
        lateinit var latestState: ShotBinUiState

        composeRule.setContent {
            val uiState by viewModel.uiState.collectAsState()
            latestState = uiState
            LaunchedEffect(viewModel) {
                launch {
                    viewModel.effects.collect { effect ->
                        when (effect) {
                            is ShotBinEffect.LaunchDeletionConsent -> consents.add(effect)
                            is ShotBinEffect.ShowMessage -> messages.add(effect)
                            else -> Unit
                        }
                    }
                }
            }
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                HomeScreen(
                    uiState = uiState,
                    snackbarHostState = remember { SnackbarHostState() },
                    onSelectTab = viewModel::selectTab,
                    onSelectInboxFilter = viewModel::selectInboxFilter,
                    onDismissInboxGuide = viewModel::dismissInboxGuide,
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
                    onCancelTimerSingle = viewModel::cancelTimer,
                    onStageDeleteSingle = { viewModel.stageForDeletion(listOf(it)) },
                    onRestoreSingle = { viewModel.restoreFromDeleted(listOf(it)) },
                    onMoveSingleToAndroidTrash = { viewModel.moveDeletedToAndroidTrash(listOf(it)) },
                    onPermanentDeleteSingle = { viewModel.permanentlyDeleteFromDeleted(listOf(it)) },
                    onUndoTrash = viewModel::triggerUndoFromTrash,
                    onDismissUndoTrash = viewModel::dismissUndoTrash,
                    onSelectAll = {},
                    onClearSelection = {},
                    onBulkKeep = {},
                    onBulkSetTimer = {},
                    onBulkStageDelete = viewModel::stageSelectedForDeletion,
                    onBulkRestoreDeleted = {},
                    onBulkMoveDeletedToAndroidTrash = {},
                    onBulkPermanentDelete = {},
                    onTestPopup = {}
                )
            }
        }

        // Switch to Deleted tab
        viewModel.selectTab(HomeTab.DELETED)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.activeTab == HomeTab.DELETED && latestState.deleted.size == 2
        }

        // Move 8351 from Deleted (IN_APP_TRASH) to Android Trash
        viewModel.moveDeletedToAndroidTrash(listOf(8351L))
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 1
        }
        assertEquals(1, fakeCoordinator.trashRequestCalls)

        // Confirm Android Trash consent
        viewModel.onDeletionConsentResult(approved = true)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.undoTrashState != null
        }

        // Single Undo chip is displayed inside Deleted tab, and no Undo snackbar or action-bar Undo button exists
        composeRule.onNodeWithTag("deleted_undo_chip").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("swipe_undo_button").fetchSemanticsNodes().isEmpty())
        assertTrue(messages.none { it.showUndoTrash })

        // Trigger Undo -> requests untrash ONLY for 8351
        composeRule.onNodeWithTag("deleted_undo_action_button").performClick()
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 2
        }
        assertEquals(1, fakeCoordinator.untrashCalls)
        assertEquals(
            listOf(Uri.parse("content://media/external/images/media/8351")),
            fakeCoordinator.requestedUntrashUriBatches.first()
        )

        // If user cancels the untrash dialog -> item stays DELETED/TRASHED_RECOVERABLE and is NOT falsely restored
        val messageCountBeforeCancel = messages.size
        viewModel.onDeletionConsentResult(approved = false)
        shadowOf(Looper.getMainLooper()).idle()
        val afterCancelledUntrash = runBlocking { container.database.screenshotDao().getById(8351L) }
        assertEquals(LifecycleState.DELETED, afterCancelledUntrash?.lifecycleState)
        assertEquals(DeletionState.TRASHED_RECOVERABLE, afterCancelledUntrash?.deletionState)
        assertEquals(messageCountBeforeCancel, messages.size)

        // Trigger Undo again and approve untrash -> restores 8351 to LifecycleState.IN_APP_TRASH (never KEPT)
        viewModel.triggerUndoFromTrash()
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 3
        }
        viewModel.onDeletionConsentResult(approved = true)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            runBlocking { container.database.screenshotDao().getById(8351L)?.lifecycleState } ==
                LifecycleState.IN_APP_TRASH && latestState.undoTrashState == null
        }

        val restoredToQueue = runBlocking { container.database.screenshotDao().getById(8351L) }
        assertEquals(LifecycleState.IN_APP_TRASH, restoredToQueue?.lifecycleState)
        assertEquals(DeletionState.NONE, restoredToQueue?.deletionState)
        assertEquals(originalTrashedAt, restoredToQueue?.trashedAtMillis)
        assertEquals(originalPurgeAt, restoredToQueue?.purgeAtMillis)
        assertEquals(LifecycleState.PENDING_DECISION, restoredToQueue?.previousLifecycleState)

        // Undo chip clears once consumed
        assertNull(latestState.undoTrashState)
        assertTrue(composeRule.onAllNodesWithTag("deleted_undo_chip").fetchSemanticsNodes().isEmpty())

        // Move 8352 to Android Trash, confirm, then switch to Inbox -> Undo chip disappears and clears
        viewModel.moveDeletedToAndroidTrash(listOf(8352L))
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 4
        }
        viewModel.onDeletionConsentResult(approved = true)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.undoTrashState != null
        }
        composeRule.onNodeWithTag("deleted_undo_chip").assertIsDisplayed()

        // Switch to Inbox (PENDING) -> Undo chip is hidden and state is cleared
        viewModel.selectTab(HomeTab.PENDING)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.activeTab == HomeTab.PENDING
        }
        assertNull(latestState.undoTrashState)
        assertTrue(composeRule.onAllNodesWithTag("deleted_undo_chip").fetchSemanticsNodes().isEmpty())

        // Switching to Saved (KEPT) also never shows Undo chip
        viewModel.selectTab(HomeTab.KEPT)
        composeRule.waitForIdle()
        assertNull(latestState.undoTrashState)
        assertTrue(composeRule.onAllNodesWithTag("deleted_undo_chip").fetchSemanticsNodes().isEmpty())
    }

    // -------------------------------------------------------------------------
    // 3. Deleted Swipe Mode 3-Way Gestures, Cancellation Spring-back & Duplicate Guard
    // -------------------------------------------------------------------------
    @Test
    fun `deleted swipe mode executes Restore, Android Trash, and Permanent Delete, prevents re-trashing Android Trash items, and springs back on cancel`() {
        val fakeCoordinator = FakeMediaDeletionCoordinator(app)
        container.deletionCoordinator = fakeCoordinator
        val now = System.currentTimeMillis()
        seedEntities(
            entity(
                8411L,
                LifecycleState.IN_APP_TRASH,
                DeletionState.NONE,
                trashedAt = now - 20_000L,
                purgeAt = now + ScreenshotLifecycleEngine.DEFAULT_TRASH_RETENTION_MILLIS
            ),
            entity(
                8412L,
                LifecycleState.IN_APP_TRASH,
                DeletionState.NONE,
                trashedAt = now - 30_000L,
                purgeAt = now + ScreenshotLifecycleEngine.DEFAULT_TRASH_RETENTION_MILLIS
            ),
            entity(
                8413L,
                LifecycleState.DELETED,
                DeletionState.TRASHED_RECOVERABLE,
                trashedAt = now - 40_000L
            )
        )

        val viewModel = ShotBinViewModel(container)
        val consents = mutableListOf<ShotBinEffect.LaunchDeletionConsent>()
        lateinit var latestState: ShotBinUiState

        composeRule.setContent {
            val uiState by viewModel.uiState.collectAsState()
            latestState = uiState
            LaunchedEffect(viewModel) {
                launch {
                    viewModel.effects.collect {
                        if (it is ShotBinEffect.LaunchDeletionConsent) consents.add(it)
                    }
                }
            }
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                HomeScreen(
                    uiState = uiState,
                    snackbarHostState = remember { SnackbarHostState() },
                    onSelectTab = viewModel::selectTab,
                    onSelectInboxFilter = viewModel::selectInboxFilter,
                    onSelectTrashFilter = viewModel::selectTrashFilter,
                    onDismissInboxGuide = viewModel::dismissInboxGuide,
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
                    onCancelTimerSingle = viewModel::cancelTimer,
                    onStageDeleteSingle = { viewModel.stageForDeletion(listOf(it)) },
                    onRestoreSingle = { viewModel.restoreFromDeleted(listOf(it)) },
                    onMoveSingleToAndroidTrash = { viewModel.moveDeletedToAndroidTrash(listOf(it)) },
                    onPermanentDeleteSingle = { viewModel.permanentlyDeleteFromDeleted(listOf(it)) },
                    onUndoTrash = viewModel::triggerUndoFromTrash,
                    onDismissUndoTrash = viewModel::dismissUndoTrash,
                    onSelectAll = {},
                    onClearSelection = {},
                    onBulkKeep = {},
                    onBulkSetTimer = {},
                    onBulkStageDelete = viewModel::stageSelectedForDeletion,
                    onBulkRestoreDeleted = {},
                    onBulkMoveDeletedToAndroidTrash = {},
                    onBulkPermanentDelete = {},
                    onTestPopup = {}
                )
            }
        }

        viewModel.selectTab(HomeTab.DELETED)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.activeTab == HomeTab.DELETED && latestState.deleted.size == 3
        }

        // Top card is 8411 (most recently trashed)
        composeRule.onNodeWithTag("deleted_swipe_card_8411").assertIsDisplayed()

        // 1. Right swipe on 8411 restores it to PENDING_DECISION (Inbox)
        composeRule.onNodeWithTag("deleted_swipe_card_8411").performTouchInput { swipeRight() }
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            runBlocking { container.database.screenshotDao().getById(8411L)?.lifecycleState } ==
                LifecycleState.PENDING_DECISION
        }

        // Next card is 8412 (IN_APP_TRASH)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("deleted_swipe_card_8412").fetchSemanticsNodes().isNotEmpty()
        }

        // 2. Down swipe on 8412 requests Move to Android Trash; cancelling keeps 8412 as active card
        composeRule.onNodeWithTag("deleted_swipe_card_8412").performTouchInput { swipeDown() }
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 1
        }
        viewModel.onDeletionConsentResult(approved = false)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            !latestState.isDeletedOperationInProgress
        }
        // Deck did NOT advance; 8412 is still IN_APP_TRASH and still visible
        assertEquals(
            LifecycleState.IN_APP_TRASH,
            runBlocking { container.database.screenshotDao().getById(8412L)?.lifecycleState }
        )
        composeRule.onNodeWithTag("deleted_swipe_card_8412").assertIsDisplayed()

        // 3. Left swipe on 8412 requests Permanent Delete without extra ShotBin dialog on swipe
        composeRule.onNodeWithTag("deleted_swipe_card_8412").performTouchInput { swipeLeft() }
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            consents.size == 2
        }
        assertEquals(1, fakeCoordinator.permanentDeleteCalls)
        viewModel.onDeletionConsentResult(approved = true)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            runBlocking {
                val item = container.database.screenshotDao().getById(8412L)
                item?.lifecycleState == LifecycleState.DELETED && item.deletionState == DeletionState.NONE
            }
        }

        // 4. Ready for removal is now empty; switch to Android Trash filter to inspect remaining card 8413 (DELETED + TRASHED_RECOVERABLE) -> Android Trash button is not shown and moveDeletedToAndroidTrash is a no-op
        composeRule.onNodeWithTag("trash_filter_android_trash").performClick()
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("deleted_swipe_card_8413").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithTag("swipe_action_android_trash").fetchSemanticsNodes().isEmpty())
        val trashCallsBefore = fakeCoordinator.trashRequestCalls
        viewModel.moveDeletedToAndroidTrash(listOf(8413L))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(trashCallsBefore, fakeCoordinator.trashRequestCalls)
    }

    // -------------------------------------------------------------------------
    // 4. Inbox Split (Needs review vs Scheduled), Beginner Explanations & Separated Trash Sections
    // -------------------------------------------------------------------------
    @Test
    fun `inbox guide and help dialog display updated Delete explanation and separates Needs review from Scheduled`() {
        val futureExpiry = System.currentTimeMillis() + TimerPresets.TWENTY_FOUR_HOURS_MILLIS
        seedEntities(
            entity(8401L, LifecycleState.PENDING_DECISION),
            entity(
                8402L,
                LifecycleState.TIMED,
                expiresAt = futureExpiry,
                timerDurationMillis = TimerPresets.TWENTY_FOUR_HOURS_MILLIS
            )
        )
        runBlocking {
            container.preferencesRepository.setViewMode(ViewMode.LIST)
        }

        val viewModel = ShotBinViewModel(container)
        lateinit var latestState: ShotBinUiState

        composeRule.setContent {
            val uiState by viewModel.uiState.collectAsState()
            latestState = uiState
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
                    onSelectInboxFilter = viewModel::selectInboxFilter,
                    onDismissInboxGuide = viewModel::dismissInboxGuide,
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
                    onCancelTimerSingle = viewModel::cancelTimer,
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

        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.preferencesLoaded &&
                latestState.inboxNeedsReviewItems.size == 1 &&
                latestState.inboxScheduledItems.size == 1
        }

        // First-use guide displays updated Delete explanation
        composeRule.onNodeWithTag("inbox_action_guide_card").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Delete moves this screenshot into ShotBin's Deleted section. It stays recoverable during ShotBin's safety period."
        ).assertIsDisplayed()

        composeRule.onNodeWithTag("inbox_guide_dismiss_button").performClick()
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.preferences.inboxGuideDismissed
        }
        assertTrue(runBlocking { container.preferencesRepository.preferencesFlow.first().inboxGuideDismissed })
        composeRule.onNodeWithTag("inbox_action_guide_card").assertDoesNotExist()

        composeRule.onNodeWithTag("inbox_help_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inbox_help_dialog").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Delete moves this screenshot into ShotBin's Deleted section. It stays recoverable during ShotBin's safety period."
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Got it").performClick()
        composeRule.waitForIdle()

        // Default Inbox filter = Needs review (1)
        composeRule.onNodeWithTag("inbox_filter_needs_review").assertIsDisplayed()
        composeRule.onNodeWithTag("inbox_filter_scheduled").assertIsDisplayed()
        composeRule.onNodeWithTag("media_list_item_8401").assertIsDisplayed()
        composeRule.onNodeWithTag("media_list_item_8402").assertDoesNotExist()

        // Switch to Scheduled -> shows 8402
        composeRule.onNodeWithTag("inbox_filter_scheduled").performClick()
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.inboxFilter == InboxFilter.SCHEDULED
        }
        composeRule.onNodeWithTag("media_list_item_8402").assertIsDisplayed()
        composeRule.onNodeWithTag("media_list_item_8401").assertDoesNotExist()

        // Cancel timer moves 8402 back to PENDING_DECISION (Needs review) and clears expiry
        viewModel.cancelTimer(8402L)
        composeRule.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            latestState.inboxNeedsReviewItems.size == 2 && latestState.inboxScheduledItems.isEmpty()
        }
        val cancelled = runBlocking { container.database.screenshotDao().getById(8402L) }
        assertEquals(LifecycleState.PENDING_DECISION, cancelled?.lifecycleState)
        assertNull(cancelled?.expiresAtMillis)
        assertNull(cancelled?.timerDurationMillis)
    }

    @Test
    fun `detail sheet exposes Cancel timer and Change timer for Scheduled screenshot`() {
        val futureExpiry = System.currentTimeMillis() + TimerPresets.ONE_HOUR_MILLIS
        val scheduled = entity(
            8450L,
            LifecycleState.TIMED,
            expiresAt = futureExpiry,
            timerDurationMillis = TimerPresets.ONE_HOUR_MILLIS
        )
        var cancelledId: Long? = null
        var changedTimerId: Long? = null

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                ScreenshotDetailBottomSheet(
                    item = scheduled,
                    onDismiss = {},
                    onKeep = {},
                    onChangeTimer = { changedTimerId = scheduled.mediaStoreId },
                    onCancelTimer = { cancelledId = scheduled.mediaStoreId },
                    onStageDelete = {},
                    onRestoreFromDeleted = {},
                    onMoveToAndroidTrash = {},
                    onPermanentDelete = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_cancel_timer_button").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(8450L, cancelledId)
        composeRule.onNodeWithText("Change timer").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(8450L, changedTimerId)
    }

    @Test
    fun `timer expiry moves only expired TIMED items to Ready for removal while Saved stays protected`() = runBlocking {
        val now = System.currentTimeMillis()
        seedEntities(
            entity(
                8501L,
                LifecycleState.TIMED,
                expiresAt = now - 5_000L,
                timerDurationMillis = TimerPresets.ONE_HOUR_MILLIS
            ),
            entity(8502L, LifecycleState.KEPT)
        )

        val expired = container.lifecycleEngine.reconcileTimers()
        assertEquals(listOf(8501L), expired.map { it.mediaStoreId })

        val expiredRow = container.database.screenshotDao().getById(8501L)
        assertEquals(LifecycleState.IN_APP_TRASH, expiredRow?.lifecycleState)
        assertEquals(DeletionState.NONE, expiredRow?.deletionState)
        assertTrue((expiredRow?.purgeAtMillis ?: 0L) > now)

        val savedRow = container.database.screenshotDao().getById(8502L)
        assertEquals(LifecycleState.KEPT, savedRow?.lifecycleState)
    }

    @Test
    fun `trash screen renders filtered Ready for removal and In Android Trash sections with updated explanations`() {
        val now = System.currentTimeMillis()
        var deletedItems by mutableStateOf(
            listOf(
                entity(
                    8601L,
                    LifecycleState.IN_APP_TRASH,
                    DeletionState.NONE,
                    trashedAt = now - 60_000L,
                    purgeAt = now + 29L * 24L * 60L * 60L * 1000L
                ),
                entity(
                    8602L,
                    LifecycleState.DELETED,
                    DeletionState.TRASHED_RECOVERABLE,
                    trashedAt = now - 30_000L
                )
            )
        )
        var activeTrashFilter by mutableStateOf(TrashFilter.READY_FOR_REMOVAL)

        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    HomeScreen(
                        uiState = ShotBinUiState(
                            preferencesLoaded = true,
                            preferences = UserPreferences(viewMode = ViewMode.LIST),
                            activeTab = HomeTab.DELETED,
                            deletedFilter = activeTrashFilter,
                            deleted = deletedItems,
                            permissionHealth = PermissionHealth(
                                mediaAccessLevel = MediaAccessLevel.FULL,
                                notificationsGranted = true,
                                overlayGranted = false
                            )
                        ),
                        snackbarHostState = remember { SnackbarHostState() },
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
        composeRule.onNodeWithTag("workspace_destination_title").assertTextEquals("Trash")
        composeRule.onNodeWithTag("trash_filter_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("trash_section_ready_for_removal").assertIsDisplayed()
        composeRule.onNodeWithTag("trash_section_android_trash").assertDoesNotExist()
        composeRule.onNodeWithTag("home_list_view").performScrollToNode(hasTestTag("media_list_item_8601"))
        composeRule.onNodeWithTag("media_list_item_8601").assertIsDisplayed()
        composeRule.onNodeWithTag("media_list_item_8602").assertDoesNotExist()
        assertTrue(
            composeRule.onAllNodesWithText(
                "These screenshots are held by ShotBin for recovery. They may still be present in your Gallery until you choose a final removal action."
            ).fetchSemanticsNodes().isNotEmpty()
        )

        composeRule.onNodeWithTag("trash_filter_android_trash").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("trash_section_android_trash").assertIsDisplayed()
        composeRule.onNodeWithTag("trash_section_ready_for_removal").assertDoesNotExist()
        composeRule.onNodeWithTag("home_list_view").performScrollToNode(hasTestTag("media_list_item_8602"))
        composeRule.onNodeWithTag("media_list_item_8602").assertIsDisplayed()
        composeRule.onNodeWithTag("media_list_item_8601").assertDoesNotExist()
        assertTrue(
            composeRule.onAllNodesWithText(
                "These screenshots have been moved to your device's Trash."
            ).fetchSemanticsNodes().isNotEmpty()
        )

        // Never shows unverified 30-day Android Trash promise
        assertTrue(
            composeRule.onAllNodesWithText("30 days in Android Trash", substring = true)
                .fetchSemanticsNodes().isEmpty()
        )

        // Empty Trash state shows accurate explanation
        deletedItems = emptyList()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Your Trash is empty").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Screenshots you delete from Inbox or whose cleanup timers expire appear here for recovery or final removal."
        ).assertIsDisplayed()
    }

    @Test
    fun `saved screen displays local device protection explanation`() {
        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                HomeScreen(
                    uiState = ShotBinUiState(
                        preferencesLoaded = true,
                        preferences = UserPreferences(viewMode = ViewMode.LIST),
                        activeTab = HomeTab.KEPT,
                        kept = listOf(entity(8701L, LifecycleState.KEPT)),
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = true,
                            overlayGranted = false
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
        composeRule.onNodeWithTag("workspace_destination_title").assertTextEquals("Saved")
        composeRule.onNodeWithTag("saved_header_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Your saved screenshots").assertIsDisplayed()
        composeRule.onNodeWithText(
            "These screenshots are protected from ShotBin's scheduled cleanup and stay stored locally on your device."
        ).assertIsDisplayed()
    }

    @Test
    fun `home dashboard hero uses plain language and distinguishes review vs scheduled items`() {
        val futureExpiry = System.currentTimeMillis() + TimerPresets.ONE_HOUR_MILLIS
        composeRule.setContent {
            ShotBinTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                Box(modifier = Modifier.width(360.dp)) {
                    HomeDashboardScreen(
                        uiState = ShotBinUiState(
                            preferencesLoaded = true,
                            pending = listOf(
                                entity(8801L, LifecycleState.PENDING_DECISION),
                                entity(8802L, LifecycleState.PENDING_DECISION),
                                entity(
                                    8803L,
                                    LifecycleState.TIMED,
                                    expiresAt = futureExpiry,
                                    timerDurationMillis = TimerPresets.ONE_HOUR_MILLIS
                                )
                            ),
                            deleted = listOf(entity(8804L, LifecycleState.IN_APP_TRASH)),
                            permissionHealth = PermissionHealth(
                                mediaAccessLevel = MediaAccessLevel.FULL,
                                notificationsGranted = true,
                                overlayGranted = false
                            )
                        ),
                        snackbarHostState = remember { SnackbarHostState() },
                        onCleanScreenshots = {},
                        onChooseFolder = {},
                        onOpenManageSources = {},
                        onOpenSettings = {},
                        onScanNow = {},
                        onSelectAnalyticsPeriod = {},
                        onSelectAnalyticsMetric = {},
                        onConfirmCleanFolderNow = {},
                        onDismissFolderDialog = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Review your screenshots").assertIsDisplayed()
        composeRule.onNodeWithText("Choose what to delete, save, or schedule for later.").assertIsDisplayed()
        composeRule.onNodeWithTag("home_hero_open_inbox_cta", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Open Inbox").assertIsDisplayed()
        composeRule.onNodeWithText("2 to review · 1 scheduled").assertIsDisplayed()

        // Never shows internal lifecycle jargon on dashboard hero
        assertTrue(
            composeRule.onAllNodesWithText("IN_APP_TRASH", substring = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithText("in Deleted", substring = true)
                .fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun `notification deep link helper exposes new and legacy tab extras cleanly`() {
        assertEquals("inbox", ShotBinNotificationManager.TAB_INBOX)
        assertEquals("trash", ShotBinNotificationManager.TAB_TRASH)
        assertEquals("saved", ShotBinNotificationManager.TAB_SAVED)
        assertEquals("pending", ShotBinNotificationManager.TAB_PENDING)
        assertEquals("deleted", ShotBinNotificationManager.TAB_DELETED)
        assertEquals("kept", ShotBinNotificationManager.TAB_KEPT)
        assertEquals("Inbox", HomeTab.PENDING.label)
        assertEquals("Trash", HomeTab.DELETED.label)
        assertEquals("Saved", HomeTab.KEPT.label)
    }
}
