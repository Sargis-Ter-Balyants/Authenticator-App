package com.example.authvault.transfer

import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.bouncycastle.crypto.generators.SCrypt
import org.bouncycastle.util.Strings

internal class ImportPasswordRequired : Exception()

private fun base64(text: String) = Base64.getDecoder().decode(text.filterNot { it == '\n' || it == '\r' })

private fun hex(text: String, length: Int): ByteArray {
    require(text.length == 2 * length)
    return ByteArray(length) { index ->
        val high = text[index * 2].digitToInt(16)
        val low = text[index * 2 + 1].digitToInt(16)
        ((high shl 4) or low).toByte()
    }
}
private fun decrypt(key: ByteArray, nonce: ByteArray, cipher: ByteArray): ByteArray {
    require(key.size == 32 && nonce.size == 12 && cipher.size in 16..MAX_INPUT)
    return Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
    }.doFinal(cipher)
}

internal fun decryptAegis(outer: JsonObject, password: CharArray): JsonObject {
    require(password.size in 1..1024)
    val header = outer.getValue("header").jsonObject
    val slots = header.getValue("slots").jsonArray
    require(slots.size <= 10)
    val candidates = slots.map { it.jsonObject }.filter { it.field("type") == "1" }
    require(candidates.size in 1..3)
    val pass = Strings.toUTF8ByteArray(password)
    var master: ByteArray? = null
    try {
        for (slot in candidates) {
            // Bound both memory and aggregate CPU across all accepted password slots.
            val n = slot.field("n").toInt()
            val r = slot.field("r").toInt()
            val p = slot.field("p").toInt()
            require(n in 16_384..65_536 && n and (n - 1) == 0 && r == 8 && p == 1)
            val wrap = SCrypt.generate(pass, hex(slot.field("salt"), 32), n, r, p, 32)
            try {
                val params = slot.getValue("key_params").jsonObject
                master = decrypt(wrap, hex(params.field("nonce"), 12), hex(slot.field("key"), 32) + hex(params.field("tag"), 16))
                break
            } catch (_: GeneralSecurityException) {
                // Multiple password slots can belong to different passwords.
            } finally {
                wrap.fill(0)
            }
        }
    } finally {
        pass.fill(0)
    }
    val key = requireNotNull(master)
    try {
        val params = header.getValue("params").jsonObject
        val plain = decrypt(key, hex(params.field("nonce"), 12), base64(outer.field("db")) + hex(params.field("tag"), 16))
        return try {
            val json = plain.decodeToString(throwOnInvalidSequence = true)
            checkJsonBounds(json)
            Json.parseToJsonElement(json).jsonObject
        } finally {
            plain.fill(0)
        }
    } finally {
        key.fill(0)
    }
}

private class FasFrame(raw: String) {
    private val fields = raw.split(':', limit = 4).also { require(it.size == 3) }
    val ciphertext = base64(fields[0])
    val salt = base64(fields[1]).also { require(it.size == 256) }
    val nonce = base64(fields[2]).also { require(it.size == 12) }
}
internal fun decryptTwoFas(outer: JsonObject, password: CharArray): JsonArray {
    require(password.size in 1..1024)
    val reference = FasFrame(outer.field("reference"))
    require(reference.ciphertext.size in 16..1024)
    val data = FasFrame(outer.field("servicesEncrypted"))
    require(reference.salt.contentEquals(data.salt) && !reference.nonce.contentEquals(data.nonce))
    val spec = PBEKeySpec(password, data.salt, 10_000, 256)
    val key = try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } finally {
        spec.clearPassword()
    }
    try {
        val magic = decrypt(key, reference.nonce, reference.ciphertext)
        try {
            val expected = hex("cef0eb8ede32f858e3c6fbd8753d3f22093e57fc0d0f1f414dd97a0dba4c4d67", 32)
            require(MessageDigest.isEqual(expected, MessageDigest.getInstance("SHA-256").digest(magic)))
        } finally {
            magic.fill(0)
        }
        val plain = decrypt(key, data.nonce, data.ciphertext)
        return try {
            val json = plain.decodeToString(throwOnInvalidSequence = true)
            checkJsonBounds(json)
            Json.parseToJsonElement(json).jsonArray
        } finally {
            plain.fill(0)
        }
    } finally {
        key.fill(0)
    }
}
