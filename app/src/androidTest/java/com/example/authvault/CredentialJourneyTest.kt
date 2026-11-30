package com.example.authvault

import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class CredentialJourneyTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun present(text: String) = ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun click(text: String) {
        ui.waitUntil(15000) { present(text) }
        ui.onNodeWithText(text).performScrollTo().performClick()
    }

    @Test fun unlockCreateCopyLockReopenAndDelete() {
        val pin = InstrumentationRegistry.getArguments().getString("testDevicePin")
        assumeTrue("Requires a disposable emulator configured with testDevicePin", pin?.matches(Regex("[0-9]{4,16}")) == true)
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        fun unlock() {
            click("Unlock vault")
            // Credential prompts run in System UI or Settings, outside the app semantics tree.
            check(device.wait(Until.gone(By.pkg(ui.activity.packageName).depth(0)), 8000) ||
                device.wait(Until.hasObject(By.clazz("android.widget.EditText")),5000))
            device.executeShellCommand("input text " + requireNotNull(pin))
            device.pressKeyCode(KeyEvent.KEYCODE_ENTER)
            ui.waitUntil(15000) { present("Add account") }
        }
        ui.waitUntil(15000) { present("Get started") || present("Unlock vault") }
        if (present("Get started")) click("Get started")
        unlock()
        click("Add account")
        click("Enter setup key")
        val label = "Synthetic-" + UUID.randomUUID().toString().take(8)
        ui.onNodeWithText("Account label").performTextInput(label)
        ui.onNodeWithText("Base32 setup key").performTextInput("JBSWY3DPEHPK3PXP")
        click("Save")
        ui.waitUntil(10000) { present(label) }
        click("Copy")
        click("Lock")
        unlock()
        ui.onNodeWithText(label).assertIsDisplayed()
        val context = ui.activity
        val files = listOf(context.getDatabasePath("unused").parentFile, context.filesDir).filterNotNull()
        val secret = "JBSWY3DPEHPK3PXP"
        files.forEach { root -> root.walkTopDown().filter { it.isFile }.forEach {
            val contents = it.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse("Plaintext fixture found in app storage", contents.contains(label) || contents.contains(secret))
        } }
        click("More")
        click("Delete")
        click("Confirm")
        ui.waitUntil(5000) { !present(label) }
    }
}
