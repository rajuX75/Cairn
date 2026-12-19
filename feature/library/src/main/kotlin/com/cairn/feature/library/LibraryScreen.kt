package com.cairn.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.cairn.core.ui.components.CairnLiquidGlassBarClearance
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.components.LocalCairnBottomBarPadding
import com.cairn.core.ui.components.OfflineModeSheet
import com.cairn.core.ui.components.OfflineStatusChip
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.StorageBreakdown
import com.cairn.domain.model.ThemeMode

@Composable
fun LibraryRoute(
    onOpenExplore: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenModelLoading: (String) -> Unit = {},
    onOpenModelSettings: (String) -> Unit = {},
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onEvent(LibraryEvent.ImportLocalUri(uri.toString()))
        }
    }

    LibraryScreen(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onOpenExplore = onOpenExplore,
        onOpenDownloads = onOpenDownloads,
        onOpenStorage = onOpenStorage,
        onRequestImportGguf = { importLauncher.launch(arrayOf("*/*")) },
        onOpenModelLoading = onOpenModelLoading,
        onOpenModelSettings = onOpenModelSettings,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    uiState: LibraryUiState,
    onEvent: (LibraryEvent) -> Unit,
    onOpenExplore: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenStorage: () -> Unit,
    onRequestImportGguf: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenModelLoading: (String) -> Unit = {},
    onOpenModelSettings: (String) -> Unit = {},
) {
    var showOfflineSheet by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("library_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.library_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                actions = {
                    if (uiState.isOffline) {
                        OfflineStatusChip(
                            isOffline = true,
                            onClick = { showOfflineSheet = true },
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    IconButton(
                        onClick = onOpenDownloads,
                        modifier = Modifier.testTag("library_downloads_button"),
                    ) {
                        BadgedBox(
                            badge = {
                                if (uiState.activeDownloadsCount > 0) {
                                    Badge { Text(text = uiState.activeDownloadsCount.toString()) }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CloudDownload,
                                contentDescription = stringResource(
                                    R.string.library_downloads_cd,
                                    uiState.activeDownloadsCount,
                                ),
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenStorage,
                        modifier = Modifier.testTag("library_storage_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Storage,
                            contentDescription = stringResource(R.string.library_storage_cd),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        floatingActionButton = {
            if (!uiState.isLoading) {
                ExtendedFloatingActionButton(
                    onClick = { if (!uiState.isImporting) onRequestImportGguf() },
                    icon = {
                        if (uiState.isImporting) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(imageVector = Icons.Outlined.FileOpen, contentDescription = null)
                        }
                    },
                    text = { Text(text = stringResource(R.string.library_import_short)) },
                    modifier = Modifier
                        .padding(
                            bottom = if (LocalCairnBottomBarPadding.current > 0.dp) {
                                CairnLiquidGlassBarClearance - 14.dp
                            } else {
                                0.dp
                            },
                        )
                        .testTag("library_import_fab"),
                )
            }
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
                    CairnLoadingState(modifier = Modifier.align(Alignment.Center))
                }

                else -> {
                    LibraryListContent(
                        uiState = uiState,
                        onEvent = onEvent,
                        onOpenExplore = onOpenExplore,
                        onOpenDownloads = onOpenDownloads,
                        onOpenStorage = onOpenStorage,
                        onRequestImportGguf = onRequestImportGguf,
                        onOpenModelLoading = onOpenModelLoading,
                        onOpenModelSettings = onOpenModelSettings,
                    )
                }
            }
        }
    }

    uiState.pendingDeleteModel?.let { target ->
        DeleteModelConfirmDialog(
            model = target,
            onConfirm = { onEvent(LibraryEvent.ConfirmDelete) },
            onDismiss = { onEvent(LibraryEvent.CancelDelete) },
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
private fun LibraryListContent(
    uiState: LibraryUiState,
    onEvent: (LibraryEvent) -> Unit,
    onOpenExplore: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenStorage: () -> Unit,
    onRequestImportGguf: () -> Unit,
    onOpenModelLoading: (String) -> Unit,
    onOpenModelSettings: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .testTag("library_list"),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 12.dp,
            bottom = 88.dp + LocalCairnBottomBarPadding.current,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (uiState.isImporting) {
            item(key = "importing_banner") {
                CairnCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(R.string.library_importing),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        uiState.notice?.let { notice ->
            item(key = "library_notice") {
                LibraryNoticeBanner(
                    notice = notice,
                    onDismiss = { onEvent(LibraryEvent.DismissNotice) },
                )
            }
        }

        uiState.error?.let { err ->
            item(key = "library_error") {
                CairnErrorState(
                    error = err,
                    onRetry = { onEvent(LibraryEvent.DismissError) },
                )
            }
        }

        if (uiState.activeDownloadsCount > 0) {
            item(key = "active_downloads_banner") {
                CairnCard(
                    onClick = onOpenDownloads,
                    modifier = Modifier.testTag("library_active_downloads_banner"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudDownload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.library_downloads_banner, uiState.activeDownloadsCount),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        uiState.storageBreakdown?.let { breakdown ->
            item(key = "storage_summary_card") {
                StorageSummaryBanner(
                    breakdown = breakdown,
                    installedCount = uiState.models.size,
                    onOpenStorage = onOpenStorage,
                )
            }
        }

        if (uiState.models.isEmpty()) {
            item(key = "empty_library") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CairnEmptyState(
                        title = stringResource(R.string.library_empty_title),
                        description = stringResource(R.string.library_empty_description),
                        icon = Icons.Outlined.Inventory2,
                        actionLabel = stringResource(R.string.library_explore_cta),
                        onAction = onOpenExplore,
                    )
                    OutlinedButton(
                        onClick = onRequestImportGguf,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("library_empty_import_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(text = stringResource(R.string.library_import_cta))
                    }
                }
            }
        } else {
            items(items = uiState.models, key = { it.id }) { model ->
                InstalledModelCard(
                    model = model,
                    runtimeStatus = uiState.runtimeStatus,
                    isVerifying = model.id in uiState.verifyingModelIds,
                    isOffline = uiState.isOffline,
                    onSetDefault = { onEvent(LibraryEvent.SetDefault(model.id)) },
                    onLoadOrOpenRuntime = { onOpenModelLoading(model.id) },
                    onUnload = { onEvent(LibraryEvent.UnloadActiveModel) },
                    onOpenSettings = { onOpenModelSettings(model.id) },
                    onVerify = { onEvent(LibraryEvent.VerifyModel(model.id)) },
                    onRedownload = { onEvent(LibraryEvent.RedownloadModel(model.id)) },
                    onRequestDelete = { onEvent(LibraryEvent.RequestDelete(model)) },
                )
            }
        }
    }
}

@Composable
private fun LibraryNoticeBanner(notice: LibraryNotice, onDismiss: () -> Unit) {
    val ext = CairnThemeTokens.extendedColors
    val isWarning = notice.type == LibraryNoticeType.IMPORTED_UNVERIFIED
    val message = when (notice.type) {
        LibraryNoticeType.IMPORTED_UNVERIFIED ->
            stringResource(R.string.library_import_success_unverified, notice.modelName)
        LibraryNoticeType.VERIFY_PASSED ->
            stringResource(R.string.library_verify_success, notice.modelName)
        LibraryNoticeType.REDOWNLOAD_QUEUED ->
            stringResource(R.string.library_redownload_started, notice.modelName)
    }

    CairnCard(modifier = Modifier.testTag("library_notice_banner")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (isWarning) Icons.Outlined.WarningAmber else Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = if (isWarning) ext.warning else ext.offlineReady,
            )
            Text(
                text = message,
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
private fun StorageSummaryBanner(breakdown: StorageBreakdown, installedCount: Int, onOpenStorage: () -> Unit) {
    CairnCard(
        onClick = onOpenStorage,
        modifier = Modifier.testTag("library_storage_summary_card"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.library_storage_summary_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(
                        R.string.library_storage_summary_detail,
                        ByteFormatter.formatBytes(breakdown.installedModelsBytes),
                        installedCount,
                        ByteFormatter.formatBytes(breakdown.freeDeviceBytes),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = onOpenStorage,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(text = stringResource(R.string.library_storage_manage_cta))
            }
        }
    }
}

@Composable
private fun InstalledModelCard(
    model: InstalledModel,
    runtimeStatus: InferenceRuntimeStatus,
    isVerifying: Boolean,
    isOffline: Boolean,
    onSetDefault: () -> Unit,
    onLoadOrOpenRuntime: () -> Unit,
    onUnload: () -> Unit,
    onOpenSettings: () -> Unit,
    onVerify: () -> Unit,
    onRedownload: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val ext = CairnThemeTokens.extendedColors
    val isThisModelLoaded = runtimeStatus.loadedModelId == model.id &&
        (
            runtimeStatus.state == InferenceLifecycleState.READY ||
                runtimeStatus.state == InferenceLifecycleState.GENERATING ||
                runtimeStatus.state == InferenceLifecycleState.STOPPING
            )
    val isThisModelLoading = runtimeStatus.loadedModelId == model.id &&
        runtimeStatus.state == InferenceLifecycleState.LOADING

    val statusStyle = when (model.status) {
        InstalledModelStatus.READY ->
            R.string.library_status_ready to
                (ext.offlineReadyContainer to ext.offlineReady)
        InstalledModelStatus.NEEDS_VERIFICATION ->
            R.string.library_status_needs_verification to
                (ext.warningContainer to ext.warning)
        InstalledModelStatus.CORRUPT ->
            R.string.library_status_corrupt to
                (MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer)
        InstalledModelStatus.MISSING_FILES ->
            R.string.library_status_missing to
                (MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer)
    }

    CairnCard(modifier = Modifier.testTag("installed_model_card_${model.id}")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                if (model.isDefault) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.library_badge_default),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                if (isThisModelLoaded || isThisModelLoading) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = ext.offlineReadyContainer,
                        modifier = Modifier.testTag("library_loaded_badge_${model.id}"),
                    ) {
                        Text(
                            text = stringResource(
                                if (isThisModelLoading) {
                                    R.string.library_badge_loading
                                } else {
                                    R.string.library_badge_loaded
                                },
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.offlineReady,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                if (model.isLocalImport) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = ext.warningContainer,
                        modifier = Modifier.testTag("unverified_source_badge_${model.id}"),
                    ) {
                        Text(
                            text = stringResource(R.string.library_badge_unverified),
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.warning,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                } else if (model.sha256Verified) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = ext.offlineReadyContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.library_badge_verified),
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.offlineReady,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = statusStyle.second.first,
            ) {
                Text(
                    text = stringResource(statusStyle.first),
                    style = MaterialTheme.typography.labelSmall,
                    color = statusStyle.second.second,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = model.displayName,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        val metaParts = buildList {
            model.quantization?.let { add(it) }
            add(ByteFormatter.formatBytes(model.totalSizeBytes))
            if (model.shardCount > 1) {
                add(stringResource(R.string.library_meta_shards, model.shardCount))
            }
        }
        Text(
            text = metaParts.joinToString(" • "),
            style = CairnMonoStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (com.cairn.domain.compatibility.CompatibilityEvaluator.looksLikeAuxiliaryFileName(model.displayName)) {
            Spacer(modifier = Modifier.height(6.dp))
            com.cairn.core.ui.components.CompatibilityBadge(
                label = com.cairn.domain.model.CompatibilityLabel.UNSUPPORTED,
            )
        }

        if (model.isLocalImport) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = ext.warning,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(R.string.library_local_unverified_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.warning,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (model.status == InstalledModelStatus.READY) {
                Button(
                    onClick = onLoadOrOpenRuntime,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("library_load_${model.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = stringResource(
                            if (isThisModelLoaded) {
                                R.string.library_action_open_runtime
                            } else {
                                R.string.library_action_load
                            },
                        ),
                    )
                }
            }
            if (isThisModelLoaded) {
                OutlinedButton(
                    onClick = onUnload,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("library_unload_${model.id}"),
                ) {
                    Text(text = stringResource(R.string.library_action_unload))
                }
            } else if (!model.isDefault && model.status == InstalledModelStatus.READY) {
                OutlinedButton(
                    onClick = onSetDefault,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("library_set_default_${model.id}"),
                ) {
                    Text(text = stringResource(R.string.library_action_set_default))
                }
            }
            OutlinedButton(
                onClick = onVerify,
                enabled = !isVerifying,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("library_verify_${model.id}"),
            ) {
                if (isVerifying) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(text = stringResource(R.string.library_action_verifying))
                } else {
                    val verifyIcon = if (model.sha256Verified) {
                        Icons.Outlined.Verified
                    } else {
                        Icons.Outlined.VerifiedUser
                    }
                    Icon(
                        imageVector = verifyIcon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(text = stringResource(R.string.library_action_verify))
                }
            }
            if (!model.isLocalImport && model.status != InstalledModelStatus.READY) {
                OutlinedButton(
                    onClick = onRedownload,
                    enabled = !isOffline,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("library_redownload_${model.id}"),
                ) {
                    Icon(
                        imageVector = if (isOffline) Icons.Outlined.CloudOff else Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = stringResource(
                            if (isOffline) {
                                R.string.library_offline_redownload_disabled
                            } else {
                                R.string.library_action_redownload
                            },
                        ),
                    )
                }
            }
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("library_settings_${model.id}"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = stringResource(R.string.library_action_model_settings),
                )
            }
            IconButton(
                onClick = onRequestDelete,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("library_delete_${model.id}"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.library_action_delete),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun DeleteModelConfirmDialog(model: InstalledModel, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.library_delete_dialog_title)) },
        text = {
            Text(
                text = stringResource(
                    R.string.library_delete_dialog_body,
                    model.displayName,
                    ByteFormatter.formatBytes(model.totalSizeBytes),
                ),
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("library_delete_confirm_button"),
            ) {
                Text(text = stringResource(R.string.library_delete_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("library_delete_cancel_button"),
            ) {
                Text(text = stringResource(R.string.library_delete_cancel))
            }
        },
    )
}

@Preview(name = "Library Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "Library Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Preview(name = "Library Large Font", fontScale = 2.0f, showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun LibraryScreenPreview() {
    val models = listOf(
        InstalledModel(
            id = "m1",
            modelId = "bartowski/Llama-3.2-3B",
            repoId = "bartowski/Llama-3.2-3B",
            fileGroupId = "g1",
            displayName = "Llama-3.2-3B-Q4_K_M.gguf",
            quantization = "Q4_K_M",
            localPath = "/data/models/llama.gguf",
            totalSizeBytes = 2_010_000_000L,
            installedAtMillis = 1000L,
            verifiedAtMillis = 1000L,
            status = InstalledModelStatus.READY,
            isDefault = true,
            sha256Verified = true,
            isLocalImport = false,
        ),
        InstalledModel(
            id = "m2",
            modelId = "local_1",
            repoId = "local/import",
            fileGroupId = "local_1",
            displayName = "custom-model-Q4_0.gguf",
            quantization = "Q4_0",
            localPath = "/data/models/local/custom.gguf",
            totalSizeBytes = 900_000_000L,
            installedAtMillis = 2000L,
            verifiedAtMillis = 2000L,
            status = InstalledModelStatus.READY,
            isDefault = false,
            sha256Verified = false,
            isLocalImport = true,
        ),
    )
    CairnTheme(themeMode = ThemeMode.DARK) {
        LibraryScreen(
            uiState = LibraryUiState(
                isLoading = false,
                models = models,
                activeDownloadsCount = 1,
            ),
            onEvent = {},
            onOpenExplore = {},
            onOpenDownloads = {},
            onOpenStorage = {},
            onRequestImportGguf = {},
        )
    }
}
