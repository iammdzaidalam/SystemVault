package com.safebackup.app.core.archive

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

object ArchiveUtils {

    fun sha256Hex(file: File): String = file.inputStream().use { sha256Hex(it) }

    fun sha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n == -1) break
            digest.update(buffer, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Extracts [zipFile] into [destDir], rejecting any entry whose canonical path
     * would land outside [destDir] (Zip Slip). Only entries for which [accept]
     * returns true are written. Returns the extracted files.
     */
    fun safeUnzip(zipFile: File, destDir: File, accept: (String) -> Boolean = { true }): List<File> =
        zipFile.inputStream().use { safeUnzip(it, destDir, accept) }

    fun safeUnzip(input: InputStream, destDir: File, accept: (String) -> Boolean = { true }): List<File> {
        val root = destDir.canonicalFile
        if (!root.isDirectory && !root.mkdirs()) throw IOException("Cannot create $root")
        val extracted = mutableListOf<File>()
        ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val target = resolveInside(root, entry.name)
                if (entry.isDirectory) {
                    target.mkdirs()
                } else if (accept(entry.name)) {
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zis.copyTo(it) }
                    extracted += target
                }
                zis.closeEntry()
            }
        }
        return extracted
    }

    /** Resolves [entryName] under [root] or throws if it escapes it. */
    fun resolveInside(root: File, entryName: String): File {
        val canonicalRoot = root.canonicalFile
        val target = File(canonicalRoot, entryName).canonicalFile
        if (!target.path.startsWith(canonicalRoot.path + File.separator)) {
            throw SecurityException("Zip entry escapes target directory: $entryName")
        }
        return target
    }
}
