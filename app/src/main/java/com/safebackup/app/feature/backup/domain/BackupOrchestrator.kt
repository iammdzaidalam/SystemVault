package com.safebackup.app.feature.backup.domain

import android.content.Context
import com.safebackup.app.core.archive.ArchiveUtils
import com.safebackup.app.core.crypto.CryptoManager
import com.safebackup.app.core.device.DeviceInfoProvider
import com.safebackup.app.core.device.RootDetector
import com.safebackup.app.core.device.SafetyGuard
import com.safebackup.app.core.logging.AppLogger
import com.safebackup.app.core.partition.PartitionManager
import com.safebackup.app.core.storage.AppPreferences
import com.safebackup.app.data.contentprovider.*
import com.safebackup.app.data.db.BackupRecord
import com.safebackup.app.data.repository.BackupRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupOrchestrator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val contactsReader: ContactsReader,
    private val smsReader: SmsReader,
    private val callLogReader: CallLogReader,
    private val calendarReader: CalendarReader,
    private val appsReader: InstalledAppsReader,
    private val appLogger: AppLogger,
    private val cryptoManager: CryptoManager,
    private val appPreferences: AppPreferences,
    private val backupRepository: BackupRepository,
    private val deviceInfoProvider: DeviceInfoProvider,
    private val rootDetector: RootDetector,
    private val partitionManager: PartitionManager,
    private val safetyGuard: SafetyGuard
) {
    private val json = Json { prettyPrint = true }

    /**
     * Runs a backup. [onProgress] is called on the IO dispatcher; callers should
     * only do cheap, thread-safe work in it (e.g. set a StateFlow value).
     */
    suspend fun executeBackup(
        config: BackupConfig,
        passphrase: String,
        onProgress: (BackupProgress) -> Unit = {}
    ): BackupResult = withContext(Dispatchers.IO) {
        fun emitProgress(step: String, progress: Float) = onProgress(BackupProgress(step, progress))
        val startTime = System.currentTimeMillis()
        appLogger.startNewSession()
        appLogger.info("BACKUP", detail = "Backup started")
        
        val tempDir = File(context.cacheDir, "backup_temp_$startTime")
        val backupDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "backups")
        val finalFile = File(backupDir, "backup_$startTime.enc")
        val partFile = File(backupDir, finalFile.name + ".part")

        val itemCounts = mutableMapOf<String, Int>()
        val partitionsIncluded = mutableListOf<String>()

        try {
            tempDir.mkdirs()
            backupDir.mkdirs()

            // 1. Export User Data
            if (config.includeContacts) {
                emitProgress("Exporting contacts...", 0.1f)
                val data = contactsReader.readAll()
                File(tempDir, "contacts.json").writeText(json.encodeToString(data.contacts))
                itemCounts["contacts"] = data.count
                appLogger.success("BACKUP", "contacts", data.count, detail = "Contacts exported")
            }

            if (config.includeSms) {
                emitProgress("Exporting SMS...", 0.2f)
                val data = smsReader.readAll()
                File(tempDir, "sms.json").writeText(json.encodeToString(data.messages))
                itemCounts["sms"] = data.count
                appLogger.success("BACKUP", "sms", data.count, detail = "SMS exported")
            }

            if (config.includeCallLogs) {
                emitProgress("Exporting call logs...", 0.3f)
                val data = callLogReader.readAll()
                File(tempDir, "calllogs.json").writeText(json.encodeToString(data.calls))
                itemCounts["calllogs"] = data.count
                appLogger.success("BACKUP", "calllogs", data.count, detail = "Call logs exported")
            }

            if (config.includeCalendar) {
                emitProgress("Exporting calendar...", 0.4f)
                val data = calendarReader.readAll()
                File(tempDir, "calendar.json").writeText(json.encodeToString(data.events))
                itemCounts["calendar"] = data.count
                appLogger.success("BACKUP", "calendar", data.count, detail = "Calendar exported")
            }

            if (config.includeAppsList) {
                emitProgress("Exporting apps list...", 0.5f)
                val data = appsReader.readAll()
                File(tempDir, "apps.json").writeText(json.encodeToString(data.apps))
                itemCounts["apps"] = data.count
                appLogger.success("BACKUP", "apps", data.count, detail = "Apps list exported")
            }

            // 2. Export OS Partitions (Root Required)
            val requestedPartitions = buildList {
                if (config.includeBoot) add("boot")
                if (config.includeSystem) add("system")
            }
            if (requestedPartitions.isNotEmpty()) {
                emitProgress("Running safety checks...", 0.55f)
                val safety = safetyGuard.runPreFlightChecks(requestedPartitions)
                if (!safety.isSafe) {
                    safety.risks.forEach { appLogger.error("SAFETY", detail = it) }
                    return@withContext BackupResult(success = false, errors = safety.risks)
                }
                appLogger.info("SAFETY", detail = "Pre-flight checks passed for: ${requestedPartitions.joinToString()}")
            }

            for (name in requestedPartitions) {
                emitProgress("Imaging $name partition...", if (name == "boot") 0.6f else 0.7f)
                val path = partitionManager.getPartitionPath(name)
                if (path == null) {
                    appLogger.error("BACKUP", detail = "Partition $name not found")
                    continue
                }
                partitionManager.backupPartition(path, File(tempDir, "$name.img"))
                    .onSuccess { bytes ->
                        partitionsIncluded.add(name)
                        appLogger.success("BACKUP", detail = "Imaged $name ($path, $bytes bytes)")
                    }
                    .onFailure { e ->
                        appLogger.error("BACKUP", detail = "Failed to image $name: ${e.message}", throwable = e)
                    }
            }

            // 3. Manifest
            emitProgress("Writing manifest...", 0.75f)
            val info = deviceInfoProvider.getDeviceInfo()
            val privilege = rootDetector.detectPrivilegeLevel().name
            val manifest = BackupManifest(
                timestamp = startTime,
                deviceModel = info.model,
                androidVersion = info.androidVersion,
                privilegeLevel = privilege,
                dataTypesIncluded = itemCounts.keys.toList(),
                itemCounts = itemCounts,
                partitionsIncluded = partitionsIncluded
            )
            File(tempDir, "manifest.json").writeText(json.encodeToString(manifest))

            // 4+5. Zip straight into the encrypting stream, written to a .part file
            // in the backup dir and renamed once complete. No plaintext zip and no
            // extra cache copy hits the disk.
            emitProgress("Creating encrypted archive...", 0.8f)
            FileOutputStream(partFile).use { fileOut ->
                val encrypted = cryptoManager.encryptingStream(fileOut.buffered(), passphrase)
                ZipOutputStream(encrypted).use { zos -> zipDirectory(tempDir, zos) }
            }

            // 6. Checksum & publish
            emitProgress("Finalizing...", 0.95f)
            val checksum = ArchiveUtils.sha256Hex(partFile)
            if (!partFile.renameTo(finalFile)) throw IOException("Could not move archive into place")

            // 7. Record
            val fileSize = finalFile.length()
            val record = BackupRecord(
                timestamp = startTime,
                deviceModel = info.model,
                androidVersion = info.androidVersion,
                privilegeLevel = privilege,
                dataTypesIncluded = (itemCounts.keys + partitionsIncluded).joinToString(","),
                archivePath = finalFile.absolutePath,
                archiveSizeBytes = fileSize,
                sha256Checksum = checksum,
                status = "COMPLETED"
            )
            val recordId = backupRepository.insert(record)


            val duration = System.currentTimeMillis() - startTime
            appLogger.success("BACKUP", detail = "Backup completed in ${duration}ms. Size: $fileSize bytes")

            emitProgress("Backup completed", 1.0f)
            BackupResult(
                success = true,
                backupRecordId = recordId,
                archivePath = finalFile.absolutePath,
                archiveSizeBytes = fileSize,
                dataTypeCounts = itemCounts,
                durationMs = duration
            )

        } catch (e: Exception) {
            finalFile.delete()
            if (e is CancellationException) throw e
            appLogger.error("BACKUP", detail = "Backup failed", throwable = e)
            BackupResult(
                success = false,
                errors = listOf(e.message ?: "Unknown error")
            )
        } finally {
            tempDir.deleteRecursively()
            partFile.delete()
        }
    }

    private fun zipDirectory(dir: File, zos: ZipOutputStream) {
        dir.walkTopDown().filter { it.isFile }.forEach { file ->
            zos.putNextEntry(ZipEntry(file.relativeTo(dir).path))
            file.inputStream().use { it.copyTo(zos) }
            zos.closeEntry()
        }
    }
}
