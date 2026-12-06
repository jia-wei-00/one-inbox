package one.inbox.feature.catchup

import android.content.res.Configuration.UI_MODE_NIGHT_YES
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import one.inbox.summary.CatchUp
import one.inbox.summary.CatchUpItem
import one.inbox.summary.MSG_ADD_BASE_URL
import one.inbox.summary.MSG_ADD_MODEL
import one.inbox.summary.StoredCatchUp
import one.inbox.ui.components.Avatar
import one.inbox.ui.components.OneInboxButton
import one.inbox.ui.components.OneInboxOutlinedButton
import one.inbox.ui.components.SectionLabel
import one.inbox.ui.theme.ExpressiveMotion
import one.inbox.ui.theme.OneInboxTheme
import one.inbox.ui.theme.accent

/** How long ago [then] was, coarsely: "just now", "5 min ago", "2 h ago", "yesterday", "3 days ago". */
fun relativeTime(then: Long, now: Long): String {
    val minutes = (now - then).coerceAtLeast(0) / 60_000
    val hours = minutes / 60
    val days = hours / 24
    return when {
        minutes < 1 -> "just now"
        hours < 1 -> "$minutes min ago"
        days < 1 -> "$hours h ago"
        days == 1L -> "yesterday"
        else -> "$days days ago"
    }
}

/** The hero subtitle: "N unread · M apps · {relative time}", or an invitation before the first summary. */
fun catchUpSubtitle(latest: StoredCatchUp?, now: Long): String {
    if (latest == null) return "Summarize your unread messages"
    val apps = if (latest.appCount == 1) "app" else "apps"
    return "${latest.unreadCount} unread · ${latest.appCount} $apps · ${relativeTime(latest.generatedAt, now)} · " +
        latest.providerName
}

/** "**{title}** {summary}": the title in bold, else the app name, else the summary alone. */
fun itemText(label: ItemLabel?, summary: String): AnnotatedString = buildAnnotatedString {
    val name = label?.title ?: label?.appName
    if (name != null) {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(name) }
        append(" ")
    }
    append(summary)
}

enum class CatchUpMessageKind { NoKey, NothingUnread, Refused, Failed }

/** Which kind of card a [CatchUpUiState.message] gets; anything unrecognised is a failure text. */
fun messageKind(message: String): CatchUpMessageKind = when {
    // Each of these is fixed in Settings, so they all get "Open Settings".
    message == MSG_NO_API_KEY || message == MSG_NO_SUBSCRIPTION || message == MSG_ADD_BASE_URL ||
        message == MSG_ADD_MODEL -> CatchUpMessageKind.NoKey
    message == MSG_NO_UNREAD -> CatchUpMessageKind.NothingUnread
    isRefusedMessage(message) -> CatchUpMessageKind.Refused
    else -> CatchUpMessageKind.Failed
}

/**
 * The catch-up: a top bar, the summary's counts, age and provider, an inline line for the last
 * outcome's message, the three buckets as plain labelled sections (low priority collapsed) and
 * the pinned actions.
 */
@Composable
fun CatchUpContent(
    state: CatchUpUiState,
    icon: (packageName: String) -> ImageBitmap?,
    onBack: () -> Unit,
    onSummarize: () -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onOpenSettings: () -> Unit,
    motionEnabled: Boolean = true,
    now: Long = System.currentTimeMillis(),
) {
    // Icons are cached app-wide by package (AppInfoProvider); summarized rows name a conversation.
    val iconOf: (String) -> ImageBitmap? = remember(icon) { { key -> packageOf(key)?.let(icon) } }
    var lowExpanded by rememberSaveable { mutableStateOf(false) }
    val latest = state.latest
    val colors = MaterialTheme.colorScheme

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = { TopBar(onBack) },
        bottomBar = { ActionBar(latest != null, state.running, onSummarize, onMarkAllRead) },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize().testTag("catchup-list"),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            item(key = "meta") { Meta(latest, state.newSince, now) }
            state.message?.let { msg ->
                item(key = "message") {
                    MessageRow(msg, onOpenSettings, Modifier.animateItem(
                        fadeInSpec = ExpressiveMotion.defaultEffectsSpec(motionEnabled),
                        placementSpec = ExpressiveMotion.defaultSpatialSpec(motionEnabled),
                        fadeOutSpec = ExpressiveMotion.fastEffectsSpec(motionEnabled),
                    ))
                }
            }
            if (latest == null) item(key = "intro") { Intro(state.providerName) }
            val c = latest?.catchUp ?: return@LazyColumn
            if (c.needsReply.isNotEmpty()) {
                item(key = "needs") {
                    Bucket("Needs reply", c.needsReply, state.labels, iconOf, onOpenConversation, marked = true)
                }
            }
            if (c.worthKnowing.isNotEmpty()) {
                item(key = "worth") {
                    Bucket("Worth knowing", c.worthKnowing, state.labels, iconOf, onOpenConversation, marked = false)
                }
            }
            if (c.lowPriority.isNotEmpty()) {
                item(key = "low") {
                    LowPriority(
                        c.lowPriority, lowExpanded, { lowExpanded = !lowExpanded },
                        state.labels, iconOf, onOpenConversation, motionEnabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun TopBar(onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.background).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Spacer(Modifier.width(4.dp))
            Text(
                "Catch-up",
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                color = colors.onBackground,
            )
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

/** What the summary covers and who wrote it, plus how much arrived since. */
@Composable
private fun Meta(latest: StoredCatchUp?, newSince: Int, now: Long) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
        Text(
            catchUpSubtitle(latest, now),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        if (latest != null && latest.droppedCount > 0) {
            Text(
                "Oldest ${latest.droppedCount} messages left out",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        if (newSince > 0) {
            Spacer(Modifier.height(6.dp))
            Text(
                "$newSince new since this summary",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
            )
        }
    }
}

/** Before the first summary: what catch-up does, and that nothing is sent until Summarize. */
@Composable
private fun Intro(providerName: String) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Outlined.Info,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp).size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(INTRO_TITLE, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(introBody(providerName), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

const val INTRO_TITLE = "How catch-up works"

fun introBody(providerName: String): String =
    "$providerName reads your unread chats and sorts them into Needs reply, Worth knowing and " +
        "Low priority. Nothing is sent until you tap Summarize."

@Composable
private fun MessageRow(message: String, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val kind = messageKind(message)
    val error = kind == CatchUpMessageKind.Refused || kind == CatchUpMessageKind.Failed
    val glyph: ImageVector = when (kind) {
        CatchUpMessageKind.NoKey -> Icons.Outlined.Key
        CatchUpMessageKind.NothingUnread -> Icons.Outlined.CheckCircle
        CatchUpMessageKind.Refused -> Icons.Rounded.Block
        CatchUpMessageKind.Failed -> Icons.Rounded.ErrorOutline
    }
    val tint = if (error) colors.error else colors.onSurfaceVariant
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(glyph, contentDescription = null, tint = tint, modifier = Modifier.padding(top = 1.dp).size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                message,
                Modifier.weight(1f).padding(end = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = if (error) colors.error else colors.onSurface,
            )
        }
        if (kind == CatchUpMessageKind.NoKey) {
            TextButton(onClick = onOpenSettings, modifier = Modifier.align(Alignment.End)) {
                Text("Open Settings", fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** One bucket: a small label with its count, then flat rows. [marked] draws the accent rule. */
@Composable
private fun Bucket(
    title: String,
    items: List<CatchUpItem>,
    labels: Map<String, ItemLabel>,
    iconOf: (String) -> ImageBitmap?,
    onOpen: (String) -> Unit,
    marked: Boolean,
) {
    Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        SectionLabel(title, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp), trailing = items.size.toString())
        ItemRows(items, labels, iconOf, onOpen, marked)
    }
}

@Composable
private fun ItemRows(
    items: List<CatchUpItem>,
    labels: Map<String, ItemLabel>,
    iconOf: (String) -> ImageBitmap?,
    onOpen: (String) -> Unit,
    marked: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    items.forEachIndexed { i, item ->
        ItemRow(item, labels[item.conversationKey], iconOf, onOpen, marked)
        if (i < items.lastIndex) {
            HorizontalDivider(Modifier.padding(start = ItemTextInset), color = colors.outlineVariant)
        }
    }
}

/**
 * Collapsed by default: the whole label row toggles it, and the chevron turns on a spring.
 */
@Composable
private fun LowPriority(
    items: List<CatchUpItem>,
    expanded: Boolean,
    onToggle: () -> Unit,
    labels: Map<String, ItemLabel>,
    iconOf: (String) -> ImageBitmap?,
    onOpen: (String) -> Unit,
    motionEnabled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val rotation by animateFloatAsState(
        if (expanded) 180f else 0f,
        ExpressiveMotion.defaultSpatialSpec(motionEnabled),
        label = "chevron",
    )
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .heightIn(min = 48.dp)
                .padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionLabel("Low priority", Modifier.weight(1f), trailing = items.size.toString())
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = colors.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { rotationZ = rotation },
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(ExpressiveMotion.defaultSpatialSpec(motionEnabled), Alignment.Top) +
                fadeIn(ExpressiveMotion.defaultEffectsSpec(motionEnabled)),
            exit = shrinkVertically(ExpressiveMotion.defaultSpatialSpec(motionEnabled), Alignment.Top) +
                fadeOut(ExpressiveMotion.fastEffectsSpec(motionEnabled)),
        ) {
            Column { ItemRows(items, labels, iconOf, onOpen, marked = false) }
        }
    }
}

/** Where row dividers start: past the 16dp padding, the 32dp avatar and its 12dp gap. */
private val ItemTextInset = 60.dp

@Composable
private fun ItemRow(
    item: CatchUpItem,
    label: ItemLabel?,
    iconOf: (String) -> ImageBitmap?,
    onOpen: (String) -> Unit,
    marked: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            // A chat deleted since the summary has nothing to open.
            .clickable(enabled = label?.title != null || label == null) { onOpen(item.conversationKey) }
            .drawBehind {
                if (marked) drawRect(colors.accent, size = Size(2.dp.toPx(), size.height))
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Avatar(
            title = label?.title ?: label?.appName.orEmpty(),
            appIcon = iconOf(item.conversationKey),
            size = 32.dp,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            itemText(label, item.summary),
            // Centers a single line on the 32dp avatar.
            Modifier.weight(1f).padding(top = 6.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface,
        )
    }
}

/**
 * The pinned actions: outlined "Mark all read" (once there is a summary) beside the filled
 * summarize button. When a label wouldn't fit half the width (large font scales) they stack.
 */
@Composable
private fun ActionBar(hasLatest: Boolean, running: Boolean, onSummarize: () -> Unit, onMarkAllRead: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val summarizeLabel = if (hasLatest) "Summarize again" else "Summarize"
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium)
    Surface(color = colors.background) {
        Column {
            HorizontalDivider(color = colors.outlineVariant)
            BoxWithConstraints(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                val density = LocalDensity.current
                val widest = remember(summarizeLabel, labelStyle, density) {
                    listOf(
                        measurer.measure("Mark all read", labelStyle).size.width,
                        measurer.measure(summarizeLabel, labelStyle).size.width,
                        measurer.measure("Summarizing…", labelStyle).size.width + with(density) { SpinnerRoom.roundToPx() },
                    ).max()
                }
                val half = (maxWidth - ActionGap) / 2 - ButtonHorizontalPadding * 2
                val stacked = hasLatest && with(density) { widest.toDp() } > half
                val markAllRead = @Composable { modifier: Modifier ->
                    OneInboxOutlinedButton(
                        onClick = onMarkAllRead,
                        modifier = modifier.heightIn(min = 48.dp),
                        contentPadding = ButtonPadding,
                    ) {
                        ButtonLabel("Mark all read")
                    }
                }
                val summarize = @Composable { modifier: Modifier ->
                    OneInboxButton(
                        onClick = onSummarize,
                        enabled = !running,
                        modifier = modifier.heightIn(min = 48.dp),
                        contentPadding = ButtonPadding,
                        // While running the button reads as busy, not greyed out.
                        colors = ButtonDefaults.buttonColors(
                            disabledContainerColor = colors.surfaceContainerHighest,
                            disabledContentColor = colors.onSurface,
                        ),
                    ) {
                        if (running) {
                            CircularProgressIndicator(
                                Modifier.size(18.dp),
                                color = LocalContentColor.current,
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(SpinnerRoom - 18.dp))
                            ButtonLabel("Summarizing…")
                        } else {
                            ButtonLabel(summarizeLabel)
                        }
                    }
                }
                if (stacked) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        markAllRead(Modifier.fillMaxWidth())
                        summarize(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(ActionGap)) {
                        if (hasLatest) markAllRead(Modifier.weight(1f))
                        summarize(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private val ActionGap = 10.dp
private val ButtonHorizontalPadding = 12.dp
private val ButtonPadding = PaddingValues(horizontal = ButtonHorizontalPadding, vertical = 10.dp)

/** The spinner (18dp) plus its gap before "Summarizing…". */
private val SpinnerRoom = 28.dp

@Composable
private fun ButtonLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Preview(uiMode = UI_MODE_NIGHT_YES, widthDp = 360, heightDp = 780)
@Composable
private fun CatchUpContentPreview() {
    val now = System.currentTimeMillis()
    val mom = "0|com.whatsapp|Mom"
    val alex = "0|com.facebook.orca|Alex Tan"
    val team = "0|org.telegram.messenger|Team launch"
    val low = (1..6).map { CatchUpItem("0|com.whatsapp|g$it", "Chatter about plans $it.") }
    val state = CatchUpUiState(
        latest = StoredCatchUp(
            CatchUp(
                needsReply = listOf(
                    CatchUpItem(mom, "is asking if you're coming to Sunday dinner, and to bring the cake."),
                    CatchUpItem(alex, "wants to set a call time this week."),
                ),
                worthKnowing = listOf(CatchUpItem(team, "Launch moved to Friday.")),
                lowPriority = low,
            ),
            generatedAt = now - 5 * 60_000,
            includedIds = emptyList(),
            unreadCount = 62,
            appCount = 6,
            droppedCount = 0,
        ),
        newSince = 3,
        labels = mapOf(
            mom to ItemLabel("Mom", "WhatsApp"),
            alex to ItemLabel("Alex Tan", "Messenger"),
            team to ItemLabel("Team launch", "Telegram"),
        ) + low.associate { it.conversationKey to ItemLabel(null, "WhatsApp") },
    )
    OneInboxTheme(darkTheme = true) {
        CatchUpContent(
            state = state,
            icon = { null },
            onBack = {},
            onSummarize = {},
            onMarkAllRead = {},
            onOpenConversation = {},
            onOpenSettings = {},
            now = now,
        )
    }
}
