package com.example.authvault.transfer

import com.example.authvault.otp.VaultSnapshot
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToStream
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

internal const val MAX_INPUT = 8 * 1024 * 1024
internal const val MAX_RECORDS = 20_000

internal fun InputStream.readBounded(limit: Int = MAX_INPUT): ByteArray = use {
    val result = ByteArrayOutputStream()
    val block = ByteArray(8192)
    try {
        while (true) {
            val n = read(block)
            if (n < 0) break
            require(n > 0 && n <= limit - result.size())
            result.write(block, 0, n)
        }
        result.toByteArray()
    } finally {
        block.fill(0)
    }
}

internal object Backup {
    private val codec = Json { encodeDefaults = true }
    private val magic = "AVBK".toByteArray(Charsets.US_ASCII)
    private const val HEADER_SIZE = 4 + 2 + 12 + 16 + 12
    private const val MEMORY = 65_536
    private const val ITERATIONS = 3
    private const val LANES = 4

    private fun validate(snapshot: VaultSnapshot) {
        require(snapshot.accounts.size + snapshot.folders.size <= MAX_RECORDS)
        snapshot.validate()
    }

    @OptIn(ExperimentalSerializationApi::class)
    fun write(snapshot: VaultSnapshot, password: CharArray): ByteArray {
        require(password.size in 12..1024)
        validate(snapshot)
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER_SIZE).put(magic).put(1).put(1)
            .putInt(MEMORY).putInt(ITERATIONS).putInt(LANES).put(salt).put(nonce).array()
        val output = object : ByteArrayOutputStream() {
            override fun write(data: ByteArray, offset: Int, length: Int) {
                require(length <= MAX_INPUT - HEADER_SIZE - 16 - size())
                super.write(data, offset, length)
            }
            override fun write(value: Int) {
                require(size() < MAX_INPUT - HEADER_SIZE - 16)
                super.write(value)
            }
            fun clear() {
                buf.fill(0)
            }
        }
        val plain = try {
            codec.encodeToStream(VaultSnapshot.serializer(), snapshot, output)
            output.toByteArray()
        } finally {
            output.clear()
        }
        try {
            require(plain.size <= MAX_INPUT - HEADER_SIZE - 16)
            return header + crypt(Cipher.ENCRYPT_MODE, header, salt, nonce, password, plain, 0)
        } finally {
            plain.fill(0)
        }
    }

    fun read(bytes: ByteArray, password: CharArray): VaultSnapshot {
        require(password.size in 1..1024 && bytes.size in (HEADER_SIZE + 16)..MAX_INPUT)
        val header = bytes.copyOfRange(0, HEADER_SIZE)
        val input = ByteBuffer.wrap(header)
        require(ByteArray(4).also(input::get).contentEquals(magic))
        require(input.get().toInt() == 1 && input.get().toInt() == 1)
        require(input.int == MEMORY && input.int == ITERATIONS && input.int == LANES)
        val salt = ByteArray(16).also(input::get)
        val nonce = ByteArray(12).also(input::get)
        val plain = crypt(Cipher.DECRYPT_MODE, header, salt, nonce, password, bytes, HEADER_SIZE)
        return try {
            val text = plain.decodeToString(throwOnInvalidSequence = true)
            checkJsonBounds(text)
            codec.decodeFromString(VaultSnapshot.serializer(), text).also(::validate)
        } finally {
            plain.fill(0)
        }
    }

    private fun crypt(mode: Int, header: ByteArray, salt: ByteArray, nonce: ByteArray, password: CharArray, data: ByteArray, offset: Int): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withSalt(salt).withMemoryAsKB(MEMORY).withIterations(ITERATIONS).withParallelism(LANES).build()
        val key = ByteArray(32)
        try {
            Argon2BytesGenerator().apply { init(params) }.generateBytes(password, key)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(header)
            return cipher.doFinal(data, offset, data.size - offset)
        } finally {
            key.fill(0)
            params.clear()
        }
    }
}

// Validate shape before constructing JSON trees. Duplicate members can cause different
// readers to interpret the same document differently.
internal fun checkJsonBounds(text: String) {
    var containers = 0
    var values = 0
    JsonReader(StringReader(text)).use { reader ->
        reader.strictness = Strictness.STRICT
        fun readValue(depth: Int) {
            require(depth <= 24 && ++values <= 40 * MAX_RECORDS)
            when (reader.peek()) {
                JsonToken.BEGIN_OBJECT -> {
                    require(++containers <= 8 * MAX_RECORDS + 32)
                    reader.beginObject()
                    val keys = hashSetOf<String>()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        require(key.length <= 256 && keys.size < 128 && keys.add(key))
                        readValue(depth + 1)
                    }
                    reader.endObject()
                }
                JsonToken.BEGIN_ARRAY -> {
                    require(++containers <= 8 * MAX_RECORDS + 32)
                    reader.beginArray()
                    var items = 0
                    while (reader.hasNext()) {
                        require(++items <= MAX_RECORDS)
                        readValue(depth + 1)
                    }
                    reader.endArray()
                }
                JsonToken.STRING, JsonToken.NUMBER, JsonToken.BOOLEAN, JsonToken.NULL -> reader.skipValue()
                else -> error("Invalid JSON value")
            }
        }
        readValue(0)
        require(reader.peek() == JsonToken.END_DOCUMENT)
    }
}
