package one.inbox.feature.inbox

import org.junit.Assert.assertEquals
import org.junit.Test

class InboxLabelsTest {

    @Test
    fun countLabelIsBlankWhenNothingUnread() {
        assertEquals("", inboxCountLabel(0))
    }

    @Test
    fun countLabelShowsUnread() {
        assertEquals("7 unread", inboxCountLabel(7))
        assertEquals("1 unread", inboxCountLabel(1))
    }

    @Test
    fun fabLabelShowsCountOnlyWhenUnread() {
        assertEquals("Catch up · 7", catchUpLabel(7))
        assertEquals("Catch up", catchUpLabel(0))
    }

    @Test
    fun filterChipNamesTheSelectedAppOrAllApps() {
        val labels = mapOf("com.whatsapp" to "WhatsApp")
        assertEquals("All apps", filterChipLabel(null) { labels.getValue(it) })
        assertEquals("WhatsApp", filterChipLabel("com.whatsapp") { labels.getValue(it) })
    }
}
