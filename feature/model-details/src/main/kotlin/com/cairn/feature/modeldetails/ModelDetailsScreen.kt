package com.cairn.feature.modeldetails

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.core.common.ByteFormatter
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.components.CairnEmptyState
import com.cairn.core.ui.components.CairnErrorState
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.components.CairnMetricRow
import com.cairn.core.ui.components.CompatibilityBadge
import com.cairn.core.ui.components.LiquidGlassSegmentItem
import com.cairn.core.ui.components.LiquidGlassSegmentedTabs
import com.cairn.core.ui.components.OfflineModeSheet
import com.cairn.core.ui.components.OfflineNoticeBanner
import com.cairn.core.ui.components.OfflineStatusChip
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.error.AppError
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.DownloadState
import com.cairn.domain.model.GgufFileGroup
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.LicenseCategory
import com.cairn.domain.model.LicenseNotice
import com.cairn.domain.model.ModelDetail
import com.cairn.domain.model.TokenStatus

@Composable
fun ModelDetailsRoute(
    repoId: String,
    onNavigateBack: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    viewModel: ModelDetailsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(repoId) {
        viewModel.onEvent(ModelDetailsEvent.Load(repoId = repoId, forceRefresh = false))
    }

    val context = LocalContext.current
    var pendingPermissionAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        pendingPermissionAction?.invoke()
        pendingPermissionAction = null
    }

    val runWithNotificationPermissionCheck: (() -> Unit) -> Unit = { action ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingPermissionAction = action
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    val openInBrowser: (String) -> Unit = { targetRepoId ->
        val safeUri = Uri.parse("https://huggingface.co/$targetRepoId")
        val intent = Intent(Intent.ACTION_VIEW, safeUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    ModelDetailsScreen(
        uiState = uiState,
        onEvent = { event ->
            when (event) {
                is ModelDetailsEvent.RequestDownload ->
                    runWithNotificationPermissionCheck { viewModel.onEvent(event) }
                ModelDetailsEvent.ConfirmPendingDownload ->
                    runWithNotificationPermissionCheck { viewModel.onEvent(event) }
                else -> viewModel.onEvent(event)
            }
        },
        onNavigateBack = onNavigateBack,
        onOpenOnHuggingFace = { openInBrowser(repoId) },
        onOpenDownloads = onOpenDownloads,
        onOpenLibrary = onOpenLibrary,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelDetailsScreen(
    uiState: ModelDetailsUiState,
    onEvent: (ModelDetailsEvent) -> Unit,
    onNavigateBack: () -> Unit,
    onOpenOnHuggingFace: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showOfflineSheet by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("model_details_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = uiState.detail?.summary?.name
                            ?: uiState.repoId.substringAfter('/', uiState.repoId)
                                .ifBlank { stringResource(R.string.model_details_title) },
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("model_details_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.model_details_back_cd),
                        )
                    }
                },
                actions = {
                    if (uiState.isOffline) {
                        OfflineStatusChip(
                            isOffline = true,
                            onClick = { showOfflineSheet = true },
                        )
                    }
                    IconButton(
                        onClick = { onEvent(ModelDetailsEvent.Load(uiState.repoId, forceRefresh = true)) },
                        enabled = !uiState.isOffline,
                        modifier = Modifier.testTag("model_details_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.model_details_refresh_cd),
                        )
                    }
                    IconButton(
                        onClick = onOpenOnHuggingFace,
                        enabled = !uiState.isOffline,
                        modifier = Modifier.testTag("model_details_open_hf_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = stringResource(R.string.model_details_open_hf_cd),
                        )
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
                uiState.isLoading && uiState.detail == null -> {
                    CairnLoadingState(
                        message = stringResource(R.string.model_details_loading),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                uiState.error != null && uiState.detail == null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 640.dp)
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (uiState.error is AppError.Gated) {
                            GatedAccessCard(
                                tokenStatus = uiState.tokenStatus,
                                isOffline = uiState.isOffline,
                                onOpenOnHuggingFace = onOpenOnHuggingFace,
                                onConfigureToken = { onEvent(ModelDetailsEvent.OpenTokenDialog) },
                            )
                        } else {
                            CairnErrorState(
                                error = uiState.error,
                                onRetry = { onEvent(ModelDetailsEvent.Load(uiState.repoId, forceRefresh = true)) },
                            )
                        }
                    }
                }
                uiState.detail != null -> {
                    ModelDetailsContent(
                        detail = uiState.detail,
                        selectedTab = uiState.selectedTab,
                        tokenStatus = uiState.tokenStatus,
                        inspectingGroupIds = uiState.inspectingGroupIds,
                        headerInspectError = uiState.headerInspectError,
                        downloadError = uiState.downloadError,
                        downloadsByGroupId = uiState.downloadsByGroupId,
                        installedByGroupId = uiState.installedByGroupId,
                        isOffline = uiState.isOffline,
                        onShowOfflineSheet = { showOfflineSheet = true },
                        onEvent = onEvent,
                        onOpenOnHuggingFace = onOpenOnHuggingFace,
                        onOpenDownloads = onOpenDownloads,
                        onOpenLibrary = onOpenLibrary,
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

    if (uiState.showTokenDialog) {
        HuggingFaceTokenDialog(
            isSaving = uiState.isSavingToken,
            error = uiState.tokenError,
            onDismiss = { onEvent(ModelDetailsEvent.DismissTokenDialog) },
            onSave = { raw -> onEvent(ModelDetailsEvent.SaveToken(raw)) },
        )
    }

    val confirmation = uiState.pendingConfirmation
    val detail = uiState.detail
    if (confirmation != null && detail != null) {
        DownloadConfirmationDialog(
            confirmation = confirmation,
            licenseNotice = detail.licenseNotice,
            onConfirm = { onEvent(ModelDetailsEvent.ConfirmPendingDownload) },
            onDismiss = { onEvent(ModelDetailsEvent.DismissPendingDownload) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelDetailsContent(
    detail: ModelDetail,
    selectedTab: ModelDetailsTab,
    tokenStatus: TokenStatus,
    inspectingGroupIds: Set<String>,
    headerInspectError: AppError?,
    downloadError: AppError?,
    downloadsByGroupId: Map<String, DownloadGroupSummary>,
    installedByGroupId: Map<String, InstalledModel>,
    isOffline: Boolean,
    onShowOfflineSheet: () -> Unit,
    onEvent: (ModelDetailsEvent) -> Unit,
    onOpenOnHuggingFace: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val recommendedGroup = detail.fileGroups.firstOrNull { it.groupId == detail.recommendedGroupId }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .testTag("model_details_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (isOffline || detail.fromCache) {
            item {
                OfflineNoticeBanner(
                    message = stringResource(
                        if (isOffline) R.string.model_details_offline_banner else R.string.model_details_cached_banner,
                    ),
                    modifier = Modifier.testTag("model_details_offline_banner"),
                    onInfoClick = onShowOfflineSheet,
                )
            }
        }

        item {
            CairnCard {
                Text(
                    text = detail.summary.repoId,
                    style = CairnMonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                CairnMetricRow(
                    label = stringResource(R.string.model_details_revision_label),
                    value = detail.defaultRevision.take(12),
                )
                CairnMetricRow(
                    label = stringResource(R.string.model_details_arch_label),
                    value = detail.architecture ?: stringResource(R.string.model_details_unknown),
                )
                CairnMetricRow(
                    label = stringResource(R.string.model_details_context_label),
                    value = detail.contextLength?.let { "$it tok" } ?: stringResource(R.string.model_details_unknown),
                )
            }
        }

        if (detail.gatedAccessRequired) {
            item {
                GatedAccessCard(
                    tokenStatus = tokenStatus,
                    isOffline = isOffline,
                    onOpenOnHuggingFace = onOpenOnHuggingFace,
                    onConfigureToken = { onEvent(ModelDetailsEvent.OpenTokenDialog) },
                )
            }
        }

        item {
            LicenseCard(notice = detail.licenseNotice)
        }

        if (recommendedGroup != null) {
            item {
                RecommendedVariantCard(group = recommendedGroup)
            }
        }

        item {
            LiquidGlassSegmentedTabs(
                items = listOf(
                    LiquidGlassSegmentItem(
                        label = stringResource(R.string.model_details_tab_files),
                        testTag = "model_details_tab_files",
                    ),
                    LiquidGlassSegmentItem(
                        label = stringResource(R.string.model_details_tab_card),
                        testTag = "model_details_tab_card",
                    ),
                ),
                selectedIndex = selectedTab.ordinal,
                onItemSelected = { index ->
                    onEvent(ModelDetailsEvent.SelectTab(ModelDetailsTab.entries[index]))
                },
            )
        }

        if (selectedTab == ModelDetailsTab.FILES) {
            if (downloadError != null) {
                item {
                    CairnErrorState(
                        error = downloadError,
                        onRetry = { onEvent(ModelDetailsEvent.DismissDownloadError) },
                    )
                }
            }
            if (headerInspectError != null) {
                item {
                    CairnErrorState(error = headerInspectError)
                }
            }
            if (detail.fileGroups.isEmpty()) {
                item {
                    CairnEmptyState(
                        title = stringResource(R.string.model_details_no_gguf_title),
                        description = stringResource(R.string.model_details_no_gguf_body),
                        icon = Icons.Outlined.Description,
                    )
                }
            } else {
                items(items = detail.fileGroups, key = { it.groupId }) { group ->
                    GgufFileGroupCard(
                        group = group,
                        isInspecting = group.groupId in inspectingGroupIds,
                        isOffline = isOffline,
                        downloadSummary = downloadsByGroupId[group.groupId],
                        installedModel = installedByGroupId[group.groupId],
                        onInspectHeader = { onEvent(ModelDetailsEvent.InspectFileHeader(group.groupId)) },
                        onRequestDownload = { onEvent(ModelDetailsEvent.RequestDownload(group.groupId)) },
                        onPauseDownload = { onEvent(ModelDetailsEvent.PauseDownload(group.groupId)) },
                        onResumeDownload = { onEvent(ModelDetailsEvent.ResumeDownload(group.groupId)) },
                        onRetryDownload = { onEvent(ModelDetailsEvent.RetryDownload(group.groupId)) },
                        onCancelDownload = { onEvent(ModelDetailsEvent.CancelDownload(group.groupId)) },
                        onOpenDownloads = onOpenDownloads,
                        onOpenLibrary = onOpenLibrary,
                    )
                }
                if (detail.excludedFileCount > 0) {
                    item {
                        Text(
                            text = stringResource(R.string.model_details_excluded_note, detail.excludedFileCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        } else {
            item {
                CairnCard {
                    Text(
                        text = stringResource(R.string.model_details_card_sanitized_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (detail.readmeBlocks.isEmpty()) {
                        CairnEmptyState(
                            title = stringResource(R.string.model_details_card_empty_title),
                            description = stringResource(R.string.model_details_card_empty_body),
                            icon = Icons.Outlined.Description,
                        )
                    } else {
                        SanitizedMarkdownView(blocks = detail.readmeBlocks)
                        if (detail.readmeTruncated) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.model_details_card_truncated_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = CairnThemeTokens.extendedColors.warning,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LicenseCard(notice: LicenseNotice) {
    val badgeColor = when (notice.category) {
        LicenseCategory.PERMISSIVE -> CairnThemeTokens.extendedColors.offlineReadyContainer
        LicenseCategory.RESTRICTED_COMMUNITY, LicenseCategory.NON_COMMERCIAL ->
            CairnThemeTokens.extendedColors.warningContainer
        LicenseCategory.UNKNOWN -> MaterialTheme.colorScheme.surfaceVariant
    }
    val badgeContent = when (notice.category) {
        LicenseCategory.PERMISSIVE -> CairnThemeTokens.extendedColors.offlineReady
        LicenseCategory.RESTRICTED_COMMUNITY, LicenseCategory.NON_COMMERCIAL ->
            CairnThemeTokens.extendedColors.warning
        LicenseCategory.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    CairnCard(modifier = Modifier.testTag("model_details_license_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Gavel,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.model_details_license_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Surface(shape = RoundedCornerShape(999.dp), color = badgeColor) {
                Text(
                    text = notice.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeContent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = notice.summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GatedAccessCard(
    tokenStatus: TokenStatus,
    isOffline: Boolean,
    onOpenOnHuggingFace: () -> Unit,
    onConfigureToken: () -> Unit,
) {
    CairnCard(modifier = Modifier.testTag("model_details_gated_card")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                tint = CairnThemeTokens.extendedColors.warning,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.model_details_gated_title),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.model_details_gated_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (tokenStatus.isConfigured) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(
                    R.string.model_details_gated_token_saved,
                    tokenStatus.username ?: "Hugging Face",
                ),
                style = MaterialTheme.typography.labelMedium,
                color = CairnThemeTokens.extendedColors.offlineReady,
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onConfigureToken,
                enabled = !isOffline,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("model_details_configure_token_button"),
            ) {
                Icon(
                    imageVector = if (isOffline) Icons.Outlined.CloudOff else Icons.Outlined.Key,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = stringResource(
                        if (isOffline) {
                            R.string.model_details_offline_token_disabled
                        } else {
                            R.string.model_details_gated_configure_token
                        },
                    ),
                )
            }
            OutlinedButton(
                onClick = onOpenOnHuggingFace,
                enabled = !isOffline,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("model_details_open_terms_button"),
            ) {
                Text(text = stringResource(R.string.model_details_gated_open_browser))
            }
        }
    }
}

@Composable
private fun RecommendedVariantCard(group: GgufFileGroup) {
    CairnCard(modifier = Modifier.testTag("model_details_recommended_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.StarOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.model_details_recommended_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            group.compatibility?.label?.let { CompatibilityBadge(label = it) }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = group.displayName,
            style = CairnMonoStyle,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${group.quantization ?: "GGUF"} • ${ByteFormatter.formatBytes(group.totalSizeBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GgufFileGroupCard(
    group: GgufFileGroup,
    isInspecting: Boolean,
    isOffline: Boolean,
    downloadSummary: DownloadGroupSummary?,
    installedModel: InstalledModel?,
    onInspectHeader: () -> Unit,
    onRequestDownload: () -> Unit,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    onRetryDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    CairnCard(modifier = Modifier.testTag("gguf_group_card_${group.displayName}")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                group.quantization?.let { quant ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = quant,
                            style = CairnMonoStyle,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                if (group.isRecommended) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = CairnThemeTokens.extendedColors.offlineReadyContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.model_details_recommended_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = CairnThemeTokens.extendedColors.offlineReady,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            group.compatibility?.label?.let { label ->
                CompatibilityBadge(label = label)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = group.displayName,
            style = CairnMonoStyle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = ByteFormatter.formatBytes(group.totalSizeBytes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (group.shardCount > 1) {
                Text(
                    text = stringResource(R.string.model_details_file_shards_format, group.shardCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!group.isComplete) {
                Text(
                    text = stringResource(R.string.model_details_file_incomplete),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        group.compatibility?.let { compat ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(
                    R.string.model_details_file_ram_estimate,
                    ByteFormatter.formatBytes(compat.estimatedRamBytes),
                ) + " • " + stringResource(
                    R.string.model_details_file_storage_req,
                    ByteFormatter.formatBytes(compat.requiredStorageBytes),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            compat.reasons.firstOrNull()?.let { reason ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            compat.warnings.forEach { warning ->
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "• $warning",
                    style = MaterialTheme.typography.bodySmall,
                    color = CairnThemeTokens.extendedColors.warning,
                )
            }
        }

        group.headerInfo?.let { header ->
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Verified,
                    contentDescription = null,
                    tint = CairnThemeTokens.extendedColors.offlineReady,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(
                        R.string.model_details_header_verified,
                        header.formatVersion,
                        header.architecture ?: "?",
                        header.contextLength?.toString() ?: "?",
                        header.blockCount?.toString() ?: "?",
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = CairnThemeTokens.extendedColors.offlineReady,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onInspectHeader,
            enabled = !isOffline && !isInspecting && group.files.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("inspect_header_${group.displayName}"),
        ) {
            if (isInspecting) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.size(8.dp))
                Text(text = stringResource(R.string.model_details_inspecting_header))
            } else {
                Icon(
                    imageVector = if (isOffline) Icons.Outlined.CloudOff else Icons.Outlined.Search,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = stringResource(
                        if (isOffline) {
                            R.string.model_details_offline_inspect_disabled
                        } else {
                            R.string.model_details_inspect_header
                        },
                    ),
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        GroupTransferActionSection(
            group = group,
            isOffline = isOffline,
            downloadSummary = downloadSummary,
            installedModel = installedModel,
            onRequestDownload = onRequestDownload,
            onPauseDownload = onPauseDownload,
            onResumeDownload = onResumeDownload,
            onRetryDownload = onRetryDownload,
            onCancelDownload = onCancelDownload,
            onOpenDownloads = onOpenDownloads,
            onOpenLibrary = onOpenLibrary,
        )
    }
}

@Composable
private fun GroupTransferActionSection(
    group: GgufFileGroup,
    isOffline: Boolean,
    downloadSummary: DownloadGroupSummary?,
    installedModel: InstalledModel?,
    onRequestDownload: () -> Unit,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    onRetryDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    when {
        installedModel != null && installedModel.status == InstalledModelStatus.READY -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = CairnThemeTokens.extendedColors.offlineReadyContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DownloadDone,
                            contentDescription = null,
                            tint = CairnThemeTokens.extendedColors.offlineReady,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.model_details_downloaded_badge),
                            style = MaterialTheme.typography.labelMedium,
                            color = CairnThemeTokens.extendedColors.offlineReady,
                        )
                    }
                }
                Button(
                    onClick = onOpenLibrary,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("open_library_${group.displayName}"),
                ) {
                    Text(text = stringResource(R.string.model_details_open_library))
                }
            }
        }

        downloadSummary != null && downloadSummary.aggregateState != DownloadState.CANCELLED -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearProgressIndicator(
                    progress = { downloadSummary.progressFraction },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val pct = (downloadSummary.progressFraction * 100f).toInt().coerceIn(0, 100)
                    Text(
                        text = "${ByteFormatter.formatBytes(downloadSummary.bytesDownloaded)} / " +
                            "${ByteFormatter.formatBytes(downloadSummary.bytesTotal)} ($pct%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (downloadSummary.speedBytesPerSec > 0L) {
                        Text(
                            text = "${ByteFormatter.formatSpeed(downloadSummary.speedBytesPerSec)} • " +
                                ByteFormatter.formatEta(downloadSummary.etaSeconds),
                            style = CairnMonoStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (downloadSummary.aggregateState) {
                        DownloadState.QUEUED, DownloadState.PREPARING, DownloadState.DOWNLOADING -> {
                            OutlinedButton(
                                onClick = onPauseDownload,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("pause_download_${group.displayName}"),
                            ) {
                                Icon(Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(text = stringResource(R.string.model_details_pause))
                            }
                            TextButton(
                                onClick = onCancelDownload,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(text = stringResource(R.string.model_details_cancel))
                            }
                        }
                        DownloadState.PAUSED -> {
                            Button(
                                onClick = onResumeDownload,
                                enabled = !isOffline,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("resume_download_${group.displayName}"),
                            ) {
                                Icon(
                                    imageVector = if (isOffline) {
                                        Icons.Outlined.CloudOff
                                    } else {
                                        Icons.Outlined.PlayArrow
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(text = stringResource(R.string.model_details_resume))
                            }
                            TextButton(
                                onClick = onCancelDownload,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(text = stringResource(R.string.model_details_cancel))
                            }
                        }
                        DownloadState.FAILED -> {
                            Button(
                                onClick = onRetryDownload,
                                enabled = !isOffline,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("retry_download_${group.displayName}"),
                            ) {
                                Text(text = stringResource(R.string.model_details_retry))
                            }
                            TextButton(
                                onClick = onCancelDownload,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(text = stringResource(R.string.model_details_cancel))
                            }
                        }
                        DownloadState.COMPLETED -> {
                            Button(
                                onClick = onOpenLibrary,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(text = stringResource(R.string.model_details_open_library))
                            }
                        }
                        DownloadState.VERIFYING, DownloadState.CANCELLED -> Unit
                    }
                    TextButton(
                        onClick = onOpenDownloads,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("open_downloads_${group.displayName}"),
                    ) {
                        Text(text = stringResource(R.string.model_details_open_downloads))
                    }
                }
            }
        }

        else -> {
            val isUnsupported = group.compatibility?.label == CompatibilityLabel.UNSUPPORTED
            val enabled = !isOffline && group.isComplete && !isUnsupported
            Button(
                onClick = onRequestDownload,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("download_group_${group.displayName}"),
            ) {
                Icon(
                    imageVector = if (isOffline && !isUnsupported) {
                        Icons.Outlined.CloudOff
                    } else {
                        Icons.Outlined.CloudDownload
                    },
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = when {
                        isUnsupported -> stringResource(R.string.model_details_download_unsupported)
                        isOffline -> stringResource(R.string.model_details_offline_download_disabled)
                        else -> stringResource(
                            R.string.model_details_download_cta,
                            ByteFormatter.formatBytes(group.totalSizeBytes),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun DownloadConfirmationDialog(
    confirmation: PendingDownloadConfirmation,
    licenseNotice: LicenseNotice,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.model_details_confirm_download_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = confirmation.group.displayName,
                    style = CairnMonoStyle,
                )
                if (confirmation.needsLicenseAck) {
                    Text(
                        text = stringResource(
                            R.string.model_details_confirm_license_body,
                            licenseNotice.displayName,
                            licenseNotice.summary,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (confirmation.needsLowCompatAck) {
                    Text(
                        text = stringResource(
                            R.string.model_details_confirm_compat_body,
                            confirmation.group.compatibility?.label?.name ?: "LIMITED",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = CairnThemeTokens.extendedColors.warning,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_download_dialog_start"),
            ) {
                Text(text = stringResource(R.string.model_details_confirm_download_action))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("confirm_download_dialog_cancel"),
            ) {
                Text(text = stringResource(R.string.model_details_confirm_download_cancel))
            }
        },
    )
}

@Composable
private fun HuggingFaceTokenDialog(
    isSaving: Boolean,
    error: AppError?,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var tokenInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text(text = stringResource(R.string.model_details_token_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.model_details_token_dialog_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text(text = stringResource(R.string.model_details_token_input_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = !isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hf_token_dialog_input"),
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
                modifier = Modifier.testTag("hf_token_dialog_save"),
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(text = stringResource(R.string.model_details_token_save))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSaving,
                modifier = Modifier.testTag("hf_token_dialog_cancel"),
            ) {
                Text(text = stringResource(R.string.model_details_token_cancel))
            }
        },
    )
}
