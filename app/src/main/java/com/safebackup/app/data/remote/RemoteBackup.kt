package com.safebackup.app.data.remote

import kotlinx.serialization.Serializable

@Serializable
data class RemoteBackup(
    val id: String,
    val timestamp: Long,
    val deviceModel: String,
    val archiveSizeBytes: Long,
    val dataTypesIncluded: String,
    val downloadUrl: String,
    /** Hex SHA-256 of the encrypted archive, if the server provides it. */
    val sha256: String? = null
)
