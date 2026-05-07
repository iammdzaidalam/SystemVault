package com.safebackup.app.data.contentprovider

import android.content.Context
import android.provider.CallLog
import com.safebackup.app.core.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class CallLogEntry(
    val number: String,
    val name: String?,
    val dateMillis: Long,
    val durationSeconds: Long,
    val type: Int
)

@Serializable
data class CallLogBackupData(
    val calls: List<CallLogEntry>,
    val count: Int
)

@Singleton
class CallLogReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appLogger: AppLogger
) {
    suspend fun readAll(): CallLogBackupData = withContext(Dispatchers.IO) {
        val calls = mutableListOf<CallLogEntry>()

        try {
            val cursor = context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                null, null, null, null
            )

            cursor?.use { c ->
                val numberIndex = c.getColumnIndex(CallLog.Calls.NUMBER)
                val nameIndex = c.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val dateIndex = c.getColumnIndex(CallLog.Calls.DATE)
                val durationIndex = c.getColumnIndex(CallLog.Calls.DURATION)
                val typeIndex = c.getColumnIndex(CallLog.Calls.TYPE)

                while (c.moveToNext()) {
                    val number = c.getString(numberIndex) ?: "Unknown"
                    val name = c.getString(nameIndex)
                    val date = c.getLong(dateIndex)
                    val duration = c.getLong(durationIndex)
                    val type = c.getInt(typeIndex)

                    calls.add(CallLogEntry(number, name, date, duration, type))
                }
            }
        } catch (e: SecurityException) {
            appLogger.warn("CALL_LOG", detail = "Permission denied for call log access")
        } catch (e: Exception) {
            appLogger.error("CALL_LOG", detail = "Error reading call log", throwable = e)
        }

        CallLogBackupData(calls, calls.size)
    }
}
