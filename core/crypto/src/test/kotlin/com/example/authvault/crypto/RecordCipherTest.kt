package com.example.authvault.crypto

import java.util.UUID
import javax.crypto.AEADBadTagException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RecordCipherTest {
    @Test fun authenticationAndFreshness() {
        val key = RecordCipher.newKey()
        val id = UUID.randomUUID().toString()
        val purpose = RecordCipher.Purpose.ACCOUNT
        val original = "synthetic-only".toByteArray()
        val frames = List(64) { RecordCipher.seal(key, id, purpose, original) }
        assertEquals(64, frames.map { it.slice(1..12) }.distinct().size)
        val valid = frames.first()
        assertArrayEquals(original, RecordCipher.open(key, id, purpose, valid))
        for (i in valid.indices) {
            val bad = valid.clone().apply { this[i] = (this[i].toInt() xor 1).toByte() }
            assertThrows(Exception::class.java) { RecordCipher.open(key, id, purpose, bad) }
        }
        assertThrows(AEADBadTagException::class.java) { RecordCipher.open(RecordCipher.newKey(), id, purpose, valid) }
        assertThrows(AEADBadTagException::class.java) { RecordCipher.open(key, UUID.randomUUID().toString(), purpose, valid) }
        assertThrows(AEADBadTagException::class.java) { RecordCipher.open(key, id, RecordCipher.Purpose.FOLDER, valid) }
        assertThrows(IllegalArgumentException::class.java) { RecordCipher.seal(key, id, purpose, ByteArray(65537)) }
    }
}
