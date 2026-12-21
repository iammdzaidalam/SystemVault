package com.safebackup.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerUrlTest {

    @Test
    fun missingScheme_defaultsToHttps() {
        assertEquals("https://backup.example.com/api", RemoteSyncService.normalizeServerUrl(" backup.example.com/api ", false).toString())
    }

    @Test
    fun https_isKept() {
        assertEquals("https://example.com/", RemoteSyncService.normalizeServerUrl("https://example.com", false).toString())
    }

    @Test
    fun http_isRejectedUnlessAllowed() {
        assertThrows(IllegalArgumentException::class.java) {
            RemoteSyncService.normalizeServerUrl("http://192.168.1.10:8080", allowCleartext = false)
        }
        assertEquals("http://192.168.1.10:8080/", RemoteSyncService.normalizeServerUrl("http://192.168.1.10:8080", true).toString())
    }

    @Test
    fun invalidUrls_areRejected() {
        for (bad in listOf("", "   ", "ftp://example.com", "https://")) {
            assertThrows(bad, IllegalArgumentException::class.java) { RemoteSyncService.normalizeServerUrl(bad, true) }
        }
    }
}
