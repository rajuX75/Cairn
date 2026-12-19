package com.cairn.feature.chat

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.cairn.core.ui.components.CairnErrorState
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.components.CairnMetricRow
import com.cairn.core.ui.components.CompatibilityBadge
import com.cairn.core.ui.components.ModelStatusChip
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.error.AppError
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.model.ThemeMode

@Composable
fun ModelLoadingRoute(
    installedModelId: String,
    onNavigateBack: () -> Unit,
    onOpenModelSettings: (String) -> Unit,
    onOpenExplore: () -> Unit,
    viewModel: ModelLoadingViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(installedModelId) {
        viewModel.initialize(installedModelId)
    }
    ModelLoadingScreen(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onNavigateBack = onNavigateBack,
        onOpenModelSettings = { onOpenModelSettings(installedModelId) },
        onOpenExplore = onOpenExplore,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelLoadingScreen(
    uiState: ModelLoadingUiState,
    onEvent: (ModelLoadingEvent) -> Unit,
    onNavigateBack: () -> Unit,
    onOpenModelSettings: () -> Unit,
    onOpenExplore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("model_loading_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("model_loading_back"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.model_loading_back_cd),
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.model_loading_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                actions = {
                    IconButton(
                        onClick = onOpenModelSettings,
                        modifier = Modifier.testTag("model_loading_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.model_loading_settings_cd),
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
            if (uiState.isInitializing) {
                CairnLoadingState(modifier = Modifier.align(Alignment.Center))
            } else {
                ModelLoadingContent(
                    uiState = uiState,
                    onEvent = onEvent,
                    onOpenModelSettings = onOpenModelSettings,
                    onOpenExplore = onOpenExplore,
                )
            }
        }
    }

    if (uiState.pendingRiskConfirmation) {
        RiskLoadConfirmDialog(
            modelName = uiState.model?.displayName.orEmpty(),
            preflight = uiState.preflight,
            onProceed = { onEvent(ModelLoadingEvent.LoadRequested(allowNotRecommended = true)) },
            onAdjustSettings = {
                onEvent(ModelLoadingEvent.DismissRiskDialog)
                onOpenModelSettings()
            },
        )
    }
}

@Composable
private fun ModelLoadingContent(
    uiState: ModelLoadingUiState,
    onEvent: (ModelLoadingEvent) -> Unit,
    onOpenModelSettings: () -> Unit,
    onOpenExplore: () -> Unit,
) {
    val runtime = uiState.runtimeStatus
    val ext = CairnThemeTokens.extendedColors
    val displayError = uiState.localError ?: runtime.lastError
    val isThisModelActive = uiState.model != null && runtime.loadedModelId == uiState.model.id

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .testTag("model_loading_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "status_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModelStatusChip(
                    status = runtime.activeModelStatus,
                    modelName = uiState.model?.displayName ?: runtime.loadedModelName,
                )
                uiState.preflight?.let { CompatibilityBadge(label = it.label) }
            }
        }

        runtime.thermalWarning?.let { warning ->
            item(key = "thermal_warning") {
                CairnCard(modifier = Modifier.testTag("model_loading_thermal_warning")) {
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
                            text = warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.warning,
                        )
                    }
                }
            }
        }

        uiState.preflight?.let { preflight ->
            item(key = "memory_estimate") {
                MemoryEstimateCard(model = uiState.model, preflight = preflight)
            }
            if (preflight.batteryThrottled) {
                item(key = "battery_throttle_warning") {
                    CairnCard(modifier = Modifier.testTag("model_loading_battery_throttle_card")) {
                        Text(
                            text = stringResource(
                                R.string.model_loading_battery_throttle_notice,
                                preflight.effectiveThreadCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.warning,
                        )
                    }
                }
            }
            if (preflight.showLimitedWarning) {
                item(key = "limited_warning") {
                    CairnCard(modifier = Modifier.testTag("model_loading_limited_warning")) {
                        Text(
                            text = stringResource(R.string.model_loading_limited_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.warning,
                        )
                    }
                }
            }
        }

        if (runtime.state == InferenceLifecycleState.LOADING) {
            item(key = "loading_progress") {
                LoadingProgressCard(
                    fraction = runtime.loadProgressFraction,
                    stage = runtime.loadStageMessage,
                    onCancel = { onEvent(ModelLoadingEvent.CancelOrUnload) },
                )
            }
        }

        if (displayError != null) {
            item(key = "error_recovery") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CairnErrorState(
                        error = displayError,
                        onRetry = { onEvent(ModelLoadingEvent.LoadRequested(allowNotRecommended = false)) },
                    )
                    RecoverySuggestionsCard(
                        suggestion = uiState.preflight?.suggestion,
                        onRetryReducedContext = { onEvent(ModelLoadingEvent.RetryWithReducedContext) },
                        onOpenModelSettings = onOpenModelSettings,
                        onOpenExplore = onOpenExplore,
                    )
                }
            }
        }

        val isReadyOrGenerating = isThisModelActive &&
            (
                runtime.state == InferenceLifecycleState.READY ||
                    runtime.state == InferenceLifecycleState.GENERATING ||
                    runtime.state == InferenceLifecycleState.STOPPING
                )
        if (isReadyOrGenerating) {
            item(key = "runtime_ready_details") {
                RuntimeReadySummaryCard(
                    runtime = runtime,
                    isGenerating = runtime.state == InferenceLifecycleState.GENERATING ||
                        runtime.state == InferenceLifecycleState.STOPPING,
                    isRunningBenchmark = uiState.isRunningBenchmark,
                    onRunBenchmark = { onEvent(ModelLoadingEvent.RunQuickBenchmark) },
                    onUnload = { onEvent(ModelLoadingEvent.CancelOrUnload) },
                )
            }
            item(key = "sandbox") {
                RuntimePromptSandboxCard(
                    uiState = uiState,
                    isGenerating = runtime.state == InferenceLifecycleState.GENERATING ||
                        runtime.state == InferenceLifecycleState.STOPPING,
                    onEvent = onEvent,
                )
            }
        } else if (
            displayError == null &&
            runtime.state != InferenceLifecycleState.LOADING &&
            uiState.preflight?.isBlocked != true
        ) {
            item(key = "start_load_button") {
                Button(
                    onClick = { onEvent(ModelLoadingEvent.LoadRequested(allowNotRecommended = false)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("model_loading_start_button"),
                ) {
                    Text(text = stringResource(R.string.model_loading_start_cta))
                }
            }
        }

        if (uiState.recentBenchmarks.isNotEmpty() || uiState.lastBenchmarkOutcome != null) {
            item(key = "benchmarks") {
                CairnCard(modifier = Modifier.testTag("model_loading_benchmarks_card")) {
                    Text(
                        text = stringResource(R.string.model_loading_benchmark_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    uiState.lastBenchmarkOutcome?.let { outcome ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(
                                if (outcome.meetsTtftTarget) {
                                    R.string.model_loading_benchmark_ttft_ok
                                } else {
                                    R.string.model_loading_benchmark_ttft_slow
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (outcome.meetsTtftTarget) ext.offlineReady else ext.warning,
                            modifier = Modifier.testTag("model_loading_benchmark_target_status"),
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    uiState.recentBenchmarks.forEach { entry ->
                        CairnMetricRow(
                            label = "${entry.contextLen} ctx",
                            value = stringResource(
                                R.string.model_loading_speed_value,
                                entry.tokensPerSec,
                                entry.ttftMs,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryEstimateCard(model: InstalledModel?, preflight: InferencePreflightResult) {
    CairnCard(modifier = Modifier.testTag("model_loading_memory_card")) {
        model?.let {
            Text(text = it.displayName, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(4.dp))
        }
        Text(
            text = stringResource(R.string.model_loading_memory_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(
                R.string.model_loading_memory_detail,
                ByteFormatter.formatBytes(preflight.estimatedRamBytes),
                ByteFormatter.formatBytes(preflight.estimatedKvCacheBytes),
                preflight.effectiveContextLength,
                ByteFormatter.formatBytes(preflight.usableRamBudgetBytes),
            ),
            style = CairnMonoStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LoadingProgressCard(fraction: Float, stage: String?, onCancel: () -> Unit) {
    CairnCard(modifier = Modifier.testTag("model_loading_progress_card")) {
        Text(
            text = stage ?: stringResource(R.string.model_loading_stage_default),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(modifier = Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("model_loading_cancel_button"),
        ) {
            Text(text = stringResource(R.string.model_loading_cancel_cta))
        }
    }
}

@Composable
private fun RecoverySuggestionsCard(
    suggestion: String?,
    onRetryReducedContext: () -> Unit,
    onOpenModelSettings: () -> Unit,
    onOpenExplore: () -> Unit,
) {
    CairnCard(modifier = Modifier.testTag("model_loading_recovery_card")) {
        Text(
            text = stringResource(R.string.model_loading_recovery_title),
            style = MaterialTheme.typography.titleSmall,
        )
        suggestion?.let {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onRetryReducedContext,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("model_loading_retry_reduced_button"),
            ) {
                Text(text = stringResource(R.string.model_loading_retry_reduced_cta))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onOpenModelSettings,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("model_loading_recovery_settings"),
                ) {
                    Text(text = stringResource(R.string.model_loading_open_settings_cta))
                }
                OutlinedButton(
                    onClick = onOpenExplore,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("model_loading_recovery_explore"),
                ) {
                    Text(text = stringResource(R.string.model_loading_explore_smaller_cta))
                }
            }
        }
    }
}

@Composable
private fun RuntimeReadySummaryCard(
    runtime: InferenceRuntimeStatus,
    isGenerating: Boolean,
    isRunningBenchmark: Boolean,
    onRunBenchmark: () -> Unit,
    onUnload: () -> Unit,
) {
    val ext = CairnThemeTokens.extendedColors
    CairnCard(modifier = Modifier.testTag("model_loading_ready_card")) {
        Text(
            text = stringResource(R.string.model_loading_ready_title),
            style = MaterialTheme.typography.titleSmall,
            color = ext.offlineReady,
        )
        Spacer(modifier = Modifier.height(8.dp))
        CairnMetricRow(label = stringResource(R.string.model_loading_backend_row), value = runtime.backendInfo)
        CairnMetricRow(
            label = stringResource(R.string.model_loading_kv_row),
            value = "${runtime.kvCacheType.label} • ${runtime.activeContextLength}",
        )
        CairnMetricRow(
            label = stringResource(R.string.model_loading_template_row),
            value = runtime.activeTemplatePreset.displayLabel,
        )
        if (runtime.lastTokensPerSecond > 0.0) {
            CairnMetricRow(
                label = stringResource(R.string.model_loading_speed_row),
                value = stringResource(
                    R.string.model_loading_speed_value,
                    runtime.lastTokensPerSecond,
                    runtime.lastTimeToFirstTokenMs,
                ),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onRunBenchmark,
                enabled = !isGenerating && !isRunningBenchmark,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("model_loading_run_benchmark_button"),
            ) {
                Text(
                    text = stringResource(
                        if (isRunningBenchmark) {
                            R.string.model_loading_running_benchmark
                        } else {
                            R.string.model_loading_run_benchmark_cta
                        },
                    ),
                )
            }
            OutlinedButton(
                onClick = onUnload,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("model_loading_unload_button"),
            ) {
                Text(text = stringResource(R.string.model_loading_unload_cta))
            }
        }
    }
}

@Composable
private fun RuntimePromptSandboxCard(
    uiState: ModelLoadingUiState,
    isGenerating: Boolean,
    onEvent: (ModelLoadingEvent) -> Unit,
) {
    CairnCard(modifier = Modifier.testTag("model_loading_sandbox_card")) {
        Text(
            text = stringResource(R.string.model_loading_sandbox_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.model_loading_sandbox_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = uiState.promptInput,
            onValueChange = { onEvent(ModelLoadingEvent.UpdatePrompt(it)) },
            label = { Text(text = stringResource(R.string.model_loading_prompt_label)) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("model_loading_prompt_input"),
            maxLines = 4,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isGenerating) {
                Button(
                    onClick = { onEvent(ModelLoadingEvent.StopGeneration) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("model_loading_stop_button"),
                ) {
                    Icon(imageVector = Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(text = stringResource(R.string.model_loading_stop_cta))
                }
            } else {
                Button(
                    onClick = { onEvent(ModelLoadingEvent.GenerateSampleTurn) },
                    enabled = uiState.promptInput.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("model_loading_generate_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(text = stringResource(R.string.model_loading_send_cta))
                }
            }
        }

        if (uiState.truncatedTurnCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.model_loading_truncation_notice, uiState.truncatedTurnCount),
                style = MaterialTheme.typography.bodySmall,
                color = CairnThemeTokens.extendedColors.warning,
            )
        }
        if (uiState.sharedPrefixChars > 0) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.model_loading_prefix_cache_notice, uiState.sharedPrefixChars / 4),
                style = CairnMonoStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (uiState.outputText.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.model_loading_output_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = uiState.outputText,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("model_loading_output_text"),
            )
        }
    }
}

@Composable
private fun RiskLoadConfirmDialog(
    modelName: String,
    preflight: InferencePreflightResult?,
    onProceed: () -> Unit,
    onAdjustSettings: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onAdjustSettings,
        title = { Text(text = stringResource(R.string.model_loading_confirm_title)) },
        text = {
            Text(
                text = stringResource(
                    R.string.model_loading_confirm_body,
                    modelName,
                    ByteFormatter.formatBytes(preflight?.estimatedRamBytes ?: 0L),
                    ByteFormatter.formatBytes(preflight?.usableRamBudgetBytes ?: 0L),
                ),
            )
        },
        confirmButton = {
            Button(
                onClick = onProceed,
                modifier = Modifier.testTag("risk_load_confirm_button"),
            ) {
                Text(text = stringResource(R.string.model_loading_confirm_proceed))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onAdjustSettings,
                modifier = Modifier.testTag("risk_load_adjust_button"),
            ) {
                Text(text = stringResource(R.string.model_loading_confirm_cancel))
            }
        },
    )
}

@Preview(name = "Model Loading Error Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "Model Loading Ready Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Preview(name = "Model Loading Large Font", fontScale = 2.0f, showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun ModelLoadingScreenPreview() {
    val sampleModel = InstalledModel(
        id = "m1",
        modelId = "bartowski/Llama-3.2-3B",
        repoId = "bartowski/Llama-3.2-3B",
        fileGroupId = "g1",
        displayName = "Llama-3.2-3B-Q4_K_M.gguf",
        quantization = "Q4_K_M",
        localPath = "/data/models/llama.gguf",
        totalSizeBytes = 2_010_000_000L,
        installedAtMillis = 1000L,
        status = InstalledModelStatus.READY,
        isDefault = true,
    )
    CairnTheme(themeMode = ThemeMode.DARK) {
        ModelLoadingScreen(
            uiState = ModelLoadingUiState(
                isInitializing = false,
                model = sampleModel,
                preflight = InferencePreflightResult(
                    label = CompatibilityLabel.LIMITED,
                    estimatedRamBytes = 3_100_000_000L,
                    estimatedKvCacheBytes = 256_000_000L,
                    usableRamBudgetBytes = 3_400_000_000L,
                    effectiveContextLength = 2048,
                    recommendedConfig = ModelInferenceConfig(),
                    isBlocked = false,
                    requiresRiskConfirmation = false,
                    showLimitedWarning = true,
                    warnings = emptyList(),
                    suggestion = "Reduce context to 1024 if memory is tight.",
                ),
                runtimeStatus = InferenceRuntimeStatus(
                    state = InferenceLifecycleState.ERROR,
                    loadedModelId = "m1",
                    loadedModelName = "Llama-3.2-3B-Q4_K_M.gguf",
                    lastError = AppError.OutOfMemory(3_100_000_000L, 2_800_000_000L),
                ),
            ),
            onEvent = {},
            onNavigateBack = {},
            onOpenModelSettings = {},
            onOpenExplore = {},
        )
    }
}
