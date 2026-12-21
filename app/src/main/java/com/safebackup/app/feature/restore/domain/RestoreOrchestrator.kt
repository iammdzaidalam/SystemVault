package com.safebackup.app.feature.restore.domain

import android.content.Context
import com.safebackup.app.core.archive.ArchiveUtils
import com.safebackup.app.core.crypto.CryptoManager
import com.safebackup.app.core.logging.AppLogger
import com.safebackup.app.data.contentprovider.*
import com.safebackup.app.data.db.BackupRecord
import com.safebackup.app.feature.backup.domain.BackupManifest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RestoreOrchestrator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val contactsWriter: ContactsWriter,
    private val smsWriter: SmsWriter,
    private val callLogWriter: CallLogWriter,
    private val calendarWriter: CalendarWriter,
    private val cryptoManager: CryptoManager,
    private val appLogger: AppLogger
) {
    private val _progress = MutableSharedFlow<RestoreProgress>()
    val progress: SharedFlow<RestoreProgress> = _progress.asSharedFlow()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun executeRestore(record: BackupRecord, config: RestoreConfig, passphrase: String): RestoreResult = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        appLogger.startNewSession()
        appLogger.info("RESTORE", detail = "Restore started for backup ${record.id}")

        val archiveFile = File(record.archivePath)
        if (!archiveFile.exists()) {
            return@withContext RestoreResult(false, errors = listOf("Archive file not found"))
        }

        // 1. Verify Checksum
        emitProgress("Verifying checksum...", 0.1f)
        if (record.sha256Checksum.isBlank() || ArchiveUtils.sha256Hex(archiveFile) != record.sha256Checksum) {
            return@withContext RestoreResult(false, errors = listOf("Checksum mismatch - file may be corrupted"))
        }

        val tempDir = File(context.cacheDir, "restore_temp_$startTime")
        val results = mutableMapOf<String, WriteResult>()

        try {
            tempDir.mkdirs()

            // 2. Decrypt (the plaintext zip lives inside tempDir so it is always cleaned up)
            emitProgress("Decrypting archive...", 0.3f)
            val zipFile = File(tempDir, "archive.zip")
            FileInputStream(archiveFile).use { input ->
                FileOutputStream(zipFile).use { output ->
                    cryptoManager.decrypt(input, output, passphrase)
                }
            }

            // 3. Unzip only the files restore understands (skips partition images)
            emitProgress("Unpacking data...", 0.5f)
            val dataDir = File(tempDir, "data")
            ArchiveUtils.safeUnzip(zipFile, dataDir) { it in RESTORABLE_ENTRIES }
            zipFile.delete()

            // 4. Parse Manifest
            val manifestFile = File(dataDir, "manifest.json")
            if (!manifestFile.exists()) throw IllegalStateException("Manifest missing from backup")
            json.decodeFromString<BackupManifest>(manifestFile.readText())

            // 5. Restore selected types
            if (config.restoreContacts && File(dataDir, "contacts.json").exists()) {
                emitProgress("Restoring contacts...", 0.6f)
                val data = json.decodeFromString<List<ContactEntry>>(File(dataDir, "contacts.json").readText())
                val res = contactsWriter.restoreContacts(data)
                results["contacts"] = res
                appLogger.success("RESTORE", "contacts", res.inserted, detail = "Contacts restored (skipped ${res.skipped})")
            }

            if (config.restoreSms && File(dataDir, "sms.json").exists()) {
                emitProgress("Restoring SMS...", 0.7f)
                val data = json.decodeFromString<List<SmsEntry>>(File(dataDir, "sms.json").readText())
                val res = smsWriter.restoreSms(data)
                results["sms"] = res
                appLogger.success("RESTORE", "sms", res.inserted, detail = "SMS restored (skipped ${res.skipped})")
            }

            if (config.restoreCallLogs && File(dataDir, "calllogs.json").exists()) {
                emitProgress("Restoring call logs...", 0.8f)
                val data = json.decodeFromString<List<CallLogEntry>>(File(dataDir, "calllogs.json").readText())
                val res = callLogWriter.restoreCallLogs(data)
                results["calllogs"] = res
                appLogger.success("RESTORE", "calllogs", res.inserted, detail = "Call logs restored (skipped ${res.skipped})")
            }

            if (config.restoreCalendar && File(dataDir, "calendar.json").exists()) {
                emitProgress("Restoring calendar...", 0.9f)
                val data = json.decodeFromString<List<CalendarEventEntry>>(File(dataDir, "calendar.json").readText())
                val res = calendarWriter.restoreCalendarEvents(data)
                results["calendar"] = res
                appLogger.success("RESTORE", "calendar", res.inserted, detail = "Calendar restored (skipped ${res.skipped})")
            }

            val duration = System.currentTimeMillis() - startTime
            appLogger.success("RESTORE", detail = "Restore completed in ${duration}ms")

            emitProgress("Restore completed", 1.0f)
            RestoreResult(true, results, durationMs = duration)

        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            appLogger.error("RESTORE", detail = "Restore failed", throwable = e)
            RestoreResult(false, results, errors = listOf(e.message ?: "Unknown error"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private suspend fun emitProgress(step: String, progress: Float) {
        _progress.emit(RestoreProgress(step, progress))
    }

    private companion object {
        val RESTORABLE_ENTRIES = setOf("manifest.json", "contacts.json", "sms.json", "calllogs.json", "calendar.json")
    }
}
