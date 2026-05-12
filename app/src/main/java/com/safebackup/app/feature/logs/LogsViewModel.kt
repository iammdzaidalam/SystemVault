package com.safebackup.app.feature.logs

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.safebackup.app.data.repository.LogRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LogsViewModel @Inject constructor(
    private val logRepository: LogRepository
) : ViewModel() {

    private val _activeFilter = MutableStateFlow(LogFilter.ALL)
    
    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<LogsUiState> = _activeFilter
        .flatMapLatest { filter ->
            val logsFlow = when (filter) {
                LogFilter.ALL -> logRepository.getAllLogs()
                LogFilter.BACKUP -> logRepository.getLogsByOperation("BACKUP")
                LogFilter.RESTORE -> logRepository.getLogsByOperation("RESTORE")
                LogFilter.UPLOAD -> logRepository.getLogsByOperation("UPLOAD")
                LogFilter.ERROR -> logRepository.getLogsByStatus("FAILED")
            }
            logsFlow.map { logs -> LogsUiState(logs = logs, activeFilter = filter) }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = LogsUiState()
        )

    fun setFilter(filter: LogFilter) {
        _activeFilter.value = filter
    }

    fun clearLogs() {
        viewModelScope.launch {
            logRepository.clearLogs()
        }
    }

    suspend fun exportLogs(): Uri {
        return logRepository.exportLogsToFile()
    }
}
