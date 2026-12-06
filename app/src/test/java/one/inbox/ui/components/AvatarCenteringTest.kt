package one.inbox.ui.components

import android.graphics.Bitmap
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import one.inbox.ui.theme.OneInboxTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-night-xxhdpi")
class AvatarCenteringTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** A dark badge, so only the initial's light ink counts. */
    private fun darkIcon(): ImageBitmap {
        val bitmap = ImageBitmap(48, 48)
        Canvas(bitmap).drawRect(0f, 0f, 48f, 48f, Paint().apply { color = Color(0xFF101010) })
        return bitmap
    }

    /** Center of the light pixels (the initial), relative to the avatar's center, in px. */
    private fun inkOffset(title: String, badge: Boolean): Pair<Float, Float> {
        compose.setContent {
            OneInboxTheme(darkTheme = true) {
                Box(Modifier.testTag("avatar")) { Avatar(title, appIcon = if (badge) darkIcon() else null) }
            }
        }
        compose.waitForIdle()
        // captureToImage (PixelCopy) times out under Robolectric; drawing the view works.
        val view = compose.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val full = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(full))
        val bounds = compose.onNodeWithTag("avatar").fetchSemanticsNode().boundsInRoot
        var minX = Int.MAX_VALUE; var maxX = -1; var minY = Int.MAX_VALUE; var maxY = -1
        for (y in 0 until bounds.height.toInt()) for (x in 0 until bounds.width.toInt()) {
            val argb = full.getPixel(bounds.left.toInt() + x, bounds.top.toInt() + y)
            if (Color(argb).luminance() > 0.3f) {
                minX = minOf(minX, x); maxX = maxOf(maxX, x)
                minY = minOf(minY, y); maxY = maxOf(maxY, y)
            }
        }
        val avatarPx = 46 * 3f
        return ((minX + maxX + 1) / 2f - avatarPx / 2) to ((minY + maxY + 1) / 2f - avatarPx / 2)
    }

    @Test
    fun initialIsCenteredWithABadge() {
        val (dx, dy) = inkOffset("Fortune", badge = true)
        assertEquals("horizontal offset", 0f, dx, 2f)
        assertEquals("vertical offset", 0f, dy, 2f)
    }

    @Test
    fun initialIsCenteredWithoutABadge() {
        val (dx, dy) = inkOffset("Stormy", badge = false)
        assertEquals("horizontal offset", 0f, dx, 2f)
        assertEquals("vertical offset", 0f, dy, 2f)
    }
}
