package com.safebackup.app.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlin.random.Random

class CryptoManagerTest {

    private val crypto = CryptoManager()
    private val passphrase = "correct horse battery staple"

    private fun encrypt(plain: ByteArray, pass: String = passphrase): ByteArray =
        ByteArrayOutputStream().also { crypto.encrypt(ByteArrayInputStream(plain), it, pass) }.toByteArray()

    private fun decrypt(cipher: ByteArray, pass: String = passphrase): ByteArray =
        ByteArrayOutputStream().also { crypto.decrypt(ByteArrayInputStream(cipher), it, pass) }.toByteArray()

    @Test
    fun roundTrip_variousSizes() {
        val chunk = CryptoManager.CHUNK_SIZE
        for (size in listOf(0, 1, 1000, chunk - 1, chunk, chunk + 1, 2 * chunk + 12345)) {
            val plain = Random(size).nextBytes(size)
            assertArrayEquals("size $size", plain, decrypt(encrypt(plain)))
        }
    }

    @Test
    fun encrypt_isRandomized() {
        val plain = "same input".toByteArray()
        assertFalse(encrypt(plain).contentEquals(encrypt(plain)))
    }

    @Test
    fun wrongPassphrase_fails() {
        val encrypted = encrypt("secret".toByteArray())
        assertThrows(IllegalArgumentException::class.java) { decrypt(encrypted, "wrong passphrase") }
    }

    @Test
    fun tamperedCiphertext_fails() {
        val encrypted = encrypt(Random(1).nextBytes(5000))
        encrypted[encrypted.size / 2] = (encrypted[encrypted.size / 2].toInt() xor 1).toByte()
        assertThrows(IllegalArgumentException::class.java) { decrypt(encrypted) }
    }

    @Test
    fun tamperedHeader_fails() {
        val encrypted = encrypt("data".toByteArray())
        encrypted[10] = (encrypted[10].toInt() xor 1).toByte() // inside the salt
        assertThrows(IllegalArgumentException::class.java) { decrypt(encrypted) }
    }

    @Test
    fun truncatedAtChunkBoundary_fails() {
        // Two full chunks plus a final one; dropping the final chunk must not
        // decrypt as a shorter valid archive.
        val plain = Random(2).nextBytes(2 * CryptoManager.CHUNK_SIZE + 10)
        val encrypted = encrypt(plain)
        val headerSize = 4 + 1 + 16 + 8
        val truncated = encrypted.copyOf(headerSize + 2 * (CryptoManager.CHUNK_SIZE + 16))
        assertThrows(IllegalArgumentException::class.java) { decrypt(truncated) }
    }

    @Test
    fun tooShortInput_fails() {
        assertThrows(IllegalArgumentException::class.java) { decrypt(byteArrayOf(1, 2)) }
    }

    @Test
    fun decryptsLegacyV1Format() {
        // v1: salt(16) | iv(12) | AES-GCM(ciphertext + tag)
        val plain = "legacy backup".toByteArray()
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, crypto.deriveKey(passphrase, salt), GCMParameterSpec(128, iv))
        val legacy = salt + iv + cipher.doFinal(plain)
        assertArrayEquals(plain, decrypt(legacy))
    }

    @Test
    fun passphraseHash_verifies() {
        val hash = crypto.hashPassphrase(passphrase)
        assertTrue(hash.startsWith("pbkdf2-sha256$"))
        assertTrue(crypto.verifyPassphrase(passphrase, hash))
        assertFalse(crypto.verifyPassphrase("Correct horse battery staple", hash))
        assertFalse(crypto.verifyPassphrase("", hash))
        assertFalse(crypto.needsRehash(hash))
    }

    @Test
    fun passphraseHash_isSalted() {
        assertNotEquals(crypto.hashPassphrase(passphrase), crypto.hashPassphrase(passphrase))
    }

    @Test
    fun legacySha256Hash_verifiesAndNeedsRehash() {
        val legacy = java.util.Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(passphrase.toByteArray())
        )
        assertTrue(crypto.verifyPassphrase(passphrase, legacy))
        assertFalse(crypto.verifyPassphrase("other", legacy))
        assertTrue(crypto.needsRehash(legacy))
    }

    @Test
    fun malformedHash_doesNotVerify() {
        for (bad in listOf("", "pbkdf2-sha256$0$00$00", "pbkdf2-sha256\$x\$zz\$zz", "not base64 !!")) {
            assertFalse(bad, crypto.verifyPassphrase(passphrase, bad))
        }
    }
}
