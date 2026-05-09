package com.safebackup.app.data.repository

import com.safebackup.app.data.db.BackupRecord
import com.safebackup.app.data.db.BackupRecordDao
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

interface BackupRepository {
    fun getAll(): Flow<List<BackupRecord>>
    suspend fun getById(id: Long): BackupRecord?
    suspend fun insert(record: BackupRecord): Long
    suspend fun update(record: BackupRecord)
    suspend fun delete(record: BackupRecord)
    suspend fun getLatest(): BackupRecord?
}

@Singleton
class BackupRepositoryImpl @Inject constructor(
    private val backupRecordDao: BackupRecordDao
) : BackupRepository {
    override fun getAll(): Flow<List<BackupRecord>> = backupRecordDao.getAll()
    override suspend fun getById(id: Long): BackupRecord? = backupRecordDao.getById(id)
    override suspend fun insert(record: BackupRecord): Long = backupRecordDao.insert(record)
    override suspend fun update(record: BackupRecord) = backupRecordDao.update(record)
    override suspend fun delete(record: BackupRecord) = backupRecordDao.delete(record)
    override suspend fun getLatest(): BackupRecord? = backupRecordDao.getLatest()
}
