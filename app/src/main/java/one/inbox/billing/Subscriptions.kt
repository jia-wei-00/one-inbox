package one.inbox.billing

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow

/** The Play subscription product behind One Inbox AI; its base plans are set up in Play Console. */
const val ONE_INBOX_AI_PRODUCT = "one_inbox_ai"

/** A base plan the owner can buy, priced by Play in the user's currency. */
data class SubscriptionPlan(val offerToken: String, val price: String, val yearly: Boolean)

sealed interface SubscriptionStatus {
    /** Play hasn't answered yet. */
    data object Checking : SubscriptionStatus

    /** No Play Store, or this install can't use Play Billing (e.g. a sideloaded build). */
    data object Unavailable : SubscriptionStatus
    data object NotSubscribed : SubscriptionStatus

    /** Bought, but the payment hasn't gone through yet (e.g. cash at a shop). */
    data object Pending : SubscriptionStatus
    data object Active : SubscriptionStatus
}

/** The One Inbox AI subscription, as Google Play reports it. Nothing about it is stored by the app. */
interface Subscriptions {
    val status: StateFlow<SubscriptionStatus>
    val plans: StateFlow<List<SubscriptionPlan>>

    /** Asks Play again for the plans and the owner's purchases ("Restore" does this too). */
    suspend fun refresh()

    /** The active subscription's purchase token, which is the key the server checks; null without one. */
    suspend fun activeToken(): String?

    fun purchase(activity: Activity, plan: SubscriptionPlan)
}

/** What the app needs from a Play purchase, so the rules below don't depend on Play's classes. */
data class OwnedPurchase(val products: List<String>, val purchased: Boolean, val pending: Boolean, val token: String)

fun statusOf(purchases: List<OwnedPurchase>): SubscriptionStatus {
    val ours = purchases.filter { ONE_INBOX_AI_PRODUCT in it.products }
    return when {
        ours.any { it.purchased } -> SubscriptionStatus.Active
        ours.any { it.pending } -> SubscriptionStatus.Pending
        else -> SubscriptionStatus.NotSubscribed
    }
}

fun activeTokenOf(purchases: List<OwnedPurchase>): String? =
    purchases.firstOrNull { ONE_INBOX_AI_PRODUCT in it.products && it.purchased }?.token

/** A Play subscription offer: [offerId] is null for a base plan's own offer. */
data class PlayOffer(val offerId: String?, val offerToken: String, val price: String, val billingPeriod: String)

/** The base plans, monthly first; promotional offers aren't shown. */
fun plansOf(offers: List<PlayOffer>): List<SubscriptionPlan> =
    offers.filter { it.offerId == null }
        .map { SubscriptionPlan(it.offerToken, it.price, yearly = it.billingPeriod == "P1Y") }
        .sortedBy { it.yearly }
