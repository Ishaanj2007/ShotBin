package com.ishaan.shotbin.platform

import com.ishaan.shotbin.data.local.DecisionQueueState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotDao
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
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
    private val popupDeliveryCoordinator: PopupDeliveryCoordinator? = null
) {
    private val queueStateMutex = Mutex()
    private val presentationMutex = Mutex()
    private val recoveryLock = Any()
    private val inAppRecoveryIds = linkedSetOf<Long>()
    private val correlationLock = Any()
    private val correlationIdsByMediaId = LinkedHashMap<Long, String>()
    private val _inAppRecoveryCount = MutableStateFlow(0)

    /** Count of newly captured screenshots left in Pending because neither overlay nor notifications could be shown. */
    val inAppRecoveryCount: StateFlow<Int> = _inAppRecoveryCount.asStateFlow()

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
        synchronized(correlationLock) { correlationIdsByMediaId.remove(mediaStoreId) }
    }

    /**
     * Reconciles persisted queue rows after app startup / process recreation:
     * - Clears any already-decided/kept/timed/deleted items from the queue.
     * - Re-queues any PENDING_DECISION row that was mid-presentation when the process died.
     */
    suspend fun recoverQueueOnStartup() {
        queueStateMutex.withLock {
            screenshotDao.clearDecidedItemsFromQueue()
            if (!overlayController.isShowing()) {
                screenshotDao.requeueStalePresentingDecisions()
            }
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
        val overlayAlreadyActive = overlayController.isShowing()
        queueStateMutex.withLock {
            for (entity in ordered) {
                val corrId = correlationIds[entity.mediaStoreId]
                rememberCorrelationId(entity.mediaStoreId, corrId)
                val updatedRows = screenshotDao.updateDecisionQueueState(
                    mediaStoreId = entity.mediaStoreId,
                    queueState = DecisionQueueState.QUEUED,
                    queuedAtMillis = now
                )
                if (updatedRows > 0) {
                    diagnostics.record(
                        type = DetectionEventType.POPUP_QUEUED,
                        detail = "Queued screenshot id=${entity.mediaStoreId} for decision (overlayActive=$overlayAlreadyActive)",
                        correlationId = corrId
                    )
                    if (overlayAlreadyActive) {
                        diagnostics.record(
                            type = DetectionEventType.POPUP_QUEUE_BLOCKED_BY_ACTIVE,
                            detail = "Screenshot id=${entity.mediaStoreId} queued behind active popup",
                            correlationId = corrId
                        )
                    }
                } else {
                    diagnostics.record(
                        type = DetectionEventType.DECISION_LEFT_PENDING_IN_APP,
                        detail = "Queue rejected screenshot id=${entity.mediaStoreId} (not in PENDING_DECISION)",
                        correlationId = corrId
                    )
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
                val prefs = preferencesRepository.preferencesFlow.first()

                if (popupDeliveryCoordinator?.showInForeground(
                        entity = presentingEntity,
                        queueTotal = queueTotal,
                        defaultTimerMillis = prefs.defaultTimerMillis,
                        correlationId = corrId
                    ) == true
                ) {
                    clearFromInAppRecovery(presentingEntity.mediaStoreId)
                    return
                }

                val options = OverlayPopupDisplayOptions(
                    themePreset = prefs.themePreset,
                    themeMode = prefs.themeMode,
                    defaultTimerMillis = prefs.defaultTimerMillis,
                    savedCenterXFraction = prefs.popupCenterXFraction,
                    savedCenterYFraction = prefs.popupCenterYFraction,
                    queuePosition = 1,
                    queueTotal = queueTotal,
                    isPreviewDemo = false
                )

                val callbacks = buildCallbacks(
                    defaultTimerMillis = prefs.defaultTimerMillis,
                    isPreview = false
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
                        diagnostics.record(
                            type = DetectionEventType.POPUP_ATTACHMENT_SUCCEEDED,
                            detail = "Overlay window attached for id=${presentingEntity.mediaStoreId} (queue=$queueTotal, attachSucceeded=true)",
                            correlationId = corrId
                        )
                        diagnostics.record(
                            type = DetectionEventType.POPUP_DISPLAYED,
                            detail = "Displayed floating popup for id=${presentingEntity.mediaStoreId} (queue=$queueTotal)",
                            correlationId = corrId
                        )
                        return
                    }
                    OverlayAttachResult.PermissionDenied -> {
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
                        diagnostics.record(
                            type = DetectionEventType.POPUP_ATTACHMENT_FAILED,
                            detail = "Overlay WindowManager attach failed for id=${presentingEntity.mediaStoreId} (${attachResult.reason})",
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
        val options = OverlayPopupDisplayOptions(
            themePreset = prefs.themePreset,
            themeMode = prefs.themeMode,
            defaultTimerMillis = prefs.defaultTimerMillis,
            savedCenterXFraction = prefs.popupCenterXFraction,
            savedCenterYFraction = prefs.popupCenterYFraction,
            queuePosition = 1,
            queueTotal = 1,
            isPreviewDemo = true
        )
        val result = overlayController.showForScreenshotAndAwaitAttach(
            entity = previewEntity,
            options = options,
            callbacks = buildCallbacks(
                defaultTimerMillis = prefs.defaultTimerMillis,
                isPreview = true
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
        clearCorrelationId(mediaStoreId)
        overlayController.dismissIfShowing(mediaStoreId)
        scope.launch {
            screenshotDao.markDecisionCompleted(mediaStoreId)
            presentNextIfIdle()
        }
    }

    fun onForegroundPopupVisible(mediaStoreId: Long) {
        diagnostics.record(
            type = DetectionEventType.POPUP_DISPLAYED,
            detail = "Foreground popup actually visible for id=$mediaStoreId",
            correlationId = getCorrelationId(mediaStoreId)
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
        isPreview: Boolean
    ): OverlayPopupController.Callbacks = object : OverlayPopupController.Callbacks {

        private val decisionHandled = AtomicBoolean(false)

        private fun claimDecisionOnce(): Boolean = decisionHandled.compareAndSet(false, true)

        override fun onKeep(mediaStoreId: Long) {
            if (isPreview || !claimDecisionOnce()) return
            clearFromInAppRecovery(mediaStoreId)
            clearCorrelationId(mediaStoreId)
            scope.launch {
                lifecycleEngine.markKept(mediaStoreId, clearNotification = true)
                screenshotDao.markDecisionCompleted(mediaStoreId)
                presentNextIfIdle()
            }
        }

        override fun onDelete(mediaStoreId: Long) {
            if (isPreview || !claimDecisionOnce()) return
            clearFromInAppRecovery(mediaStoreId)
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
            if (isPreview || durationMillis < 60_000L || !claimDecisionOnce()) return
            scope.launch {
                val updated = runCatching {
                    lifecycleEngine.assignTimer(
                        mediaStoreId = mediaStoreId,
                        durationMillis = durationMillis,
                        isCustomOverride = if (isCustomSelection) false else durationMillis != defaultTimerMillis
                    )
                }.getOrNull()
                if (updated != null) {
                    val effectiveDefaultMillis = if (isCustomSelection) {
                        preferencesRepository.setDefaultTimerMillis(durationMillis)
                        durationMillis
                    } else {
                        defaultTimerMillis
                    }
                    clearFromInAppRecovery(mediaStoreId)
                    clearCorrelationId(mediaStoreId)
                    screenshotDao.markDecisionCompleted(mediaStoreId)
                    notificationManager.showDecisionNotification(updated, effectiveDefaultMillis)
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
            if (isPreview || !claimDecisionOnce()) return
            clearFromInAppRecovery(mediaStoreId)
            clearCorrelationId(mediaStoreId)
            scope.launch {
                val kept = lifecycleEngine.onPopupTimeout(mediaStoreId)
                screenshotDao.markDecisionCompleted(mediaStoreId)
                if (kept != null) {
                    notificationManager.showDecisionNotification(kept, defaultTimerMillis)
                }
                presentNextIfIdle()
            }
        }

        override fun onPopupManualDismiss(mediaStoreId: Long) {
            if (isPreview || !claimDecisionOnce()) return
            clearFromInAppRecovery(mediaStoreId)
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

        override fun onPositionSaved(centerXFraction: Float, centerYFraction: Float) {
            scope.launch {
                preferencesRepository.setPopupPosition(centerXFraction, centerYFraction)
            }
        }

        override fun onAttachFailed(mediaStoreId: Long) {
            if (isPreview || !claimDecisionOnce()) return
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
