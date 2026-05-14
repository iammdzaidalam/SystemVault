package com.safebackup.app.feature.backup.domain

import kotlinx.serialization.Serializable

@Serializable
data class BackupConfig(
    val includeContacts: Boolean = true,
    val includeSms: Boolean = true,
    val includeCallLogs: Boolean = true,
    val includeCalendar: Boolean = true,
    val includeAppsList: Boolean = true,
    val includeSystem: Boolean = false,
    val includeBoot: Boolean = false,
    val uploadToRemote: Boolean = false,
    val privilegeLevel: String = "STOCK"
)

data class BackupResult(
    val success: Boolean,
    val backupRecordId: Long? = null,
    val archivePath: String? = null,
    val archiveSizeBytes: Long = 0,
    val dataTypeCounts: Map<String, Int> = emptyMap(),
    val errors: List<String> = emptyList(),
    val durationMs: Long = 0
)

data class BackupProgress(
    val currentStep: String,
    val overallProgress: Float
)

@Serializable
data class BackupManifest(
    val timestamp: Long,
    val deviceModel: String,
    val androidVersion: String,
    val privilegeLevel: String,
    val dataTypesIncluded: List<String>,
    val itemCounts: Map<String, Int>,
    val partitionsIncluded: List<String> = emptyList()
)
