package com.example.authvault.crypto

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object RecordCipher {
    private const val VERSION: Byte = 1
    private const val MAX_PLAINTEXT = 64 * 1024
    private val random = SecureRandom()
    enum class Purpose { ACCOUNT, FOLDER }

    fun newKey(): ByteArray = ByteArray(32).also(random::nextBytes)

    fun seal(key: ByteArray, id: String, purpose: Purpose, plaintext: ByteArray): ByteArray {
        require(key.size == 32 && plaintext.size <= MAX_PLAINTEXT)
        val nonce = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad(id, purpose))
        return byteArrayOf(VERSION) + nonce + cipher.doFinal(plaintext)
    }

    fun open(key: ByteArray, id: String, purpose: Purpose, frame: ByteArray): ByteArray {
        require(key.size == 32 && frame.size in 29..MAX_PLAINTEXT + 29 && frame[0] == VERSION)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, frame, 1, 12))
        cipher.updateAAD(aad(id, purpose))
        return cipher.doFinal(frame, 13, frame.size - 13)
    }

    private fun aad(id: String, purpose: Purpose): ByteArray {
        val uuid = UUID.fromString(id)
        val domain = "AuthVault/record/${purpose.name}/".toByteArray(StandardCharsets.US_ASCII)
        return ByteBuffer.allocate(domain.size + 17).put(domain).put(VERSION)
            .putLong(uuid.mostSignificantBits).putLong(uuid.leastSignificantBits).array()
    }
}
