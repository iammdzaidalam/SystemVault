package com.safebackup.app.data.remote

import okhttp3.*
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

@Singleton
class RemoteSyncService @Inject constructor() {

    private val client = OkHttpClient()

    suspend fun uploadBackup(
        serverUrl: String,
        apiKey: String,
        file: File
    ): Result<String> = withContext(Dispatchers.IO) {
        if (serverUrl == "mock") {
            return@withContext Result.success("http://mock/uploaded_${file.name}")
        }

        if (serverUrl.isBlank()) {
            return@withContext Result.failure(Exception("Server URL is not configured"))
        }

        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                file.name,
                file.asRequestBody("application/octet-stream".toMediaTypeOrNull())
            )
            .build()

        val request = Request.Builder()
            .url(if (serverUrl.startsWith("http")) serverUrl else "http://$serverUrl")
            .addHeader("X-API-Key", apiKey)
            .post(requestBody)
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(response.body?.string() ?: "Uploaded successfully")
                } else {
                    Result.failure(IOException("Upload failed: ${response.code} ${response.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadBackup(
        remoteUrl: String,
        apiKey: String,
        targetFile: File
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (remoteUrl.startsWith("http://mock")) {
            // Create a fake ZIP file for mock testing
            targetFile.writeText("MOCK ZIP CONTENT")
            return@withContext Result.success(Unit)
        }

        val request = Request.Builder()
            .url(remoteUrl)
            .addHeader("X-API-Key", apiKey)
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body ?: return@withContext Result.failure(Exception("Empty response body"))
                    body.byteStream().use { input ->
                        targetFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    Result.success(Unit)
                } else {
                    Result.failure(IOException("Download failed: ${response.code} ${response.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun listRemoteBackups(
        serverUrl: String,
        apiKey: String
    ): Result<List<RemoteBackup>> = withContext(Dispatchers.IO) {
        if (serverUrl == "mock") {
            return@withContext Result.success(listOf(
                RemoteBackup("1", System.currentTimeMillis() - 86400000, "Pixel 7", 2048, "contacts,sms", "http://mock/1.zip"),
                RemoteBackup("2", System.currentTimeMillis() - 172800000, "Galaxy S23", 4096, "contacts,sms,calllogs", "http://mock/2.zip")
            ))
        }

        if (serverUrl.isBlank()) return@withContext Result.failure(Exception("Server URL not configured"))

        val request = Request.Builder()
            .url(if (serverUrl.startsWith("http")) serverUrl else "http://$serverUrl")
            .addHeader("X-API-Key", apiKey)
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string() ?: "[]"
                    val list = Json.decodeFromString<List<RemoteBackup>>(body)
                    Result.success(list)
                } else {
                    Result.failure(IOException("List failed: ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
