package com.safebackup.app.data.contentprovider

import android.content.ContentProviderOperation
import android.content.Context
import android.provider.ContactsContract
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class WriteResult(
    val inserted: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val errors: List<String> = emptyList()
)

@Singleton
class ContactsWriter @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun restoreContacts(contacts: List<ContactEntry>): WriteResult = withContext(Dispatchers.IO) {
        var inserted = 0
        var skipped = 0
        var failed = 0
        val errors = mutableListOf<String>()

        contacts.forEach { contact ->
            try {
                if (isDuplicate(contact)) {
                    skipped++
                } else {
                    val ops = ArrayList<ContentProviderOperation>()

                    ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                        .build())

                    ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, contact.displayName)
                        .build())

                    contact.phoneNumbers.forEach { phone ->
                        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone)
                            .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                            .build())
                    }

                    contact.emails.forEach { email ->
                        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email)
                            .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_HOME)
                            .build())
                    }

                    contact.organization?.let { org ->
                        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                            .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                            .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                            .withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, org)
                            .withValue(ContactsContract.CommonDataKinds.Organization.TYPE, ContactsContract.CommonDataKinds.Organization.TYPE_WORK)
                            .build())
                    }

                    context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
                    inserted++
                }
            } catch (e: Exception) {
                failed++
                errors.add("Failed to restore ${contact.displayName}: ${e.message}")
            }
        }

        WriteResult(inserted, skipped, failed, errors)
    }

    private fun isDuplicate(contact: ContactEntry): Boolean {
        val query = ContactDuplicateQuery.forContact(contact.displayName, contact.phoneNumbers)
        val uri = if (query.queryPhoneTable) {
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        } else {
            ContactsContract.Contacts.CONTENT_URI
        }
        return context.contentResolver.query(
            uri,
            arrayOf(ContactsContract.Contacts._ID),
            query.selection,
            query.selectionArgs,
            null
        )?.use { it.count > 0 } ?: false
    }
}
