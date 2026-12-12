package com.ishaan.shotbin.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface VolumeCheckpointDao {
    @Query("SELECT * FROM volume_checkpoints WHERE volumeName = :volumeName LIMIT 1")
    suspend fun getByVolume(volumeName: String): VolumeCheckpointEntity?

    @Query("SELECT * FROM volume_checkpoints")
    suspend fun getAll(): List<VolumeCheckpointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(checkpoint: VolumeCheckpointEntity)
}
