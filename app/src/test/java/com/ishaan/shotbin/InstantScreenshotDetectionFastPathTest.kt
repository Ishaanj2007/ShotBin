package com.ishaan.shotbin

import android.app.Application
import android.net.Uri
import android.provider.MediaStore
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.FolderScanBatchResult
import com.ishaan.shotbin.data.FolderSourceRepository
import com.ishaan.shotbin.data.local.DecisionQueueState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.local.ShotBinDatabase
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.ExpiryScheduler
import com.ishaan.shotbin.domain.FolderMatcher
import com.ishaan.shotbin.domain.NotificationCleaner
import com.ishaan.shotbin.domain.RoomDeletionEventLogger
import com.ishaan.shotbin.domain.RoomScreenshotStore
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.domain.ShotBinClock
import com.ishaan.shotbin.platform.CaptureEventContext
import com.ishaan.shotbin.platform.DecisionQueueCoordinator
import com.ishaan.shotbin.platform.DetectionDiagnostics
import com.ishaan.shotbin.platform.DetectionEventType
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.platform.MediaScanSummary
import com.ishaan.shotbin.platform.MediaStoreScanner
import com.ishaan.shotbin.platform.OverlayAttachResult
import com.ishaan.shotbin.platform.OverlayPopupController
import com.ishaan.shotbin.platform.OverlayPopupDisplayOptions
import com.ishaan.shotbin.platform.SafFolderScanner
import com.ishaan.shotbin.platform.ScreenshotContentObserver
import com.ishaan.shotbin.platform.ScreenshotDetectionCoordinator
import com.ishaan.shotbin.platform.ShotBinNotificationManager
import com.ishaan.shotbin.platform.SingleMediaItemResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Deterministic verification suite for ShotBin's two-path instant screenshot detection architecture:
 * - Path A: Live item-specific fast path (0ms debounce, zero full-scan / SAF / lock blocking)
 *   & incremental watermark-scoped collection fallback.
 * - Path B: Separated full reconciliation (baseline, SAF, external deletions, timers, retention).
 * - Queue delivery, FIFO ordering, single-overlay guarantee, attachment confirmation, fallbacks,
 *   process-death recovery, and end-to-end monotonic latency instrumentation.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InstantScreenshotDetectionFastPathTest {

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val mutex = Mutex()
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock {
                val updated = transform(state.value)
                state.value = updated
                updated
            }
    }

    private lateinit var app: Application
    private lateinit var db: ShotBinDatabase
    private lateinit var preferencesRepository: PreferencesRepository
    private val wallNowMillis = AtomicLong(1_790_000_000_000L)
    private val monoNowMillis = AtomicLong(10_000L)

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
        preferencesRepository = PreferencesRepository(InMemoryPreferencesDataStore())
        wallNowMillis.set(1_790_000_000_000L)
        monoNowMillis.set(10_000L)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun makeScreenshot(
        id: Long,
        relativePath: String = "Pictures/Screenshots/",
        displayName: String = "Screenshot_$id.png",
        sizeBytes: Long = 220_000L,
        dateAddedMillis: Long = wallNowMillis.get()
    ) = DetectedScreenshot(
        mediaStoreId = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = displayName,
        relativePath = relativePath,
        sizeBytes = sizeBytes,
        dateAddedMillis = dateAddedMillis
    )

    private class FakeMediaStoreScanner(
        context: Application,
        private val diagnostics: DetectionDiagnostics,
        private val clockMillis: () -> Long
    ) : MediaStoreScanner(context, diagnostics, clockMillis) {
        var accessLevel: MediaAccessLevel = MediaAccessLevel.FULL
        val singleItemQueries = CopyOnWriteArrayList<Long>()
        val recentScanCalls = AtomicInteger(0)
        val fullScanCalls = AtomicInteger(0)

        var singleItemHandler: (Long, Set<String>, String?) -> SingleMediaItemResult = { _, _, _ ->
            SingleMediaItemResult.NotFoundYet
        }
        var recentScanHandler: (Set<String>, Long, Long, String?) -> MediaScanSummary = { _, _, _, _ ->
            MediaScanSummary(emptyList(), emptySet(), false)
        }
        var fullScanHandler: (Set<String>, String?) -> MediaScanSummary = { _, _ ->
            MediaScanSummary(emptyList(), emptySet(), false)
        }

        override fun checkMediaAccessLevel(): MediaAccessLevel = accessLevel

        override fun scanSingleMediaItem(
            mediaStoreId: Long,
            customFolders: Set<String>,
            correlationId: String?
        ): SingleMediaItemResult {
            singleItemQueries.add(mediaStoreId)
            diagnostics.record(
                type = DetectionEventType.ITEM_QUERY_STARTED,
                detail = "Fake item query started (id=$mediaStoreId)",
                correlationId = correlationId
            )
            val result = singleItemHandler(mediaStoreId, customFolders, correlationId)
            diagnostics.record(
                type = DetectionEventType.ITEM_QUERY_COMPLETED,
                detail = "Fake item query completed (id=$mediaStoreId, status=${result.javaClass.simpleName})",
                isError = result is SingleMediaItemResult.QueryFailed,
                correlationId = correlationId
            )
            return result
        }

        override fun scanRecentScreenshots(
            customFolders: Set<String>,
            sinceMillis: Long,
            sinceMediaStoreId: Long,
            correlationId: String?
        ): MediaScanSummary {
            recentScanCalls.incrementAndGet()
            return recentScanHandler(customFolders, sinceMillis, sinceMediaStoreId, correlationId)
        }

        override fun scanScreenshots(
            customFolders: Set<String>,
            onlyAddedSinceMillis: Long?,
            correlationId: String?
        ): MediaScanSummary {
            fullScanCalls.incrementAndGet()
            return fullScanHandler(customFolders, correlationId)
        }
    }

    private class FakeFolderSourceRepository(
        db: ShotBinDatabase,
        safScanner: SafFolderScanner,
        mediaScanner: MediaStoreScanner,
        lifecycleEngine: ScreenshotLifecycleEngine
    ) : FolderSourceRepository(
        folderSourceDao = db.folderSourceDao(),
        screenshotDao = db.screenshotDao(),
        safFolderScanner = safScanner,
        mediaStoreScanner = mediaScanner,
        lifecycleEngine = lifecycleEngine
    ) {
        val safScanCalls = AtomicInteger(0)
        var safScanGate: CompletableDeferred<Unit>? = null
        var safScanStarted: CompletableDeferred<Unit>? = null

        override suspend fun scanAllSources(): FolderScanBatchResult {
            safScanCalls.incrementAndGet()
            safScanStarted?.complete(Unit)
            safScanGate?.await()
            return FolderScanBatchResult(emptySet(), 0)
        }
    }

    private class FakeOverlayController(
        context: Application,
        var overlayPermissionGranted: Boolean = true,
        var attachResultProvider: (ScreenshotEntity) -> OverlayAttachResult = { OverlayAttachResult.Attached }
    ) : OverlayPopupController(context, overlayPermissionCheck = { overlayPermissionGranted }) {
        val attachedIds = CopyOnWriteArrayList<Long>()
        val activeCallbacks = LinkedHashMap<Long, Callbacks>()
        var currentlyShowingId: Long? = null
        var attachStartedGate: CompletableDeferred<Unit>? = null
        var attachCompleteGate: CompletableDeferred<Unit>? = null

        override fun canDrawOverlays(): Boolean = overlayPermissionGranted

        override fun isShowing(): Boolean = currentlyShowingId != null

        override fun dismissIfShowing(mediaStoreId: Long?) {
            if (mediaStoreId == null || currentlyShowingId == mediaStoreId) {
                currentlyShowingId = null
            }
        }

        override suspend fun showForScreenshotAndAwaitAttach(
            entity: ScreenshotEntity,
            options: OverlayPopupDisplayOptions,
            callbacks: Callbacks
        ): OverlayAttachResult {
            if (!overlayPermissionGranted) return OverlayAttachResult.PermissionDenied
            attachStartedGate?.complete(Unit)
            attachCompleteGate?.await()
            val result = attachResultProvider(entity)
            if (result is OverlayAttachResult.Attached) {
                currentlyShowingId = entity.mediaStoreId
                attachedIds.add(entity.mediaStoreId)
                activeCallbacks[entity.mediaStoreId] = callbacks
            }
            return result
        }

        fun simulateKeepCurrent() {
            val id = currentlyShowingId ?: return
            currentlyShowingId = null
            activeCallbacks.remove(id)?.onKeep(id)
        }
    }

    private inner class TestHarness(
        dispatcher: CoroutineDispatcher,
        overlayPermissionGranted: Boolean = true,
        notificationsEnabled: Boolean = true
    ) {
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val diagnostics = DetectionDiagnostics(
            clockMillis = { wallNowMillis.get() },
            monotonicClockMillis = { monoNowMillis.get() }
        )
        val lifecycleEngine = ScreenshotLifecycleEngine(
            store = RoomScreenshotStore(db.screenshotDao()),
            scheduler = noOpScheduler,
            notificationCleaner = noOpNotificationCleaner,
            clock = object : ShotBinClock {
                override fun nowMillis(): Long = wallNowMillis.get()
            },
            eventLogger = RoomDeletionEventLogger(db.deletionEventDao())
        )
        val scanner = FakeMediaStoreScanner(app, diagnostics) { wallNowMillis.get() }
        val folderRepo = FakeFolderSourceRepository(
            db = db,
            safScanner = SafFolderScanner(app),
            mediaScanner = scanner,
            lifecycleEngine = lifecycleEngine
        )
        val overlay = FakeOverlayController(app, overlayPermissionGranted = overlayPermissionGranted)
        val postedNotificationIds = CopyOnWriteArrayList<Int>()
        val notifications = ShotBinNotificationManager(
            context = app,
            permissionCheck = { notificationsEnabled },
            notificationsEnabledCheck = { notificationsEnabled },
            channelEnabledCheck = { notificationsEnabled },
            notifyPoster = { id, _ -> postedNotificationIds.add(id) }
        )
        val queueCoordinator = DecisionQueueCoordinator(
            screenshotDao = db.screenshotDao(),
            lifecycleEngine = lifecycleEngine,
            preferencesRepository = preferencesRepository,
            overlayController = overlay,
            notificationManager = notifications,
            diagnostics = diagnostics,
            scope = scope,
            clockMillis = { wallNowMillis.get() }
        )
        val detectionCoordinator = ScreenshotDetectionCoordinator(
            mediaScanner = scanner,
            folderSourceRepository = folderRepo,
            preferencesRepository = preferencesRepository,
            lifecycleEngine = lifecycleEngine,
            decisionQueueCoordinator = queueCoordinator,
            notificationManager = notifications,
            diagnostics = diagnostics,
            clockMillis = { wallNowMillis.get() },
            ioDispatcher = dispatcher
        )
        val observer = ScreenshotContentObserver(
            context = app,
            scope = scope,
            diagnostics = diagnostics,
            clockMillis = { wallNowMillis.get() },
            mediaAccessCheck = { scanner.checkMediaAccessLevel() != MediaAccessLevel.DENIED },
            onItemMediaChanged = { ctx -> detectionCoordinator.handleLiveItemEvent(ctx) },
            onCollectionMediaChanged = { ctx -> detectionCoordinator.handleCollectionFallbackEvent(ctx) }
        )

        suspend fun establishBaseline(highestId: Long = 100L) {
            preferencesRepository.recordSuccessfulScanWatermark(
                scanTimeMillis = wallNowMillis.get() - 5_000L,
                highestObservedMediaId = highestId
            )
        }

        fun close() {
            scope.cancel()
        }
    }

    // =========================================================================
    // FAST-PATH TESTS (Scenarios 1–8)
    // =========================================================================

    @Test
    fun `1 and 2 - item-specific event starts item query immediately with zero 350ms debounce and attaches overlay at t=0`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)
        val shot = makeScreenshot(201L)
        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 201L) SingleMediaItemResult.Resolved(shot) else SingleMediaItemResult.NotFoundYet
        }

        val tStart = currentTime
        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/201"))
        runCurrent()

        // Zero virtual delay elapsed — no 350ms debounce!
        assertEquals(0L, currentTime - tStart)
        assertEquals(listOf(201L), h.scanner.singleItemQueries)
        assertEquals(listOf(201L), h.overlay.attachedIds)
        // Path A NEVER triggers full MediaStore scan or SAF scan!
        assertEquals(0, h.scanner.fullScanCalls.get())
        assertEquals(0, h.folderRepo.safScanCalls.get())
        h.close()
    }

    @Test
    fun `3 and 4 - slow or blocked full reconciliation never blocks live screenshot fast path`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        // Hold Path B inside SAF scan while fullReconcileMutex is locked
        val fullStarted = CompletableDeferred<Unit>()
        val fullRelease = CompletableDeferred<Unit>()
        h.folderRepo.safScanStarted = fullStarted
        h.folderRepo.safScanGate = fullRelease

        val fullJob = launch(dispatcher) {
            h.detectionCoordinator.reconcileFull(ReconciliationTrigger.APP_FOREGROUND)
        }
        runCurrent()
        assertTrue(fullStarted.isCompleted)
        assertTrue(h.detectionCoordinator.isFullReconciliationRunning())

        // Take a live screenshot while full reconciliation is actively blocked!
        val liveShot = makeScreenshot(301L)
        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 301L) SingleMediaItemResult.Resolved(liveShot) else SingleMediaItemResult.NotFoundYet
        }

        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/301"))
        runCurrent()

        // Live popup attached IMMEDIATELY while full reconciliation is STILL blocked!
        assertTrue(fullJob.isActive)
        assertEquals(listOf(301L), h.overlay.attachedIds)
        assertTrue(
            h.diagnostics.snapshot().any {
                it.type == DetectionEventType.CANDIDATE_VALIDATED &&
                    it.detail.contains("concurrentFullReconcile=true") &&
                    it.detail.contains("lockWaitMs=0")
            }
        )

        // Release Path B -> finishes cleanly with zero duplicate popup
        fullRelease.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(301L), h.overlay.attachedIds)
        h.close()
    }

    @Test
    fun `5 and 6 - slow SAF scan or startup reconciliation holding full lock never blocks or discards live capture`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        val safStarted = CompletableDeferred<Unit>()
        val safGate = CompletableDeferred<Unit>()
        h.folderRepo.safScanStarted = safStarted
        h.folderRepo.safScanGate = safGate

        val startupJob = launch(dispatcher) {
            h.detectionCoordinator.reconcileFull(ReconciliationTrigger.STARTUP)
        }
        runCurrent()
        assertTrue(safStarted.isCompleted)

        val liveShot = makeScreenshot(305L)
        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 305L) SingleMediaItemResult.Resolved(liveShot) else SingleMediaItemResult.NotFoundYet
        }

        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/305"))
        runCurrent()

        // Popup delivered while startup/SAF scan is still blocked!
        assertTrue(startupJob.isActive)
        assertEquals(listOf(305L), h.overlay.attachedIds)
        assertNotNull(db.screenshotDao().getById(305L))

        safGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(305L), h.overlay.attachedIds)
        h.close()
    }

    @Test
    fun `7 - multiple simultaneous item-specific events preserve all IDs and resolved item displays without waiting for pending item`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        val id601Ready = AtomicBoolean(false)
        val shot601 = makeScreenshot(601L, dateAddedMillis = wallNowMillis.get())
        val shot602 = makeScreenshot(602L, dateAddedMillis = wallNowMillis.get() + 50L)

        h.scanner.singleItemHandler = { id, _, _ ->
            when (id) {
                601L -> if (id601Ready.get()) SingleMediaItemResult.Resolved(shot601) else SingleMediaItemResult.Pending(601L)
                602L -> SingleMediaItemResult.Resolved(shot602)
                else -> SingleMediaItemResult.NotFoundYet
            }
        }

        // Fire both 601 (still IS_PENDING) and 602 (ready) simultaneously
        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/601"))
        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/602"))
        runCurrent()

        // 602 displays IMMEDIATELY without waiting for 601's pending retry!
        assertEquals(listOf(602L), h.overlay.attachedIds)

        // Now 601 finishes writing -> retry picks it up and queues it behind active 602
        id601Ready.set(true)
        advanceTimeBy(200L)
        runCurrent()

        assertNotNull(db.screenshotDao().getById(601L))
        assertEquals(DecisionQueueState.QUEUED, db.screenshotDao().getById(601L)?.decisionQueueState)

        // Dismiss/Keep 602 -> 601 advances cleanly to overlay!
        h.overlay.simulateKeepCurrent()
        advanceUntilIdle()
        assertEquals(listOf(602L, 601L), h.overlay.attachedIds)
        h.close()
    }

    @Test
    fun `8 - duplicate events for same screenshot ID are idempotent with single DB row and single popup`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)
        val shot = makeScreenshot(401L)
        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 401L) SingleMediaItemResult.Resolved(shot) else SingleMediaItemResult.NotFoundYet
        }

        repeat(5) {
            h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/401"))
        }
        advanceUntilIdle()

        assertEquals(listOf(401L), h.overlay.attachedIds)
        assertEquals(1, h.scanner.singleItemQueries.count { it == 401L })
        assertNotNull(db.screenshotDao().getById(401L))
        h.close()
    }

    // =========================================================================
    // MEDIASTORE RELIABILITY TESTS (Scenarios 9–17)
    // =========================================================================

    @Test
    fun `9 - item URI initially NotFoundYet retries with bounded backoff until visible then stops`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        val attempts = AtomicInteger(0)
        val shot = makeScreenshot(501L)
        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 501L && attempts.incrementAndGet() >= 3) {
                SingleMediaItemResult.Resolved(shot)
            } else {
                SingleMediaItemResult.NotFoundYet
            }
        }

        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/501"))
        runCurrent()
        assertEquals(1, attempts.get())
        assertTrue(h.overlay.attachedIds.isEmpty())

        // Step 1 (+150ms) -> attempt 2 still NotFoundYet
        advanceTimeBy(150L)
        runCurrent()
        assertEquals(2, attempts.get())

        // Step 2 (+300ms) -> attempt 3 Resolved!
        advanceTimeBy(300L)
        runCurrent()
        assertEquals(3, attempts.get())
        assertEquals(listOf(501L), h.overlay.attachedIds)

        // Stops retrying completely after resolution
        advanceTimeBy(20_000L)
        assertEquals(3, attempts.get())
        h.close()
    }

    @Test
    fun `10 - IS_PENDING flips to ready and second observer notification wakes retry immediately`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        val isPending = AtomicBoolean(true)
        val shot = makeScreenshot(502L)
        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 502L) {
                if (isPending.get()) SingleMediaItemResult.Pending(502L)
                else SingleMediaItemResult.Resolved(shot)
            } else {
                SingleMediaItemResult.NotFoundYet
            }
        }

        // First notification while IS_PENDING=1 -> schedules 150ms backoff
        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/502"))
        runCurrent()
        assertTrue(h.overlay.attachedIds.isEmpty())

        // 20ms later Android finishes writing (IS_PENDING=0) and fires second onChange(uri)
        advanceTimeBy(20L)
        isPending.set(false)
        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/502"))
        runCurrent()

        // Woken IMMEDIATELY at t=20ms without waiting for the remaining 130ms backoff!
        assertEquals(20L, currentTime)
        assertEquals(listOf(502L), h.overlay.attachedIds)
        assertEquals(2, h.scanner.singleItemQueries.size)

        // Zero further queries
        advanceTimeBy(20_000L)
        assertEquals(2, h.scanner.singleItemQueries.size)
        h.close()
    }

    @Test
    fun `11 - zero-byte fresh record retries until file size written then delivers popup`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        val flushed = AtomicBoolean(false)
        val shot = makeScreenshot(503L, sizeBytes = 410_000L)
        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 503L) {
                // MediaStoreScanner returns Pending for 0-byte rows within 90s window
                if (flushed.get()) SingleMediaItemResult.Resolved(shot)
                else SingleMediaItemResult.Pending(503L)
            } else {
                SingleMediaItemResult.NotFoundYet
            }
        }

        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/503"))
        runCurrent()
        assertTrue(h.overlay.attachedIds.isEmpty())

        flushed.set(true)
        advanceTimeBy(160L)
        runCurrent()

        assertEquals(listOf(503L), h.overlay.attachedIds)
        h.close()
    }

    @Test
    fun `12 - resolved item is not re-queried on retries of other pending items`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        val shotReady = makeScreenshot(510L)
        h.scanner.singleItemHandler = { id, _, _ ->
            when (id) {
                510L -> SingleMediaItemResult.Resolved(shotReady)
                511L -> SingleMediaItemResult.Pending(511L)
                else -> SingleMediaItemResult.NotFoundYet
            }
        }

        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/510"))
        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/511"))
        advanceTimeBy(20_000L)

        // 510 was queried ONCE and never re-queried while 511 went through bounded retries
        assertEquals(1, h.scanner.singleItemQueries.count { it == 510L })
        assertTrue(h.scanner.singleItemQueries.count { it == 511L } >= 2)
        h.close()
    }

    @Test
    fun `13 - non-matching photo is silently ignored with zero popup and zero retries`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        h.scanner.singleItemHandler = { _, _, _ -> SingleMediaItemResult.NotMatching }

        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/520"))
        advanceTimeBy(20_000L)

        assertEquals(1, h.scanner.singleItemQueries.size)
        assertTrue(h.overlay.attachedIds.isEmpty())
        assertEquals(null, db.screenshotDao().getById(520L))
        h.close()
    }

    @Test
    fun `14 and 24 - provider QueryFailed is not treated as empty success, never updates watermark, and recovers on retry`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)
        val initialWatermark = preferencesRepository.preferencesFlow.first().detectionWatermark

        val attempts = AtomicInteger(0)
        val shot = makeScreenshot(530L)
        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 530L && attempts.incrementAndGet() == 1) {
                SingleMediaItemResult.QueryFailed("RemoteException")
            } else {
                SingleMediaItemResult.Resolved(shot)
            }
        }

        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/530"))
        runCurrent()

        // After attempt 1 (QueryFailed): watermark unchanged!
        val afterFailure = preferencesRepository.preferencesFlow.first().detectionWatermark
        assertEquals(initialWatermark.highestKnownMediaStoreId, afterFailure.highestKnownMediaStoreId)
        assertEquals(initialWatermark.lastSuccessfulScanMillis, afterFailure.lastSuccessfulScanMillis)

        // Bounded retry recovers cleanly
        advanceTimeBy(200L)
        runCurrent()
        assertEquals(2, attempts.get())
        assertEquals(listOf(530L), h.overlay.attachedIds)
        assertEquals(530L, preferencesRepository.preferencesFlow.first().detectionWatermark.highestKnownMediaStoreId)
        h.close()
    }

    @Test
    fun `15 and 16 - collection-level event uses incremental scanRecentScreenshots without full scan or row cap on rapid burst`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        // 15 screenshots captured in a rapid burst (proving no 5/10 row cap!)
        val burstShots = (1..15).map { idx ->
            makeScreenshot(id = 700L + idx, dateAddedMillis = wallNowMillis.get() + idx * 10L)
        }
        h.scanner.recentScanHandler = { _, _, _, _ ->
            MediaScanSummary(
                matchingScreenshots = burstShots,
                allExistingScreenshotIds = burstShots.map { it.mediaStoreId }.toSet(),
                hasPendingRecords = false,
                highestObservedImageId = 715L
            )
        }

        // Fire collection-level URI (no item ID)
        h.observer.onMediaStoreChanged(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        advanceTimeBy(150L)
        runCurrent()

        // Used incremental scanRecentScreenshots ONLY (never full scan or SAF scan!)
        assertEquals(1, h.scanner.recentScanCalls.get())
        assertEquals(0, h.scanner.fullScanCalls.get())
        assertEquals(0, h.folderRepo.safScanCalls.get())

        // All 15 screenshots tracked in Room, first one attached, remaining 14 QUEUED FIFO!
        for (shot in burstShots) {
            assertNotNull(db.screenshotDao().getById(shot.mediaStoreId))
        }
        assertEquals(listOf(701L), h.overlay.attachedIds)
        assertEquals(15, db.screenshotDao().countPendingDecisionQueue())
        h.close()
    }

    @Test
    fun `17 - custom folder path screenshot is matched and delivered on fast path`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)
        preferencesRepository.addCustomFolder("Pictures/GameCaptures")

        val customShot = makeScreenshot(
            id = 540L,
            relativePath = "Pictures/GameCaptures/",
            displayName = "BossKill.png"
        )
        h.scanner.singleItemHandler = { id, customFolders, _ ->
            if (id == 540L && FolderMatcher.isScreenshot(customShot.relativePath, customShot.displayName, customFolders)) {
                SingleMediaItemResult.Resolved(customShot)
            } else {
                SingleMediaItemResult.NotMatching
            }
        }

        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/540"))
        runCurrent()

        assertEquals(listOf(540L), h.overlay.attachedIds)
        assertEquals(0, h.scanner.fullScanCalls.get())
        h.close()
    }

    // =========================================================================
    // BASELINE & RECOVERY TESTS (Scenarios 18–24)
    // =========================================================================

    @Test
    fun `18 - initial baseline scan tracks historical screenshots silently with zero popup storm`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        preferencesRepository.resetDetectionWatermarkForTesting()

        val oldShots = (1..5).map { idx ->
            makeScreenshot(id = idx.toLong(), dateAddedMillis = wallNowMillis.get() - 3_600_000L * idx)
        }
        h.scanner.fullScanHandler = { _, _ ->
            MediaScanSummary(
                matchingScreenshots = oldShots,
                allExistingScreenshotIds = oldShots.map { it.mediaStoreId }.toSet(),
                hasPendingRecords = false,
                highestObservedImageId = 5L
            )
        }

        h.detectionCoordinator.reconcileFull(ReconciliationTrigger.STARTUP)
        advanceUntilIdle()

        assertTrue(h.overlay.attachedIds.isEmpty())
        assertTrue(preferencesRepository.preferencesFlow.first().detectionWatermark.baselineCompleted)
        assertEquals(5L, preferencesRepository.preferencesFlow.first().detectionWatermark.highestKnownMediaStoreId)
        for (s in oldShots) {
            assertNotNull(db.screenshotDao().getById(s.mediaStoreId))
        }
        h.close()
    }

    @Test
    fun `19 - screenshot captured during initial startup baseline is retained and delivered immediately after baseline completes`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        preferencesRepository.resetDetectionWatermarkForTesting()

        val historical = makeScreenshot(id = 10L, dateAddedMillis = wallNowMillis.get() - 86_400_000L)
        val liveDuringStartup = makeScreenshot(id = 999L, dateAddedMillis = wallNowMillis.get())

        val baselineStarted = CompletableDeferred<Unit>()
        val baselineRelease = CompletableDeferred<Unit>()
        h.folderRepo.safScanStarted = baselineStarted
        h.folderRepo.safScanGate = baselineRelease
        h.scanner.fullScanHandler = { _, _ ->
            // Even if full scan happens to see both historical and live capture
            MediaScanSummary(
                matchingScreenshots = listOf(historical, liveDuringStartup),
                allExistingScreenshotIds = setOf(10L, 999L),
                hasPendingRecords = false,
                highestObservedImageId = 999L
            )
        }
        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 999L) SingleMediaItemResult.Resolved(liveDuringStartup) else SingleMediaItemResult.NotFoundYet
        }

        // Start initial startup baseline (blocked inside SAF scan)
        val startupJob = launch(dispatcher) {
            h.detectionCoordinator.reconcileFull(ReconciliationTrigger.STARTUP)
        }
        runCurrent()
        assertTrue(baselineStarted.isCompleted)

        // User takes a real screenshot BEFORE baseline completes!
        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/999"))
        runCurrent()

        // Live capture is retained (not prematurely popped before baseline, and baseline NOT prematurely flipped!)
        assertFalse(preferencesRepository.preferencesFlow.first().detectionWatermark.baselineCompleted)
        assertTrue(h.overlay.attachedIds.isEmpty())
        assertTrue(h.diagnostics.snapshot().any { it.type == DetectionEventType.DEFERRED_PRE_BASELINE_CAPTURE })

        // Now startup baseline finishes -> historical #10 stays silent, while live #999 pops immediately!
        baselineRelease.complete(Unit)
        startupJob.join()
        advanceUntilIdle()

        assertTrue(preferencesRepository.preferencesFlow.first().detectionWatermark.baselineCompleted)
        assertNotNull(db.screenshotDao().getById(10L))
        assertEquals(listOf(999L), h.overlay.attachedIds)
        h.close()
    }

    @Test
    fun `20 and 21 - manual scan stays silent while foreground or WorkManager recovers recent post-baseline capture`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        val missedManual = makeScreenshot(id = 150L, dateAddedMillis = wallNowMillis.get() - 1_000L)
        h.scanner.fullScanHandler = { _, _ ->
            MediaScanSummary(listOf(missedManual), setOf(150L), false, highestObservedImageId = 150L)
        }
        h.detectionCoordinator.reconcileFull(ReconciliationTrigger.MANUAL_SCAN)
        advanceUntilIdle()
        assertNotNull(db.screenshotDao().getById(150L))
        assertTrue("Manual scan must not trigger popup storm", h.overlay.attachedIds.isEmpty())

        // Recent post-baseline capture missed while backgrounded -> recovered by WorkManager!
        val recentMissed = makeScreenshot(id = 160L, dateAddedMillis = wallNowMillis.get() - 10_000L)
        val ancientOld = makeScreenshot(id = 50L, dateAddedMillis = wallNowMillis.get() - 86_400_000L)
        h.scanner.fullScanHandler = { _, _ ->
            MediaScanSummary(listOf(ancientOld, recentMissed), setOf(50L, 150L, 160L), false, highestObservedImageId = 160L)
        }
        h.detectionCoordinator.reconcileFull(ReconciliationTrigger.WORK_MANAGER)
        advanceUntilIdle()

        assertEquals(listOf(160L), h.overlay.attachedIds)
        assertNotNull(db.screenshotDao().getById(50L))
        h.close()
    }

    @Test
    fun `22 and 23 - watermark never advances past unresolved IS_PENDING record even when higher ID resolves first`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        val id200Ready = AtomicBoolean(false)
        val shot200 = makeScreenshot(200L)
        val shot201 = makeScreenshot(201L)

        h.scanner.singleItemHandler = { id, _, _ ->
            when (id) {
                200L -> if (id200Ready.get()) SingleMediaItemResult.Resolved(shot200) else SingleMediaItemResult.Pending(200L)
                201L -> SingleMediaItemResult.Resolved(shot201)
                else -> SingleMediaItemResult.NotFoundYet
            }
        }

        // 200 arrives as IS_PENDING first, then 201 resolves immediately
        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/200"))
        runCurrent()
        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/201"))
        runCurrent()

        // 201 displays immediately, but watermark MUST NOT jump to 201 while 200 is still IS_PENDING!
        assertEquals(listOf(201L), h.overlay.attachedIds)
        assertEquals(100L, preferencesRepository.preferencesFlow.first().detectionWatermark.highestKnownMediaStoreId)

        // Once 200 resolves, watermark advances cleanly!
        id200Ready.set(true)
        advanceTimeBy(200L)
        runCurrent()
        assertTrue(preferencesRepository.preferencesFlow.first().detectionWatermark.highestKnownMediaStoreId >= 200L)
        h.close()
    }

    // =========================================================================
    // QUEUE, OVERLAY, FALLBACK, RECOVERY & LATENCY DIAGNOSTICS (Scenarios 25–31)
    // =========================================================================

    @Test
    fun `25, 26, 27 and 28 - live enqueue never blocks behind slow attach, preserves FIFO, shows one popup at a time`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        // Hold attachment of first popup on a gate to prove second live capture still writes QUEUED immediately!
        val attachStarted = CompletableDeferred<Unit>()
        val attachRelease = CompletableDeferred<Unit>()
        h.overlay.attachStartedGate = attachStarted
        h.overlay.attachCompleteGate = attachRelease

        val shot801 = makeScreenshot(801L, dateAddedMillis = wallNowMillis.get())
        val shot802 = makeScreenshot(802L, dateAddedMillis = wallNowMillis.get() + 50L)
        h.scanner.singleItemHandler = { id, _, _ ->
            when (id) {
                801L -> SingleMediaItemResult.Resolved(shot801)
                802L -> SingleMediaItemResult.Resolved(shot802)
                else -> SingleMediaItemResult.NotFoundYet
            }
        }

        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/801"))
        runCurrent()
        assertTrue(attachStarted.isCompleted)

        // While 801 is mid-WindowManager-attach, 802 arrives and MUST persist QUEUED in Room without blocking!
        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/802"))
        runCurrent()
        assertEquals(DecisionQueueState.QUEUED, db.screenshotDao().getById(802L)?.decisionQueueState)

        // Complete 801 attachment -> only 801 is showing, 802 stays safely QUEUED
        h.overlay.attachStartedGate = null
        h.overlay.attachCompleteGate = null
        attachRelease.complete(Unit)
        runCurrent()

        assertEquals(listOf(801L), h.overlay.attachedIds)
        assertEquals(DecisionQueueState.QUEUED, db.screenshotDao().getById(802L)?.decisionQueueState)

        // Decide 801 -> 802 presents in strict FIFO order
        h.overlay.simulateKeepCurrent()
        advanceUntilIdle()
        assertEquals(listOf(801L, 802L), h.overlay.attachedIds)
        h.close()
    }

    @Test
    fun `29 and 30 - failed attach never logs POPUP_DISPLAYED and falls back to notification or in-app recovery`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h1 = TestHarness(dispatcher, overlayPermissionGranted = true, notificationsEnabled = true)
        h1.establishBaseline(100L)
        h1.overlay.attachResultProvider = { OverlayAttachResult.Failed("BadTokenException") }
        val shot901 = makeScreenshot(901L)
        h1.scanner.singleItemHandler = { id, _, _ ->
            if (id == 901L) SingleMediaItemResult.Resolved(shot901) else SingleMediaItemResult.NotFoundYet
        }

        h1.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/901"))
        advanceUntilIdle()

        val types1 = h1.diagnostics.snapshot().map { it.type }
        assertTrue(DetectionEventType.POPUP_ATTACHMENT_FAILED in types1)
        assertFalse(DetectionEventType.POPUP_DISPLAYED in types1)
        assertTrue(DetectionEventType.NOTIFICATION_FALLBACK_POSTED in types1)
        assertEquals(1, h1.postedNotificationIds.size)
        h1.close()

        // Also verify in-app recovery when both overlay and notifications are unavailable
        val h2 = TestHarness(dispatcher, overlayPermissionGranted = false, notificationsEnabled = false)
        val shot902 = makeScreenshot(902L)
        h2.scanner.singleItemHandler = { id, _, _ ->
            if (id == 902L) SingleMediaItemResult.Resolved(shot902) else SingleMediaItemResult.NotFoundYet
        }
        h2.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/902"))
        advanceUntilIdle()

        assertTrue(h2.diagnostics.snapshot().any { it.type == DetectionEventType.DECISION_LEFT_PENDING_IN_APP })
        assertEquals(1, h2.queueCoordinator.inAppRecoveryCount.value)
        assertEquals(LifecycleState.PENDING_DECISION, db.screenshotDao().getById(902L)?.lifecycleState)
        h2.close()
    }

    @Test
    fun `31 - process-death recovery and end-to-end monotonic latency diagnostics with privacy guarantees`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        // Seed stale PRESENTING row (simulating process death) + already-KEPT row
        val staleShot = makeScreenshot(950L)
        val keptShot = makeScreenshot(951L)
        h.lifecycleEngine.onNewScreenshotDetected(staleShot, queueForDecisionPopup = true)
        db.screenshotDao().markDecisionPresenting(950L, wallNowMillis.get() - 5_000L)
        h.lifecycleEngine.onNewScreenshotDetected(keptShot, queueForDecisionPopup = true)
        h.lifecycleEngine.markKept(951L)

        h.queueCoordinator.recoverQueueOnStartup()
        assertEquals(DecisionQueueState.QUEUED, db.screenshotDao().getById(950L)?.decisionQueueState)
        assertEquals(DecisionQueueState.COMPLETED, db.screenshotDao().getById(951L)?.decisionQueueState)

        // Clear stale item so live capture trace is clean
        db.screenshotDao().markDecisionCompleted(950L)
        h.diagnostics.clear()

        // Now run a full live capture with advancing monotonic timestamps across stages
        val secretShot = makeScreenshot(
            id = 960L,
            relativePath = "Pictures/PrivateBankScreenshots/",
            displayName = "MySecretBalance_2026.png"
        )
        h.scanner.singleItemHandler = { id, _, _ ->
            monoNowMillis.addAndGet(4L)
            if (id == 960L) SingleMediaItemResult.Resolved(secretShot) else SingleMediaItemResult.NotFoundYet
        }
        h.overlay.attachResultProvider = {
            monoNowMillis.addAndGet(6L)
            OverlayAttachResult.Attached
        }

        h.observer.onMediaStoreChanged(Uri.parse("content://media/external/images/media/960"))
        advanceUntilIdle()

        val allEvents = h.diagnostics.snapshot()
        val corrId = allEvents.first { it.type == DetectionEventType.OBSERVER_EVENT_RECEIVED }.correlationId
        assertNotNull(corrId)

        val trace = h.diagnostics.eventsForCorrelation(corrId!!)
        val traceTypes = trace.map { it.type }
        val requiredStages = listOf(
            DetectionEventType.OBSERVER_EVENT_RECEIVED,
            DetectionEventType.ITEM_QUERY_STARTED,
            DetectionEventType.ITEM_QUERY_COMPLETED,
            DetectionEventType.CANDIDATE_VALIDATED,
            DetectionEventType.NEW_RECORD_INSERTED,
            DetectionEventType.POPUP_QUEUED,
            DetectionEventType.POPUP_ATTACHMENT_REQUESTED,
            DetectionEventType.POPUP_ATTACHMENT_SUCCEEDED,
            DetectionEventType.POPUP_DISPLAYED
        )
        for (stage in requiredStages) {
            assertTrue("Missing latency trace stage $stage in $traceTypes", stage in traceTypes)
        }

        // Verify monotonic non-decreasing elapsed timestamps and measured total latency
        val elapsedList = trace.mapNotNull { it.elapsedSinceCorrelationStartMillis }
        assertEquals(trace.size, elapsedList.size)
        assertTrue("Monotonic total latency should be >= 10ms, was ${h.diagnostics.totalLatencyMillis(corrId)}", (h.diagnostics.totalLatencyMillis(corrId) ?: 0L) >= 10L)
        for (i in 1 until elapsedList.size) {
            assertTrue("Elapsed time must be monotonic", elapsedList[i] >= elapsedList[i - 1])
        }

        // Privacy guarantee: NEVER log private filename, folder name, or full content URI
        for (ev in allEvents) {
            assertFalse("Leaked filename in diagnostic: ${ev.detail}", ev.detail.contains("MySecretBalance"))
            assertFalse("Leaked folder name in diagnostic: ${ev.detail}", ev.detail.contains("PrivateBankScreenshots"))
            assertFalse("Leaked content URI in diagnostic: ${ev.detail}", ev.detail.contains("content://"))
        }
        h.close()
    }

    @Test
    fun `32 - WorkManager trigger recovery ingests screenshot captured while process was dead`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(100L)

        val missedShot = makeScreenshot(
            id = 995L,
            relativePath = "Pictures/Screenshots/",
            displayName = "Screenshot_20261210_215000.png",
            dateAddedMillis = wallNowMillis.get() - 1_500L
        )
        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 995L) SingleMediaItemResult.Resolved(missedShot) else SingleMediaItemResult.NotFoundYet
        }
        h.scanner.fullScanHandler = { _, _ ->
            MediaScanSummary(
                matchingScreenshots = listOf(missedShot),
                allExistingScreenshotIds = setOf(995L),
                hasPendingRecords = false,
                highestObservedImageId = 995L
            )
        }
        h.overlay.attachResultProvider = { OverlayAttachResult.Attached }

        val outcome = h.detectionCoordinator.reconcileFull(
            trigger = ReconciliationTrigger.WORK_MANAGER,
            captureContext = CaptureEventContext(
                correlationId = "wm-trig-995",
                firstEventTimeMillis = wallNowMillis.get(),
                latestEventTimeMillis = wallNowMillis.get(),
                targetMediaStoreIds = setOf(995L),
                hasCollectionEvent = false
            )
        )
        advanceUntilIdle()

        assertEquals(1, outcome.newMatchesCount)
        assertNotNull(db.screenshotDao().getById(995L))
        assertTrue(h.overlay.attachedIds.contains(995L))
        h.close()
    }

    @Test
    fun `reconcileFull fast-commits targeted screenshot before full scan and never double-enqueues`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        h.establishBaseline(990L)
        val shot = makeScreenshot(
            id = 996L,
            relativePath = "Pictures/Screenshots/",
            displayName = "Screenshot_20261212_222022.png",
            dateAddedMillis = wallNowMillis.get() - 500L
        )
        var committedBeforeFullScan = false
        var attachedBeforeFullScan = false

        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 996L) SingleMediaItemResult.Resolved(shot) else SingleMediaItemResult.NotFoundYet
        }
        h.scanner.fullScanHandler = { _, _ ->
            // Fast-commit must have already persisted and queued 996L before full maintenance scan runs
            committedBeforeFullScan = kotlinx.coroutines.runBlocking { db.screenshotDao().getById(996L) != null }
            attachedBeforeFullScan = h.overlay.attachedIds.contains(996L)
            MediaScanSummary(
                matchingScreenshots = listOf(shot),
                allExistingScreenshotIds = setOf(996L),
                hasPendingRecords = false,
                highestObservedImageId = 996L
            )
        }
        h.overlay.attachResultProvider = { OverlayAttachResult.Attached }

        val outcome = h.detectionCoordinator.reconcileFull(
            trigger = ReconciliationTrigger.WORK_MANAGER,
            captureContext = CaptureEventContext(
                correlationId = "wm-trig-996",
                firstEventTimeMillis = wallNowMillis.get(),
                latestEventTimeMillis = wallNowMillis.get(),
                targetMediaStoreIds = setOf(996L),
                hasCollectionEvent = false
            )
        )
        advanceUntilIdle()

        assertTrue(committedBeforeFullScan)
        assertTrue(attachedBeforeFullScan)
        assertEquals(1, outcome.newMatchesCount)
        assertEquals(listOf(996L), h.overlay.attachedIds)
        h.close()
    }

    @Test
    fun `reconcileFull does not fast-commit targeted items before initial baseline completes`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val h = TestHarness(dispatcher)
        val historical = makeScreenshot(
            id = 997L,
            relativePath = "Pictures/Screenshots/",
            displayName = "Screenshot_20261201_100000.png",
            dateAddedMillis = wallNowMillis.get() - 86_400_000L
        )
        var attachedDuringScan = false

        h.scanner.singleItemHandler = { id, _, _ ->
            if (id == 997L) SingleMediaItemResult.Resolved(historical) else SingleMediaItemResult.NotFoundYet
        }
        h.scanner.fullScanHandler = { _, _ ->
            attachedDuringScan = h.overlay.attachedIds.isNotEmpty()
            MediaScanSummary(
                matchingScreenshots = listOf(historical),
                allExistingScreenshotIds = setOf(997L),
                hasPendingRecords = false,
                highestObservedImageId = 997L
            )
        }
        h.overlay.attachResultProvider = { OverlayAttachResult.Attached }

        h.detectionCoordinator.reconcileFull(
            trigger = ReconciliationTrigger.STARTUP,
            captureContext = CaptureEventContext(
                correlationId = "startup-997",
                firstEventTimeMillis = wallNowMillis.get(),
                latestEventTimeMillis = wallNowMillis.get(),
                targetMediaStoreIds = setOf(997L),
                hasCollectionEvent = false
            )
        )
        advanceUntilIdle()

        assertFalse(attachedDuringScan)
        assertTrue(h.overlay.attachedIds.isEmpty())
        assertEquals(LifecycleState.KEPT, db.screenshotDao().getById(997L)?.lifecycleState)
        h.close()
    }
}
