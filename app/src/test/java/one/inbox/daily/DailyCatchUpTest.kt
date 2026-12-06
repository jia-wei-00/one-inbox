package one.inbox.daily

import one.inbox.feature.catchup.MSG_NO_API_KEY
import one.inbox.feature.catchup.MSG_NO_SUBSCRIPTION
import one.inbox.summary.CatchUp
import one.inbox.summary.CatchUpItem
import one.inbox.summary.CatchUpOutcome
import one.inbox.summary.StoredCatchUp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime

class DailyCatchUpTest {
    private val kl = ZoneId.of("Asia/Kuala_Lumpur")
    private fun at(h: Int, m: Int, s: Int = 0) = ZonedDateTime.of(2026, 12, 6, h, m, s, 0, kl)

    @Test
    fun laterTodayWaitsUntilThen() {
        assertEquals(Duration.ofMinutes(90), delayUntilNext(at(6, 30), 8 * 60))
    }

    @Test
    fun aTimeAlreadyPassedMeansTomorrow() {
        assertEquals(Duration.ofHours(23), delayUntilNext(at(9, 0), 8 * 60))
    }

    @Test
    fun exactlyNowMeansTomorrow() {
        // The run that's ending now schedules the next one; it must not fire again at once.
        assertEquals(Duration.ofHours(24), delayUntilNext(at(8, 0), 8 * 60))
    }

    @Test
    fun keepsTheClockTimeAcrossADaylightSavingChange() {
        val london = ZonedDateTime.of(2027, 3, 27, 9, 0, 0, 0, ZoneId.of("Europe/London"))
        // Clocks go forward overnight, so 08:00 tomorrow is 22 real hours away.
        assertEquals(Duration.ofHours(22), delayUntilNext(london, 8 * 60))
    }

    private fun done(needsReply: Int, worthKnowing: Int): CatchUpOutcome {
        fun items(n: Int) = List(n) { CatchUpItem("k$it", "s") }
        val catchUp = CatchUp(items(needsReply), items(worthKnowing), items(2))
        return CatchUpOutcome.Done(StoredCatchUp(catchUp, 0, emptyList(), 5, 2, 0))
    }

    @Test
    fun aReadySummarySaysWhatNeedsYou() {
        assertEquals(CatchUpNotice("Your catch-up is ready", "3 need a reply · 1 worth knowing"), noticeFor(done(3, 1)))
        assertEquals(CatchUpNotice("Your catch-up is ready", "1 needs a reply"), noticeFor(done(1, 0)))
        assertEquals(CatchUpNotice("Your catch-up is ready", "Nothing needs you"), noticeFor(done(0, 0)))
    }

    @Test
    fun nothingUnreadMeansNoNotification() {
        assertNull(noticeFor(CatchUpOutcome.NoUnread))
    }

    @Test
    fun failuresSayWhy() {
        val title = "Couldn't make today's catch-up"
        assertEquals(CatchUpNotice(title, MSG_NO_API_KEY), noticeFor(CatchUpOutcome.NoApiKey))
        assertEquals(CatchUpNotice(title, MSG_NO_SUBSCRIPTION), noticeFor(CatchUpOutcome.NoSubscription))
        assertEquals(CatchUpNotice(title, "No connection"), noticeFor(CatchUpOutcome.Failed("No connection")))
        assertEquals(
            CatchUpNotice(title, "Claude declined to summarize this batch."),
            noticeFor(CatchUpOutcome.Refused("Claude")),
        )
    }
}
