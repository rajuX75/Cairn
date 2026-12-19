package com.cairn.domain.usecase

import com.cairn.domain.compatibility.BenchmarkCalibrationAnalyzer
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BatteryTelemetry
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.CalibrationRow
import com.cairn.domain.model.CalibrationSummary
import com.cairn.domain.model.CrashReport
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.MemorySnapshot
import com.cairn.domain.repository.CrashLogRepository
import com.cairn.domain.repository.DeviceDiagnosticsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class ObserveBatteryTelemetryUseCase @Inject constructor(private val repository: DeviceDiagnosticsRepository) {
    operator fun invoke(): Flow<BatteryTelemetry> = repository.observeBatteryTelemetry()
}

class ObserveMemorySnapshotUseCase @Inject constructor(private val repository: DeviceDiagnosticsRepository) {
    operator fun invoke(): Flow<MemorySnapshot> = repository.observeMemorySnapshot()
}

class RefreshDiagnosticsUseCase @Inject constructor(private val repository: DeviceDiagnosticsRepository) {
    suspend operator fun invoke(): Pair<BatteryTelemetry, MemorySnapshot> =
        repository.captureBatteryTelemetry() to repository.captureMemorySnapshot()
}

class TrimAppMemoryUseCase @Inject constructor(private val repository: DeviceDiagnosticsRepository) {
    suspend operator fun invoke(): MemorySnapshot = repository.trimCaches()
}

class ObserveCrashReportsUseCase @Inject constructor(private val repository: CrashLogRepository) {
    operator fun invoke(): Flow<List<CrashReport>> = repository.observeCrashReports()
}

class AcknowledgeCrashReportsUseCase @Inject constructor(private val repository: CrashLogRepository) {
    suspend operator fun invoke(): AppResult<Unit> = repository.acknowledgeAll()
}

class ClearCrashReportsUseCase @Inject constructor(private val repository: CrashLogRepository) {
    suspend operator fun invoke(): AppResult<Unit> = repository.clearAll()
}

class BuildRedactedDiagnosticBundleUseCase @Inject constructor(private val repository: CrashLogRepository) {
    suspend operator fun invoke(
        device: DeviceProfile?,
        memory: MemorySnapshot,
        battery: BatteryTelemetry,
        benchmarks: List<BenchmarkSummary>,
    ): String = repository.buildRedactedBundle(device, memory, battery, benchmarks)
}

class EvaluateCalibrationMatrixUseCase @Inject constructor(private val analyzer: BenchmarkCalibrationAnalyzer) {
    fun rows(): List<CalibrationRow> = analyzer.evaluateReferenceMatrix()

    fun summarize(benchmarks: List<BenchmarkSummary>, rows: List<CalibrationRow>): CalibrationSummary =
        analyzer.summarize(benchmarks, rows)
}
