package com.example.authvault.vault

import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.example.authvault.otp.Account
import com.example.authvault.otp.Base32
import com.example.authvault.otp.Folder
import com.example.authvault.otp.OtpType
import com.example.authvault.otp.VaultSnapshot
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

class CredentialTestActivity : FragmentActivity()

@RunWith(AndroidJUnit4::class)
class RepositoryCredentialChecks {
    @Test fun exerciseEncryptedRepositoryWithSystemCredential() {
        val pin = InstrumentationRegistry.getArguments().getString("testDevicePin")
        assumeTrue("Requires a disposable PIN-protected emulator", pin?.matches(Regex("[0-9]{4,16}")) == true)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val vault = DeviceVault(instrumentation.targetContext)
        val device = UiDevice.getInstance(instrumentation)
        ActivityScenario.launch(CredentialTestActivity::class.java).use { scenario ->
            lateinit var activity: FragmentActivity
            scenario.onActivity { activity = it }
            runBlocking {
                suspend fun <T> authorized(block: suspend () -> T): T = coroutineScope {
                    val result = async(Dispatchers.Default) { block() }
                    // Only type a synthetic test credential into Android's credential owner.
                    check(
                        device.wait(Until.hasObject(By.clazz("android.widget.EditText").pkg("com.android.systemui")), 6000) ||
                            device.wait(Until.hasObject(By.clazz("android.widget.EditText").pkg("com.android.settings")), 6000)
                    )
                    device.executeShellCommand("input text " + requireNotNull(pin))
                    device.pressEnter()
                    withTimeout(15000) { result.await() }
                }
                try {
                    authorized { vault.authenticate(activity) }
                    val folder = Folder("Fixture " + UUID.randomUUID())
                    vault.saveFolder(folder)
                    val item = Account("test", Base32.encode(UUID.randomUUID().toString().toByteArray()), type = OtpType.HOTP, folderId = folder.id)
                    vault.save(item)
                    assertEquals(
                        VaultError.DUPLICATE,
                        (
                            runCatching {
                                vault.save(item.copy(id = UUID.randomUUID().toString()))
                            }.exceptionOrNull() as VaultException
                            ).reason
                    )
                    coroutineScope { List(12) { async { vault.advance(item.id) } }.awaitAll() }
                    vault.save(item.copy(favorite = true))
                    val saved = vault.state.value!!.accounts.single { it.id == item.id }
                    assertTrue(saved.favorite)
                    assertEquals(12L, saved.counter)
                    vault.deleteFolder(folder.id)
                    assertNull(vault.state.value!!.accounts.single { it.id == item.id }.folderId)
                    val grant = authorized { vault.freshAuth(activity) }
                    assertTrue(vault.export(grant).accounts.any { it.id == item.id })
                    assertTrue(runCatching { vault.export(grant) }.exceptionOrNull() is VaultException)
                    assertTrue(runCatching { vault.importSnapshot(VaultSnapshot(), replace = true) }.exceptionOrNull() is VaultException)
                    vault.lock()
                    assertNull(vault.state.value)
                    authorized { vault.authenticate(activity) }
                    assertEquals(12L, vault.state.value!!.accounts.single { it.id == item.id }.counter)
                    vault.delete(setOf(item.id))
                    assertTrue(vault.state.value!!.accounts.none { it.id == item.id })
                } finally {
                    vault.lock()
                }
            }
        }
    }
}
