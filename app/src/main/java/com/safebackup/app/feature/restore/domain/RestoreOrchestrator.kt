package com.safebackup.app.feature.restore.domain

import android.content.Context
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
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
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
        if (calculateChecksum(archiveFile) != record.sha256Checksum) {
            return@withContext RestoreResult(false, errors = listOf("Checksum mismatch - file may be corrupted"))
        }

        val tempDir = File(context.cacheDir, "restore_temp_$startTime")
        if (!tempDir.exists()) tempDir.mkdirs()

        val results = mutableMapOf<String, WriteResult>()
        val errors = mutableListOf<String>()

        try {
            // 2. Decrypt
            emitProgress("Decrypting archive...", 0.3f)
            val zipFile = File(context.cacheDir, "restore_$startTime.zip")
            FileInputStream(archiveFile).use { input ->
                FileOutputStream(zipFile).use { output ->
                    cryptoManager.decrypt(input, output, passphrase)
                }
            }

            // 3. Unzip
            emitProgress("Unpacking data...", 0.5f)
            unzipFile(zipFile, tempDir)
            zipFile.delete()

            // 4. Parse Manifest
            val manifestFile = File(tempDir, "manifest.json")
            if (!manifestFile.exists()) throw Exception("Manifest missing from backup")
            val manifest = json.decodeFromString<BackupManifest>(manifestFile.readText())

            // 5. Restore selected types
            if (config.restoreContacts && File(tempDir, "contacts.json").exists()) {
                emitProgress("Restoring contacts...", 0.6f)
                val data = json.decodeFromString<List<ContactEntry>>(File(tempDir, "contacts.json").readText())
                val res = contactsWriter.restoreContacts(data)
                results["contacts"] = res
                appLogger.success("RESTORE", "contacts", res.inserted, detail = "Contacts restored (skipped ${res.skipped})")
            }

            if (config.restoreSms && File(tempDir, "sms.json").exists()) {
                emitProgress("Restoring SMS...", 0.7f)
                val data = json.decodeFromString<List<SmsEntry>>(File(tempDir, "sms.json").readText())
                val res = smsWriter.restoreSms(data)
                results["sms"] = res
                appLogger.success("RESTORE", "sms", res.inserted, detail = "SMS restored (skipped ${res.skipped})")
            }

            if (config.restoreCallLogs && File(tempDir, "calllogs.json").exists()) {
                emitProgress("Restoring call logs...", 0.8f)
                val data = json.decodeFromString<List<CallLogEntry>>(File(tempDir, "calllogs.json").readText())
                val res = callLogWriter.restoreCallLogs(data)
                results["calllogs"] = res
                appLogger.success("RESTORE", "calllogs", res.inserted, detail = "Call logs restored (skipped ${res.skipped})")
            }

            if (config.restoreCalendar && File(tempDir, "calendar.json").exists()) {
                emitProgress("Restoring calendar...", 0.9f)
                val data = json.decodeFromString<List<CalendarEventEntry>>(File(tempDir, "calendar.json").readText())
                val res = calendarWriter.restoreCalendarEvents(data)
                results["calendar"] = res
                appLogger.success("RESTORE", "calendar", res.inserted, detail = "Calendar restored (skipped ${res.skipped})")
            }

            tempDir.deleteRecursively()
            val duration = System.currentTimeMillis() - startTime
            appLogger.success("RESTORE", detail = "Restore completed in ${duration}ms")

            emitProgress("Restore completed", 1.0f)
            RestoreResult(true, results, durationMs = duration)

        } catch (e: Exception) {
            appLogger.error("RESTORE", detail = "Restore failed", throwable = e)
            tempDir.deleteRecursively()
            RestoreResult(false, errors = listOf(e.message ?: "Unknown error"))
        }
    }

    private suspend fun emitProgress(step: String, progress: Float) {
        _progress.emit(RestoreProgress(step, progress))
    }

    private fun unzipFile(zipFile: File, destDir: File) {
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                val file = File(destDir, entry.name)
                FileOutputStream(file).use { fos ->
                    zis.copyTo(fos)
                }
                zis.closeEntry()
                entry = zis.nextEntry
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
