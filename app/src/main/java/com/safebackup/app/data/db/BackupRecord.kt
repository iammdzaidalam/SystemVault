package com.safebackup.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Entity(tableName = "backup_records")
@Serializable
data class BackupRecord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val timestamp: Long,
    val deviceModel: String,
    val androidVersion: String,
    val privilegeLevel: String,
    val dataTypesIncluded: String,
    val archivePath: String,
    val archiveSizeBytes: Long,
    val sha256Checksum: String,
    val isUploadedToRemote: Boolean = false,
    val remoteUrl: String? = null,
    val status: String
)
