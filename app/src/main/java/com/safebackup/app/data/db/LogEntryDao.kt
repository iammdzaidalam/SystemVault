package com.safebackup.app.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface LogEntryDao {
    @Query("SELECT * FROM logs ORDER BY timestamp DESC")
    fun getAll(): Flow<List<LogEntry>>

    @Query("SELECT * FROM logs WHERE sessionId = :sessionId ORDER BY timestamp DESC")
    fun getBySession(sessionId: String): Flow<List<LogEntry>>

    @Query("SELECT * FROM logs WHERE operation = :operation ORDER BY timestamp DESC")
    fun getByOperation(operation: String): Flow<List<LogEntry>>

    @Query("SELECT * FROM logs WHERE status = :status ORDER BY timestamp DESC")
    fun getByStatus(status: String): Flow<List<LogEntry>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: LogEntry): Long

    @Query("DELETE FROM logs")
    suspend fun deleteAll()

    @Query("SELECT * FROM logs ORDER BY timestamp DESC")
    suspend fun getAllAsList(): List<LogEntry>
}
