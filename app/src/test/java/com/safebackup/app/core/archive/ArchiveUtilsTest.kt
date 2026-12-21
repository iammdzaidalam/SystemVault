package com.safebackup.app.core.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveUtilsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun zipOf(vararg entries: Pair<String, String?>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zos ->
            for ((name, content) in entries) {
                zos.putNextEntry(ZipEntry(name))
                content?.let { zos.write(it.toByteArray()) }
                zos.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test
    fun sha256_matchesKnownVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ArchiveUtils.sha256Hex(ByteArrayInputStream("abc".toByteArray()))
        )
    }

    @Test
    fun sha256_ofFile() {
        val file = tmp.newFile().apply { writeText("") }
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", ArchiveUtils.sha256Hex(file))
    }

    @Test
    fun unzip_extractsFilesAndDirectories() {
        val dest = tmp.newFolder("out")
        val zip = zipOf("dir/" to null, "dir/a.json" to "A", "b.json" to "B")
        val files = ArchiveUtils.safeUnzip(ByteArrayInputStream(zip), dest)
        assertEquals(2, files.size)
        assertEquals("A", File(dest, "dir/a.json").readText())
        assertEquals("B", File(dest, "b.json").readText())
    }

    @Test
    fun unzip_createsParentDirsWithoutDirectoryEntries() {
        val dest = tmp.newFolder("out")
        ArchiveUtils.safeUnzip(ByteArrayInputStream(zipOf("x/y/z.txt" to "Z")), dest)
        assertEquals("Z", File(dest, "x/y/z.txt").readText())
    }

    @Test
    fun unzip_rejectsZipSlip() {
        val dest = tmp.newFolder("out")
        for (name in listOf("../evil.txt", "a/../../evil.txt", "/../../evil.txt")) {
            assertThrows(name, SecurityException::class.java) {
                ArchiveUtils.safeUnzip(ByteArrayInputStream(zipOf(name to "x")), dest)
            }
        }
        assertFalse(File(tmp.root, "evil.txt").exists())
    }

    @Test
    fun unzip_rejectsSiblingWithSamePrefix() {
        // "out-evil" starts with "out" but is outside it.
        val dest = tmp.newFolder("out")
        assertThrows(SecurityException::class.java) {
            ArchiveUtils.safeUnzip(ByteArrayInputStream(zipOf("../out-evil/x.txt" to "x")), dest)
        }
    }

    @Test
    fun unzip_appliesFilter() {
        val dest = tmp.newFolder("out")
        val zip = zipOf("manifest.json" to "{}", "system.img" to "big")
        ArchiveUtils.safeUnzip(ByteArrayInputStream(zip), dest) { it.endsWith(".json") }
        assertTrue(File(dest, "manifest.json").exists())
        assertFalse(File(dest, "system.img").exists())
    }
}
