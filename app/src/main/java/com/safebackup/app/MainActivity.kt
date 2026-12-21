package com.safebackup.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.lifecycleScope
import com.safebackup.app.core.device.DeviceInfoProvider
import com.safebackup.app.core.logging.AppLogger
import com.safebackup.app.feature.backup.BackupScreen
import com.safebackup.app.feature.deviceinfo.DeviceInfoScreen
import com.safebackup.app.feature.logs.LogsScreen
import com.safebackup.app.feature.restore.RestoreScreen
import com.safebackup.app.feature.settings.SettingsScreen
import com.safebackup.app.ui.Screen
import com.safebackup.app.ui.theme.SystemVaultTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var appLogger: AppLogger
    @Inject lateinit var deviceInfoProvider: DeviceInfoProvider

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        lifecycleScope.launch {
            val info = deviceInfoProvider.getDeviceInfo()
            appLogger.info(
                operation = "SYSTEM",
                detail = "App started. Device: ${info.model}, Android ${info.androidVersion}, Privilege: ${info.apiLevel}"
            )
        }

        enableEdgeToEdge()
        setContent {
            SystemVaultTheme {
                MainScreen()
            }
        }
    }
}

@Composable
fun MainScreen() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    Scaffold(
        bottomBar = {
            NavigationBar {
                Screen.items.forEach { screen ->
                    NavigationBarItem(
                        icon = { Icon(screen.icon, contentDescription = screen.label) },
                        label = { Text(screen.label) },
                        selected = currentDestination?.hierarchy?.any { it.route == screen.route } == true,
                        onClick = {
                            navController.navigate(screen.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.DeviceInfo.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.DeviceInfo.route) { DeviceInfoScreen() }
            composable(Screen.Backup.route) { BackupScreen() }
            composable(Screen.Restore.route) { RestoreScreen() }
            composable(Screen.Logs.route) { LogsScreen() }
            composable(Screen.Settings.route) { SettingsScreen() }
        }
    }
}

@Composable
fun PlaceholderScreen(name: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Text(text = name)
    }
}
