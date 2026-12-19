package com.cairn.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BatteryTelemetry
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.CalibrationSummary
import com.cairn.domain.model.CrashReport
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.MemorySnapshot
import com.cairn.domain.usecase.AcknowledgeCrashReportsUseCase
import com.cairn.domain.usecase.BuildRedactedDiagnosticBundleUseCase
import com.cairn.domain.usecase.ClearBenchmarksUseCase
import com.cairn.domain.usecase.ClearCrashReportsUseCase
import com.cairn.domain.usecase.EvaluateCalibrationMatrixUseCase
import com.cairn.domain.usecase.ObserveAllBenchmarksUseCase
import com.cairn.domain.usecase.ObserveBatteryTelemetryUseCase
import com.cairn.domain.usecase.ObserveConnectivityUseCase
import com.cairn.domain.usecase.ObserveCrashReportsUseCase
import com.cairn.domain.usecase.ObserveDeviceProfileUseCase
import com.cairn.domain.usecase.ObserveMemorySnapshotUseCase
import com.cairn.domain.usecase.ObserveSettingsUseCase
import com.cairn.domain.usecase.RefreshDiagnosticsUseCase
import com.cairn.domain.usecase.TrimAppMemoryUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DiagnosticsNotice {
    MEMORY_TRIMMED,
    BUNDLE_COPIED,
}

data class DiagnosticsUiState(
    val isLoading: Boolean = false,
    val deviceProfile: DeviceProfile? = null,
    val memory: MemorySnapshot = MemorySnapshot(),
    val battery: BatteryTelemetry = BatteryTelemetry(),
    val batteryThrottleEnabled: Boolean = true,
    val isOffline: Boolean = false,
    val benchmarks: List<BenchmarkSummary> = emptyList(),
    val calibration: CalibrationSummary = CalibrationSummary(
        totalRuns = 0,
        averageTokensPerSec = 0.0,
        medianTtftMs = 0L,
        meetsTtftTarget = true,
        matrixCasesTotal = 0,
        matrixCasesMatched = 0,
    ),
    val crashReports: List<CrashReport> = emptyList(),
    val isTrimming: Boolean = false,
    val redactedBundleForCopy: String? = null,
    val notice: DiagnosticsNotice? = null,
    val error: AppError? = null,
)

private data class DiagnosticsTelemetrySlice(
    val deviceProfile: DeviceProfile?,
    val memory: MemorySnapshot,
    val battery: BatteryTelemetry,
    val batteryThrottleEnabled: Boolean,
    val isOffline: Boolean,
)

private data class DiagnosticsActionSlice(
    val isTrimming: Boolean = false,
    val redactedBundleForCopy: String? = null,
    val notice: DiagnosticsNotice? = null,
    val error: AppError? = null,
)

sealed interface DiagnosticsEvent {
    data object Refresh : DiagnosticsEvent
    data object TrimCaches : DiagnosticsEvent
    data object ClearBenchmarks : DiagnosticsEvent
    data object ClearCrashLogs : DiagnosticsEvent
    data object PrepareDiagnosticBundle : DiagnosticsEvent
    data object ConsumeCopiedBundle : DiagnosticsEvent
    data object DismissNotice : DiagnosticsEvent
}

@HiltViewModel
@Suppress("LongParameterList")
class DiagnosticsViewModel @Inject constructor(
    observeDeviceProfileUseCase: ObserveDeviceProfileUseCase,
    observeBatteryTelemetryUseCase: ObserveBatteryTelemetryUseCase,
    observeMemorySnapshotUseCase: ObserveMemorySnapshotUseCase,
    observeSettingsUseCase: ObserveSettingsUseCase,
    observeConnectivityUseCase: ObserveConnectivityUseCase,
    observeAllBenchmarksUseCase: ObserveAllBenchmarksUseCase,
    observeCrashReportsUseCase: ObserveCrashReportsUseCase,
    private val evaluateCalibrationMatrixUseCase: EvaluateCalibrationMatrixUseCase,
    private val refreshDiagnosticsUseCase: RefreshDiagnosticsUseCase,
    private val trimAppMemoryUseCase: TrimAppMemoryUseCase,
    private val clearBenchmarksUseCase: ClearBenchmarksUseCase,
    private val acknowledgeCrashReportsUseCase: AcknowledgeCrashReportsUseCase,
    private val clearCrashReportsUseCase: ClearCrashReportsUseCase,
    private val buildRedactedDiagnosticBundleUseCase: BuildRedactedDiagnosticBundleUseCase,
) : ViewModel() {

    private val actionState = MutableStateFlow(DiagnosticsActionSlice())
    private val matrixRows by lazy { evaluateCalibrationMatrixUseCase.rows() }

    private val telemetryFlow = combine(
        observeDeviceProfileUseCase(),
        observeMemorySnapshotUseCase(),
        observeBatteryTelemetryUseCase(),
        observeSettingsUseCase(),
        observeConnectivityUseCase(),
    ) { profile, memory, battery, settings, network ->
        DiagnosticsTelemetrySlice(
            deviceProfile = profile,
            memory = memory,
            battery = battery,
            batteryThrottleEnabled = settings.batterySaverThrottle,
            isOffline = !network.isOnline,
        )
    }

    val uiState: StateFlow<DiagnosticsUiState> = combine(
        telemetryFlow,
        observeAllBenchmarksUseCase(),
        observeCrashReportsUseCase(),
        actionState,
    ) { telemetry, benchmarks, crashes, actions ->
        DiagnosticsUiState(
            isLoading = false,
            deviceProfile = telemetry.deviceProfile,
            memory = telemetry.memory,
            battery = telemetry.battery,
            batteryThrottleEnabled = telemetry.batteryThrottleEnabled,
            isOffline = telemetry.isOffline,
            benchmarks = benchmarks,
            calibration = evaluateCalibrationMatrixUseCase.summarize(benchmarks, matrixRows),
            crashReports = crashes,
            isTrimming = actions.isTrimming,
            redactedBundleForCopy = actions.redactedBundleForCopy,
            notice = actions.notice,
            error = actions.error,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = DiagnosticsUiState(isLoading = true),
    )

    init {
        viewModelScope.launch {
            refreshDiagnosticsUseCase()
            acknowledgeCrashReportsUseCase()
        }
    }

    fun onEvent(event: DiagnosticsEvent) {
        when (event) {
            DiagnosticsEvent.Refresh -> viewModelScope.launch { refreshDiagnosticsUseCase() }
            DiagnosticsEvent.TrimCaches -> trimCaches()
            DiagnosticsEvent.ClearBenchmarks -> clearBenchmarks()
            DiagnosticsEvent.ClearCrashLogs -> clearCrashLogs()
            DiagnosticsEvent.PrepareDiagnosticBundle -> prepareDiagnosticBundle()
            DiagnosticsEvent.ConsumeCopiedBundle -> actionState.update {
                it.copy(redactedBundleForCopy = null, notice = DiagnosticsNotice.BUNDLE_COPIED)
            }
            DiagnosticsEvent.DismissNotice -> actionState.update {
                it.copy(notice = null, error = null)
            }
        }
    }

    private fun trimCaches() {
        actionState.update { it.copy(isTrimming = true, error = null) }
        viewModelScope.launch {
            trimAppMemoryUseCase()
            actionState.update {
                it.copy(isTrimming = false, notice = DiagnosticsNotice.MEMORY_TRIMMED)
            }
        }
    }

    private fun clearBenchmarks() {
        viewModelScope.launch {
            when (val res = clearBenchmarksUseCase()) {
                is AppResult.Success -> Unit
                is AppResult.Failure -> actionState.update { it.copy(error = res.error) }
            }
        }
    }

    private fun clearCrashLogs() {
        viewModelScope.launch {
            when (val res = clearCrashReportsUseCase()) {
                is AppResult.Success -> Unit
                is AppResult.Failure -> actionState.update { it.copy(error = res.error) }
            }
        }
    }

    private fun prepareDiagnosticBundle() {
        val current = uiState.value
        viewModelScope.launch {
            val bundle = buildRedactedDiagnosticBundleUseCase(
                device = current.deviceProfile,
                memory = current.memory,
                battery = current.battery,
                benchmarks = current.benchmarks,
            )
            actionState.update { it.copy(redactedBundleForCopy = bundle) }
        }
    }
}
