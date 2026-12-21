package com.safebackup.app.feature.restore

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.safebackup.app.core.archive.ArchiveUtils
import com.safebackup.app.core.crypto.CryptoManager
import com.safebackup.app.core.device.DeviceInfoProvider
import com.safebackup.app.core.storage.AppPreferences
import com.safebackup.app.data.db.BackupRecord
import com.safebackup.app.data.remote.RemoteBackup
import com.safebackup.app.data.remote.RemoteSyncService
import com.safebackup.app.data.repository.BackupRepository
import com.safebackup.app.feature.backup.domain.BackupManifest
import com.safebackup.app.feature.restore.domain.PreRestorePreview
import com.safebackup.app.feature.restore.domain.RestoreConfig
import com.safebackup.app.feature.restore.domain.RestoreOrchestrator
import com.safebackup.app.feature.restore.domain.RestoreProgress
import com.safebackup.app.feature.restore.domain.RestoreResult
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream
import javax.inject.Inject

@HiltViewModel
class RestoreViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backupRepository: BackupRepository,
    private val restoreOrchestrator: RestoreOrchestrator,
    private val cryptoManager: CryptoManager,
    private val deviceInfoProvider: DeviceInfoProvider,
    private val appPreferences: AppPreferences,
    private val remoteSyncService: RemoteSyncService
) : ViewModel() {

    private val _selectedBackup = MutableStateFlow<BackupRecord?>(null)
    private val _isRunning = MutableStateFlow(false)
    private val _progress = MutableStateFlow<RestoreProgress?>(null)
    private val _result = MutableStateFlow<RestoreResult?>(null)
    private val _preview = MutableStateFlow<PreRestorePreview?>(null)
    private val _config = MutableStateFlow(RestoreConfig())
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _remoteBackups = MutableStateFlow<List<RemoteBackup>>(emptyList())
    private val _isRefreshingRemote = MutableStateFlow(false)

    @Suppress("UNCHECKED_CAST")
    val uiState: StateFlow<RestoreUiState> = combine(
        backupRepository.getAll(),
        _selectedBackup,
        _isRunning,
        _progress,
        _result,
        _preview,
        _config,
        _errorMessage,
        _remoteBackups,
        _isRefreshingRemote
    ) { params: Array<Any?> ->
        RestoreUiState(
            availableBackups = params[0] as List<BackupRecord>,
            selectedBackup = params[1] as BackupRecord?,
            isRunning = params[2] as Boolean,
            progress = params[3] as RestoreProgress?,
            result = params[4] as RestoreResult?,
            preview = params[5] as PreRestorePreview?,
            restoreConfig = params[6] as RestoreConfig,
            errorMessage = params[7] as String?,
            remoteBackups = params[8] as List<RemoteBackup>,
            isRefreshingRemote = params[9] as Boolean
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = RestoreUiState()
    )

    private val json = Json { ignoreUnknownKeys = true }

    init {
        refreshRemoteBackups()
    }

    fun refreshRemoteBackups() {
        viewModelScope.launch {
            val url = appPreferences.remoteServerUrl.first()
            val apiKey = appPreferences.getRemoteApiKey()
            if (url.isBlank()) return@launch

            _isRefreshingRemote.value = true
            val result = remoteSyncService.listRemoteBackups(url, apiKey)
            result.onSuccess {
                _remoteBackups.value = it
            }.onFailure {
                _errorMessage.value = "Failed to fetch remote backups: ${it.message}"
            }
            _isRefreshingRemote.value = false
        }
    }

    fun selectBackup(record: BackupRecord, passphrase: String) {
        viewModelScope.launch {
            try {
                val manifest = withContext(Dispatchers.IO) { readManifest(record, passphrase) }
                if (manifest != null) {
                    val currentInfo = deviceInfoProvider.getDeviceInfo()
                    _preview.value = PreRestorePreview(
                        backupDate = record.timestamp.toString(),
                        backupDevice = manifest.deviceModel,
                        isCompatibleDevice = manifest.deviceModel == currentInfo.model,
                        availableDataTypes = manifest.itemCounts
                    )
                    _selectedBackup.value = record
                } else {
                    _errorMessage.value = "Could not find manifest in backup"
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _errorMessage.value = e.message ?: "Failed to unlock backup"
            }
        }
    }

    private fun readManifest(record: BackupRecord, passphrase: String): BackupManifest? {
        val tempZip = File(context.cacheDir, "preview_${System.currentTimeMillis()}.zip")
        try {
            FileInputStream(File(record.archivePath)).use { input ->
                FileOutputStream(tempZip).use { output ->
                    cryptoManager.decrypt(input, output, passphrase)
                }
            }
            ZipInputStream(FileInputStream(tempZip)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: return null
                    if (entry.name == "manifest.json") {
                        return json.decodeFromString<BackupManifest>(zis.readBytes().decodeToString())
                    }
                    zis.closeEntry()
                }
            }
        } finally {
            tempZip.delete()
        }
    }

    fun downloadRemoteBackup(remote: RemoteBackup) {
        viewModelScope.launch {
            _isRunning.value = true
            _progress.value = RestoreProgress("Downloading backup...", 0.1f)
            try {
                val backupDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "backups")
                backupDir.mkdirs()
                // The server sends the encrypted archive as-is, so keep the .enc name.
                val targetFile = File(backupDir, "remote_${remote.timestamp}.enc")
                val serverUrl = appPreferences.remoteServerUrl.first()
                val apiKey = appPreferences.getRemoteApiKey()

                remoteSyncService.downloadBackup(serverUrl, remote.downloadUrl, apiKey, targetFile).getOrThrow()

                _progress.value = RestoreProgress("Verifying download...", 0.4f)
                val checksum = withContext(Dispatchers.IO) { ArchiveUtils.sha256Hex(targetFile) }
                val expected = remote.sha256
                if (expected != null && !expected.equals(checksum, ignoreCase = true)) {
                    targetFile.delete()
                    throw IOException("Downloaded file does not match the server checksum")
                }

                backupRepository.insert(
                    BackupRecord(
                        timestamp = remote.timestamp,
                        deviceModel = remote.deviceModel,
                        androidVersion = "Unknown",
                        privilegeLevel = "Unknown",
                        dataTypesIncluded = remote.dataTypesIncluded,
                        archivePath = targetFile.absolutePath,
                        archiveSizeBytes = targetFile.length(),
                        sha256Checksum = checksum,
                        isUploadedToRemote = true,
                        status = "COMPLETED"
                    )
                )
                _progress.value = RestoreProgress("Download complete", 0.5f)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _errorMessage.value = "Download failed: ${e.message}"
            } finally {
                _isRunning.value = false
                _progress.value = null
            }
        }
    }

    /** Latest config, without waiting for uiState to recombine. */
    fun currentConfig(): RestoreConfig = _config.value

    fun toggleDataType(type: String, enabled: Boolean) {
        _config.update { current ->
            when (type) {
                "contacts" -> current.copy(restoreContacts = enabled)
                "sms" -> current.copy(restoreSms = enabled)
                "calllogs" -> current.copy(restoreCallLogs = enabled)
                "calendar" -> current.copy(restoreCalendar = enabled)
                "apps" -> current.copy(restoreApps = enabled)
                else -> current
            }
        }
    }

    fun confirmAndRestore(passphrase: String, skippedForPermission: Set<String> = emptySet()) {
        val backup = _selectedBackup.value ?: return
        viewModelScope.launch {
            _isRunning.value = true
            _result.value = null

            try {
                val result = restoreOrchestrator.executeRestore(backup, _config.value, passphrase) {
                    _progress.value = it
                }
                _result.value = if (skippedForPermission.isEmpty()) result else result.copy(
                    errors = result.errors + "Skipped (permission denied): ${skippedForPermission.joinToString()}"
                )
            } finally {
                _isRunning.value = false
                _progress.value = null
            }
        }
    }

    fun dismissResult() {
        _selectedBackup.value = null
        _preview.value = null
        _result.value = null
    }

    fun clearError() {
        _errorMessage.value = null
    }
}
