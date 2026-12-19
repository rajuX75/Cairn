package com.cairn.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.components.CairnErrorState
import com.cairn.core.ui.components.OfflineModeSheet
import com.cairn.core.ui.components.OfflineNoticeBanner
import com.cairn.core.ui.components.OfflineStatusChip
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.error.AppError
import com.cairn.domain.model.ThemeMode

@Composable
fun SettingsRoute(
    onNavigateBack: () -> Unit,
    onOpenDeviceAnalysis: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenStorage: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SettingsScreen(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onNavigateBack = onNavigateBack,
        onOpenDeviceAnalysis = onOpenDeviceAnalysis,
        onOpenDownloads = onOpenDownloads,
        onOpenStorage = onOpenStorage,
        onOpenDiagnostics = onOpenDiagnostics,
        onOpenAbout = onOpenAbout,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
    onNavigateBack: () -> Unit,
    onOpenDeviceAnalysis: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenStorage: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val settings = uiState.settings
    var showOfflineSheet by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back_cd),
                        )
                    }
                },
                actions = {
                    OfflineStatusChip(
                        isOffline = uiState.isOffline,
                        onClick = { showOfflineSheet = true },
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .testTag("settings_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                uiState.maintenanceNotice?.let { notice ->
                    item(key = "settings_maintenance_notice") {
                        SettingsMaintenanceNoticeCard(
                            notice = notice,
                            onDismiss = { onEvent(SettingsEvent.DismissMaintenanceNotice) },
                        )
                    }
                }
                uiState.maintenanceError?.let { error ->
                    item(key = "settings_maintenance_error") {
                        CairnErrorState(
                            error = error,
                            onRetry = { onEvent(SettingsEvent.DismissMaintenanceNotice) },
                        )
                    }
                }
                item {
                    CairnCard {
                        Text(
                            text = stringResource(R.string.settings_section_appearance),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.settings_theme_label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ThemeMode.entries.forEach { mode ->
                                val labelRes = when (mode) {
                                    ThemeMode.DARK -> R.string.settings_theme_dark
                                    ThemeMode.LIGHT -> R.string.settings_theme_light
                                    ThemeMode.SYSTEM -> R.string.settings_theme_system
                                }
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { onEvent(SettingsEvent.SelectTheme(mode)) },
                                    label = { Text(text = stringResource(labelRes)) },
                                    modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}"),
                                )
                            }
                        }
                    }
                }

                item {
                    CairnCard(modifier = Modifier.testTag("settings_hf_token_card")) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.settings_section_hf),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.settings_hf_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        val statusText = if (uiState.tokenStatus.isConfigured) {
                            stringResource(
                                R.string.settings_hf_status_connected,
                                uiState.tokenStatus.username ?: "Hugging Face",
                            )
                        } else {
                            stringResource(R.string.settings_hf_status_not_set)
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (uiState.tokenStatus.isConfigured) {
                                CairnThemeTokens.extendedColors.offlineReady
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.testTag("settings_hf_token_status"),
                        )
                        if (uiState.isOffline) {
                            Spacer(modifier = Modifier.height(10.dp))
                            OfflineNoticeBanner(
                                message = stringResource(R.string.settings_hf_offline_note),
                                onInfoClick = { showOfflineSheet = true },
                                modifier = Modifier.testTag("settings_hf_offline_banner"),
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onEvent(SettingsEvent.OpenTokenDialog) },
                                enabled = !uiState.isOffline,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("settings_hf_configure_button"),
                            ) {
                                if (uiState.isOffline) {
                                    Icon(
                                        imageVector = Icons.Outlined.CloudOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                }
                                Text(
                                    text = stringResource(
                                        if (uiState.tokenStatus.isConfigured) {
                                            R.string.settings_hf_replace_token
                                        } else {
                                            R.string.settings_hf_add_token
                                        },
                                    ),
                                )
                            }
                            if (uiState.tokenStatus.isConfigured) {
                                TextButton(
                                    onClick = { onEvent(SettingsEvent.ClearToken) },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("settings_hf_remove_button"),
                                ) {
                                    Text(text = stringResource(R.string.settings_hf_remove_token))
                                }
                            }
                        }
                    }
                }

                item {
                    CairnCard {
                        Text(
                            text = stringResource(R.string.settings_section_downloads),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_wifi_only_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(R.string.settings_wifi_only_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings.wifiOnlyDownloads,
                                onCheckedChange = { onEvent(SettingsEvent.SetWifiOnly(it)) },
                                modifier = Modifier.testTag("settings_wifi_only_switch"),
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onOpenDownloads,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("settings_open_downloads"),
                            ) {
                                Text(text = stringResource(R.string.settings_open_downloads_cta))
                            }
                            OutlinedButton(
                                onClick = onOpenStorage,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("settings_open_storage"),
                            ) {
                                Text(text = stringResource(R.string.settings_open_storage_cta))
                            }
                        }
                    }
                }

                item {
                    CairnCard {
                        Text(
                            text = stringResource(R.string.settings_section_runtime),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.settings_idle_unload_label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                5 to R.string.settings_idle_5m,
                                10 to R.string.settings_idle_10m,
                                30 to R.string.settings_idle_30m,
                            ).forEach { (minutes, labelRes) ->
                                FilterChip(
                                    selected = settings.idleUnloadMinutes == minutes,
                                    onClick = { onEvent(SettingsEvent.SelectIdleUnloadMinutes(minutes)) },
                                    label = { Text(text = stringResource(labelRes)) },
                                    modifier = Modifier.testTag("idle_chip_$minutes"),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_battery_throttle_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(R.string.settings_battery_throttle_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings.batterySaverThrottle,
                                onCheckedChange = { onEvent(SettingsEvent.SetBatterySaverThrottle(it)) },
                                modifier = Modifier.testTag("settings_battery_throttle_switch"),
                            )
                        }
                    }
                }

                item {
                    CairnCard {
                        Text(
                            text = stringResource(R.string.settings_section_hardware),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onOpenDeviceAnalysis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("settings_open_device_analysis"),
                        ) {
                            Text(text = stringResource(R.string.settings_device_analysis_cta))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onOpenDiagnostics,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("settings_open_diagnostics_button"),
                        ) {
                            Text(text = stringResource(R.string.settings_diagnostics_cta))
                        }
                    }
                }

                item {
                    CairnCard(modifier = Modifier.testTag("settings_data_card")) {
                        Text(
                            text = stringResource(R.string.settings_section_data),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.settings_data_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { onEvent(SettingsEvent.RequestClearCache) },
                            enabled = !uiState.isWiping,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("settings_clear_cache_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(text = stringResource(R.string.settings_clear_cache_cta))
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { onEvent(SettingsEvent.RequestWipeConversations) },
                            enabled = !uiState.isWiping,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("settings_wipe_conversations_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteForever,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = stringResource(R.string.settings_wipe_conversations_cta),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                item {
                    CairnCard(modifier = Modifier.testTag("settings_about_card")) {
                        Text(
                            text = stringResource(R.string.settings_section_about),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onOpenAbout,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("settings_open_about_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(text = stringResource(R.string.settings_open_about_cta))
                        }
                    }
                }

                item {
                    Text(
                        text = stringResource(R.string.settings_privacy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }

    if (uiState.showTokenDialog) {
        SettingsTokenDialog(
            isSaving = uiState.isSavingToken,
            error = uiState.tokenError,
            onDismiss = { onEvent(SettingsEvent.DismissTokenDialog) },
            onSave = { raw -> onEvent(SettingsEvent.SaveToken(raw)) },
        )
    }

    uiState.pendingWipeAction?.let { action ->
        SettingsWipeConfirmDialog(
            action = action,
            isWiping = uiState.isWiping,
            onDismiss = { onEvent(SettingsEvent.DismissWipeDialog) },
            onConfirm = { onEvent(SettingsEvent.ConfirmWipe) },
        )
    }

    if (showOfflineSheet) {
        OfflineModeSheet(
            isOffline = uiState.isOffline,
            onDismiss = { showOfflineSheet = false },
        )
    }
}

@Composable
private fun SettingsMaintenanceNoticeCard(notice: SettingsMaintenanceNotice, onDismiss: () -> Unit) {
    val ext = CairnThemeTokens.extendedColors
    val messageRes = when (notice) {
        SettingsMaintenanceNotice.CACHE_CLEARED -> R.string.settings_notice_cache_cleared
        SettingsMaintenanceNotice.CONVERSATIONS_WIPED -> R.string.settings_notice_conversations_wiped
    }
    CairnCard(modifier = Modifier.testTag("settings_maintenance_banner")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = ext.offlineReady,
            )
            Text(
                text = stringResource(messageRes),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(text = stringResource(com.cairn.core.ui.R.string.action_dismiss))
            }
        }
    }
}

@Composable
private fun SettingsWipeConfirmDialog(
    action: SettingsWipeAction,
    isWiping: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val titleRes = when (action) {
        SettingsWipeAction.CACHE -> R.string.settings_clear_cache_dialog_title
        SettingsWipeAction.CONVERSATIONS -> R.string.settings_wipe_conversations_dialog_title
    }
    val bodyRes = when (action) {
        SettingsWipeAction.CACHE -> R.string.settings_clear_cache_dialog_body
        SettingsWipeAction.CONVERSATIONS -> R.string.settings_wipe_conversations_dialog_body
    }
    val confirmRes = when (action) {
        SettingsWipeAction.CACHE -> R.string.settings_clear_cache_confirm
        SettingsWipeAction.CONVERSATIONS -> R.string.settings_wipe_conversations_confirm
    }
    AlertDialog(
        onDismissRequest = { if (!isWiping) onDismiss() },
        title = { Text(text = stringResource(titleRes)) },
        text = { Text(text = stringResource(bodyRes), style = MaterialTheme.typography.bodySmall) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isWiping,
                colors = if (action == SettingsWipeAction.CONVERSATIONS) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier.testTag("settings_wipe_confirm_button"),
            ) {
                if (isWiping) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(text = stringResource(confirmRes))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isWiping,
                modifier = Modifier.testTag("settings_wipe_cancel_button"),
            ) {
                Text(text = stringResource(R.string.settings_wipe_cancel))
            }
        },
    )
}

@Composable
private fun SettingsTokenDialog(isSaving: Boolean, error: AppError?, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var tokenInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text(text = stringResource(R.string.settings_hf_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.settings_hf_dialog_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text(text = stringResource(R.string.settings_hf_dialog_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = !isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_hf_token_input"),
                )
                if (error != null) {
                    Text(
                        text = error.technicalDetail ?: error.code,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(tokenInput) },
                enabled = !isSaving && tokenInput.isNotBlank(),
                modifier = Modifier.testTag("settings_hf_token_save"),
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(text = stringResource(R.string.settings_hf_dialog_save))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSaving,
                modifier = Modifier.testTag("settings_hf_token_cancel"),
            ) {
                Text(text = stringResource(R.string.settings_hf_dialog_cancel))
            }
        },
    )
}
