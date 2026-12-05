package one.inbox.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import one.inbox.ui.theme.accent
import one.inbox.ui.theme.onAccent

/** Text shown in unread pills and badges: the count, or "99+" above 99. */
fun countLabel(count: Int): String = if (count > 99) "99+" else count.toString()

/**
 * An unread count pill: accent when [emphasized] (a conversation row), neutral otherwise (rail
 * badges, where the tile itself already says which app).
 */
@Composable
fun CountPill(count: Int, modifier: Modifier = Modifier, emphasized: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
            .background(if (emphasized) colors.accent else colors.surfaceContainerHighest, CircleShape)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            countLabel(count),
            color = if (emphasized) colors.onAccent else colors.onSurface,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
