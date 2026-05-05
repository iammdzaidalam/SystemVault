package com.safebackup.app.core.device

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class DeviceInfo(
    val model: String,
    val manufacturer: String,
    val brand: String,
    val androidVersion: String,
    val apiLevel: Int,
    val buildFingerprint: String,
    val board: String,
    val hardware: String,
    val resolution: String,
    val density: String,
    val securityPatch: String,
    val uptime: String
)

@Singleton
class DeviceInfoProvider @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun getDeviceInfo(): DeviceInfo {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getMetrics(metrics)

        return DeviceInfo(
            model = Build.MODEL,
            manufacturer = Build.MANUFACTURER,
            brand = Build.BRAND,
            androidVersion = Build.VERSION.RELEASE,
            apiLevel = Build.VERSION.SDK_INT,
            buildFingerprint = Build.FINGERPRINT,
            board = Build.BOARD,
            hardware = Build.HARDWARE,
            resolution = "${metrics.widthPixels}x${metrics.heightPixels}",
            density = "${metrics.densityDpi} dpi",
            securityPatch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Build.VERSION.SECURITY_PATCH
            } else {
                "Unknown"
            },
            uptime = getUptime()
        )
    }

    fun getUptime(): String {
        return formatUptime(SystemClock.elapsedRealtime())
    }

    private fun formatUptime(millis: Long): String {
        val seconds = millis / 1000
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val remainingSeconds = seconds % 60
        return String.format("%02d:%02d:%02d", hours, minutes, remainingSeconds)
    }
}
