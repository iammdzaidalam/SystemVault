package com.safebackup.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Entity(tableName = "logs")
@Serializable
data class LogEntry(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val sessionId: String,
    val timestamp: Long,
    val operation: String,
    val dataType: String? = null,
    val status: String,
    val itemCount: Int? = null,
    val errorCount: Int? = null,
    val durationMs: Long? = null,
    val detail: String? = null,
    val stackTrace: String? = null
)
