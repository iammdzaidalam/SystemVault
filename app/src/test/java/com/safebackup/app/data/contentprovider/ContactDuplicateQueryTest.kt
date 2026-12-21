package com.safebackup.app.data.contentprovider

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactDuplicateQueryTest {

    @Test
    fun withNumbers_usesOnePlaceholderPerNumber() {
        val q = ContactDuplicateQuery.forContact("O'Brien", listOf("+1 555", "555'; DROP TABLE data;--"))
        assertTrue(q.queryPhoneTable)
        assertEquals("display_name = ? AND data1 IN (?,?)", q.selection)
        assertArrayEquals(arrayOf("O'Brien", "+1 555", "555'; DROP TABLE data;--"), q.selectionArgs)
        assertFalse(q.selection.contains("'"))
    }

    @Test
    fun withoutNumbers_doesNotProduceEmptyInClause() {
        val q = ContactDuplicateQuery.forContact("Alice", emptyList())
        assertFalse(q.queryPhoneTable)
        assertFalse(q.selection.contains("IN"))
        assertArrayEquals(arrayOf("Alice"), q.selectionArgs)
    }

    @Test
    fun blankAndDuplicateNumbersAreIgnored() {
        val q = ContactDuplicateQuery.forContact("Bob", listOf(" 123 ", "123", "  "))
        assertEquals("display_name = ? AND data1 IN (?)", q.selection)
        assertArrayEquals(arrayOf("Bob", "123"), q.selectionArgs)

        assertFalse(ContactDuplicateQuery.forContact("Bob", listOf("", " ")).queryPhoneTable)
    }
}
