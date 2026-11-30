package com.example.authvault.commerce

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import app.cash.turbine.test
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DevelopmentPurchaseTest {
    @Test fun entitlementFlowRestoresAnExplicitDevelopmentPurchase() = runTest {
        val context = mockk<Context>()
        val preferences = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>()
        var owned = false
        every { context.getSharedPreferences("debug-only-purchase", Context.MODE_PRIVATE) } returns preferences
        every { context.getString(R.string.test_product) } returns "Debug purchase"
        every { preferences.getBoolean("owned", false) } answers { owned }
        every { preferences.edit() } returns editor
        every { editor.putBoolean("owned", true) } returns editor
        every { editor.apply() } answers { owned = true }

        val controller = createCommerceController(context)
        controller.state.test {
            assertEquals(Entitlement.UNKNOWN, awaitItem().entitlement)
            controller.refresh()
            assertEquals(Entitlement.FREE, awaitItem().entitlement)
            controller.purchase(mockk<Activity>())
            assertEquals(Entitlement.PREMIUM, awaitItem().entitlement)
            cancelAndIgnoreRemainingEvents()
        }
        controller.close()
        val restored = createCommerceController(context)
        restored.refresh()
        assertEquals(Entitlement.PREMIUM, restored.state.value.entitlement)
        restored.close()
    }
}
