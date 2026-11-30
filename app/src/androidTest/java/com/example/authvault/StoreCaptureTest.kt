package com.example.authvault

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.authvault.otp.*
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Rule
import org.junit.Test

/** Runs in the empty Compose test host, with synthetic inputs and a fixed clock. */
class StoreCaptureTest {
    @get:Rule val ui = createComposeRule()

    @Test fun renderAccountsAndSearch() {
        val snapshot = VaultSnapshot(
            listOf(
                Account("design@example.invalid", "MZXW6", issuer = "Northstar Studio", icon = "N", favorite = true),
                Account("team@example.invalid", "MY", issuer = "Juniper Mail", icon = "J", color = "#B1DDD3"),
                Account("build@example.invalid", "MZXQ", issuer = "Lantern Cloud", icon = "L", color = "#D4C7F4")
            )
        )
        ui.setContent {
            VaultTheme(Options(theme = "light"), false) {
                androidx.compose.material3.Surface {
                    AccountList(
                        snapshot, Options(), false, Clock.fixed(Instant.ofEpochSecond(1700000000), ZoneOffset.UTC),
                        {}, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}
                    )
                }
            }
        }
        ui.onNodeWithText("Northstar Studio").assertIsDisplayed()
        val dest = File(InstrumentationRegistry.getInstrumentation().targetContext.externalCacheDir, "store-accounts.png")
        dest.outputStream().use { stream ->
            check(ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
        ui.onNodeWithText("Search accounts").performTextInput("Juniper")
        ui.onNodeWithText("Juniper Mail").assertIsDisplayed()
        ui.onNodeWithText("Northstar Studio").assertDoesNotExist()
    }
}
