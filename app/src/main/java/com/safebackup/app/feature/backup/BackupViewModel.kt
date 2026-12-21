package com.safebackup.app.feature.backup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.safebackup.app.core.crypto.CryptoManager
import com.safebackup.app.core.device.PrivilegeLevel
import com.safebackup.app.core.device.RootDetector
import com.safebackup.app.core.storage.AppPreferences
import com.safebackup.app.data.db.BackupRecord
import com.safebackup.app.data.remote.RemoteSyncService
import com.safebackup.app.data.repository.BackupRepository
import com.safebackup.app.feature.backup.domain.BackupConfig
import com.safebackup.app.feature.backup.domain.BackupOrchestrator
import com.safebackup.app.feature.backup.domain.BackupProgress
import com.safebackup.app.feature.backup.domain.BackupResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val backupOrchestrator: BackupOrchestrator,
    private val rootDetector: RootDetector,
    private val appPreferences: AppPreferences,
    private val backupRepository: BackupRepository,
    private val remoteSyncService: RemoteSyncService,
    private val cryptoManager: CryptoManager
) : ViewModel() {

    private val _isRunning = MutableStateFlow(false)
    private val _progress = MutableStateFlow<BackupProgress?>(null)
    private val _lastResult = MutableStateFlow<BackupResult?>(null)
    private val _config = MutableStateFlow(BackupConfig())
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _privilegeLevel = MutableStateFlow(PrivilegeLevel.STOCK)

    @Suppress("UNCHECKED_CAST")
    val uiState: StateFlow<BackupUiState> = combine(
        _privilegeLevel,
        _config,
        _isRunning,
        _progress,
        _lastResult,
        appPreferences.isEncryptionConfigured,
        backupRepository.getAll(),
        _errorMessage
    ) { params: Array<Any?> ->
        BackupUiState(
            privilegeLevel = params[0] as PrivilegeLevel,
            config = params[1] as BackupConfig,
            isRunning = params[2] as Boolean,
            progress = params[3] as BackupProgress?,
            lastResult = params[4] as BackupResult?,
            isEncryptionConfigured = params[5] as Boolean,
            recentBackups = params[6] as List<BackupRecord>,
            errorMessage = params[7] as String?
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = BackupUiState()
    )

    init {
        viewModelScope.launch {
            val device = rootDetector.detectPrivilegeLevel()
            _privilegeLevel.value = device
            _config.update { it.copy(privilegeLevel = device.name) }
        }
    }

    fun toggleDataType(type: String, enabled: Boolean) {
        _config.update { current ->
            when (type) {
                "contacts" -> current.copy(includeContacts = enabled)
                "sms" -> current.copy(includeSms = enabled)
                "calllogs" -> current.copy(includeCallLogs = enabled)
                "calendar" -> current.copy(includeCalendar = enabled)
                "apps" -> current.copy(includeAppsList = enabled)
                "system" -> current.copy(includeSystem = enabled)
                "boot" -> current.copy(includeBoot = enabled)
                else -> current
            }
        }
    }

    fun startBackup(passphrase: String) {
        viewModelScope.launch {
            _errorMessage.value = null
            _lastResult.value = null

            if (!checkPassphrase(passphrase)) {
                _errorMessage.value = "Passphrase does not match the one set in Settings."
                return@launch
            }
            _isRunning.value = true

            backupOrchestrator.progress.onEach { _progress.value = it }.launchIn(this)
            
            val result = backupOrchestrator.executeBackup(_config.value, passphrase)
            _lastResult.value = result
            _isRunning.value = false
            _progress.value = null
        }
    }

    private suspend fun checkPassphrase(passphrase: String): Boolean = withContext(Dispatchers.Default) {
        val stored = appPreferences.getEncryptionPassphraseHash()
        if (!cryptoManager.verifyPassphrase(passphrase, stored)) return@withContext false
        if (cryptoManager.needsRehash(stored)) {
            // Upgrade hashes written by older versions (plain SHA-256) to PBKDF2.
            appPreferences.setEncryptionPassphraseHash(cryptoManager.hashPassphrase(passphrase))
        }
        true
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun uploadBackup(record: BackupRecord) {
        viewModelScope.launch {
            val url = appPreferences.remoteServerUrl.first()
            val apiKey = appPreferences.getRemoteApiKey()
            
            if (url.isBlank()) {
                _errorMessage.value = "Server URL not configured in Settings"
                return@launch
            }

            _isRunning.value = true
            _progress.value = BackupProgress("Uploading to remote...", 0.9f)
            
            val file = File(record.archivePath)
            if (!file.exists()) {
                _errorMessage.value = "Local archive file not found"
                _isRunning.value = false
                return@launch
            }

            val result = remoteSyncService.uploadBackup(url, apiKey, file)
            
            result.onSuccess { remoteUrl ->
                val updated = record.copy(
                    isUploadedToRemote = true,
                    remoteUrl = remoteUrl
                )
                backupRepository.update(updated)
                _progress.value = BackupProgress("Upload successful", 1.0f)
            }.onFailure { e ->
                _errorMessage.value = "Upload failed: ${e.message}"
            }
            
            _isRunning.value = false
            _progress.value = null
        }
    }
}
