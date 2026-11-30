package com.example.authvault.transfer

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.authvault.otp.Account
import com.example.authvault.otp.Otp
import com.example.authvault.otp.OtpAuth
import com.example.authvault.otp.VaultSnapshot
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransferDeviceTest {
    @Test fun qrImageRoundTripUsesAndroidBitmapAndOfflineDecoder() {
        val token = Account("Synthetic", "MZXW6", issuer = "Fixture")
        val qr = exportImage(OtpAuth.format(token))
        try {
            val image = ByteArrayOutputStream().use { stream ->
                check(qr.compress(Bitmap.CompressFormat.PNG, 100, stream))
                stream.toByteArray()
            }
            val imported = OtpAuth.parse(decodeImage(image))
            assertEquals(token.label, imported.label)
            assertEquals(Otp.code(token, 42), Otp.code(imported, 42))
            assertThrows(Exception::class.java) { decodeImage(byteArrayOf(0, 1, 2)) }
        } finally {
            qr.recycle()
        }
    }

    @Test fun portableBackupWithOneThousandSyntheticAccounts() {
        val snapshot = VaultSnapshot((1..1000).map { Account("Example $it", "MZXW6", sortOrder = it.toLong()) })
        val password = "synthetic benchmark passphrase".toCharArray()
        val start = SystemClock.elapsedRealtime()
        val backup = Backup.write(snapshot, password)
        val encrypted = SystemClock.elapsedRealtime()
        assertEquals(snapshot, Backup.read(backup, password))
        val finish = SystemClock.elapsedRealtime()
        val metrics = android.os.Bundle().apply {
            putLong("authvault_backup_1000_write_ms", encrypted - start)
            putLong("authvault_backup_1000_read_ms", finish - encrypted)
        }
        InstrumentationRegistry.getInstrumentation().sendStatus(0, metrics)
    }
}
