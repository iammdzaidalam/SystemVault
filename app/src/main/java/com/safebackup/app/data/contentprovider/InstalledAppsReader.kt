package com.safebackup.app.data.contentprovider

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.safebackup.app.core.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class AppEntry(
    val packageName: String,
    val label: String,
    val versionName: String?,
    val versionCode: Long,
    val firstInstallTime: Long,
    val installerPackage: String?
)

@Serializable
data class AppsBackupData(
    val apps: List<AppEntry>,
    val count: Int
)

@Singleton
class InstalledAppsReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appLogger: AppLogger
) {
    suspend fun readAll(): AppsBackupData = withContext(Dispatchers.IO) {
        val apps = mutableListOf<AppEntry>()
        val pm = context.packageManager

        try {
            val installedApps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            for (appInfo in installedApps) {
                // Filter out system apps
                if ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) continue

                val packageName = appInfo.packageName
                val label = pm.getApplicationLabel(appInfo).toString()
                
                var versionName: String? = null
                var versionCode: Long = 0
                var firstInstallTime: Long = 0
                var installerPackage: String? = null

                try {
                    val packageInfo = pm.getPackageInfo(packageName, 0)
                    versionName = packageInfo.versionName
                    versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        packageInfo.longVersionCode
                    } else {
                        @Suppress("DEPRECATION")
                        packageInfo.versionCode.toLong()
                    }
                    firstInstallTime = packageInfo.firstInstallTime
                    installerPackage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        pm.getInstallSourceInfo(packageName).installingPackageName
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getInstallerPackageName(packageName)
                    }
                } catch (e: Exception) {
                    // Ignore errors for individual apps
                }

                apps.add(AppEntry(packageName, label, versionName, versionCode, firstInstallTime, installerPackage))
            }
        } catch (e: Exception) {
            appLogger.error("APPS", detail = "Error listing installed apps", throwable = e)
        }

        AppsBackupData(apps, apps.size)
    }
}
