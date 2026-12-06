package one.inbox.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import one.inbox.core.di.ApplicationScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** [Subscriptions] through the Play Billing Library. */
@Singleton
class PlayBilling @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) : Subscriptions, PurchasesUpdatedListener {

    private val client = BillingClient.newBuilder(context)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    private val _status = MutableStateFlow<SubscriptionStatus>(SubscriptionStatus.Checking)
    override val status: StateFlow<SubscriptionStatus> = _status.asStateFlow()

    private val _plans = MutableStateFlow<List<SubscriptionPlan>>(emptyList())
    override val plans: StateFlow<List<SubscriptionPlan>> = _plans.asStateFlow()

    @Volatile private var product: ProductDetails? = null

    override suspend fun refresh() {
        if (!connect()) {
            _status.value = SubscriptionStatus.Unavailable
            return
        }
        val details = client.queryProductDetails(
            QueryProductDetailsParams.newBuilder().setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(ONE_INBOX_AI_PRODUCT)
                        .setProductType(BillingClient.ProductType.SUBS)
                        .build(),
                ),
            ).build(),
        )
        product = details.productDetailsList?.firstOrNull()
        _plans.value = plansOf(product?.subscriptionOfferDetails.orEmpty().map(::toOffer))
        queryPurchases()?.let { settle(it) } ?: run { _status.value = SubscriptionStatus.Unavailable }
    }

    override suspend fun activeToken(): String? {
        if (!connect()) return null
        val purchases = queryPurchases() ?: return null
        settle(purchases)
        return activeTokenOf(purchases.map(::toOwned))
    }

    override fun purchase(activity: Activity, plan: SubscriptionPlan) {
        val details = product ?: return
        client.launchBillingFlow(
            activity,
            BillingFlowParams.newBuilder().setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .setOfferToken(plan.offerToken)
                        .build(),
                ),
            ).build(),
        )
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            scope.launch { settle(purchases) }
        }
    }

    /** Acknowledges new purchases (Play refunds any left unacknowledged for 3 days) and updates [status]. */
    private suspend fun settle(purchases: List<Purchase>) {
        purchases.filter {
            it.purchaseState == Purchase.PurchaseState.PURCHASED && !it.isAcknowledged && ONE_INBOX_AI_PRODUCT in it.products
        }.forEach {
            client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(it.purchaseToken).build())
        }
        _status.value = statusOf(purchases.map(::toOwned))
    }

    private suspend fun queryPurchases(): List<Purchase>? {
        val result = client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build(),
        )
        return if (result.billingResult.responseCode == BillingClient.BillingResponseCode.OK) result.purchasesList else null
    }

    private suspend fun connect(): Boolean {
        if (client.isReady) return true
        return suspendCancellableCoroutine { cont ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (cont.isActive) cont.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                }

                override fun onBillingServiceDisconnected() {
                    // Auto reconnection retries on the next call; this attempt has failed.
                    if (cont.isActive) cont.resume(false)
                }
            })
        }
    }

    private fun toOwned(p: Purchase) = OwnedPurchase(
        products = p.products,
        purchased = p.purchaseState == Purchase.PurchaseState.PURCHASED,
        pending = p.purchaseState == Purchase.PurchaseState.PENDING,
        token = p.purchaseToken,
    )

    /** The price that recurs: the last phase, after any free or discounted ones. */
    private fun toOffer(o: ProductDetails.SubscriptionOfferDetails): PlayOffer {
        val phase = o.pricingPhases.pricingPhaseList.last()
        return PlayOffer(o.offerId, o.offerToken, phase.formattedPrice, phase.billingPeriod)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BillingModule {
    @Binds
    abstract fun subscriptions(impl: PlayBilling): Subscriptions
}
