package com.safebackup.app.core.logging

import android.util.Log
import com.safebackup.app.data.repository.LogRepository
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppLogger @Inject constructor(
    private val logRepository: LogRepository
) {
    private var currentSessionId: String = UUID.randomUUID().toString()

    suspend fun info(operation: String, dataType: String? = null, detail: String) {
        Log.i("SystemVault", "[$operation] $detail")
        logRepository.log(
            operation = operation,
            dataType = dataType,
            status = "INFO",
            detail = detail,
            sessionId = currentSessionId
        )
    }

    suspend fun success(
        operation: String,
        dataType: String? = null,
        itemCount: Int? = null,
        durationMs: Long? = null,
        detail: String
    ) {
        Log.i("SystemVault", "[$operation] SUCCESS: $detail")
        logRepository.log(
            operation = operation,
            dataType = dataType,
            status = "SUCCESS",
            itemCount = itemCount,
            durationMs = durationMs,
            detail = detail,
            sessionId = currentSessionId
        )
    }

    suspend fun error(
        operation: String,
        dataType: String? = null,
        detail: String,
        throwable: Throwable? = null
    ) {
        Log.e("SystemVault", "[$operation] FAILED: $detail", throwable)
        logRepository.log(
            operation = operation,
            dataType = dataType,
            status = "FAILED",
            detail = detail,
            stackTrace = throwable?.stackTraceToString(),
            sessionId = currentSessionId
        )
    }

    suspend fun warn(operation: String, dataType: String? = null, detail: String) {
        Log.w("SystemVault", "[$operation] WARN: $detail")
        logRepository.log(
            operation = operation,
            dataType = dataType,
            status = "PARTIAL",
            detail = detail,
            sessionId = currentSessionId
        )
    }

    fun startNewSession(): String {
        currentSessionId = UUID.randomUUID().toString()
        return currentSessionId
    }
}
