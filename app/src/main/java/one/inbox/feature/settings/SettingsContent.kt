package one.inbox.feature.settings

import android.content.res.Configuration.UI_MODE_NIGHT_YES
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import one.inbox.billing.SubscriptionPlan
import one.inbox.data.AUTO_DELETE_CHOICES
import one.inbox.summary.provider.ProviderFormat
import one.inbox.summary.provider.Providers
import one.inbox.ui.components.AppTile
import one.inbox.ui.components.OneInboxButton
import one.inbox.ui.components.OneInboxOutlinedButton
import one.inbox.ui.components.SectionLabel
import one.inbox.ui.theme.OneInboxTheme
import one.inbox.ui.theme.PillShape
import one.inbox.ui.theme.doneGreen

private val Gutter = 16.dp

/**
 * Settings as one grouped list: Summaries (provider, then key, model and URL, the saved key never
 * shown; or the One Inbox AI subscription), the daily catch-up, the apps to capture, inbox cleanup,
 * and re-running setup.
 */
@Composable
fun SettingsContent(
    state: SettingsUiState,
    icon: (String) -> ImageBitmap?,
    onBack: () -> Unit,
    onSaveKey: (String, () -> Unit) -> Unit,
    onClearKey: () -> Unit,
    onSetAllowed: (String, Boolean) -> Unit,
    onRunSetup: () -> Unit,
    onSetAutoDeleteDays: (Int) -> Unit = {},
    onClearReadChats: () -> Unit = {},
    onConfirmAutoDelete: () -> Unit = {},
    onCancelAutoDelete: () -> Unit = {},
    onSelectProvider: (String) -> Unit = {},
    onSaveModel: (providerId: String, model: String) -> Unit = { _, _ -> },
    onSaveBaseUrl: (providerId: String, url: String) -> Unit = { _, _ -> },
    onSetCustomFormat: (ProviderFormat) -> Unit = {},
    onLoadModels: () -> Unit = {},
    onPurchase: (SubscriptionPlan) -> Unit = {},
    onRestorePurchases: () -> Unit = {},
    onSetDailyCatchUp: (Boolean) -> Unit = {},
    onSetDailyTime: (Int) -> Unit = {},
    notificationsBlocked: Boolean = false,
) {
    // App icons are cached app-wide, per package and at display size, by AppInfoProvider.
    val iconOf = icon
    val colors = MaterialTheme.colorScheme

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = { SettingsTopBar(onBack) },
    ) { padding ->
        LazyColumn(
            // imePadding: the fields stay above the keyboard (the activity is edge-to-edge).
            Modifier.padding(padding).fillMaxSize().imePadding(),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            item(key = "summaries") {
                Section("Summaries") {
                    SummariesSection(
                        state, onSaveKey, onClearKey, onSelectProvider, onSaveModel, onSaveBaseUrl,
                        onSetCustomFormat, onLoadModels, onPurchase, onRestorePurchases,
                    )
                }
            }
            item(key = "daily") {
                Section("Daily catch-up") {
                    DailyCatchUpSection(state, notificationsBlocked, onSetDailyCatchUp, onSetDailyTime)
                }
            }
            item(key = "apps") {
                Section("Apps") {
                    state.apps.forEachIndexed { i, app ->
                        AppRow(app, iconOf(app.packageName), onSetAllowed)
                        if (i < state.apps.lastIndex) Hairline(Modifier.padding(start = Gutter + 40.dp + 12.dp))
                    }
                }
            }
            item(key = "cleanup") {
                Section("Cleanup") {
                    CleanupSection(state, onSetAutoDeleteDays, onClearReadChats, onConfirmAutoDelete, onCancelAutoDelete)
                }
            }
            item(key = "setup") {
                Section("Setup", Modifier.navigationBarsPadding()) { SetupRow(onRunSetup) }
            }
        }
    }
}

@Composable
private fun SettingsTopBar(onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.background).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = Gutter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Spacer(Modifier.width(4.dp))
            Text(
                "Settings",
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                color = colors.onBackground,
            )
        }
        Hairline()
    }
}

/** A labelled group of rows; the label is a heading for TalkBack. */
@Composable
private fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().padding(top = 20.dp)) {
        SectionLabel(title, Modifier.padding(start = Gutter, end = Gutter, bottom = 4.dp))
        content()
    }
}

@Composable
private fun Hairline(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SummariesSection(
    state: SettingsUiState,
    onSaveKey: (String, () -> Unit) -> Unit,
    onClearKey: () -> Unit,
    onSelectProvider: (String) -> Unit,
    onSaveModel: (String, String) -> Unit,
    onSaveBaseUrl: (String, String) -> Unit,
    onSetCustomFormat: (ProviderFormat) -> Unit,
    onLoadModels: () -> Unit,
    onPurchase: (SubscriptionPlan) -> Unit,
    onRestorePurchases: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val provider = state.provider
    var choosing by remember { mutableStateOf(false) }

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button) { choosing = true }
            .padding(horizontal = Gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Provider", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(
            provider.displayName,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant)
    }
    Hairline(Modifier.padding(start = Gutter))

    if (provider.id == Providers.ONE_INBOX_ID) {
        Column(Modifier.padding(start = Gutter, end = Gutter, top = 12.dp)) {
            SubscriptionPanel(state, onPurchase, onRestorePurchases)
        }
    } else Column(Modifier.padding(start = Gutter, end = Gutter, top = 12.dp)) {
        if (provider.id == Providers.CUSTOM_ID) {
            FormatChoice(provider.format, onSetCustomFormat)
            Spacer(Modifier.height(12.dp))
        }
        // Keyed by provider: switching never carries a half-typed key to another provider.
        androidx.compose.runtime.key(provider.id) { ApiKeyField(state, onSaveKey, onClearKey) }
        Spacer(Modifier.height(12.dp))
        ModelField(state, onSaveModel, onLoadModels)
        Spacer(Modifier.height(12.dp))
        SettingField(
            label = "Base URL",
            value = provider.baseUrl,
            providerId = provider.id,
            onSave = onSaveBaseUrl,
            keyboardType = KeyboardType.Uri,
            error = state.urlError,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Only sent to ${provider.displayName} when you tap Summarize",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }

    if (choosing) {
        ProviderDialog(
            selected = provider.id,
            state = state,
            onSelect = {
                choosing = false
                onSelectProvider(it)
            },
            onDismiss = { choosing = false },
        )
    }
}

@Composable
private fun ProviderDialog(selected: String, state: SettingsUiState, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Provider") },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                state.providers.forEach { preset ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected = preset.id == selected, role = Role.RadioButton) { onSelect(preset.id) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = preset.id == selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(preset.name, style = MaterialTheme.typography.bodyLarge)
                            if (preset.id == Providers.ONE_INBOX_ID) {
                                Text(
                                    "No API key needed",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun FormatChoice(format: ProviderFormat, onSetCustomFormat: (ProviderFormat) -> Unit) {
    val options = listOf(ProviderFormat.Anthropic to "Anthropic", ProviderFormat.OpenAi to "OpenAI-compatible")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = format == value,
                onClick = { onSetCustomFormat(value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size, PillShape),
            ) { Text(label, maxLines = 1) }
        }
    }
}

@Composable
private fun ApiKeyField(
    state: SettingsUiState,
    onSaveKey: (String, () -> Unit) -> Unit,
    onClearKey: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // Not rememberSaveable: the typed key must never land in the saved-instance bundle.
    var draft by remember { mutableStateOf("") }
    OutlinedTextField(
        value = draft,
        onValueChange = { draft = it },
        label = { Text(if (state.hasKey) "Replace key" else "API key") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OneInboxButton(
            enabled = draft.isNotBlank(),
            // The draft is cleared only once the key is actually stored.
            onClick = { onSaveKey(draft) { draft = "" } },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Save", fontWeight = FontWeight.Medium) }
        // Destructive and secondary: error-colored text, never the most prominent action.
        TextButton(
            enabled = state.hasKey,
            onClick = onClearKey,
            modifier = Modifier.heightIn(min = 48.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
        ) { Text("Clear", fontWeight = FontWeight.Medium) }
        Spacer(Modifier.weight(1f))
        val status = state.keyMessage ?: if (state.hasKey) MSG_KEY_SAVED else null
        if (status != null) {
            val ok = status == MSG_KEY_SAVED
            Icon(
                if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = if (ok) colors.doneGreen else colors.error,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                status,
                style = MaterialTheme.typography.bodyMedium,
                color = if (ok) colors.onSurface else colors.error,
            )
        }
    }
}

/** The model field, with "Load models" and a menu of what the endpoint offers. */
@Composable
private fun ModelField(state: SettingsUiState, onSaveModel: (String, String) -> Unit, onLoadModels: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    // A fresh list opens the menu once (the owner just asked for it); saveable, so scrolling the
    // section back into view doesn't pop it open again.
    var shownList by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(state.models) {
        if (state.models.isNotEmpty() && state.models.hashCode() != shownList) {
            shownList = state.models.hashCode()
            menuOpen = true
        }
    }
    Box {
        SettingField(
            label = "Model",
            value = state.provider.model,
            providerId = state.provider.id,
            onSave = onSaveModel,
            trailing = if (state.models.isEmpty()) null else {
                {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Choose model")
                    }
                }
            },
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            state.models.forEach { id ->
                DropdownMenuItem(
                    text = { Text(id, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        menuOpen = false
                        onSaveModel(state.provider.id, id)
                    },
                )
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onLoadModels, enabled = !state.modelsLoading) {
            Text("Load models", fontWeight = FontWeight.Medium)
        }
        if (state.modelsLoading) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.onSurfaceVariant)
        }
        state.modelsMessage?.let {
            Text(
                it,
                Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** One field's edit in progress, tied to the provider it was typed for. */
private class FieldDraft(val providerId: String, saved: String) {
    var text by mutableStateOf(saved)
    var lastSaved = saved

    fun saveIfChanged(onSave: (String, String) -> Unit) {
        if (text != lastSaved) {
            lastSaved = text
            onSave(providerId, text)
        }
    }
}

/**
 * A single-line setting for [providerId], saved on Done, when the field loses focus, and when it
 * leaves the screen (Back, or a provider switch) with an edit pending. The draft resets when the
 * saved [value] or the provider changes.
 */
@Composable
private fun SettingField(
    label: String,
    value: String,
    providerId: String,
    onSave: (String, String) -> Unit,
    keyboardType: KeyboardType = KeyboardType.Text,
    error: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val draft = remember(providerId, value) { FieldDraft(providerId, value) }
    val currentOnSave by rememberUpdatedState(onSave)
    // The old draft is saved to its own provider, never the one switched to.
    DisposableEffect(draft) { onDispose { draft.saveIfChanged(currentOnSave) } }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val save = { draft.saveIfChanged(onSave) }
    OutlinedTextField(
        value = draft.text,
        onValueChange = { draft.text = it },
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        trailingIcon = trailing,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onDone = {
            save()
            focusManager.clearFocus()
        }),
        modifier = Modifier.fillMaxWidth().onFocusChanged {
            if (focused && !it.isFocused) save()
            focused = it.isFocused
        },
    )
}

/** The whole row toggles capture; the tile and switch are visuals only. */
@Composable
private fun AppRow(app: AppToggle, icon: ImageBitmap?, onSetAllowed: (String, Boolean) -> Unit) {
    val toggle = { allowed: Boolean -> onSetAllowed(app.packageName, allowed) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = app.allowed, role = Role.Switch, onValueChange = toggle)
            .padding(horizontal = Gutter, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppTile(
            label = app.label,
            icon = icon,
            selected = false,
            unread = 0,
            // Not a target of its own (the row is), so no 48dp touch box.
            onClick = null,
            // The row speaks for the app; the tile's own "N unread" description doesn't apply here.
            modifier = Modifier.clearAndSetSemantics {},
            size = 40.dp,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            app.label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        Switch(checked = app.allowed, onCheckedChange = null)
    }
}

fun autoDeleteLabel(days: Int): String = if (days <= 0) "Off" else "$days days"

/** Auto-delete period for read chats, plus a one-off "Clear read chats" behind a confirm dialog. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CleanupSection(
    state: SettingsUiState,
    onSetAutoDeleteDays: (Int) -> Unit,
    onClearReadChats: () -> Unit,
    onConfirmAutoDelete: () -> Unit,
    onCancelAutoDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var confirming by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = Gutter, vertical = 8.dp)) {
        Text("Auto-delete read chats after", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(8.dp))
        FlowRow(
            Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AUTO_DELETE_CHOICES.forEach { days ->
                FilterChip(
                    selected = state.autoDeleteDays == days,
                    onClick = { onSetAutoDeleteDays(days) },
                    label = { Text(autoDeleteLabel(days)) },
                    modifier = Modifier.semantics { role = Role.RadioButton },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Chats with unread messages are never auto-deleted",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        OneInboxOutlinedButton(
            onClick = { confirming = true },
            enabled = state.readChats > 0,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Clear read chats (${state.readChats})", fontWeight = FontWeight.Medium)
        }
        state.cleanupMessage?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
    if (confirming) {
        DeleteChatsDialog(
            title = chatCountQuestion(state.readChats),
            text = "Chats with unread messages are kept. This can't be undone.",
            onConfirm = {
                confirming = false
                onClearReadChats()
            },
            onDismiss = { confirming = false },
        )
    }
    state.confirmAutoDelete?.let { pending ->
        DeleteChatsDialog(
            title = chatCountQuestion(pending.chats),
            text = "Auto-delete after ${pending.days} days removes ${chatCount(pending.chats)} older than that " +
                "right away. Chats with unread messages are kept. This can't be undone.",
            onConfirm = onConfirmAutoDelete,
            onDismiss = onCancelAutoDelete,
        )
    }
}

private fun chatCount(n: Int) = if (n == 1) "1 read chat" else "$n read chats"

private fun chatCountQuestion(n: Int) = "Delete ${chatCount(n)}?"

@Composable
private fun DeleteChatsDialog(title: String, text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.DeleteSweep, contentDescription = null) },
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Delete", fontWeight = FontWeight.Medium) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SetupRow(onRunSetup: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onRunSetup)
            .padding(horizontal = Gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Run setup again", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(uiMode = UI_MODE_NIGHT_YES, widthDp = 360, heightDp = 780)
@Composable
private fun SettingsContentPreview() {
    OneInboxTheme(darkTheme = true) {
        SettingsContent(
            state = SettingsUiState(
                hasKey = true,
                apps = listOf(
                    AppToggle("jp.naver.line.android", "LINE", true),
                    AppToggle("com.facebook.orca", "Messenger", true),
                    AppToggle("org.thoughtcrime.securesms", "Signal", false),
                    AppToggle("org.telegram.messenger", "Telegram", true),
                    AppToggle("com.whatsapp", "WhatsApp", true),
                ),
            ),
            icon = { null },
            onBack = {},
            onSaveKey = { _, _ -> },
            onClearKey = {},
            onSetAllowed = { _, _ -> },
            onRunSetup = {},
        )
    }
}
