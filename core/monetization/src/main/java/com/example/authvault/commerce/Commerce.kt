package com.example.authvault.commerce

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow

enum class Entitlement { UNKNOWN, FREE, PREMIUM }
enum class PurchaseStatus { READY, PENDING, VERIFYING, CANCELED, UNAVAILABLE }

data class CommerceState(val entitlement: Entitlement = Entitlement.UNKNOWN, val status: PurchaseStatus = PurchaseStatus.READY, val price: String? = null)

interface CommerceController {
    val state: StateFlow<CommerceState>
    fun refresh()
    fun purchase(activity: Activity)
    fun close()
}

internal fun entitlementAfterOutage(hasVerifiedReceipt: Boolean) = if (hasVerifiedReceipt) Entitlement.PREMIUM else Entitlement.UNKNOWN

internal fun emptyInventory(hasPendingPayment: Boolean, unreadableReceipt: Boolean, price: String?): CommerceState {
    val status = when {
        hasPendingPayment -> PurchaseStatus.PENDING
        unreadableReceipt || price == null -> PurchaseStatus.UNAVAILABLE
        else -> PurchaseStatus.READY
    }
    return CommerceState(if (hasPendingPayment || unreadableReceipt) Entitlement.UNKNOWN else Entitlement.FREE, status, price)
}

internal fun eligibleForBanner(entitlement: Entitlement, consentAllowed: Boolean, online: Boolean): Boolean =
    entitlement == Entitlement.FREE && consentAllowed && online
