package com.ishaan.shotbin.domain

import com.ishaan.shotbin.data.local.DEFAULT_SCREENSHOT_SOURCE_ID
import com.ishaan.shotbin.data.local.DecisionQueueState
import com.ishaan.shotbin.data.local.DeletionEventDao
import com.ishaan.shotbin.data.local.DeletionEventEntity
import com.ishaan.shotbin.data.local.DeletionEventType
import com.ishaan.shotbin.data.local.DeletionState
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotDao
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.PopupTimeoutBehaviour
import com.ishaan.shotbin.data.preferences.TimerPresets
import kotlinx.coroutines.flow.Flow

interface ShotBinClock {
    fun nowMillis(): Long
}

object SystemShotBinClock : ShotBinClock {
    override fun nowMillis(): Long = System.currentTimeMillis()
}

interface ExpiryScheduler {
    fun scheduleExpiry(mediaStoreId: Long, triggerAtMillis: Long)
    fun scheduleDeletionRetry(mediaStoreId: Long, delayMillis: Long)
    fun cancelForItem(mediaStoreId: Long)
}

interface NotificationCleaner {
    fun dismissNotification(mediaStoreId: Long)
}

interface ScreenshotStore {
    fun observePending(): Flow<List<ScreenshotEntity>>
    fun observeKept(): Flow<List<ScreenshotEntity>>
    fun observeDeleted(): Flow<List<ScreenshotEntity>>
    suspend fun getById(mediaStoreId: Long): ScreenshotEntity?
    suspend fun getByContentUri(contentUri: String): ScreenshotEntity? = null
    suspend fun getByIds(ids: List<Long>): List<ScreenshotEntity>
    suspend fun getAllTimed(): List<ScreenshotEntity>
    suspend fun getAllInAppTrash(): List<ScreenshotEntity>
    suspend fun getAllActive(): List<ScreenshotEntity>
    suspend fun insertIfAbsent(entity: ScreenshotEntity): Boolean
    suspend fun update(entity: ScreenshotEntity): Int
}

class RoomScreenshotStore(
    private val dao: ScreenshotDao
) : ScreenshotStore {
    override fun observePending(): Flow<List<ScreenshotEntity>> = dao.observePending()
    override fun observeKept(): Flow<List<ScreenshotEntity>> = dao.observeKept()
    override fun observeDeleted(): Flow<List<ScreenshotEntity>> = dao.observeDeleted()
    override suspend fun getById(mediaStoreId: Long): ScreenshotEntity? = dao.getById(mediaStoreId)
    override suspend fun getByContentUri(contentUri: String): ScreenshotEntity? = dao.getByContentUri(contentUri)
    override suspend fun getByIds(ids: List<Long>): List<ScreenshotEntity> = dao.getByIds(ids)
    override suspend fun getAllTimed(): List<ScreenshotEntity> = dao.getAllTimed()
    override suspend fun getAllInAppTrash(): List<ScreenshotEntity> = dao.getAllInAppTrash()
    override suspend fun getAllActive(): List<ScreenshotEntity> = dao.getAllActive()
    override suspend fun insertIfAbsent(entity: ScreenshotEntity): Boolean =
        dao.insertIfAbsent(entity) != -1L
    override suspend fun update(entity: ScreenshotEntity): Int = dao.update(entity)
}

interface DeletionEventLogger {
    suspend fun recordMovedToAndroidTrash(entity: ScreenshotEntity, occurredAtMillis: Long)
    suspend fun recordPermanentlyDeleted(
        entity: ScreenshotEntity,
        confirmedBytesReclaimed: Long,
        occurredAtMillis: Long
    )
    suspend fun recordRestoredFromAndroidTrash(entity: ScreenshotEntity, occurredAtMillis: Long)
}

object NoOpDeletionEventLogger : DeletionEventLogger {
    override suspend fun recordMovedToAndroidTrash(entity: ScreenshotEntity, occurredAtMillis: Long) = Unit
    override suspend fun recordPermanentlyDeleted(
        entity: ScreenshotEntity,
        confirmedBytesReclaimed: Long,
        occurredAtMillis: Long
    ) = Unit
    override suspend fun recordRestoredFromAndroidTrash(entity: ScreenshotEntity, occurredAtMillis: Long) = Unit
}

class RoomDeletionEventLogger(
    private val dao: DeletionEventDao
) : DeletionEventLogger {
    override suspend fun recordMovedToAndroidTrash(entity: ScreenshotEntity, occurredAtMillis: Long) {
        dao.insert(
            DeletionEventEntity(
                mediaStoreId = entity.mediaStoreId,
                sourceId = entity.sourceId,
                eventType = DeletionEventType.MOVED_TO_ANDROID_TRASH,
                bytesReclaimed = 0L,
                occurredAtMillis = occurredAtMillis
            )
        )
    }

    override suspend fun recordPermanentlyDeleted(
        entity: ScreenshotEntity,
        confirmedBytesReclaimed: Long,
        occurredAtMillis: Long
    ) {
        dao.insert(
            DeletionEventEntity(
                mediaStoreId = entity.mediaStoreId,
                sourceId = entity.sourceId,
                eventType = DeletionEventType.PERMANENTLY_DELETED,
                bytesReclaimed = confirmedBytesReclaimed.coerceAtLeast(0L),
                occurredAtMillis = occurredAtMillis
            )
        )
    }

    override suspend fun recordRestoredFromAndroidTrash(entity: ScreenshotEntity, occurredAtMillis: Long) {
        dao.insert(
            DeletionEventEntity(
                mediaStoreId = entity.mediaStoreId,
                sourceId = entity.sourceId,
                eventType = DeletionEventType.RESTORED_FROM_ANDROID_TRASH,
                bytesReclaimed = 0L,
                occurredAtMillis = occurredAtMillis
            )
        )
    }
}

data class DetectedScreenshot(
    val mediaStoreId: Long,
    val contentUri: String,
    val displayName: String,
    val relativePath: String,
    val sizeBytes: Long,
    val dateAddedMillis: Long,
    val sourceId: String = DEFAULT_SCREENSHOT_SOURCE_ID
)

sealed interface DetectionResult {
    data class NewlyTracked(val entity: ScreenshotEntity) : DetectionResult
    data object AlreadyTracked : DetectionResult
}

sealed interface ExpiryEvaluationResult {
    data class MovedToDeletedQueue(val entity: ScreenshotEntity) : ExpiryEvaluationResult
    data class Rescheduled(val triggerAtMillis: Long) : ExpiryEvaluationResult
    data class Ignored(val reason: String) : ExpiryEvaluationResult
}

sealed interface RetryDecision {
    data class RetryScheduled(val retryCount: Int, val nextDelayMillis: Long) : RetryDecision
    data class Exhausted(val retryCount: Int) : RetryDecision
    data object NotFound : RetryDecision
}

/**
 * Single source of truth for ShotBin's screenshot lifecycle invariants:
 * 1. Deduplication by stable MediaStore ID.
 * 2. Kept screenshots are permanently immune to old/delayed timer jobs.
 * 3. 5-second popup timeout, manual popup dismissal, and manual notification dismissal ALL mark Kept.
 * 4. Expiry is persisted as an absolute timestamp anchored to presentation/detection time.
 * 5. Deleting an item or timer expiry moves it cleanly into ShotBin's internal Deleted queue (IN_APP_TRASH)
 *    with a 30-day retention window, without immediately removing the Gallery file.
 * 6. Restored items re-enter PENDING_DECISION with cleared timers and are immune to stale expiry jobs.
 * 7. Physical MediaStore deletion / Android Trash is only recorded as DELETED after Android confirms RESULT_OK.
 * 8. External deletions from Gallery/Files are reconciled cleanly without resurrecting deleted rows.
 */
class ScreenshotLifecycleEngine(
    private val store: ScreenshotStore,
    private val scheduler: ExpiryScheduler,
    private val notificationCleaner: NotificationCleaner,
    private val clock: ShotBinClock = SystemShotBinClock,
    private val eventLogger: DeletionEventLogger = NoOpDeletionEventLogger
) {

    companion object {
        const val POPUP_AUTO_KEEP_TIMEOUT_MILLIS: Long = 5_000L
        const val POPUP_ANCHOR_WINDOW_MILLIS: Long = 30_000L
        const val DEFAULT_TRASH_RETENTION_MILLIS: Long = 30L * 24L * 60L * 60L * 1000L
        const val MAX_DELETION_RETRIES: Int = 3
        private val RETRY_BACKOFF_MILLIS = longArrayOf(
            15L * 60L * 1000L,   // Retry 1: 15 minutes
            60L * 60L * 1000L,   // Retry 2: 1 hour
            180L * 60L * 1000L   // Retry 3: 3 hours
        )
    }

    val pendingScreenshots: Flow<List<ScreenshotEntity>> = store.observePending()
    val keptScreenshots: Flow<List<ScreenshotEntity>> = store.observeKept()
    val deletedScreenshots: Flow<List<ScreenshotEntity>> = store.observeDeleted()

    suspend fun onNewScreenshotDetected(
        candidate: DetectedScreenshot,
        popupPresentedAtMillis: Long? = null,
        queueForDecisionPopup: Boolean = false
    ): DetectionResult {
        if (candidate.contentUri.isNotBlank() && store.getByContentUri(candidate.contentUri) != null) {
            return DetectionResult.AlreadyTracked
        }
        val now = clock.nowMillis()
        val entity = ScreenshotEntity(
            mediaStoreId = candidate.mediaStoreId,
            contentUri = candidate.contentUri,
            displayName = candidate.displayName,
            relativePath = candidate.relativePath,
            sizeBytes = candidate.sizeBytes,
            dateAddedMillis = candidate.dateAddedMillis,
            detectedAtMillis = now,
            popupPresentedAtMillis = popupPresentedAtMillis ?: if (queueForDecisionPopup) null else now,
            lifecycleState = LifecycleState.PENDING_DECISION,
            updatedAtMillis = now,
            sourceId = candidate.sourceId,
            decisionQueueState = if (queueForDecisionPopup) DecisionQueueState.QUEUED else DecisionQueueState.NONE,
            decisionQueuedAtMillis = if (queueForDecisionPopup) now else null
        )
        val inserted = store.insertIfAbsent(entity)
        return if (inserted) {
            DetectionResult.NewlyTracked(entity)
        } else {
            DetectionResult.AlreadyTracked
        }
    }

    suspend fun onPopupTimeout(
        mediaStoreId: Long,
        timeoutBehaviour: PopupTimeoutBehaviour = PopupTimeoutBehaviour.KEEP,
        defaultTimerMillis: Long = TimerPresets.TWENTY_FOUR_HOURS_MILLIS
    ): ScreenshotEntity? = when (timeoutBehaviour) {
        PopupTimeoutBehaviour.KEEP -> markKept(mediaStoreId, clearNotification = false)
        PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER -> {
            val safeDuration = defaultTimerMillis.coerceAtLeast(TimerPresets.MIN_DURATION_MILLIS)
            assignTimer(
                mediaStoreId = mediaStoreId,
                durationMillis = safeDuration,
                isCustomOverride = false
            )
        }
    }

    suspend fun onPopupDismissed(mediaStoreId: Long): ScreenshotEntity? =
        markKept(mediaStoreId, clearNotification = false)

    suspend fun onNotificationDismissed(mediaStoreId: Long): ScreenshotEntity? =
        markKept(mediaStoreId, clearNotification = true)

    suspend fun markKept(
        mediaStoreId: Long,
        clearNotification: Boolean = true
    ): ScreenshotEntity? {
        val existing = store.getById(mediaStoreId) ?: return null
        if (existing.lifecycleState == LifecycleState.DELETED ||
            existing.lifecycleState == LifecycleState.REMOVED_EXTERNALLY
        ) {
            scheduler.cancelForItem(mediaStoreId)
            return existing
        }
        val now = clock.nowMillis()
        val updated = existing.copy(
            lifecycleState = LifecycleState.KEPT,
            timerDurationMillis = null,
            isCustomTimerOverride = false,
            expiresAtMillis = null,
            trashedAtMillis = null,
            purgeAtMillis = null,
            previousLifecycleState = null,
            deletionState = DeletionState.NONE,
            retryCount = 0,
            lastErrorMessage = null,
            updatedAtMillis = now,
            decisionQueueState = DecisionQueueState.COMPLETED
        )
        val updatedRows = store.update(updated)
        if (updatedRows <= 0) {
            return null
        }
        scheduler.cancelForItem(mediaStoreId)
        if (clearNotification) {
            notificationCleaner.dismissNotification(mediaStoreId)
        }
        return updated
    }

    suspend fun markKeptBulk(ids: Collection<Long>): Int {
        var count = 0
        for (id in ids) {
            if (markKept(id, clearNotification = true) != null) {
                count++
            }
        }
        return count
    }

    /**
     * Assigns a global default or per-screenshot timer override.
     * Uses [anchorOverrideMillis] when explicitly provided, [now] when [anchorToCurrentTime] is
     * true (in-app / notification actions), or a recent [ScreenshotEntity.popupPresentedAtMillis]
     * within [POPUP_ANCHOR_WINDOW_MILLIS] for live floating popup actions—never anchoring to stale
     * historical detection timestamps that would cause immediate expiration.
     */
    suspend fun assignTimer(
        mediaStoreId: Long,
        durationMillis: Long,
        isCustomOverride: Boolean,
        anchorOverrideMillis: Long? = null,
        anchorToCurrentTime: Boolean = false
    ): ScreenshotEntity? {
        val existing = store.getById(mediaStoreId) ?: return null
        if (existing.lifecycleState == LifecycleState.IN_APP_TRASH ||
            existing.lifecycleState == LifecycleState.DELETED ||
            existing.lifecycleState == LifecycleState.REMOVED_EXTERNALLY
        ) {
            return null
        }
        val safeDuration = durationMillis.coerceAtLeast(TimerPresets.MIN_DURATION_MILLIS)
        val now = clock.nowMillis()
        val anchor = when {
            anchorOverrideMillis != null -> anchorOverrideMillis
            anchorToCurrentTime -> now
            existing.lifecycleState == LifecycleState.PENDING_DECISION -> {
                val presentedAt = existing.popupPresentedAtMillis
                if (presentedAt != null &&
                    now >= presentedAt &&
                    now - presentedAt <= POPUP_ANCHOR_WINDOW_MILLIS &&
                    presentedAt + safeDuration > now
                ) {
                    presentedAt
                } else {
                    now
                }
            }
            else -> now
        }
        val expiresAt = anchor + safeDuration

        val updated = existing.copy(
            lifecycleState = LifecycleState.TIMED,
            timerDurationMillis = safeDuration,
            isCustomTimerOverride = isCustomOverride,
            expiresAtMillis = expiresAt,
            trashedAtMillis = null,
            purgeAtMillis = null,
            previousLifecycleState = null,
            deletionState = DeletionState.NONE,
            retryCount = 0,
            lastErrorMessage = null,
            updatedAtMillis = now,
            decisionQueueState = DecisionQueueState.COMPLETED
        )
        val updatedRows = store.update(updated)
        if (updatedRows <= 0) {
            return null
        }
        scheduler.scheduleExpiry(mediaStoreId, expiresAt)
        return updated
    }

    suspend fun assignTimerBulkDetailed(
        ids: Collection<Long>,
        durationMillis: Long,
        isCustomOverride: Boolean,
        anchorToCurrentTime: Boolean = true
    ): List<ScreenshotEntity> {
        val assigned = mutableListOf<ScreenshotEntity>()
        for (id in ids) {
            assignTimer(
                mediaStoreId = id,
                durationMillis = durationMillis,
                isCustomOverride = isCustomOverride,
                anchorToCurrentTime = anchorToCurrentTime
            )?.let(assigned::add)
        }
        return assigned
    }

    suspend fun assignTimerBulk(
        ids: Collection<Long>,
        durationMillis: Long,
        isCustomOverride: Boolean,
        anchorToCurrentTime: Boolean = true
    ): Int = assignTimerBulkDetailed(ids, durationMillis, isCustomOverride, anchorToCurrentTime).size

    /**
     * Cancels an active cleanup timer on a TIMED screenshot and returns it to PENDING_DECISION
     * ("Needs review") without modifying the media file on device.
     */
    suspend fun cancelTimer(mediaStoreId: Long): ScreenshotEntity? {
        val existing = store.getById(mediaStoreId) ?: return null
        if (existing.lifecycleState != LifecycleState.TIMED) {
            return null
        }
        val now = clock.nowMillis()
        val updated = existing.copy(
            lifecycleState = LifecycleState.PENDING_DECISION,
            timerDurationMillis = null,
            isCustomTimerOverride = false,
            expiresAtMillis = null,
            deletionState = DeletionState.NONE,
            retryCount = 0,
            lastErrorMessage = null,
            updatedAtMillis = now
        )
        if (store.update(updated) <= 0) {
            return null
        }
        scheduler.cancelForItem(mediaStoreId)
        notificationCleaner.dismissNotification(mediaStoreId)
        return updated
    }

    /**
     * Stages a screenshot into ShotBin's internal Deleted queue (IN_APP_TRASH) with a 30-day
     * retention window without touching the physical file in Gallery.
     */
    suspend fun moveToInAppTrash(
        mediaStoreId: Long,
        retentionMillis: Long = DEFAULT_TRASH_RETENTION_MILLIS
    ): ScreenshotEntity? {
        val existing = store.getById(mediaStoreId) ?: return null
        if (existing.lifecycleState == LifecycleState.DELETED ||
            existing.lifecycleState == LifecycleState.REMOVED_EXTERNALLY
        ) {
            scheduler.cancelForItem(mediaStoreId)
            return null
        }
        if (existing.lifecycleState == LifecycleState.IN_APP_TRASH) {
            scheduler.cancelForItem(mediaStoreId)
            notificationCleaner.dismissNotification(mediaStoreId)
            return existing
        }

        val now = clock.nowMillis()
        val trashedAt = existing.trashedAtMillis ?: now
        val purgeAt = existing.purgeAtMillis?.takeIf { it > now }
            ?: (trashedAt + retentionMillis.coerceAtLeast(TimerPresets.MIN_DURATION_MILLIS))
        val updated = existing.copy(
            previousLifecycleState = existing.lifecycleState,
            lifecycleState = LifecycleState.IN_APP_TRASH,
            timerDurationMillis = null,
            isCustomTimerOverride = false,
            expiresAtMillis = null,
            trashedAtMillis = trashedAt,
            purgeAtMillis = purgeAt,
            deletionState = DeletionState.NONE,
            retryCount = 0,
            lastErrorMessage = null,
            updatedAtMillis = now,
            decisionQueueState = DecisionQueueState.COMPLETED
        )
        if (store.update(updated) <= 0) {
            return null
        }
        scheduler.cancelForItem(mediaStoreId)
        notificationCleaner.dismissNotification(mediaStoreId)
        return updated
    }

    suspend fun moveToInAppTrashBulk(
        ids: Collection<Long>,
        retentionMillis: Long = DEFAULT_TRASH_RETENTION_MILLIS
    ): List<ScreenshotEntity> =
        ids.mapNotNull { moveToInAppTrash(it, retentionMillis) }

    /**
     * Restores an item from ShotBin's internal Deleted queue back into PENDING_DECISION
     * with cleared timers and retention metadata so stale expiry jobs never re-trigger.
     */
    suspend fun restoreFromInAppTrash(mediaStoreId: Long): ScreenshotEntity? {
        val existing = store.getById(mediaStoreId) ?: return null
        if (existing.lifecycleState != LifecycleState.IN_APP_TRASH) {
            return null
        }
        val now = clock.nowMillis()
        val restored = existing.copy(
            lifecycleState = LifecycleState.PENDING_DECISION,
            timerDurationMillis = null,
            isCustomTimerOverride = false,
            expiresAtMillis = null,
            trashedAtMillis = null,
            purgeAtMillis = null,
            previousLifecycleState = null,
            deletionState = DeletionState.NONE,
            retryCount = 0,
            lastErrorMessage = null,
            updatedAtMillis = now
        )
        if (store.update(restored) <= 0) {
            return null
        }
        scheduler.cancelForItem(mediaStoreId)
        return restored
    }

    suspend fun restoreFromInAppTrashBulk(ids: Collection<Long>): List<ScreenshotEntity> =
        ids.mapNotNull { restoreFromInAppTrash(it) }

    /**
     * Evaluates a scheduled expiry job.
     * - Strictly guarantees KEPT and restored PENDING_DECISION items are immune to stale jobs.
     * - When TIMED expires, moves silently into ShotBin's internal Deleted queue (IN_APP_TRASH).
     */
    suspend fun evaluateExpiry(mediaStoreId: Long): ExpiryEvaluationResult {
        val existing = store.getById(mediaStoreId)
            ?: return ExpiryEvaluationResult.Ignored("Item not found")

        if (existing.lifecycleState == LifecycleState.KEPT) {
            scheduler.cancelForItem(mediaStoreId)
            return ExpiryEvaluationResult.Ignored("Screenshot is permanently Kept")
        }
        if (existing.lifecycleState != LifecycleState.TIMED) {
            scheduler.cancelForItem(mediaStoreId)
            return ExpiryEvaluationResult.Ignored("State is ${existing.lifecycleState}, not TIMED")
        }

        val expiresAt = existing.expiresAtMillis
            ?: return ExpiryEvaluationResult.Ignored("No expiry timestamp set")

        val now = clock.nowMillis()
        if (expiresAt > now) {
            scheduler.scheduleExpiry(mediaStoreId, expiresAt)
            return ExpiryEvaluationResult.Rescheduled(expiresAt)
        }

        val trashed = existing.copy(
            previousLifecycleState = LifecycleState.TIMED,
            lifecycleState = LifecycleState.IN_APP_TRASH,
            timerDurationMillis = null,
            isCustomTimerOverride = false,
            expiresAtMillis = null,
            trashedAtMillis = now,
            purgeAtMillis = now + DEFAULT_TRASH_RETENTION_MILLIS,
            deletionState = DeletionState.NONE,
            retryCount = 0,
            lastErrorMessage = null,
            updatedAtMillis = now,
            decisionQueueState = DecisionQueueState.COMPLETED
        )
        store.update(trashed)
        scheduler.cancelForItem(mediaStoreId)
        notificationCleaner.dismissNotification(mediaStoreId)
        return ExpiryEvaluationResult.MovedToDeletedQueue(trashed)
    }

    /**
     * Re-evaluates all persisted TIMED items after process restart, reboot, or app foreground.
     */
    suspend fun reconcileTimers(): List<ScreenshotEntity> {
        val timedItems = store.getAllTimed()
        val newlyTrashed = mutableListOf<ScreenshotEntity>()
        val now = clock.nowMillis()
        for (item in timedItems) {
            val expiresAt = item.expiresAtMillis ?: continue
            if (expiresAt <= now) {
                when (val result = evaluateExpiry(item.mediaStoreId)) {
                    is ExpiryEvaluationResult.MovedToDeletedQueue -> newlyTrashed.add(result.entity)
                    else -> Unit
                }
            } else {
                scheduler.scheduleExpiry(item.mediaStoreId, expiresAt)
            }
        }
        return newlyTrashed
    }

    /**
     * Marks IN_APP_TRASH items whose 30-day retention deadline elapsed as awaiting final user
     * confirmation, returning only items that newly crossed into AWAITING_CONFIRMATION so the UI
     * or WorkManager can emit at most one batch notification.
     */
    suspend fun reconcileRetentionDeadlines(): List<ScreenshotEntity> {
        val now = clock.nowMillis()
        val trashedItems = store.getAllInAppTrash()
        val newlyDue = mutableListOf<ScreenshotEntity>()
        for (item in trashedItems) {
            val purgeAt = item.purgeAtMillis ?: continue
            if (purgeAt <= now && item.deletionState == DeletionState.NONE) {
                val updated = item.copy(
                    deletionState = DeletionState.AWAITING_CONFIRMATION,
                    updatedAtMillis = now
                )
                store.update(updated)
                newlyDue.add(updated)
            }
        }
        return newlyDue
    }

    suspend fun recordDeletionConfirmed(
        mediaStoreId: Long,
        trashedRecoverable: Boolean
    ): ScreenshotEntity? {
        val existing = store.getById(mediaStoreId) ?: return null
        val now = clock.nowMillis()
        val updated = existing.copy(
            lifecycleState = LifecycleState.DELETED,
            deletionState = if (trashedRecoverable) {
                DeletionState.TRASHED_RECOVERABLE
            } else {
                DeletionState.NONE
            },
            trashedAtMillis = if (trashedRecoverable) {
                existing.trashedAtMillis ?: now
            } else {
                null
            },
            purgeAtMillis = if (trashedRecoverable) {
                existing.purgeAtMillis ?: (now + DEFAULT_TRASH_RETENTION_MILLIS)
            } else {
                null
            },
            expiresAtMillis = null,
            timerDurationMillis = null,
            lastErrorMessage = null,
            updatedAtMillis = now,
            decisionQueueState = DecisionQueueState.COMPLETED
        )
        store.update(updated)
        if (trashedRecoverable) {
            eventLogger.recordMovedToAndroidTrash(updated, now)
        } else {
            eventLogger.recordPermanentlyDeleted(
                entity = updated,
                confirmedBytesReclaimed = existing.sizeBytes.coerceAtLeast(0L),
                occurredAtMillis = now
            )
        }
        scheduler.cancelForItem(mediaStoreId)
        notificationCleaner.dismissNotification(mediaStoreId)
        return updated
    }

    suspend fun recordDeletionConfirmedBulk(
        ids: Collection<Long>,
        trashedRecoverable: Boolean
    ): List<ScreenshotEntity> {
        return ids.mapNotNull { recordDeletionConfirmed(it, trashedRecoverable) }
    }

    /**
     * Restores screenshots that were moved from ShotBin's internal Deleted queue (IN_APP_TRASH)
     * into Android Trash back into ShotBin's internal queue (IN_APP_TRASH) after Android
     * confirms untrash, preserving original ShotBin retention metadata and previousLifecycleState.
     */
    suspend fun recordUndoFromTrash(ids: Collection<Long>): Int {
        var restored = 0
        val now = clock.nowMillis()
        for (id in ids) {
            val existing = store.getById(id) ?: continue
            val preservedTrashedAt = existing.trashedAtMillis ?: now
            val preservedPurgeAt = existing.purgeAtMillis
                ?: (preservedTrashedAt + DEFAULT_TRASH_RETENTION_MILLIS)
            val updated = existing.copy(
                lifecycleState = LifecycleState.IN_APP_TRASH,
                timerDurationMillis = null,
                isCustomTimerOverride = false,
                expiresAtMillis = null,
                trashedAtMillis = preservedTrashedAt,
                purgeAtMillis = preservedPurgeAt,
                previousLifecycleState = existing.previousLifecycleState ?: LifecycleState.PENDING_DECISION,
                deletionState = DeletionState.NONE,
                retryCount = 0,
                lastErrorMessage = null,
                updatedAtMillis = now
            )
            store.update(updated)
            eventLogger.recordRestoredFromAndroidTrash(updated, now)
            scheduler.cancelForItem(id)
            restored++
        }
        return restored
    }

    /**
     * Restores Android Trash-recovered screenshots back to PENDING_DECISION after Android
     * confirms untrash from the Deleted tab.
     */
    suspend fun recordAndroidTrashRestoredToPending(ids: Collection<Long>): Int {
        var restored = 0
        val now = clock.nowMillis()
        for (id in ids) {
            val existing = store.getById(id) ?: continue
            if (existing.lifecycleState != LifecycleState.DELETED ||
                existing.deletionState != DeletionState.TRASHED_RECOVERABLE
            ) {
                continue
            }
            val updated = existing.copy(
                lifecycleState = LifecycleState.PENDING_DECISION,
                timerDurationMillis = null,
                isCustomTimerOverride = false,
                expiresAtMillis = null,
                trashedAtMillis = null,
                purgeAtMillis = null,
                previousLifecycleState = null,
                deletionState = DeletionState.NONE,
                retryCount = 0,
                lastErrorMessage = null,
                updatedAtMillis = now
            )
            store.update(updated)
            eventLogger.recordRestoredFromAndroidTrash(updated, now)
            scheduler.cancelForItem(id)
            restored++
        }
        return restored
    }

    suspend fun recordDeletionCancelledByUser(mediaStoreId: Long): ScreenshotEntity? {
        val existing = store.getById(mediaStoreId) ?: return null
        val now = clock.nowMillis()
        val safeState = when (existing.lifecycleState) {
            LifecycleState.EXPIRED -> LifecycleState.IN_APP_TRASH
            else -> existing.lifecycleState
        }
        val updated = existing.copy(
            lifecycleState = safeState,
            deletionState = if (safeState == LifecycleState.DELETED) {
                existing.deletionState
            } else {
                DeletionState.CANCELLED_BY_USER
            },
            lastErrorMessage = "Confirmation cancelled — item unchanged",
            updatedAtMillis = now
        )
        store.update(updated)
        return updated
    }

    suspend fun recordDeletionFailure(
        mediaStoreId: Long,
        errorMessage: String
    ): RetryDecision {
        val existing = store.getById(mediaStoreId) ?: return RetryDecision.NotFound
        val nextRetryCount = existing.retryCount + 1
        val now = clock.nowMillis()
        return if (nextRetryCount <= MAX_DELETION_RETRIES) {
            val backoff = RETRY_BACKOFF_MILLIS[(nextRetryCount - 1).coerceIn(0, RETRY_BACKOFF_MILLIS.lastIndex)]
            val updated = existing.copy(
                lifecycleState = if (existing.lifecycleState == LifecycleState.EXPIRED) {
                    LifecycleState.IN_APP_TRASH
                } else {
                    existing.lifecycleState
                },
                deletionState = DeletionState.FAILED_RETRYING,
                retryCount = nextRetryCount,
                lastErrorMessage = errorMessage,
                updatedAtMillis = now
            )
            store.update(updated)
            RetryDecision.RetryScheduled(nextRetryCount, backoff)
        } else {
            val updated = existing.copy(
                lifecycleState = if (existing.lifecycleState == LifecycleState.EXPIRED) {
                    LifecycleState.IN_APP_TRASH
                } else {
                    existing.lifecycleState
                },
                deletionState = DeletionState.FAILED_PERMANENT,
                retryCount = nextRetryCount,
                lastErrorMessage = errorMessage,
                updatedAtMillis = now
            )
            store.update(updated)
            scheduler.cancelForItem(mediaStoreId)
            RetryDecision.Exhausted(nextRetryCount)
        }
    }

    /**
     * Reconciles screenshots deleted externally (e.g., via Gallery or Files app)
     * so ShotBin never shows stale items indefinitely.
     */
    suspend fun reconcileExternalDeletions(existingMediaStoreIds: Set<Long>): Int {
        val activeItems = store.getAllActive()
        val now = clock.nowMillis()
        var removedCount = 0
        for (item in activeItems) {
            // Skip negative IDs (e.g., manual Photo Picker imports or local test previews).
            if (item.mediaStoreId <= 0L) continue
            if (item.mediaStoreId !in existingMediaStoreIds) {
                val updated = item.copy(
                    lifecycleState = LifecycleState.REMOVED_EXTERNALLY,
                    expiresAtMillis = null,
                    trashedAtMillis = null,
                    purgeAtMillis = null,
                    deletionState = DeletionState.NONE,
                    updatedAtMillis = now,
                    decisionQueueState = DecisionQueueState.COMPLETED
                )
                store.update(updated)
                scheduler.cancelForItem(item.mediaStoreId)
                notificationCleaner.dismissNotification(item.mediaStoreId)
                removedCount++
            }
        }
        return removedCount
    }
}
