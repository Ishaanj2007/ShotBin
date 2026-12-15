package com.ishaan.shotbin

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.local.DecisionQueueState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.local.ShotBinDatabase
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.DetectionResult
import com.ishaan.shotbin.domain.ExpiryScheduler
import com.ishaan.shotbin.domain.NotificationCleaner
import com.ishaan.shotbin.domain.RoomDeletionEventLogger
import com.ishaan.shotbin.domain.RoomScreenshotStore
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.platform.DecisionQueueCoordinator
import com.ishaan.shotbin.platform.DetectionDiagnostics
import com.ishaan.shotbin.platform.DetectionEventType
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.platform.NotificationDeliveryResult
import com.ishaan.shotbin.platform.OverlayAttachResult
import com.ishaan.shotbin.platform.OverlayPopupController
import com.ishaan.shotbin.platform.OverlayPopupDisplayOptions
import com.ishaan.shotbin.platform.ShotBinNotificationManager
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.ShotBinUiState
import com.ishaan.shotbin.ui.screens.HomeDashboardScreen
import com.ishaan.shotbin.ui.theme.ShotBinTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DecisionQueueReliabilityRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: ShotBinDatabase
    private lateinit var diagnostics: DetectionDiagnostics
    private lateinit var preferencesRepository: PreferencesRepository
    private lateinit var lifecycleEngine: ScreenshotLifecycleEngine
    private var nowMillis = 1_780_000_000_000L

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
        runBlocking {
            preferencesRepository.setDefaultTimerMillis(TimerPresets.TWENTY_FOUR_HOURS_MILLIS)
        }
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

    private fun candidate(id: Long, offsetMs: Long = 0L) = DetectedScreenshot(
        mediaStoreId = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "Screenshot_$id.png",
        relativePath = "Pictures/Screenshots/",
        sizeBytes = 150_000L,
        dateAddedMillis = nowMillis + offsetMs
    )

    // -------------------------------------------------------------------------
    // 1. Real WindowManager attachment confirmation & failure fallback
    // -------------------------------------------------------------------------
    @Test
    fun `WindowManager addView exception triggers cleanup, logs attachment failure, never logs POPUP_DISPLAYED, and falls back to notification`() = runTest {
        val failingOverlay = OverlayPopupController(
            context = app,
            overlayPermissionCheck = { true },
            windowAttacher = { _, _, _ ->
                throw WindowManager.BadTokenException("Simulated invalid overlay token")
            }
        )
        val postedNotifIds = mutableListOf<Int>()
        val workingNotifications = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { true },
            notifyPoster = { id, _ -> postedNotifIds.add(id) }
        )
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = failingOverlay,
            notificationManager = workingNotifications,
            diagnostics = diagnostics,
            scope = scope,
            clockMillis = { nowMillis }
        )

        val tracked = (lifecycleEngine.onNewScreenshotDetected(candidate(101L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(tracked))
        advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        // Overlay must NOT be showing, countdown must NOT be active, and POPUP_DISPLAYED must NEVER be recorded
        assertFalse(failingOverlay.isShowing())
        assertFalse(failingOverlay.isCountdownActive())

        val types = diagnostics.snapshot().map { it.type }
        assertTrue(DetectionEventType.POPUP_ATTACHMENT_REQUESTED in types)
        assertTrue(DetectionEventType.POPUP_ATTACHMENT_FAILED in types)
        assertFalse("POPUP_DISPLAYED must never be logged when addView throws", DetectionEventType.POPUP_DISPLAYED in types)
        assertTrue(DetectionEventType.NOTIFICATION_FALLBACK_ATTEMPTED in types)
        assertTrue(DetectionEventType.NOTIFICATION_FALLBACK_POSTED in types)
        assertEquals(1, postedNotifIds.size)

        // Screenshot stays PENDING_DECISION (never falsely Kept/Timed/Deleted)
        val row = db.screenshotDao().getById(101L)!!
        assertEquals(LifecycleState.PENDING_DECISION, row.lifecycleState)
        assertEquals(DecisionQueueState.COMPLETED, row.decisionQueueState)
        scope.cancel()
    }

    @Test
    fun `overlay attachment succeeding logs POPUP_ATTACHMENT_REQUESTED then POPUP_ATTACHMENT_SUCCEEDED and POPUP_DISPLAYED`() = runTest {
        val overlay = OverlayPopupController(app, overlayPermissionCheck = { true })
        val notifications = ShotBinNotificationManager(app)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = overlay,
            notificationManager = notifications,
            diagnostics = diagnostics,
            scope = scope,
            clockMillis = { nowMillis }
        )

        val tracked = (lifecycleEngine.onNewScreenshotDetected(candidate(102L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(tracked))
        advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(overlay.isShowing())
        assertEquals(102L, overlay.currentMediaStoreId())
        val orderedTypes = diagnostics.snapshot().asReversed().map { it.type }
        val reqIdx = orderedTypes.indexOf(DetectionEventType.POPUP_ATTACHMENT_REQUESTED)
        val okIdx = orderedTypes.indexOf(DetectionEventType.POPUP_ATTACHMENT_SUCCEEDED)
        val dispIdx = orderedTypes.indexOf(DetectionEventType.POPUP_DISPLAYED)
        assertTrue(reqIdx >= 0 && okIdx > reqIdx && dispIdx >= okIdx)

        overlay.dismissIfShowing()
        shadowOf(Looper.getMainLooper()).idle()
        scope.cancel()
    }

    // -------------------------------------------------------------------------
    // 2. Notification delivery verification (permission / app toggle / channel / failure)
    // -------------------------------------------------------------------------
    @Test
    fun `notification manager accurately distinguishes permission denied, app disabled, channel disabled, failure, and posted`() {
        val entity = ScreenshotEntity(
            mediaStoreId = 201L,
            contentUri = "content://media/external/images/media/201",
            displayName = "Shot.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = nowMillis,
            detectedAtMillis = nowMillis,
            lifecycleState = LifecycleState.PENDING_DECISION
        )

        val permDenied = ShotBinNotificationManager(
            context = app,
            permissionCheck = { false },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { true }
        ).showDecisionNotification(entity, 3_600_000L)
        assertEquals(NotificationDeliveryResult.PermissionDenied, permDenied)

        val appDisabled = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { false },
            channelEnabledCheck = { true }
        ).showDecisionNotification(entity, 3_600_000L)
        assertEquals(NotificationDeliveryResult.NotificationsDisabled, appDisabled)

        val channelDisabled = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { false }
        ).showDecisionNotification(entity, 3_600_000L)
        assertEquals(NotificationDeliveryResult.ChannelDisabled, channelDisabled)

        val failed = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { true },
            notifyPoster = { _, _ -> throw SecurityException("Blocked") }
        ).showDecisionNotification(entity, 3_600_000L)
        assertTrue(failed is NotificationDeliveryResult.Failed)

        val posted = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { true },
            notifyPoster = { _, _ -> }
        ).showDecisionNotification(entity, 3_600_000L)
        assertEquals(NotificationDeliveryResult.Posted, posted)
    }

    // -------------------------------------------------------------------------
    // 3. Both overlay and notifications unavailable -> safe in-app recovery
    // -------------------------------------------------------------------------
    @Test
    fun `when both overlay and notifications are unavailable item stays PENDING_DECISION with NONE queue state and increments recovery count`() = runTest {
        val noOverlay = OverlayPopupController(app, overlayPermissionCheck = { false })
        val noNotifications = ShotBinNotificationManager(
            context = app,
            permissionCheck = { false },
            notificationsEnabledCheck = { false },
            channelEnabledCheck = { false }
        )
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = noOverlay,
            notificationManager = noNotifications,
            diagnostics = diagnostics,
            scope = scope,
            clockMillis = { nowMillis }
        )

        val tracked = (lifecycleEngine.onNewScreenshotDetected(candidate(301L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(tracked))
        advanceUntilIdle()

        val row = db.screenshotDao().getById(301L)!!
        assertEquals(LifecycleState.PENDING_DECISION, row.lifecycleState)
        assertEquals("Must NOT falsely mark COMPLETED when notification was unavailable", DecisionQueueState.NONE, row.decisionQueueState)
        assertEquals(1, coordinator.inAppRecoveryCount.value)
        assertEquals(0, db.screenshotDao().countPendingDecisionQueue())

        val types = diagnostics.snapshot().map { it.type }
        assertTrue(DetectionEventType.NOTIFICATION_FALLBACK_UNAVAILABLE in types)
        assertTrue(DetectionEventType.DECISION_LEFT_PENDING_IN_APP in types)
        assertFalse(DetectionEventType.NOTIFICATION_FALLBACK_POSTED in types)

        // External decision resolves item and clears recovery count
        coordinator.onExternalDecision(301L)
        advanceUntilIdle()
        assertEquals(0, coordinator.inAppRecoveryCount.value)
        scope.cancel()
    }

    @Test
    fun `home dashboard displays unobtrusive in-app recovery banner when unnotified pending decisions exist`() {
        composeRule.setContent {
            ShotBinTheme {
                HomeDashboardScreen(
                    uiState = ShotBinUiState(
                        permissionHealth = PermissionHealth(
                            mediaAccessLevel = MediaAccessLevel.FULL,
                            notificationsGranted = false,
                            overlayGranted = false
                        ),
                        inAppRecoveryPendingCount = 2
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

        composeRule.onNodeWithTag("home_in_app_recovery_notice").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("2 new screenshots in Inbox").assertIsDisplayed()
        composeRule.onNodeWithTag("home_in_app_recovery_review_button").assertIsDisplayed()
    }

    // -------------------------------------------------------------------------
    // 4. Atomic DAO transitions & Custom Timer separation
    // -------------------------------------------------------------------------
    @Test
    fun `atomic DAO guards prevent re-queuing COMPLETED rows or double-claiming PRESENTING rows`() = runTest {
        val tracked = (lifecycleEngine.onNewScreenshotDetected(candidate(401L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        // First claim succeeds
        assertEquals(1, db.screenshotDao().markDecisionPresenting(tracked.mediaStoreId, nowMillis))
        // Second claim while already PRESENTING fails cleanly
        assertEquals(0, db.screenshotDao().markDecisionPresenting(tracked.mediaStoreId, nowMillis + 100L))

        // Mark COMPLETED -> subsequent updateDecisionQueueState must NOT resurrect it
        db.screenshotDao().markDecisionCompleted(tracked.mediaStoreId)
        assertEquals(0, db.screenshotDao().updateDecisionQueueState(tracked.mediaStoreId, DecisionQueueState.QUEUED, nowMillis + 200L))
        assertEquals(DecisionQueueState.COMPLETED, db.screenshotDao().getById(401L)?.decisionQueueState)
    }

    @Test
    fun `inline custom timer in overlay never launches MainActivity, preserves PENDING_DECISION until Set Timer, then updates TIMED and advances queue`() = runTest {
        val overlay = OverlayPopupController(app, overlayPermissionCheck = { true })
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = overlay,
            notificationManager = ShotBinNotificationManager(app),
            diagnostics = diagnostics,
            scope = scope,
            clockMillis = { nowMillis }
        )

        val e1 = (lifecycleEngine.onNewScreenshotDetected(candidate(501L, 1_000L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        val e2 = (lifecycleEngine.onNewScreenshotDetected(candidate(502L, 2_000L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(e1, e2))
        advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(501L, overlay.currentMediaStoreId())

        // Explicitly tap Timer -> Custom…
        val root = overlay.currentViewForTesting()!!
        root.findViewWithTag<View>(OverlayPopupController.TAG_TIMER_BUTTON).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_TIMER_BUTTON).performClick()
        shadowOf(Looper.getMainLooper()).runToEndOfTasks()
        advanceUntilIdle()

        // MainActivity must NEVER be launched; overlay stays open on 501L; 502L stays QUEUED
        assertEquals(null, shadowOf(app).nextStartedActivity)
        assertTrue(overlay.isShowing())
        assertEquals(501L, overlay.currentMediaStoreId())
        assertFalse(overlay.isCountdownActive())
        assertEquals(LifecycleState.PENDING_DECISION, db.screenshotDao().getById(501L)?.lifecycleState)
        assertEquals(DecisionQueueState.PRESENTING, db.screenshotDao().getById(501L)?.decisionQueueState)
        assertEquals(DecisionQueueState.QUEUED, db.screenshotDao().getById(502L)?.decisionQueueState)

        // Adjust custom editor to 1d 1h 0m and confirm via Set Timer
        root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_HOURS_PLUS).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        root.findViewWithTag<View>(OverlayPopupController.TAG_CUSTOM_CONFIRM_BUTTON).performClick()
        shadowOf(Looper.getMainLooper()).idleFor(250L, TimeUnit.MILLISECONDS)

        var attempts = 0
        while (attempts < 100 && overlay.currentMediaStoreId() != 502L) {
            advanceUntilIdle()
            shadowOf(Looper.getMainLooper()).idle()
            if (overlay.currentMediaStoreId() == 502L) break
            Thread.sleep(15L)
            attempts++
        }

        val updated501 = db.screenshotDao().getById(501L)!!
        assertEquals(LifecycleState.TIMED, updated501.lifecycleState)
        assertEquals(25L * 60L * 60_000L, updated501.timerDurationMillis)
        assertFalse(updated501.isCustomTimerOverride)
        assertEquals(DecisionQueueState.COMPLETED, updated501.decisionQueueState)
        assertEquals(null, shadowOf(app).nextStartedActivity)
        var defaultWait = 0
        while (defaultWait < 100 && preferencesRepository.preferencesFlow.first().defaultTimerMillis != 25L * 60L * 60_000L) {
            advanceUntilIdle()
            Thread.sleep(10L)
            defaultWait++
        }
        assertEquals(25L * 60L * 60_000L, preferencesRepository.preferencesFlow.first().defaultTimerMillis)

        // Next queued popup (#502) presents automatically after #501 completes
        assertEquals(502L, overlay.currentMediaStoreId())

        overlay.dismissIfShowing()
        shadowOf(Looper.getMainLooper()).idle()
        scope.cancel()
    }

    @Test
    fun `notification timer action still routes through EXTRA_OPEN_TIMER_ID to MainActivity`() {
        var capturedNotification: android.app.Notification? = null
        val manager = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { true },
            notifyPoster = { _, notif -> capturedNotification = notif }
        )
        val entity = ScreenshotEntity(
            mediaStoreId = 777L,
            contentUri = "content://media/external/images/media/777",
            displayName = "Shot_777.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = nowMillis,
            detectedAtMillis = nowMillis,
            lifecycleState = LifecycleState.PENDING_DECISION
        )
        val result = manager.showDecisionNotification(entity, 3_600_000L)
        assertEquals(NotificationDeliveryResult.Posted, result)

        val timerAction = capturedNotification!!.actions.first {
            it.title.toString() == app.getString(R.string.action_change_timer)
        }
        val intent = shadowOf(timerAction.actionIntent).savedIntent
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(777L, intent.getLongExtra(ShotBinNotificationManager.EXTRA_OPEN_TIMER_ID, -1L))
    }

    @Test
    fun `overlay onSelectTimer checks assignTimer result and does not mark COMPLETED when rejected or invalid`() = runTest {
        var capturedCallbacks: OverlayPopupController.Callbacks? = null
        val overlay = object : OverlayPopupController(app, overlayPermissionCheck = { true }) {
            override suspend fun showForScreenshotAndAwaitAttach(
                entity: ScreenshotEntity,
                options: OverlayPopupDisplayOptions,
                callbacks: Callbacks
            ): OverlayAttachResult {
                capturedCallbacks = callbacks
                return super.showForScreenshotAndAwaitAttach(entity, options, callbacks)
            }
        }
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = overlay,
            notificationManager = ShotBinNotificationManager(app),
            diagnostics = diagnostics,
            scope = scope,
            clockMillis = { nowMillis }
        )

        val e1 = (lifecycleEngine.onNewScreenshotDetected(candidate(801L, 1_000L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(e1))
        advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        val targetId = 802L
        val e2 = (lifecycleEngine.onNewScreenshotDetected(candidate(targetId, 2_000L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(e2))
        advanceUntilIdle()

        // Dismiss first item cleanly via Keep
        overlay.currentViewForTesting()!!.findViewWithTag<View>(OverlayPopupController.TAG_KEEP_BUTTON).performClick()
        shadowOf(Looper.getMainLooper()).idleFor(250L, TimeUnit.MILLISECONDS)

        var attachAttempts = 0
        while (attachAttempts < 100 && overlay.currentMediaStoreId() != targetId) {
            advanceUntilIdle()
            shadowOf(Looper.getMainLooper()).idle()
            if (overlay.currentMediaStoreId() == targetId) break
            Thread.sleep(15L)
            attachAttempts++
        }

        // Now 802 is presenting; reject invalid <60s via callbacks directly (guard inside coordinator)
        assertEquals(targetId, overlay.currentMediaStoreId())
        val callbacks = capturedCallbacks!!
        callbacks.onSelectTimer(targetId, 30_000L)
        advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(LifecycleState.PENDING_DECISION, db.screenshotDao().getById(targetId)?.lifecycleState)
        assertEquals(DecisionQueueState.PRESENTING, db.screenshotDao().getById(targetId)?.decisionQueueState)

        // If assignTimer returns null for a missing row, coordinator completes cleanly without marking a stale row
        val missingId = 899L
        callbacks.onSelectTimer(missingId, 300_000L)
        advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(null, db.screenshotDao().getById(missingId))
        assertEquals(LifecycleState.PENDING_DECISION, db.screenshotDao().getById(targetId)?.lifecycleState)

        overlay.dismissIfShowing()
        shadowOf(Looper.getMainLooper()).idle()
        scope.cancel()
    }

    @Test
    fun `overlay permission revoked right before attach returns PermissionDenied cleanly`() = runTest {
        val granted = AtomicBoolean(true)
        val controller = OverlayPopupController(
            context = app,
            overlayPermissionCheck = { granted.get() }
        )
        val entity = ScreenshotEntity(
            mediaStoreId = 601L,
            contentUri = "shotbin://preview",
            displayName = "Shot.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = nowMillis,
            detectedAtMillis = nowMillis
        )
        granted.set(false)
        val result = controller.showForScreenshotAndAwaitAttach(
            entity = entity,
            callbacks = object : OverlayPopupController.Callbacks {
                override fun onKeep(mediaStoreId: Long) = Unit
                override fun onDelete(mediaStoreId: Long) = Unit
                override fun onSelectTimer(mediaStoreId: Long, durationMillis: Long, isCustomSelection: Boolean) = Unit
                override fun onPopupTimeout(mediaStoreId: Long) = Unit
                override fun onPopupManualDismiss(mediaStoreId: Long) = Unit
            }
        )
        assertEquals(OverlayAttachResult.PermissionDenied, result)
        assertFalse(controller.isShowing())
    }

    @Test
    fun `duplicate enqueue is idempotent and FIFO ordering advances one active popup at a time`() = runTest {
        val capturedCallbacks = mutableListOf<Pair<Long, OverlayPopupController.Callbacks>>()
        var showingId: Long? = null
        val controller = object : OverlayPopupController(app, overlayPermissionCheck = { true }) {
            override fun isShowing(): Boolean = showingId != null
            override suspend fun showForScreenshotAndAwaitAttach(
                entity: ScreenshotEntity,
                options: OverlayPopupDisplayOptions,
                callbacks: Callbacks
            ): OverlayAttachResult {
                showingId = entity.mediaStoreId
                capturedCallbacks.add(entity.mediaStoreId to callbacks)
                callbacks.onTimerStarted(entity.mediaStoreId)
                return OverlayAttachResult.Attached
            }
        }
        val workingNotifications = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { true },
            notifyPoster = { _, _ -> }
        )
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = controller,
            notificationManager = workingNotifications,
            diagnostics = diagnostics,
            scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
            clockMillis = { nowMillis }
        )

        val first = (lifecycleEngine.onNewScreenshotDetected(candidate(901L, 0L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        val second = (lifecycleEngine.onNewScreenshotDetected(candidate(902L, 100L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity

        coordinator.enqueueFreshScreenshots(listOf(first, second), mapOf(901L to "c901", 902L to "c902"))
        // Duplicate enqueue for already queued/presenting item must not duplicate queue entries
        coordinator.enqueueFreshScreenshots(listOf(first), mapOf(901L to "c901-dup"))
        advanceUntilIdle()

        assertEquals(listOf(901L), capturedCallbacks.map { it.first })
        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.POPUP_TIMER_STARTED && it.correlationId == "c901" })
        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.DUPLICATE_IGNORED && it.correlationId == "c901-dup" })

        // Duplicate dismissal callback for 901 must be ignored; second item 902 advances once
        val cb901 = capturedCallbacks.first().second
        showingId = null
        cb901.onKeep(901L)
        cb901.onKeep(901L)
        advanceUntilIdle()

        assertEquals(listOf(901L, 902L), capturedCallbacks.map { it.first })
        assertEquals(LifecycleState.KEPT, db.screenshotDao().getById(901L)?.lifecycleState)
        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.ACTIVE_POPUP_RESOLVED && it.correlationId == "c901" })
        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.POPUP_QUEUE_ADVANCED && it.correlationId == "c902" })
    }

    @Test
    fun `overlay detach without decision preserves PENDING_DECISION and requeues`() = runTest {
        val capturedCallbacks = mutableListOf<OverlayPopupController.Callbacks>()
        var showing = false
        val controller = object : OverlayPopupController(app, overlayPermissionCheck = { true }) {
            override fun isShowing(): Boolean = showing
            override suspend fun showForScreenshotAndAwaitAttach(
                entity: ScreenshotEntity,
                options: OverlayPopupDisplayOptions,
                callbacks: Callbacks
            ): OverlayAttachResult {
                showing = true
                capturedCallbacks.add(callbacks)
                return OverlayAttachResult.Attached
            }
        }
        val workingNotifications = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { true },
            notifyPoster = { _, _ -> }
        )
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = controller,
            notificationManager = workingNotifications,
            diagnostics = diagnostics,
            scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
            clockMillis = { nowMillis }
        )

        val entity = (lifecycleEngine.onNewScreenshotDetected(candidate(910L, 0L), queueForDecisionPopup = true) as DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(entity), mapOf(910L to "c910"))
        advanceUntilIdle()
        assertEquals(1, capturedCallbacks.size)

        // Simulate external WindowManager removal without user decision
        showing = false
        capturedCallbacks.first().onHostRemovedWithoutDecision(910L)
        advanceUntilIdle()

        assertEquals(LifecycleState.PENDING_DECISION, db.screenshotDao().getById(910L)?.lifecycleState)
        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.POPUP_HOST_REMOVED && it.correlationId == "c910" })
        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.POPUP_REQUEUED && it.correlationId == "c910" })
        // Re-presented cleanly after requeue
        assertEquals(2, capturedCallbacks.size)
    }

    @Test
    fun `recoverQueueOnStartup recovers persisted PRESENTING item and concurrent presentNextIfIdle claims once`() = runTest {
        val presentedIds = mutableListOf<Long>()
        val controller = object : OverlayPopupController(app, overlayPermissionCheck = { true }) {
            override fun isShowing(): Boolean = presentedIds.isNotEmpty()
            override suspend fun showForScreenshotAndAwaitAttach(
                entity: ScreenshotEntity,
                options: OverlayPopupDisplayOptions,
                callbacks: Callbacks
            ): OverlayAttachResult {
                presentedIds.add(entity.mediaStoreId)
                return OverlayAttachResult.Attached
            }
        }
        val workingNotifications = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { true },
            notifyPoster = { _, _ -> }
        )
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = controller,
            notificationManager = workingNotifications,
            diagnostics = diagnostics,
            scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
            clockMillis = { nowMillis }
        )

        lifecycleEngine.onNewScreenshotDetected(candidate(920L, 0L), queueForDecisionPopup = true)
        db.screenshotDao().updateDecisionQueueState(920L, DecisionQueueState.QUEUED, nowMillis)
        db.screenshotDao().markDecisionPresenting(920L, nowMillis)

        coordinator.recoverQueueOnStartup()
        assertEquals(DecisionQueueState.QUEUED, db.screenshotDao().getById(920L)?.decisionQueueState)
        assertTrue(diagnostics.snapshot().any { it.type == DetectionEventType.POPUP_QUEUE_RECOVERED })

        coordinator.presentNextIfIdle()
        coordinator.presentNextIfIdle()
        assertEquals(listOf(920L), presentedIds)
    }

    @Test
    fun `overlay dynamically picks up updated built-in or custom preset from preferences`() = runTest {
        val observedOptions = mutableListOf<OverlayPopupDisplayOptions>()
        var showing = false
        val controller = object : OverlayPopupController(app, overlayPermissionCheck = { true }) {
            override fun isShowing(): Boolean = showing
            override suspend fun showForScreenshotAndAwaitAttach(
                entity: ScreenshotEntity,
                options: OverlayPopupDisplayOptions,
                callbacks: Callbacks
            ): OverlayAttachResult {
                showing = true
                observedOptions.add(options)
                return OverlayAttachResult.Attached
            }
        }
        val workingNotifications = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { true },
            notifyPoster = { _, _ -> }
        )
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = controller,
            notificationManager = workingNotifications,
            diagnostics = diagnostics,
            scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
            clockMillis = { nowMillis }
        )

        val saved = preferencesRepository.saveCustomTimerPreset(
            name = "Focus 5h",
            timer1Millis = 1L * com.ishaan.shotbin.data.preferences.TimerPresets.ONE_HOUR_MILLIS,
            timer2Millis = 5L * com.ishaan.shotbin.data.preferences.TimerPresets.ONE_HOUR_MILLIS,
            timer3Millis = 2L * com.ishaan.shotbin.data.preferences.TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
            selectAsDefault = true
        ) as com.ishaan.shotbin.data.preferences.CustomTimerSaveOutcome.Saved

        val entity = (lifecycleEngine.onNewScreenshotDetected(candidate(930L, 0L), queueForDecisionPopup = true) as com.ishaan.shotbin.domain.DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(entity), mapOf(930L to "c930"))
        advanceUntilIdle()

        assertEquals(1, observedOptions.size)
        assertEquals(saved.preset.timer2Millis, observedOptions.single().defaultTimerMillis)
        assertEquals(saved.preset.durations, observedOptions.single().timerChoicesMillis)
        assertEquals("Focus 5h", observedOptions.single().selectedPresetName)
    }

    @Test
    fun `observePending emits new captures live and orders newest screenshots first`() = runTest {
        val dao = db.screenshotDao()
        val older = candidate(940L, offsetMs = -10_000L)
        val newer = candidate(941L, offsetMs = 10_000L)
        lifecycleEngine.onNewScreenshotDetected(older, queueForDecisionPopup = false)
        lifecycleEngine.onNewScreenshotDetected(newer, queueForDecisionPopup = false)

        val emitted = dao.observePending().first()
        assertEquals(listOf(941L, 940L), emitted.map { it.mediaStoreId })
    }

    @Test
    fun `observeActiveSourceCounts includes Kept and Trash while observePending shows only Inbox items`() = runTest {
        val dao = db.screenshotDao()
        lifecycleEngine.onNewScreenshotDetected(candidate(950L, 0L), queueForDecisionPopup = false)
        lifecycleEngine.onNewScreenshotDetected(candidate(951L, 100L), queueForDecisionPopup = false)
        lifecycleEngine.onNewScreenshotDetected(candidate(952L, 200L), queueForDecisionPopup = false)
        lifecycleEngine.markKept(951L)
        lifecycleEngine.moveToInAppTrash(952L)

        val inbox = dao.observePending().first()
        val totalTracked = dao.observeActiveSourceCounts().first().sumOf { it.itemCount }
        assertEquals(listOf(950L), inbox.map { it.mediaStoreId })
        assertEquals(3, totalTracked)
    }

    @Test
    fun `one-off custom timer in overlay applies only to screenshot and preserves global preset`() = runTest {
        val capturedCallbacks = mutableListOf<OverlayPopupController.Callbacks>()
        val controller = object : OverlayPopupController(app, overlayPermissionCheck = { true }) {
            override fun isShowing(): Boolean = false
            override suspend fun showForScreenshotAndAwaitAttach(
                entity: ScreenshotEntity,
                options: OverlayPopupDisplayOptions,
                callbacks: Callbacks
            ): OverlayAttachResult {
                capturedCallbacks.add(callbacks)
                return OverlayAttachResult.Attached
            }
        }
        val workingNotifications = ShotBinNotificationManager(
            context = app,
            permissionCheck = { true },
            notificationsEnabledCheck = { true },
            channelEnabledCheck = { true },
            notifyPoster = { _, _ -> }
        )
        val coordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = controller,
            notificationManager = workingNotifications,
            diagnostics = diagnostics,
            scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
            clockMillis = { nowMillis }
        )

        val beforePrefs = preferencesRepository.preferencesFlow.first()
        val entity = (lifecycleEngine.onNewScreenshotDetected(candidate(960L, 0L), queueForDecisionPopup = true) as com.ishaan.shotbin.domain.DetectionResult.NewlyTracked).entity
        coordinator.enqueueFreshScreenshots(listOf(entity), mapOf(960L to "c960"))
        advanceUntilIdle()

        // Apply one-off custom 45m duration
        val customDuration = 45L * com.ishaan.shotbin.data.preferences.TimerPresets.MIN_DURATION_MILLIS
        capturedCallbacks.single().onSelectTimer(960L, customDuration, isCustomSelection = true)
        advanceUntilIdle()

        val updatedEntity = db.screenshotDao().getById(960L)!!
        assertEquals(LifecycleState.TIMED, updatedEntity.lifecycleState)
        assertEquals(customDuration, updatedEntity.timerDurationMillis)
        assertTrue(updatedEntity.isCustomTimerOverride)

        val afterPrefs = preferencesRepository.preferencesFlow.first()
        assertEquals(beforePrefs.defaultTimerMillis, afterPrefs.defaultTimerMillis)
        assertEquals(beforePrefs.selectedTimerPresetId, afterPrefs.selectedTimerPresetId)
    }
}
