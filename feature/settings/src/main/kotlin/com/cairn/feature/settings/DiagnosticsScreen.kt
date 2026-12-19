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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.core.common.ByteFormatter
import com.cairn.core.ui.R as UiR
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.components.CairnErrorState
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.components.CairnMetricRow
import com.cairn.core.ui.components.OfflineStatusChip
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.BatteryTelemetry
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.CalibrationSummary
import com.cairn.domain.model.CrashReport
import com.cairn.domain.model.CrashSource
import com.cairn.domain.model.MemorySnapshot
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.ThermalLevel

@Composable
fun DiagnosticsRoute(onNavigateBack: () -> Unit, viewModel: DiagnosticsViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current

    LaunchedEffect(uiState.redactedBundleForCopy) {
        val bundle = uiState.redactedBundleForCopy ?: return@LaunchedEffect
        clipboard.setClipEntry(
            androidx.compose.ui.platform.ClipEntry(
                android.content.ClipData.newPlainText("Cairn Diagnostics", bundle),
            ),
        )
        viewModel.onEvent(DiagnosticsEvent.ConsumeCopiedBundle)
    }

    DiagnosticsScreen(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onNavigateBack = onNavigateBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    uiState: DiagnosticsUiState,
    onEvent: (DiagnosticsEvent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("diagnostics_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.diagnostics_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("diagnostics_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.diagnostics_back_cd),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onEvent(DiagnosticsEvent.Refresh) },
                        modifier = Modifier.testTag("diagnostics_refresh_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.diagnostics_refresh_cd),
                        )
                    }
                    OfflineStatusChip(isOffline = uiState.isOffline, onClick = {})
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
            if (uiState.isLoading) {
                CairnLoadingState(modifier = Modifier.align(Alignment.Center))
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 680.dp)
                        .testTag("diagnostics_list"),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    uiState.notice?.let { notice ->
                        item(key = "diagnostics_notice") {
                            DiagnosticsNoticeCard(
                                notice = notice,
                                onDismiss = { onEvent(DiagnosticsEvent.DismissNotice) },
                            )
                        }
                    }
                    uiState.error?.let { err ->
                        item(key = "diagnostics_error") {
                            CairnErrorState(
                                error = err,
                                onRetry = { onEvent(DiagnosticsEvent.DismissNotice) },
                            )
                        }
                    }
                    item(key = "diagnostics_memory") {
                        MemoryFootprintCard(
                            memory = uiState.memory,
                            isTrimming = uiState.isTrimming,
                            onTrim = { onEvent(DiagnosticsEvent.TrimCaches) },
                        )
                    }
                    item(key = "diagnostics_battery") {
                        BatteryThermalGuardCard(
                            battery = uiState.battery,
                            throttleEnabled = uiState.batteryThrottleEnabled,
                        )
                    }
                    item(key = "diagnostics_benchmarks") {
                        CalibrationAndBenchmarksCard(
                            calibration = uiState.calibration,
                            benchmarks = uiState.benchmarks,
                            onClearBenchmarks = { onEvent(DiagnosticsEvent.ClearBenchmarks) },
                        )
                    }
                    item(key = "diagnostics_crashes") {
                        LocalCrashLogCard(
                            reports = uiState.crashReports,
                            onCopyBundle = { onEvent(DiagnosticsEvent.PrepareDiagnosticBundle) },
                            onClearCrashes = { onEvent(DiagnosticsEvent.ClearCrashLogs) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsNoticeCard(notice: DiagnosticsNotice, onDismiss: () -> Unit) {
    val ext = CairnThemeTokens.extendedColors
    val msgRes = when (notice) {
        DiagnosticsNotice.MEMORY_TRIMMED -> R.string.diagnostics_memory_trim_done
        DiagnosticsNotice.BUNDLE_COPIED -> R.string.diagnostics_bundle_copied_notice
    }
    CairnCard(modifier = Modifier.testTag("diagnostics_notice_banner")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(imageVector = Icons.Outlined.CheckCircle, contentDescription = null, tint = ext.offlineReady)
            Text(
                text = stringResource(msgRes),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text(text = stringResource(UiR.string.action_dismiss))
            }
        }
    }
}

@Composable
private fun MemoryFootprintCard(memory: MemorySnapshot, isTrimming: Boolean, onTrim: () -> Unit) {
    val ext = CairnThemeTokens.extendedColors
    val withinTarget = !memory.exceedsIdleTarget
    CairnCard(modifier = Modifier.testTag("diagnostics_memory_card")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Memory,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(text = stringResource(R.string.diagnostics_memory_title), style = MaterialTheme.typography.titleMedium)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(
                if (withinTarget) R.string.diagnostics_memory_target_ok else R.string.diagnostics_memory_target_high,
            ),
            style = MaterialTheme.typography.labelLarge,
            color = if (withinTarget) ext.offlineReady else ext.warning,
            modifier = Modifier.testTag("diagnostics_memory_target_status"),
        )
        Spacer(modifier = Modifier.height(8.dp))
        CairnMetricRow(
            label = stringResource(R.string.diagnostics_memory_app_row),
            value = ByteFormatter.formatBytes(memory.estimatedAppFootprintBytes),
        )
        CairnMetricRow(
            label = stringResource(R.string.diagnostics_memory_jvm_row),
            value = "${ByteFormatter.formatBytes(memory.appJvmUsedBytes)} / ${ByteFormatter.formatBytes(
                memory.appJvmMaxBytes,
            )}",
        )
        CairnMetricRow(
            label = stringResource(R.string.diagnostics_memory_native_row),
            value = ByteFormatter.formatBytes(memory.nativeHeapAllocatedBytes),
        )
        CairnMetricRow(
            label = stringResource(R.string.diagnostics_memory_avail_row),
            value = ByteFormatter.formatBytes(memory.systemAvailableRamBytes),
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onTrim,
            enabled = !isTrimming,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("diagnostics_trim_button"),
        ) {
            Icon(
                imageVector = Icons.Outlined.CleaningServices,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(text = stringResource(R.string.diagnostics_memory_trim_cta))
        }
    }
}

@Composable
private fun BatteryThermalGuardCard(battery: BatteryTelemetry, throttleEnabled: Boolean) {
    val ext = CairnThemeTokens.extendedColors
    val guardActive = throttleEnabled && battery.shouldThrottle
    CairnCard(modifier = Modifier.testTag("diagnostics_battery_card")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.BatteryChargingFull,
                contentDescription = null,
                tint = if (guardActive) ext.warning else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.diagnostics_battery_title),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        val chargeLabel = stringResource(
            if (battery.isCharging) R.string.diagnostics_battery_charging else R.string.diagnostics_battery_discharging,
        )
        CairnMetricRow(
            label = stringResource(R.string.diagnostics_battery_level_row),
            value = "${battery.levelPercent}% ($chargeLabel)",
        )
        CairnMetricRow(
            label = stringResource(R.string.diagnostics_battery_saver_row),
            value = stringResource(if (battery.isPowerSaveMode) R.string.diagnostics_on else R.string.diagnostics_off),
        )
        CairnMetricRow(
            label = stringResource(R.string.diagnostics_battery_thermal_row),
            value = battery.thermalLevel.name,
        )
        CairnMetricRow(
            label = stringResource(R.string.diagnostics_battery_guard_row),
            value = stringResource(
                when {
                    !throttleEnabled -> R.string.diagnostics_off
                    guardActive -> R.string.diagnostics_on
                    else -> R.string.diagnostics_standby
                },
            ),
        )
    }
}

@Composable
private fun CalibrationAndBenchmarksCard(
    calibration: CalibrationSummary,
    benchmarks: List<BenchmarkSummary>,
    onClearBenchmarks: () -> Unit,
) {
    val ext = CairnThemeTokens.extendedColors
    CairnCard(modifier = Modifier.testTag("diagnostics_benchmarks_card")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Speed,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.diagnostics_benchmarks_title),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(
                R.string.diagnostics_calibration_badge,
                calibration.matrixCasesMatched,
                calibration.matrixCasesTotal,
                calibration.agreementPercent,
            ),
            style = MaterialTheme.typography.labelLarge,
            color = if (calibration.agreementPercent >= 90) ext.offlineReady else ext.warning,
            modifier = Modifier.testTag("diagnostics_calibration_badge"),
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (benchmarks.isEmpty()) {
            Text(
                text = stringResource(R.string.diagnostics_benchmarks_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("diagnostics_benchmarks_empty"),
            )
        } else {
            CairnMetricRow(
                label = stringResource(R.string.diagnostics_avg_speed_row),
                value = "%.1f tok/s (%d runs)".format(calibration.averageTokensPerSec, calibration.totalRuns),
            )
            CairnMetricRow(
                label = stringResource(R.string.diagnostics_median_ttft_row),
                value = "${calibration.medianTtftMs} ms",
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            benchmarks.take(6).forEach { entry ->
                CairnMetricRow(
                    label = "${entry.deviceFingerprint} • ${entry.contextLen}",
                    value = stringResource(
                        R.string.diagnostics_benchmark_row_value,
                        entry.tokensPerSec,
                        entry.ttftMs,
                    ),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onClearBenchmarks,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("diagnostics_clear_benchmarks_button"),
            ) {
                Text(text = stringResource(R.string.diagnostics_clear_benchmarks_cta))
            }
        }
    }
}

@Composable
private fun LocalCrashLogCard(reports: List<CrashReport>, onCopyBundle: () -> Unit, onClearCrashes: () -> Unit) {
    CairnCard(modifier = Modifier.testTag("diagnostics_crashes_card")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.BugReport,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.diagnostics_crashes_title),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.diagnostics_crashes_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        if (reports.isEmpty()) {
            Text(
                text = stringResource(R.string.diagnostics_crashes_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("diagnostics_crashes_empty"),
            )
        } else {
            reports.forEachIndexed { index, report ->
                if (index > 0) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "[${report.source.name}] ${report.summary}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = report.sanitizedTrace.take(220),
                        style = CairnMonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = onCopyBundle,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("diagnostics_copy_bundle_button"),
        ) {
            Icon(imageVector = Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(8.dp))
            Text(text = stringResource(R.string.diagnostics_copy_bundle_cta))
        }
        if (reports.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onClearCrashes,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("diagnostics_clear_crashes_button"),
            ) {
                Text(text = stringResource(R.string.diagnostics_clear_crashes_cta))
            }
        }
    }
}

@Preview(name = "Diagnostics Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "Diagnostics Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Preview(name = "Diagnostics Large Font", fontScale = 2.0f, showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun DiagnosticsScreenPreview() {
    CairnTheme(themeMode = ThemeMode.DARK) {
        DiagnosticsScreen(
            uiState = DiagnosticsUiState(
                memory = MemorySnapshot(
                    appJvmUsedBytes = 46L * 1024L * 1024L,
                    appJvmMaxBytes = 512L * 1024L * 1024L,
                    nativeHeapAllocatedBytes = 12L * 1024L * 1024L,
                    systemAvailableRamBytes = 4_800_000_000L,
                ),
                battery = BatteryTelemetry(
                    levelPercent = 72,
                    isCharging = false,
                    isPowerSaveMode = false,
                    thermalLevel = ThermalLevel.NONE,
                ),
                calibration = CalibrationSummary(
                    totalRuns = 1,
                    averageTokensPerSec = 14.5,
                    medianTtftMs = 980L,
                    meetsTtftTarget = true,
                    matrixCasesTotal = 11,
                    matrixCasesMatched = 11,
                ),
                crashReports = listOf(
                    CrashReport(
                        id = "1",
                        source = CrashSource.INFERENCE_PROCESS,
                        summary = "Isolated :inference runtime stopped",
                        sanitizedTrace = "Engine terminated with <redacted_hf_token>",
                        appVersion = "0.7.0-phase7",
                        sdkInt = 35,
                        deviceSummary = "Pixel",
                        timestampMillis = 1L,
                    ),
                ),
            ),
            onEvent = {},
            onNavigateBack = {},
        )
    }
}
