package com.safebackup.app.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.safebackup.app.core.storage.AutoBackupInterval

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var showPassphraseDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SettingsSection(title = "Remote Server", icon = Icons.Default.Dns) {
                OutlinedTextField(
                    value = uiState.remoteServerUrl,
                    onValueChange = { viewModel.updateServerUrl(it) },
                    label = { Text("Server URL") },
                    placeholder = { Text("example.com or 192.168.1.1") },
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(
                            onClick = { viewModel.testServerConnection() },
                            enabled = uiState.remoteServerUrl.isNotBlank() && !uiState.isTestingConnection
                        ) {
                            if (uiState.isTestingConnection) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            } else {
                                Icon(Icons.Default.Link, contentDescription = "Test Connection")
                            }
                        }
                    }
                )
                
                if (uiState.connectionStatus != ConnectionStatus.IDLE) {
                    val (text, color) = when (uiState.connectionStatus) {
                        ConnectionStatus.SUCCESS -> "Connected" to Color(0xFF4CAF50)
                        else -> "Failed" to Color(0xFFF44336)
                    }
                    SuggestionChip(
                        onClick = { },
                        label = { Text(text) },
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            labelColor = color,
                            containerColor = color.copy(alpha = 0.1f)
                        ),
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = uiState.remoteApiKey,
                    onValueChange = { viewModel.updateApiKey(it) },
                    label = { Text("API Key") },
                    modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Enable Remote Sync")
                    Switch(
                        checked = uiState.isRemoteSyncEnabled,
                        onCheckedChange = { viewModel.toggleRemoteSync(it) },
                        enabled = uiState.remoteServerUrl.isNotBlank()
                    )
                }
            }
        }

        item {
            SettingsSection(title = "Encryption", icon = Icons.Default.Lock) {
                if (uiState.isEncryptionConfigured) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Encryption configured ✓", color = Color(0xFF4CAF50), fontWeight = FontWeight.Medium)
                        TextButton(onClick = { showPassphraseDialog = true }) {
                            Text("Change Passphrase")
                        }
                    }
                } else {
                    Button(
                        onClick = { showPassphraseDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Set Encryption Passphrase")
                    }
                }
            }
        }

        item {
            SettingsSection(title = "Auto Backup", icon = Icons.Default.AutoMode) {
                val intervals = AutoBackupInterval.entries
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    intervals.forEachIndexed { index, interval ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = intervals.size),
                            onClick = { viewModel.setAutoBackupInterval(interval) },
                            selected = uiState.autoBackupInterval == interval
                        ) {
                            Text(interval.name.lowercase().replaceFirstChar { it.uppercase() })
                        }
                    }
                }
            }
        }

        item {
            SettingsSection(title = "Storage", icon = Icons.Default.Storage) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Total Local Storage Used")
                    Text(uiState.backupSize, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        item {
            SettingsSection(title = "About", icon = Icons.Default.Info) {
                DeviceInfoRow(label = "Version", value = uiState.appVersion)
                DeviceInfoRow(label = "Developer", value = "SafeBackup Team")
                TextButton(onClick = { /* Open licenses */ }, modifier = Modifier.align(Alignment.Start)) {
                    Text("Open Source Licenses")
                }
            }
        }
    }

    if (showPassphraseDialog) {
        PassphraseDialog(
            onDismiss = { showPassphraseDialog = false },
            onSave = { 
                viewModel.setEncryptionPassphrase(it)
                showPassphraseDialog = false
            }
        )
    }
}

@Composable
fun SettingsSection(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                content = content
            )
        }
    }
}

@Composable
fun DeviceInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun PassphraseDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    val isError = passphrase.length < 8 || passphrase != confirmPassphrase

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set Passphrase") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Passphrase must be at least 8 characters long.")
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPassphrase,
                    onValueChange = { confirmPassphrase = it },
                    label = { Text("Confirm Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    isError = confirmPassphrase.isNotEmpty() && confirmPassphrase != passphrase
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(passphrase) },
                enabled = passphrase.length >= 8 && passphrase == confirmPassphrase
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
