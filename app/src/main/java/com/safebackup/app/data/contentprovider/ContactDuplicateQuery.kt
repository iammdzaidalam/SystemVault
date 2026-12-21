package com.safebackup.app.data.contentprovider

/**
 * Selection used to check whether a contact already exists. All values go
 * through selection arguments, never into the SQL string.
 *
 * Contacts with phone numbers are matched on the Phone table (same display name
 * and any of the numbers). Contacts without numbers are matched on the Contacts
 * table by display name among contacts that have no phone number.
 */
data class ContactDuplicateQuery(
    val queryPhoneTable: Boolean,
    val selection: String,
    val selectionArgs: Array<String>
) {
    override fun equals(other: Any?): Boolean =
        other is ContactDuplicateQuery && queryPhoneTable == other.queryPhoneTable &&
            selection == other.selection && selectionArgs.contentEquals(other.selectionArgs)

    override fun hashCode(): Int = (queryPhoneTable.hashCode() * 31 + selection.hashCode()) * 31 + selectionArgs.contentHashCode()

    companion object {
        // Column names from ContactsContract, inlined so this stays a plain JVM class.
        private const val DISPLAY_NAME = "display_name"
        private const val NUMBER = "data1"
        private const val HAS_PHONE_NUMBER = "has_phone_number"

        fun forContact(displayName: String, phoneNumbers: List<String>): ContactDuplicateQuery {
            val numbers = phoneNumbers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (numbers.isEmpty()) {
                return ContactDuplicateQuery(
                    queryPhoneTable = false,
                    selection = "$DISPLAY_NAME = ? AND $HAS_PHONE_NUMBER = 0",
                    selectionArgs = arrayOf(displayName)
                )
            }
            val placeholders = numbers.joinToString(",") { "?" }
            return ContactDuplicateQuery(
                queryPhoneTable = true,
                selection = "$DISPLAY_NAME = ? AND $NUMBER IN ($placeholders)",
                selectionArgs = arrayOf(displayName) + numbers
            )
        }
    }
}
