package com.example.authvault

import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class CredentialJourneyTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun present(text: String) = ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun click(text: String) {
        ui.waitUntil("Find action $text", 30000) { present(text) }
        val node = ui.onNodeWithText(text)
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
    }

    @Test fun unlockCreateCopyLockReopenAndDelete() {
        val pin = InstrumentationRegistry.getArguments().getString("testDevicePin")
        assumeTrue("Requires a disposable emulator configured with testDevicePin", pin?.matches(Regex("[0-9]{4,16}")) == true)
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        fun enterDeviceCredential() {
            // Credential prompts run in System UI or Settings, outside the app semantics tree.
            check(
                device.wait(Until.hasObject(By.clazz("android.widget.EditText").pkg("com.android.systemui")), 10000) ||
                    device.wait(Until.hasObject(By.clazz("android.widget.EditText").pkg("com.android.settings")), 10000)
            )
            device.executeShellCommand("input text " + requireNotNull(pin))
            device.pressKeyCode(KeyEvent.KEYCODE_ENTER)
        }
        fun unlock(destination: String = "Add account") {
            click("Unlock vault")
            enterDeviceCredential()
            ui.waitUntil("Resume requested action after system authentication", 30000) { present(destination) }
        }
        ui.waitUntil(15000) { present("Get started") || present("Unlock vault") }
        if (present("Get started")) click("Get started")
        unlock()
        click("Add account")
        click("Enter setup key")
        val label = "Synthetic-" + UUID.randomUUID().toString().take(8)
        ui.onNodeWithText("Account label").performTextInput(label)
        val secret = com.example.authvault.otp.Base32.encode(UUID.randomUUID().toString().toByteArray())
        ui.onNodeWithText("Base32 setup key").performTextInput(secret)
        ui.runOnUiThread { ui.activity.window.insetsController?.hide(android.view.WindowInsets.Type.ime()) }
        click("Save")
        ui.waitUntil("Save account and return to the list", 30000) {
            val rejected = listOf(R.string.invalid, R.string.duplicate, R.string.operation_failed, R.string.session_ended)
                .firstOrNull { present(ui.activity.getString(it)) }
            check(rejected == null) { "Save was rejected with message resource $rejected" }
            present("Accounts") && present("Search accounts")
        }
        ui.onNodeWithText("Search accounts").performTextInput(label)
        ui.onAllNodesWithText(label).onLast().assertIsDisplayed()
        click("Copy")
        click("Lock")
        unlock()
        ui.onNodeWithText("Search accounts").performTextInput(label)
        ui.onAllNodesWithText(label).onLast().assertIsDisplayed()
        val context = ui.activity
        val files = listOf(context.getDatabasePath("unused").parentFile, context.filesDir).filterNotNull()
        files.forEach { root ->
            root.walkTopDown().filter { it.isFile }.forEach {
                val contents = it.readBytes().toString(Charsets.ISO_8859_1)
                assertFalse("Plaintext fixture found in app storage", contents.contains(label) || contents.contains(secret))
            }
        }
        click("More")
        click("Edit")
        ui.onNodeWithText("Service or issuer").performTextInput("Test Service")
        ui.runOnUiThread { ui.activity.window.insetsController?.hide(android.view.WindowInsets.Type.ime()) }
        click("Save")
        ui.waitUntil("Return from editing metadata", 15000) { present("Search accounts") }
        ui.onNodeWithText("Search accounts").performTextReplacement(label)
        ui.onNodeWithText("Test Service").assertIsDisplayed()
        click("More")
        click("Delete")
        click("Confirm")
        ui.waitUntil(5000) { present("No matching accounts") || present("Add your first account") }
        click("Settings")
        ui.onNodeWithText("Lock after backgrounding", substring = true).performClick()
        click("Immediately")
        click("Backup and restore")
        click("Create encrypted backup")
        val filename = "AuthVault-" + UUID.randomUUID().toString().take(8) + ".avbk"
        val pickerApp = java.util.regex.Pattern.compile("com\\.(google\\.)?android\\.documentsui")
        val nameField = device.wait(Until.findObject(By.clazz("android.widget.EditText").pkg(pickerApp)), 15000)
        checkNotNull(nameField) { "Android did not open the create-document picker" }
        nameField.text = filename
        val saveFile = device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("(?i)save")).pkg(pickerApp)), 5000)
        checkNotNull(saveFile).click()
        unlock("Backup password")
        val passphrase = "synthetic password for a device test"
        ui.onNodeWithText("Backup password").performTextInput(passphrase)
        ui.onNodeWithText("Confirm password").performTextInput(passphrase)
        ui.runOnUiThread { ui.activity.window.insetsController?.hide(android.view.WindowInsets.Type.ime()) }
        click("Encrypt and save backup")
        enterDeviceCredential()
        ui.waitUntil("Write portable file after fresh authentication", 30000) { present("Encrypted backup saved.") }
        click("Select AuthVault backup")
        val document = device.wait(Until.findObject(By.text(filename).pkg(pickerApp)), 15000)
        checkNotNull(document) { "Android did not list the saved fixture" }.click()
        unlock("Backup password")
        ui.onNodeWithText("Backup password").performTextInput(passphrase)
        ui.runOnUiThread { ui.activity.window.insetsController?.hide(android.view.WindowInsets.Type.ime()) }
        click("Open backup preview")
        ui.waitUntil("Preview selected backup", 30000) { present("Review accounts") }
        click("Back")
        if (present("Accounts")) click("Settings")
        click("Lifetime Premium")
        click("Restore purchases")
        ui.onNodeWithText("Lifetime Premium").assertIsDisplayed()
    }
}
