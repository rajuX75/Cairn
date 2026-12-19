package com.cairn.feature.library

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.core.common.ByteFormatter
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.components.CairnEmptyState
import com.cairn.core.ui.components.CairnErrorState
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.components.CairnMetricRow
import com.cairn.core.ui.components.CairnSectionHeader
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.StorageBreakdown
import com.cairn.domain.model.StorageModelEntry
import com.cairn.domain.model.ThemeMode

@Composable
fun StorageRoute(onNavigateBack: () -> Unit, viewModel: StorageViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    StorageScreen(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onNavigateBack = onNavigateBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageScreen(
    uiState: StorageUiState,
    onEvent: (StorageEvent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("storage_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.storage_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("storage_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.storage_back_cd),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onEvent(StorageEvent.Refresh) },
                        modifier = Modifier.testTag("storage_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.storage_title),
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
                uiState.isLoading && uiState.breakdown == null -> {
                    CairnLoadingState(
                        message = stringResource(R.string.storage_loading),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                uiState.error != null && uiState.breakdown == null -> {
                    CairnErrorState(
                        error = uiState.error,
                        onRetry = { onEvent(StorageEvent.Refresh) },
                        modifier = Modifier.padding(20.dp),
                    )
                }

                uiState.breakdown != null -> {
                    StorageBreakdownContent(
                        uiState = uiState,
                        breakdown = uiState.breakdown,
                        onEvent = onEvent,
                    )
                }
            }
        }
    }
}

@Composable
private fun StorageBreakdownContent(
    uiState: StorageUiState,
    breakdown: StorageBreakdown,
    onEvent: (StorageEvent) -> Unit,
) {
    val usedFraction = if (breakdown.totalDeviceBytes > 0L) {
        (
            (breakdown.totalDeviceBytes - breakdown.freeDeviceBytes).toFloat() /
                breakdown.totalDeviceBytes.toFloat()
            ).coerceIn(0f, 1f)
    } else {
        0f
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .testTag("storage_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        uiState.reclaimedBytesNotice?.let { bytes ->
            item(key = "reclaimed_notice") {
                CairnCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = CairnThemeTokens.extendedColors.offlineReady,
                        )
                        Text(
                            text = stringResource(R.string.storage_reclaimed_message, ByteFormatter.formatBytes(bytes)),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        item(key = "overview_card") {
            CairnCard {
                Text(
                    text = stringResource(R.string.storage_device_card_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(10.dp))
                CairnMetricRow(
                    label = stringResource(R.string.storage_device_total_label),
                    value = ByteFormatter.formatBytes(breakdown.totalDeviceBytes),
                )
                CairnMetricRow(
                    label = stringResource(R.string.storage_device_free_label),
                    value = ByteFormatter.formatBytes(breakdown.freeDeviceBytes),
                )
                CairnMetricRow(
                    label = stringResource(R.string.storage_installed_total_label),
                    value = ByteFormatter.formatBytes(breakdown.installedModelsBytes),
                )
                CairnMetricRow(
                    label = stringResource(R.string.storage_active_cache_label),
                    value = ByteFormatter.formatBytes(breakdown.activeDownloadCacheBytes),
                )
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { usedFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                )
            }
        }

        item(key = "cleanup_card") {
            CairnCard(modifier = Modifier.testTag("storage_cleanup_card")) {
                Text(
                    text = stringResource(R.string.storage_orphan_card_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(10.dp))
                CairnMetricRow(
                    label = stringResource(R.string.storage_orphan_count_label),
                    value = "${breakdown.orphanedPartFilesCount} (${ByteFormatter.formatBytes(
                        breakdown.orphanedPartBytes,
                    )})",
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (breakdown.orphanedPartFilesCount == 0 && breakdown.orphanedPartBytes == 0L) {
                    CairnEmptyState(
                        title = stringResource(R.string.storage_nothing_to_clean_title),
                        description = stringResource(R.string.storage_nothing_to_clean_body),
                        icon = Icons.Outlined.CleaningServices,
                    )
                } else {
                    Button(
                        onClick = { onEvent(StorageEvent.CleanOrphans) },
                        enabled = !uiState.isCleaning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("storage_clean_orphans_button"),
                    ) {
                        if (uiState.isCleaning) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.CleaningServices,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(text = stringResource(R.string.storage_clean_orphans_cta))
                        }
                    }
                }
            }
        }

        item(key = "models_section_header") {
            CairnSectionHeader(title = stringResource(R.string.storage_models_section_title))
        }

        if (breakdown.installedModels.isEmpty()) {
            item(key = "models_empty") {
                CairnCard {
                    Text(
                        text = stringResource(R.string.storage_models_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(items = breakdown.installedModels, key = { it.installedModelId }) { entry ->
                CairnCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            val sub = listOfNotNull(
                                entry.quantization,
                                if (entry.isLocalImport) stringResource(R.string.library_badge_unverified) else null,
                            ).joinToString(" • ")
                            if (sub.isNotEmpty()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (entry.isLocalImport) {
                                        CairnThemeTokens.extendedColors.warning
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        Text(
                            text = ByteFormatter.formatBytes(entry.sizeBytes),
                            style = CairnMonoStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Storage Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "Storage Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Preview(name = "Storage Large Font", fontScale = 2.0f, showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun StorageScreenPreview() {
    CairnTheme(themeMode = ThemeMode.DARK) {
        StorageScreen(
            uiState = StorageUiState(
                isLoading = false,
                breakdown = StorageBreakdown(
                    totalDeviceBytes = 128_000_000_000L,
                    freeDeviceBytes = 42_000_000_000L,
                    installedModelsBytes = 2_400_000_000L,
                    activeDownloadCacheBytes = 450_000_000L,
                    orphanedPartBytes = 120_000_000L,
                    orphanedPartFilesCount = 2,
                    installedModels = listOf(
                        StorageModelEntry("m1", "Llama-3.2-3B-Q4_K_M.gguf", "Q4_K_M", 2_400_000_000L, false),
                    ),
                ),
            ),
            onEvent = {},
            onNavigateBack = {},
        )
    }
}
