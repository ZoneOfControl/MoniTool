package com.monitool.app.data

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Id of the one-time product to create in Play Console: Monetize → Products → In-app products. */
const val PRO_PRODUCT = "pro"

fun createStore(context: Context, onOwned: (Boolean) -> Unit): Store? = PlayStore(context, onOwned)

/** Google Play Billing: one non-consumable product, [PRO_PRODUCT]. */
private class PlayStore(context: Context, private val onOwned: (Boolean) -> Unit) : Store, PurchasesUpdatedListener {
    private val _price = MutableStateFlow<String?>(null)
    override val price: StateFlow<String?> = _price.asStateFlow()

    @Volatile private var details: ProductDetails? = null

    private val client = BillingClient.newBuilder(context.applicationContext)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    override fun start() {
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode != BillingResponseCode.OK) return
                queryProduct()
                restore()
            }

            override fun onBillingServiceDisconnected() = Unit // enableAutoServiceReconnection() handles it
        })
    }

    private fun queryProduct() {
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(PRO_PRODUCT).setProductType(ProductType.INAPP).build()
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(product)).build()) { result, found ->
            if (result.responseCode != BillingResponseCode.OK) return@queryProductDetailsAsync
            val d = found.productDetailsList.firstOrNull { it.productId == PRO_PRODUCT } ?: return@queryProductDetailsAsync
            details = d
            _price.value = d.oneTimePurchaseOfferDetails?.formattedPrice
        }
    }

    override fun buy(activity: Activity): Boolean {
        val d = details ?: run { queryProduct(); return false }
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build()))
            .build()
        return client.launchBillingFlow(activity, params).responseCode == BillingResponseCode.OK
    }

    override fun restore() {
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(ProductType.INAPP).build()) { result, purchases ->
            if (result.responseCode != BillingResponseCode.OK) return@queryPurchasesAsync
            // also turns Pro off after a refund
            onOwned(purchases.any(::isPro))
            purchases.forEach(::acknowledge)
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingResponseCode.OK -> purchases.orEmpty().forEach { p ->
                if (isPro(p)) onOwned(true)
                acknowledge(p)
            }
            BillingResponseCode.ITEM_ALREADY_OWNED -> restore()
            else -> Unit // cancelled or failed: nothing changes
        }
    }

    private fun isPro(p: Purchase) = PRO_PRODUCT in p.products && p.purchaseState == Purchase.PurchaseState.PURCHASED

    /** Google refunds a purchase that is not acknowledged within 3 days. */
    private fun acknowledge(p: Purchase) {
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED || p.isAcknowledged) return
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { }
    }
}
