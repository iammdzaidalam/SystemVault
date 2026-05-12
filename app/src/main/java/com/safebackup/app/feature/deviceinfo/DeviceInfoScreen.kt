package com.safebackup.app.feature.deviceinfo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.safebackup.app.core.device.DeviceInfo
import com.safebackup.app.core.device.PrivilegeLevel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceInfoScreen(
    viewModel: DeviceInfoViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val pullToRefreshState = rememberPullToRefreshState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pullToRefresh(
                isRefreshing = uiState.isRefreshing,
                state = pullToRefreshState,
                onRefresh = { viewModel.refresh() }
            )
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                PrivilegeStatusCard(uiState.privilegeLevel)
            }

            uiState.deviceInfo?.let { info ->
                item {
                    DeviceInfoCard(info, uiState.uptime)
                }
            }

            item {
                CapabilitiesCard(uiState.privilegeLevel)
            }
        }

        Indicator(
            modifier = Modifier.align(Alignment.TopCenter),
            isRefreshing = uiState.isRefreshing,
            state = pullToRefreshState
        )
    }
}

@Composable
fun PrivilegeStatusCard(level: PrivilegeLevel) {
    val (color, icon, label) = when (level) {
        PrivilegeLevel.STOCK -> Triple(Color(0xFF4CAF50), Icons.Default.Shield, "STOCK")
        PrivilegeLevel.ADB_ENABLED -> Triple(Color(0xFFFFB300), Icons.Default.Terminal, "ADB ENABLED")
        PrivilegeLevel.ROOTED -> Triple(Color(0xFFF44336), Icons.Default.Warning, "ROOTED")
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Privilege Status",
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    color = color.copy(alpha = 0.1f),
                    contentColor = color,
                    shape = MaterialTheme.shapes.small
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(48.dp)
            )
        }
    }
}

@Composable
fun DeviceInfoCard(info: DeviceInfo, uptime: String) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Device Information",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(16.dp))
            
            DeviceInfoRow("Model", info.model)
            DeviceInfoRow("Manufacturer", info.manufacturer)
            DeviceInfoRow("Brand", info.brand)
            DeviceInfoRow("Android Version", info.androidVersion)
            DeviceInfoRow("API Level", info.apiLevel.toString())
            DeviceInfoRow("Security Patch", info.securityPatch)
            DeviceInfoRow("Build", info.buildFingerprint)
            DeviceInfoRow("Board", info.board)
            DeviceInfoRow("Hardware", info.hardware)
            DeviceInfoRow("Resolution", info.resolution)
            DeviceInfoRow("Density", info.density)
            DeviceInfoRow("Uptime", uptime)
        }
    }
}

@Composable
fun DeviceInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1.5f)
        )
    }
}

@Composable
fun CapabilitiesCard(level: PrivilegeLevel) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Capabilities",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(16.dp))
            
            CapabilityItem("Contacts, SMS, Call Logs, Calendar", true)
            CapabilityItem("App Data Backup", level == PrivilegeLevel.ROOTED)
            CapabilityItem("Partition Backup", level == PrivilegeLevel.ROOTED)
        }
    }
}

@Composable
fun CapabilityItem(label: String, isEnabled: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (isEnabled) Icons.Default.CheckCircle else Icons.Default.Lock,
            contentDescription = null,
            tint = if (isEnabled) Color(0xFF4CAF50) else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (isEnabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
        )
    }
}
