package com.safebackup.app.core.partition

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PartitionManager @Inject constructor() {

    /**
     * Logic to find partition path.
     * On many devices, boot and system are in /dev/block/by-name/
     * On emulators, things like 'super' are used instead.
     */
    suspend fun getPartitionPath(name: String): String? = withContext(Dispatchers.IO) {
        val candidates = listOf(
            "/dev/block/by-name/$name",
            "/dev/block/platform/soc/by-name/$name",
            "/dev/block/platform/soc.0/by-name/$name",
            // Emulator specifics
            "/dev/block/by-name/super" // Modern dynamic partitions
        )
        candidates.find { File(it).exists() }
    }

    suspend fun backupPartition(partitionPath: String, outputFile: File): Boolean = withContext(Dispatchers.IO) {
        try {
            // Use dd for raw image. requires su.
            val command = "dd if=$partitionPath of=${outputFile.absolutePath} bs=4096 count=1024" 
            // Note: Limited count=1024 for demo/test purposes to avoid filling disk. 
            // In production, we'd remove count or use compression.

            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
            val result = process.waitFor()
            result == 0
        } catch (e: Exception) {
            false
        }
    }
    
    suspend fun getAvailablePartitions(): List<String> = withContext(Dispatchers.IO) {
        val dir = File("/dev/block/by-name")
        if (dir.exists() && dir.isDirectory) {
            dir.list()?.toList() ?: emptyList()
        } else {
            emptyList()
        }
    }
}
