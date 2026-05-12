package com.safebackup.app.feature.deviceinfo

import com.safebackup.app.core.device.DeviceInfo
import com.safebackup.app.core.device.PrivilegeLevel

data class DeviceInfoUiState(
    val deviceInfo: DeviceInfo? = null,
    val uptime: String = "00:00:00",
    val privilegeLevel: PrivilegeLevel = PrivilegeLevel.STOCK,
    val isRefreshing: Boolean = false
)
