package one.inbox.ui

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import one.inbox.ui.components.initialsOf
import one.inbox.ui.components.senderColorIndex
import one.inbox.ui.theme.ExpressiveMotion
import one.inbox.ui.theme.QuietDark
import one.inbox.ui.theme.QuietLight
import one.inbox.ui.theme.SENDER_COLOR_COUNT
import one.inbox.ui.theme.accent
import one.inbox.ui.theme.doneGreen
import one.inbox.ui.theme.isDark
import one.inbox.ui.theme.motionEnabled
import one.inbox.ui.theme.onAccent
import one.inbox.ui.theme.ownBubble
import one.inbox.ui.theme.senderColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DesignSystemTest {

    @Test
    fun senderColorIndexIsStableAndInRange() {
        assertEquals(senderColorIndex("Alex Tan"), senderColorIndex("Alex Tan"))
        val random = Random(42)
        repeat(200) {
            val key = buildString { repeat(random.nextInt(0, 24)) { append(Char(random.nextInt(0x20, 0x7FF))) } }
            assertTrue(senderColorIndex(key) in 0 until SENDER_COLOR_COUNT)
        }
        assertEquals(6, SENDER_COLOR_COUNT)
    }

    @Test
    fun initialsOfHandlesLatinCjkEmojiAndBlank() {
        assertEquals("A", initialsOf("Alex Tan"))
        assertEquals("A", initialsOf("  alex"))
        assertEquals("陈", initialsOf("陈明"))
        assertEquals("😀", initialsOf("😀 party"))
        assertEquals("?", initialsOf("  "))
        assertEquals("?", initialsOf(""))
    }

    @Test
    fun motionEnabledOnlyFalseAtZero() {
        assertFalse(motionEnabled(0f))
        assertTrue(motionEnabled(0.5f))
        assertTrue(motionEnabled(1f))
    }

    @Test
    fun expressiveMotionSnapsWhenDisabled() {
        assertTrue(ExpressiveMotion.defaultSpatialSpec<Float>(enabled = false) is SnapSpec)
        val spring = ExpressiveMotion.defaultSpatialSpec<Float>() as SpringSpec
        assertEquals(0.8f, spring.dampingRatio)
        assertEquals(380f, spring.stiffness)
        assertTrue(ExpressiveMotion.fastEffectsSpec<Float>(enabled = false) is SnapSpec)
    }

    @Test
    fun darkSchemeMatchesSpecTokens() {
        assertEquals(Color(0xFF121314), QuietDark.background)
        assertEquals(Color(0xFF121314), QuietDark.surface)
        assertEquals(Color(0xFF1A1B1D), QuietDark.surfaceContainer)
        assertEquals(Color(0xFF222326), QuietDark.surfaceContainerHigh)
        assertEquals(Color(0xFF2B2C30), QuietDark.surfaceContainerHighest)
        assertEquals(Color(0xFFE6E6E6), QuietDark.onSurface)
        assertEquals(Color(0xFF9A9CA1), QuietDark.onSurfaceVariant)
        assertEquals(Color(0xFF2A2B2E), QuietDark.outlineVariant)
        assertEquals(Color(0xFFE6E6E6), QuietDark.primary)
        assertEquals(Color(0xFF121314), QuietDark.onPrimary)
        assertEquals(Color(0xFF7AA7FF), QuietDark.accent)
        assertEquals(Color(0xFF26344A), QuietDark.ownBubble)
    }

    @Test
    fun lightSchemeMatchesSpecTokens() {
        assertEquals(Color(0xFFFFFFFF), QuietLight.background)
        assertEquals(Color(0xFFFFFFFF), QuietLight.surface)
        assertEquals(Color(0xFFF2F2F3), QuietLight.surfaceContainerHigh)
        assertEquals(Color(0xFFE8E8EA), QuietLight.surfaceContainerHighest)
        assertEquals(Color(0xFF17181A), QuietLight.onSurface)
        assertEquals(Color(0xFF5E6066), QuietLight.onSurfaceVariant)
        assertEquals(Color(0xFFE3E3E5), QuietLight.outlineVariant)
        assertEquals(Color(0xFF17181A), QuietLight.primary)
        assertEquals(Color(0xFFFFFFFF), QuietLight.onPrimary)
        assertEquals(Color(0xFF1F5FD1), QuietLight.accent)
        assertEquals(Color(0xFFDCE6F7), QuietLight.ownBubble)
    }

    @Test
    fun noVioletLeftInTheSchemes() {
        // The whole point: the primary is ink, not a hue.
        for (scheme in listOf(QuietDark, QuietLight)) {
            val p = scheme.primary
            assertTrue("primary is neutral", maxOf(p.red, p.green, p.blue) - minOf(p.red, p.green, p.blue) < 0.03f)
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance() + 0.05f
        val lb = b.luminance() + 0.05f
        return maxOf(la, lb) / minOf(la, lb)
    }

    @Test
    fun textColorsMeetContrast() {
        assertTrue(QuietDark.isDark)
        assertFalse(QuietLight.isDark)
        for (scheme in listOf(QuietDark, QuietLight)) {
            fun check(name: String, fg: Color, bg: Color) =
                assertTrue("$name: ${contrast(fg, bg)}", contrast(fg, bg) >= 4.5f)
            check("accent on surface", scheme.accent, scheme.surface)
            check("onAccent on accent", scheme.onAccent, scheme.accent)
            check("onSurfaceVariant on surface", scheme.onSurfaceVariant, scheme.surface)
            check("onPrimary on primary", scheme.onPrimary, scheme.primary)
            check("doneGreen on containerHigh", scheme.doneGreen, scheme.surfaceContainerHigh)
            check("error on surface", scheme.error, scheme.surface)
            check("onSurface on ownBubble", scheme.onSurface, scheme.ownBubble)
            // Sender names sit on incoming bubbles (surfaceContainerHigh).
            repeat(SENDER_COLOR_COUNT) { i -> check("sender $i", scheme.senderColor(i), scheme.surfaceContainerHigh) }
        }
    }
}
