package com.example.authvault.commerce

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlin.coroutines.resume
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

fun createCommerceController(context: Context): CommerceController = PlayCommerce(context.applicationContext)

private class PlayCommerce(context: Context) : CommerceController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(CommerceState())
    override val state = mutable.asStateFlow()
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val cache = PurchaseCache(context)
    private val verifier = PurchaseVerifier(context)
    private var receipt: String? = null
    private var details: ProductDetails? = null
    private var offer: ProductDetails.OneTimePurchaseOfferDetails? = null
    private val billing = BillingClient.newBuilder(context)
        .setListener { result, _ ->
            when (result.responseCode) {
                BillingClient.BillingResponseCode.OK, BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                    mutable.value = mutable.value.copy(entitlement = entitlementAfterOutage(receipt != null), status = PurchaseStatus.VERIFYING)
                    refresh()
                }
                BillingClient.BillingResponseCode.USER_CANCELED -> status(PurchaseStatus.CANCELED)
                else -> status(PurchaseStatus.UNAVAILABLE)
            }
        }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection().build()
    init {
        scope.launch {
            val cached = withContext(Dispatchers.IO) { runCatching { cache.read() } }
            receipt = cached.getOrNull()
            if (receipt != null) mutable.value = CommerceState(Entitlement.PREMIUM)
            for (request in requests) {
                try {
                    withTimeout(60000) {
                        if (!billing.isReady) connect()
                        reconcile(cached.isFailure)
                    }
                } catch (_: TimeoutCancellationException) {
                    unavailable()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    unavailable()
                }
            }
        }
    }
    private fun unavailable() {
        mutable.value = mutable.value.copy(
            entitlement = entitlementAfterOutage(receipt != null),
            status = PurchaseStatus.UNAVAILABLE
        )
    }
    private fun status(value: PurchaseStatus) {
        mutable.value = mutable.value.copy(status = value)
    }
    override fun refresh() {
        requests.trySend(Unit)
    }
    private suspend fun connect() {
        val ok = suspendCancellableCoroutine { c ->
            billing.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (c.isActive) c.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                }
                override fun onBillingServiceDisconnected() {
                    unavailable()
                }
            })
        }
        check(ok)
    }
    private suspend fun products(): ProductDetails? = suspendCancellableCoroutine { c ->
        val product = QueryProductDetailsParams.Product.newBuilder().setProductId(BuildConfig.PRODUCT)
            .setProductType(BillingClient.ProductType.INAPP).build()
        billing.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()) { result, data ->
            if (c.isActive) {
                c.resume(
                    data.productDetailsList.firstOrNull {
                        result.responseCode == BillingClient.BillingResponseCode.OK &&
                            it.productId == BuildConfig.PRODUCT
                    }
                )
            }
        }
    }
    private suspend fun owned(): List<Purchase> {
        val result = suspendCancellableCoroutine { c ->
            billing.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { result, purchases ->
                if (c.isActive) c.resume(result.responseCode to purchases.toList())
            }
        }
        check(result.first == BillingClient.BillingResponseCode.OK)
        return result.second.filter { BuildConfig.PRODUCT in it.products }
    }
    private suspend fun reconcile(cacheUnreadable: Boolean) {
        details = products()
        offer = details?.oneTimePurchaseOfferDetailsList?.firstOrNull { it.rentalDetails == null }
        mutable.value = mutable.value.copy(price = offer?.formattedPrice)
        val purchases = owned()
        val current = purchases.firstOrNull { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        val token = current?.purchaseToken ?: receipt
        if (token == null) {
            mutable.value = emptyInventory(purchases.isNotEmpty(), cacheUnreadable, offer?.formattedPrice)
            return
        }
        mutable.value = mutable.value.copy(entitlement = entitlementAfterOutage(receipt != null), status = PurchaseStatus.VERIFYING)
        when (verifier.verify(token)) {
            "premium" -> {
                withContext(Dispatchers.IO) { cache.write(token) }
                receipt = token
                mutable.value = CommerceState(Entitlement.PREMIUM, price = offer?.formattedPrice)
            }
            "revoked" -> {
                if (receipt == token) {
                    withContext(Dispatchers.IO) { cache.write(null) }
                    receipt = null
                }
                if (receipt != null) refresh()
                mutable.value = CommerceState(if (receipt == null) Entitlement.FREE else Entitlement.PREMIUM, price = offer?.formattedPrice)
            }
            "pending" -> {
                mutable.value =
                    mutable.value.copy(entitlement = if (receipt == null) Entitlement.UNKNOWN else Entitlement.PREMIUM, status = PurchaseStatus.PENDING)
            }
            else -> unavailable()
        }
    }
    override fun purchase(activity: Activity) {
        val product = details ?: return
        val selection = offer ?: return
        if (mutable.value.entitlement == Entitlement.PREMIUM || !billing.isReady) return
        val params = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(product).apply {
            selection.offerToken?.let { setOfferToken(it) }
        }.build()
        val result = billing.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(params)).build())
        if (result.responseCode == BillingClient.BillingResponseCode.USER_CANCELED) {
            status(PurchaseStatus.CANCELED)
        } else if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            status(PurchaseStatus.UNAVAILABLE)
        }
    }
    override fun close() {
        scope.cancel()
        requests.close()
        billing.endConnection()
    }
}
