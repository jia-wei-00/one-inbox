package one.inbox.billing

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow

/** Play as the tests want it: [token] is the active subscription's, or null for none. */
class FakeSubscriptions(var token: String? = null) : Subscriptions {
    override val status = MutableStateFlow<SubscriptionStatus>(SubscriptionStatus.Checking)
    override val plans = MutableStateFlow<List<SubscriptionPlan>>(emptyList())
    var refreshes = 0
    val purchased = mutableListOf<SubscriptionPlan>()

    override suspend fun refresh() {
        refreshes++
        status.value = if (token != null) SubscriptionStatus.Active else SubscriptionStatus.NotSubscribed
    }

    override suspend fun activeToken(): String? = token

    override fun purchase(activity: Activity, plan: SubscriptionPlan) {
        purchased += plan
    }
}
