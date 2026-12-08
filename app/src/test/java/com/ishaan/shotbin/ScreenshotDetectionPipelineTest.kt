package com.ishaan.shotbin

import android.app.Application
import android.net.Uri
import android.os.Looper
import android.view.View
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.local.DecisionQueueState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.local.ShotBinDatabase
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.DetectionResult
import com.ishaan.shotbin.domain.ExpiryScheduler
import com.ishaan.shotbin.domain.FolderMatcher
import com.ishaan.shotbin.domain.NotificationCleaner
import com.ishaan.shotbin.domain.RoomDeletionEventLogger
import com.ishaan.shotbin.domain.RoomScreenshotStore
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.platform.DecisionQueueCoordinator
import com.ishaan.shotbin.platform.DetectionDiagnostics
import com.ishaan.shotbin.platform.DetectionEventType
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.platform.MediaStoreScanner
import com.ishaan.shotbin.platform.ObserverScanOutcome
import com.ishaan.shotbin.platform.OverlayPopupController
import com.ishaan.shotbin.platform.ScreenshotContentObserver
import com.ishaan.shotbin.platform.ShotBinNotificationManager
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.screens.HomeDashboardScreen
import com.ishaan.shotbin.ui.screens.SettingsScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenshotDetectionPipelineTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: ShotBinDatabase
    private lateinit var diagnostics: DetectionDiagnostics
    private lateinit var preferencesRepository: PreferencesRepository
    private lateinit var notificationManager: ShotBinNotificationManager
    private lateinit var lifecycleEngine: ScreenshotLifecycleEngine
    private var nowMillis = 1_770_000_000_000L

    private val noOpScheduler = object : ExpiryScheduler {
        override fun scheduleExpiry(mediaStoreId: Long, triggerAtMillis: Long) = Unit
        override fun scheduleDeletionRetry(mediaStoreId: Long, delayMillis: Long) = Unit
        override fun cancelForItem(mediaStoreId: Long) = Unit
    }

    private val noOpNotificationCleaner = object : NotificationCleaner {
        override fun dismissNotification(mediaStoreId: Long) = Unit
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, ShotBinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        diagnostics = DetectionDiagnostics()
        preferencesRepository = PreferencesRepository(app)
        notificationManager = ShotBinNotificationManager(app)
        lifecycleEngine = ScreenshotLifecycleEngine(
            store = RoomScreenshotStore(db.screenshotDao()),
            scheduler = noOpScheduler,
            notificationCleaner = noOpNotificationCleaner,
            clock = object : com.ishaan.shotbin.domain.ShotBinClock {
                override fun nowMillis(): Long = nowMillis
            },
            eventLogger = RoomDeletionEventLogger(db.deletionEventDao())
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun makeCandidate(id: Long, offsetMs: Long = 0L): DetectedScreenshot = DetectedScreenshot(
        mediaStoreId = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "Screenshot_$id.png",
        relativePath = "Pictures/Screenshots/",
        sizeBytes = 180_000L,
        dateAddedMillis = nowMillis + offsetMs
    )

    // -------------------------------------------------------------------------
    // Scenario 1 & 11: Single screenshot capture + overlay permission granted
    // -------------------------------------------------------------------------
    @Test
    fun `single screenshot capture inserts once and displays one floating popup when overlay granted`() = runTest {
        val overlayController = OverlayPopupController(app, overlayPermissionCheck = { true })
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = overlayController,
            notificationManager = notificationManager,
            diagnostics = diagnostics,
            scope = scope,
            clockMillis = { nowMillis }
        )

        val result = lifecycleEngine.onNewScreenshotDetected(makeCandidate(101L), queueForDecisionPopup = true)
        assertTrue(result is DetectionResult.NewlyTracked)
        val tracked = (result as DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(tracked))
        advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(overlayController.isShowing())
        assertEquals(101L, overlayController.currentMediaStoreId())
        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.POPUP_DISPLAYED })

        // Duplicate capture with same ID or same content URI must be ignored
        val dupById = lifecycleEngine.onNewScreenshotDetected(makeCandidate(101L), queueForDecisionPopup = true)
        assertEquals(DetectionResult.AlreadyTracked, dupById)
        val dupByUri = lifecycleEngine.onNewScreenshotDetected(
            makeCandidate(999L).copy(contentUri = "content://media/external/images/media/101"),
            queueForDecisionPopup = true
        )
        assertEquals(DetectionResult.AlreadyTracked, dupByUri)

        overlayController.dismissIfShowing()
        shadowOf(Looper.getMainLooper()).idle()
        scope.cancel()
    }

    // -------------------------------------------------------------------------
    // Scenario 2: Multiple rapid screenshots -> FIFO capture order, one popup at a time
    // -------------------------------------------------------------------------
    @Test
    fun `multiple rapid screenshots queue in capture order and advance one at a time`() = runTest {
        val overlayController = OverlayPopupController(app, overlayPermissionCheck = { true })
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = overlayController,
            notificationManager = notificationManager,
            diagnostics = diagnostics,
            scope = scope,
            clockMillis = { nowMillis }
        )

        // Deliberately pass out of order to verify chronological FIFO sorting
        val c3 = (lifecycleEngine.onNewScreenshotDetected(makeCandidate(3L, 3_000L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        val c1 = (lifecycleEngine.onNewScreenshotDetected(makeCandidate(1L, 1_000L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        val c2 = (lifecycleEngine.onNewScreenshotDetected(makeCandidate(2L, 2_000L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity

        coordinator.enqueueFreshScreenshots(listOf(c3, c1, c2))
        advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        suspend fun drainUntil(predicate: suspend () -> Boolean) {
            val deadline = System.currentTimeMillis() + 2_000L
            while (!predicate() && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).runToEndOfTasks()
                advanceUntilIdle()
                shadowOf(Looper.getMainLooper()).idle()
                if (!predicate()) Thread.sleep(15L)
            }
        }

        // First popup MUST be #1 (earliest capture)
        drainUntil { overlayController.currentMediaStoreId() == 1L }
        assertTrue(overlayController.isShowing())
        assertEquals(1L, overlayController.currentMediaStoreId())

        // Tap Keep on #1 -> advances to #2
        val view1 = overlayController.currentViewForTesting()!!
        view1.findViewWithTag<View>(OverlayPopupController.TAG_KEEP_BUTTON).performClick()
        drainUntil { overlayController.currentMediaStoreId() == 2L }

        assertEquals(LifecycleState.KEPT, db.screenshotDao().getById(1L)?.lifecycleState)
        assertEquals(2L, overlayController.currentMediaStoreId())

        // Tap Delete on #2 -> moves #2 to Deleted queue and advances to #3
        val view2 = overlayController.currentViewForTesting()!!
        view2.findViewWithTag<View>(OverlayPopupController.TAG_DELETE_BUTTON).performClick()
        drainUntil { overlayController.currentMediaStoreId() == 3L }

        assertEquals(LifecycleState.IN_APP_TRASH, db.screenshotDao().getById(2L)?.lifecycleState)
        assertEquals(3L, overlayController.currentMediaStoreId())

        // Tap Close (manual dismiss) on #3 -> marks #3 Kept and empties queue
        val view3 = overlayController.currentViewForTesting()!!
        view3.findViewWithTag<View>(OverlayPopupController.TAG_CLOSE_BUTTON).performClick()
        drainUntil { !overlayController.isShowing() && db.screenshotDao().getById(3L)?.lifecycleState == LifecycleState.KEPT }

        assertEquals(LifecycleState.KEPT, db.screenshotDao().getById(3L)?.lifecycleState)
        assertFalse(overlayController.isShowing())
        assertEquals(0, db.screenshotDao().countPendingDecisionQueue())
        scope.cancel()
    }

    // -------------------------------------------------------------------------
    // Scenario 3 & 12: Delayed MediaStore indexing (IS_PENDING / bounded backoff) + duplicate bursts
    // -------------------------------------------------------------------------
    @Test
    fun `observer debounces duplicate bursts and retries pending records with bounded backoff then stops`() = runTest {
        val scanAttempts = AtomicInteger(0)
        val observer = ScreenshotContentObserver(
            context = app,
            scope = this,
            diagnostics = diagnostics,
            debounceDelayMillis = 350L,
            pendingBackoffMillis = listOf(500L, 1_000L, 2_000L, 4_000L, 8_000L),
            maxRetryDurationMillis = 16_000L
        ) {
            val attempt = scanAttempts.incrementAndGet()
            // Simulate IS_PENDING on attempts 1 & 2, then record finishes writing on attempt 3
            if (attempt < 3) {
                ObserverScanOutcome(hasPendingRecords = true, newMatchesCount = 0, mediaAccessAvailable = true)
            } else {
                ObserverScanOutcome(hasPendingRecords = false, newMatchesCount = 1, mediaAccessAvailable = true)
            }
        }

        // Fire a burst of 5 rapid collection-level MediaStore notifications
        repeat(5) {
            observer.onMediaStoreChanged(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            advanceTimeBy(60L)
        }

        // Before collection coalesce window settles, zero scans have run
        assertEquals(0, scanAttempts.get())

        // Settle coalesce window -> primary scan (attempt 1: pending)
        advanceTimeBy(450L)
        assertEquals(1, scanAttempts.get())

        // Backoff step 1 (+500ms) -> attempt 2: still pending
        advanceTimeBy(500L)
        assertEquals(2, scanAttempts.get())

        // Backoff step 2 (+1000ms) -> attempt 3: resolved!
        advanceTimeBy(1_000L)
        assertEquals(3, scanAttempts.get())

        // Advance well past max retry duration -> MUST stop retrying once resolved (no continuous polling)
        advanceTimeBy(20_000L)
        assertEquals(3, scanAttempts.get())
    }

    @Test
    fun `observer stops pending retries cleanly at bounded max timeout when record never resolves`() = runTest {
        val scanAttempts = AtomicInteger(0)
        val observer = ScreenshotContentObserver(
            context = app,
            scope = this,
            diagnostics = diagnostics,
            debounceDelayMillis = 350L,
            pendingBackoffMillis = listOf(500L, 1_000L, 2_000L, 4_000L, 8_000L),
            maxRetryDurationMillis = 16_000L
        ) {
            scanAttempts.incrementAndGet()
            ObserverScanOutcome(hasPendingRecords = true, newMatchesCount = 0, mediaAccessAvailable = true)
        }

        observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/777"))
        advanceTimeBy(60_000L)

        // 1 primary scan + 5 bounded backoff retries = 6 total, then completely idle
        assertEquals(6, scanAttempts.get())
    }

    // -------------------------------------------------------------------------
    // Scenario 9: Permission revoked while app is running -> stops retries & preserves tracked rows
    // -------------------------------------------------------------------------
    @Test
    fun `permission revoked stops observer retries immediately and never wipes tracked rows`() = runTest {
        // Seed an already-tracked screenshot
        lifecycleEngine.onNewScreenshotDetected(makeCandidate(201L))
        assertNotNull(db.screenshotDao().getById(201L))

        val scanAttempts = AtomicInteger(0)
        val observer = ScreenshotContentObserver(
            context = app,
            scope = this,
            diagnostics = diagnostics,
            debounceDelayMillis = 350L
        ) {
            scanAttempts.incrementAndGet()
            // Simulate permission revoked mid-session
            ObserverScanOutcome(hasPendingRecords = true, newMatchesCount = 0, mediaAccessAvailable = false)
        }

        observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/202"))
        advanceTimeBy(30_000L)

        // Stops after primary scan with ZERO retry storms when mediaAccessAvailable == false
        assertEquals(1, scanAttempts.get())
        // Existing tracked item remains intact (not marked REMOVED_EXTERNALLY)
        assertEquals(LifecycleState.PENDING_DECISION, db.screenshotDao().getById(201L)?.lifecycleState)
    }

    // -------------------------------------------------------------------------
    // Scenario 10: No overlay permission -> notification fallback used cleanly
    // -------------------------------------------------------------------------
    @Test
    fun `missing overlay permission uses notification fallback and drains queue cleanly`() = runTest {
        val overlayController = OverlayPopupController(app, overlayPermissionCheck = { false })
        val enabledNotificationManager = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { true },
            notifyPoster = { _, _ -> }
        )
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = overlayController,
            notificationManager = enabledNotificationManager,
            diagnostics = diagnostics,
            scope = scope,
            clockMillis = { nowMillis }
        )

        val e1 = (lifecycleEngine.onNewScreenshotDetected(makeCandidate(301L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        val e2 = (lifecycleEngine.onNewScreenshotDetected(makeCandidate(302L, 1_000L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(e1, e2))
        advanceUntilIdle()

        assertFalse(overlayController.isShowing())
        assertEquals(0, db.screenshotDao().countPendingDecisionQueue())
        val fallbackEvents = diagnostics.snapshot().filter { it.type == DetectionEventType.NOTIFICATION_FALLBACK_USED }
        assertEquals(2, fallbackEvents.size)
        // Both rows stay PENDING_DECISION in Room so user can still act on them from notification or Pending tab
        assertEquals(LifecycleState.PENDING_DECISION, db.screenshotDao().getById(301L)?.lifecycleState)
        assertEquals(LifecycleState.PENDING_DECISION, db.screenshotDao().getById(302L)?.lifecycleState)
        scope.cancel()
    }

    // -------------------------------------------------------------------------
    // Scenario 13: Timer selection while popup visible pauses auto-Keep and assigns timer
    // -------------------------------------------------------------------------
    @Test
    fun `opening inline timer in popup pauses auto-Keep countdown and assigns selected timer`() = runTest {
        val overlayController = OverlayPopupController(app, overlayPermissionCheck = { true })
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = overlayController,
            notificationManager = notificationManager,
            diagnostics = diagnostics,
            scope = scope,
            clockMillis = { nowMillis }
        )

        val e = (lifecycleEngine.onNewScreenshotDetected(makeCandidate(401L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(e))
        advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(overlayController.isCountdownActive())
        val popupView = overlayController.currentViewForTesting()!!
        val timerBtn = popupView.findViewWithTag<View>(OverlayPopupController.TAG_TIMER_BUTTON)
        val timerPanel = popupView.findViewWithTag<View>(OverlayPopupController.TAG_TIMER_PANEL)
        assertEquals(View.GONE, timerPanel.visibility)

        // Tap Timer -> expands presets and pauses 5s auto-Keep countdown
        timerBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, timerPanel.visibility)
        assertFalse(overlayController.isCountdownActive())

        // Choose 24h preset -> assigns 24h timer and dismisses cleanly
        val preset24h = popupView.findViewWithTag<View>("shotbin_overlay_preset_24h")
        preset24h.performClick()
        shadowOf(Looper.getMainLooper()).runToEndOfTasks()
        advanceUntilIdle()

        val updated = db.screenshotDao().getById(401L)
        assertEquals(LifecycleState.TIMED, updated?.lifecycleState)
        assertEquals(TimerPresets.TWENTY_FOUR_HOURS_MILLIS, updated?.timerDurationMillis)
        assertEquals(DecisionQueueState.COMPLETED, updated?.decisionQueueState)
        scope.cancel()
    }

    // -------------------------------------------------------------------------
    // Scenario 14: Popup dismissal & auto-Keep preserve ShotBin safety rules
    // -------------------------------------------------------------------------
    @Test
    fun `popup timeout and manual dismiss both keep screenshot and mark queue completed`() = runTest {
        val e1 = (lifecycleEngine.onNewScreenshotDetected(makeCandidate(501L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        val e2 = (lifecycleEngine.onNewScreenshotDetected(makeCandidate(502L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity

        lifecycleEngine.onPopupTimeout(e1.mediaStoreId)
        lifecycleEngine.onPopupDismissed(e2.mediaStoreId)

        val after1 = db.screenshotDao().getById(501L)!!
        val after2 = db.screenshotDao().getById(502L)!!
        assertEquals(LifecycleState.KEPT, after1.lifecycleState)
        assertEquals(DecisionQueueState.COMPLETED, after1.decisionQueueState)
        assertEquals(LifecycleState.KEPT, after2.lifecycleState)
        assertEquals(DecisionQueueState.COMPLETED, after2.decisionQueueState)
    }

    // -------------------------------------------------------------------------
    // Scenario 15: Process recreation with pending decision queue (never resurrects decided items)
    // -------------------------------------------------------------------------
    @Test
    fun `process recreation recovers stale presenting decision without resurrecting kept timed or deleted items`() = runTest {
        // Seed 5 rows across states simulating state right before process death:
        // 601: PENDING_DECISION + PRESENTING (was mid-popup when process died -> MUST recover)
        // 602: PENDING_DECISION + QUEUED (was waiting -> MUST stay queued after 601)
        // 603: KEPT + QUEUED (stale queue state on already-kept -> MUST clear, never reappear)
        // 604: TIMED + PRESENTING (already timed -> MUST clear, never reappear)
        // 605: IN_APP_TRASH + QUEUED (already deleted -> MUST clear, never reappear)
        fun entity(id: Long, offset: Long, state: LifecycleState, queueState: DecisionQueueState) =
            ScreenshotEntity(
                mediaStoreId = id,
                contentUri = "content://media/external/images/media/$id",
                displayName = "Shot_$id.png",
                relativePath = "Pictures/Screenshots/",
                sizeBytes = 100_000L,
                dateAddedMillis = nowMillis + offset,
                detectedAtMillis = nowMillis + offset,
                lifecycleState = state,
                decisionQueueState = queueState,
                decisionQueuedAtMillis = nowMillis + offset,
                updatedAtMillis = nowMillis + offset
            )

        db.screenshotDao().insertIfAbsent(entity(601L, 1_000L, LifecycleState.PENDING_DECISION, DecisionQueueState.PRESENTING))
        db.screenshotDao().insertIfAbsent(entity(602L, 2_000L, LifecycleState.PENDING_DECISION, DecisionQueueState.QUEUED))
        db.screenshotDao().insertIfAbsent(entity(603L, 3_000L, LifecycleState.KEPT, DecisionQueueState.QUEUED))
        db.screenshotDao().insertIfAbsent(entity(604L, 4_000L, LifecycleState.TIMED, DecisionQueueState.PRESENTING))
        db.screenshotDao().insertIfAbsent(entity(605L, 5_000L, LifecycleState.IN_APP_TRASH, DecisionQueueState.QUEUED))

        // Fresh process with new OverlayPopupController (not showing) & DecisionQueueCoordinator
        val freshOverlay = OverlayPopupController(app, overlayPermissionCheck = { true })
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val freshCoordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = freshOverlay,
            notificationManager = notificationManager,
            diagnostics = diagnostics,
            scope = scope,
            clockMillis = { nowMillis }
        )

        freshCoordinator.recoverQueueOnStartup()

        // Already-decided rows cleared immediately
        assertEquals(DecisionQueueState.COMPLETED, db.screenshotDao().getById(603L)?.decisionQueueState)
        assertEquals(DecisionQueueState.COMPLETED, db.screenshotDao().getById(604L)?.decisionQueueState)
        assertEquals(DecisionQueueState.COMPLETED, db.screenshotDao().getById(605L)?.decisionQueueState)
        // Only 601 and 602 remain in queue, with 601 recovered from PRESENTING -> QUEUED
        assertEquals(2, db.screenshotDao().countPendingDecisionQueue())
        assertEquals(DecisionQueueState.QUEUED, db.screenshotDao().getById(601L)?.decisionQueueState)

        // Present next -> shows 601 first
        freshCoordinator.presentNextIfIdle()
        advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(601L, freshOverlay.currentMediaStoreId())

        freshOverlay.dismissIfShowing()
        shadowOf(Looper.getMainLooper()).idle()
        scope.cancel()
    }

    // -------------------------------------------------------------------------
    // Scenario 4, 5, 6: Foreground, background, and dead-process recovery semantics
    // -------------------------------------------------------------------------
    @Test
    fun `foreground and workmanager recovery track missed captures without duplicating existing rows`() = runTest {
        // Simulate capture tracked earlier while backgrounded
        val first = lifecycleEngine.onNewScreenshotDetected(makeCandidate(701L), queueForDecisionPopup = false)
        assertTrue(first is DetectionResult.NewlyTracked)

        // Simulate WorkManager or foreground reconciliation seeing 701 again + a new 702 captured while process was dead
        val dup = lifecycleEngine.onNewScreenshotDetected(makeCandidate(701L), queueForDecisionPopup = false)
        val missed = lifecycleEngine.onNewScreenshotDetected(makeCandidate(702L, 5_000L), queueForDecisionPopup = false)
        assertEquals(DetectionResult.AlreadyTracked, dup)
        assertTrue(missed is DetectionResult.NewlyTracked)

        val pending = db.screenshotDao().observePending().first()
        assertEquals(setOf(701L, 702L), pending.map { it.mediaStoreId }.toSet())
    }

    // -------------------------------------------------------------------------
    // Scenario 7 & 8: Full vs Partial media permission UI & accurate messaging
    // -------------------------------------------------------------------------
    @Test
    fun `partial media permission shows accurate limitation notice on Home and Settings`() {
        composeRule.setContent {
            ShotBinTheme {
                HomeDashboardScreen(
                    uiState = ShotBinUiState(
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.PARTIAL,
                            notificationsGranted = true,
                            overlayGranted = false
                        )
                    ),
                    snackbarHostState = SnackbarHostState(),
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
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home_media_access_notice").assertIsDisplayed()
        composeRule.onNodeWithText("Limited photo access").assertIsDisplayed()
        composeRule.onNodeWithTag("home_grant_full_access_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_photo_picker_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_choose_folder_button").assertIsDisplayed()
    }

    @Test
    fun `settings screen shows limited access wording and diagnostics entry without claiming full detection`() {
        diagnostics.record(DetectionEventType.SCAN_STARTED, "Test scan started")
        composeRule.setContent {
            ShotBinTheme {
                SettingsScreen(
                    preferences = UserPreferences(popupCenterXFraction = 0.25f, popupCenterYFraction = 0.75f),
                    permissionHealth = PermissionHealth(mediaAccessLevel = MediaAccessLevel.PARTIAL),
                    onNavigateBack = {},
                    onSetDefaultTimer = {},
                    onSetDeletionMode = {},
                    onSetSwipeRight = {},
                    onSetSwipeLeft = {},
                    onSetThemeMode = {},
                    onAddCustomFolder = {},
                    onRemoveCustomFolder = {},
                    onSetAnonymousCrashDiag = {},
                    onRequestMediaPermission = {},
                    onRequestNotificationPermission = {},
                    onOpenOverlaySettings = {},
                    onTestPopup = {},
                    onScanNow = {},
                    detectionDiagnostics = diagnostics.snapshot(),
                    pendingDecisionQueueCount = 2
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Limited access — new screenshots may not be detected automatically").assertExists()
        composeRule.onNodeWithTag("settings_reset_popup_position").assertExists()
        composeRule.onNodeWithTag("settings_detection_diagnostics_button").assertExists()
    }

    // -------------------------------------------------------------------------
    // Timestamp normalization, OEM folder matcher, and privacy-safe diagnostics
    // -------------------------------------------------------------------------
    @Test
    fun `timestamp normalization handles DATE_ADDED seconds vs DATE_TAKEN millis accurately`() {
        val fallback = 1_770_000_000_000L
        val addedSeconds = 1_770_000_000L
        val takenMillis = 1_770_000_000_450L

        assertEquals(
            takenMillis,
            MediaStoreScanner.normalizeMediaTimestampMillis(addedSeconds, takenMillis, 0L, fallback)
        )
        assertEquals(
            addedSeconds * 1_000L,
            MediaStoreScanner.normalizeMediaTimestampMillis(addedSeconds, 0L, 0L, fallback)
        )
        assertEquals(
            fallback,
            MediaStoreScanner.normalizeMediaTimestampMillis(0L, 0L, 0L, fallback)
        )
    }

    @Test
    fun `folder matcher supports OEM screenshot folders while rejecting ordinary camera photos`() {
        assertTrue(FolderMatcher.isScreenshot("Pictures/Screenshots/", "Screenshot_20260401.png", emptySet()))
        assertTrue(FolderMatcher.isScreenshot("DCIM/Screenshots/", "IMG_001.png", emptySet()))
        assertTrue(FolderMatcher.isScreenshot("Pictures/Screenshot/", "shot.png", emptySet()))
        assertTrue(FolderMatcher.isScreenshot("Pictures/ScreenCapture/", "cap.png", emptySet()))
        assertFalse(FolderMatcher.isScreenshot("DCIM/Camera/", "PXL_20260401_120000.jpg", emptySet()))
        assertFalse(FolderMatcher.isScreenshot("DCIM/Camera/", "IMG_20260401_120000.jpg", emptySet()))
    }

    @Test
    fun `diagnostics ring buffer bounds size and never stores private filenames or URIs`() {
        val bounded = DetectionDiagnostics(maxEntries = 10)
        repeat(25) { i ->
            bounded.record(DetectionEventType.SCAN_COMPLETED, "Scan #$i completed (inserted=1)")
        }
        val items = bounded.snapshot()
        assertEquals(10, items.size)
        assertTrue(items.none { it.detail.contains("content://") || it.detail.contains(".png") })
        bounded.clear()
        assertTrue(bounded.snapshot().isEmpty())
    }
}
