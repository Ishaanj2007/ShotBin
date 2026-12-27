package com.ishaan.shotbin

import android.app.Application
import com.ishaan.shotbin.data.FolderSourceRepository
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.local.ShotBinDatabase
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.data.updates.AppLinks
import com.ishaan.shotbin.data.updates.HttpGitHubReleaseService
import com.ishaan.shotbin.data.updates.UpdatePreferences
import com.ishaan.shotbin.data.updates.UpdateRepository
import com.ishaan.shotbin.domain.FolderMatcher
import com.ishaan.shotbin.domain.RoomDeletionEventLogger
import com.ishaan.shotbin.domain.RoomScreenshotStore
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.domain.updates.CheckForUpdateUseCase
import com.ishaan.shotbin.platform.CaptureEventContext
import com.ishaan.shotbin.platform.DecisionQueueCoordinator
import com.ishaan.shotbin.platform.DetectionDiagnostics
import com.ishaan.shotbin.platform.DetectionEventType
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.platform.MediaDeletionCoordinator
import com.ishaan.shotbin.platform.MediaStoreReconciler
import com.ishaan.shotbin.platform.MediaStoreScanner
import com.ishaan.shotbin.platform.ObserverScanOutcome
import com.ishaan.shotbin.platform.OverlayPopupController
import com.ishaan.shotbin.platform.PopupDeliveryCoordinator
import com.ishaan.shotbin.platform.SafFolderScanner
import com.ishaan.shotbin.platform.ScreenshotContentObserver
import com.ishaan.shotbin.platform.ScreenshotDetectionCoordinator
import com.ishaan.shotbin.platform.ShotBinNotificationManager
import com.ishaan.shotbin.platform.WorkManagerExpiryScheduler
import com.ishaan.shotbin.platform.updates.ApkInstaller
import com.ishaan.shotbin.platform.updates.UpdateDownloadManager
import com.ishaan.shotbin.platform.updates.UpdateNotificationManager
import com.ishaan.shotbin.platform.updates.UpdateWorkScheduler
import com.ishaan.shotbin.ui.theme.OverlayThemeProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class ReconciliationTrigger {
    STARTUP,
    OBSERVER_EVENT,
    OBSERVER_RETRY,
    APP_FOREGROUND,
    MANUAL_SCAN,
    WORK_MANAGER
}

data class CustomPathScanResult(
    val matchingImagesCount: Int,
    val newlyInsertedCount: Int,
    val mediaAccessAvailable: Boolean,
    val queryFailed: Boolean
)

class ShotBinContainer(private val app: Application) {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val detectionDiagnostics: DetectionDiagnostics = DetectionDiagnostics()
    val database: ShotBinDatabase = ShotBinDatabase.getInstance(app)
    val preferencesRepository: PreferencesRepository = PreferencesRepository(app)
    val notificationManager: ShotBinNotificationManager = ShotBinNotificationManager(app)
    val workScheduler: WorkManagerExpiryScheduler = WorkManagerExpiryScheduler(app, detectionDiagnostics)
    val mediaScanner: MediaStoreScanner = MediaStoreScanner(app, detectionDiagnostics)
    val safFolderScanner: SafFolderScanner = SafFolderScanner(app)
    @Volatile
    var deletionCoordinator: MediaDeletionCoordinator = MediaDeletionCoordinator(app)
    val overlayController: OverlayPopupController = OverlayPopupController(app)
    val popupDeliveryCoordinator: PopupDeliveryCoordinator = PopupDeliveryCoordinator(detectionDiagnostics)
    val overlayThemeProvider: OverlayThemeProvider = OverlayThemeProvider(
        context = app,
        preferencesRepository = preferencesRepository,
        scope = appScope,
        onConfigChanged = { config ->
            popupDeliveryCoordinator.updateThemeConfig(config)
            overlayController.updateThemeConfig(config)
        }
    )
    val mediaStoreReconciler: MediaStoreReconciler = MediaStoreReconciler(
        context = app,
        mediaScanner = mediaScanner,
        checkpointDao = database.volumeCheckpointDao(),
        diagnostics = detectionDiagnostics
    )

    // GitHub release update system (strictly separated from screenshot lifecycle)
    val updatePreferences: UpdatePreferences = UpdatePreferences(app)
    val updateRepository: UpdateRepository = UpdateRepository(
        service = HttpGitHubReleaseService(),
        preferences = updatePreferences,
        linksConfig = AppLinks.defaultConfig
    )
    val checkForUpdateUseCase: CheckForUpdateUseCase = CheckForUpdateUseCase(
        repository = updateRepository,
        installedVersionProvider = { BuildConfig.VERSION_NAME }
    )
    val updateNotificationManager: UpdateNotificationManager = UpdateNotificationManager(app)
    val updateWorkScheduler: UpdateWorkScheduler = UpdateWorkScheduler(app)
    val updateDownloadManager: UpdateDownloadManager = UpdateDownloadManager(app)
    val apkInstaller: ApkInstaller = ApkInstaller(app)

    val lifecycleEngine: ScreenshotLifecycleEngine = ScreenshotLifecycleEngine(
        store = RoomScreenshotStore(database.screenshotDao()),
        scheduler = workScheduler,
        notificationCleaner = notificationManager,
        eventLogger = RoomDeletionEventLogger(database.deletionEventDao())
    )

    val decisionQueueCoordinator: DecisionQueueCoordinator = DecisionQueueCoordinator(
        screenshotDao = database.screenshotDao(),
        lifecycleEngine = lifecycleEngine,
        preferencesRepository = preferencesRepository,
        overlayController = overlayController,
        notificationManager = notificationManager,
        diagnostics = detectionDiagnostics,
        scope = appScope,
        popupDeliveryCoordinator = popupDeliveryCoordinator,
        overlayThemeConfigProvider = { overlayThemeProvider.current() }
    )

    val folderSourceRepository: FolderSourceRepository = FolderSourceRepository(
        folderSourceDao = database.folderSourceDao(),
        screenshotDao = database.screenshotDao(),
        safFolderScanner = safFolderScanner,
        mediaStoreScanner = mediaScanner,
        lifecycleEngine = lifecycleEngine
    )

    val detectionCoordinator: ScreenshotDetectionCoordinator = ScreenshotDetectionCoordinator(
        mediaScanner = mediaScanner,
        folderSourceRepository = folderSourceRepository,
        preferencesRepository = preferencesRepository,
        lifecycleEngine = lifecycleEngine,
        decisionQueueCoordinator = decisionQueueCoordinator,
        notificationManager = notificationManager,
        diagnostics = detectionDiagnostics,
        mediaStoreReconciler = mediaStoreReconciler
    )

    private val observer = ScreenshotContentObserver(
        context = app,
        scope = appScope,
        diagnostics = detectionDiagnostics,
        mediaAccessCheck = { mediaScanner.checkMediaAccessLevel() != MediaAccessLevel.DENIED },
        onItemMediaChanged = { context ->
            detectionCoordinator.handleLiveItemEvent(context)
        },
        onCollectionMediaChanged = { context ->
            detectionCoordinator.handleCollectionFallbackEvent(context)
        }
    )

    fun initializeProcessMonitoring() {
        notificationManager.ensureChannels()
        updateNotificationManager.ensureChannel()
        workScheduler.schedulePeriodicReconciliation()
        workScheduler.scheduleMediaStoreTrigger()
        updateWorkScheduler.schedulePeriodicUpdateCheck()
        appScope.launch {
            try {
                decisionQueueCoordinator.recoverQueueOnStartup()
                val baselineCompleted = preferencesRepository.preferencesFlow.first().detectionWatermark.baselineCompleted
                if (!baselineCompleted) {
                    reconcileAll(ReconciliationTrigger.STARTUP)
                }
                decisionQueueCoordinator.presentNextIfIdle()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Startup reconciliation is best-effort; subsequent observer/worker runs retry safely.
            }
        }
    }

    fun startForegroundObserver() {
        observer.start()
    }

    fun stopForegroundObserver() {
        observer.stop()
    }

    fun isObserverRegistered(): Boolean = observer.isRegistered()

    /**
     * Full reconciliation pipeline (Path B) delegated to [ScreenshotDetectionCoordinator].
     * Runs independently from the live item fast path so slow library/SAF scans never delay
     * live screenshot popup delivery.
     */
    suspend fun reconcileAll(
        trigger: ReconciliationTrigger,
        captureContext: CaptureEventContext? = null
    ): ObserverScanOutcome = detectionCoordinator.reconcileFull(
        trigger = trigger,
        captureContext = captureContext
    )

    /**
     * Runs a manual MediaStore reconciliation after a custom path filter is saved and reports
     * how many visible images match that path, without triggering historical popup storms.
     */
    suspend fun scanAndCountForCustomPath(customPath: String): CustomPathScanResult {
        val outcome = reconcileAll(ReconciliationTrigger.MANUAL_SCAN)
        val matchingCount = if (outcome.mediaAccessAvailable && !outcome.queryFailed) {
            val prefs = preferencesRepository.preferencesFlow.first()
            val scan = mediaScanner.scanScreenshots(customFolders = prefs.customFolders)
            scan.matchingScreenshots.count {
                FolderMatcher.matchesCustomPath(it.relativePath, customPath)
            }
        } else {
            0
        }
        detectionDiagnostics.record(
            type = DetectionEventType.CUSTOM_PATH_SCAN_COMPLETED,
            detail = "Custom path scan completed (matches=$matchingCount, newlyInserted=${outcome.newMatchesCount}, access=${outcome.mediaAccessAvailable}, failed=${outcome.queryFailed})"
        )
        return CustomPathScanResult(
            matchingImagesCount = matchingCount,
            newlyInsertedCount = outcome.newMatchesCount,
            mediaAccessAvailable = outcome.mediaAccessAvailable,
            queryFailed = outcome.queryFailed
        )
    }

    /**
     * Backwards-compatible overload for callers expecting Boolean (hasPendingRecords).
     */
    suspend fun reconcileAll(triggerPopupForNew: Boolean): Boolean {
        val trigger = if (triggerPopupForNew) {
            ReconciliationTrigger.OBSERVER_EVENT
        } else {
            ReconciliationTrigger.MANUAL_SCAN
        }
        return reconcileAll(trigger).hasPendingRecords
    }

    suspend fun presentPreviewPopup(previewEntity: ScreenshotEntity): Boolean =
        decisionQueueCoordinator.showPreviewPopup(previewEntity)
}

class ShotBinApplication : Application(), androidx.work.Configuration.Provider {
    lateinit var container: ShotBinContainer
        private set

    override val workManagerConfiguration: androidx.work.Configuration
        get() = androidx.work.Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        clearStickyApplicationNightModeOnce()
        container = ShotBinContainer(this)
        container.initializeProcessMonitoring()
    }

    /**
     * One-time reset of any persisted per-app UiModeManager override back to MODE_NIGHT_AUTO
     * so `isSystemInDarkTheme()` and ShotBin's System mode always follow Android's real theme
     * without recreating MainActivity on in-app Light/Dark/System toggles.
     */
    private fun clearStickyApplicationNightModeOnce() {
        val prefs = getSharedPreferences("shotbin_internal", MODE_PRIVATE)
        if (prefs.getBoolean("cleared_sticky_app_night_mode_v1", false)) return
        runCatching {
            val uiModeManager = getSystemService(android.app.UiModeManager::class.java)
            uiModeManager?.setApplicationNightMode(android.app.UiModeManager.MODE_NIGHT_AUTO)
        }
        prefs.edit().putBoolean("cleared_sticky_app_night_mode_v1", true).apply()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::container.isInitialized) {
            container.overlayThemeProvider.onSystemConfigurationChanged(newConfig)
        }
    }
}
