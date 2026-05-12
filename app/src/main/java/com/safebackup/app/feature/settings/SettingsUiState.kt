package com.safebackup.app.feature.settings

import com.safebackup.app.core.storage.AutoBackupInterval

data class SettingsUiState(
    val remoteServerUrl: String = "",
    val remoteApiKey: String = "",
    val isRemoteSyncEnabled: Boolean = false,
    val autoBackupInterval: AutoBackupInterval = AutoBackupInterval.OFF,
    val isEncryptionConfigured: Boolean = false,
    val isTestingConnection: Boolean = false,
    val connectionStatus: ConnectionStatus = ConnectionStatus.IDLE,
    val appVersion: String = "",
    val backupSize: String = "0 B"
)

enum class ConnectionStatus {
    IDLE, SUCCESS, FAILED
}
