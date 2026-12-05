package one.inbox.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Wires [SettingsViewModel] into [SettingsContent]. */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onRunSetupAgain: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val icon = remember(viewModel) { viewModel::icon }
    SettingsContent(
        state = state,
        icon = icon,
        onBack = onBack,
        // The provider on screen when the button is tapped, not whichever is active when the save lands.
        onSaveKey = { raw, onSaved -> viewModel.saveKey(state.provider.id, raw, onSaved) },
        onClearKey = { viewModel.clearKey(state.provider.id) },
        onSetAllowed = viewModel::setAllowed,
        onRunSetup = onRunSetupAgain,
        onSetAutoDeleteDays = viewModel::setAutoDeleteDays,
        onClearReadChats = viewModel::clearReadChats,
        onConfirmAutoDelete = viewModel::confirmAutoDelete,
        onCancelAutoDelete = viewModel::cancelAutoDelete,
        onSelectProvider = viewModel::selectProvider,
        onSaveModel = viewModel::saveModel,
        onSaveBaseUrl = viewModel::saveBaseUrl,
        onSetCustomFormat = viewModel::setCustomFormat,
        onLoadModels = viewModel::loadModels,
    )
}
