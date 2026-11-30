package com.example.authvault.transfer

import com.example.authvault.otp.Algorithm
import com.example.authvault.otp.OtpAuth
import com.example.authvault.otp.OtpType
import com.google.protobuf.CodedOutputStream
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class MigrationTest {
    private val groupId = "89abcdef-0000-4000-abcd-0123456789ab"
    private val aegis = checkNotNull(javaClass.getResourceAsStream("/aegis-plaintext.json")).bufferedReader().use { it.readText() }
    private val twofas = checkNotNull(javaClass.getResourceAsStream("/twofas-plaintext.json")).bufferedReader().use { it.readText() }

    @Test fun aegisV1ContentV3PreservesSettingsAndReportsUnsupported() {
        val decoded = parseExport(Source.AEGIS, aegis.toByteArray())
        assertEquals(1, decoded.unsupported)
        val item = decoded.snapshot.accounts.single()
        assertEquals(OtpType.HOTP, item.type)
        assertEquals(Algorithm.SHA256, item.algorithm)
        assertEquals(19L, item.counter)
        assertEquals(groupId, item.folderId)
        assertEquals("Team", decoded.snapshot.folders.single().name)
    }

    @Test fun twofasV4PreservesSettingsAndRejectsEncryptedUnknownOrMalformed() {
        val item = parseExport(Source.TWOFAS, twofas.toByteArray()).snapshot.accounts.single()
        assertEquals(Algorithm.SHA512, item.algorithm)
        assertEquals(45, item.period)
        assertEquals("Fixture", item.label)
        for (invalid in listOf(
            twofas.replace("Version\": 4", "Version\": 99"),
            twofas.replace("\"services\":", "\"servicesEncrypted\":\"abc\",\"services\":"),
            twofas.replace("MZXW6", "!!")
        )) {
            assertThrows(Exception::class.java) { parseExport(Source.TWOFAS, invalid.toByteArray()) }
        }
    }

    @Test fun decryptsIndependentAegisAndTwoFasFixtures() {
        listOf(Source.AEGIS to "/aegis-password.json", Source.TWOFAS to "/2fas-password.json").forEach { (source, path) ->
            val data = checkNotNull(javaClass.getResourceAsStream(path)).readBytes()
            assertThrows(ImportPasswordRequired::class.java) { parseExport(source, data) }
            assertThrows(Exception::class.java) { parseExport(source, data, "wrong".toCharArray()) }
            val account = parseExport(source, data, "test fixture password".toCharArray()).snapshot.accounts.single()
            assertEquals("MZXW6", account.secret)
            assertEquals(OtpType.TOTP, account.type)
        }
    }

    private fun wire(block: CodedOutputStream.() -> Unit): ByteArray {
        val io = ByteArrayOutputStream()
        CodedOutputStream.newInstance(io).apply {
            block()
            flush()
        }
        return io.toByteArray()
    }
    private fun google(index: Int, count: Int = 2, id: Int = 8, label: String = "Example:Fixture$index"): String {
        val record = wire {
            writeByteArray(1, byteArrayOf(1, 2, 3, index.toByte()))
            writeString(2, label)
            writeString(3, "Example")
            writeInt32(4, 1)
            writeInt32(5, 1)
            writeInt32(6, 2)
        }
        val payload = wire {
            writeByteArray(1, record)
            writeInt32(2, 1)
            writeInt32(3, count)
            writeInt32(4, index)
            writeInt32(5, id)
        }
        return "otpauth-migration://offline?data=" + URLEncoder.encode(Base64.getEncoder().encodeToString(payload), "UTF-8")
    }

    @Test fun migrationSessionAcceptsOutOfOrderAndIdenticalParts() {
        val session = BatchSession()
        assertNull(session.add(parseGoogle(google(1))))
        assertNull(session.add(parseGoogle(google(1))))
        val preview = checkNotNull(session.add(parseGoogle(google(0))))
        assertEquals(listOf("Fixture0", "Fixture1"), preview.snapshot.accounts.map { it.label })
        assertEquals(2, session.received)
    }

    @Test fun rejectsMixedConflictingMalformedAndDuplicateParameters() {
        val session = BatchSession()
        session.add(parseGoogle(google(0)))
        assertThrows(Exception::class.java) { session.add(parseGoogle(google(1, id = 10))) }
        assertThrows(Exception::class.java) { session.add(parseGoogle(google(0, label = "Example:Other"))) }
        for (input in listOf(google(2), google(0, count = 129), google(0, label = "Other:Name"), google(0) + "&data=eA%3D%3D", "https://invalid.example")) {
            assertThrows(Exception::class.java) { parseGoogle(input) }
        }
        assertThrows(Exception::class.java) { OtpAuth.parse("otpauth://totp/X?secret=MY&secret=MY") }
    }
}
