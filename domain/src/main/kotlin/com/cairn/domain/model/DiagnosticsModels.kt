package com.cairn.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class BatteryTelemetry(
    val levelPercent: Int = 100,
    val isCharging: Boolean = false,
    val isPowerSaveMode: Boolean = false,
    val thermalLevel: ThermalLevel = ThermalLevel.NONE,
    val capturedAtMillis: Long = 0L,
) {
    val isLowBattery: Boolean
        get() = levelPercent in 0 until LOW_BATTERY_THRESHOLD_PCT && !isCharging

    val shouldThrottle: Boolean
        get() = isPowerSaveMode ||
            isLowBattery ||
            thermalLevel == ThermalLevel.SEVERE ||
            thermalLevel == ThermalLevel.CRITICAL

    companion object {
        const val LOW_BATTERY_THRESHOLD_PCT = 15
    }
}

@Serializable
data class MemorySnapshot(
    val appJvmUsedBytes: Long = 0L,
    val appJvmMaxBytes: Long = 0L,
    val nativeHeapAllocatedBytes: Long = 0L,
    val totalPssBytes: Long = 0L,
    val systemAvailableRamBytes: Long = 0L,
    val systemTotalRamBytes: Long = 0L,
    val isLowMemory: Boolean = false,
    val lastTrimLevel: Int? = null,
    val capturedAtMillis: Long = 0L,
) {
    val estimatedAppFootprintBytes: Long
        get() = totalPssBytes.takeIf { it > 0L } ?: (appJvmUsedBytes + nativeHeapAllocatedBytes)

    val exceedsIdleTarget: Boolean
        get() = estimatedAppFootprintBytes > IDLE_TARGET_BYTES

    companion object {
        const val IDLE_TARGET_BYTES: Long = 150L * 1024L * 1024L
    }
}

@Serializable
enum class CrashSource {
    UNCAUGHT_EXCEPTION,
    INFERENCE_PROCESS,
    OOM_GUARD,
}

@Serializable
data class CrashReport(
    val id: String,
    val source: CrashSource,
    val summary: String,
    val sanitizedTrace: String,
    val appVersion: String,
    val sdkInt: Int,
    val deviceSummary: String,
    val timestampMillis: Long,
    val acknowledged: Boolean = false,
)

data class CalibrationRow(
    val deviceName: String,
    val tier: DeviceTier,
    val modelName: String,
    val expectedLabel: CompatibilityLabel,
    val actualLabel: CompatibilityLabel,
    val estimatedRamBytes: Long,
    val usableBudgetBytes: Long,
) {
    val matched: Boolean
        get() = expectedLabel == actualLabel
}

data class CalibrationSummary(
    val totalRuns: Int,
    val averageTokensPerSec: Double,
    val medianTtftMs: Long,
    val meetsTtftTarget: Boolean,
    val matrixCasesTotal: Int,
    val matrixCasesMatched: Int,
) {
    val agreementPercent: Int
        get() = if (matrixCasesTotal > 0) ((matrixCasesMatched * 100.0) / matrixCasesTotal).toInt() else 100
}

data class BenchmarkRunOutcome(
    val summary: BenchmarkSummary,
    val modelDisplayName: String,
    val meetsTtftTarget: Boolean,
)
