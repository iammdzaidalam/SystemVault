package com.safebackup.app.core.di

import com.safebackup.app.data.repository.BackupRepository
import com.safebackup.app.data.repository.BackupRepositoryImpl
import com.safebackup.app.data.repository.LogRepository
import com.safebackup.app.data.repository.LogRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindBackupRepository(
        backupRepositoryImpl: BackupRepositoryImpl
    ): BackupRepository

    @Binds
    @Singleton
    abstract fun bindLogRepository(
        logRepositoryImpl: LogRepositoryImpl
    ): LogRepository
}
