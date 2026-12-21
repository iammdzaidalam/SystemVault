package com.safebackup.app.core.partition

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.thread

@Singleton
class PartitionManager @Inject constructor() {

    /**
     * Finds the block device for a partition, checking the A/B slot suffix and
     * dynamic (logical) partitions under /dev/block/mapper. Needs root, because
     * apps cannot stat /dev/block on modern Android. Returns null if not found.
     */
    suspend fun getPartitionPath(name: String): String? = withContext(Dispatchers.IO) {
        if (!isValidPartitionName(name)) return@withContext null
        val candidates = candidatePaths(name, readSlotSuffix())
        val script = candidates.joinToString("; ") { "[ -b ${shellQuote(it)} ] && echo ${shellQuote(it)} && exit 0" } + "; exit 1"
        val result = runSu(script, timeoutSeconds = 10) ?: return@withContext null
        result.stdout.lineSequence().map { it.trim() }.firstOrNull { it in candidates }
    }

    /** Size of the block device in bytes, via `blockdev --getsize64`. */
    suspend fun getPartitionSize(partitionPath: String): Long? = withContext(Dispatchers.IO) {
        val result = runSu("blockdev --getsize64 ${shellQuote(partitionPath)}", timeoutSeconds = 10)
        if (result == null || result.exitCode != 0) null else result.stdout.trim().toLongOrNull()
    }

    /**
     * Images the whole partition into [outputFile]. dd runs as root and writes to
     * stdout; the app streams that into its own file (so the file is owned by the
     * app, not root). Succeeds only if dd exits 0 and the byte count equals the
     * block device size. The output file is deleted on failure.
     */
    suspend fun backupPartition(partitionPath: String, outputFile: File): Result<Long> = withContext(Dispatchers.IO) {
        val expectedSize = getPartitionSize(partitionPath)
            ?: return@withContext Result.failure(IOException("Could not read size of $partitionPath"))

        val process = try {
            ProcessBuilder("su", "-c", "dd if=${shellQuote(partitionPath)} bs=1048576").start()
        } catch (e: IOException) {
            return@withContext Result.failure(e)
        }
        val stderr = StringBuilder()
        val stderrReader = thread(name = "dd-stderr") {
            runCatching { process.errorStream.bufferedReader().use { stderr.append(it.readText()) } }
        }

        try {
            var written = 0L
            process.inputStream.use { input ->
                outputFile.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 20)
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n == -1) break
                        output.write(buffer, 0, n)
                        written += n
                    }
                }
            }
            val exitCode = process.waitFor()
            stderrReader.join(5_000)
            when {
                exitCode != 0 -> throw IOException("dd exited with $exitCode: ${stderr.toString().trim()}")
                written != expectedSize -> throw IOException("Image is $written bytes, partition is $expectedSize bytes")
            }
            Result.success(written)
        } catch (e: Throwable) {
            process.destroy()
            outputFile.delete()
            if (e is kotlinx.coroutines.CancellationException) throw e
            Result.failure(e)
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

    private fun readSlotSuffix(): String = try {
        val process = ProcessBuilder("getprop", "ro.boot.slot_suffix").start()
        val value = process.inputStream.bufferedReader().use { it.readText().trim() }
        process.waitFor(2, TimeUnit.SECONDS)
        if (value.matches(Regex("_[ab]"))) value else ""
    } catch (e: Exception) {
        ""
    }

    private class ShellResult(val exitCode: Int, val stdout: String)

    private fun runSu(command: String, timeoutSeconds: Long): ShellResult? = try {
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        val output = StringBuilder()
        val reader = thread { runCatching { process.inputStream.bufferedReader().use { output.append(it.readText()) } } }
        if (process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            reader.join(1_000)
            ShellResult(process.exitValue(), output.toString())
        } else {
            process.destroy()
            null
        }
    } catch (e: Exception) {
        null
    }

    companion object {
        private val PARTITION_NAME = Regex("[A-Za-z0-9_.-]{1,64}")

        fun isValidPartitionName(name: String): Boolean = PARTITION_NAME.matches(name) && name != "." && name != ".."

        /** Wraps [value] in single quotes so a POSIX shell treats it as one literal word. */
        fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

        fun candidatePaths(name: String, slotSuffix: String): List<String> {
            val names = if (slotSuffix.isNotEmpty()) listOf(name + slotSuffix, name) else listOf(name)
            val dirs = listOf(
                "/dev/block/by-name",
                "/dev/block/bootdevice/by-name",
                "/dev/block/platform/soc/by-name",
                "/dev/block/platform/soc.0/by-name",
                "/dev/block/mapper" // dynamic partitions (system, vendor, ... inside "super")
            )
            return names.flatMap { n -> dirs.map { "$it/$n" } }
        }
    }
}
