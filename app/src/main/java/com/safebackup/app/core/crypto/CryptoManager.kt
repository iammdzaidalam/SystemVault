package com.safebackup.app.core.crypto

import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Archive encryption and passphrase verification.
 *
 * Archive format v2 (written by [encrypt] / [encryptingStream]):
 *
 *     "SVLT" | 0x02 | salt(16) | noncePrefix(8) | chunk_0 | chunk_1 | ... | chunk_n
 *
 * Each chunk is AES-256-GCM over at most [CHUNK_SIZE] bytes of plaintext, with
 * nonce = noncePrefix || bigEndian(chunkIndex) and AAD = header || isLastChunk.
 * Chunking keeps memory bounded (Android's GCM implementation buffers the whole
 * message until doFinal), the counter prevents chunk reordering and the
 * last-chunk flag detects truncation.
 *
 * Format v1 (legacy, read-only) is salt(16) | iv(12) | single GCM message.
 *
 * Decryption writes plaintext chunk by chunk, so on an exception the caller must
 * discard whatever was written to the output.
 */
@Singleton
class CryptoManager @Inject constructor() {

    private val secureRandom = SecureRandom()

    fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int = KEY_ITERATIONS): SecretKey {
        require(passphrase.isNotEmpty()) { "Passphrase cannot be empty" }
        val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_LENGTH_BITS)
        try {
            return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun encrypt(inputStream: InputStream, outputStream: OutputStream, passphrase: String) {
        val encrypting = encryptingStream(outputStream, passphrase)
        inputStream.copyTo(encrypting, CHUNK_SIZE)
        encrypting.finish()
    }

    /**
     * Returns a stream that encrypts everything written to it into [outputStream].
     * Call [EncryptingOutputStream.finish] (or close) to write the final chunk.
     */
    fun encryptingStream(outputStream: OutputStream, passphrase: String): EncryptingOutputStream {
        val salt = randomBytes(SALT_SIZE)
        val noncePrefix = randomBytes(NONCE_PREFIX_SIZE)
        val header = MAGIC + byteArrayOf(FORMAT_V2) + salt + noncePrefix
        outputStream.write(header)
        return EncryptingOutputStream(outputStream, deriveKey(passphrase, salt), header, noncePrefix)
    }

    fun decrypt(inputStream: InputStream, outputStream: OutputStream, passphrase: String) {
        val input = DataInputStream(inputStream)
        try {
            val start = ByteArray(MAGIC.size + 1)
            input.readFully(start)
            if (start.copyOfRange(0, MAGIC.size).contentEquals(MAGIC) && start[MAGIC.size] == FORMAT_V2) {
                decryptV2(input, outputStream, passphrase)
            } else {
                decryptV1(start, input, outputStream, passphrase)
            }
            outputStream.flush()
        } catch (e: GeneralSecurityException) {
            throw IllegalArgumentException("Wrong passphrase or corrupted data", e)
        } catch (e: java.io.EOFException) {
            throw IllegalArgumentException("Wrong passphrase or corrupted data", e)
        }
    }

    private fun decryptV2(input: DataInputStream, out: OutputStream, passphrase: String) {
        val salt = ByteArray(SALT_SIZE).also { input.readFully(it) }
        val noncePrefix = ByteArray(NONCE_PREFIX_SIZE).also { input.readFully(it) }
        val header = MAGIC + byteArrayOf(FORMAT_V2) + salt + noncePrefix
        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance(TRANSFORMATION)

        val chunkLen = CHUNK_SIZE + TAG_BYTES
        var current = ByteArray(chunkLen)
        var currentLen = readUpTo(input, current)
        var next = ByteArray(chunkLen)
        var index = 0L
        while (true) {
            if (currentLen < TAG_BYTES) throw java.io.EOFException("Truncated archive")
            val nextLen = if (currentLen == chunkLen) readUpTo(input, next) else 0
            val isLast = nextLen == 0
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce(noncePrefix, index)))
            cipher.updateAAD(header + byteArrayOf(if (isLast) 1 else 0))
            out.write(cipher.doFinal(current, 0, currentLen))
            if (isLast) return
            val tmp = current; current = next; next = tmp
            currentLen = nextLen
            index++
        }
    }

    private fun decryptV1(start: ByteArray, input: DataInputStream, out: OutputStream, passphrase: String) {
        // v1: salt(16) | iv(12) | ciphertext; we already consumed the first 5 bytes of the salt.
        val salt = ByteArray(SALT_SIZE)
        start.copyInto(salt)
        input.readFully(salt, start.size, SALT_SIZE - start.size)
        val iv = ByteArray(V1_IV_SIZE).also { input.readFully(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(TAG_BITS, iv))
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n == -1) break
            cipher.update(buffer, 0, n)?.let { out.write(it) }
        }
        out.write(cipher.doFinal())
    }

    /**
     * Hashes a passphrase for later verification:
     * `pbkdf2-sha256$<iterations>$<hex salt>$<hex hash>`.
     */
    fun hashPassphrase(passphrase: String): String {
        val salt = randomBytes(SALT_SIZE)
        val hash = pbkdf2(passphrase, salt, VERIFIER_ITERATIONS)
        return listOf(HASH_PREFIX, VERIFIER_ITERATIONS, salt.toHex(), hash.toHex()).joinToString(HASH_SEPARATOR)
    }

    /**
     * Verifies against a hash from [hashPassphrase]. Also accepts the legacy
     * format (Base64 of an unsalted SHA-256) so existing installs keep working;
     * use [needsRehash] to upgrade it after a successful check.
     */
    fun verifyPassphrase(passphrase: String, storedHash: String): Boolean {
        if (passphrase.isEmpty() || storedHash.isEmpty()) return false
        val parts = storedHash.split(HASH_SEPARATOR)
        if (parts.size == 4 && parts[0] == HASH_PREFIX) {
            val iterations = parts[1].toIntOrNull() ?: return false
            val salt = parts[2].hexToBytesOrNull() ?: return false
            val expected = parts[3].hexToBytesOrNull() ?: return false
            if (iterations <= 0 || salt.isEmpty() || expected.isEmpty()) return false
            return MessageDigest.isEqual(pbkdf2(passphrase, salt, iterations, expected.size * 8), expected)
        }
        val legacy = try {
            kotlin.io.encoding.Base64.Default.decode(storedHash)
        } catch (e: IllegalArgumentException) {
            return false
        }
        val actual = MessageDigest.getInstance("SHA-256").digest(passphrase.toByteArray(Charsets.UTF_8))
        return MessageDigest.isEqual(actual, legacy)
    }

    fun needsRehash(storedHash: String): Boolean = !storedHash.startsWith(HASH_PREFIX + HASH_SEPARATOR)

    private fun pbkdf2(passphrase: String, salt: ByteArray, iterations: Int, bits: Int = KEY_LENGTH_BITS): ByteArray {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, bits)
        try {
            return SecretKeyFactory.getInstance(KDF_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun randomBytes(size: Int) = ByteArray(size).also { secureRandom.nextBytes(it) }

    class EncryptingOutputStream internal constructor(
        private val out: OutputStream,
        private val key: SecretKey,
        private val header: ByteArray,
        private val noncePrefix: ByteArray
    ) : OutputStream() {
        private val cipher = Cipher.getInstance(TRANSFORMATION)
        private val buffer = ByteArray(CHUNK_SIZE)
        private var buffered = 0
        private var index = 0L
        private var finished = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            check(!finished) { "Stream already finished" }
            var offset = off
            var remaining = len
            while (remaining > 0) {
                // Only flush a full chunk once more data arrives, so the last chunk
                // is always written by finish() with the "last" flag set.
                if (buffered == CHUNK_SIZE) writeChunk(isLast = false)
                val n = minOf(remaining, CHUNK_SIZE - buffered)
                System.arraycopy(b, offset, buffer, buffered, n)
                buffered += n
                offset += n
                remaining -= n
            }
        }

        fun finish() {
            if (finished) return
            writeChunk(isLast = true)
            finished = true
            out.flush()
        }

        override fun flush() = out.flush()

        override fun close() {
            try {
                finish()
            } finally {
                out.close()
            }
        }

        private fun writeChunk(isLast: Boolean) {
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce(noncePrefix, index)))
            cipher.updateAAD(header + byteArrayOf(if (isLast) 1 else 0))
            out.write(cipher.doFinal(buffer, 0, buffered))
            buffered = 0
            index++
        }
    }

    companion object {
        const val CHUNK_SIZE = 1 shl 20
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
        private const val KEY_ITERATIONS = 100_000
        private const val VERIFIER_ITERATIONS = 210_000
        private const val KEY_LENGTH_BITS = 256
        private const val SALT_SIZE = 16
        private const val NONCE_PREFIX_SIZE = 8
        private const val V1_IV_SIZE = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = TAG_BITS / 8
        private const val FORMAT_V2: Byte = 2
        private const val HASH_PREFIX = "pbkdf2-sha256"
        private const val HASH_SEPARATOR = "$"
        private val MAGIC = "SVLT".toByteArray(Charsets.US_ASCII)

        private fun nonce(prefix: ByteArray, index: Long): ByteArray {
            require(index in 0..0xFFFFFFFFL) { "Archive too large" }
            return prefix + byteArrayOf(
                (index ushr 24).toByte(), (index ushr 16).toByte(), (index ushr 8).toByte(), index.toByte()
            )
        }

        /** Reads until [buffer] is full or the stream ends; returns the number of bytes read. */
        private fun readUpTo(input: InputStream, buffer: ByteArray): Int {
            var total = 0
            while (total < buffer.size) {
                val n = input.read(buffer, total, buffer.size - total)
                if (n == -1) break
                total += n
            }
            return total
        }

        private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

        private fun String.hexToBytesOrNull(): ByteArray? {
            if (length % 2 != 0) return null
            return try {
                ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            } catch (e: NumberFormatException) {
                null
            }
        }
    }
}
