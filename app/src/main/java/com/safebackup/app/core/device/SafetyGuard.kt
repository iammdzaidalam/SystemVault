package com.safebackup.app.core.device

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import com.safebackup.app.core.partition.PartitionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class SafetyReport(
    val isSafe: Boolean,
    val risks: List<String>
)

@Singleton
class SafetyGuard @Inject constructor(
    @ApplicationContext private val context: Context,
    private val partitionManager: PartitionManager
) {
    companion object {
        private const val MIN_BATTERY_PERCENT = 50
        private const val HIGH_BATTERY_PERCENT = 80
        private const val MIN_FREE_SPACE_MB = 500L
    }

    suspend fun runPreFlightChecks(partitions: List<String>): SafetyReport = withContext(Dispatchers.IO) {
        val risks = mutableListOf<String>()

        checkBattery(risks)
        val totalPartitionBytes = checkPartitionAccess(partitions, risks)
        checkDiskSpace(totalPartitionBytes, risks)

        SafetyReport(isSafe = risks.isEmpty(), risks = risks)
    }

    private fun checkBattery(risks: MutableList<String>) {
        val batteryStatus = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return

        val level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val plugged = batteryStatus.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)

        if (level < 0 || scale <= 0) return

        val percent = (level * 100) / scale
        val isCharging = plugged == BatteryManager.BATTERY_PLUGGED_AC
                || plugged == BatteryManager.BATTERY_PLUGGED_USB
                || plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS

        if (percent < MIN_BATTERY_PERCENT) {
            risks.add("Battery at $percent%. Partition imaging requires at least $MIN_BATTERY_PERCENT% to prevent mid-write failure.")
        }

        if (!isCharging && percent < HIGH_BATTERY_PERCENT) {
            risks.add("Device is not charging (battery $percent%). Connect a charger before partition backup to avoid interruption.")
        }
    }

    private fun checkDiskSpace(partitionBytes: Long, risks: MutableList<String>) {
        try {
            val stat = StatFs(Environment.getDataDirectory().path)
            val freeBytes = stat.availableBlocksLong * stat.blockSizeLong
            val freeMb = freeBytes / (1024 * 1024)
            // Raw image in the cache plus the encrypted archive, plus headroom.
            val neededMb = (partitionBytes * 2) / (1024 * 1024) + MIN_FREE_SPACE_MB

            if (freeMb < neededMb) {
                risks.add("Only ${freeMb}MB free storage. Imaging these partitions needs about ${neededMb}MB.")
            }
        } catch (e: Exception) {
            risks.add("Unable to verify free storage: ${e.message}")
        }
    }

    /** Returns the total size of the partitions that were found. */
    private suspend fun checkPartitionAccess(partitions: List<String>, risks: MutableList<String>): Long {
        var total = 0L
        for (name in partitions) {
            val path = partitionManager.getPartitionPath(name)
            if (path == null) {
                risks.add("Partition '$name' not found on this device. Cannot image a missing partition.")
                continue
            }

            if (!isPartitionReadable(path)) {
                risks.add("Partition '$name' at $path is not readable. Aborting to prevent data corruption.")
                continue
            }

            val size = partitionManager.getPartitionSize(path)
            if (size == null || size <= 0) {
                risks.add("Could not determine the size of partition '$name'.")
            } else {
                total += size
            }
        }
        return total
    }

    private suspend fun isPartitionReadable(path: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "test -r ${PartitionManager.shellQuote(path)} && echo OK"))
            val completed = process.waitFor(5, TimeUnit.SECONDS)
            if (completed) {
                val output = process.inputStream.bufferedReader().readText().trim()
                output == "OK"
            } else {
                process.destroy()
                false
            }
        } catch (e: Exception) {
            false
        }
    }
}
