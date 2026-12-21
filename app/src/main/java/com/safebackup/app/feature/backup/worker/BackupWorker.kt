package com.safebackup.app.feature.backup.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.safebackup.app.core.logging.AppLogger
import com.safebackup.app.core.storage.AppPreferences
import com.safebackup.app.data.remote.RemoteSyncService
import com.safebackup.app.feature.backup.domain.BackupConfig
import com.safebackup.app.feature.backup.domain.BackupOrchestrator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.io.File

@HiltWorker
class BackupWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val backupOrchestrator: BackupOrchestrator,
    private val appPreferences: AppPreferences,
    private val remoteSyncService: RemoteSyncService,
    private val appLogger: AppLogger
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val passphrase = appPreferences.getStoredPassphrase()
            ?: run {
                appLogger.error("AUTO_BACKUP", detail = "No stored passphrase. Skipping scheduled backup.")
                return Result.failure()
            }

        val isEncrypted = appPreferences.isEncryptionConfigured.first()
        if (!isEncrypted) {
            appLogger.error("AUTO_BACKUP", detail = "Encryption not configured. Skipping scheduled backup.")
            return Result.failure()
        }

        return try {
            appLogger.info("AUTO_BACKUP", detail = "Starting scheduled backup")

            val uploadEnabled = appPreferences.isRemoteSyncEnabled.first()
            val config = BackupConfig(
                includeContacts = true,
                includeSms = true,
                includeCallLogs = true,
                includeCalendar = true,
                includeAppsList = true,
                uploadToRemote = uploadEnabled
            )

            val result = backupOrchestrator.executeBackup(config, passphrase)

            if (result.success) {
                appLogger.success("AUTO_BACKUP", detail = "Scheduled backup completed. Size: ${result.archiveSizeBytes} bytes")

                if (uploadEnabled && result.archivePath != null) {
                    val serverUrl = appPreferences.remoteServerUrl.first()
                    val apiKey = appPreferences.getRemoteApiKey()
                    if (serverUrl.isNotBlank()) {
                        val uploadResult = remoteSyncService.uploadBackup(serverUrl, apiKey, File(result.archivePath))
                        uploadResult.onSuccess {
                            appLogger.success("AUTO_BACKUP", detail = "Remote upload completed")
                        }.onFailure { e ->
                            appLogger.error("AUTO_BACKUP", detail = "Remote upload failed: ${e.message}", throwable = e)
                        }
                    }
                }
                Result.success()
            } else {
                appLogger.error("AUTO_BACKUP", detail = "Scheduled backup failed: ${result.errors.joinToString()}")
                retryOrFail()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            appLogger.error("AUTO_BACKUP", detail = "Scheduled backup crashed", throwable = e)
            retryOrFail()
        }
    }

    /** Retries with WorkManager's backoff a few times, then gives up until the next period. */
    private fun retryOrFail(): Result =
        if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()

    companion object {
        const val MAX_ATTEMPTS = 3
    }
}
