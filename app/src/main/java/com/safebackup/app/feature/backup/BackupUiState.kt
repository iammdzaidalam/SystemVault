package com.safebackup.app.feature.backup

import com.safebackup.app.core.device.PrivilegeLevel
import com.safebackup.app.data.db.BackupRecord
import com.safebackup.app.feature.backup.domain.BackupConfig
import com.safebackup.app.feature.backup.domain.BackupProgress
import com.safebackup.app.feature.backup.domain.BackupResult

data class BackupUiState(
    val privilegeLevel: PrivilegeLevel = PrivilegeLevel.STOCK,
    val config: BackupConfig = BackupConfig(),
    val isRunning: Boolean = false,
    val progress: BackupProgress? = null,
    val lastResult: BackupResult? = null,
    val isEncryptionConfigured: Boolean = false,
    val recentBackups: List<BackupRecord> = emptyList(),
    val errorMessage: String? = null,
    val isUploading: Boolean = false
)
