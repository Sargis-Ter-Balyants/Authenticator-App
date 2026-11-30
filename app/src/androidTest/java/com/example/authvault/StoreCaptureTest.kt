package com.example.authvault

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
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
                Account("design@example.invalid", "MZXW6", issuer = "Northstar Studio", icon = "N", favorite = true, sortOrder = 0),
                Account("team@example.invalid", "MY", issuer = "Juniper Mail", icon = "J", color = "#B1DDD3", sortOrder = 1),
                Account("build@example.invalid", "MZXQ", issuer = "Lantern Cloud", icon = "L", color = "#D4C7F4", sortOrder = 2)
            )
        )
        ui.setContent {
            VaultTheme(Options(theme = "light"), false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    androidx.compose.material3.Surface(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                        AccountList(
                            snapshot, Options(), false, Clock.fixed(Instant.ofEpochSecond(1700000000), ZoneOffset.UTC),
                            {}, {}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}
                        )
                    }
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
