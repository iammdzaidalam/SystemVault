package com.safebackup.app.data.contentprovider

import android.content.ContentValues
import android.content.Context
import android.provider.CallLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CallLogWriter @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun restoreCallLogs(calls: List<CallLogEntry>): WriteResult = withContext(Dispatchers.IO) {
        var inserted = 0
        var skipped = 0
        var failed = 0
        val errors = mutableListOf<String>()

        val valuesArray = mutableListOf<ContentValues>()

        calls.forEach { call ->
            if (isDuplicate(call)) {
                skipped++
            } else {
                val values = ContentValues().apply {
                    put(CallLog.Calls.NUMBER, call.number)
                    put(CallLog.Calls.CACHED_NAME, call.name)
                    put(CallLog.Calls.DATE, call.dateMillis)
                    put(CallLog.Calls.DURATION, call.durationSeconds)
                    put(CallLog.Calls.TYPE, call.type)
                }
                valuesArray.add(values)
            }
        }

        if (valuesArray.isNotEmpty()) {
            try {
                val count = context.contentResolver.bulkInsert(
                    CallLog.Calls.CONTENT_URI,
                    valuesArray.toTypedArray()
                )
                inserted = count
            } catch (e: Exception) {
                failed = valuesArray.size
                errors.add("Bulk insert failed: ${e.message}")
            }
        }

        WriteResult(inserted, skipped, failed, errors)
    }

    private fun isDuplicate(call: CallLogEntry): Boolean {
        // Tolerance of 1 second (1000ms)
        val cursor = context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls._ID),
            "${CallLog.Calls.NUMBER} = ? AND ${CallLog.Calls.DATE} BETWEEN ? AND ?",
            arrayOf(call.number, (call.dateMillis - 1000).toString(), (call.dateMillis + 1000).toString()),
            null
        )
        return cursor?.use { it.count > 0 } ?: false
    }
}
