package com.safebackup.app.core.crypto

import android.util.Base64
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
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

@Singleton
class CryptoManager @Inject constructor() {

    private val secureRandom = SecureRandom()
    private val algorithm = "AES/GCM/NoPadding"
    private val keyDerivationAlgorithm = "PBKDF2WithHmacSHA256"
    private val iterations = 100_000
    private val keyLength = 256
    private val saltSize = 16
    private val ivSize = 12

    fun deriveKey(passphrase: String, salt: ByteArray): SecretKey {
        if (passphrase.isEmpty()) throw IllegalArgumentException("Passphrase cannot be empty")
        val factory = SecretKeyFactory.getInstance(keyDerivationAlgorithm)
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, keyLength)
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }

    fun encrypt(inputStream: InputStream, outputStream: OutputStream, passphrase: String) {
        val salt = ByteArray(saltSize)
        secureRandom.nextBytes(salt)
        
        val iv = ByteArray(ivSize)
        secureRandom.nextBytes(iv)

        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance(algorithm)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))

        outputStream.write(salt)
        outputStream.write(iv)

        val buffer = ByteArray(8192)
        var bytesRead: Int
        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
            val ciphertext = cipher.update(buffer, 0, bytesRead)
            if (ciphertext != null) {
                outputStream.write(ciphertext)
            }
        }
        val finalCiphertext = cipher.doFinal()
        if (finalCiphertext != null) {
            outputStream.write(finalCiphertext)
        }
        outputStream.flush()
    }

    fun decrypt(inputStream: InputStream, outputStream: OutputStream, passphrase: String) {
        val dataInputStream = DataInputStream(inputStream)
        
        val salt = ByteArray(saltSize)
        dataInputStream.readFully(salt)

        val iv = ByteArray(ivSize)
        dataInputStream.readFully(iv)

        val key = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance(algorithm)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))

        val buffer = ByteArray(8192)
        var bytesRead: Int
        try {
            while (dataInputStream.read(buffer).also { bytesRead = it } != -1) {
                val plaintext = cipher.update(buffer, 0, bytesRead)
                if (plaintext != null) {
                    outputStream.write(plaintext)
                }
            }
            val finalPlaintext = cipher.doFinal()
            if (finalPlaintext != null) {
                outputStream.write(finalPlaintext)
            }
            outputStream.flush()
        } catch (e: Exception) {
            throw IllegalArgumentException("Wrong passphrase or corrupted data", e)
        }
    }

    fun hashPassphrase(passphrase: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(passphrase.toByteArray())
        return Base64.encodeToString(hash, Base64.NO_WRAP)
    }

    fun verifyPassphrase(passphrase: String, storedHash: String): Boolean {
        return hashPassphrase(passphrase) == storedHash
    }
}
