package com.safebackup.app.feature.restore

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.safebackup.app.sms.DefaultSmsRole
import androidx.hilt.navigation.compose.hiltViewModel
import com.safebackup.app.data.db.BackupRecord
import com.safebackup.app.data.remote.RemoteBackup
import com.safebackup.app.feature.restore.domain.PreRestorePreview
import com.safebackup.app.feature.restore.domain.RestoreConfig
import com.safebackup.app.feature.restore.domain.RestoreProgress
import com.safebackup.app.feature.restore.domain.RestoreResult
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.*

@Composable
fun RestoreScreen(
    viewModel: RestoreViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedTab by remember { mutableStateOf(0) }
    var showPassphraseDialogForPreview by remember { mutableStateOf<BackupRecord?>(null) }
    var showConfirmRestoreDialog by remember { mutableStateOf(false) }
    var restorePassphrase by remember { mutableStateOf("") }

    val context = LocalContext.current
    var showSmsRoleDialog by remember { mutableStateOf(false) }
    var previousSmsPackage by rememberSaveable { mutableStateOf<String?>(null) }
    var showSmsSwitchBack by rememberSaveable { mutableStateOf(false) }

    val restorePermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val denied = RESTORE_PERMISSIONS.filter { (_, perms) -> perms.any { results[it] == false } }.keys
        denied.forEach { viewModel.toggleDataType(it, false) }
        viewModel.confirmAndRestore(restorePassphrase, skippedForPermission = denied)
    }

    fun requestPermissionsAndRestore() {
        val config = viewModel.currentConfig()
        val needed = RESTORE_PERMISSIONS
            .filterKeys { config.isEnabled(it) }
            .values.flatten()
            .filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isEmpty()) {
            viewModel.confirmAndRestore(restorePassphrase)
        } else {
            restorePermissions.launch(needed.toTypedArray())
        }
    }

    val smsRoleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (DefaultSmsRole.isDefault(context)) {
            showSmsSwitchBack = true
        } else {
            viewModel.toggleDataType("sms", false)
        }
        requestPermissionsAndRestore()
    }

    fun startRestoreFlow() {
        val state = viewModel.uiState.value
        val wantsSms = viewModel.currentConfig().restoreSms && state.preview?.availableDataTypes?.containsKey("sms") == true
        if (wantsSms && !DefaultSmsRole.isDefault(context)) {
            showSmsRoleDialog = true
        } else {
            requestPermissionsAndRestore()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (uiState.selectedBackup == null) {
            Column {
                SecondaryTabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Local") })
                    Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Remote") })
                }
                
                if (selectedTab == 0) {
                    BackupSelectionList(
                        backups = uiState.availableBackups,
                        onBackupSelected = { showPassphraseDialogForPreview = it }
                    )
                } else {
                    RemoteBackupList(
                        backups = uiState.remoteBackups,
                        isRefreshing = uiState.isRefreshingRemote,
                        onRefresh = { viewModel.refreshRemoteBackups() },
                        onDownload = { viewModel.downloadRemoteBackup(it) }
                    )
                }
            }
        } else {
            RestorePreviewAndActions(
                preview = uiState.preview!!,
                config = uiState.restoreConfig,
                onToggle = { type, enabled -> viewModel.toggleDataType(type, enabled) },
                onRestoreClick = { showConfirmRestoreDialog = true },
                onCancel = { viewModel.dismissResult() },
                isRunning = uiState.isRunning,
                progress = uiState.progress,
                result = uiState.result
            )
        }

        if (showPassphraseDialogForPreview != null) {
            PassphraseInputDialog(
                title = "Unlock Backup",
                onDismiss = { showPassphraseDialogForPreview = null },
                onConfirm = {
                    restorePassphrase = it
                    viewModel.selectBackup(showPassphraseDialogForPreview!!, it)
                    showPassphraseDialogForPreview = null
                }
            )
        }

        if (showConfirmRestoreDialog) {
            AlertDialog(
                onDismissRequest = { showConfirmRestoreDialog = false },
                title = { Text("Confirm Restore") },
                text = { Text("This will restore the selected data types. Existing data will be preserved. Continue?") },
                confirmButton = {
                    Button(onClick = {
                        showConfirmRestoreDialog = false
                        startRestoreFlow()
                    }) {
                        Text("Restore")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showConfirmRestoreDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showSmsRoleDialog) {
            AlertDialog(
                onDismissRequest = { showSmsRoleDialog = false },
                title = { Text("Restoring SMS") },
                text = {
                    Text(
                        "Android only lets the default SMS app write messages. SystemVault will ask to " +
                            "become your default SMS app for the restore.\n\n" +
                            "While it is the default, incoming SMS are saved to your inbox but MMS are not " +
                            "handled and no message notifications are shown. Switch back to your usual " +
                            "messaging app right after the restore."
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        showSmsRoleDialog = false
                        previousSmsPackage = DefaultSmsRole.currentDefaultPackage(context)
                        val intent = DefaultSmsRole.requestIntent(context)
                        if (intent != null) {
                            smsRoleLauncher.launch(intent)
                        } else {
                            viewModel.toggleDataType("sms", false)
                            requestPermissionsAndRestore()
                        }
                    }) { Text("Continue") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showSmsRoleDialog = false
                        viewModel.toggleDataType("sms", false)
                        requestPermissionsAndRestore()
                    }) { Text("Skip SMS") }
                }
            )
        }

        if (showSmsSwitchBack && uiState.result != null && DefaultSmsRole.isDefault(context)) {
            AlertDialog(
                onDismissRequest = { showSmsSwitchBack = false },
                title = { Text("Switch your SMS app back") },
                text = { Text("SMS restore is done. SystemVault is still your default SMS app; choose your usual messaging app again so you keep getting messages and MMS.") },
                confirmButton = {
                    Button(onClick = {
                        showSmsSwitchBack = false
                        try {
                            context.startActivity(DefaultSmsRole.switchBackIntent(previousSmsPackage))
                        } catch (e: ActivityNotFoundException) {
                            context.startActivity(Intent(Settings.ACTION_SETTINGS))
                        }
                    }) { Text("Switch back") }
                },
                dismissButton = {
                    TextButton(onClick = { showSmsSwitchBack = false }) { Text("Later") }
                }
            )
        }

        if (uiState.errorMessage != null) {
            AlertDialog(
                onDismissRequest = { viewModel.clearError() },
                title = { Text("Error") },
                text = { Text(uiState.errorMessage!!) },
                confirmButton = {
                    TextButton(onClick = { viewModel.clearError() }) {
                        Text("OK")
                    }
                }
            )
        }
    }
}

/** Runtime permissions each restorable type needs (read for the duplicate check, write to insert). */
private val RESTORE_PERMISSIONS: Map<String, List<String>> = mapOf(
    "contacts" to listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS),
    "sms" to listOf(Manifest.permission.READ_SMS),
    "calllogs" to listOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG),
    "calendar" to listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
)

private fun RestoreConfig.isEnabled(type: String): Boolean = when (type) {
    "contacts" -> restoreContacts
    "sms" -> restoreSms
    "calllogs" -> restoreCallLogs
    "calendar" -> restoreCalendar
    else -> false
}

@Composable
fun BackupSelectionList(
    backups: List<BackupRecord>,
    onBackupSelected: (BackupRecord) -> Unit
) {
    if (backups.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No local backups found", style = MaterialTheme.typography.bodyLarge)
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("Select Backup to Restore", style = MaterialTheme.typography.titleMedium)
            }
            items(backups, key = { it.id }) { record ->
                BackupRecordCard(record, onClick = { onBackupSelected(record) })
            }
        }
    }
}

@Composable
fun RemoteBackupList(
    backups: List<RemoteBackup>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onDownload: (RemoteBackup) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (backups.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (isRefreshing) {
                    CircularProgressIndicator()
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No remote backups found")
                        Button(onClick = onRefresh) { Text("Refresh") }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(backups, key = { it.id }) { remote ->
                    RemoteBackupCard(remote, onDownload = { onDownload(remote) })
                }
            }
        }
    }
}

@Composable
fun BackupRecordCard(record: BackupRecord, onClick: () -> Unit) {
    val timestamp = remember(record.timestamp) {
        try {
            val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(record.timestamp), ZoneId.systemDefault())
            dt.format(DateTimeFormatter.ofPattern("MMM dd, yyyy hh:mm a", Locale.getDefault()))
        } catch (_: Exception) {
            "Time unavailable"
        }
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(16.dp))
            Column {
                Text(timestamp, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                Text("${record.deviceModel} • ${formatSize(record.archiveSizeBytes)}", style = MaterialTheme.typography.labelSmall)
                Text(record.dataTypesIncluded.replace(",", ", "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun RemoteBackupCard(remote: RemoteBackup, onDownload: () -> Unit) {
    val timestamp = remember(remote.timestamp) {
        try {
            val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(remote.timestamp), ZoneId.systemDefault())
            dt.format(DateTimeFormatter.ofPattern("MMM dd, yyyy hh:mm a", Locale.getDefault()))
        } catch (_: Exception) {
            "Time unavailable"
        }
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(timestamp, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                Text("${remote.deviceModel} • ${formatSize(remote.archiveSizeBytes)}", style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = onDownload) {
                Icon(Icons.Default.FileDownload, contentDescription = "Download")
            }
        }
    }
}

@Composable
fun RestorePreviewAndActions(
    preview: PreRestorePreview,
    config: RestoreConfig,
    onToggle: (String, Boolean) -> Unit,
    onRestoreClick: () -> Unit,
    onCancel: () -> Unit,
    isRunning: Boolean,
    progress: RestoreProgress?,
    result: RestoreResult?
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            PreviewHeader(preview, onCancel)
        }

        if (!preview.isCompatibleDevice) {
            item {
                WarningBanner("Backup is from a different device (${preview.backupDevice}). Data may not restore correctly.")
            }
        }

        item {
            RestoreToggles(preview, config, onToggle, isEnabled = !isRunning && result == null)
        }

        item {
            if (result == null) {
                Button(
                    onClick = onRestoreClick,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isRunning && (config.restoreContacts || config.restoreSms || config.restoreCallLogs || config.restoreCalendar)
                ) {
                    if (isRunning) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.White)
                    } else {
                        Text("Restore Now")
                    }
                }
            }
        }

        progress?.let {
            if (isRunning) {
                item {
                    RestoreProgressSection(it)
                }
            }
        }

        result?.let {
            item {
                RestoreResultCard(it, onDismiss = onCancel)
            }
        }
    }
}

@Composable
fun PreviewHeader(preview: PreRestorePreview, onCancel: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text("Backup Preview", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(preview.backupDate, style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = onCancel) {
            Icon(Icons.Default.Close, contentDescription = "Cancel")
        }
    }
}

@Composable
fun RestoreToggles(
    preview: PreRestorePreview,
    config: RestoreConfig,
    onToggle: (String, Boolean) -> Unit,
    isEnabled: Boolean
) {
    ElevatedCard {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Select Data to Restore", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))

            preview.availableDataTypes.forEach { (type, count) ->
                val checked = when (type) {
                    "contacts" -> config.restoreContacts
                    "sms" -> config.restoreSms
                    "calllogs" -> config.restoreCallLogs
                    "calendar" -> config.restoreCalendar
                    "apps" -> config.restoreApps
                    else -> false
                }
                ToggleItem(
                    label = "${type.replaceFirstChar { it.uppercase() }} ($count items)",
                    checked = checked,
                    onCheckedChange = { onToggle(type, it) },
                    enabled = isEnabled
                )
            }
        }
    }
}

@Composable
fun ToggleItem(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.outline)
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
fun WarningBanner(text: String) {
    Surface(
        color = Color(0xFFFFF3E0),
        contentColor = Color(0xFFE65100),
        shape = MaterialTheme.shapes.medium
    ) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, contentDescription = null)
            Spacer(modifier = Modifier.width(16.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun RestoreProgressSection(progress: RestoreProgress) {
    Column(modifier = Modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            progress = { progress.overallProgress },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(progress.currentStep, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun RestoreResultCard(result: RestoreResult, onDismiss: () -> Unit) {
    val color = if (result.success) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        border = androidx.compose.foundation.BorderStroke(1.dp, color)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = if (result.success) "Restore Completed" else "Restore Failed",
                style = MaterialTheme.typography.titleMedium,
                color = color,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            result.writeResults.forEach { (type, res) ->
                Text(
                    "$type: ${res.inserted} inserted, ${res.skipped} skipped, ${res.failed} failed",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            val messages = result.errors + result.writeResults.values.flatMap { it.errors }.take(5)
            messages.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text("Done")
            }
        }
    }
}

@Composable
fun PassphraseInputDialog(title: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var passphrase by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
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
                Text("Unlock")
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
