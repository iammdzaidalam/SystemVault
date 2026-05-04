package com.safebackup.app.core.di

import android.content.Context
import androidx.room.Room
import com.safebackup.app.data.db.BackupRecordDao
import com.safebackup.app.data.db.LogEntryDao
import com.safebackup.app.data.db.SafeBackupDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): SafeBackupDatabase {
        return Room.databaseBuilder(
            context,
            SafeBackupDatabase::class.java,
            "safebackup_db"
        ).build()
    }

    @Provides
    @Singleton
    fun provideBackupRecordDao(database: SafeBackupDatabase): BackupRecordDao {
        return database.backupRecordDao()
    }

    @Provides
    @Singleton
    fun provideLogEntryDao(database: SafeBackupDatabase): LogEntryDao {
        return database.logEntryDao()
    }
}
