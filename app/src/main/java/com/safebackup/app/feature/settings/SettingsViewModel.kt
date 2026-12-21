package com.safebackup.app.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.*
import com.safebackup.app.core.crypto.CryptoManager
import com.safebackup.app.core.storage.AppPreferences
import com.safebackup.app.core.storage.AutoBackupInterval
import com.safebackup.app.feature.backup.worker.BackupWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreferences: AppPreferences,
    private val cryptoManager: CryptoManager
) : ViewModel() {

    private val _isTestingConnection = MutableStateFlow(false)
    private val _connectionStatus = MutableStateFlow(ConnectionStatus.IDLE)
    private val _remoteApiKey = MutableStateFlow(appPreferences.getRemoteApiKey())

    val uiState: StateFlow<SettingsUiState> = combine(
        appPreferences.remoteServerUrl,
        appPreferences.isRemoteSyncEnabled,
        appPreferences.autoBackupInterval,
        appPreferences.isEncryptionConfigured,
        _isTestingConnection,
        _connectionStatus,
        _remoteApiKey
    ) { params: Array<Any> ->
        val url = params[0] as String
        val sync = params[1] as Boolean
        val interval = params[2] as AutoBackupInterval
        val encrypted = params[3] as Boolean
        val testing = params[4] as Boolean
        val status = params[5] as ConnectionStatus
        val apiKey = params[6] as String

        SettingsUiState(
            remoteServerUrl = url,
            remoteApiKey = apiKey,
            isRemoteSyncEnabled = sync,
            autoBackupInterval = interval,
            isEncryptionConfigured = encrypted,
            isTestingConnection = testing,
            connectionStatus = status,
            appVersion = getAppVersion(),
            backupSize = calculateBackupSize()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SettingsUiState()
    )

    fun updateServerUrl(url: String) {
        viewModelScope.launch {
            appPreferences.setRemoteServerUrl(url)
            _connectionStatus.value = ConnectionStatus.IDLE
        }
    }

    fun updateApiKey(key: String) {
        _remoteApiKey.value = key
        appPreferences.setRemoteApiKey(key)
    }

    fun toggleRemoteSync(enabled: Boolean) {
        viewModelScope.launch {
            appPreferences.setRemoteSyncEnabled(enabled)
        }
    }

    fun setAutoBackupInterval(interval: AutoBackupInterval) {
        viewModelScope.launch {
            appPreferences.setAutoBackupInterval(interval)
            scheduleBackup(interval)
        }
    }

    private fun scheduleBackup(interval: AutoBackupInterval) {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelAllWorkByTag("auto_backup")

        if (interval == AutoBackupInterval.OFF) return

        val repeatInterval = when (interval) {
            AutoBackupInterval.DAILY -> 1L
            AutoBackupInterval.WEEKLY -> 7L
            else -> 1L
        }

        val workRequest = PeriodicWorkRequestBuilder<BackupWorker>(repeatInterval, java.util.concurrent.TimeUnit.DAYS)
            .addTag("auto_backup")
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresCharging(true)
                    .build()
            )
            .build()

        workManager.enqueueUniquePeriodicWork(
            "auto_backup",
            ExistingPeriodicWorkPolicy.UPDATE,
            workRequest
        )
    }

    fun setEncryptionPassphrase(passphrase: String) {
        viewModelScope.launch {
            // PBKDF2 is deliberately slow; keep it off the main thread.
            val hash = withContext(Dispatchers.Default) { cryptoManager.hashPassphrase(passphrase) }
            appPreferences.setEncryptionPassphraseHash(hash)
            appPreferences.setStoredPassphrase(passphrase)
            appPreferences.setEncryptionConfigured(true)
        }
    }

    fun testServerConnection() {
        val url = uiState.value.remoteServerUrl
        if (url.isBlank()) return

        viewModelScope.launch(Dispatchers.IO) {
            _isTestingConnection.value = true
            _connectionStatus.value = ConnectionStatus.IDLE
            
            val client = OkHttpClient()
            val request = Request.Builder()
                .url(if (url.startsWith("http")) url else "http://$url")
                .head()
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    _connectionStatus.value = if (response.isSuccessful) {
                        ConnectionStatus.SUCCESS
                    } else {
                        ConnectionStatus.FAILED
                    }
                }
            } catch (e: Exception) {
                _connectionStatus.value = ConnectionStatus.FAILED
            } finally {
                _isTestingConnection.value = false
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun getAppVersion(): String {
        return try {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val versionName = pInfo.versionName
            val versionCode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                pInfo.longVersionCode
            } else {
                pInfo.versionCode.toLong()
            }
            "$versionName ($versionCode)"
        } catch (e: Exception) {
            "Unknown"
        }
    }

    private fun calculateBackupSize(): String {
        val backupDir = context.getExternalFilesDir("backups") ?: return "0 B"
        if (!backupDir.exists()) return "0 B"
        val size = backupDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return formatSize(size)
    }

    private fun formatSize(size: Long): String {
        if (size <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (Math.log10(size.toDouble()) / Math.log10(1024.0)).toInt()
        return String.format(Locale.getDefault(), "%.2f %s", size / Math.pow(1024.0, digitGroups.toDouble()), units[digitGroups])
    }
}
