package com.safebackup.app.data.contentprovider

import android.content.Context
import android.provider.Telephony
import com.safebackup.app.core.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class SmsEntry(
    val address: String,
    val body: String,
    val dateMillis: Long,
    val type: Int,
    val isRead: Boolean
)

@Serializable
data class SmsBackupData(
    val messages: List<SmsEntry>,
    val count: Int
)

@Singleton
class SmsReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appLogger: AppLogger
) {
    suspend fun readAll(): SmsBackupData = withContext(Dispatchers.IO) {
        val messages = mutableListOf<SmsEntry>()

        try {
            val cursor = context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                null, null, null, null
            )

            cursor?.use { c ->
                val addressIndex = c.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIndex = c.getColumnIndex(Telephony.Sms.BODY)
                val dateIndex = c.getColumnIndex(Telephony.Sms.DATE)
                val typeIndex = c.getColumnIndex(Telephony.Sms.TYPE)
                val readIndex = c.getColumnIndex(Telephony.Sms.READ)

                while (c.moveToNext()) {
                    val address = c.getString(addressIndex) ?: "Unknown"
                    val body = c.getString(bodyIndex) ?: ""
                    val date = c.getLong(dateIndex)
                    val type = c.getInt(typeIndex)
                    val isRead = c.getInt(readIndex) == 1

                    messages.add(SmsEntry(address, body, date, type, isRead))
                }
            }
        } catch (e: SecurityException) {
            appLogger.warn("SMS", detail = "Permission denied for SMS access")
        } catch (e: Exception) {
            appLogger.error("SMS", detail = "Error reading SMS", throwable = e)
        }

        SmsBackupData(messages, messages.size)
    }
}
