package com.safebackup.app.core.storage

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataStore: DataStore<Preferences>
) {
    /**
     * Secrets (API key, stored passphrase, verifier) live only in
     * EncryptedSharedPreferences. If the Keystore-backed file cannot be opened
     * (e.g. after a backup/restore to another device) it is reset once; if that
     * also fails, secrets are not persisted rather than written in plaintext.
     */
    private val encryptedPrefs: SharedPreferences? by lazy {
        // Older builds fell back to this plaintext file; make sure it is gone.
        context.deleteSharedPreferences(LEGACY_PLAINTEXT_PREFS)
        try {
            createEncryptedPrefs()
        } catch (e: Exception) {
            Log.e("AppPreferences", "EncryptedSharedPreferences unreadable, resetting", e)
            try {
                context.deleteSharedPreferences(SECURE_PREFS)
                createEncryptedPrefs()
            } catch (e2: Exception) {
                Log.e("AppPreferences", "EncryptedSharedPreferences unavailable; secrets will not be saved", e2)
                null
            }
        }
    }

    private fun createEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            SECURE_PREFS,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private object Keys {
        val REMOTE_SERVER_URL = stringPreferencesKey("remote_server_url")
        val IS_REMOTE_SYNC_ENABLED = booleanPreferencesKey("is_remote_sync_enabled")
        val AUTO_BACKUP_INTERVAL = stringPreferencesKey("auto_backup_interval")
        val IS_ENCRYPTION_CONFIGURED = booleanPreferencesKey("is_encryption_configured")
    }

    // DataStore values
    val remoteServerUrl: Flow<String> = dataStore.data
        .catch { emit(handleIOError(it)) }
        .map { it[Keys.REMOTE_SERVER_URL] ?: "" }

    val isRemoteSyncEnabled: Flow<Boolean> = dataStore.data
        .catch { emit(handleIOError(it)) }
        .map { it[Keys.IS_REMOTE_SYNC_ENABLED] ?: false }

    val autoBackupInterval: Flow<AutoBackupInterval> = dataStore.data
        .catch { emit(handleIOError(it)) }
        .map { 
            val name = it[Keys.AUTO_BACKUP_INTERVAL] ?: AutoBackupInterval.OFF.name
            try { AutoBackupInterval.valueOf(name) } catch (e: Exception) { AutoBackupInterval.OFF }
        }

    val isEncryptionConfigured: Flow<Boolean> = dataStore.data
        .catch { emit(handleIOError(it)) }
        .map { it[Keys.IS_ENCRYPTION_CONFIGURED] ?: false }

    // EncryptedSharedPreferences values
    fun getRemoteApiKey(): String = encryptedPrefs?.getString("remote_api_key", "") ?: ""
    fun getEncryptionPassphraseHash(): String = encryptedPrefs?.getString("encryption_passphrase_hash", "") ?: ""

    // Setters
    suspend fun setRemoteServerUrl(url: String) {
        dataStore.edit { it[Keys.REMOTE_SERVER_URL] = url }
    }

    suspend fun setRemoteSyncEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.IS_REMOTE_SYNC_ENABLED] = enabled }
    }

    suspend fun setAutoBackupInterval(interval: AutoBackupInterval) {
        dataStore.edit { it[Keys.AUTO_BACKUP_INTERVAL] = interval.name }
    }

    suspend fun setEncryptionConfigured(configured: Boolean) {
        dataStore.edit { it[Keys.IS_ENCRYPTION_CONFIGURED] = configured }
    }

    fun setRemoteApiKey(key: String) {
        encryptedPrefs?.edit()?.putString("remote_api_key", key)?.apply()
    }

    fun setEncryptionPassphraseHash(hash: String) {
        encryptedPrefs?.edit()?.putString("encryption_passphrase_hash", hash)?.apply()
    }

    fun setStoredPassphrase(passphrase: String) {
        encryptedPrefs?.edit()?.putString("backup_passphrase", passphrase)?.apply()
    }

    fun getStoredPassphrase(): String? {
        val value = encryptedPrefs?.getString("backup_passphrase", null)
        return if (value.isNullOrBlank()) null else value
    }

    private companion object {
        const val SECURE_PREFS = "secure_settings"
        const val LEGACY_PLAINTEXT_PREFS = "settings_fallback"
    }

    private fun handleIOError(throwable: Throwable): Preferences {
        if (throwable is IOException) {
            Log.e("AppPreferences", "Error reading preferences", throwable)
            return emptyPreferences()
        }
        throw throwable
    }
}
