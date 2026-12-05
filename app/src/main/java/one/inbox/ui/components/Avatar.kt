package one.inbox.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import one.inbox.ui.theme.SENDER_COLOR_COUNT

/** Index into the group sender name colors for a sender; stable across runs. */
fun senderColorIndex(sender: String): Int = Math.floorMod(sender.hashCode(), SENDER_COLOR_COUNT)

/** First code point of the trimmed title, uppercased; "?" when the title is blank. */
fun initialsOf(title: String): String {
    val trimmed = title.trim()
    if (trimmed.isEmpty()) return "?"
    val first = String(Character.toChars(trimmed.codePointAt(0)))
    return first.uppercase()
}

// Proportions at the 46dp reference size.
private val ReferenceSize = 46.dp
private val BadgeRing = 2.dp
private val BadgeOverhang = 3.dp

/** The badge icon is at most this share of the avatar, so the initial stays readable. */
private const val BADGE_FRACTION = 0.30f

/** Corner radius as a share of the badge icon. */
private const val BADGE_CORNER_FRACTION = 1f / 3f

/** With a badge, the initial moves up-left by this share of the avatar, away from the badge. */
private const val INITIAL_SHIFT_FRACTION = 0.06f

/**
 * A neutral circular avatar with the title's initial. When [appIcon] is set, the source app's icon
 * sits at the bottom-right as a small rounded badge ringed in the surface color: the only color on
 * the avatar comes from the app itself. The badge overhangs the avatar's bounds slightly.
 */
@Composable
fun Avatar(
    title: String,
    appIcon: ImageBitmap?,
    size: Dp = 46.dp,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val scale = size / ReferenceSize
    val fontSize = with(LocalDensity.current) { (size * 0.38f).toSp() }
    Box(modifier.size(size)) {
        Box(
            Modifier.matchParentSize().clip(CircleShape).background(colors.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            val shift = if (appIcon != null) -(size * INITIAL_SHIFT_FRACTION) else 0.dp
            Text(
                initialsOf(title),
                Modifier.offset(x = shift, y = shift),
                color = colors.onSurfaceVariant,
                fontSize = fontSize,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
        if (appIcon != null) {
            val ring = BadgeRing * scale
            val badge = size * BADGE_FRACTION
            val corner = badge * BADGE_CORNER_FRACTION
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = BadgeOverhang * scale, y = BadgeOverhang * scale)
                    .testTag("avatar-badge")
                    .size(badge + ring * 2)
                    .clip(RoundedCornerShape(corner + ring))
                    .background(colors.surface)
                    .padding(ring),
            ) {
                Image(
                    appIcon,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize().clip(RoundedCornerShape(corner)),
                )
            }
        }
    }
}
