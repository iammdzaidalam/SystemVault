package com.safebackup.app.feature.restore

import com.safebackup.app.data.db.BackupRecord
import com.safebackup.app.data.remote.RemoteBackup
import com.safebackup.app.feature.restore.domain.PreRestorePreview
import com.safebackup.app.feature.restore.domain.RestoreConfig
import com.safebackup.app.feature.restore.domain.RestoreProgress
import com.safebackup.app.feature.restore.domain.RestoreResult

data class RestoreUiState(
    val availableBackups: List<BackupRecord> = emptyList(),
    val remoteBackups: List<RemoteBackup> = emptyList(),
    val selectedBackup: BackupRecord? = null,
    val isRunning: Boolean = false,
    val progress: RestoreProgress? = null,
    val result: RestoreResult? = null,
    val preview: PreRestorePreview? = null,
    val restoreConfig: RestoreConfig = RestoreConfig(),
    val errorMessage: String? = null,
    val isRefreshingRemote: Boolean = false
)
