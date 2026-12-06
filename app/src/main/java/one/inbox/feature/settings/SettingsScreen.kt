package one.inbox.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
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
    val activity = LocalActivity.current
    val context = LocalContext.current
    fun notificationsAllowed() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    var notificationsBlocked by remember { mutableStateOf(!notificationsAllowed()) }
    // Daily catch-up turns on whatever the answer; without notifications it waits in Catch-up.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsBlocked = !granted
        viewModel.setDailyCatchUp(true)
    }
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
        onPurchase = { plan -> activity?.let { viewModel.purchase(it, plan) } },
        onRestorePurchases = viewModel::restorePurchases,
        onSetDailyCatchUp = { enabled ->
            if (enabled && !notificationsAllowed()) {
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.setDailyCatchUp(enabled)
            }
        },
        onSetDailyTime = viewModel::setDailyTime,
        notificationsBlocked = notificationsBlocked,
    )
}
