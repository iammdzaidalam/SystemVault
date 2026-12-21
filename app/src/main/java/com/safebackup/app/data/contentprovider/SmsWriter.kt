package com.safebackup.app.data.contentprovider

import android.content.ContentValues
import android.content.Context
import android.provider.Telephony
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmsWriter @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun restoreSms(messages: List<SmsEntry>): WriteResult = withContext(Dispatchers.IO) {
        val packageName = context.packageName
        val defaultSmsApp = Telephony.Sms.getDefaultSmsPackage(context)
        
        if (packageName != defaultSmsApp) {
            return@withContext WriteResult(
                failed = messages.size,
                errors = listOf("SMS restore needs SystemVault to be the default SMS app during the restore. SMS were skipped.")
            )
        }

        var inserted = 0
        var skipped = 0
        var failed = 0
        val errors = mutableListOf<String>()

        val valuesArray = mutableListOf<ContentValues>()

        messages.forEach { msg ->
            if (isDuplicate(msg)) {
                skipped++
            } else {
                val values = ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, msg.address)
                    put(Telephony.Sms.BODY, msg.body)
                    put(Telephony.Sms.DATE, msg.dateMillis)
                    put(Telephony.Sms.TYPE, msg.type)
                    put(Telephony.Sms.READ, if (msg.isRead) 1 else 0)
                }
                valuesArray.add(values)
            }
        }

        if (valuesArray.isNotEmpty()) {
            try {
                val count = context.contentResolver.bulkInsert(
                    Telephony.Sms.CONTENT_URI,
                    valuesArray.toTypedArray()
                )
                inserted = count
            } catch (e: Exception) {
                failed = valuesArray.size
                errors.add("SMS Bulk insert failed: ${e.message}")
            }
        }

        WriteResult(inserted, skipped, failed, errors)
    }

    private fun isDuplicate(msg: SmsEntry): Boolean {
        val cursor = context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID),
            "${Telephony.Sms.ADDRESS} = ? AND ${Telephony.Sms.DATE} = ? AND ${Telephony.Sms.BODY} = ?",
            arrayOf(msg.address, msg.dateMillis.toString(), msg.body),
            null
        )
        return cursor?.use { it.count > 0 } ?: false
    }
}
