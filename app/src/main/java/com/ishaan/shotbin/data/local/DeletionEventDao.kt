package com.ishaan.shotbin.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DeletionEventDao {

    @Query("SELECT * FROM deletion_events ORDER BY occurredAtMillis ASC, id ASC")
    fun observeAll(): Flow<List<DeletionEventEntity>>

    @Query("SELECT * FROM deletion_events ORDER BY occurredAtMillis ASC, id ASC")
    suspend fun getAll(): List<DeletionEventEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(event: DeletionEventEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(events: List<DeletionEventEntity>)
}
