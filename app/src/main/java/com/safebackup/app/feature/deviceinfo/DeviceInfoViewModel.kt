package com.safebackup.app.feature.deviceinfo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.safebackup.app.core.device.DeviceInfoProvider
import com.safebackup.app.core.device.RootDetector
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DeviceInfoViewModel @Inject constructor(
    private val deviceInfoProvider: DeviceInfoProvider,
    private val rootDetector: RootDetector
) : ViewModel() {

    private val _uiState = MutableStateFlow(DeviceInfoUiState())
    val uiState: StateFlow<DeviceInfoUiState> = _uiState.asStateFlow()

    init {
        loadData()
        startUptimeTicker()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            rootDetector.refresh()
            loadData()
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    private fun loadData() {
        viewModelScope.launch {
            val info = deviceInfoProvider.getDeviceInfo()
            val level = rootDetector.detectPrivilegeLevel()
            _uiState.update { 
                it.copy(
                    deviceInfo = info,
                    uptime = info.uptime,
                    privilegeLevel = level
                )
            }
        }
    }

    private fun startUptimeTicker() {
        viewModelScope.launch {
            while (isActive) {
                delay(1000)
                _uiState.update { 
                    it.copy(uptime = deviceInfoProvider.getUptime())
                }
            }
        }
    }
}
