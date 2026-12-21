package com.safebackup.app.data.contentprovider

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CalendarWriter @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun restoreCalendarEvents(events: List<CalendarEventEntry>): WriteResult = withContext(Dispatchers.IO) {
        var inserted = 0
        var skipped = 0
        var failed = 0
        val errors = mutableListOf<String>()

        val calendarId = getOrCreateLocalCalendarId()
        if (calendarId == -1L) {
            return@withContext WriteResult(failed = events.size, errors = listOf("Could not find or create local calendar"))
        }

        events.forEach { event ->
            try {
                if (isDuplicate(event, calendarId)) {
                    skipped++
                } else {
                    val values = ContentValues().apply {
                        put(CalendarContract.Events.CALENDAR_ID, calendarId)
                        put(CalendarContract.Events.TITLE, event.title)
                        put(CalendarContract.Events.DESCRIPTION, event.description)
                        put(CalendarContract.Events.DTSTART, event.startMillis)
                        put(CalendarContract.Events.DTEND, event.endMillis)
                        put(CalendarContract.Events.EVENT_LOCATION, event.location)
                        put(CalendarContract.Events.ALL_DAY, if (event.isAllDay) 1 else 0)
                        put(CalendarContract.Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().id)
                    }
                    context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                    inserted++
                }
            } catch (e: Exception) {
                failed++
                errors.add("Failed to restore ${event.title}: ${e.message}")
            }
        }

        WriteResult(inserted, skipped, failed, errors)
    }

    private fun getOrCreateLocalCalendarId(): Long {
        val projection = arrayOf(CalendarContract.Calendars._ID)
        val selection = "${CalendarContract.Calendars.ACCOUNT_NAME} = ? AND ${CalendarContract.Calendars.ACCOUNT_TYPE} = ?"
        val selectionArgs = arrayOf(CALENDAR_ACCOUNT, CalendarContract.ACCOUNT_TYPE_LOCAL)
        
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection, selection, selectionArgs, null
        )?.use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }

        // Create new
        val values = ContentValues().apply {
            put(CalendarContract.Calendars.ACCOUNT_NAME, CALENDAR_ACCOUNT)
            put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(CalendarContract.Calendars.NAME, "SystemVault Local")
            put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, "SystemVault Local")
            put(CalendarContract.Calendars.CALENDAR_COLOR, 0xFF1A237E.toInt())
            put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
            put(CalendarContract.Calendars.OWNER_ACCOUNT, CALENDAR_ACCOUNT)
            put(CalendarContract.Calendars.VISIBLE, 1)
            put(CalendarContract.Calendars.SYNC_EVENTS, 1)
        }

        val uri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, CALENDAR_ACCOUNT)
            .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()

        return context.contentResolver.insert(uri, values)?.lastPathSegment?.toLong() ?: -1L
    }

    private companion object {
        const val CALENDAR_ACCOUNT = "SystemVault"
    }

    private fun isDuplicate(event: CalendarEventEntry, calendarId: Long): Boolean {
        val cursor = context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(CalendarContract.Events._ID),
            "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.TITLE} = ? AND ${CalendarContract.Events.DTSTART} = ?",
            arrayOf(calendarId.toString(), event.title, event.startMillis.toString()),
            null
        )
        return cursor?.use { it.count > 0 } ?: false
    }
}
