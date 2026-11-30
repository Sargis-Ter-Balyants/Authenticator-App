package com.example.authvault.transfer

import com.example.authvault.otp.Account
import com.example.authvault.otp.Folder
import com.example.authvault.otp.OtpType
import com.example.authvault.otp.VaultSnapshot
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupTest {
    private val password = "synthetic fixture passphrase".toCharArray()
    private fun vector() = checkNotNull(javaClass.getResourceAsStream("/node-v1.avbk")).readBytes()

    @Test fun readsIndependentNodeArgon2idAndAesGcmFixture() {
        val snapshot = Backup.read(vector(), password)
        val account = snapshot.accounts.single()
        assertEquals("Interop fixture", account.label)
        assertEquals("MZXW6", account.secret)
        assertEquals(OtpType.HOTP, account.type)
        assertEquals(42L, account.counter)
    }

    @Test fun twoPortableFilesHaveDifferentSaltNonceAndPreserveCustomization() {
        val folder = Folder("Synthetic group")
        val account = Account(
            "Synthetic account", "MZXW6", folderId = folder.id, favorite = true,
            notes = "Synthetic note", icon = "S", color = "#445566", createdAt = 1, modifiedAt = 2
        )
        val vault = VaultSnapshot(listOf(account), listOf(folder))
        val first = Backup.write(vault, password)
        val second = Backup.write(vault, password)
        assertFalse(first.copyOfRange(18, 34).contentEquals(second.copyOfRange(18, 34)))
        assertFalse(first.copyOfRange(34, 46).contentEquals(second.copyOfRange(34, 46)))
        assertFalse(first.toString(Charsets.ISO_8859_1).contains(account.notes))
        assertEquals(vault, Backup.read(first, password))
    }

    @Test fun rejectsWrongPasswordTamperedTagAndHeader() {
        val bytes = vector()
        assertThrows(Exception::class.java) { Backup.read(bytes, "incorrect".toCharArray()) }
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { Backup.read(bytes, password) }
        val header = vector()
        header[18] = (header[18].toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { Backup.read(header, password) }
    }

    @Test fun rejectsUnboundedKdfParametersAndTruncatedFilesBeforeAllocating() {
        for (i in listOf(6, 10, 14)) {
            val bytes = vector()
            ByteBuffer.wrap(bytes).putInt(i, Int.MAX_VALUE)
            assertThrows(IllegalArgumentException::class.java) { Backup.read(bytes, password) }
        }
        assertThrows(IllegalArgumentException::class.java) { Backup.read(vector().copyOf(45), password) }
        assertThrows(IllegalArgumentException::class.java) { ByteArrayInputStream(ByteArray(33)).readBounded(32) }
        assertThrows(IllegalArgumentException::class.java) { checkJsonBounds("[".repeat(1000)) }
        assertThrows(IllegalArgumentException::class.java) { checkJsonBounds("""{"digits":6,"digits":8}""") }
    }
}
