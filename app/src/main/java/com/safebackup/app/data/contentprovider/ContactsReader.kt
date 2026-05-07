package com.safebackup.app.data.contentprovider

import android.content.Context
import android.provider.ContactsContract
import com.safebackup.app.core.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class ContactEntry(
    val displayName: String,
    val phoneNumbers: List<String>,
    val emails: List<String>,
    val organization: String?
)

@Serializable
data class ContactsBackupData(
    val contacts: List<ContactEntry>,
    val vCardString: String,
    val count: Int
)

@Singleton
class ContactsReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appLogger: AppLogger
) {
    suspend fun readAll(): ContactsBackupData = withContext(Dispatchers.IO) {
        val contacts = mutableListOf<ContactEntry>()
        val vCardBuilder = StringBuilder()

        try {
            val cursor = context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                null, null, null, null
            )

            cursor?.use { c ->
                val idIndex = c.getColumnIndex(ContactsContract.Contacts._ID)
                val nameIndex = c.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)

                while (c.moveToNext()) {
                    val contactId = c.getString(idIndex)
                    val displayName = c.getString(nameIndex) ?: "Unknown"

                    val phones = getPhoneNumbers(contactId)
                    val emails = getEmails(contactId)
                    val org = getOrganization(contactId)

                    val entry = ContactEntry(displayName, phones, emails, org)
                    contacts.add(entry)
                    vCardBuilder.append(generateVCard(entry))
                }
            }
        } catch (e: SecurityException) {
            appLogger.warn("CONTACTS", detail = "Permission denied for contacts access")
        } catch (e: Exception) {
            appLogger.error("CONTACTS", detail = "Error reading contacts", throwable = e)
        }

        ContactsBackupData(contacts, vCardBuilder.toString(), contacts.size)
    }

    private fun getPhoneNumbers(contactId: String): List<String> {
        val phones = mutableListOf<String>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            null,
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
            arrayOf(contactId),
            null
        )?.use { c ->
            val numberIndex = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (c.moveToNext()) {
                phones.add(c.getString(numberIndex))
            }
        }
        return phones
    }

    private fun getEmails(contactId: String): List<String> {
        val emails = mutableListOf<String>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            null,
            "${ContactsContract.CommonDataKinds.Email.CONTACT_ID} = ?",
            arrayOf(contactId),
            null
        )?.use { c ->
            val addressIndex = c.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
            while (c.moveToNext()) {
                emails.add(c.getString(addressIndex))
            }
        }
        return emails
    }

    private fun getOrganization(contactId: String): String? {
        var org: String? = null
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            null,
            "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(contactId, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE),
            null
        )?.use { c ->
            val companyIndex = c.getColumnIndex(ContactsContract.CommonDataKinds.Organization.COMPANY)
            if (c.moveToFirst()) {
                org = c.getString(companyIndex)
            }
        }
        return org
    }

    private fun generateVCard(entry: ContactEntry): String {
        return buildString {
            append("BEGIN:VCARD\n")
            append("VERSION:3.0\n")
            append("FN:${entry.displayName}\n")
            entry.phoneNumbers.forEach { append("TEL:${it}\n") }
            entry.emails.forEach { append("EMAIL:${it}\n") }
            entry.organization?.let { append("ORG:${it}\n") }
            append("END:VCARD\n")
        }
    }
}
