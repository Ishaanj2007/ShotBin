package com.ishaan.shotbin.platform

import android.os.SystemClock
import com.ishaan.shotbin.data.local.DecisionQueueState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotDao
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.PopupTimeoutBehaviour
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.ui.theme.OverlayThemeConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates ShotBin's persistent, Room-backed FIFO screenshot decision queue.
 *
 * Guarantees:
 * - Multiple rapid captures are queued in capture order and presented one at a time.
 * - Never stacks multiple overlays on top of each other.
 * - Confirms real WindowManager attachment before recording POPUP_DISPLAYED.
 * - Survives process recreation: stale PRESENTING rows recover cleanly to QUEUED, while
 *   already-decided, kept, timed, deleted, or externally removed items NEVER reappear.
 * - Falls back to verified notifications when overlay permission or WindowManager attachment
 *   fails; if notifications are also unavailable, keeps the screenshot safely in PENDING_DECISION
 *   for in-app recovery rather than silently marking it completed or discarding it.
 */
class DecisionQueueCoordinator(
    private val screenshotDao: ScreenshotDao,
    private val lifecycleEngine: ScreenshotLifecycleEngine,
    private val preferencesRepository: PreferencesRepository,
    private val overlayController: OverlayPopupController,
    private val notificationManager: ShotBinNotificationManager,
    private val diagnostics: DetectionDiagnostics,
    private val scope: CoroutineScope,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val popupDeliveryCoordinator: PopupDeliveryCoordinator? = null,
    private val overlayThemeConfigProvider: (() -> OverlayThemeConfig)? = null
) {
    private val queueStateMutex = Mutex()
    private val presentationMutex = Mutex()
    private val recoveryLock = Any()
    private val inAppRecoveryIds = linkedSetOf<Long>()
    private val correlationLock = Any()
    private val correlationIdsByMediaId = LinkedHashMap<Long, String>()
    private val queuedAtMonotonicByMediaId = LinkedHashMap<Long, Long>()
    private val visibleAtMonotonicByMediaId = LinkedHashMap<Long, Long>()
    @Volatile
    private var activePresentingMediaId: Long? = null
    private val activeDecisionClaimed = AtomicBoolean(false)
    private val _inAppRecoveryCount = MutableStateFlow(0)

    /** Count of newly captured screenshots left in Pending because neither overlay nor notifications could be shown. */
    val inAppRecoveryCount: StateFlow<Int> = _inAppRecoveryCount.asStateFlow()

    init {
        popupDeliveryCoordinator?.onHostClearedWithoutDecision = { mediaStoreId ->
            handleHostRemovedWithoutDecision(
                mediaStoreId = mediaStoreId,
                hostType = "FOREGROUND_ACTIVITY",
                reason = "foreground_paused"
            )
        }
    }

    private fun monotonicNowMillis(): Long =
        runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.nanoTime() / 1_000_000L }

    private fun handleHostRemovedWithoutDecision(
        mediaStoreId: Long,
        hostType: String,
        reason: String
    ) {
        synchronized(correlationLock) {
            if (activePresentingMediaId != mediaStoreId || activeDecisionClaimed.get()) {
                return
            }
            activePresentingMediaId = null
            visibleAtMonotonicByMediaId.remove(mediaStoreId)
        }
        val corrId = getCorrelationId(mediaStoreId)
        scope.launch {
            val requeued = queueStateMutex.withLock {
                screenshotDao.requeueStalePresentingDecisions()
            }
            diagnostics.record(
                type = DetectionEventType.HOST_UNAVAILABLE,
                detail = "$hostType host removed before decision for id=$mediaStoreId ($reason)",
                correlationId = corrId
            )
            diagnostics.record(
                type = DetectionEventType.POPUP_HOST_REMOVED,
                detail = "Host=$hostType removed without decision for id=$mediaStoreId (reason=$reason)",
                correlationId = corrId
            )
            diagnostics.record(
                type = DetectionEventType.ACTIVE_POPUP_RELEASED,
                detail = "Released active popup id=$mediaStoreId (reason=$reason, requeued=$requeued)",
                correlationId = corrId
            )
            if (requeued > 0) {
                diagnostics.record(
                    type = DetectionEventType.POPUP_REQUEUED,
                    detail = "Requeued id=$mediaStoreId from PRESENTING -> QUEUED after $reason",
                    correlationId = corrId
                )
            }
            presentNextIfIdle()
        }
    }

    fun clearInAppRecoveryNotice() {
        synchronized(recoveryLock) {
            inAppRecoveryIds.clear()
            _inAppRecoveryCount.value = 0
        }
    }

    private fun markForInAppRecovery(mediaStoreId: Long) {
        synchronized(recoveryLock) {
            inAppRecoveryIds.add(mediaStoreId)
            _inAppRecoveryCount.value = inAppRecoveryIds.size
        }
    }

    private fun clearFromInAppRecovery(mediaStoreId: Long) {
        synchronized(recoveryLock) {
            if (inAppRecoveryIds.remove(mediaStoreId)) {
                _inAppRecoveryCount.value = inAppRecoveryIds.size
            }
        }
    }

    private fun rememberCorrelationId(mediaStoreId: Long, correlationId: String?) {
        if (correlationId == null) return
        synchronized(correlationLock) {
            if (correlationIdsByMediaId.size >= 128) {
                val oldest = correlationIdsByMediaId.entries.firstOrNull()?.key
                if (oldest != null) correlationIdsByMediaId.remove(oldest)
            }
            correlationIdsByMediaId[mediaStoreId] = correlationId
        }
    }

    private fun getCorrelationId(mediaStoreId: Long): String? =
        synchronized(correlationLock) { correlationIdsByMediaId[mediaStoreId] }

    private fun clearCorrelationId(mediaStoreId: Long) {
        synchronized(correlationLock) {
            correlationIdsByMediaId.remove(mediaStoreId)
            queuedAtMonotonicByMediaId.remove(mediaStoreId)
            visibleAtMonotonicByMediaId.remove(mediaStoreId)
        }
    }

    private fun claimActiveDecision(mediaStoreId: Long): Boolean {
        synchronized(correlationLock) {
            if (activePresentingMediaId == mediaStoreId) {
                if (!activeDecisionClaimed.compareAndSet(false, true)) {
                    return false
                }
            }
            return true
        }
    }

    private fun releaseActivePopup(
        mediaStoreId: Long,
        reason: String,
        resolved: Boolean
    ) {
        val corrId = getCorrelationId(mediaStoreId)
        val visibleMs = synchronized(correlationLock) {
            if (activePresentingMediaId == mediaStoreId) {
                activePresentingMediaId = null
            }
            visibleAtMonotonicByMediaId.remove(mediaStoreId)?.let { (monotonicNowMillis() - it).coerceAtLeast(0L) }
        }
        if (resolved) {
            diagnostics.record(
                type = DetectionEventType.ACTIVE_POPUP_RESOLVED,
                detail = "Resolved popup id=$mediaStoreId (reason=$reason, visibleMs=${visibleMs ?: 0L})",
                correlationId = corrId
            )
        }
        diagnostics.record(
            type = DetectionEventType.ACTIVE_POPUP_RELEASED,
            detail = "Released active popup id=$mediaStoreId (reason=$reason, visibleMs=${visibleMs ?: 0L})",
            correlationId = corrId
        )
    }

    /**
     * Reconciles persisted queue rows after app startup / process recreation:
     * - Clears any already-decided/kept/timed/deleted items from the queue.
     * - Re-queues any PENDING_DECISION row that was mid-presentation when the process died.
     */
    suspend fun recoverQueueOnStartup() {
        val requeued = queueStateMutex.withLock {
            screenshotDao.clearDecidedItemsFromQueue()
            if (!overlayController.isShowing() && popupDeliveryCoordinator?.isForegroundShowing() != true) {
                screenshotDao.requeueStalePresentingDecisions()
            } else {
                0
            }
        }
        if (requeued > 0) {
            synchronized(correlationLock) {
                activePresentingMediaId = null
                activeDecisionClaimed.set(false)
            }
            diagnostics.record(
                type = DetectionEventType.POPUP_QUEUE_RECOVERED,
                detail = "Recovered $requeued stale PRESENTING queue item(s) back to QUEUED"
            )
        }
    }

    /**
     * Enqueues one or more newly captured screenshots in chronological capture order
     * and presents the next eligible item if no popup is currently visible.
     *
     * Acquires only [queueStateMutex] for Room state persistence so rapid live captures
     * are never blocked waiting for an in-flight WindowManager attachment.
     */
    suspend fun enqueueFreshScreenshots(
        entities: List<ScreenshotEntity>,
        correlationIds: Map<Long, String> = emptyMap()
    ) {
        if (entities.isEmpty()) return
        val ordered = entities.sortedWith(
            compareBy<ScreenshotEntity> { it.dateAddedMillis }
                .thenBy { it.detectedAtMillis }
                .thenBy { it.mediaStoreId }
        )
        val now = clockMillis()
        val overlayAlreadyActive = overlayController.isShowing() || popupDeliveryCoordinator?.isForegroundShowing() == true
        queueStateMutex.withLock {
            for (entity in ordered) {
                val corrId = correlationIds[entity.mediaStoreId]
                rememberCorrelationId(entity.mediaStoreId, corrId)
                val insertedToQueue = screenshotDao.enqueueIfNotQueued(
                    mediaStoreId = entity.mediaStoreId,
                    queuedAtMillis = now
                )
                if (insertedToQueue > 0) {
                    val queueDepth = screenshotDao.countPendingDecisionQueue().coerceAtLeast(1)
                    val activeId = activePresentingMediaId
                    synchronized(correlationLock) {
                        queuedAtMonotonicByMediaId.putIfAbsent(entity.mediaStoreId, monotonicNowMillis())
                    }
                    diagnostics.record(
                        type = DetectionEventType.POPUP_QUEUED,
                        detail = "Queued screenshot id=${entity.mediaStoreId} (pos=$queueDepth, activeId=${activeId ?: "none"}, overlayActive=$overlayAlreadyActive)",
                        correlationId = corrId
                    )
                    diagnostics.record(
                        type = DetectionEventType.POPUP_QUEUE_ENTERED,
                        detail = "Entered queue id=${entity.mediaStoreId} (pos=$queueDepth, state=NONE->QUEUED, reason=fresh_capture)",
                        correlationId = corrId
                    )
                    diagnostics.record(
                        type = DetectionEventType.POPUP_REQUEST_ACCEPTED,
                        detail = "Popup request accepted for id=${entity.mediaStoreId} (pos=$queueDepth)",
                        correlationId = corrId
                    )
                    if (overlayAlreadyActive || activeId != null) {
                        diagnostics.record(
                            type = DetectionEventType.POPUP_QUEUE_BLOCKED_BY_ACTIVE,
                            detail = "Screenshot id=${entity.mediaStoreId} queued behind active id=${activeId ?: "host"} (pos=$queueDepth)",
                            correlationId = corrId
                        )
                    }
                } else {
                    val existing = screenshotDao.getById(entity.mediaStoreId)
                    if (existing != null &&
                        existing.lifecycleState == LifecycleState.PENDING_DECISION &&
                        existing.decisionQueueState != DecisionQueueState.NONE
                    ) {
                        diagnostics.record(
                            type = DetectionEventType.DUPLICATE_IGNORED,
                            detail = "Duplicate enqueue ignored for id=${entity.mediaStoreId} (queueState=${existing.decisionQueueState})",
                            correlationId = corrId
                        )
                    } else {
                        diagnostics.record(
                            type = DetectionEventType.QUEUE_REJECTED,
                            detail = "Queue rejected screenshot id=${entity.mediaStoreId} (not in PENDING_DECISION)",
                            correlationId = corrId
                        )
                    }
                }
            }
        }
        presentNextIfIdle()
    }

    /**
     * Presents the next persisted QUEUED screenshot if no popup is currently displayed.
     * Confirms real WindowManager attachment before recording display success, and falls back
     * safely to verified notifications or in-app Pending recovery when overlay cannot attach.
     *
     * Uses [presentationMutex] to enforce one-popup-at-a-time FIFO delivery while releasing
     * [queueStateMutex] before calling into WindowManager so concurrent live captures can
     * enqueue into Room without waiting.
     */
    suspend fun presentNextIfIdle() {
        presentationMutex.withLock {
            while (true) {
                val claimed: Pair<ScreenshotEntity, Int>? = queueStateMutex.withLock {
                    screenshotDao.clearDecidedItemsFromQueue()
                    if (overlayController.isShowing() || popupDeliveryCoordinator?.isForegroundShowing() == true) {
                        return
                    }

                    val next = screenshotDao.getNextQueuedDecision() ?: return
                    if (next.lifecycleState != LifecycleState.PENDING_DECISION) {
                        screenshotDao.markDecisionCompleted(next.mediaStoreId)
                        clearFromInAppRecovery(next.mediaStoreId)
                        clearCorrelationId(next.mediaStoreId)
                        return@withLock null
                    }

                    val queueTotal = screenshotDao.countPendingDecisionQueue().coerceAtLeast(1)
                    val isForeground = popupDeliveryCoordinator?.isForegroundResumed() == true
                    if (!isForeground && !overlayController.canDrawOverlays()) {
                        val prefs = preferencesRepository.preferencesFlow.first()
                        handleFallbackDeliveryLocked(
                            entity = next,
                            defaultTimerMillis = prefs.defaultTimerMillis,
                            reason = "Overlay permission unavailable",
                            correlationId = getCorrelationId(next.mediaStoreId)
                        )
                        return@withLock null
                    }

                    val presentedAt = clockMillis()
                    val claimedRows = screenshotDao.markDecisionPresenting(
                        mediaStoreId = next.mediaStoreId,
                        presentedAtMillis = presentedAt
                    )
                    if (claimedRows == 0) {
                        return@withLock null
                    }

                    val presentingEntity = next.copy(
                        popupPresentedAtMillis = presentedAt,
                        decisionQueueState = DecisionQueueState.PRESENTING
                    )
                    presentingEntity to queueTotal
                }

                if (claimed == null) {
                    continue
                }

                val (presentingEntity, queueTotal) = claimed
                val corrId = getCorrelationId(presentingEntity.mediaStoreId)
                val queueWaitMs = synchronized(correlationLock) {
                    activePresentingMediaId = presentingEntity.mediaStoreId
                    activeDecisionClaimed.set(false)
                    queuedAtMonotonicByMediaId[presentingEntity.mediaStoreId]?.let {
                        (monotonicNowMillis() - it).coerceAtLeast(0L)
                    }
                }
                val detectedAgeMs = (clockMillis() - presentingEntity.detectedAtMillis).coerceAtLeast(0L)
                diagnostics.record(
                    type = DetectionEventType.POPUP_QUEUE_POSITION_CHANGED,
                    detail = "Promoted id=${presentingEntity.mediaStoreId} (pos=1/$queueTotal, state=QUEUED->PRESENTING, queueWaitMs=${queueWaitMs ?: 0L}, detectedAgeMs=$detectedAgeMs)",
                    correlationId = corrId
                )
                diagnostics.record(
                    type = DetectionEventType.POPUP_QUEUE_ADVANCED,
                    detail = "Queue advanced to id=${presentingEntity.mediaStoreId} (remaining=$queueTotal)",
                    correlationId = corrId
                )
                val prefs = preferencesRepository.preferencesFlow.first()
                val activeCombination = prefs.activeTimerCombination
                val sharedThemeConfig = overlayThemeConfigProvider?.invoke()

                if (popupDeliveryCoordinator?.showInForeground(
                        entity = presentingEntity,
                        queueTotal = queueTotal,
                        defaultTimerMillis = prefs.defaultTimerMillis,
                        correlationId = corrId,
                        timerChoicesMillis = activeCombination.durations,
                        selectedPresetName = activeCombination.name,
                        layoutStyle = prefs.overlayLayoutStyle,
                        themeConfig = sharedThemeConfig,
                        timeoutBehaviour = prefs.popupTimeoutBehaviour
                    ) == true
                ) {
                    diagnostics.record(
                        type = DetectionEventType.POPUP_HOST_SELECTED,
                        detail = "Selected FOREGROUND_ACTIVITY host for id=${presentingEntity.mediaStoreId}",
                        correlationId = corrId
                    )
                    clearFromInAppRecovery(presentingEntity.mediaStoreId)
                    return
                }

                diagnostics.record(
                    type = DetectionEventType.POPUP_HOST_SELECTED,
                    detail = "Selected SYSTEM_OVERLAY host for id=${presentingEntity.mediaStoreId}",
                    correlationId = corrId
                )

                val (savedX, savedY) = prefs.popupPositionFor(prefs.overlayLayoutStyle)
                val options = OverlayPopupDisplayOptions(
                    themePreset = prefs.themePreset,
                    themeMode = prefs.themeMode,
                    themeConfig = sharedThemeConfig,
                    layoutStyle = prefs.overlayLayoutStyle,
                    defaultTimerMillis = prefs.defaultTimerMillis,
                    timeoutBehaviour = prefs.popupTimeoutBehaviour,
                    timerChoicesMillis = activeCombination.durations,
                    selectedPresetName = activeCombination.name,
                    savedCenterXFraction = savedX,
                    savedCenterYFraction = savedY,
                    queuePosition = 1,
                    queueTotal = queueTotal,
                    isPreviewDemo = false
                )

                val callbacks = buildCallbacks(
                    defaultTimerMillis = prefs.defaultTimerMillis,
                    isPreview = false,
                    layoutStyle = prefs.overlayLayoutStyle
                )

                diagnostics.record(
                    type = DetectionEventType.POPUP_ATTACHMENT_REQUESTED,
                    detail = "Requesting overlay attachment for id=${presentingEntity.mediaStoreId} (queue=$queueTotal)",
                    correlationId = corrId
                )

                when (
                    val attachResult = overlayController.showForScreenshotAndAwaitAttach(
                        entity = presentingEntity,
                        options = options,
                        callbacks = callbacks
                    )
                ) {
                    OverlayAttachResult.Attached -> {
                        clearFromInAppRecovery(presentingEntity.mediaStoreId)
                        synchronized(correlationLock) {
                            visibleAtMonotonicByMediaId.putIfAbsent(presentingEntity.mediaStoreId, monotonicNowMillis())
                        }
                        diagnostics.record(
                            type = DetectionEventType.POPUP_ATTACHMENT_SUCCEEDED,
                            detail = "Overlay window attached for id=${presentingEntity.mediaStoreId} (host=SYSTEM_OVERLAY, queue=$queueTotal, attachSucceeded=true)",
                            correlationId = corrId
                        )
                        diagnostics.record(
                            type = DetectionEventType.POPUP_DISPLAYED,
                            detail = "Displayed floating popup for id=${presentingEntity.mediaStoreId} (host=SYSTEM_OVERLAY, queue=$queueTotal)",
                            correlationId = corrId
                        )
                        return
                    }
                    OverlayAttachResult.PermissionDenied -> {
                        releaseActivePopup(presentingEntity.mediaStoreId, reason = "permission_denied", resolved = false)
                        diagnostics.record(
                            type = DetectionEventType.POPUP_ATTACHMENT_FAILED,
                            detail = "Overlay attachment aborted: permission denied for id=${presentingEntity.mediaStoreId}",
                            correlationId = corrId
                        )
                        queueStateMutex.withLock {
                            handleFallbackDeliveryLocked(
                                entity = presentingEntity,
                                defaultTimerMillis = prefs.defaultTimerMillis,
                                reason = "Overlay permission revoked",
                                correlationId = corrId
                            )
                        }
                    }
                    is OverlayAttachResult.Failed -> {
                        releaseActivePopup(presentingEntity.mediaStoreId, reason = "attach_failed", resolved = false)
                        diagnostics.record(
                            type = DetectionEventType.POPUP_ATTACHMENT_FAILED,
                            detail = "Overlay WindowManager attach failed for id=${presentingEntity.mediaStoreId} (${attachResult.reason})",
                            isError = true,
                            correlationId = corrId
                        )
                        diagnostics.record(
                            type = DetectionEventType.POPUP_PRESENTATION_FAILED,
                            detail = "Presentation failed for id=${presentingEntity.mediaStoreId} (${attachResult.reason})",
                            isError = true,
                            correlationId = corrId
                        )
                        queueStateMutex.withLock {
                            handleFallbackDeliveryLocked(
                                entity = presentingEntity,
                                defaultTimerMillis = prefs.defaultTimerMillis,
                                reason = "WindowManager attach failed (${attachResult.reason})",
                                correlationId = corrId
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun handleFallbackDeliveryLocked(
        entity: ScreenshotEntity,
        defaultTimerMillis: Long,
        reason: String,
        correlationId: String? = null
    ) {
        diagnostics.record(
            type = DetectionEventType.NOTIFICATION_FALLBACK_ATTEMPTED,
            detail = "Attempting notification fallback for id=${entity.mediaStoreId} ($reason)",
            correlationId = correlationId
        )

        val delivery = notificationManager.showDecisionNotification(
            entity = entity,
            defaultTimerMillis = defaultTimerMillis
        )

        when (delivery) {
            NotificationDeliveryResult.Posted -> {
                screenshotDao.markDecisionCompleted(entity.mediaStoreId)
                clearFromInAppRecovery(entity.mediaStoreId)
                clearCorrelationId(entity.mediaStoreId)
                diagnostics.record(
                    type = DetectionEventType.NOTIFICATION_FALLBACK_POSTED,
                    detail = "Posted decision notification for id=${entity.mediaStoreId} ($reason)",
                    correlationId = correlationId
                )
                diagnostics.record(
                    type = DetectionEventType.NOTIFICATION_FALLBACK_USED,
                    detail = "Notification fallback delivered for id=${entity.mediaStoreId}",
                    correlationId = correlationId
                )
            }
            NotificationDeliveryResult.PermissionDenied,
            NotificationDeliveryResult.NotificationsDisabled,
            NotificationDeliveryResult.ChannelDisabled,
            is NotificationDeliveryResult.Failed -> {
                // Do NOT falsely mark COMPLETED as if notified and do NOT mark Kept/Timed/Deleted.
                // Release queue state back to NONE so the coordinator doesn't infinite-loop while
                // keeping the item cleanly in PENDING_DECISION for in-app recovery.
                screenshotDao.resetQueueStateToNone(entity.mediaStoreId)
                markForInAppRecovery(entity.mediaStoreId)
                clearCorrelationId(entity.mediaStoreId)
                val deliveryLabel = when (delivery) {
                    NotificationDeliveryResult.PermissionDenied -> "PermissionDenied"
                    NotificationDeliveryResult.NotificationsDisabled -> "NotificationsDisabled"
                    NotificationDeliveryResult.ChannelDisabled -> "ChannelDisabled"
                    is NotificationDeliveryResult.Failed -> "Failed(${delivery.reason})"
                    NotificationDeliveryResult.Posted -> "Posted"
                }
                diagnostics.record(
                    type = DetectionEventType.NOTIFICATION_FALLBACK_UNAVAILABLE,
                    detail = "Notification fallback unavailable for id=${entity.mediaStoreId} ($deliveryLabel)",
                    correlationId = correlationId
                )
                diagnostics.record(
                    type = DetectionEventType.DECISION_LEFT_PENDING_IN_APP,
                    detail = "Left id=${entity.mediaStoreId} in PENDING_DECISION for in-app recovery",
                    correlationId = correlationId
                )
            }
        }
    }

    /**
     * Shows a standalone preview of the redesigned floating card from Settings without
     * modifying Room state or touching the real screenshot queue.
     */
    suspend fun showPreviewPopup(previewEntity: ScreenshotEntity): Boolean {
        val prefs = preferencesRepository.preferencesFlow.first()
        val activeCombination = prefs.activeTimerCombination
        val (savedX, savedY) = prefs.popupPositionFor(prefs.overlayLayoutStyle)
        val options = OverlayPopupDisplayOptions(
            themePreset = prefs.themePreset,
            themeMode = prefs.themeMode,
            themeConfig = overlayThemeConfigProvider?.invoke(),
            layoutStyle = prefs.overlayLayoutStyle,
            defaultTimerMillis = prefs.defaultTimerMillis,
            timeoutBehaviour = prefs.popupTimeoutBehaviour,
            timerChoicesMillis = activeCombination.durations,
            selectedPresetName = activeCombination.name,
            savedCenterXFraction = savedX,
            savedCenterYFraction = savedY,
            queuePosition = 1,
            queueTotal = 1,
            isPreviewDemo = true
        )
        val result = overlayController.showForScreenshotAndAwaitAttach(
            entity = previewEntity,
            options = options,
            callbacks = buildCallbacks(
                defaultTimerMillis = prefs.defaultTimerMillis,
                isPreview = true,
                layoutStyle = prefs.overlayLayoutStyle
            )
        )
        return result is OverlayAttachResult.Attached
    }

    /**
     * Called when an item is decided outside the floating popup (e.g., notification action
     * or in-app Swipe/List screen) so the overlay is dismissed if it was showing that item
     * and the queue advances smoothly.
     */
    fun onExternalDecision(mediaStoreId: Long) {
        clearFromInAppRecovery(mediaStoreId)
        releaseActivePopup(mediaStoreId, reason = "external_decision", resolved = true)
        clearCorrelationId(mediaStoreId)
        overlayController.dismissIfShowing(mediaStoreId)
        scope.launch {
            screenshotDao.markDecisionCompleted(mediaStoreId)
            presentNextIfIdle()
        }
    }

    fun onForegroundPopupVisible(mediaStoreId: Long) {
        val corrId = getCorrelationId(mediaStoreId)
        synchronized(correlationLock) {
            visibleAtMonotonicByMediaId.putIfAbsent(mediaStoreId, monotonicNowMillis())
        }
        diagnostics.record(
            type = DetectionEventType.POPUP_DISPLAYED,
            detail = "Foreground popup actually visible for id=$mediaStoreId (host=FOREGROUND_ACTIVITY)",
            correlationId = corrId
        )
        diagnostics.record(
            type = DetectionEventType.POPUP_TIMER_STARTED,
            detail = "5s auto-Keep countdown started on visibility for id=$mediaStoreId (host=FOREGROUND_ACTIVITY)",
            correlationId = corrId
        )
    }

    fun onForegroundPopupKeep(mediaStoreId: Long) {
        popupDeliveryCoordinator?.dismissForegroundIfShowing(mediaStoreId)
        buildCallbacks(defaultTimerMillis = 0L, isPreview = false).onKeep(mediaStoreId)
    }

    fun onForegroundPopupDelete(mediaStoreId: Long) {
        popupDeliveryCoordinator?.dismissForegroundIfShowing(mediaStoreId)
        buildCallbacks(defaultTimerMillis = 0L, isPreview = false).onDelete(mediaStoreId)
    }

    fun onForegroundPopupTimer(mediaStoreId: Long, durationMillis: Long) {
        popupDeliveryCoordinator?.dismissForegroundIfShowing(mediaStoreId)
        buildCallbacks(defaultTimerMillis = durationMillis, isPreview = false).onSelectTimer(mediaStoreId, durationMillis, false)
    }

    fun onForegroundPopupTimeout(mediaStoreId: Long) {
        popupDeliveryCoordinator?.dismissForegroundIfShowing(mediaStoreId)
        buildCallbacks(defaultTimerMillis = 0L, isPreview = false).onPopupTimeout(mediaStoreId)
    }

    fun onForegroundPopupManualDismiss(mediaStoreId: Long) {
        popupDeliveryCoordinator?.dismissForegroundIfShowing(mediaStoreId)
        buildCallbacks(defaultTimerMillis = 0L, isPreview = false).onPopupManualDismiss(mediaStoreId)
    }

    private fun buildCallbacks(
        defaultTimerMillis: Long,
        isPreview: Boolean,
        layoutStyle: com.ishaan.shotbin.data.preferences.OverlayLayoutStyle = com.ishaan.shotbin.data.preferences.OverlayLayoutStyle.DEFAULT
    ): OverlayPopupController.Callbacks = object : OverlayPopupController.Callbacks {

        private val decisionHandled = AtomicBoolean(false)

        private fun claimDecisionOnce(mediaStoreId: Long): Boolean =
            decisionHandled.compareAndSet(false, true) && claimActiveDecision(mediaStoreId)

        override fun onKeep(mediaStoreId: Long) {
            if (isPreview || !claimDecisionOnce(mediaStoreId)) return
            clearFromInAppRecovery(mediaStoreId)
            releaseActivePopup(mediaStoreId, reason = "user_keep", resolved = true)
            clearCorrelationId(mediaStoreId)
            scope.launch {
                lifecycleEngine.markKept(mediaStoreId, clearNotification = true)
                screenshotDao.markDecisionCompleted(mediaStoreId)
                presentNextIfIdle()
            }
        }

        override fun onDelete(mediaStoreId: Long) {
            if (isPreview || !claimDecisionOnce(mediaStoreId)) return
            clearFromInAppRecovery(mediaStoreId)
            releaseActivePopup(mediaStoreId, reason = "user_delete", resolved = true)
            clearCorrelationId(mediaStoreId)
            scope.launch {
                lifecycleEngine.moveToInAppTrash(mediaStoreId)
                screenshotDao.markDecisionCompleted(mediaStoreId)
                presentNextIfIdle()
            }
        }

        override fun onSelectTimer(
            mediaStoreId: Long,
            durationMillis: Long,
            isCustomSelection: Boolean
        ) {
            if (isPreview || durationMillis < 60_000L || !claimDecisionOnce(mediaStoreId)) return
            releaseActivePopup(mediaStoreId, reason = "user_timer", resolved = true)
            scope.launch {
                val updated = runCatching {
                    lifecycleEngine.assignTimer(
                        mediaStoreId = mediaStoreId,
                        durationMillis = durationMillis,
                        isCustomOverride = isCustomSelection || durationMillis != defaultTimerMillis
                    )
                }.getOrNull()
                if (updated != null) {
                    clearFromInAppRecovery(mediaStoreId)
                    clearCorrelationId(mediaStoreId)
                    screenshotDao.markDecisionCompleted(mediaStoreId)
                    notificationManager.showDecisionNotification(updated, defaultTimerMillis)
                } else {
                    val current = screenshotDao.getById(mediaStoreId)
                    if (current == null || current.lifecycleState != LifecycleState.PENDING_DECISION) {
                        clearFromInAppRecovery(mediaStoreId)
                        clearCorrelationId(mediaStoreId)
                        screenshotDao.markDecisionCompleted(mediaStoreId)
                    } else {
                        screenshotDao.resetQueueStateToNone(mediaStoreId)
                        markForInAppRecovery(mediaStoreId)
                    }
                }
                presentNextIfIdle()
            }
        }

        override fun onPopupTimeout(mediaStoreId: Long) {
            if (isPreview || !claimDecisionOnce(mediaStoreId)) return
            clearFromInAppRecovery(mediaStoreId)
            val corrId = getCorrelationId(mediaStoreId)
            clearCorrelationId(mediaStoreId)
            scope.launch {
                val prefs = runCatching { preferencesRepository.preferencesFlow.first() }.getOrNull()
                val behaviour = prefs?.popupTimeoutBehaviour ?: PopupTimeoutBehaviour.KEEP
                val resolvedDefaultTimer = prefs?.defaultTimerMillis
                    ?.takeIf { it >= TimerPresets.MIN_DURATION_MILLIS }
                    ?: defaultTimerMillis.takeIf { it >= TimerPresets.MIN_DURATION_MILLIS }
                    ?: TimerPresets.TWENTY_FOUR_HOURS_MILLIS

                val releaseReason = when (behaviour) {
                    PopupTimeoutBehaviour.KEEP -> "timeout_keep"
                    PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER -> "timeout_default_timer"
                }
                val diagDetail = when (behaviour) {
                    PopupTimeoutBehaviour.KEEP ->
                        "5s auto-Keep countdown completed for id=$mediaStoreId"
                    PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER ->
                        "5s auto-Timer (${TimerPresets.formatDuration(resolvedDefaultTimer)}) countdown completed for id=$mediaStoreId"
                }
                diagnostics.record(
                    type = DetectionEventType.POPUP_TIMER_COMPLETED,
                    detail = diagDetail,
                    correlationId = corrId
                )
                releaseActivePopup(mediaStoreId, reason = releaseReason, resolved = true)

                val result = runCatching {
                    lifecycleEngine.onPopupTimeout(
                        mediaStoreId = mediaStoreId,
                        timeoutBehaviour = behaviour,
                        defaultTimerMillis = resolvedDefaultTimer
                    )
                }.getOrNull()
                screenshotDao.markDecisionCompleted(mediaStoreId)
                if (result != null) {
                    notificationManager.showDecisionNotification(result, resolvedDefaultTimer)
                }
                presentNextIfIdle()
            }
        }

        override fun onPopupManualDismiss(mediaStoreId: Long) {
            if (isPreview || !claimDecisionOnce(mediaStoreId)) return
            clearFromInAppRecovery(mediaStoreId)
            diagnostics.record(
                type = DetectionEventType.POPUP_MANUALLY_DISMISSED,
                detail = "Popup manually dismissed (Keep) for id=$mediaStoreId",
                correlationId = getCorrelationId(mediaStoreId)
            )
            releaseActivePopup(mediaStoreId, reason = "manual_dismiss_keep", resolved = true)
            clearCorrelationId(mediaStoreId)
            scope.launch {
                val kept = lifecycleEngine.onPopupDismissed(mediaStoreId)
                screenshotDao.markDecisionCompleted(mediaStoreId)
                if (kept != null) {
                    notificationManager.showDecisionNotification(kept, defaultTimerMillis)
                }
                presentNextIfIdle()
            }
        }

        override fun onTimerStarted(mediaStoreId: Long) {
            if (isPreview) return
            synchronized(correlationLock) {
                visibleAtMonotonicByMediaId.putIfAbsent(mediaStoreId, monotonicNowMillis())
            }
            diagnostics.record(
                type = DetectionEventType.POPUP_TIMER_STARTED,
                detail = "5s auto-Keep countdown started on attach for id=$mediaStoreId (host=SYSTEM_OVERLAY)",
                correlationId = getCorrelationId(mediaStoreId)
            )
        }

        override fun onHostRemovedWithoutDecision(mediaStoreId: Long) {
            if (isPreview) return
            handleHostRemovedWithoutDecision(
                mediaStoreId = mediaStoreId,
                hostType = "SYSTEM_OVERLAY",
                reason = "overlay_detached"
            )
        }

        override fun onPositionSaved(centerXFraction: Float, centerYFraction: Float) {
            scope.launch {
                if (layoutStyle == com.ishaan.shotbin.data.preferences.OverlayLayoutStyle.QUICK_RING) {
                    preferencesRepository.setQuickRingPosition(centerXFraction, centerYFraction)
                } else {
                    preferencesRepository.setPopupPosition(centerXFraction, centerYFraction)
                }
            }
        }

        override fun onAttachFailed(mediaStoreId: Long) {
            if (isPreview || !claimDecisionOnce(mediaStoreId)) return
            releaseActivePopup(mediaStoreId, reason = "attach_failed_callback", resolved = false)
            scope.launch {
                queueStateMutex.withLock {
                    val entity = screenshotDao.getById(mediaStoreId)
                    if (entity != null && entity.lifecycleState == LifecycleState.PENDING_DECISION) {
                        val prefs = preferencesRepository.preferencesFlow.first()
                        handleFallbackDeliveryLocked(
                            entity = entity,
                            defaultTimerMillis = prefs.defaultTimerMillis,
                            reason = "WindowManager attach failed callback",
                            correlationId = getCorrelationId(mediaStoreId)
                        )
                    } else {
                        clearCorrelationId(mediaStoreId)
                        screenshotDao.markDecisionCompleted(mediaStoreId)
                    }
                }
                presentNextIfIdle()
            }
        }
    }
}
