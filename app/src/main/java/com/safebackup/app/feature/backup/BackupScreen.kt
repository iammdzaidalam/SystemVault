package com.safebackup.app.feature.backup

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import com.safebackup.app.core.device.PrivilegeLevel
import com.safebackup.app.data.db.BackupRecord
import com.safebackup.app.feature.backup.domain.BackupConfig
import com.safebackup.app.feature.backup.domain.BackupProgress
import com.safebackup.app.feature.backup.domain.BackupResult
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun BackupScreen(
    viewModel: BackupViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var showPassphraseDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    var pendingPassphrase by remember { mutableStateOf<String?>(null) }

    // Ask only for the permissions the selected data types need, when the user starts a backup.
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val passphrase = pendingPassphrase ?: return@rememberLauncherForActivityResult
        pendingPassphrase = null
        val denied = BACKUP_PERMISSIONS.filterValues { results[it] == false }.keys
        viewModel.startBackup(passphrase, skippedForPermission = denied)
    }

    fun startWithPermissions(passphrase: String) {
        val config = viewModel.currentConfig()
        val needed = BACKUP_PERMISSIONS
            .filterKeys { config.isEnabled(it) }
            .values
            .filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isEmpty()) {
            viewModel.startBackup(passphrase)
        } else {
            pendingPassphrase = passphrase
            launcher.launch(needed.toTypedArray())
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            InfoBanner(uiState.privilegeLevel)
        }

        if (!uiState.isEncryptionConfigured) {
            item {
                EncryptionWarningCard()
            }
        }

        item {
            DataTypeToggles(
                config = uiState.config,
                onToggle = { type, enabled -> viewModel.toggleDataType(type, enabled) }
            )
        }

        item {
            Button(
                onClick = { showPassphraseDialog = true },
                modifier = Modifier.fillMaxWidth(),
                enabled = !uiState.isRunning && uiState.isEncryptionConfigured
            ) {
                if (uiState.isRunning && !uiState.isUploading) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.White)
                } else {
                    Text("Back Up Now")
                }
            }
        }

        uiState.progress?.let { progress ->
            if (uiState.isRunning) {
                item {
                    BackupProgressSection(progress)
                }
            }
        }

        uiState.lastResult?.let { result ->
            item {
                BackupResultCard(result)
            }
        }

        if (uiState.recentBackups.isNotEmpty()) {
            item {
                Text("Recent Backups", style = MaterialTheme.typography.titleMedium)
            }
            items(uiState.recentBackups, key = { it.id }) { record ->
                RecentBackupCard(
                    record = record,
                    onUploadClick = { viewModel.uploadBackup(record) }
                )
            }
        }
    }

    if (showPassphraseDialog) {
        PassphraseEntryDialog(
            onDismiss = { showPassphraseDialog = false },
            onConfirm = {
                showPassphraseDialog = false
                startWithPermissions(it)
            }
        )
    }

    uiState.errorMessage?.let { error ->
        AlertDialog(
            onDismissRequest = { viewModel.clearError() },
            title = { Text("Backup") },
            text = { Text(error) },
            confirmButton = {
                TextButton(onClick = { viewModel.clearError() }) {
                    Text("OK")
                }
            }
        )
    }
}

private val BACKUP_PERMISSIONS: Map<String, String> = mapOf(
    "contacts" to Manifest.permission.READ_CONTACTS,
    "sms" to Manifest.permission.READ_SMS,
    "calllogs" to Manifest.permission.READ_CALL_LOG,
    "calendar" to Manifest.permission.READ_CALENDAR
)

private fun BackupConfig.isEnabled(type: String): Boolean = when (type) {
    "contacts" -> includeContacts
    "sms" -> includeSms
    "calllogs" -> includeCallLogs
    "calendar" -> includeCalendar
    else -> false
}

@Composable
fun InfoBanner(level: PrivilegeLevel) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Info, contentDescription = null)
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = "Backing up as ${level.name}. Some features like App Data backup require root access.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
fun EncryptionWarningCard() {
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Encryption Required", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Set an encryption passphrase in Settings before backing up.", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun DataTypeToggles(
    config: BackupConfig,
    onToggle: (String, Boolean) -> Unit
) {
    ElevatedCard {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Data Types", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            ToggleItem("Contacts", config.includeContacts) { onToggle("contacts", it) }
            ToggleItem("SMS", config.includeSms) { onToggle("sms", it) }
            ToggleItem("Call Logs", config.includeCallLogs) { onToggle("calllogs", it) }
            ToggleItem("Calendar", config.includeCalendar) { onToggle("calendar", it) }
            ToggleItem("Installed Apps", config.includeAppsList) { onToggle("apps", it) }
            
            if (config.privilegeLevel == "ROOTED") {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text("OS Partitions (Root)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                ToggleItem("System Partition", config.includeSystem) { onToggle("system", it) }
                ToggleItem("Boot Partition", config.includeBoot) { onToggle("boot", it) }
            }
        }
    }
}

@Composable
fun ToggleItem(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun BackupProgressSection(progress: BackupProgress) {
    Column(modifier = Modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            progress = { progress.overallProgress },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = progress.currentStep, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun BackupResultCard(result: BackupResult) {
    val color = if (result.success) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        border = androidx.compose.foundation.BorderStroke(1.dp, color)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = if (result.success) "Backup Completed" else "Backup Failed",
                style = MaterialTheme.typography.titleMedium,
                color = color,
                fontWeight = FontWeight.Bold
            )
            if (result.success) {
                Spacer(modifier = Modifier.height(8.dp))
                result.dataTypeCounts.forEach { (type, count) ->
                    Text("$type: $count items", style = MaterialTheme.typography.bodySmall)
                }
                Text("Size: ${formatSize(result.archiveSizeBytes)}", style = MaterialTheme.typography.bodySmall)
                Text("Duration: ${result.durationMs}ms", style = MaterialTheme.typography.bodySmall)
            }
            result.errors.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun RecentBackupCard(
    record: BackupRecord,
    onUploadClick: () -> Unit
) {
    val timestamp = remember(record.timestamp) {
        try {
            val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(record.timestamp), ZoneId.systemDefault())
            dt.format(DateTimeFormatter.ofPattern("MMM dd, hh:mm a", Locale.getDefault()))
        } catch (e: Exception) {
            "Time unavailable"
        }
    }
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.History, contentDescription = null)
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(timestamp, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    val statusText = if (record.isUploadedToRemote) "SYNCED" else record.status
                    Text("${formatSize(record.archiveSizeBytes)} • $statusText", style = MaterialTheme.typography.labelSmall)
                }
            }

            if (!record.isUploadedToRemote && record.status == "COMPLETED") {
                IconButton(onClick = onUploadClick) {
                    Icon(Icons.Default.CloudUpload, contentDescription = "Upload to remote", tint = MaterialTheme.colorScheme.primary)
                }
            } else if (record.isUploadedToRemote) {
                Icon(Icons.Default.CloudDone, contentDescription = "Uploaded", tint = Color(0xFF4CAF50), modifier = Modifier.padding(8.dp))
            }
        }
    }
}

@Composable
fun PassphraseEntryDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var passphrase by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter Passphrase") },
        text = {
            OutlinedTextField(
                value = passphrase,
                onValueChange = { passphrase = it },
                label = { Text("Encryption Passphrase") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(passphrase) }, enabled = passphrase.isNotEmpty()) {
                Text("Confirm")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun formatSize(size: Long): String {
    if (size <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (Math.log10(size.toDouble()) / Math.log10(1024.0)).toInt()
    return String.format(Locale.getDefault(), "%.2f %s", size / Math.pow(1024.0, digitGroups.toDouble()), units[digitGroups])
}
