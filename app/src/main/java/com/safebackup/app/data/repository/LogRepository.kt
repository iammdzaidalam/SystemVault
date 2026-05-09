package com.safebackup.app.data.repository

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.safebackup.app.data.db.LogEntry
import com.safebackup.app.data.db.LogEntryDao
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

interface LogRepository {
    fun getAllLogs(): Flow<List<LogEntry>>
    fun getLogsBySession(sessionId: String): Flow<List<LogEntry>>
    fun getLogsByOperation(operation: String): Flow<List<LogEntry>>
    fun getLogsByStatus(status: String): Flow<List<LogEntry>>
    suspend fun log(
        operation: String,
        dataType: String? = null,
        status: String,
        itemCount: Int? = null,
        errorCount: Int? = null,
        durationMs: Long? = null,
        detail: String? = null,
        stackTrace: String? = null,
        sessionId: String
    ): Long
    suspend fun clearLogs()
    suspend fun exportLogsToFile(): Uri
}

@Singleton
class LogRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val logEntryDao: LogEntryDao
) : LogRepository {
    private val json = Json { prettyPrint = true }

    override fun getAllLogs(): Flow<List<LogEntry>> = logEntryDao.getAll()
    override fun getLogsBySession(sessionId: String): Flow<List<LogEntry>> = logEntryDao.getBySession(sessionId)
    override fun getLogsByOperation(operation: String): Flow<List<LogEntry>> = logEntryDao.getByOperation(operation)
    override fun getLogsByStatus(status: String): Flow<List<LogEntry>> = logEntryDao.getByStatus(status)

    override suspend fun log(
        operation: String,
        dataType: String?,
        status: String,
        itemCount: Int?,
        errorCount: Int?,
        durationMs: Long?,
        detail: String?,
        stackTrace: String?,
        sessionId: String
    ): Long {
        val entry = LogEntry(
            sessionId = sessionId,
            timestamp = System.currentTimeMillis(),
            operation = operation,
            dataType = dataType,
            status = status,
            itemCount = itemCount,
            errorCount = errorCount,
            durationMs = durationMs,
            detail = detail,
            stackTrace = stackTrace
        )
        return logEntryDao.insert(entry)
    }

    override suspend fun clearLogs() = logEntryDao.deleteAll()

    override suspend fun exportLogsToFile(): Uri = withContext(Dispatchers.IO) {
        val logs = logEntryDao.getAllAsList()
        val jsonString = json.encodeToString(logs)
        
        val exportDir = File(context.cacheDir, "exports")
        if (!exportDir.exists()) exportDir.mkdirs()
        
        // Clean up old exports
        val yesterday = System.currentTimeMillis() - 24 * 60 * 60 * 1000
        exportDir.listFiles()?.forEach { file ->
            if (file.lastModified() < yesterday) file.delete()
        }

        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss"))
        val file = File(exportDir, "safebackup_logs_$timestamp.json")
        file.writeText(jsonString)
        
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
}
