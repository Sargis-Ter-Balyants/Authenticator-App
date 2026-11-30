package com.example.authvault

import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.authvault.otp.Account
import com.example.authvault.otp.Base32
import com.example.authvault.otp.Otp
import com.example.authvault.otp.VaultSnapshot
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class AccessibleAccountsTest {
    @get:Rule val ui = createComposeRule()

    @Test fun landscapeWithDoubleFontScaleSupportsScrollSearchAndMaskedCopy() {
        val accounts = (1..24).map { index ->
            Account(
                label = "Sample account $index",
                issuer = "Synthetic service $index",
                secret = Base32.encode("screen-test-key-$index".toByteArray()),
                digits = if (index == 24) 8 else 6,
                sortOrder = index.toLong()
            )
        }
        val target = accounts.last()
        val options = Options(masked = true)
        val instant = Instant.ofEpochSecond(1_700_000_000)
        val clock = Clock.fixed(instant, ZoneOffset.UTC)
        val code = Otp.code(target, instant.epochSecond)
        val grouped = code.chunked(4).joinToString(" ")
        val copied = AtomicReference<String>()
        val destination = AtomicReference<String>()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val button = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

        ui.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(760.dp, 360.dp)) then DeviceConfigurationOverride.FontScale(2f)
            ) {
                VaultTheme(options, false) {
                    Surface {
                        AccountList(
                            snapshot = VaultSnapshot(accounts), options = options, premium = false, clock = clock,
                            navigate = destination::set, edit = {}, export = {}, copy = copied::set, lock = {},
                            sort = {}, delete = {}, move = { _, _ -> }, reorderAccounts = {}, save = {}, advance = {}
                        )
                    }
                }
            }
        }

        val list = ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
        list.performScrollToKey(target.id)
        ui.onNodeWithText(target.issuer).assertIsDisplayed()
        list.performScrollToIndex(0)
        val search = ui.onNode(hasSetTextAction() and hasText(context.getString(R.string.search)))
        search.performScrollTo().assertIsDisplayed().performSemanticsAction(SemanticsActions.SetText) { setText ->
            setText(AnnotatedString(target.issuer))
        }
        list.performScrollToKey(target.id)
        ui.onNodeWithText("•••• ••••").performScrollTo().assertIsDisplayed()
        val sensitiveText = hasText(code, substring = true) or hasText(grouped, substring = true) or
            hasContentDescription(code, substring = true) or hasContentDescription(grouped, substring = true)
        ui.onAllNodes(sensitiveText, useUnmergedTree = true).assertCountEquals(0)

        val copy = ui.onNode(button and hasText(context.getString(R.string.copy)))
        copy.performScrollTo().assertIsDisplayed().assertHasClickAction().performClick()
        ui.waitUntil(5000) { copied.get() == code }
        ui.onAllNodes(sensitiveText, useUnmergedTree = true).assertCountEquals(0)

        val add = ui.onNode(button and hasText(context.getString(R.string.add_account)))
        add.assertIsDisplayed().assertHasClickAction().performClick()
        assertEquals("add", destination.get())
    }
}
