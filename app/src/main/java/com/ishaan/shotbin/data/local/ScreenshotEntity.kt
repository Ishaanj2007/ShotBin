package com.ishaan.shotbin.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

const val DEFAULT_SCREENSHOT_SOURCE_ID = "default_screenshots"

enum class LifecycleState {
    /** Newly detected screenshot awaiting a user decision (e.g. popup open or notification fallback). */
    PENDING_DECISION,
    /** Screenshot has an active absolute expiry timestamp scheduled. */
    TIMED,
    /** Screenshot is permanently preserved; no timer may ever delete it. */
    KEPT,
    /** Staged inside ShotBin's internal Deleted queue (physical file still in Gallery until cleared). */
    IN_APP_TRASH,
    /** Legacy v1 DB state migrated to IN_APP_TRASH in Room v2; never exposed in UI navigation. */
    EXPIRED,
    /** Confirmed moved to Android Trash (TRASHED_RECOVERABLE) or permanently deleted (NONE). */
    DELETED,
    /** Removed outside ShotBin (e.g. from Gallery or Files app) and reconciled. */
    REMOVED_EXTERNALLY
}

enum class DeletionState {
    NONE,
    AWAITING_CONFIRMATION,
    TRASHED_RECOVERABLE,
    FAILED_RETRYING,
    FAILED_PERMANENT,
    CANCELLED_BY_USER
}

enum class DeletionEventType {
    /** Confirmed moved to Android Trash via MediaStore.createTrashRequest. Never reclaims storage. */
    MOVED_TO_ANDROID_TRASH,
    /** Confirmed permanently removed from device storage. Reclaims confirmed file bytes. */
    PERMANENTLY_DELETED,
    /** Confirmed restored out of Android Trash via untrash consent. */
    RESTORED_FROM_ANDROID_TRASH
}

enum class DecisionQueueState {
    /** Not queued for the live floating decision popup (e.g. historical scan or already handled). */
    NONE,
    /** Newly captured screenshot persisted in FIFO order awaiting popup presentation. */
    QUEUED,
    /** Currently being presented in the floating decision popup. */
    PRESENTING,
    /** Decision completed or handed off to notification fallback; never re-queued. */
    COMPLETED
}

@Entity(
    tableName = "screenshots",
    indices = [
        Index(value = ["sourceId"]),
        Index(value = ["decisionQueueState"]),
        Index(value = ["volumeName", "mediaStoreId"], unique = true)
    ]
)
data class ScreenshotEntity(
    @PrimaryKey
    val mediaStoreId: Long,
    val volumeName: String = "external_primary",
    val contentUri: String,
    val displayName: String,
    val relativePath: String,
    val sizeBytes: Long = 0L,
    val dateAddedMillis: Long,
    val detectedAtMillis: Long,
    val popupPresentedAtMillis: Long? = null,
    val lifecycleState: LifecycleState = LifecycleState.PENDING_DECISION,
    val timerDurationMillis: Long? = null,
    val isCustomTimerOverride: Boolean = false,
    val expiresAtMillis: Long? = null,
    val trashedAtMillis: Long? = null,
    val purgeAtMillis: Long? = null,
    val previousLifecycleState: LifecycleState? = null,
    val deletionState: DeletionState = DeletionState.NONE,
    val retryCount: Int = 0,
    val lastErrorMessage: String? = null,
    val updatedAtMillis: Long = detectedAtMillis,
    val sourceId: String = DEFAULT_SCREENSHOT_SOURCE_ID,
    val decisionQueueState: DecisionQueueState = DecisionQueueState.NONE,
    val decisionQueuedAtMillis: Long? = null
)

@Entity(tableName = "folder_sources")
data class FolderSourceEntity(
    @PrimaryKey
    val sourceId: String,
    val treeUri: String,
    val displayName: String,
    val relativePathHint: String,
    val addedAtMillis: Long,
    val lastScannedAtMillis: Long? = null,
    val hasAccess: Boolean = true
)

@Entity(
    tableName = "deletion_events",
    indices = [
        Index(value = ["occurredAtMillis"]),
        Index(value = ["mediaStoreId"])
    ]
)
data class DeletionEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val mediaStoreId: Long,
    val sourceId: String = DEFAULT_SCREENSHOT_SOURCE_ID,
    val eventType: DeletionEventType,
    val bytesReclaimed: Long = 0L,
    val occurredAtMillis: Long
)

@Entity(tableName = "volume_checkpoints")
data class VolumeCheckpointEntity(
    @PrimaryKey
    val volumeName: String,
    val mediaStoreVersion: String,
    val lastGeneration: Long,
    val updatedAtMillis: Long
)

class ShotBinTypeConverters {
    @TypeConverter
    fun fromLifecycleState(state: LifecycleState): String = state.name

    @TypeConverter
    fun toLifecycleState(value: String): LifecycleState =
        runCatching { LifecycleState.valueOf(value) }.getOrDefault(LifecycleState.PENDING_DECISION)

    @TypeConverter
    fun fromDeletionState(state: DeletionState): String = state.name

    @TypeConverter
    fun toDeletionState(value: String): DeletionState =
        runCatching { DeletionState.valueOf(value) }.getOrDefault(DeletionState.NONE)

    @TypeConverter
    fun fromDeletionEventType(type: DeletionEventType): String = type.name

    @TypeConverter
    fun toDeletionEventType(value: String): DeletionEventType =
        runCatching { DeletionEventType.valueOf(value) }
            .getOrDefault(DeletionEventType.MOVED_TO_ANDROID_TRASH)

    @TypeConverter
    fun fromDecisionQueueState(state: DecisionQueueState): String = state.name

    @TypeConverter
    fun toDecisionQueueState(value: String): DecisionQueueState =
        runCatching { DecisionQueueState.valueOf(value) }.getOrDefault(DecisionQueueState.NONE)
}
