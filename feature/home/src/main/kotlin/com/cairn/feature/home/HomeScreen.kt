package com.cairn.feature.home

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.core.common.ByteFormatter
import com.cairn.core.ui.R as UiR
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.components.CairnErrorState
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.components.CairnLogoMark
import com.cairn.core.ui.components.CairnMetricRow
import com.cairn.core.ui.components.CairnSectionHeader
import com.cairn.core.ui.components.CompatibilityBadge
import com.cairn.core.ui.components.LocalCairnBottomBarPadding
import com.cairn.core.ui.components.ModelStatusChip
import com.cairn.core.ui.components.OfflineModeSheet
import com.cairn.core.ui.components.OfflineStatusChip
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.ActiveModelStatus
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.ConversationListItem
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.DeviceTier
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InstalledModel

@Composable
fun HomeRoute(
    spikeOverview: InferenceSpikeOverview,
    onOpenSettings: () -> Unit,
    onOpenDeviceAnalysis: () -> Unit,
    onOpenExplore: () -> Unit,
    onOpenLibrary: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenChats: () -> Unit = {},
    onStartChat: (String?, String?) -> Unit = { _, _ -> },
    onOpenModelLoading: (String) -> Unit = {},
    onOpenModelSettings: (String) -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HomeScreen(
        uiState = uiState,
        spikeOverview = spikeOverview,
        onRetryProfile = viewModel::refreshProfile,
        onOpenSettings = onOpenSettings,
        onOpenDeviceAnalysis = onOpenDeviceAnalysis,
        onOpenExplore = onOpenExplore,
        onOpenLibrary = onOpenLibrary,
        onOpenDownloads = onOpenDownloads,
        onOpenChats = onOpenChats,
        onStartChat = onStartChat,
        onOpenModelLoading = onOpenModelLoading,
        onOpenModelSettings = onOpenModelSettings,
        onUnloadActiveModel = viewModel::unloadActiveModel,
        onOpenDiagnostics = onOpenDiagnostics,
        onDismissCrashNotice = viewModel::dismissCrashNotice,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("LongParameterList")
fun HomeScreen(
    uiState: HomeUiState,
    spikeOverview: InferenceSpikeOverview,
    onRetryProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDeviceAnalysis: () -> Unit,
    onOpenExplore: () -> Unit,
    onOpenLibrary: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenChats: () -> Unit = {},
    onStartChat: (String?, String?) -> Unit = { _, _ -> },
    onOpenModelLoading: (String) -> Unit = {},
    onOpenModelSettings: (String) -> Unit = {},
    onUnloadActiveModel: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onDismissCrashNotice: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val defaultModel = uiState.defaultInstalledModel
    val runtimeStatus = uiState.runtimeStatus
    val chipStatus = when (runtimeStatus.state) {
        InferenceLifecycleState.LOADING -> ActiveModelStatus.LOADING
        InferenceLifecycleState.READY -> ActiveModelStatus.READY
        InferenceLifecycleState.GENERATING, InferenceLifecycleState.STOPPING -> ActiveModelStatus.GENERATING
        InferenceLifecycleState.ERROR -> ActiveModelStatus.ERROR
        InferenceLifecycleState.IDLE, InferenceLifecycleState.UNLOADING -> {
            if (defaultModel != null) ActiveModelStatus.IDLE else ActiveModelStatus.NO_MODEL
        }
    }
    val chipModelName = runtimeStatus.loadedModelName ?: defaultModel?.displayName
    val chipTargetId = runtimeStatus.loadedModelId ?: defaultModel?.id
    val isOffline = !uiState.networkStatus.isOnline
    var showOfflineSheet by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("home_screen"),
    ) {
        TopAppBar(
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CairnLogoMark(size = 28.dp)
                    Text(
                        text = stringResource(UiR.string.cairn_brand_name),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            },
            actions = {
                OfflineStatusChip(
                    isOffline = isOffline,
                    onClick = { showOfflineSheet = true },
                )
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("home_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.home_settings_cd),
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
            ),
        )

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .testTag("home_list"),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 12.dp,
                    bottom = 12.dp + LocalCairnBottomBarPadding.current,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModelStatusChip(
                            status = chipStatus,
                            modelName = chipModelName,
                            onClick = if (chipTargetId != null) {
                                { onOpenModelLoading(chipTargetId) }
                            } else {
                                null
                            },
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.home_welcome_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.home_welcome_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (uiState.unacknowledgedCrashCount > 0) {
                    item(key = "home_crash_recovery") {
                        CrashRecoveryNoticeCard(
                            crashCount = uiState.unacknowledgedCrashCount,
                            onOpenDiagnostics = onOpenDiagnostics,
                            onDismiss = onDismissCrashNotice,
                        )
                    }
                }

                uiState.activeDownload?.let { active ->
                    item {
                        ActiveDownloadHomeCard(
                            summary = active,
                            onOpenDownloads = onOpenDownloads,
                        )
                    }
                }

                item {
                    if (defaultModel != null) {
                        ActiveInstalledModelCard(
                            model = defaultModel,
                            installedCount = uiState.installedCount,
                            runtimeStatus = runtimeStatus,
                            onStartChat = { onStartChat(null, defaultModel.id) },
                            onOpenModelLoading = { onOpenModelLoading(defaultModel.id) },
                            onOpenModelSettings = { onOpenModelSettings(defaultModel.id) },
                            onUnloadActiveModel = onUnloadActiveModel,
                            onOpenLibrary = onOpenLibrary,
                            onOpenExplore = onOpenExplore,
                        )
                    } else {
                        ActiveModelEmptyCard(
                            onOpenExplore = onOpenExplore,
                            onOpenLibrary = onOpenLibrary,
                        )
                    }
                }

                if (uiState.recentConversations.isNotEmpty()) {
                    item {
                        RecentConversationsCard(
                            conversations = uiState.recentConversations,
                            onOpenChats = onOpenChats,
                            onOpenConversation = { convo ->
                                val modelId = convo.conversation.settings.preferredModelId ?: convo.lastModelId
                                onStartChat(convo.conversation.id, modelId)
                            },
                        )
                    }
                }

                item {
                    when {
                        uiState.isLoading -> {
                            CairnCard {
                                CairnLoadingState(message = stringResource(R.string.home_device_loading))
                            }
                        }

                        uiState.error != null -> {
                            CairnErrorState(
                                error = uiState.error,
                                onRetry = onRetryProfile,
                            )
                        }

                        uiState.deviceProfile != null -> {
                            DeviceSummaryCard(
                                profile = uiState.deviceProfile,
                                onInspect = onOpenDeviceAnalysis,
                            )
                        }
                    }
                }

                item {
                    InferenceSpikeCard(overview = spikeOverview)
                }
            }
        }
    }

    if (showOfflineSheet) {
        OfflineModeSheet(
            isOffline = isOffline,
            onDismiss = { showOfflineSheet = false },
        )
    }
}

@Composable
private fun CrashRecoveryNoticeCard(crashCount: Int, onOpenDiagnostics: () -> Unit, onDismiss: () -> Unit) {
    val ext = CairnThemeTokens.extendedColors
    CairnCard(modifier = Modifier.testTag("home_crash_recovery_card")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = ext.warning,
            )
            Text(
                text = stringResource(R.string.home_crash_recovery_title),
                style = MaterialTheme.typography.titleSmall,
                color = ext.warning,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.home_crash_recovery_body, crashCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onOpenDiagnostics,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("home_crash_open_diagnostics_button"),
            ) {
                Text(text = stringResource(R.string.home_crash_open_diagnostics))
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("home_crash_dismiss_button"),
            ) {
                Text(text = stringResource(R.string.home_crash_dismiss))
            }
        }
    }
}

@Composable
private fun ActiveDownloadHomeCard(summary: DownloadGroupSummary, onOpenDownloads: () -> Unit) {
    CairnCard(
        onClick = onOpenDownloads,
        modifier = Modifier.testTag("home_active_download_card"),
    ) {
        CairnSectionHeader(
            title = stringResource(R.string.home_active_download_title),
            subtitle = summary.displayName,
            trailing = {
                TextButton(onClick = onOpenDownloads) {
                    Text(text = stringResource(R.string.home_open_downloads))
                }
            },
        )
        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { summary.progressFraction },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(6.dp))
        val pct = (summary.progressFraction * 100f).toInt().coerceIn(0, 100)
        Text(
            text = "${ByteFormatter.formatBytes(summary.bytesDownloaded)} / " +
                "${ByteFormatter.formatBytes(summary.bytesTotal)} ($pct%)",
            style = CairnMonoStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
@Suppress("LongParameterList")
private fun ActiveInstalledModelCard(
    model: InstalledModel,
    installedCount: Int,
    runtimeStatus: InferenceRuntimeStatus,
    onStartChat: () -> Unit,
    onOpenModelLoading: () -> Unit,
    onOpenModelSettings: () -> Unit,
    onUnloadActiveModel: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenExplore: () -> Unit,
) {
    val ext = CairnThemeTokens.extendedColors
    val isModelLoaded = runtimeStatus.loadedModelId == model.id &&
        (
            runtimeStatus.state == InferenceLifecycleState.READY ||
                runtimeStatus.state == InferenceLifecycleState.GENERATING ||
                runtimeStatus.state == InferenceLifecycleState.STOPPING
            )

    CairnCard(modifier = Modifier.testTag("home_active_model_card")) {
        CairnSectionHeader(
            title = stringResource(R.string.home_active_model_title),
            subtitle = runtimeStatus.loadStageMessage?.takeIf { runtimeStatus.loadedModelId == model.id },
            trailing = {
                TextButton(
                    onClick = onOpenModelSettings,
                    modifier = Modifier.testTag("home_model_settings_button"),
                ) {
                    Text(text = stringResource(R.string.home_model_settings_cta))
                }
            },
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = model.displayName,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        val sourceLabel = if (model.isLocalImport) {
            stringResource(R.string.home_unverified_source)
        } else {
            stringResource(R.string.home_verified_source)
        }
        Text(
            text = listOfNotNull(
                model.quantization,
                ByteFormatter.formatBytes(model.totalSizeBytes),
                sourceLabel,
            ).joinToString(" • "),
            style = CairnMonoStyle,
            color = if (model.isLocalImport) ext.warning else ext.offlineReady,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Button(
            onClick = onStartChat,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("home_start_chat_button"),
        ) {
            Text(text = stringResource(R.string.home_start_chat_cta))
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onOpenModelLoading,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("home_load_runtime_button"),
            ) {
                Text(
                    text = stringResource(
                        if (isModelLoaded) R.string.home_open_runtime_cta else R.string.home_load_runtime_cta,
                    ),
                )
            }
            if (isModelLoaded) {
                OutlinedButton(
                    onClick = onUnloadActiveModel,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("home_unload_runtime_button"),
                ) {
                    Text(text = stringResource(R.string.home_unload_runtime_cta))
                }
            } else {
                OutlinedButton(
                    onClick = onOpenLibrary,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("home_open_library_button"),
                ) {
                    Text(text = "${stringResource(R.string.home_open_library)} ($installedCount)")
                }
            }
        }
        if (isModelLoaded) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = onOpenLibrary,
                    modifier = Modifier.testTag("home_open_library_button"),
                ) {
                    Text(text = "${stringResource(R.string.home_open_library)} ($installedCount)")
                }
                TextButton(
                    onClick = onOpenExplore,
                    modifier = Modifier.testTag("home_open_explore_button"),
                ) {
                    Text(text = stringResource(R.string.home_open_explore))
                }
            }
        }
    }
}

@Composable
private fun RecentConversationsCard(
    conversations: List<ConversationListItem>,
    onOpenChats: () -> Unit,
    onOpenConversation: (ConversationListItem) -> Unit,
) {
    CairnCard(modifier = Modifier.testTag("home_recent_chats_card")) {
        CairnSectionHeader(
            title = stringResource(R.string.home_recent_chats_title),
            trailing = {
                TextButton(
                    onClick = onOpenChats,
                    modifier = Modifier.testTag("home_recent_chats_view_all"),
                ) {
                    Text(text = stringResource(R.string.home_recent_chats_open_all))
                }
            },
        )
        Spacer(modifier = Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            conversations.forEach { item ->
                OutlinedButton(
                    onClick = { onOpenConversation(item) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("home_recent_chat_${item.conversation.id}"),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = item.conversation.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.home_recent_chat_msgs, item.messageCount),
                            style = CairnMonoStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveModelEmptyCard(onOpenExplore: () -> Unit, onOpenLibrary: () -> Unit) {
    CairnCard(modifier = Modifier.testTag("home_active_model_card")) {
        Text(
            text = stringResource(R.string.home_active_model_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.home_active_model_empty_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.home_active_model_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onOpenExplore,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("home_open_explore_button"),
            ) {
                Text(text = stringResource(R.string.home_open_explore))
            }
            OutlinedButton(
                onClick = onOpenLibrary,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("home_open_library_button"),
            ) {
                Text(text = stringResource(R.string.home_open_library))
            }
        }
    }
}

@Composable
private fun DeviceSummaryCard(profile: DeviceProfile, onInspect: () -> Unit) {
    val badge = when (profile.tier) {
        DeviceTier.ENTRY -> if (profile.supportsArm64) CompatibilityLabel.LIMITED else CompatibilityLabel.UNSUPPORTED
        DeviceTier.MID -> CompatibilityLabel.GOOD
        DeviceTier.HIGH -> CompatibilityLabel.EXCELLENT
    }
    val storageUsed = if (profile.totalStorageBytes > 0L) {
        ((profile.totalStorageBytes - profile.freeStorageBytes).toFloat() / profile.totalStorageBytes.toFloat())
            .coerceIn(0f, 1f)
    } else {
        0f
    }

    CairnCard(
        onClick = onInspect,
        modifier = Modifier.testTag("home_device_summary_card"),
    ) {
        CairnSectionHeader(
            title = stringResource(R.string.home_device_card_title),
            subtitle = "${profile.manufacturer} ${profile.modelName}".trim(),
            trailing = {
                TextButton(onClick = onInspect) {
                    Text(text = stringResource(R.string.home_device_card_action))
                }
            },
        )
        Spacer(modifier = Modifier.height(8.dp))
        CompatibilityBadge(label = badge)
        Spacer(modifier = Modifier.height(10.dp))
        CairnMetricRow(
            label = stringResource(R.string.home_device_ram_label),
            value = "${ByteFormatter.formatBytes(
                profile.availableRamBytes,
            )} / ${ByteFormatter.formatBytes(profile.totalRamBytes)}",
        )
        CairnMetricRow(
            label = stringResource(R.string.home_device_storage_label),
            value = ByteFormatter.formatBytes(profile.freeStorageBytes),
        )
        CairnMetricRow(
            label = stringResource(R.string.home_device_tier_label),
            value = profile.recommendedParameterRange,
        )
        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { storageUsed },
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp),
            color = MaterialTheme.colorScheme.secondary,
        )
    }
}

@Composable
private fun InferenceSpikeCard(overview: InferenceSpikeOverview) {
    CairnCard(modifier = Modifier.testTag("home_inference_spike_card")) {
        Text(
            text = stringResource(R.string.home_inference_spike_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(10.dp))
        CairnMetricRow(
            label = stringResource(R.string.home_inference_engine_id),
            value = overview.engineId,
        )
        CairnMetricRow(
            label = stringResource(R.string.home_inference_jni_status),
            value = stringResource(
                if (overview.nativeLibraryLoaded) {
                    R.string.home_inference_loaded
                } else {
                    R.string.home_inference_not_loaded
                },
            ),
        )
        CairnMetricRow(
            label = stringResource(R.string.home_inference_llama_status),
            value = stringResource(
                if (overview.llamaCppCompiledIn) {
                    R.string.home_inference_compiled
                } else {
                    R.string.home_inference_not_vendored
                },
            ),
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = overview.backendInfo,
            style = CairnMonoStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
