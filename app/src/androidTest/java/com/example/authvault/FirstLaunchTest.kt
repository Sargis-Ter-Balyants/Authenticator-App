package com.example.authvault

import android.view.WindowManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FirstLaunchTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun startsProtectedAndOffersDeviceAuthentication() {
        val intro = ui.activity.getString(R.string.get_started)
        val unlock = ui.activity.getString(R.string.unlock)
        ui.waitUntil(15000) {
            ui.onAllNodes(hasText(intro) or hasText(unlock)).fetchSemanticsNodes().isNotEmpty()
        }
        if (ui.onAllNodesWithText(intro).fetchSemanticsNodes().isNotEmpty()) ui.onNodeWithText(intro).performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText(unlock).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(unlock).assertHasClickAction()
        ui.runOnUiThread {
            assertTrue(ui.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
    }
}
