package com.safebackup.app.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface BackupRecordDao {
    @Query("SELECT * FROM backup_records ORDER BY timestamp DESC")
    fun getAll(): Flow<List<BackupRecord>>

    @Query("SELECT * FROM backup_records WHERE id = :id")
    suspend fun getById(id: Long): BackupRecord?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: BackupRecord): Long

    @Update
    suspend fun update(record: BackupRecord)

    @Delete
    suspend fun delete(record: BackupRecord)

    @Query("SELECT * FROM backup_records ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatest(): BackupRecord?
}
