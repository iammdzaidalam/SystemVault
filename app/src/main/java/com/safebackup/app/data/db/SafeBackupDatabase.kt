package com.safebackup.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [BackupRecord::class, LogEntry::class],
    version = 1,
    exportSchema = false
)
abstract class SafeBackupDatabase : RoomDatabase() {
    abstract fun backupRecordDao(): BackupRecordDao
    abstract fun logEntryDao(): LogEntryDao
}
