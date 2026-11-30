package com.example.authvault.transfer

import androidx.test.platform.app.InstrumentationRegistry
import com.example.authvault.otp.Account
import com.example.authvault.otp.Algorithm
import com.example.authvault.otp.Folder
import com.example.authvault.otp.Otp
import com.example.authvault.otp.OtpType
import com.example.authvault.otp.VaultSnapshot
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class PortableDeviceExchange {
    @Test fun exchangeEncryptedFixtureBetweenInstallations() {
        val role = InstrumentationRegistry.getArguments().getString("exchangeRole")
        assumeTrue("Run once per device with the exchange workflow", role in listOf("write", "read"))
        val folder = Folder("Synthetic", "46556c0d-e128-4c6e-8dd3-757a9b8a5677")
        val expected = VaultSnapshot(
            listOf(
                Account(
                    label = "Account", issuer = "Fixture", type = OtpType.HOTP, secret = "MZXW6", algorithm = Algorithm.SHA256,
                    id = "dac4db66-8a87-4304-889c-ec112cff7dba", counter = 777, digits = 8,
                    folderId = folder.id, favorite = true, createdAt = 100, modifiedAt = 200
                )
            ),
            listOf(folder)
        )
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(ctx.externalCacheDir, "synthetic-exchange.avbk")
        val password = "synthetic portable test password".toCharArray()
        try {
            if (role == "write") {
                file.writeBytes(Backup.write(expected, password))
            } else {
                val restored = Backup.read(file.inputStream().readBounded(), password)
                assertEquals(expected, restored)
                assertEquals(Otp.code(expected.accounts.single(), 0), Otp.code(restored.accounts.single(), 0))
            }
        } finally {
            password.fill('\u0000')
        }
    }
}
