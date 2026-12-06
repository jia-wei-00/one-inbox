package one.inbox.daily

import one.inbox.feature.catchup.MSG_NO_API_KEY
import one.inbox.feature.catchup.MSG_NO_SUBSCRIPTION
import one.inbox.feature.catchup.refusedMessage
import one.inbox.summary.CatchUpOutcome
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

/** The daily catch-up's default time, 08:00, in minutes after midnight. */
const val DEFAULT_DAILY_MINUTES = 8 * 60

/** How long from [now] until the next [minuteOfDay] on the wall clock; never zero. */
fun delayUntilNext(now: ZonedDateTime, minuteOfDay: Int): Duration {
    val time = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
    var next = now.toLocalDate().atTime(time).atZone(now.zone)
    if (!next.isAfter(now)) next = now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
    return Duration.between(now, next)
}

data class CatchUpNotice(val title: String, val text: String)

private const val FAILED_TITLE = "Couldn't make today's catch-up"

/** What the daily notification says about [outcome]; null when there's nothing to tell. */
fun noticeFor(outcome: CatchUpOutcome): CatchUpNotice? = when (outcome) {
    is CatchUpOutcome.Done -> {
        val c = outcome.stored.catchUp
        val parts = buildList {
            val replies = c.needsReply.size
            if (replies > 0) add(if (replies == 1) "1 needs a reply" else "$replies need a reply")
            if (c.worthKnowing.isNotEmpty()) add("${c.worthKnowing.size} worth knowing")
        }
        CatchUpNotice("Your catch-up is ready", parts.joinToString(" · ").ifEmpty { "Nothing needs you" })
    }
    CatchUpOutcome.NoUnread -> null
    CatchUpOutcome.NoApiKey -> CatchUpNotice(FAILED_TITLE, MSG_NO_API_KEY)
    CatchUpOutcome.NoSubscription -> CatchUpNotice(FAILED_TITLE, MSG_NO_SUBSCRIPTION)
    is CatchUpOutcome.Refused -> CatchUpNotice(FAILED_TITLE, refusedMessage(outcome.providerName))
    is CatchUpOutcome.Failed -> CatchUpNotice(FAILED_TITLE, outcome.message)
}
