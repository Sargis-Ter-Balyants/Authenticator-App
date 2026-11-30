package com.example.authvault.commerce

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Synthetic entitlement is isolated to the debug source set. */
fun createCommerceController(context: Context): CommerceController = object : CommerceController {
    private val store = context.getSharedPreferences("debug-only-purchase", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(CommerceState())
    override val state = mutable.asStateFlow()
    override fun refresh() {
        mutable.value =
            CommerceState(if (store.getBoolean("owned", false)) Entitlement.PREMIUM else Entitlement.FREE, price = context.getString(R.string.test_product))
    }
    override fun purchase(activity: Activity) {
        store.edit().putBoolean("owned", true).apply()
        refresh()
    }
    override fun close() = Unit
}
