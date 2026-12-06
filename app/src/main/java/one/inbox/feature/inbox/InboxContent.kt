package one.inbox.feature.inbox

import android.content.res.Configuration.UI_MODE_NIGHT_YES
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuOpen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import one.inbox.capture.CaptureHealth
import one.inbox.data.DeletedConversation
import one.inbox.data.db.ConversationRow
import one.inbox.ui.components.Avatar
import one.inbox.ui.components.CountPill
import one.inbox.ui.theme.ExpressiveMotion
import one.inbox.ui.theme.OneInboxTheme
import one.inbox.ui.theme.PillShape
import one.inbox.ui.theme.accent

/** The unread total beside the title ("7 unread"), or nothing when everything is read. */
fun inboxCountLabel(totalUnread: Int): String = if (totalUnread > 0) "$totalUnread unread" else ""

/** Where row dividers start: past the 16dp padding, the 46dp avatar and its 14dp gap. */
private val DividerInset = 76.dp

/** The catch-up button text: the unread total when there is any. */
fun catchUpLabel(totalUnread: Int): String =
    if (totalUnread > 0) "Catch up · $totalUnread" else "Catch up"

/** The filter chip shown while the rail is hidden: the selected app's label, or "All apps". */
fun filterChipLabel(selected: String?, label: (String) -> String): String =
    selected?.let(label) ?: "All apps"

/**
 * The inbox: a one-line top bar (rail toggle, title, unread count, settings), the collapsible app
 * rail, the flat conversation list, the capture-health strip and the catch-up button.
 */
@Composable
fun InboxContent(
    state: InboxUiState,
    icon: (String) -> ImageBitmap?,
    label: (String) -> String,
    onSelect: (String?) -> Unit,
    onToggleSidebar: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onCatchUp: () -> Unit,
    onSettings: () -> Unit,
    onFixHealth: () -> Unit,
    motionEnabled: Boolean = true,
    onDelete: (String) -> Unit = {},
    onUndoDelete: (DeletedConversation) -> Unit = {},
    onUndoDismissed: (DeletedConversation) -> Unit = {},
) {
    // App icons are cached app-wide, per package and at display size, by AppInfoProvider.
    val iconOf = icon

    val listState = rememberLazyListState()
    var collapsedByScroll by remember { mutableStateOf(false) }
    val fabScroll = remember {
        object : NestedScrollConnection {
            // Decide from what the list actually consumed: a drag on a list that can't scroll
            // (e.g. two conversations) consumes nothing and leaves the FAB alone.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y < -1f) collapsedByScroll = true else if (consumed.y > 1f) collapsedByScroll = false
                return Offset.Zero
            }
        }
    }
    val atTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
    }
    // Always expanded at the top of the list, and whenever the list doesn't scroll at all.
    val fabExpanded = !collapsedByScroll || atTop || !listState.canScrollForward && !listState.canScrollBackward
    LaunchedEffect(atTop) { if (atTop) collapsedByScroll = false }

    // One Undo at a time: a newer delete replaces (and dismisses) the previous snackbar.
    val snackbars = remember { SnackbarHostState() }
    val deleted = state.deleted
    LaunchedEffect(deleted) {
        if (deleted == null) return@LaunchedEffect
        var answered = false
        try {
            val result = snackbars.showSnackbar(
                message = "Deleted ${deleted.conversation.title}",
                actionLabel = "Undo",
                duration = SnackbarDuration.Short,
            )
            answered = true
            if (result == SnackbarResult.ActionPerformed) onUndoDelete(deleted) else onUndoDismissed(deleted)
        } finally {
            // Leaving the inbox ends the offer, so it doesn't pop up again later.
            if (!answered) onUndoDismissed(deleted)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            InboxTopBar(
                state = state,
                chipLabel = filterChipLabel(state.selected, label),
                chipIcon = state.selected?.let(iconOf),
                onToggleSidebar = onToggleSidebar,
                onSettings = onSettings,
                motionEnabled = motionEnabled,
            )
        },
        snackbarHost = { SnackbarHost(snackbars, Modifier.navigationBarsPadding()) },
        floatingActionButton = {
            CatchUpFab(if (state.loaded) state.totalUnread else 0, fabExpanded, onCatchUp, Modifier.navigationBarsPadding())
        },
    ) { padding ->
        Row(Modifier.padding(padding).fillMaxSize()) {
            // Recreated once when the first real state arrives, so the rail and sheet corner start at
            // the stored value instead of animating away from the default; later toggles animate.
            key(state.loaded) {
                RailAndSheet(state, listState, iconOf, fabScroll, onSelect, onOpenConversation, onFixHealth, onDelete, motionEnabled)
            }
        }
    }
}

@Composable
private fun RowScope.RailAndSheet(
    state: InboxUiState,
    listState: LazyListState,
    iconOf: (String) -> ImageBitmap?,
    fabScroll: NestedScrollConnection,
    onSelect: (String?) -> Unit,
    onOpenConversation: (String) -> Unit,
    onFixHealth: () -> Unit,
    onDelete: (String) -> Unit,
    motionEnabled: Boolean,
) {
    val railOpen = state.loaded && state.sidebarOpen
    AnimatedVisibility(
        visible = railOpen,
        enter = expandHorizontally(ExpressiveMotion.defaultSpatialSpec(motionEnabled), Alignment.Start) +
            slideInHorizontally(ExpressiveMotion.defaultSpatialSpec(motionEnabled)) { -it } +
            fadeIn(ExpressiveMotion.defaultEffectsSpec(motionEnabled)),
        exit = shrinkHorizontally(ExpressiveMotion.defaultSpatialSpec(motionEnabled), Alignment.Start) +
            slideOutHorizontally(ExpressiveMotion.defaultSpatialSpec(motionEnabled)) { -it } +
            fadeOut(ExpressiveMotion.fastEffectsSpec(motionEnabled)),
    ) {
        Row {
            AppRail(state.rail, state.selected, state.totalUnread, iconOf, onSelect)
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
    Surface(
        Modifier.weight(1f).fillMaxHeight().nestedScroll(fabScroll),
        color = MaterialTheme.colorScheme.surface,
    ) {
        InboxList(state, listState, iconOf, onOpenConversation, onFixHealth, onDelete)
    }
}

@Composable
private fun InboxTopBar(
    state: InboxUiState,
    chipLabel: String,
    chipIcon: ImageBitmap?,
    onToggleSidebar: () -> Unit,
    onSettings: () -> Unit,
    motionEnabled: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onToggleSidebar) {
                Icon(
                    if (state.sidebarOpen) Icons.AutoMirrored.Rounded.MenuOpen else Icons.Rounded.Menu,
                    contentDescription = if (state.sidebarOpen) "Hide apps" else "Show apps",
                )
            }
            Spacer(Modifier.width(4.dp))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                // Title and count share a baseline; the pair centers against the chip and icons.
                Row {
                    Text(
                        "Inbox",
                        Modifier.semantics { heading() }.alignByBaseline(),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onBackground,
                        maxLines = 1,
                    )
                    // Before the first real state it stays empty, so nothing jumps.
                    val count = if (state.loaded) inboxCountLabel(state.totalUnread) else ""
                    if (count.isNotEmpty()) {
                        Text(
                            count,
                            Modifier.padding(start = 10.dp).alignByBaseline(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                // As with the rail: no animation on the switch from the default state to the loaded one.
                key(state.loaded) {
                    AnimatedVisibility(
                        visible = state.loaded && !state.sidebarOpen,
                        modifier = Modifier.weight(1f, fill = false),
                        enter = fadeIn(ExpressiveMotion.defaultEffectsSpec(motionEnabled)) +
                            expandHorizontally(ExpressiveMotion.defaultSpatialSpec(motionEnabled), Alignment.Start),
                        exit = fadeOut(ExpressiveMotion.fastEffectsSpec(motionEnabled)) +
                            shrinkHorizontally(ExpressiveMotion.defaultSpatialSpec(motionEnabled), Alignment.Start),
                    ) {
                        FilterChip(chipLabel, chipIcon, onToggleSidebar, Modifier.padding(start = 12.dp))
                    }
                }
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = "Settings", tint = colors.onSurfaceVariant)
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
    }
}

/** The current filter, shown while the rail is hidden; tapping it brings the rail back. */
@Composable
private fun FilterChip(text: String, appIcon: ImageBitmap?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerHighest,
        contentColor = colors.onSurface,
    ) {
        Row(
            Modifier.padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (appIcon != null) {
                Image(
                    appIcon,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(18.dp).clip(RoundedCornerShape(6.dp)),
                )
            } else {
                Icon(Icons.Rounded.FilterList, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CatchUpFab(totalUnread: Int, expanded: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = catchUpLabel(totalUnread)
    // material3 clears the semantics of the FAB's (animated) text slot, so the button describes itself.
    val description = if (totalUnread > 0) "Catch up, $totalUnread unread" else "Catch up"
    ExtendedFloatingActionButton(
        text = { Text(label, fontWeight = FontWeight.Medium, maxLines = 1) },
        icon = { Icon(Icons.Rounded.Summarize, contentDescription = null, modifier = Modifier.size(20.dp)) },
        expanded = expanded,
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = description },
        shape = PillShape,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        elevation = FloatingActionButtonDefaults.elevation(2.dp, 2.dp, 2.dp, 2.dp),
    )
}

@Composable
private fun InboxList(
    state: InboxUiState,
    listState: LazyListState,
    iconOf: (String) -> ImageBitmap?,
    onOpenConversation: (String) -> Unit,
    onFixHealth: () -> Unit,
    onDelete: (String) -> Unit,
) {
    // Nothing is known yet: an empty sheet rather than a fake "No messages yet".
    if (!state.loaded) return
    val showHealth = healthText(state.health) != null
    if (state.conversations.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            if (showHealth) HealthBanner(state.health, onFixHealth)
            EmptyInbox(Modifier.weight(1f).fillMaxWidth())
        }
        return
    }
    val navBar = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("inbox-list"),
        // Room under the last row so the FAB never covers it.
        contentPadding = PaddingValues(bottom = 96.dp + navBar),
    ) {
        if (showHealth) {
            item(key = "health") { HealthBanner(state.health, onFixHealth) }
        }
        itemsIndexed(state.conversations, key = { _, row -> row.key }) { index, row ->
            Column {
                SwipeToDelete(onDelete = { onDelete(row.key) }) {
                    ConversationListItem(row, iconOf(row.packageName), onDelete = { onDelete(row.key) }) {
                        onOpenConversation(row.key)
                    }
                }
                if (index < state.conversations.lastIndex) {
                    HorizontalDivider(Modifier.padding(start = DividerInset), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

/** Swiping a row either way deletes the chat; the red background shows behind the moving row. */
@Composable
private fun SwipeToDelete(onDelete: () -> Unit, content: @Composable () -> Unit) {
    // Deliberately not rememberSwipeToDismissBoxState (saveable): the list keeps a removed row's saved
    // state under its key, so a chat brought back by Undo or a new message would return already
    // dismissed and delete itself again.
    val swipe = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, positionalThreshold = { it * 0.5f }) }
    SwipeToDismissBox(
        state = swipe,
        backgroundContent = {
            val colors = MaterialTheme.colorScheme
            val fromStart = swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Row(
                Modifier.fillMaxSize().background(colors.errorContainer).padding(horizontal = 24.dp),
                horizontalArrangement = if (fromStart) Arrangement.Start else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Delete, contentDescription = null, tint = colors.onErrorContainer)
            }
        },
        onDismiss = { onDelete() },
    ) {
        content()
    }
}

@Composable
private fun ConversationListItem(
    row: ConversationRow,
    appIcon: ImageBitmap?,
    onDelete: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val unread = row.unreadCount > 0
    Row(
        Modifier
            .fillMaxWidth()
            // Opaque, so the swipe background only shows where the row has moved away.
            .background(colors.surface)
            // Swiping isn't reachable with TalkBack; the same delete is offered as an action.
            .semantics {
                customActions = listOf(CustomAccessibilityAction("Delete chat") { onDelete(); true })
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(title = row.title, appIcon = appIcon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(
                    row.title,
                    Modifier.weight(1f).alignByBaseline(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    formatListTime(row.lastMessageAt),
                    Modifier.alignByBaseline(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (unread) FontWeight.Medium else FontWeight.Normal,
                    color = if (unread) colors.accent else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.preview,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (unread) colors.onSurface else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (unread) {
                    Spacer(Modifier.width(8.dp))
                    CountPill(row.unreadCount)
                }
            }
        }
    }
}

@Preview(uiMode = UI_MODE_NIGHT_YES, widthDp = 360, heightDp = 780)
@Composable
private fun InboxContentPreview() {
    val now = System.currentTimeMillis()
    val rail = listOf(
        RailApp("com.whatsapp", "WhatsApp", 4),
        RailApp("com.facebook.orca", "Messenger", 2),
        RailApp("org.telegram.messenger", "Telegram", 1),
        RailApp("com.discord", "Discord", 0),
    )
    val rows = listOf(
        ConversationRow("wa:mom", "com.whatsapp", "Mom", false, now, "Sunday dinner? Bring the cake 🎂", 3),
        ConversationRow("wa:fam", "com.whatsapp", "Family group", true, now - 3_600_000, "Dad: Photos from the trip", 1),
        ConversationRow("ms:alex", "com.facebook.orca", "Alex Tan", false, now - 7_200_000, "Free for a call this week?", 2),
        ConversationRow("dc:chen", "com.discord", "陈明", false, now - 90_000_000, "明天见 😊", 0),
    )
    OneInboxTheme(darkTheme = true) {
        InboxContent(
            state = InboxUiState(
                rail = rail,
                conversations = rows,
                health = CaptureHealth.Ok,
                totalUnread = 7,
                appsWithUnread = 3,
                loaded = true,
            ),
            icon = { null },
            label = { pkg -> rail.first { it.packageName == pkg }.label },
            onSelect = {},
            onToggleSidebar = {},
            onOpenConversation = {},
            onCatchUp = {},
            onSettings = {},
            onFixHealth = {},
        )
    }
}
