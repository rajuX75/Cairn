package com.cairn.feature.downloads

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.core.common.ByteFormatter
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.components.CairnEmptyState
import com.cairn.core.ui.components.CairnErrorState
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.components.CairnSectionHeader
import com.cairn.core.ui.components.OfflineModeSheet
import com.cairn.core.ui.components.OfflineNoticeBanner
import com.cairn.core.ui.components.OfflineStatusChip
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.error.AppError
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.DownloadState
import com.cairn.domain.model.ThemeMode

@Composable
fun DownloadsRoute(
    onNavigateBack: () -> Unit,
    onOpenExplore: () -> Unit,
    onOpenLibrary: () -> Unit,
    viewModel: DownloadsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    DownloadsScreen(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onNavigateBack = onNavigateBack,
        onOpenExplore = onOpenExplore,
        onOpenLibrary = onOpenLibrary,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    uiState: DownloadsUiState,
    onEvent: (DownloadsEvent) -> Unit,
    onNavigateBack: () -> Unit,
    onOpenExplore: () -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showOfflineSheet by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("downloads_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.downloads_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("downloads_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.downloads_back_cd),
                        )
                    }
                },
                actions = {
                    if (uiState.isOffline) {
                        OfflineStatusChip(
                            isOffline = true,
                            onClick = { showOfflineSheet = true },
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    if (uiState.hasClearableItems) {
                        TextButton(
                            onClick = { onEvent(DownloadsEvent.ClearTerminal) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("downloads_clear_completed_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(text = stringResource(R.string.downloads_clear_completed))
                        }
                    }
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
            when {
                uiState.isLoading -> {
                    CairnLoadingState(
                        message = stringResource(R.string.downloads_loading),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                uiState.groups.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 680.dp)
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (uiState.isOffline) {
                            OfflineNoticeBanner(
                                message = stringResource(R.string.downloads_offline_auto_resume_banner),
                                onInfoClick = { showOfflineSheet = true },
                                modifier = Modifier.testTag("downloads_offline_banner"),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            CairnEmptyState(
                                title = stringResource(R.string.downloads_empty_title),
                                description = stringResource(R.string.downloads_empty_description),
                                icon = Icons.Outlined.CloudDownload,
                                actionLabel = stringResource(R.string.downloads_empty_cta),
                                onAction = onOpenExplore,
                            )
                        }
                    }
                }

                else -> {
                    DownloadsListContent(
                        uiState = uiState,
                        onEvent = onEvent,
                        onOpenLibrary = onOpenLibrary,
                        onOpenOfflineSheet = { showOfflineSheet = true },
                    )
                }
            }
        }
    }

    if (showOfflineSheet) {
        OfflineModeSheet(
            isOffline = uiState.isOffline,
            onDismiss = { showOfflineSheet = false },
        )
    }
}

@Composable
private fun DownloadsListContent(
    uiState: DownloadsUiState,
    onEvent: (DownloadsEvent) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenOfflineSheet: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .testTag("downloads_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (uiState.isOffline) {
            item(key = "downloads_offline_banner") {
                OfflineNoticeBanner(
                    message = stringResource(R.string.downloads_offline_auto_resume_banner),
                    onInfoClick = onOpenOfflineSheet,
                    modifier = Modifier.testTag("downloads_offline_banner"),
                )
            }
        }

        if (uiState.actionError != null) {
            item(key = "downloads_action_error") {
                CairnErrorState(
                    error = uiState.actionError,
                    onRetry = { onEvent(DownloadsEvent.DismissError) },
                )
            }
        }

        if (uiState.activeGroups.isNotEmpty()) {
            item(key = "section_active") {
                CairnSectionHeader(title = stringResource(R.string.downloads_section_active))
            }
            items(items = uiState.activeGroups, key = { "active_${it.groupId}" }) { group ->
                DownloadGroupCard(
                    group = group,
                    isOffline = uiState.isOffline,
                    onEvent = onEvent,
                    onOpenLibrary = onOpenLibrary,
                )
            }
        }

        if (uiState.attentionGroups.isNotEmpty()) {
            item(key = "section_attention") {
                CairnSectionHeader(title = stringResource(R.string.downloads_section_paused))
            }
            items(items = uiState.attentionGroups, key = { "attention_${it.groupId}" }) { group ->
                DownloadGroupCard(
                    group = group,
                    isOffline = uiState.isOffline,
                    onEvent = onEvent,
                    onOpenLibrary = onOpenLibrary,
                )
            }
        }

        if (uiState.terminalGroups.isNotEmpty()) {
            item(key = "section_terminal") {
                CairnSectionHeader(title = stringResource(R.string.downloads_section_completed))
            }
            items(items = uiState.terminalGroups, key = { "terminal_${it.groupId}" }) { group ->
                DownloadGroupCard(
                    group = group,
                    isOffline = uiState.isOffline,
                    onEvent = onEvent,
                    onOpenLibrary = onOpenLibrary,
                )
            }
        }
    }
}

@Composable
private fun DownloadGroupCard(
    group: DownloadGroupSummary,
    isOffline: Boolean,
    onEvent: (DownloadsEvent) -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val stateLabel = when (group.aggregateState) {
        DownloadState.QUEUED -> R.string.downloads_state_queued
        DownloadState.PREPARING -> R.string.downloads_state_preparing
        DownloadState.DOWNLOADING -> R.string.downloads_state_downloading
        DownloadState.PAUSED -> R.string.downloads_state_paused
        DownloadState.VERIFYING -> R.string.downloads_state_verifying
        DownloadState.COMPLETED -> R.string.downloads_state_completed
        DownloadState.FAILED -> R.string.downloads_state_failed
        DownloadState.CANCELLED -> R.string.downloads_state_cancelled
    }

    val ext = CairnThemeTokens.extendedColors
    val badgeColors = when (group.aggregateState) {
        DownloadState.COMPLETED -> ext.offlineReadyContainer to ext.offlineReady
        DownloadState.FAILED -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        DownloadState.PAUSED -> ext.warningContainer to ext.warning
        DownloadState.CANCELLED ->
            MaterialTheme.colorScheme.surfaceVariant to
                MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    }

    CairnCard(modifier = Modifier.testTag("download_card_${group.groupId}")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = group.displayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Surface(shape = RoundedCornerShape(999.dp), color = badgeColors.first) {
                Text(
                    text = stringResource(stateLabel),
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColors.second,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = group.repoId,
            style = CairnMonoStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (group.aggregateState != DownloadState.CANCELLED) {
            if (group.aggregateState == DownloadState.VERIFYING || group.aggregateState == DownloadState.PREPARING) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(
                    progress = { group.progressFraction },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val pct = (group.progressFraction * 100f).toInt().coerceIn(0, 100)
            Text(
                text = "${ByteFormatter.formatBytes(group.bytesDownloaded)} / " +
                    "${ByteFormatter.formatBytes(group.bytesTotal)} ($pct%)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (group.shardCount > 1) {
                Text(
                    text = stringResource(
                        R.string.downloads_shards_progress,
                        group.completedShards,
                        group.shardCount,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (group.aggregateState == DownloadState.DOWNLOADING && group.speedBytesPerSec > 0L) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(
                    R.string.downloads_speed_eta_format,
                    ByteFormatter.formatSpeed(group.speedBytesPerSec),
                    ByteFormatter.formatEta(group.etaSeconds),
                ),
                style = CairnMonoStyle,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        if (group.requiresWifi && group.aggregateState.isActive) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Wifi,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(R.string.downloads_wifi_required_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (!group.allRangeSupported && group.aggregateState != DownloadState.COMPLETED) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.downloads_no_range_badge),
                style = MaterialTheme.typography.bodySmall,
                color = ext.warning,
            )
        }

        if (group.aggregateState == DownloadState.FAILED) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = group.errorDetail ?: group.errorCode ?: stringResource(R.string.downloads_state_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        DownloadGroupActions(
            group = group,
            isOffline = isOffline,
            onEvent = onEvent,
            onOpenLibrary = onOpenLibrary,
        )
    }
}

@Composable
private fun DownloadGroupActions(
    group: DownloadGroupSummary,
    isOffline: Boolean,
    onEvent: (DownloadsEvent) -> Unit,
    onOpenLibrary: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (group.aggregateState) {
            DownloadState.QUEUED, DownloadState.PREPARING, DownloadState.DOWNLOADING -> {
                OutlinedButton(
                    onClick = { onEvent(DownloadsEvent.Pause(group.groupId)) },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("download_pause_${group.groupId}"),
                ) {
                    Icon(imageVector = Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(text = stringResource(R.string.downloads_action_pause))
                }
                TextButton(
                    onClick = { onEvent(DownloadsEvent.Cancel(group.groupId)) },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("download_cancel_${group.groupId}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Cancel,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(text = stringResource(R.string.downloads_action_cancel))
                }
            }
            DownloadState.PAUSED -> {
                Button(
                    onClick = { onEvent(DownloadsEvent.Resume(group.groupId)) },
                    enabled = !isOffline,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("download_resume_${group.groupId}"),
                ) {
                    Icon(
                        imageVector = if (isOffline) Icons.Outlined.CloudOff else Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = stringResource(
                            if (isOffline) {
                                R.string.downloads_action_resume_offline
                            } else {
                                R.string.downloads_action_resume
                            },
                        ),
                    )
                }
                TextButton(
                    onClick = { onEvent(DownloadsEvent.Cancel(group.groupId)) },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("download_cancel_${group.groupId}"),
                ) {
                    Text(text = stringResource(R.string.downloads_action_cancel))
                }
            }
            DownloadState.FAILED -> {
                Button(
                    onClick = { onEvent(DownloadsEvent.Retry(group.groupId)) },
                    enabled = !isOffline,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("download_retry_${group.groupId}"),
                ) {
                    Icon(
                        imageVector = if (isOffline) Icons.Outlined.CloudOff else Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = stringResource(
                            if (isOffline) {
                                R.string.downloads_action_retry_offline
                            } else {
                                R.string.downloads_action_retry
                            },
                        ),
                    )
                }
                TextButton(
                    onClick = { onEvent(DownloadsEvent.Cancel(group.groupId)) },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("download_cancel_${group.groupId}"),
                ) {
                    Text(text = stringResource(R.string.downloads_action_cancel))
                }
            }
            DownloadState.COMPLETED -> {
                Button(
                    onClick = onOpenLibrary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("download_open_library_${group.groupId}"),
                ) {
                    Text(text = stringResource(R.string.downloads_action_open_library))
                }
            }
            DownloadState.VERIFYING, DownloadState.CANCELLED -> Unit
        }
    }
}

@Preview(name = "Downloads Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "Downloads Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Preview(name = "Downloads Large Font", fontScale = 2.0f, showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun DownloadsScreenPreview() {
    val sample = DownloadGroupSummary(
        groupId = "g1",
        repoId = "bartowski/Llama-3.2-3B-Instruct-GGUF",
        displayName = "Llama-3.2-3B-Q4_K_M.gguf",
        quantization = "Q4_K_M",
        revision = "abc123",
        shardCount = 1,
        completedShards = 0,
        aggregateState = DownloadState.DOWNLOADING,
        bytesDownloaded = 950_000_000L,
        bytesTotal = 2_000_000_000L,
        speedBytesPerSec = 14_500_000L,
        etaSeconds = 72L,
        allRangeSupported = true,
        requiresWifi = true,
        errorCode = null,
        errorDetail = null,
        tasks = emptyList(),
        updatedAtMillis = 1000L,
    )
    CairnTheme(themeMode = ThemeMode.DARK) {
        DownloadsScreen(
            uiState = DownloadsUiState(
                isLoading = false,
                groups = listOf(sample),
                actionError = AppError.WifiRequired("Waiting for Wi-Fi"),
            ),
            onEvent = {},
            onNavigateBack = {},
            onOpenExplore = {},
            onOpenLibrary = {},
        )
    }
}
