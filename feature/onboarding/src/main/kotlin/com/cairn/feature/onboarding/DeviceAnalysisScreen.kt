package com.cairn.feature.onboarding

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.WarningAmber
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.core.common.ByteFormatter
import com.cairn.core.ui.R as UiR
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.components.CairnErrorState
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.components.CairnMetricRow
import com.cairn.core.ui.components.CompatibilityBadge
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.DeviceProbeStatus
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.DeviceTier

@Composable
fun DeviceAnalysisRoute(
    isOnboardingFlow: Boolean,
    onContinue: () -> Unit,
    onNavigateBack: (() -> Unit)? = null,
    viewModel: DeviceAnalysisViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val latestOnContinue by rememberUpdatedState(onContinue)

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                DeviceAnalysisEffect.ProceedAfterOnboarding -> latestOnContinue()
            }
        }
    }

    DeviceAnalysisScreen(
        uiState = uiState,
        isOnboardingFlow = isOnboardingFlow,
        onRefresh = { viewModel.onEvent(DeviceAnalysisEvent.Refresh) },
        onContinue = {
            if (isOnboardingFlow) {
                viewModel.onEvent(DeviceAnalysisEvent.CompleteOnboarding)
            } else {
                onContinue()
            }
        },
        onNavigateBack = onNavigateBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceAnalysisScreen(
    uiState: DeviceAnalysisUiState,
    isOnboardingFlow: Boolean,
    onRefresh: () -> Unit,
    onContinue: () -> Unit,
    onNavigateBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("device_analysis_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.device_analysis_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = stringResource(R.string.device_analysis_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier.testTag("device_analysis_back"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.device_analysis_back_cd),
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("device_analysis_refresh"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.device_analysis_rerun),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            if (uiState is DeviceAnalysisUiState.Success) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    tonalElevation = 2.dp,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Button(
                            onClick = onContinue,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 560.dp)
                                .defaultMinSize(minHeight = 52.dp)
                                .testTag("device_analysis_continue"),
                        ) {
                            Text(
                                text = stringResource(
                                    if (isOnboardingFlow) {
                                        R.string.device_analysis_continue
                                    } else {
                                        R.string.device_analysis_done
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            when (uiState) {
                DeviceAnalysisUiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CairnLoadingState(
                            message = stringResource(R.string.device_analysis_loading),
                        )
                    }
                }

                is DeviceAnalysisUiState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CairnErrorState(
                            error = uiState.error,
                            onRetry = onRefresh,
                        )
                        if (isOnboardingFlow) {
                            OutlinedButton(
                                onClick = onContinue,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("device_analysis_continue_anyway"),
                            ) {
                                Text(text = stringResource(R.string.device_analysis_continue_anyway))
                            }
                        }
                    }
                }

                is DeviceAnalysisUiState.Success -> {
                    DeviceProfileContent(
                        profile = uiState.profile,
                        isRefreshing = uiState.isRefreshing,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceProfileContent(profile: DeviceProfile, isRefreshing: Boolean) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 640.dp)
            .testTag("device_analysis_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (isRefreshing) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        item {
            CapabilityTierCard(profile = profile)
        }

        if (profile.probeStatus == DeviceProbeStatus.PARTIAL) {
            item {
                PartialProbeBanner()
            }
        }

        item {
            MemoryCard(profile = profile)
        }

        item {
            StorageCard(profile = profile)
        }

        item {
            ProcessorCard(profile = profile)
        }

        item {
            BackendsAndThermalCard(profile = profile)
        }

        item {
            Text(
                text = stringResource(UiR.string.compat_estimate_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun CapabilityTierCard(profile: DeviceProfile) {
    val (tierTitleRes, tierSummaryRes, compatBadge) = when (profile.tier) {
        DeviceTier.ENTRY -> Triple(
            R.string.device_tier_entry,
            R.string.device_tier_entry_summary,
            if (profile.supportsArm64) CompatibilityLabel.LIMITED else CompatibilityLabel.UNSUPPORTED,
        )
        DeviceTier.MID -> Triple(
            R.string.device_tier_mid,
            R.string.device_tier_mid_summary,
            CompatibilityLabel.GOOD,
        )
        DeviceTier.HIGH -> Triple(
            R.string.device_tier_high,
            R.string.device_tier_high_summary,
            CompatibilityLabel.EXCELLENT,
        )
    }

    CairnCard(modifier = Modifier.testTag("device_tier_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.device_tier_card_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CompatibilityBadge(label = compatBadge)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(tierTitleRes),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(tierSummaryRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(12.dp))
        CairnMetricRow(
            label = stringResource(R.string.device_tier_recommended_label),
            value = profile.recommendedParameterRange,
        )
    }
}

@Composable
private fun PartialProbeBanner() {
    val ext = CairnThemeTokens.extendedColors
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = ext.warningContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = ext.warning,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.device_partial_probe_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun MemoryCard(profile: DeviceProfile) {
    val usedFraction = if (profile.totalRamBytes > 0L) {
        ((profile.totalRamBytes - profile.availableRamBytes).toFloat() / profile.totalRamBytes.toFloat())
            .coerceIn(0f, 1f)
    } else {
        0f
    }

    CairnCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Memory,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.device_section_memory),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        LinearProgressIndicator(
            progress = { usedFraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        CairnMetricRow(
            label = stringResource(R.string.device_metric_available_ram),
            value = ByteFormatter.formatBytes(profile.availableRamBytes),
        )
        CairnMetricRow(
            label = stringResource(R.string.device_metric_total_ram),
            value = ByteFormatter.formatBytes(profile.totalRamBytes),
        )
        CairnMetricRow(
            label = stringResource(R.string.device_metric_memory_pressure),
            value = stringResource(
                if (profile.lowMemory) R.string.device_pressure_low else R.string.device_pressure_normal,
            ),
        )
    }
}

@Composable
private fun StorageCard(profile: DeviceProfile) {
    val usedFraction = if (profile.totalStorageBytes > 0L) {
        ((profile.totalStorageBytes - profile.freeStorageBytes).toFloat() / profile.totalStorageBytes.toFloat())
            .coerceIn(0f, 1f)
    } else {
        0f
    }

    CairnCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Storage,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.device_section_storage),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        LinearProgressIndicator(
            progress = { usedFraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp),
            color = MaterialTheme.colorScheme.secondary,
        )
        Spacer(modifier = Modifier.height(12.dp))
        CairnMetricRow(
            label = stringResource(R.string.device_metric_free_storage),
            value = ByteFormatter.formatBytes(profile.freeStorageBytes),
        )
        CairnMetricRow(
            label = stringResource(R.string.device_metric_total_storage),
            value = ByteFormatter.formatBytes(profile.totalStorageBytes),
        )
    }
}

@Composable
private fun ProcessorCard(profile: DeviceProfile) {
    val extensions = buildList {
        if (profile.cpuFeatures.hasNeon) add("NEON")
        if (profile.cpuFeatures.hasDotProd) add("dotprod")
        if (profile.cpuFeatures.hasI8mm) add("i8mm")
        if (profile.cpuFeatures.hasFp16) add("FP16")
    }.ifEmpty { listOf("Standard") }

    CairnCard(modifier = Modifier.testTag("device_processor_card")) {
        Text(
            text = stringResource(R.string.device_section_cpu),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(10.dp))
        CairnMetricRow(
            label = stringResource(R.string.device_metric_device),
            value = "${profile.manufacturer} ${profile.modelName}".trim(),
        )
        CairnMetricRow(
            label = stringResource(R.string.device_metric_android),
            value = "Android ${profile.androidVersion} (API ${profile.sdkInt})",
        )
        CairnMetricRow(
            label = stringResource(R.string.device_metric_soc),
            value = profile.socModel.ifBlank { "Unknown" },
        )
        CairnMetricRow(
            label = stringResource(R.string.device_metric_cores),
            value = "${profile.cpuFeatures.coreCount}",
        )
        CairnMetricRow(
            label = stringResource(R.string.device_metric_abi),
            value = profile.supportedAbis.joinToString(", ").ifBlank { "Unknown" },
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.device_metric_cpu_ext),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))
        WrappingRow(
            horizontalSpacing = 8.dp,
            verticalSpacing = 8.dp,
        ) {
            extensions.forEach { flag ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = flag,
                        style = CairnMonoStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WrappingRow(
    horizontalSpacing: Dp,
    verticalSpacing: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(
        content = content,
        modifier = modifier,
    ) { measurables, constraints ->
        val hGap = horizontalSpacing.roundToPx()
        val vGap = verticalSpacing.roundToPx()
        val maxWidth = constraints.maxWidth
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val rows = mutableListOf<List<Placeable>>()
        var currentRow = mutableListOf<Placeable>()
        var currentRowWidth = 0

        for (measurable in measurables) {
            val placeable = measurable.measure(childConstraints)
            val neededWidth = if (currentRow.isEmpty()) {
                placeable.width
            } else {
                currentRowWidth + hGap + placeable.width
            }
            if (currentRow.isNotEmpty() && neededWidth > maxWidth) {
                rows.add(currentRow)
                currentRow = mutableListOf(placeable)
                currentRowWidth = placeable.width
            } else {
                currentRow.add(placeable)
                currentRowWidth = neededWidth
            }
        }
        if (currentRow.isNotEmpty()) {
            rows.add(currentRow)
        }

        val rowHeights = rows.map { row -> row.maxOfOrNull { it.height } ?: 0 }
        val totalHeight = if (rowHeights.isEmpty()) {
            0
        } else {
            rowHeights.sum() + vGap * (rowHeights.size - 1)
        }
        val layoutWidth = if (constraints.hasBoundedWidth) {
            maxWidth
        } else {
            rows.maxOfOrNull { row ->
                row.sumOf { it.width } + hGap * (row.size - 1).coerceAtLeast(0)
            } ?: 0
        }

        layout(
            width = layoutWidth.coerceIn(constraints.minWidth, constraints.maxWidth),
            height = totalHeight.coerceIn(constraints.minHeight, constraints.maxHeight),
        ) {
            var y = 0
            rows.forEachIndexed { rowIndex, row ->
                var x = 0
                row.forEach { placeable ->
                    placeable.placeRelative(x = x, y = y)
                    x += placeable.width + hGap
                }
                y += rowHeights[rowIndex] + vGap
            }
        }
    }
}

@Composable
private fun BackendsAndThermalCard(profile: DeviceProfile) {
    CairnCard(modifier = Modifier.testTag("device_backends_card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Thermostat,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.device_section_backends),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        CairnMetricRow(
            label = stringResource(R.string.device_metric_cpu_backend),
            value = stringResource(R.string.device_value_available),
        )
        CairnMetricRow(
            label = stringResource(R.string.device_metric_vulkan),
            value = if (profile.backends.vulkanAvailable) {
                profile.backends.vulkanVersion?.let { "v$it (off)" }
                    ?: stringResource(R.string.device_value_experimental_off)
            } else {
                stringResource(R.string.device_value_unavailable)
            },
        )
        CairnMetricRow(
            label = stringResource(R.string.device_metric_nnapi),
            value = stringResource(
                if (profile.backends.nnapiAvailable) {
                    R.string.device_value_available
                } else {
                    R.string.device_value_unavailable
                },
            ),
        )
        CairnMetricRow(
            label = stringResource(R.string.device_metric_thermal),
            value = profile.thermalLevel.name.lowercase().replaceFirstChar { it.uppercase() },
        )
    }
}
