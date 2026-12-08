package com.ishaan.shotbin.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderSourceDao {

    @Query("SELECT * FROM folder_sources ORDER BY addedAtMillis DESC")
    fun observeAll(): Flow<List<FolderSourceEntity>>

    @Query("SELECT * FROM folder_sources ORDER BY addedAtMillis DESC")
    suspend fun getAll(): List<FolderSourceEntity>

    @Query("SELECT * FROM folder_sources WHERE sourceId = :sourceId LIMIT 1")
    suspend fun getById(sourceId: String): FolderSourceEntity?

    @Query("SELECT * FROM folder_sources WHERE treeUri = :treeUri LIMIT 1")
    suspend fun getByTreeUri(treeUri: String): FolderSourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(source: FolderSourceEntity)

    @Query("UPDATE folder_sources SET hasAccess = :hasAccess WHERE sourceId = :sourceId")
    suspend fun updateAccess(sourceId: String, hasAccess: Boolean)

    @Query("UPDATE folder_sources SET lastScannedAtMillis = :scannedAt, hasAccess = :hasAccess WHERE sourceId = :sourceId")
    suspend fun updateScanStatus(sourceId: String, scannedAt: Long, hasAccess: Boolean)

    @Query("DELETE FROM folder_sources WHERE sourceId = :sourceId")
    suspend fun deleteById(sourceId: String)
}
