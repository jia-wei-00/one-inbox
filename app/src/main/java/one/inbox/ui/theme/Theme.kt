package one.inbox.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Small radii throughout: 4dp chips and fields, 8dp buttons, 12dp for bubbles and dialogs. */
private val OneInboxShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

/** Default type scale; screen titles use `titleLarge` at Medium weight instead of a hero headline. */
private val OneInboxTypography = Typography().let { base ->
    base.copy(titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Medium))
}

/**
 * "Quiet utility" on every Android version: no dynamic color, so both phones look the same.
 *
 * material3 1.4.0 keeps `MaterialExpressiveTheme` and `MotionScheme` internal, so this uses
 * `MaterialTheme`; springs come from [ExpressiveMotion] instead of `MaterialTheme.motionScheme`.
 */
@Composable
fun OneInboxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) QuietDark else QuietLight,
        shapes = OneInboxShapes,
        typography = OneInboxTypography,
        content = content,
    )
}
