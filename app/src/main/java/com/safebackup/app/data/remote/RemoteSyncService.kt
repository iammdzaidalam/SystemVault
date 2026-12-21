package com.safebackup.app.data.remote

import android.content.Context
import android.content.pm.ApplicationInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RemoteSyncService @Inject constructor(
    @ApplicationContext context: Context
) {
    /** Plain http:// is only accepted in debuggable builds (e.g. a LAN test server). */
    private val allowCleartext = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.MINUTES)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun uploadBackup(
        serverUrl: String,
        apiKey: String,
        file: File
    ): Result<String> = withContext(Dispatchers.IO) {
        if (serverUrl == MOCK) {
            return@withContext Result.success("http://mock/uploaded_${file.name}")
        }
        runCatching {
            val url = normalizeServerUrl(serverUrl, allowCleartext)
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", file.name, file.asRequestBody(OCTET_STREAM))
                .build()
            val request = Request.Builder().url(url).header(API_KEY_HEADER, apiKey).post(body).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Upload failed: ${response.code} ${response.message}")
                response.body?.string().orEmpty().ifBlank { "Uploaded successfully" }
            }
        }
    }

    /**
     * Downloads [remoteUrl] into [targetFile] via a temporary .part file, so a
     * failed download never leaves a half-written archive behind. The API key is
     * only sent if the download URL is on the configured server's host.
     */
    suspend fun downloadBackup(
        serverUrl: String,
        remoteUrl: String,
        apiKey: String,
        targetFile: File
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (remoteUrl.startsWith("http://mock")) {
            return@withContext Result.failure(IOException("Mock backups cannot be downloaded"))
        }
        val partFile = File(targetFile.parentFile, targetFile.name + ".part")
        runCatching {
            val url = normalizeServerUrl(remoteUrl, allowCleartext)
            val server = normalizeServerUrl(serverUrl, allowCleartext)
            val request = Request.Builder().url(url).get().apply {
                if (url.host == server.host) header(API_KEY_HEADER, apiKey)
            }.build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Download failed: ${response.code} ${response.message}")
                val body = response.body ?: throw IOException("Empty response body")
                body.byteStream().use { input ->
                    partFile.outputStream().use { output -> input.copyTo(output) }
                }
            }
            if (!partFile.renameTo(targetFile)) throw IOException("Could not move download into place")
        }.onFailure { partFile.delete() }
    }

    suspend fun listRemoteBackups(
        serverUrl: String,
        apiKey: String
    ): Result<List<RemoteBackup>> = withContext(Dispatchers.IO) {
        if (serverUrl == MOCK) {
            return@withContext Result.success(listOf(
                RemoteBackup("1", System.currentTimeMillis() - 86400000, "Pixel 7", 2048, "contacts,sms", "http://mock/1.enc"),
                RemoteBackup("2", System.currentTimeMillis() - 172800000, "Galaxy S23", 4096, "contacts,sms,calllogs", "http://mock/2.enc")
            ))
        }
        runCatching {
            val url = normalizeServerUrl(serverUrl, allowCleartext)
            val request = Request.Builder().url(url).header(API_KEY_HEADER, apiKey).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("List failed: ${response.code}")
                json.decodeFromString<List<RemoteBackup>>(response.body?.string() ?: "[]")
            }
        }
    }

    suspend fun testConnection(serverUrl: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(normalizeServerUrl(serverUrl, allowCleartext)).head().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Server responded ${response.code}")
            }
        }
    }

    companion object {
        const val MOCK = "mock"
        private const val API_KEY_HEADER = "X-API-Key"
        private val OCTET_STREAM = "application/octet-stream".toMediaType()

        /**
         * Parses a user-entered server URL. A missing scheme defaults to https;
         * http is rejected unless [allowCleartext] is set.
         */
        fun normalizeServerUrl(raw: String, allowCleartext: Boolean): HttpUrl {
            val trimmed = raw.trim()
            require(trimmed.isNotEmpty()) { "Server URL is not configured" }
            val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
            val url = withScheme.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Invalid server URL: $raw")
            if (!url.isHttps && !allowCleartext) {
                throw IllegalArgumentException("Insecure http:// URLs are not allowed; use https://")
            }
            return url
        }
    }
}
