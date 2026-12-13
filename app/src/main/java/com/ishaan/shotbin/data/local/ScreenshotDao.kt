package com.ishaan.shotbin.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class SourceItemCount(
    val sourceId: String,
    val itemCount: Int
)

@Dao
interface ScreenshotDao {

    @Query(
        """
        SELECT * FROM screenshots
        WHERE lifecycleState IN ('PENDING_DECISION', 'TIMED')
        ORDER BY COALESCE(expiresAtMillis, 9223372036854775807) ASC, detectedAtMillis DESC
        """
    )
    fun observePending(): Flow<List<ScreenshotEntity>>

    @Query(
        """
        SELECT * FROM screenshots
        WHERE lifecycleState = 'KEPT'
        ORDER BY updatedAtMillis DESC
        """
    )
    fun observeKept(): Flow<List<ScreenshotEntity>>

    @Query(
        """
        SELECT * FROM screenshots
        WHERE lifecycleState = 'IN_APP_TRASH'
           OR (lifecycleState = 'DELETED' AND deletionState = 'TRASHED_RECOVERABLE')
        ORDER BY COALESCE(trashedAtMillis, updatedAtMillis) DESC
        """
    )
    fun observeDeleted(): Flow<List<ScreenshotEntity>>

    @Query(
        """
        SELECT sourceId, COUNT(*) AS itemCount FROM screenshots
        WHERE lifecycleState IN ('PENDING_DECISION', 'TIMED', 'KEPT', 'IN_APP_TRASH')
        GROUP BY sourceId
        """
    )
    fun observeActiveSourceCounts(): Flow<List<SourceItemCount>>

    @Query("SELECT * FROM screenshots WHERE mediaStoreId = :mediaStoreId LIMIT 1")
    suspend fun getById(mediaStoreId: Long): ScreenshotEntity?

    @Query("SELECT * FROM screenshots WHERE mediaStoreId IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<ScreenshotEntity>

    @Query("SELECT * FROM screenshots WHERE contentUri = :contentUri LIMIT 1")
    suspend fun getByContentUri(contentUri: String): ScreenshotEntity?

    @Query("SELECT * FROM screenshots WHERE lifecycleState = 'TIMED'")
    suspend fun getAllTimed(): List<ScreenshotEntity>

    @Query("SELECT * FROM screenshots WHERE lifecycleState = 'IN_APP_TRASH'")
    suspend fun getAllInAppTrash(): List<ScreenshotEntity>

    @Query(
        """
        SELECT * FROM screenshots
        WHERE lifecycleState IN ('PENDING_DECISION', 'TIMED', 'KEPT', 'IN_APP_TRASH', 'EXPIRED')
        """
    )
    suspend fun getAllActive(): List<ScreenshotEntity>

    @Query(
        """
        SELECT * FROM screenshots
        WHERE lifecycleState = 'PENDING_DECISION'
          AND decisionQueueState = 'QUEUED'
        ORDER BY COALESCE(decisionQueuedAtMillis, detectedAtMillis) ASC, dateAddedMillis ASC, mediaStoreId ASC
        LIMIT 1
        """
    )
    suspend fun getNextQueuedDecision(): ScreenshotEntity?

    @Query(
        """
        SELECT COUNT(*) FROM screenshots
        WHERE lifecycleState = 'PENDING_DECISION'
          AND decisionQueueState IN ('QUEUED', 'PRESENTING')
        """
    )
    suspend fun countPendingDecisionQueue(): Int

    @Query(
        """
        SELECT COUNT(*) FROM screenshots
        WHERE lifecycleState = 'PENDING_DECISION'
          AND decisionQueueState IN ('QUEUED', 'PRESENTING')
        """
    )
    fun observePendingDecisionQueueCount(): Flow<Int>

    @Query(
        """
        UPDATE screenshots
        SET decisionQueueState = 'QUEUED'
        WHERE lifecycleState = 'PENDING_DECISION'
          AND decisionQueueState = 'PRESENTING'
        """
    )
    suspend fun requeueStalePresentingDecisions(): Int

    @Query(
        """
        UPDATE screenshots
        SET decisionQueueState = 'COMPLETED'
        WHERE lifecycleState != 'PENDING_DECISION'
          AND decisionQueueState IN ('QUEUED', 'PRESENTING')
        """
    )
    suspend fun clearDecidedItemsFromQueue(): Int

    @Query(
        """
        UPDATE screenshots
        SET decisionQueueState = :queueState,
            decisionQueuedAtMillis = COALESCE(decisionQueuedAtMillis, :queuedAtMillis)
        WHERE mediaStoreId = :mediaStoreId
          AND lifecycleState = 'PENDING_DECISION'
          AND decisionQueueState IN ('NONE', 'QUEUED')
        """
    )
    suspend fun updateDecisionQueueState(
        mediaStoreId: Long,
        queueState: DecisionQueueState,
        queuedAtMillis: Long?
    ): Int

    @Query(
        """
        UPDATE screenshots
        SET decisionQueueState = 'QUEUED',
            decisionQueuedAtMillis = COALESCE(decisionQueuedAtMillis, :queuedAtMillis)
        WHERE mediaStoreId = :mediaStoreId
          AND lifecycleState = 'PENDING_DECISION'
          AND decisionQueueState = 'NONE'
        """
    )
    suspend fun enqueueIfNotQueued(
        mediaStoreId: Long,
        queuedAtMillis: Long
    ): Int

    @Query(
        """
        UPDATE screenshots
        SET decisionQueueState = 'PRESENTING',
            popupPresentedAtMillis = :presentedAtMillis
        WHERE mediaStoreId = :mediaStoreId
          AND lifecycleState = 'PENDING_DECISION'
          AND decisionQueueState = 'QUEUED'
        """
    )
    suspend fun markDecisionPresenting(
        mediaStoreId: Long,
        presentedAtMillis: Long
    ): Int

    @Query(
        """
        UPDATE screenshots
        SET decisionQueueState = 'NONE'
        WHERE mediaStoreId = :mediaStoreId
          AND lifecycleState = 'PENDING_DECISION'
          AND decisionQueueState IN ('QUEUED', 'PRESENTING')
        """
    )
    suspend fun resetQueueStateToNone(mediaStoreId: Long): Int

    @Query(
        """
        UPDATE screenshots
        SET decisionQueueState = 'COMPLETED'
        WHERE mediaStoreId = :mediaStoreId
        """
    )
    suspend fun markDecisionCompleted(mediaStoreId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entity: ScreenshotEntity): Long

    @Update
    suspend fun update(entity: ScreenshotEntity): Int

    @Query("DELETE FROM screenshots WHERE mediaStoreId = :mediaStoreId")
    suspend fun deleteRowById(mediaStoreId: Long)
}
