package com.safebackup.app.core.device

import android.content.Context
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RootDetector @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private var cachedLevel: PrivilegeLevel? = null

    suspend fun detectPrivilegeLevel(): PrivilegeLevel = withContext(Dispatchers.IO) {
        cachedLevel?.let { return@withContext it }

        val level = try {
            if (checkSuCommand()) {
                PrivilegeLevel.ROOTED
            } else if (checkSuFiles()) {
                PrivilegeLevel.ROOTED
            } else if (checkMagisk()) {
                PrivilegeLevel.ROOTED
            } else if (checkAdbEnabled()) {
                PrivilegeLevel.ADB_ENABLED
            } else {
                PrivilegeLevel.STOCK
            }
        } catch (e: Exception) {
            PrivilegeLevel.STOCK
        }
        
        cachedLevel = level
        level
    }

    fun refresh() {
        cachedLevel = null
    }

    private fun checkSuCommand(): Boolean {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val completed = process.waitFor(5, TimeUnit.SECONDS)
            if (completed) {
                val output = process.inputStream.bufferedReader().readText()
                output.contains("uid=0")
            } else {
                process.destroy()
                false
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun checkSuFiles(): Boolean {
        val paths = arrayOf(
            "/system/xbin/su",
            "/system/bin/su",
            "/sbin/su",
            "/data/local/xbin/su",
            "/data/local/bin/su"
        )
        return paths.any { File(it).exists() }
    }

    private fun checkMagisk(): Boolean {
        return File("/data/adb/magisk").exists()
    }

    private fun checkAdbEnabled(): Boolean {
        return Settings.Secure.getInt(
            context.contentResolver,
            Settings.Global.ADB_ENABLED,
            0
        ) == 1
    }
}
