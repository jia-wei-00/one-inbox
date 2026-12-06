package one.inbox.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import one.inbox.billing.ONE_INBOX_AI_PRODUCT
import one.inbox.billing.SubscriptionPlan
import one.inbox.billing.SubscriptionStatus
import one.inbox.ui.components.OneInboxButton
import one.inbox.ui.components.OneInboxOutlinedButton
import one.inbox.ui.theme.doneGreen

private const val MANAGE_URL =
    "https://play.google.com/store/account/subscriptions?sku=$ONE_INBOX_AI_PRODUCT&package=one.inbox"

/** One Inbox AI in place of the key, model and URL fields: what it is, and the subscription. */
@Composable
internal fun SubscriptionPanel(state: SettingsUiState, onPurchase: (SubscriptionPlan) -> Unit, onRestore: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column {
        Text(
            "Summaries without an API key, for a small subscription.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(12.dp))
        when (state.subscription) {
            SubscriptionStatus.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Text("Checking your subscription", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            SubscriptionStatus.Unavailable -> {
                Note("Subscriptions need the Google Play version of One Inbox, and Google Play on this phone.")
                RestoreButton("Try again", onRestore)
            }
            SubscriptionStatus.Active -> {
                StatusLine(Icons.Rounded.CheckCircle, colors.doneGreen, "Subscribed")
                val uri = LocalUriHandler.current
                TextButton(onClick = { uri.openUri(MANAGE_URL) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Manage in Google Play", fontWeight = FontWeight.Medium)
                }
            }
            SubscriptionStatus.Pending -> {
                StatusLine(Icons.Rounded.Schedule, colors.onSurfaceVariant, "Payment pending")
                Note("Catch-up starts working once Google Play confirms the payment.")
                RestoreButton("Check again", onRestore)
            }
            SubscriptionStatus.NotSubscribed -> {
                PlanButtons(state.plans, onPurchase)
                RestoreButton("Restore purchase", onRestore)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Up to 300 catch-ups a month. When you catch up, unread messages pass through the One " +
                "Inbox AI server, which doesn't store them, to Qwen (Alibaba Cloud) to be summarized.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlanButtons(plans: List<SubscriptionPlan>, onPurchase: (SubscriptionPlan) -> Unit) {
    if (plans.isEmpty()) {
        Note("Plans aren't available right now.")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        plans.forEach { plan ->
            val label = if (plan.yearly) "${plan.price} a year" else "${plan.price} a month"
            val modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            // Monthly is the cheap way in, so it's the filled one.
            if (plan.yearly) {
                OneInboxOutlinedButton(onClick = { onPurchase(plan) }, modifier = modifier) {
                    Text(label, fontWeight = FontWeight.Medium)
                }
            } else {
                OneInboxButton(onClick = { onPurchase(plan) }, modifier = modifier) {
                    Text(label, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun StatusLine(icon: ImageVector, tint: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        Modifier.padding(bottom = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun RestoreButton(label: String, onRestore: () -> Unit) {
    TextButton(onClick = onRestore, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(label, fontWeight = FontWeight.Medium)
    }
}
