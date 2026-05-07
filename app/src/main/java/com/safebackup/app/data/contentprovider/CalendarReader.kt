package com.safebackup.app.data.contentprovider

import android.content.Context
import android.provider.CalendarContract
import com.safebackup.app.core.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class CalendarEventEntry(
    val title: String,
    val description: String?,
    val startMillis: Long,
    val endMillis: Long,
    val location: String?,
    val isAllDay: Boolean,
    val calendarName: String
)

@Serializable
data class CalendarBackupData(
    val events: List<CalendarEventEntry>,
    val count: Int
)

@Singleton
class CalendarReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appLogger: AppLogger
) {
    suspend fun readAll(): CalendarBackupData = withContext(Dispatchers.IO) {
        val events = mutableListOf<CalendarEventEntry>()

        try {
            val cursor = context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                null, null, null, null
            )

            cursor?.use { c ->
                val titleIndex = c.getColumnIndex(CalendarContract.Events.TITLE)
                val descIndex = c.getColumnIndex(CalendarContract.Events.DESCRIPTION)
                val startIndex = c.getColumnIndex(CalendarContract.Events.DTSTART)
                val endIndex = c.getColumnIndex(CalendarContract.Events.DTEND)
                val locIndex = c.getColumnIndex(CalendarContract.Events.EVENT_LOCATION)
                val allDayIndex = c.getColumnIndex(CalendarContract.Events.ALL_DAY)
                val calNameIndex = c.getColumnIndex(CalendarContract.Events.CALENDAR_DISPLAY_NAME)

                while (c.moveToNext()) {
                    val title = c.getString(titleIndex) ?: "No Title"
                    val description = c.getString(descIndex)
                    val start = c.getLong(startIndex)
                    val end = c.getLong(endIndex)
                    val location = c.getString(locIndex)
                    val isAllDay = c.getInt(allDayIndex) == 1
                    val calName = c.getString(calNameIndex) ?: "Unknown"

                    events.add(CalendarEventEntry(title, description, start, end, location, isAllDay, calName))
                }
            }
        } catch (e: SecurityException) {
            appLogger.warn("CALENDAR", detail = "Permission denied for calendar access")
        } catch (e: Exception) {
            appLogger.error("CALENDAR", detail = "Error reading calendar", throwable = e)
        }

        CalendarBackupData(events, events.size)
    }
}
