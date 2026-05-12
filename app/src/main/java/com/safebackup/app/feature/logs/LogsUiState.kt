package com.safebackup.app.feature.logs

import com.safebackup.app.data.db.LogEntry

data class LogsUiState(
    val logs: List<LogEntry> = emptyList(),
    val activeFilter: LogFilter = LogFilter.ALL
)
