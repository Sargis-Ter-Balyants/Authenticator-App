package com.example.authvault.commerce

import org.junit.Assert.assertEquals
import org.junit.Test

class CommercePolicyTest {
    @Test fun outagePreservesOnlyAnAlreadyVerifiedPurchase() {
        assertEquals(Entitlement.PREMIUM, entitlementAfterOutage(true))
        assertEquals(Entitlement.UNKNOWN, entitlementAfterOutage(false))
    }

    @Test fun successfulInventoryCheckConfirmsFreeOnlyWhenNoPendingOrCachedEvidenceExists() {
        assertEquals(Entitlement.FREE, emptyInventory(false, false, "€5").entitlement)
        assertEquals(PurchaseStatus.PENDING, emptyInventory(true, false, "€5").status)
        assertEquals(Entitlement.UNKNOWN, emptyInventory(true, false, "€5").entitlement)
        assertEquals(Entitlement.UNKNOWN, emptyInventory(false, true, null).entitlement)
    }

    @Test fun bannerNeedsAllThreeConditions() {
        for (entitlement in Entitlement.entries) {
            for (online in listOf(false, true)) {
                for (allowed in listOf(false, true)) {
                    assertEquals(entitlement == Entitlement.FREE && online && allowed, eligibleForBanner(entitlement, allowed, online))
                }
            }
        }
    }
}
