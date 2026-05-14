package com.safebackup.app.feature.backup.domain

import android.content.Context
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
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
    private val _progress = MutableSharedFlow<BackupProgress>()
    val progress: SharedFlow<BackupProgress> = _progress.asSharedFlow()

    private val json = Json { prettyPrint = true }

    suspend fun executeBackup(config: BackupConfig, passphrase: String): BackupResult = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        appLogger.startNewSession()
        appLogger.info("BACKUP", detail = "Backup started")
        
        val tempDir = File(context.cacheDir, "backup_temp_$startTime")
        if (!tempDir.exists()) tempDir.mkdirs()

        val itemCounts = mutableMapOf<String, Int>()
        val partitionsIncluded = mutableListOf<String>()

        try {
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
                    tempDir.deleteRecursively()
                    return@withContext BackupResult(success = false, errors = safety.risks)
                }
                appLogger.info("SAFETY", detail = "Pre-flight checks passed for: ${requestedPartitions.joinToString()}")
            }

            if (config.includeBoot) {
                emitProgress("Imaging boot partition...", 0.6f)
                val bootPath = partitionManager.getPartitionPath("boot")
                if (bootPath != null) {
                    val bootFile = File(tempDir, "boot.img")
                    if (partitionManager.backupPartition(bootPath, bootFile)) {
                        partitionsIncluded.add("boot")
                        appLogger.success("BACKUP", detail = "Boot partition imaged")
                    } else {
                        appLogger.error("BACKUP", detail = "Failed to image boot partition")
                    }
                }
            }

            if (config.includeSystem) {
                emitProgress("Imaging system partition...", 0.7f)
                val systemPath = partitionManager.getPartitionPath("system")
                if (systemPath != null) {
                    val systemFile = File(tempDir, "system.img")
                    if (partitionManager.backupPartition(systemPath, systemFile)) {
                        partitionsIncluded.add("system")
                        appLogger.success("BACKUP", detail = "System partition imaged")
                    } else {
                        appLogger.error("BACKUP", detail = "Failed to image system partition")
                    }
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

            // 4. Zip
            emitProgress("Creating archive...", 0.8f)
            val zipFile = File(context.cacheDir, "backup_$startTime.zip")
            zipDirectory(tempDir, zipFile)

            // 5. Encrypt
            emitProgress("Encrypting backup...", 0.9f)
            val encryptedFile = File(context.cacheDir, "backup_$startTime.enc")
            FileInputStream(zipFile).use { input ->
                FileOutputStream(encryptedFile).use { output ->
                    cryptoManager.encrypt(input, output, passphrase)
                }
            }
            zipFile.delete()

            // 6. Checksum & Move
            emitProgress("Finalizing...", 0.95f)
            val checksum = calculateChecksum(encryptedFile)
            val backupDir = File(context.getExternalFilesDir(null), "backups")
            if (!backupDir.exists()) backupDir.mkdirs()
            
            val finalFile = File(backupDir, "backup_$startTime.enc")
            
            // Robust move
            FileInputStream(encryptedFile).use { input ->
                FileOutputStream(finalFile).use { output ->
                    input.copyTo(output)
                }
            }
            encryptedFile.delete()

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

            tempDir.deleteRecursively()
            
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
            appLogger.error("BACKUP", detail = "Backup failed", throwable = e)
            tempDir.deleteRecursively()
            BackupResult(
                success = false,
                errors = listOf(e.message ?: "Unknown error")
            )
        }
    }

    private suspend fun emitProgress(step: String, progress: Float) {
        _progress.emit(BackupProgress(step, progress))
    }

    private fun zipDirectory(dir: File, zipFile: File) {
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            dir.walkTopDown().forEach { file ->
                if (file.isFile) {
                    val entry = ZipEntry(file.relativeTo(dir).path)
                    zos.putNextEntry(entry)
                    file.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
    }

    private fun calculateChecksum(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(8192)
            var bytesRead: Int
            while (input.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
