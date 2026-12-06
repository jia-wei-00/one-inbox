package one.inbox.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubscriptionsTest {
    private fun purchase(token: String, purchased: Boolean = true, pending: Boolean = false, product: String = ONE_INBOX_AI_PRODUCT) =
        OwnedPurchase(listOf(product), purchased, pending, token)

    @Test
    fun noPurchasesIsNotSubscribed() {
        assertEquals(SubscriptionStatus.NotSubscribed, statusOf(emptyList()))
        assertNull(activeTokenOf(emptyList()))
    }

    @Test
    fun aPurchasedSubscriptionIsActiveAndGivesItsToken() {
        val purchases = listOf(purchase("other", product = "something_else"), purchase("t1"))
        assertEquals(SubscriptionStatus.Active, statusOf(purchases))
        assertEquals("t1", activeTokenOf(purchases))
    }

    @Test
    fun aPendingPaymentIsPendingWithNoToken() {
        val purchases = listOf(purchase("t1", purchased = false, pending = true))
        assertEquals(SubscriptionStatus.Pending, statusOf(purchases))
        assertNull(activeTokenOf(purchases))
    }

    @Test
    fun otherProductsDontCount() {
        val purchases = listOf(purchase("t1", product = "something_else"))
        assertEquals(SubscriptionStatus.NotSubscribed, statusOf(purchases))
        assertNull(activeTokenOf(purchases))
    }

    @Test
    fun plansAreTheBasePlansMonthlyFirst() {
        val offers = listOf(
            PlayOffer(null, "year", "RM 19.90", "P1Y"),
            PlayOffer("intro", "trial", "Free", "P1W"),
            PlayOffer(null, "month", "RM 3.90", "P1M"),
        )
        assertEquals(
            listOf(SubscriptionPlan("month", "RM 3.90", yearly = false), SubscriptionPlan("year", "RM 19.90", yearly = true)),
            plansOf(offers),
        )
    }
}
