package com.safebackup.app.feature.restore.domain

import com.safebackup.app.data.contentprovider.WriteResult
import kotlinx.serialization.Serializable

@Serializable
data class RestoreConfig(
    val restoreContacts: Boolean = true,
    val restoreSms: Boolean = true,
    val restoreCallLogs: Boolean = true,
    val restoreCalendar: Boolean = true,
    val restoreApps: Boolean = true
)

data class RestoreResult(
    val success: Boolean,
    val writeResults: Map<String, WriteResult> = emptyMap(),
    val errors: List<String> = emptyList(),
    val durationMs: Long = 0
)

data class RestoreProgress(
    val currentStep: String,
    val overallProgress: Float
)

data class PreRestorePreview(
    val backupDate: String,
    val backupDevice: String,
    val isCompatibleDevice: Boolean,
    val availableDataTypes: Map<String, Int>
)
