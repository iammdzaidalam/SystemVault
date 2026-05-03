package com.safebackup.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector

sealed class Screen(val route: String, val label: String, val icon: ImageVector) {
    object DeviceInfo : Screen("device_info", "Device Info", Icons.Default.PhoneAndroid)
    object Backup : Screen("backup", "Backup", Icons.Default.CloudUpload)
    object Restore : Screen("restore", "Restore", Icons.Default.CloudDownload)
    object Logs : Screen("logs", "Logs", Icons.Default.Article)
    object Settings : Screen("settings", "Settings", Icons.Default.Settings)

    companion object {
        val items = listOf(DeviceInfo, Backup, Restore, Logs, Settings)
    }
}
