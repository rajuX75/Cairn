package com.cairn.feature.library

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import com.cairn.core.ui.components.CompatibilityBadge
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.ChatTemplatePreset
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.KvCacheType
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.model.ThemeMode

@Composable
fun ModelSettingsRoute(
    installedModelId: String,
    onNavigateBack: () -> Unit,
    onOpenModelLoading: (String) -> Unit,
    viewModel: ModelSettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(installedModelId) {
        viewModel.initialize(installedModelId)
    }
    ModelSettingsScreen(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onNavigateBack = onNavigateBack,
        onSaveAndLoad = {
            viewModel.onEvent(
                ModelSettingsEvent.SaveAndLoad {
                    onOpenModelLoading(installedModelId)
                },
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSettingsScreen(
    uiState: ModelSettingsUiState,
    onEvent: (ModelSettingsEvent) -> Unit,
    onNavigateBack: () -> Unit,
    onSaveAndLoad: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("model_settings_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("model_settings_back"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.model_settings_back_cd),
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.model_settings_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                actions = {
                    TextButton(
                        onClick = { onEvent(ModelSettingsEvent.ResetDefaults) },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("model_settings_reset_button"),
                    ) {
                        Text(text = stringResource(R.string.model_settings_reset_cta))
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
                        message = stringResource(R.string.model_settings_loading),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                uiState.error != null && uiState.model == null -> {
                    CairnErrorState(
                        error = uiState.error,
                        modifier = Modifier.padding(20.dp),
                    )
                }
                else -> {
                    ModelSettingsContent(
                        uiState = uiState,
                        onEvent = onEvent,
                        onSaveAndLoad = onSaveAndLoad,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelSettingsContent(
    uiState: ModelSettingsUiState,
    onEvent: (ModelSettingsEvent) -> Unit,
    onSaveAndLoad: () -> Unit,
) {
    val config = uiState.config
    val ext = CairnThemeTokens.extendedColors
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .testTag("model_settings_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        uiState.model?.let { model ->
            item(key = "header") {
                PreflightSummaryCard(model = model, preflight = uiState.preflight)
            }
        }

        if (uiState.savedBannerVisible) {
            item(key = "saved_banner") {
                CairnCard(modifier = Modifier.testTag("model_settings_saved_banner")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.model_settings_saved_banner),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.offlineReady,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { onEvent(ModelSettingsEvent.DismissBanner) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text(text = stringResource(com.cairn.core.ui.R.string.action_dismiss))
                        }
                    }
                }
            }
        }

        item(key = "threads") {
            StepperSettingCard(
                title = stringResource(R.string.model_settings_threads_title),
                subtitle = stringResource(R.string.model_settings_threads_subtitle, 2, uiState.detectedCores),
                valueText = config.threadCount.toString(),
                decreaseCd = stringResource(R.string.model_settings_decrease_threads_cd),
                increaseCd = stringResource(R.string.model_settings_increase_threads_cd),
                canDecrease = config.threadCount > 1,
                canIncrease = config.threadCount < 16,
                decreaseTag = "threads_decrease",
                increaseTag = "threads_increase",
                onDecrease = { onEvent(ModelSettingsEvent.SetThreads(config.threadCount - 1)) },
                onIncrease = { onEvent(ModelSettingsEvent.SetThreads(config.threadCount + 1)) },
            )
        }

        item(key = "context") {
            CairnCard {
                Text(
                    text = stringResource(R.string.model_settings_context_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.model_settings_context_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ModelInferenceConfig.SUPPORTED_CONTEXT_LENGTHS.forEach { ctx ->
                        FilterChip(
                            selected = config.defaultContextLength == ctx,
                            onClick = { onEvent(ModelSettingsEvent.SetContextLength(ctx)) },
                            label = { Text(text = ctx.toString(), style = CairnMonoStyle) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("context_chip_$ctx"),
                        )
                    }
                }
            }
        }

        item(key = "kv_cache") {
            CairnCard {
                Text(
                    text = stringResource(R.string.model_settings_kv_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.model_settings_kv_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KvCacheType.entries.forEach { kv ->
                        FilterChip(
                            selected = config.kvCacheType == kv,
                            onClick = { onEvent(ModelSettingsEvent.SetKvCacheType(kv)) },
                            label = { Text(text = kv.label, style = CairnMonoStyle) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("kv_chip_${kv.name}"),
                        )
                    }
                }
            }
        }

        item(key = "mmap_prefix") {
            CairnCard {
                SwitchSettingRow(
                    title = stringResource(R.string.model_settings_mmap_title),
                    subtitle = stringResource(R.string.model_settings_mmap_subtitle),
                    checked = config.useMmap,
                    tag = "switch_mmap",
                    onCheckedChange = { onEvent(ModelSettingsEvent.SetUseMmap(it)) },
                )
                Spacer(modifier = Modifier.height(12.dp))
                SwitchSettingRow(
                    title = stringResource(R.string.model_settings_prefix_cache_title),
                    subtitle = stringResource(R.string.model_settings_prefix_cache_subtitle),
                    checked = config.reuseKvPrefixCache,
                    tag = "switch_prefix_cache",
                    onCheckedChange = { onEvent(ModelSettingsEvent.SetReusePrefix(it)) },
                )
            }
        }

        item(key = "gpu") {
            CairnCard {
                SwitchSettingRow(
                    title = stringResource(R.string.model_settings_gpu_title),
                    subtitle = stringResource(R.string.model_settings_gpu_subtitle),
                    checked = config.experimentalGpuEnabled,
                    tag = "switch_experimental_gpu",
                    onCheckedChange = { onEvent(ModelSettingsEvent.SetExperimentalGpu(it)) },
                )
                if (config.experimentalGpuEnabled) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.model_settings_gpu_layers_label),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { onEvent(ModelSettingsEvent.SetGpuLayers(config.gpuLayers - 4)) },
                                enabled = config.gpuLayers > 0,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Remove,
                                    contentDescription = stringResource(R.string.model_settings_decrease_layers_cd),
                                )
                            }
                            Text(
                                text = config.gpuLayers.toString(),
                                style = CairnMonoStyle,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                            IconButton(
                                onClick = { onEvent(ModelSettingsEvent.SetGpuLayers(config.gpuLayers + 4)) },
                                enabled = config.gpuLayers < 99,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = stringResource(R.string.model_settings_increase_layers_cd),
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "template") {
            CairnCard {
                Text(
                    text = stringResource(R.string.model_settings_template_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.model_settings_template_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChatTemplatePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = config.fallbackTemplate == preset,
                            onClick = { onEvent(ModelSettingsEvent.SetTemplatePreset(preset)) },
                            label = { Text(text = preset.displayLabel) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("template_chip_${preset.name}"),
                        )
                    }
                }
            }
        }

        val warnings = uiState.preflight?.warnings.orEmpty()
        if (warnings.isNotEmpty()) {
            item(key = "warnings") {
                CairnCard(modifier = Modifier.testTag("model_settings_warnings_card")) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = ext.warning,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.model_settings_warnings_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = ext.warning,
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    warnings.forEach { warning ->
                        Text(
                            text = "• $warning",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "actions") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { onEvent(ModelSettingsEvent.SaveOnly) },
                    enabled = !uiState.isSaving,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("model_settings_save_button"),
                ) {
                    Text(text = stringResource(R.string.model_settings_save_cta))
                }
                Button(
                    onClick = onSaveAndLoad,
                    enabled = !uiState.isSaving && uiState.preflight?.isBlocked != true,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("model_settings_save_load_button"),
                ) {
                    Text(text = stringResource(R.string.model_settings_save_load_cta))
                }
            }
        }
    }
}

@Composable
private fun PreflightSummaryCard(model: InstalledModel, preflight: InferencePreflightResult?) {
    CairnCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = model.displayName,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            preflight?.let { CompatibilityBadge(label = it.label) }
        }
        if (preflight != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.model_settings_ram_estimate_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(
                    R.string.model_settings_ram_estimate_detail,
                    ByteFormatter.formatBytes(preflight.estimatedRamBytes),
                    ByteFormatter.formatBytes(preflight.estimatedKvCacheBytes),
                    ByteFormatter.formatBytes(preflight.usableRamBudgetBytes),
                ),
                style = CairnMonoStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            preflight.suggestion?.let { suggestion ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = suggestion,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StepperSettingCard(
    title: String,
    subtitle: String,
    valueText: String,
    decreaseCd: String,
    increaseCd: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    decreaseTag: String,
    increaseTag: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    CairnCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onDecrease,
                    enabled = canDecrease,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag(decreaseTag),
                ) {
                    Icon(imageVector = Icons.Outlined.Remove, contentDescription = decreaseCd)
                }
                Text(
                    text = valueText,
                    style = CairnMonoStyle,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                IconButton(
                    onClick = onIncrease,
                    enabled = canIncrease,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag(increaseTag),
                ) {
                    Icon(imageVector = Icons.Outlined.Add, contentDescription = increaseCd)
                }
            }
        }
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Preview(name = "Model Settings Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "Model Settings Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Preview(name = "Model Settings Large Font", fontScale = 2.0f, showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun ModelSettingsPreview() {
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
        ModelSettingsScreen(
            uiState = ModelSettingsUiState(
                isLoading = false,
                model = sampleModel,
                config = ModelInferenceConfig(),
                preflight = InferencePreflightResult(
                    label = CompatibilityLabel.GOOD,
                    estimatedRamBytes = 2_700_000_000L,
                    estimatedKvCacheBytes = 256_000_000L,
                    usableRamBudgetBytes = 4_200_000_000L,
                    effectiveContextLength = 4096,
                    recommendedConfig = ModelInferenceConfig(),
                    isBlocked = false,
                    requiresRiskConfirmation = false,
                    showLimitedWarning = false,
                    warnings = listOf("Tight headroom if 8K context is selected."),
                    suggestion = null,
                ),
            ),
            onEvent = {},
            onNavigateBack = {},
            onSaveAndLoad = {},
        )
    }
}
