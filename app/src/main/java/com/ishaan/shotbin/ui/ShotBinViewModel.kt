package com.ishaan.shotbin.ui

import android.app.PendingIntent
import android.net.Uri
import androidx.core.net.toUri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ishaan.shotbin.BuildConfig
import com.ishaan.shotbin.ReconciliationTrigger
import com.ishaan.shotbin.ShotBinContainer
import com.ishaan.shotbin.data.local.DEFAULT_SCREENSHOT_SOURCE_ID
import com.ishaan.shotbin.data.local.DecisionQueueState
import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.CustomPathSaveOutcome
import com.ishaan.shotbin.data.preferences.DeletionMode
import com.ishaan.shotbin.data.preferences.ItemsDeletedCountingRule
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.data.updates.AppLinks
import com.ishaan.shotbin.data.updates.AppLinksConfig
import com.ishaan.shotbin.data.updates.UpdateCheckResult
import com.ishaan.shotbin.data.updates.UpdateDownloadState
import com.ishaan.shotbin.data.updates.UpdateInfo
import com.ishaan.shotbin.domain.AnalyticsCalculator
import com.ishaan.shotbin.domain.AnalyticsMetric
import com.ishaan.shotbin.domain.AnalyticsPeriod
import com.ishaan.shotbin.domain.AnalyticsSnapshot
import com.ishaan.shotbin.domain.DetectionResult
import com.ishaan.shotbin.domain.updates.UpdateCheckTrigger
import com.ishaan.shotbin.domain.updates.VersionComparator
import com.ishaan.shotbin.platform.DeletionAttemptResult
import com.ishaan.shotbin.platform.DetectionDiagnosticEvent
import com.ishaan.shotbin.platform.DetectionEventType
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.platform.updates.ApkDownloadOutcome
import com.ishaan.shotbin.platform.updates.ApkValidationResult
import kotlinx.coroutines.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class HomeTab(val label: String) {
    PENDING("Inbox"),
    DELETED("Trash"),
    KEPT("Saved")
}

enum class InboxFilter(val label: String) {
    NEEDS_REVIEW("Needs review"),
    SCHEDULED("Scheduled")
}

enum class TrashFilter(val label: String) {
    READY_FOR_REMOVAL("Ready for removal"),
    IN_ANDROID_TRASH("Android Trash")
}

data class PermissionHealth(
    val mediaAccessLevel: MediaAccessLevel = MediaAccessLevel.DENIED,
    val notificationsGranted: Boolean = false,
    val overlayGranted: Boolean = false
)

data class PendingDeletionApproval(
    val pendingIntent: PendingIntent,
    val mediaIds: List<Long>,
    val uris: List<Uri>,
    val mode: DeletionMode,
    val isUndoUntrash: Boolean = false,
    val restoreToPending: Boolean = false,
    val fromInboxManualDelete: Boolean = false
)

data class UndoTrashState(
    val mediaIds: List<Long>,
    val uris: List<Uri>,
    val message: String,
    val restoreToInbox: Boolean = false
)

@Immutable
data class SwipeConfirmationFeedback(
    val id: Long,
    val message: String
)

@Immutable
data class FolderSourceUiModel(
    val sourceId: String,
    val treeUri: String,
    val displayName: String,
    val relativePathHint: String,
    val hasAccess: Boolean,
    val trackedItemCount: Int
)

@Immutable
data class PendingFolderConfirmation(
    val sourceId: String,
    val displayName: String,
    val relativePathHint: String,
    val discoveredCount: Int,
    val hasAccess: Boolean
)

@Immutable
sealed interface UpdateRefreshStatus {
    data object Idle : UpdateRefreshStatus
    data object Refreshing : UpdateRefreshStatus
    data class Updated(val message: String) : UpdateRefreshStatus
    data class UpToDate(val message: String) : UpdateRefreshStatus
    data class Failed(val message: String) : UpdateRefreshStatus
}

/**
 * Pure guard for manual in-dialog update refreshes: blocks concurrent requests and
 * debounces rapid repeated taps within [minIntervalMillis].
 */
internal fun canStartUpdateRefresh(
    isRefreshing: Boolean,
    lastRefreshCompletedAtMillis: Long,
    nowMillis: Long,
    minIntervalMillis: Long = 2_000L
): Boolean {
    if (isRefreshing) return false
    if (lastRefreshCompletedAtMillis <= 0L) return true
    return (nowMillis - lastRefreshCompletedAtMillis) >= minIntervalMillis
}

@Immutable
data class UpdateUiState(
    val linksConfig: AppLinksConfig = AppLinks.defaultConfig,
    val checkResult: UpdateCheckResult = UpdateCheckResult.Idle,
    val availableUpdate: UpdateInfo? = null,
    val lastCheckedAtMillis: Long = 0L,
    val showUpdateDialog: Boolean = false,
    val downloadState: UpdateDownloadState = UpdateDownloadState.Idle,
    val directApkInstallSupported: Boolean = false,
    val refreshStatus: UpdateRefreshStatus = UpdateRefreshStatus.Idle
)

enum class CustomPathFeedbackKind {
    NONE,
    SUCCESS,
    INFO,
    WARNING,
    ERROR
}

@Immutable
data class CustomPathUiState(
    val isSaving: Boolean = false,
    val feedbackMessage: String? = null,
    val feedbackKind: CustomPathFeedbackKind = CustomPathFeedbackKind.NONE,
    val lastSavedEventId: Long = 0L
)

enum class DeletedActionType {
    RESTORE,
    MOVE_TO_ANDROID_TRASH,
    PERMANENT_DELETE
}

enum class DeletedActionStatus {
    SUCCEEDED,
    CANCELLED,
    FAILED
}

@Immutable
data class DeletedActionOutcome(
    val eventId: Long,
    val mediaIds: Set<Long>,
    val action: DeletedActionType,
    val status: DeletedActionStatus,
    val errorMessage: String? = null
)

data class ShotBinUiState(
    val pending: List<ScreenshotEntity> = emptyList(),
    val deleted: List<ScreenshotEntity> = emptyList(),
    val kept: List<ScreenshotEntity> = emptyList(),
    val activeTab: HomeTab = HomeTab.PENDING,
    val inboxFilter: InboxFilter = InboxFilter.NEEDS_REVIEW,
    val deletedFilter: TrashFilter = TrashFilter.READY_FOR_REMOVAL,
    val selectedIds: Set<Long> = emptySet(),
    val reviewedSwipeIds: Set<Long> = emptySet(),
    val isScanning: Boolean = false,
    val preferences: UserPreferences = UserPreferences(),
    val preferencesLoaded: Boolean = false,
    val permissionHealth: PermissionHealth = PermissionHealth(),
    val detailSheetItem: ScreenshotEntity? = null,
    val timerPickerTargetIds: List<Long> = emptyList(),
    val timerPickerInitialMillis: Long = TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
    val undoTrashState: UndoTrashState? = null,
    val folderSources: List<FolderSourceUiModel> = emptyList(),
    val defaultScreenshotCount: Int = 0,
    val activeFolderFilterSourceId: String? = null,
    val activeFolderFilterName: String? = null,
    val pendingFolderConfirmation: PendingFolderConfirmation? = null,
    val analyticsPeriod: AnalyticsPeriod = AnalyticsPeriod.ALL_TIME,
    val analyticsMetric: AnalyticsMetric = AnalyticsMetric.ITEMS_DELETED,
    val analyticsSnapshot: AnalyticsSnapshot = AnalyticsSnapshot(),
    val updateState: UpdateUiState = UpdateUiState(),
    val detectionDiagnostics: List<DetectionDiagnosticEvent> = emptyList(),
    val pendingDecisionQueueCount: Int = 0,
    val inAppRecoveryPendingCount: Int = 0,
    val customPathState: CustomPathUiState = CustomPathUiState(),
    val swipeConfirmation: SwipeConfirmationFeedback? = null,
    val deletedOperationInProgressIds: Set<Long> = emptySet(),
    val deletedActionOutcome: DeletedActionOutcome? = null,
    val deletedInlineError: String? = null,
    val deletedSwipeHandledIds: Set<Long> = emptySet(),
    val inboxDeleteResetEventId: Long = 0L
) {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
    val isDeletedOperationInProgress: Boolean get() = deletedOperationInProgressIds.isNotEmpty()

    val inboxAllItems: List<ScreenshotEntity>
        get() {
            val filterId = activeFolderFilterSourceId
            return if (filterId != null) {
                pending.filter { it.sourceId == filterId }
            } else {
                pending
            }
        }

    val inboxNeedsReviewItems: List<ScreenshotEntity>
        get() = inboxAllItems.filter { it.lifecycleState == LifecycleState.PENDING_DECISION }

    val inboxScheduledItems: List<ScreenshotEntity>
        get() = inboxAllItems.filter { it.lifecycleState == LifecycleState.TIMED }

    val trashReadyForRemovalItems: List<ScreenshotEntity>
        get() = deleted.filter { it.lifecycleState == LifecycleState.IN_APP_TRASH }

    val trashAndroidItems: List<ScreenshotEntity>
        get() = deleted.filter {
            it.lifecycleState == LifecycleState.DELETED &&
                it.deletionState == DeletionState.TRASHED_RECOVERABLE
        }

    val trashFilteredItems: List<ScreenshotEntity>
        get() = when (deletedFilter) {
            TrashFilter.READY_FOR_REMOVAL -> trashReadyForRemovalItems
            TrashFilter.IN_ANDROID_TRASH -> trashAndroidItems
        }

    fun itemsForTab(tab: HomeTab = activeTab): List<ScreenshotEntity> = when (tab) {
        HomeTab.PENDING -> when (inboxFilter) {
            InboxFilter.NEEDS_REVIEW -> inboxNeedsReviewItems
            InboxFilter.SCHEDULED -> inboxScheduledItems
        }
        HomeTab.DELETED -> trashFilteredItems
        HomeTab.KEPT -> kept
    }

    fun swipeItemsForTab(tab: HomeTab = activeTab): List<ScreenshotEntity> = when (tab) {
        HomeTab.PENDING -> itemsForTab(HomeTab.PENDING).filter { it.mediaStoreId !in reviewedSwipeIds }
        HomeTab.DELETED -> itemsForTab(HomeTab.DELETED).filter { it.mediaStoreId !in deletedSwipeHandledIds }
        HomeTab.KEPT -> kept
    }
}

sealed interface ShotBinEffect {
    data class LaunchDeletionConsent(val request: PendingDeletionApproval) : ShotBinEffect
    data class ShowMessage(val message: String, val showUndoTrash: Boolean = false) : ShotBinEffect
    data class OpenExternalUrl(val url: String) : ShotBinEffect
    data object ShareApp : ShotBinEffect
    data class LaunchApkInstaller(val apkFilePath: String) : ShotBinEffect
    data object OpenUnknownSourcesSettings : ShotBinEffect
}

class ShotBinViewModel(
    private val container: ShotBinContainer
) : ViewModel() {

    private val activeTab = MutableStateFlow(HomeTab.PENDING)
    private val inboxFilter = MutableStateFlow(InboxFilter.NEEDS_REVIEW)
    private val deletedFilter = MutableStateFlow(TrashFilter.READY_FOR_REMOVAL)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val reviewedSwipeIds = MutableStateFlow<Set<Long>>(emptySet())
    private val isScanning = MutableStateFlow(false)
    private val permissionHealth = MutableStateFlow(PermissionHealth())
    private val detailSheetItemId = MutableStateFlow<Long?>(null)
    private val timerPickerTargetIds = MutableStateFlow<List<Long>>(emptyList())
    private val timerPickerInitialMillis = MutableStateFlow(TimerPresets.TWENTY_FOUR_HOURS_MILLIS)
    private val undoTrashState = MutableStateFlow<UndoTrashState?>(null)
    private val swipeConfirmation = MutableStateFlow<SwipeConfirmationFeedback?>(null)

    // Session viewMode override guarantees immediate deterministic ViewMode.SWIPE on hero tap
    private val sessionViewModeOverride = MutableStateFlow<ViewMode?>(null)
    private val activeFolderFilterSourceId = MutableStateFlow<String?>(null)
    private val pendingFolderConfirmation = MutableStateFlow<PendingFolderConfirmation?>(null)
    private val analyticsPeriod = MutableStateFlow(AnalyticsPeriod.ALL_TIME)
    private val analyticsMetric = MutableStateFlow(AnalyticsMetric.ITEMS_DELETED)
    private val updateUiState = MutableStateFlow(
        UpdateUiState(
            linksConfig = container.updateRepository.config,
            checkResult = if (container.updateRepository.config.isRepositoryConfigured) {
                UpdateCheckResult.Idle
            } else {
                UpdateCheckResult.NotConfigured(AppLinks.UNPUBLISHED_UPDATES_MESSAGE)
            },
            directApkInstallSupported = container.apkInstaller.isDirectInstallDeclaredInManifest()
        )
    )
    private val customPathUiState = MutableStateFlow(CustomPathUiState())
    private var customPathSavedSeq = 0L
    private val deletedOperationInProgressIds = MutableStateFlow<Set<Long>>(emptySet())
    private val deletedActionOutcome = MutableStateFlow<DeletedActionOutcome?>(null)
    private val deletedInlineError = MutableStateFlow<String?>(null)
    private val deletedSwipeHandledIds = MutableStateFlow<Set<Long>>(emptySet())
    private val inboxDeleteResetEventId = MutableStateFlow(0L)
    private var deletedActionEventSeq = 0L

    private val _effects = MutableSharedFlow<ShotBinEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<ShotBinEffect> = _effects.asSharedFlow()

    private val _showCommunityPrompt = MutableStateFlow(false)
    val showCommunityPrompt: StateFlow<Boolean> = _showCommunityPrompt.asStateFlow()

    @Volatile
    private var activeConsentRequest: PendingDeletionApproval? = null
    private var activeUpdateCheckJob: Job? = null
    private var activeUpdateRefreshJob: Job? = null
    private var lastUpdateRefreshAtMillis: Long = 0L
    private var activeUpdateDownloadJob: Job? = null
    private var pendingUnknownSourcesResume: Boolean = false
    private var swipeFeedbackJob: Job? = null
    private var undoTrashExpiryJob: Job? = null
    private val stagingOperationInProgressIds = MutableStateFlow<Set<Long>>(emptySet())
    private val timerOperationInProgressIds = MutableStateFlow<Set<Long>>(emptySet())
    private var lastObservedMediaAccess: MediaAccessLevel? = null
    private var lastObservedPendingCount: Int = -1

    private val loadedPrefsState: StateFlow<Pair<UserPreferences, Boolean>> =
        container.preferencesRepository.preferencesFlow
            .map { it to true }
            .catch { emit(UserPreferences() to true) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = UserPreferences() to false
            )

    private val prefsFlow: StateFlow<UserPreferences> = loadedPrefsState
        .map { it.first }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = UserPreferences()
        )
    private val preferencesLoaded: Flow<Boolean> = loadedPrefsState.map { it.second }

    init {
        viewModelScope.launch {
            container.updateRepository.storedStateFlow.collect { stored ->
                val installed = BuildConfig.VERSION_NAME
                val validCached = stored.cachedUpdate?.takeIf {
                    VersionComparator.isNewer(it.tagName, installed)
                }
                val recoveredDownloadState = if (
                    validCached != null &&
                    updateUiState.value.downloadState is UpdateDownloadState.Idle &&
                    container.apkInstaller.isDirectInstallDeclaredInManifest()
                ) {
                    val existingApk = container.updateDownloadManager.findDownloadedApk(validCached.tagName)
                    if (existingApk != null) {
                        when (
                            container.apkInstaller.validateApk(
                                apkFile = existingApk,
                                expectedSha256Hex = validCached.apkAsset?.sha256Digest
                            )
                        ) {
                            is ApkValidationResult.Valid -> {
                                if (container.apkInstaller.canRequestPackageInstalls()) {
                                    UpdateDownloadState.ReadyToInstall(existingApk.absolutePath)
                                } else {
                                    UpdateDownloadState.RequiresInstallPermission(existingApk.absolutePath)
                                }
                            }
                            is ApkValidationResult.Invalid -> UpdateDownloadState.Idle
                        }
                    } else {
                        null
                    }
                } else {
                    null
                }
                updateUiState.update { current ->
                    current.copy(
                        availableUpdate = validCached,
                        lastCheckedAtMillis = stored.lastCheckEpochMillis,
                        downloadState = recoveredDownloadState ?: current.downloadState
                    )
                }
            }
        }
        refreshPermissionHealth()
    }

    private val listsFlow = combine(
        container.lifecycleEngine.pendingScreenshots,
        container.lifecycleEngine.deletedScreenshots,
        container.lifecycleEngine.keptScreenshots
    ) { pending, deleted, kept ->
        if (lastObservedPendingCount >= 0 && pending.size > lastObservedPendingCount) {
            val newestId = pending.firstOrNull()?.mediaStoreId
            container.detectionDiagnostics.record(
                type = DetectionEventType.INBOX_SYNC_UPDATED,
                detail = "Inbox Flow emitted pending=${pending.size} (newestId=$newestId)"
            )
        }
        lastObservedPendingCount = pending.size
        Triple(pending, deleted, kept)
    }

    private val interactionFlow = combine(
        combine(activeTab, inboxFilter, deletedFilter) { tab, iFilter, tFilter ->
            Triple(tab, iFilter, tFilter)
        },
        selectedIds,
        reviewedSwipeIds,
        isScanning,
        combine(detailSheetItemId, timerPickerTargetIds, sessionViewModeOverride) { d, t, vm ->
            Triple(d, t, vm)
        }
    ) { (tab, iFilter, tFilter), selected, reviewed, scanning, extra ->
        InteractionSnapshot(
            activeTab = tab,
            inboxFilter = iFilter,
            deletedFilter = tFilter,
            selectedIds = selected,
            reviewedSwipeIds = reviewed,
            isScanning = scanning,
            detailItemId = extra.first,
            timerTargetIds = extra.second,
            viewModeOverride = extra.third
        )
    }

    private val sourcesFlow = combine(
        container.folderSourceRepository.observeSources(),
        container.database.screenshotDao().observeActiveSourceCounts(),
        activeFolderFilterSourceId,
        pendingFolderConfirmation
    ) { sources, counts, filterId, pendingConfirm ->
        val countMap = counts.associate { it.sourceId to it.itemCount }
        val models = sources.map { entity ->
            FolderSourceUiModel(
                sourceId = entity.sourceId,
                treeUri = entity.treeUri,
                displayName = entity.displayName,
                relativePathHint = entity.relativePathHint,
                hasAccess = entity.hasAccess,
                trackedItemCount = countMap[entity.sourceId] ?: 0
            )
        }
        val filterName = filterId?.let { id ->
            models.firstOrNull { it.sourceId == id }?.displayName
        }
        SourcesSnapshot(
            folderSources = models,
            defaultScreenshotCount = countMap[DEFAULT_SCREENSHOT_SOURCE_ID] ?: 0,
            activeFolderFilterSourceId = filterId,
            activeFolderFilterName = filterName,
            pendingFolderConfirmation = pendingConfirm
        )
    }

    private val analyticsFlow = combine(
        container.database.deletionEventDao().observeAll(),
        analyticsPeriod,
        analyticsMetric,
        prefsFlow
    ) { events, period, metric, prefs ->
        val snapshot = AnalyticsCalculator.calculate(
            events = events,
            period = period,
            countingRule = prefs.itemsDeletedCountingRule
        )
        Triple(period, metric, snapshot)
    }

    private val diagnosticsFlow = combine(
        container.detectionDiagnostics.events,
        container.database.screenshotDao().observePendingDecisionQueueCount(),
        container.decisionQueueCoordinator.inAppRecoveryCount,
        customPathUiState,
        swipeConfirmation
    ) { events, queueCount, recoveryCount, customPath, feedback ->
        DiagnosticsSnapshot(
            events = events,
            queueCount = queueCount,
            inAppRecoveryCount = recoveryCount,
            customPathState = customPath,
            swipeConfirmation = feedback
        )
    }

    private val deletedDeckFlow = combine(
        deletedOperationInProgressIds,
        deletedActionOutcome,
        deletedInlineError,
        deletedSwipeHandledIds,
        inboxDeleteResetEventId
    ) { inProgress, outcome, inlineError, handledIds, resetEventId ->
        DeletedDeckSnapshot(
            inProgressIds = inProgress,
            actionOutcome = outcome,
            inlineError = inlineError,
            swipeHandledIds = handledIds,
            inboxDeleteResetEventId = resetEventId
        )
    }

    private val auxFlow = combine(
        permissionHealth,
        preferencesLoaded,
        combine(timerPickerInitialMillis, deletedDeckFlow) { initMs, deck -> initMs to deck },
        combine(undoTrashState, updateUiState) { undo, update -> undo to update },
        diagnosticsFlow
    ) { health, loaded, (initMs, deck), (undo, update), diag ->
        AuxSnapshot(
            permissionHealth = health,
            preferencesLoaded = loaded,
            timerPickerInitialMillis = initMs,
            undoTrashState = undo,
            updateState = update,
            detectionDiagnostics = diag.events,
            pendingDecisionQueueCount = diag.queueCount,
            inAppRecoveryPendingCount = diag.inAppRecoveryCount,
            customPathState = diag.customPathState,
            swipeConfirmation = diag.swipeConfirmation,
            deletedDeck = deck
        )
    }

    val uiState: StateFlow<ShotBinUiState> = combine(
        listsFlow,
        interactionFlow,
        prefsFlow,
        sourcesFlow,
        combine(analyticsFlow, auxFlow) { analytics, aux -> analytics to aux }
    ) { (pending, deleted, kept), interaction, prefs, sources, (analyticsTriple, aux) ->
        val effectivePrefs = interaction.viewModeOverride?.let { override ->
            prefs.copy(viewMode = override)
        } ?: prefs

        val allVisible = buildList {
            addAll(pending)
            addAll(deleted)
            addAll(kept)
        }
        val detailItem = interaction.detailItemId?.let { id ->
            allVisible.firstOrNull { it.mediaStoreId == id }
        }
        val filteredPending = (sources.activeFolderFilterSourceId?.let { fid ->
            pending.filter { it.sourceId == fid }
        } ?: pending).let { scoped ->
            when (interaction.inboxFilter) {
                InboxFilter.NEEDS_REVIEW -> scoped.filter { it.lifecycleState == LifecycleState.PENDING_DECISION }
                InboxFilter.SCHEDULED -> scoped
                    .filter { it.lifecycleState == LifecycleState.TIMED }
                    .sortedWith(
                        compareBy<ScreenshotEntity> { it.expiresAtMillis ?: Long.MAX_VALUE }
                            .thenByDescending { it.dateAddedMillis }
                            .thenByDescending { it.mediaStoreId }
                    )
            }
        }

        val filteredDeleted = when (interaction.deletedFilter) {
            TrashFilter.READY_FOR_REMOVAL -> deleted.filter {
                it.lifecycleState == LifecycleState.IN_APP_TRASH
            }
            TrashFilter.IN_ANDROID_TRASH -> deleted.filter {
                it.lifecycleState == LifecycleState.DELETED &&
                    it.deletionState == DeletionState.TRASHED_RECOVERABLE
            }
        }

        val activeTabIds = when (interaction.activeTab) {
            HomeTab.PENDING -> filteredPending
            HomeTab.DELETED -> filteredDeleted
            HomeTab.KEPT -> kept
        }.map { it.mediaStoreId }.toSet()

        val pendingIds = pending.map { it.mediaStoreId }.toSet()
        val deletedIds = deleted.map { it.mediaStoreId }.toSet()
        val validUndoTrashState = if (interaction.activeTab == HomeTab.DELETED) {
            aux.undoTrashState?.takeIf { undo ->
                undo.mediaIds.any { id ->
                    deleted.any { item ->
                        item.mediaStoreId == id &&
                            item.lifecycleState == LifecycleState.DELETED &&
                            item.deletionState == DeletionState.TRASHED_RECOVERABLE
                    }
                }
            }
        } else {
            null
        }

        val activeTrackedBySource = buildMap<String, Int> {
            for (item in pending) {
                put(item.sourceId, (get(item.sourceId) ?: 0) + 1)
            }
            for (item in kept) {
                put(item.sourceId, (get(item.sourceId) ?: 0) + 1)
            }
            for (item in deleted) {
                if (item.lifecycleState == LifecycleState.IN_APP_TRASH) {
                    put(item.sourceId, (get(item.sourceId) ?: 0) + 1)
                }
            }
        }
        val synchronizedFolderSources = sources.folderSources.map { model ->
            model.copy(trackedItemCount = activeTrackedBySource[model.sourceId] ?: 0)
        }
        val synchronizedDefaultCount = activeTrackedBySource[DEFAULT_SCREENSHOT_SOURCE_ID] ?: 0

        ShotBinUiState(
            pending = pending,
            deleted = deleted,
            kept = kept,
            activeTab = interaction.activeTab,
            inboxFilter = interaction.inboxFilter,
            deletedFilter = interaction.deletedFilter,
            selectedIds = interaction.selectedIds.intersect(activeTabIds),
            reviewedSwipeIds = interaction.reviewedSwipeIds.intersect(pendingIds),
            isScanning = interaction.isScanning,
            preferences = effectivePrefs,
            preferencesLoaded = aux.preferencesLoaded,
            permissionHealth = aux.permissionHealth,
            detailSheetItem = detailItem,
            timerPickerTargetIds = interaction.timerTargetIds,
            timerPickerInitialMillis = aux.timerPickerInitialMillis,
            undoTrashState = validUndoTrashState,
            folderSources = synchronizedFolderSources,
            defaultScreenshotCount = synchronizedDefaultCount,
            activeFolderFilterSourceId = sources.activeFolderFilterSourceId,
            activeFolderFilterName = sources.activeFolderFilterName,
            pendingFolderConfirmation = sources.pendingFolderConfirmation,
            analyticsPeriod = analyticsTriple.first,
            analyticsMetric = analyticsTriple.second,
            analyticsSnapshot = analyticsTriple.third,
            updateState = aux.updateState,
            detectionDiagnostics = aux.detectionDiagnostics,
            pendingDecisionQueueCount = aux.pendingDecisionQueueCount,
            inAppRecoveryPendingCount = aux.inAppRecoveryPendingCount,
            customPathState = aux.customPathState,
            swipeConfirmation = aux.swipeConfirmation,
            deletedOperationInProgressIds = aux.deletedDeck.inProgressIds,
            deletedActionOutcome = aux.deletedDeck.actionOutcome,
            deletedInlineError = aux.deletedDeck.inlineError,
            deletedSwipeHandledIds = aux.deletedDeck.swipeHandledIds.intersect(deletedIds),
            inboxDeleteResetEventId = aux.deletedDeck.inboxDeleteResetEventId
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ShotBinUiState()
    )

    private data class InteractionSnapshot(
        val activeTab: HomeTab,
        val inboxFilter: InboxFilter,
        val deletedFilter: TrashFilter,
        val selectedIds: Set<Long>,
        val reviewedSwipeIds: Set<Long>,
        val isScanning: Boolean,
        val detailItemId: Long?,
        val timerTargetIds: List<Long>,
        val viewModeOverride: ViewMode?
    )

    private data class SourcesSnapshot(
        val folderSources: List<FolderSourceUiModel>,
        val defaultScreenshotCount: Int,
        val activeFolderFilterSourceId: String?,
        val activeFolderFilterName: String?,
        val pendingFolderConfirmation: PendingFolderConfirmation?
    )

    private data class DiagnosticsSnapshot(
        val events: List<DetectionDiagnosticEvent>,
        val queueCount: Int,
        val inAppRecoveryCount: Int,
        val customPathState: CustomPathUiState,
        val swipeConfirmation: SwipeConfirmationFeedback?
    )

    private data class DeletedDeckSnapshot(
        val inProgressIds: Set<Long>,
        val actionOutcome: DeletedActionOutcome?,
        val inlineError: String?,
        val swipeHandledIds: Set<Long>,
        val inboxDeleteResetEventId: Long
    )

    private data class AuxSnapshot(
        val permissionHealth: PermissionHealth,
        val preferencesLoaded: Boolean,
        val timerPickerInitialMillis: Long,
        val undoTrashState: UndoTrashState?,
        val updateState: UpdateUiState,
        val detectionDiagnostics: List<DetectionDiagnosticEvent>,
        val pendingDecisionQueueCount: Int,
        val inAppRecoveryPendingCount: Int,
        val customPathState: CustomPathUiState,
        val swipeConfirmation: SwipeConfirmationFeedback?,
        val deletedDeck: DeletedDeckSnapshot
    )

    fun refreshPermissionHealth() {
        val currentMediaAccess = container.mediaScanner.checkMediaAccessLevel()
        val previousAccess = lastObservedMediaAccess
        if (previousAccess != null && previousAccess != currentMediaAccess) {
            container.detectionDiagnostics.record(
                type = DetectionEventType.PERMISSION_CHANGED,
                detail = "Media access changed: $previousAccess -> $currentMediaAccess"
            )
        }
        lastObservedMediaAccess = currentMediaAccess

        permissionHealth.value = PermissionHealth(
            mediaAccessLevel = currentMediaAccess,
            notificationsGranted = container.notificationManager.hasNotificationPermission(),
            overlayGranted = container.overlayController.canDrawOverlays()
        )
    }

    /**
     * Lightweight serialized reconciliation triggered when ShotBin returns to the foreground.
     * Picks up screenshots captured while backgrounded or when the process was not alive,
     * and drains any persisted decision queue without noisy snackbars.
     */
    fun onAppForeground() {
        refreshPermissionHealth()
        if (isScanning.value) return
        viewModelScope.launch(Dispatchers.IO) {
            isScanning.value = true
            try {
                container.reconcileAll(ReconciliationTrigger.APP_FOREGROUND)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Diagnostics already record structured MediaStore query failures.
            } finally {
                isScanning.value = false
            }
        }
    }

    /**
     * Primary hero CTA on Home Dashboard:
     * Always opens Pending in Polaroid Swipe Mode and clears any prior folder filter.
     */
    fun prepareCleanScreenshotsSession() {
        activeFolderFilterSourceId.value = null
        activeTab.value = HomeTab.PENDING
        inboxFilter.value = InboxFilter.NEEDS_REVIEW
        selectedIds.value = emptySet()
        reviewedSwipeIds.value = emptySet()
        sessionViewModeOverride.value = ViewMode.SWIPE
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setViewMode(ViewMode.SWIPE)
        }
    }

    /**
     * Persists a user-selected SAF folder, scans its images, and prompts the user to
     * either clean that folder now or return to Home.
     */
    fun onSafFolderSelected(treeUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            isScanning.value = true
            try {
                val result = container.folderSourceRepository.registerOrReconnectFolder(treeUri)
                pendingFolderConfirmation.value = PendingFolderConfirmation(
                    sourceId = result.source.sourceId,
                    displayName = result.source.displayName,
                    relativePathHint = result.source.relativePathHint,
                    discoveredCount = result.totalDiscoveredCount,
                    hasAccess = result.hasAccess
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _effects.emit(
                    ShotBinEffect.ShowMessage(
                        e.localizedMessage ?: "Could not access the selected folder"
                    )
                )
            } finally {
                isScanning.value = false
            }
        }
    }

    /**
     * Reconnects a SAF folder from Manage Sources without showing the Home Clean-now dialog.
     */
    fun onSafFolderAddedFromManager(treeUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            isScanning.value = true
            try {
                val result = container.folderSourceRepository.registerOrReconnectFolder(treeUri)
                if (!result.hasAccess) {
                    _effects.emit(
                        ShotBinEffect.ShowMessage("Folder permission could not be persisted")
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _effects.emit(
                    ShotBinEffect.ShowMessage(
                        e.localizedMessage ?: "Could not connect the selected folder"
                    )
                )
            } finally {
                isScanning.value = false
            }
        }
    }

    /**
     * Triggered when user taps "Clean now" in the post-folder-selection dialog.
     * Opens Polaroid Swipe Mode filtered exclusively to that newly selected folder.
     */
    fun confirmCleanNewFolderNow(): Boolean {
        val pending = pendingFolderConfirmation.value ?: return false
        pendingFolderConfirmation.value = null
        activeFolderFilterSourceId.value = pending.sourceId
        activeTab.value = HomeTab.PENDING
        inboxFilter.value = InboxFilter.NEEDS_REVIEW
        selectedIds.value = emptySet()
        reviewedSwipeIds.value = emptySet()
        sessionViewModeOverride.value = ViewMode.SWIPE
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setViewMode(ViewMode.SWIPE)
        }
        return true
    }

    /**
     * Triggered when user taps "Later" in the post-folder-selection dialog.
     * Returns cleanly to Home without altering active cleanup sessions.
     */
    fun dismissPendingFolderConfirmation() {
        pendingFolderConfirmation.value = null
    }

    fun clearActiveFolderFilter() {
        activeFolderFilterSourceId.value = null
        selectedIds.value = emptySet()
    }

    fun removeFolderSource(sourceId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.folderSourceRepository.removeFolderSource(sourceId)
            if (activeFolderFilterSourceId.value == sourceId) {
                activeFolderFilterSourceId.value = null
            }
        }
    }

    fun setAnalyticsPeriod(period: AnalyticsPeriod) {
        analyticsPeriod.value = period
    }

    fun setAnalyticsMetric(metric: AnalyticsMetric) {
        analyticsMetric.value = metric
    }

    fun selectTab(tab: HomeTab) {
        if (tab != HomeTab.DELETED) {
            dismissUndoTrash()
        }
        activeTab.value = tab
        selectedIds.value = emptySet()
        deletedInlineError.value = null
        deletedSwipeHandledIds.value = emptySet()
        if (tab == HomeTab.PENDING) {
            container.decisionQueueCoordinator.clearInAppRecoveryNotice()
        }
    }

    fun dismissUndoTrash() {
        undoTrashExpiryJob?.cancel()
        undoTrashExpiryJob = null
        undoTrashState.value = null
    }

    fun selectInboxFilter(filter: InboxFilter) {
        if (inboxFilter.value != filter) {
            inboxFilter.value = filter
            selectedIds.value = emptySet()
            reviewedSwipeIds.value = emptySet()
        }
    }

    fun selectTrashFilter(filter: TrashFilter) {
        if (deletedFilter.value != filter) {
            deletedFilter.value = filter
            selectedIds.value = emptySet()
            deletedSwipeHandledIds.value = emptySet()
            deletedInlineError.value = null
        }
    }

    fun dismissInboxGuide() {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setInboxGuideDismissed(true)
        }
    }

    fun dismissSectionGuide(tab: HomeTab) {
        viewModelScope.launch(Dispatchers.IO) {
            when (tab) {
                HomeTab.PENDING -> container.preferencesRepository.setInboxGuideDismissed(true)
                HomeTab.KEPT -> container.preferencesRepository.setSavedGuideDismissed(true)
                HomeTab.DELETED -> container.preferencesRepository.setTrashGuideDismissed(true)
            }
        }
    }

    fun cancelTimer(mediaStoreId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = container.lifecycleEngine.cancelTimer(mediaStoreId)
            if (updated != null) {
                selectedIds.update { it - mediaStoreId }
                reviewedSwipeIds.update { it - mediaStoreId }
                showSwipeFeedback("Timer cancelled")
            }
        }
    }

    fun clearDeletedInlineError() {
        deletedInlineError.value = null
    }

    fun openDetailSheet(mediaStoreId: Long) {
        detailSheetItemId.value = mediaStoreId
    }

    fun closeDetailSheet() {
        detailSheetItemId.value = null
    }

    fun openTimerPickerFor(ids: List<Long>, initialDurationMillis: Long? = null) {
        if (ids.isEmpty()) return
        timerPickerInitialMillis.value = initialDurationMillis ?: prefsFlow.value.defaultTimerMillis
        timerPickerTargetIds.value = ids
    }

    fun closeTimerPicker() {
        val hadTargets = timerPickerTargetIds.value.isNotEmpty()
        timerPickerTargetIds.value = emptyList()
        if (hadTargets) {
            viewModelScope.launch(Dispatchers.IO) {
                container.decisionQueueCoordinator.presentNextIfIdle()
            }
        }
    }

    fun toggleSelection(mediaStoreId: Long) {
        selectedIds.update { current ->
            if (mediaStoreId in current) current - mediaStoreId else current + mediaStoreId
        }
    }

    fun selectAllInActiveTab() {
        val currentIds = uiState.value.itemsForTab().map { it.mediaStoreId }.toSet()
        selectedIds.value = currentIds
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    /**
     * Silent background/manual MediaStore + SAF sync; progress indicator shows activity without
     * interrupting the user with routine success snackbars.
     */
    fun scanNow() {
        if (isScanning.value) return
        viewModelScope.launch(Dispatchers.IO) {
            isScanning.value = true
            try {
                container.reconcileAll(ReconciliationTrigger.MANUAL_SCAN)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _effects.emit(
                    ShotBinEffect.ShowMessage(e.localizedMessage ?: "Failed to scan device media")
                )
            } finally {
                isScanning.value = false
            }
        }
    }

    fun importFromPhotoPicker(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val candidate = container.mediaScanner.resolvePickedUri(uri)
            when (container.lifecycleEngine.onNewScreenshotDetected(candidate)) {
                is DetectionResult.NewlyTracked -> {
                    activeTab.value = HomeTab.PENDING
                }
                DetectionResult.AlreadyTracked -> {
                    _effects.emit(ShotBinEffect.ShowMessage("Image is already in ShotBin"))
                }
            }
        }
    }

    fun markKept(mediaStoreId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            container.lifecycleEngine.markKept(mediaStoreId, clearNotification = true)
            container.decisionQueueCoordinator.onExternalDecision(mediaStoreId)
            if (detailSheetItemId.value == mediaStoreId) {
                detailSheetItemId.value = null
            }
        }
    }

    fun markSelectedKept() {
        val ids = selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            container.lifecycleEngine.markKeptBulk(ids)
            ids.forEach { container.decisionQueueCoordinator.onExternalDecision(it) }
            selectedIds.value = emptySet()
        }
    }

    fun applyTimer(
        ids: List<Long>,
        durationMillis: Long,
        isCustomSelection: Boolean = false
    ) {
        val requestedIds = ids.distinct().filter { it != 0L }
        if (requestedIds.isEmpty() || durationMillis < TimerPresets.MIN_DURATION_MILLIS) return
        val idSet = requestedIds.toSet()

        var acquired = false
        timerOperationInProgressIds.update { current ->
            if (current.intersect(idSet).isNotEmpty()) {
                current
            } else {
                acquired = true
                current + idSet
            }
        }
        if (!acquired) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val defaultMs = container.preferencesRepository.preferencesFlow.first().defaultTimerMillis
                val priorById = container.database.screenshotDao().getByIds(requestedIds)
                    .associateBy { it.mediaStoreId }

                val assignedEntities = container.lifecycleEngine.assignTimerBulkDetailed(
                    ids = requestedIds,
                    durationMillis = durationMillis,
                    isCustomOverride = isCustomSelection || durationMillis != defaultMs,
                    anchorToCurrentTime = true
                )
                val assignedIds = assignedEntities.map { it.mediaStoreId }.toSet()
                if (assignedIds.isNotEmpty()) {
                    assignedIds.forEach { assignedId ->
                        val prior = priorById[assignedId]
                        if (prior != null && (
                                prior.lifecycleState == LifecycleState.PENDING_DECISION ||
                                    prior.decisionQueueState == DecisionQueueState.QUEUED ||
                                    prior.decisionQueueState == DecisionQueueState.PRESENTING
                                )
                        ) {
                            container.decisionQueueCoordinator.onExternalDecision(assignedId)
                        }
                    }
                    reviewedSwipeIds.update { it - assignedIds }
                    selectedIds.update { it - assignedIds }
                }
                if (assignedIds.size < requestedIds.size) {
                    val msg = if (assignedIds.isEmpty()) {
                        "Could not apply timer to selected screenshots"
                    } else {
                        "Timer applied to ${assignedIds.size} of ${requestedIds.size} screenshots"
                    }
                    _effects.emit(ShotBinEffect.ShowMessage(msg))
                }
                timerPickerTargetIds.value = emptyList()
            } finally {
                timerOperationInProgressIds.update { it - idSet }
            }
        }
    }

    /**
     * Immediately applies the user's configured default timer from Swipe Down on a Needs-review
     * screenshot without opening the picker or mutating [UserPreferences.defaultTimerMillis].
     */
    fun applyDefaultTimer(mediaStoreId: Long) {
        if (mediaStoreId == 0L) return
        var acquired = false
        timerOperationInProgressIds.update { current ->
            if (mediaStoreId in current) {
                current
            } else {
                acquired = true
                current + mediaStoreId
            }
        }
        if (!acquired) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val defaultMs = container.preferencesRepository.preferencesFlow.first().defaultTimerMillis
                val existing = container.database.screenshotDao().getById(mediaStoreId)
                if (existing == null) {
                    inboxDeleteResetEventId.update { it + 1L }
                    _effects.emit(ShotBinEffect.ShowMessage("Could not schedule screenshot"))
                    return@launch
                }
                if (existing.lifecycleState != LifecycleState.PENDING_DECISION) {
                    return@launch
                }
                val updated = container.lifecycleEngine.assignTimer(
                    mediaStoreId = mediaStoreId,
                    durationMillis = defaultMs,
                    isCustomOverride = false,
                    anchorToCurrentTime = true
                )
                if (updated != null) {
                    container.decisionQueueCoordinator.onExternalDecision(mediaStoreId)
                    reviewedSwipeIds.update { it - mediaStoreId }
                    selectedIds.update { it - mediaStoreId }
                    if (detailSheetItemId.value == mediaStoreId) {
                        detailSheetItemId.value = null
                    }
                    showSwipeFeedback("Timer set · ${TimerPresets.formatDuration(defaultMs)}")
                } else {
                    inboxDeleteResetEventId.update { it + 1L }
                    _effects.emit(ShotBinEffect.ShowMessage("Could not apply timer to screenshot"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                inboxDeleteResetEventId.update { it + 1L }
                _effects.emit(
                    ShotBinEffect.ShowMessage(t.localizedMessage ?: "Could not apply timer to screenshot")
                )
            } finally {
                timerOperationInProgressIds.update { it - mediaStoreId }
            }
        }
    }

    private fun showSwipeFeedback(message: String) {
        swipeFeedbackJob?.cancel()
        val id = System.nanoTime()
        swipeConfirmation.value = SwipeConfirmationFeedback(id = id, message = message)
        swipeFeedbackJob = viewModelScope.launch {
            delay(2_200.milliseconds)
            if (swipeConfirmation.value?.id == id) {
                swipeConfirmation.value = null
            }
        }
    }

    fun handleCardSwipe(entity: ScreenshotEntity, action: SwipeAction) {
        when (action) {
            SwipeAction.KEEP -> markKept(entity.mediaStoreId)
            SwipeAction.DELETE -> stageForDeletion(listOf(entity.mediaStoreId))
            SwipeAction.CHANGE_TIMER -> openTimerPickerFor(
                ids = listOf(entity.mediaStoreId),
                initialDurationMillis = entity.timerDurationMillis ?: prefsFlow.value.defaultTimerMillis
            )
            SwipeAction.NONE -> Unit
        }
    }

    /**
     * Stages Inbox or Saved screenshots into ShotBin's internal Deleted queue (IN_APP_TRASH)
     * with a 30-day retention deadline without calling MediaDeletionCoordinator or launching
     * Android's native deletion consent screen.
     */
    fun stageForDeletion(ids: List<Long>) {
        val requestedIds = ids.distinct().filter { it != 0L }
        if (requestedIds.isEmpty()) return
        val idSet = requestedIds.toSet()

        var acquired = false
        stagingOperationInProgressIds.update { current ->
            if (current.intersect(idSet).isNotEmpty()) {
                current
            } else {
                acquired = true
                current + idSet
            }
        }
        if (!acquired) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val eligibleItems = container.database.screenshotDao().getByIds(requestedIds).filter {
                    it.lifecycleState != LifecycleState.IN_APP_TRASH &&
                        it.lifecycleState != LifecycleState.DELETED &&
                        it.lifecycleState != LifecycleState.REMOVED_EXTERNALLY
                }
                if (eligibleItems.isEmpty()) {
                    selectedIds.update { it - idSet }
                    if (detailSheetItemId.value in idSet) {
                        detailSheetItemId.value = null
                    }
                    return@launch
                }

                val targetIds = eligibleItems.map { it.mediaStoreId }
                val staged = container.lifecycleEngine.moveToInAppTrashBulk(targetIds)
                if (staged.isEmpty()) {
                    inboxDeleteResetEventId.update { it + 1L }
                    _effects.emit(ShotBinEffect.ShowMessage("Could not move screenshot to Trash"))
                    return@launch
                }

                val stagedIds = staged.map { it.mediaStoreId }.toSet()
                stagedIds.forEach { container.decisionQueueCoordinator.onExternalDecision(it) }
                selectedIds.update { it - stagedIds }
                reviewedSwipeIds.update { it - stagedIds }
                if (detailSheetItemId.value in stagedIds) {
                    detailSheetItemId.value = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                inboxDeleteResetEventId.update { it + 1L }
                _effects.emit(
                    ShotBinEffect.ShowMessage(t.localizedMessage ?: "Could not move screenshot to Trash")
                )
            } finally {
                stagingOperationInProgressIds.update { it - idSet }
            }
        }
    }

    fun stageSelectedForDeletion() {
        stageForDeletion(selectedIds.value.toList())
    }

    private fun tryAcquireDeletedOperationLock(ids: Set<Long>): Boolean {
        var acquired = false
        deletedOperationInProgressIds.update { current ->
            if (activeConsentRequest != null || current.isNotEmpty()) {
                current
            } else {
                acquired = true
                current + ids
            }
        }
        return acquired
    }

    private fun emitDeletedOutcome(
        ids: Set<Long>,
        action: DeletedActionType,
        status: DeletedActionStatus,
        errorMessage: String? = null
    ) {
        deletedActionOutcome.value = DeletedActionOutcome(
            eventId = ++deletedActionEventSeq,
            mediaIds = ids,
            action = action,
            status = status,
            errorMessage = errorMessage
        )
    }

    /**
     * Restores Deleted-tab items:
     * - Items in ShotBin's internal queue (IN_APP_TRASH) restore immediately to Pending.
     * - Items in Android Trash (TRASHED_RECOVERABLE) request Android untrash confirmation and
     *   only update local state after RESULT_OK.
     * Never emits routine blocking snackbars; errors surface via [ShotBinUiState.deletedInlineError].
     */
    fun restoreFromDeleted(ids: List<Long>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        if (!tryAcquireDeletedOperationLock(idSet)) return
        deletedInlineError.value = null

        viewModelScope.launch(Dispatchers.IO) {
            var awaitingSystemConsent = false
            try {
                val items = container.database.screenshotDao().getByIds(ids)
                val inAppIds = items
                    .filter { it.lifecycleState == LifecycleState.IN_APP_TRASH }
                    .map { it.mediaStoreId }
                val androidTrashItems = items.filter {
                    it.lifecycleState == LifecycleState.DELETED &&
                        it.deletionState == DeletionState.TRASHED_RECOVERABLE
                }

                if (inAppIds.isNotEmpty()) {
                    container.lifecycleEngine.restoreFromInAppTrashBulk(inAppIds)
                    val inAppSet = inAppIds.toSet()
                    selectedIds.update { it - inAppSet }
                    deletedSwipeHandledIds.update { it - inAppSet }
                    if (detailSheetItemId.value in inAppSet) detailSheetItemId.value = null
                    if (androidTrashItems.isEmpty()) {
                        emitDeletedOutcome(
                            ids = inAppSet,
                            action = DeletedActionType.RESTORE,
                            status = DeletedActionStatus.SUCCEEDED
                        )
                    }
                }

                if (androidTrashItems.isNotEmpty()) {
                    val trashIds = androidTrashItems.map { it.mediaStoreId }
                    val trashIdSet = trashIds.toSet()
                    val uris = androidTrashItems.map { it.contentUri.toUri() }
                    val pendingIntent = container.deletionCoordinator.createUntrashRequest(uris)
                    if (pendingIntent != null) {
                        val req = PendingDeletionApproval(
                            pendingIntent = pendingIntent,
                            mediaIds = trashIds,
                            uris = uris,
                            mode = DeletionMode.MOVE_TO_TRASH,
                            isUndoUntrash = true,
                            restoreToPending = true
                        )
                        activeConsentRequest = req
                        deletedOperationInProgressIds.value = trashIdSet
                        awaitingSystemConsent = true
                        _effects.emit(ShotBinEffect.LaunchDeletionConsent(req))
                    } else {
                        val errorMsg = "Open your Gallery Trash to restore this item"
                        deletedInlineError.value = errorMsg
                        emitDeletedOutcome(
                            ids = trashIdSet,
                            action = DeletedActionType.RESTORE,
                            status = DeletedActionStatus.FAILED,
                            errorMessage = errorMsg
                        )
                    }
                } else if (inAppIds.isEmpty()) {
                    emitDeletedOutcome(
                        ids = idSet,
                        action = DeletedActionType.RESTORE,
                        status = DeletedActionStatus.CANCELLED
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val errorMsg = t.localizedMessage ?: "Could not restore this item"
                deletedInlineError.value = errorMsg
                emitDeletedOutcome(
                    ids = idSet,
                    action = DeletedActionType.RESTORE,
                    status = DeletedActionStatus.FAILED,
                    errorMessage = errorMsg
                )
            } finally {
                if (!awaitingSystemConsent) {
                    deletedOperationInProgressIds.update { it - idSet }
                }
            }
        }
    }

    fun restoreSelectedFromDeleted() {
        restoreFromDeleted(selectedIds.value.toList())
    }

    fun moveDeletedToAndroidTrash(ids: List<Long>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        if (!tryAcquireDeletedOperationLock(idSet)) return
        deletedInlineError.value = null

        viewModelScope.launch(Dispatchers.IO) {
            var awaitingSystemConsent = false
            try {
                val items = container.database.screenshotDao().getByIds(ids)
                    .filter { it.lifecycleState == LifecycleState.IN_APP_TRASH }
                if (items.isEmpty()) {
                    // Item is already in Android Trash or no longer eligible; do not re-trash or toast.
                    emitDeletedOutcome(
                        ids = idSet,
                        action = DeletedActionType.MOVE_TO_ANDROID_TRASH,
                        status = DeletedActionStatus.CANCELLED
                    )
                    return@launch
                }
                awaitingSystemConsent = commitDeletedToAndroid(items, DeletionMode.MOVE_TO_TRASH)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val errorMsg = t.localizedMessage ?: "Could not move to Android Trash"
                deletedInlineError.value = errorMsg
                emitDeletedOutcome(
                    ids = idSet,
                    action = DeletedActionType.MOVE_TO_ANDROID_TRASH,
                    status = DeletedActionStatus.FAILED,
                    errorMessage = errorMsg
                )
            } finally {
                if (!awaitingSystemConsent) {
                    deletedOperationInProgressIds.update { it - idSet }
                }
            }
        }
    }

    fun moveSelectedDeletedToAndroidTrash() {
        moveDeletedToAndroidTrash(selectedIds.value.toList())
    }

    fun moveAllInQueueToAndroidTrash() {
        if (deletedFilter.value != TrashFilter.READY_FOR_REMOVAL) return
        val visibleIds = uiState.value.trashReadyForRemovalItems.map { it.mediaStoreId }
        if (visibleIds.isNotEmpty()) {
            moveDeletedToAndroidTrash(visibleIds)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val ids = container.lifecycleEngine.deletedScreenshots.first()
                .filter { it.lifecycleState == LifecycleState.IN_APP_TRASH }
                .map { it.mediaStoreId }
            if (ids.isNotEmpty()) {
                moveDeletedToAndroidTrash(ids)
            }
        }
    }

    fun permanentlyDeleteFromDeleted(ids: List<Long>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        if (!tryAcquireDeletedOperationLock(idSet)) return
        deletedInlineError.value = null

        viewModelScope.launch(Dispatchers.IO) {
            var awaitingSystemConsent = false
            try {
                val items = container.database.screenshotDao().getByIds(ids)
                if (items.isEmpty()) {
                    emitDeletedOutcome(
                        ids = idSet,
                        action = DeletedActionType.PERMANENT_DELETE,
                        status = DeletedActionStatus.CANCELLED
                    )
                    return@launch
                }
                awaitingSystemConsent = commitDeletedToAndroid(items, DeletionMode.PERMANENT_DELETE)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val errorMsg = t.localizedMessage ?: "Could not permanently delete this item"
                deletedInlineError.value = errorMsg
                emitDeletedOutcome(
                    ids = idSet,
                    action = DeletedActionType.PERMANENT_DELETE,
                    status = DeletedActionStatus.FAILED,
                    errorMessage = errorMsg
                )
            } finally {
                if (!awaitingSystemConsent) {
                    deletedOperationInProgressIds.update { it - idSet }
                }
            }
        }
    }

    fun permanentlyDeleteSelectedFromDeleted() {
        permanentlyDeleteFromDeleted(selectedIds.value.toList())
    }

    fun permanentlyDeleteAllDeleted() {
        val activeFilter = deletedFilter.value
        val visibleIds = uiState.value.trashFilteredItems.map { it.mediaStoreId }
        if (visibleIds.isNotEmpty()) {
            permanentlyDeleteFromDeleted(visibleIds)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val allDeleted = container.lifecycleEngine.deletedScreenshots.first()
            val ids = when (activeFilter) {
                TrashFilter.READY_FOR_REMOVAL -> allDeleted.filter {
                    it.lifecycleState == LifecycleState.IN_APP_TRASH
                }
                TrashFilter.IN_ANDROID_TRASH -> allDeleted.filter {
                    it.lifecycleState == LifecycleState.DELETED &&
                        it.deletionState == DeletionState.TRASHED_RECOVERABLE
                }
            }.map { it.mediaStoreId }
            if (ids.isNotEmpty()) {
                permanentlyDeleteFromDeleted(ids)
            }
        }
    }

    /**
     * Returns true when ownership of [deletedOperationInProgressIds] is handed off to an active
     * Android system consent request (released in [onDeletionConsentResult]).
     */
    private suspend fun commitDeletedToAndroid(
        items: List<ScreenshotEntity>,
        mode: DeletionMode
    ): Boolean {
        val ids = items.map { it.mediaStoreId }
        val idSet = ids.toSet()
        val actionType = if (mode == DeletionMode.MOVE_TO_TRASH) {
            DeletedActionType.MOVE_TO_ANDROID_TRASH
        } else {
            DeletedActionType.PERMANENT_DELETE
        }
        val uris = items.map { it.contentUri.toUri() }
        return when (val result = container.deletionCoordinator.requestDeletion(ids, uris, mode)) {
            is DeletionAttemptResult.DeletedDirectly -> {
                val confirmedIds = result.confirmedMediaIds
                val confirmedSet = confirmedIds.toSet()
                container.lifecycleEngine.recordDeletionConfirmedBulk(
                    ids = confirmedIds,
                    trashedRecoverable = false
                )
                selectedIds.update { it - confirmedSet }
                deletedSwipeHandledIds.update { it - confirmedSet }
                if (detailSheetItemId.value in confirmedSet) detailSheetItemId.value = null
                emitDeletedOutcome(
                    ids = confirmedSet,
                    action = actionType,
                    status = DeletedActionStatus.SUCCEEDED
                )
                false
            }
            is DeletionAttemptResult.RequiresUserApproval -> {
                val approval = PendingDeletionApproval(
                    pendingIntent = result.pendingIntent,
                    mediaIds = result.mediaIds,
                    uris = uris,
                    mode = result.mode,
                    isUndoUntrash = false
                )
                activeConsentRequest = approval
                deletedOperationInProgressIds.value = result.mediaIds.toSet()
                _effects.emit(ShotBinEffect.LaunchDeletionConsent(approval))
                true
            }
            is DeletionAttemptResult.Failed -> {
                for (id in ids) {
                    container.lifecycleEngine.recordDeletionFailure(id, result.reason)
                }
                deletedInlineError.value = result.reason
                emitDeletedOutcome(
                    ids = idSet,
                    action = actionType,
                    status = DeletedActionStatus.FAILED,
                    errorMessage = result.reason
                )
                false
            }
        }
    }

    fun onDeletionConsentResult(approved: Boolean) {
        val request = activeConsentRequest ?: return
        activeConsentRequest = null
        val requestIdSet = request.mediaIds.toSet()

        viewModelScope.launch(Dispatchers.IO) {
            try {
                    if (request.isUndoUntrash) {
                    if (approved) {
                        if (request.restoreToPending) {
                            container.lifecycleEngine.recordAndroidTrashRestoredToPending(request.mediaIds)
                            selectedIds.update { it - requestIdSet }
                            deletedSwipeHandledIds.update { it - requestIdSet }
                            if (detailSheetItemId.value in requestIdSet) {
                                detailSheetItemId.value = null
                            }
                            if (undoTrashState.value?.mediaIds?.any { it in requestIdSet } == true) {
                                dismissUndoTrash()
                            }
                        } else {
                            container.lifecycleEngine.recordUndoFromTrash(request.mediaIds)
                            selectedIds.update { it - requestIdSet }
                            deletedSwipeHandledIds.update { it - requestIdSet }
                            dismissUndoTrash()
                        }
                        emitDeletedOutcome(
                            ids = requestIdSet,
                            action = DeletedActionType.RESTORE,
                            status = DeletedActionStatus.SUCCEEDED
                        )
                    } else {
                        emitDeletedOutcome(
                            ids = requestIdSet,
                            action = DeletedActionType.RESTORE,
                            status = DeletedActionStatus.CANCELLED
                        )
                    }
                    return@launch
                }

                val isTrash = request.mode == DeletionMode.MOVE_TO_TRASH
                val actionType = if (isTrash) {
                    DeletedActionType.MOVE_TO_ANDROID_TRASH
                } else {
                    DeletedActionType.PERMANENT_DELETE
                }

                if (approved) {
                    container.lifecycleEngine.recordDeletionConfirmedBulk(
                        ids = request.mediaIds,
                        trashedRecoverable = isTrash
                    )
                    request.mediaIds.forEach { container.decisionQueueCoordinator.onExternalDecision(it) }
                    selectedIds.update { it - requestIdSet }
                    if (detailSheetItemId.value in requestIdSet) detailSheetItemId.value = null

                    if (isTrash) {
                        val currentViewMode = sessionViewModeOverride.value ?: prefsFlow.value.viewMode
                        if (currentViewMode == ViewMode.SWIPE && activeTab.value == HomeTab.DELETED) {
                            deletedSwipeHandledIds.update { it + requestIdSet }
                        }
                        if (activeTab.value == HomeTab.DELETED) {
                            val count = request.mediaIds.size
                            val msg = "Moved $count item${if (count == 1) "" else "s"} to Android Trash"
                            val state = UndoTrashState(
                                mediaIds = request.mediaIds,
                                uris = request.uris,
                                message = msg,
                                restoreToInbox = false
                            )
                            undoTrashState.value = state
                            undoTrashExpiryJob?.cancel()
                            undoTrashExpiryJob = viewModelScope.launch {
                                delay(8_000.milliseconds)
                                if (undoTrashState.value === state) {
                                    undoTrashState.value = null
                                }
                            }
                        }
                    } else {
                        deletedSwipeHandledIds.update { it - requestIdSet }
                        dismissUndoTrash()
                    }
                    emitDeletedOutcome(
                        ids = requestIdSet,
                        action = actionType,
                        status = DeletedActionStatus.SUCCEEDED
                    )
                } else {
                    // Invariant: Cancelled deletion is NEVER recorded as deleted or reclaimed.
                    for (id in request.mediaIds) {
                        container.lifecycleEngine.recordDeletionCancelledByUser(id)
                    }
                    emitDeletedOutcome(
                        ids = requestIdSet,
                        action = actionType,
                        status = DeletedActionStatus.CANCELLED
                    )
                }
            } finally {
                deletedOperationInProgressIds.update { it - requestIdSet }
            }
        }
    }

    fun triggerUndoFromTrash() {
        val undo = undoTrashState.value ?: return
        val idSet = undo.mediaIds.toSet()
        if (!tryAcquireDeletedOperationLock(idSet)) return
        viewModelScope.launch(Dispatchers.IO) {
            var awaitingSystemConsent = false
            try {
                val pendingIntent = container.deletionCoordinator.createUntrashRequest(undo.uris)
                if (pendingIntent != null) {
                    val req = PendingDeletionApproval(
                        pendingIntent = pendingIntent,
                        mediaIds = undo.mediaIds,
                        uris = undo.uris,
                        mode = DeletionMode.MOVE_TO_TRASH,
                        isUndoUntrash = true,
                        restoreToPending = undo.restoreToInbox
                    )
                    activeConsentRequest = req
                    awaitingSystemConsent = true
                    _effects.emit(ShotBinEffect.LaunchDeletionConsent(req))
                } else {
                    deletedInlineError.value = "Open your Gallery Trash to restore this file"
                }
            } finally {
                if (!awaitingSystemConsent) {
                    deletedOperationInProgressIds.update { it - idSet }
                }
            }
        }
    }

    fun triggerPreviewPopup() {
        val now = System.currentTimeMillis()
        val previewEntity = ScreenshotEntity(
            mediaStoreId = -999L,
            contentUri = "shotbin://preview",
            displayName = "Screenshot_Preview.png",
            relativePath = "Pictures/Screenshots/",
            dateAddedMillis = now,
            detectedAtMillis = now,
            popupPresentedAtMillis = now,
            lifecycleState = LifecycleState.PENDING_DECISION
        )
        viewModelScope.launch(Dispatchers.IO) {
            if (container.overlayController.canDrawOverlays()) {
                container.presentPreviewPopup(previewEntity)
            } else {
                _effects.emit(
                    ShotBinEffect.ShowMessage("Overlay permission is off — ShotBin will use notifications instead")
                )
            }
        }
    }

    fun resetPopupPosition() {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.resetPopupPosition()
        }
    }

    fun clearDetectionDiagnostics() {
        container.detectionDiagnostics.clear()
    }

    // Preferences setters
    fun completeOnboarding() {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setOnboardingCompleted(true)
            container.reconcileAll(ReconciliationTrigger.APP_FOREGROUND)
        }
    }

    fun setDefaultTimer(durationMillis: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setDefaultTimerMillis(durationMillis)
        }
    }

    fun selectTimerPreset(preset: TimerPresets.TimerCombinationPreset) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.selectTimerPreset(preset)
        }
    }

    fun saveCustomTimerPreset(
        editingId: String? = null,
        name: String,
        timer1Millis: Long,
        timer2Millis: Long,
        timer3Millis: Long,
        selectAsDefault: Boolean = true
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            when (
                val outcome = container.preferencesRepository.saveCustomTimerPreset(
                    editingId = editingId,
                    name = name,
                    timer1Millis = timer1Millis,
                    timer2Millis = timer2Millis,
                    timer3Millis = timer3Millis,
                    selectAsDefault = selectAsDefault
                )
            ) {
                is com.ishaan.shotbin.data.preferences.CustomTimerSaveOutcome.Saved -> {
                    val summary = outcome.preset.durations.joinToString(" · ") { TimerPresets.formatDuration(it) }
                    _effects.emit(
                        ShotBinEffect.ShowMessage(
                            "Saved preset \"${outcome.preset.name}\" ($summary)"
                        )
                    )
                }
                is com.ishaan.shotbin.data.preferences.CustomTimerSaveOutcome.Invalid -> {
                    _effects.emit(ShotBinEffect.ShowMessage(outcome.reason))
                }
            }
        }
    }

    fun deleteCustomTimerPreset(presetId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.deleteCustomTimerPreset(presetId)
        }
    }

    fun setDeletionMode(mode: DeletionMode) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setDeletionMode(mode)
        }
    }

    fun setItemsDeletedCountingRule(rule: ItemsDeletedCountingRule) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setItemsDeletedCountingRule(rule)
        }
    }

    fun setSwipeRightAction(action: SwipeAction) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setSwipeRightAction(action)
        }
    }

    fun setSwipeLeftAction(action: SwipeAction) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setSwipeLeftAction(action)
        }
    }

    fun setOverlayLayoutStyle(style: com.ishaan.shotbin.data.preferences.OverlayLayoutStyle) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setOverlayLayoutStyle(style)
        }
    }

    fun setPopupTimeoutBehaviour(behaviour: com.ishaan.shotbin.data.preferences.PopupTimeoutBehaviour) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setPopupTimeoutBehaviour(behaviour)
        }
    }

    fun setThemePreset(preset: ThemePreset) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setThemePreset(preset)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setThemeMode(mode)
        }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setUseDynamicColor(enabled)
        }
    }

    fun clearCustomPathFeedback() {
        customPathUiState.update { current ->
            if (current.feedbackMessage == null && current.feedbackKind == CustomPathFeedbackKind.NONE) {
                current
            } else {
                current.copy(feedbackMessage = null, feedbackKind = CustomPathFeedbackKind.NONE)
            }
        }
    }

    fun addCustomFolder(path: String) {
        if (customPathUiState.value.isSaving) return
        customPathUiState.update {
            it.copy(
                isSaving = true,
                feedbackMessage = null,
                feedbackKind = CustomPathFeedbackKind.NONE
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                when (val outcome = container.preferencesRepository.addCustomFolderValidated(path)) {
                    is CustomPathSaveOutcome.Invalid -> {
                        container.detectionDiagnostics.record(
                            type = DetectionEventType.CUSTOM_PATH_REJECTED,
                            detail = "Custom path rejected (length=${path.trim().length})"
                        )
                        customPathUiState.update {
                            it.copy(
                                isSaving = false,
                                feedbackMessage = outcome.reason,
                                feedbackKind = CustomPathFeedbackKind.ERROR
                            )
                        }
                    }
                    is CustomPathSaveOutcome.Duplicate -> {
                        container.detectionDiagnostics.record(
                            type = DetectionEventType.CUSTOM_PATH_DUPLICATE,
                            detail = "Custom path already configured"
                        )
                        customPathUiState.update {
                            it.copy(
                                isSaving = false,
                                feedbackMessage = "Folder path already exists",
                                feedbackKind = CustomPathFeedbackKind.WARNING
                            )
                        }
                    }
                    is CustomPathSaveOutcome.Failed -> {
                        container.detectionDiagnostics.record(
                            type = DetectionEventType.CUSTOM_PATH_REJECTED,
                            detail = "Custom path persistence failed",
                            isError = true
                        )
                        customPathUiState.update {
                            it.copy(
                                isSaving = false,
                                feedbackMessage = outcome.reason,
                                feedbackKind = CustomPathFeedbackKind.ERROR
                            )
                        }
                    }
                    is CustomPathSaveOutcome.Saved -> {
                        val segmentCount = outcome.displayPath.count { it == '/' } + 1
                        container.detectionDiagnostics.record(
                            type = DetectionEventType.CUSTOM_PATH_SAVED,
                            detail = "Custom path filter saved (segments=$segmentCount)"
                        )
                        val scanResult = container.scanAndCountForCustomPath(outcome.displayPath)
                        val (message, kind) = when {
                            !scanResult.mediaAccessAvailable ->
                                "Folder path added. Grant Photos access to scan matching images." to CustomPathFeedbackKind.INFO
                            scanResult.queryFailed ->
                                "Folder path added. Media scan failed — tap Scan to retry." to CustomPathFeedbackKind.WARNING
                            scanResult.matchingImagesCount == 0 ->
                                "Filter saved. No matching images found yet." to CustomPathFeedbackKind.INFO
                            else -> {
                                val count = scanResult.matchingImagesCount
                                val noun = if (count == 1) "image" else "images"
                                "Folder path added · $count matching $noun found" to CustomPathFeedbackKind.SUCCESS
                            }
                        }
                        customPathSavedSeq++
                        customPathUiState.update {
                            it.copy(
                                isSaving = false,
                                feedbackMessage = message,
                                feedbackKind = kind,
                                lastSavedEventId = customPathSavedSeq
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                customPathUiState.update { it.copy(isSaving = false) }
                throw e
            } catch (_: Throwable) {
                container.detectionDiagnostics.record(
                    type = DetectionEventType.CUSTOM_PATH_REJECTED,
                    detail = "Unexpected error while saving custom path",
                    isError = true
                )
                customPathUiState.update {
                    it.copy(
                        isSaving = false,
                        feedbackMessage = "Unable to save folder path",
                        feedbackKind = CustomPathFeedbackKind.ERROR
                    )
                }
            }
        }
    }

    fun removeCustomFolder(path: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.removeCustomFolder(path)
        }
    }

    fun setAnonymousCrashDiagnostics(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setAnonymousCrashDiagnostics(enabled)
        }
    }

    fun setViewMode(mode: ViewMode) {
        selectedIds.value = emptySet()
        sessionViewModeOverride.value = mode
        deletedInlineError.value = null
        if (mode != ViewMode.SWIPE) {
            reviewedSwipeIds.value = emptySet()
            deletedSwipeHandledIds.value = emptySet()
        }
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setViewMode(mode)
        }
    }

    // -------------------------------------------------------------------------
    // GitHub Release Update System (strictly decoupled from screenshot lifecycle)
    // -------------------------------------------------------------------------

    /**
     * Best-effort foreground check throttled to once per 24 hours by [CheckForUpdateUseCase].
     * Never triggers duplicate overlapping checks or repeated popups for the same release.
     */
    fun checkForUpdatesOnForeground() {
        if (!container.updateRepository.config.isRepositoryConfigured) return
        if (activeUpdateCheckJob?.isActive == true) return
        activeUpdateCheckJob = viewModelScope.launch(Dispatchers.IO) {
            when (val result = container.checkForUpdateUseCase(UpdateCheckTrigger.FOREGROUND_AUTO)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    val showNow = result.shouldPresentDialog && !updateUiState.value.showUpdateDialog
                    if (showNow) {
                        container.updateRepository.markDialogPresented(result.update.tagName)
                    }
                    updateUiState.update { current ->
                        current.copy(
                            checkResult = result,
                            availableUpdate = result.update,
                            showUpdateDialog = current.showUpdateDialog || showNow
                        )
                    }
                }
                else -> {
                    updateUiState.update { it.copy(checkResult = result) }
                }
            }
        }
    }

    /**
     * User-initiated manual check from About ShotBin. Always bypasses the 24-hour auto throttle.
     */
    fun checkForUpdatesManually() {
        if (!container.updateRepository.config.isRepositoryConfigured) {
            updateUiState.update {
                it.copy(checkResult = UpdateCheckResult.NotConfigured(AppLinks.UNPUBLISHED_UPDATES_MESSAGE))
            }
            return
        }
        activeUpdateCheckJob?.cancel()
        activeUpdateCheckJob = viewModelScope.launch(Dispatchers.IO) {
            updateUiState.update { it.copy(checkResult = UpdateCheckResult.Checking) }
            val result = container.checkForUpdateUseCase(UpdateCheckTrigger.MANUAL)
            if (result is UpdateCheckResult.UpdateAvailable) {
                container.updateRepository.markDialogPresented(result.update.tagName)
                updateUiState.update { current ->
                    current.copy(
                        checkResult = result,
                        availableUpdate = result.update,
                        showUpdateDialog = true
                    )
                }
            } else {
                updateUiState.update { current ->
                    current.copy(
                        checkResult = result,
                        availableUpdate = if (result is UpdateCheckResult.UpToDate ||
                            result is UpdateCheckResult.NoReleasePublished
                        ) null else current.availableUpdate
                    )
                }
            }
        }
    }

    /**
     * Reopens the update details dialog on demand (from About or from tapping the update notification).
     */
    fun openUpdateDetailsDialog() {
        viewModelScope.launch(Dispatchers.IO) {
            container.updateNotificationManager.cancelUpdateNotification()
            val cached = updateUiState.value.availableUpdate
                ?: container.updateRepository.getStoredState().cachedUpdate?.takeIf {
                    VersionComparator.isNewer(it.tagName, BuildConfig.VERSION_NAME)
                }
            if (cached != null) {
                updateUiState.update { current ->
                    if (current.showUpdateDialog && current.availableUpdate?.tagName == cached.tagName) {
                        current
                    } else {
                        current.copy(
                            availableUpdate = cached,
                            showUpdateDialog = true
                        )
                    }
                }
            }
        }
    }

    /**
     * Manual in-dialog refresh using the existing [CheckForUpdateUseCase] (no duplicate client).
     * Guards against overlapping requests, debounces rapid taps, preserves displayed release info
     * on failure, and keeps download state completely independent.
     */
    fun refreshUpdateDialogInfo() {
        val now = System.currentTimeMillis()
        if (!canStartUpdateRefresh(
                isRefreshing = activeUpdateRefreshJob?.isActive == true,
                lastRefreshCompletedAtMillis = lastUpdateRefreshAtMillis,
                nowMillis = now
            )
        ) {
            return
        }
        if (!container.updateRepository.config.isRepositoryConfigured) {
            updateUiState.update {
                it.copy(refreshStatus = UpdateRefreshStatus.Failed(AppLinks.UNPUBLISHED_UPDATES_MESSAGE))
            }
            return
        }
        val previousVersion = updateUiState.value.availableUpdate?.normalizedVersion
        activeUpdateRefreshJob = viewModelScope.launch(Dispatchers.IO) {
            updateUiState.update { it.copy(refreshStatus = UpdateRefreshStatus.Refreshing) }
            val result = container.checkForUpdateUseCase(UpdateCheckTrigger.MANUAL)
            lastUpdateRefreshAtMillis = System.currentTimeMillis()
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    val foundNewer = previousVersion != null &&
                        result.update.normalizedVersion != previousVersion
                    val message = if (foundNewer) {
                        "Newer version ${result.update.normalizedVersion} found."
                    } else {
                        "Release details are up to date."
                    }
                    updateUiState.update { current ->
                        current.copy(
                            checkResult = result,
                            availableUpdate = result.update,
                            refreshStatus = UpdateRefreshStatus.Updated(message)
                        )
                    }
                }
                is UpdateCheckResult.UpToDate,
                is UpdateCheckResult.NoReleasePublished -> {
                    updateUiState.update { current ->
                        current.copy(
                            checkResult = result,
                            refreshStatus = UpdateRefreshStatus.UpToDate(
                                "You're already on the latest version (${BuildConfig.VERSION_NAME})."
                            )
                        )
                    }
                }
                is UpdateCheckResult.NetworkError -> {
                    updateUiState.update { current ->
                        current.copy(refreshStatus = UpdateRefreshStatus.Failed(result.message))
                    }
                }
                is UpdateCheckResult.RateLimited -> {
                    updateUiState.update { current ->
                        current.copy(refreshStatus = UpdateRefreshStatus.Failed(result.message))
                    }
                }
                is UpdateCheckResult.InvalidRelease -> {
                    updateUiState.update { current ->
                        current.copy(refreshStatus = UpdateRefreshStatus.Failed(result.message))
                    }
                }
                is UpdateCheckResult.NotConfigured -> {
                    updateUiState.update { current ->
                        current.copy(refreshStatus = UpdateRefreshStatus.Failed(result.message))
                    }
                }
                UpdateCheckResult.Idle,
                UpdateCheckResult.Checking -> Unit
            }
        }
    }

    /**
     * Dismisses the update dialog for the current release ("Later") while keeping the About
     * screen's Update Available indicator active until the app is updated.
     */
    fun dismissUpdateDialog() {
        val currentTag = updateUiState.value.availableUpdate?.tagName
        updateUiState.update {
            it.copy(
                showUpdateDialog = false,
                refreshStatus = UpdateRefreshStatus.Idle,
                downloadState = if (it.downloadState is UpdateDownloadState.Failed ||
                    it.downloadState is UpdateDownloadState.DirectInstallUnsupported
                ) UpdateDownloadState.Idle else it.downloadState
            )
        }
        if (currentTag != null) {
            viewModelScope.launch(Dispatchers.IO) {
                container.updateRepository.markDialogDismissed(currentTag)
            }
        }
    }

    fun openExternalGitHubUrl(url: String) {
        if (!AppLinks.isTrustedGitHubWebUrl(url)) return
        viewModelScope.launch {
            _effects.emit(ShotBinEffect.OpenExternalUrl(url))
        }
    }

    /**
     * Starts a verified APK download & user-initiated install flow when a signed release APK is
     * attached and supported by this build's distribution model; otherwise falls back cleanly
     * to the official GitHub release page.
     */
    fun startUpdateDownload() {
        val update = updateUiState.value.availableUpdate ?: return
        val asset = update.apkAsset
        if (asset == null || !update.hasInstallableApk) {
            openExternalGitHubUrl(update.releaseUrl)
            return
        }

        if (!container.apkInstaller.isDirectInstallDeclaredInManifest()) {
            updateUiState.update {
                it.copy(
                    downloadState = UpdateDownloadState.DirectInstallUnsupported(
                        releaseUrl = update.releaseUrl,
                        reason = "Direct APK self-install is disabled in this Play-compliant build. Open the release page on GitHub to download safely."
                    )
                )
            }
            openExternalGitHubUrl(update.releaseUrl)
            return
        }

        if (activeUpdateDownloadJob?.isActive == true) {
            return
        }

        activeUpdateDownloadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                updateUiState.update {
                    it.copy(
                        downloadState = UpdateDownloadState.Downloading(
                            progressFraction = 0f,
                            bytesDownloaded = 0L,
                            totalBytes = asset.sizeBytes
                        )
                    )
                }
                when (
                    val outcome = container.updateDownloadManager.downloadReleaseApk(
                        tagName = update.tagName,
                        asset = asset,
                        onProgress = { downloaded, total ->
                            val fraction = if (total > 0L) {
                                (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            } else {
                                null
                            }
                            updateUiState.update {
                                it.copy(
                                    downloadState = UpdateDownloadState.Downloading(
                                        progressFraction = fraction,
                                        bytesDownloaded = downloaded,
                                        totalBytes = total
                                    )
                                )
                            }
                        }
                    )
                ) {
                    is ApkDownloadOutcome.Downloaded -> {
                        updateUiState.update { it.copy(downloadState = UpdateDownloadState.Verifying) }
                        when (
                            val validation = container.apkInstaller.validateApk(
                                apkFile = outcome.file,
                                expectedSha256Hex = asset.sha256Digest
                            )
                        ) {
                            is ApkValidationResult.Valid -> {
                                if (container.apkInstaller.canRequestPackageInstalls()) {
                                    updateUiState.update {
                                        it.copy(
                                            downloadState = UpdateDownloadState.ReadyToInstall(
                                                outcome.file.absolutePath
                                            )
                                        )
                                    }
                                    _effects.emit(ShotBinEffect.LaunchApkInstaller(outcome.file.absolutePath))
                                } else {
                                    updateUiState.update {
                                        it.copy(
                                            downloadState = UpdateDownloadState.RequiresInstallPermission(
                                                outcome.file.absolutePath
                                            )
                                        )
                                    }
                                }
                            }
                            is ApkValidationResult.Invalid -> {
                                updateUiState.update {
                                    it.copy(downloadState = UpdateDownloadState.Failed(validation.reason))
                                }
                            }
                        }
                    }
                    is ApkDownloadOutcome.Failed -> {
                        updateUiState.update {
                            it.copy(downloadState = UpdateDownloadState.Failed(outcome.reason))
                        }
                    }
                    ApkDownloadOutcome.Cancelled -> {
                        updateUiState.update { it.copy(downloadState = UpdateDownloadState.Cancelled) }
                    }
                }
            } catch (e: CancellationException) {
                updateUiState.update { it.copy(downloadState = UpdateDownloadState.Cancelled) }
                throw e
            } finally {
                activeUpdateDownloadJob = null
            }
        }
    }

    fun cancelUpdateDownload() {
        activeUpdateDownloadJob?.cancel()
        activeUpdateDownloadJob = null
        updateUiState.update { it.copy(downloadState = UpdateDownloadState.Cancelled) }
    }

    fun requestUnknownSourcesSettings() {
        pendingUnknownSourcesResume = true
        viewModelScope.launch {
            _effects.emit(ShotBinEffect.OpenUnknownSourcesSettings)
        }
    }

    /**
     * Rechecks unknown-sources permission once when returning from Android Settings.
     * Avoids endless retries if the user declined the permission.
     */
    fun onReturnFromInstallPermissionSettings() {
        if (!pendingUnknownSourcesResume) return
        pendingUnknownSourcesResume = false

        val pendingState = updateUiState.value.downloadState as? UpdateDownloadState.RequiresInstallPermission
            ?: return
        val file = File(pendingState.apkFilePath)
        if (!file.exists()) {
            updateUiState.update { it.copy(downloadState = UpdateDownloadState.Idle) }
            return
        }

        if (container.apkInstaller.canRequestPackageInstalls()) {
            viewModelScope.launch {
                updateUiState.update {
                    it.copy(downloadState = UpdateDownloadState.ReadyToInstall(pendingState.apkFilePath))
                }
                _effects.emit(ShotBinEffect.LaunchApkInstaller(pendingState.apkFilePath))
            }
        }
    }

    fun onInstallerHandedOff(apkFilePath: String) {
        updateUiState.update {
            it.copy(downloadState = UpdateDownloadState.InstallerLaunched(apkFilePath))
        }
    }

    fun retryPendingApkInstall() {
        val pendingPath = when (val state = updateUiState.value.downloadState) {
            is UpdateDownloadState.RequiresInstallPermission -> state.apkFilePath
            is UpdateDownloadState.ReadyToInstall -> state.apkFilePath
            else -> null
        } ?: return

        val file = File(pendingPath)
        if (!file.exists()) {
            updateUiState.update { it.copy(downloadState = UpdateDownloadState.Idle) }
            return
        }

        if (container.apkInstaller.canRequestPackageInstalls()) {
            viewModelScope.launch {
                updateUiState.update {
                    it.copy(downloadState = UpdateDownloadState.ReadyToInstall(pendingPath))
                }
                _effects.emit(ShotBinEffect.LaunchApkInstaller(pendingPath))
            }
        } else {
            requestUnknownSourcesSettings()
        }
    }

    // -------------------------------------------------------------------------
    // Community Engagement Prompt (once per app process unless opted out)
    // -------------------------------------------------------------------------

    fun maybeShowCommunityPrompt() {
        val state = uiState.value
        if (!state.preferencesLoaded) return
        if (!state.preferences.onboardingCompleted) return
        if (state.preferences.communityPromptDismissed) return
        if (communityPromptShownInProcess) return
        if (state.updateState.showUpdateDialog) return
        val dl = state.updateState.downloadState
        if (dl is UpdateDownloadState.Downloading ||
            dl is UpdateDownloadState.Verifying ||
            dl is UpdateDownloadState.RequiresInstallPermission
        ) {
            return
        }

        communityPromptShownInProcess = true
        _showCommunityPrompt.value = true
    }

    fun dismissCommunityPromptForSession() {
        _showCommunityPrompt.value = false
    }

    fun onCommunityPromptStarClick() {
        _showCommunityPrompt.value = false
        openExternalGitHubUrl(AppLinks.SOURCE_REPOSITORY_URL)
    }

    fun onCommunityPromptShareClick() {
        _showCommunityPrompt.value = false
        viewModelScope.launch {
            _effects.emit(ShotBinEffect.ShareApp)
        }
    }

    fun dismissCommunityPromptPermanently() {
        _showCommunityPrompt.value = false
        viewModelScope.launch(Dispatchers.IO) {
            container.preferencesRepository.setCommunityPromptDismissed(true)
        }
    }

    class Factory(private val container: ShotBinContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ShotBinViewModel(container) as T
        }
    }

    companion object {
        @Volatile
        private var communityPromptShownInProcess: Boolean = false
    }
}
