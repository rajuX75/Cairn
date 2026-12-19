package com.cairn.domain.compatibility

import com.cairn.domain.model.BackendAvailability
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.CalibrationRow
import com.cairn.domain.model.CalibrationSummary
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.CpuFeatures
import com.cairn.domain.model.DeviceProbeStatus
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.DeviceTier
import com.cairn.domain.model.GgufFileGroup
import com.cairn.domain.model.ThermalLevel
import javax.inject.Inject

/**
 * Evaluates compatibility thresholds against the canonical reference device matrix
 * documented in docs/DEVICE_MATRIX.md and summarizes empirical benchmark runs against
 * PRD Section 27 latency/throughput targets.
 */
class BenchmarkCalibrationAnalyzer @Inject constructor(private val evaluator: CompatibilityEvaluator) {

    fun evaluateReferenceMatrix(): List<CalibrationRow> {
        val scenarios = referenceScenarios()
        return scenarios.map { scenario ->
            val budget = evaluator.computeUsableRamBudget(scenario.device)
            val result = evaluator.evaluate(
                device = scenario.device,
                fileGroup = scenario.group,
                architecture = scenario.architecture,
                targetContextLength = scenario.targetContextLength,
            )
            CalibrationRow(
                deviceName = scenario.deviceName,
                tier = scenario.device.tier,
                modelName = scenario.group.displayName,
                expectedLabel = scenario.expectedLabel,
                actualLabel = result.label,
                estimatedRamBytes = result.estimatedRamBytes,
                usableBudgetBytes = budget,
            )
        }
    }

    fun summarize(benchmarks: List<BenchmarkSummary>, matrixRows: List<CalibrationRow>): CalibrationSummary {
        val matched = matrixRows.count { it.matched }
        if (benchmarks.isEmpty()) {
            return CalibrationSummary(
                totalRuns = 0,
                averageTokensPerSec = 0.0,
                medianTtftMs = 0L,
                meetsTtftTarget = true,
                matrixCasesTotal = matrixRows.size,
                matrixCasesMatched = matched,
            )
        }
        val avgTps = benchmarks.map { it.tokensPerSec }.average()
        val sortedTtft = benchmarks.map { it.ttftMs }.sorted()
        val medianTtft = sortedTtft[sortedTtft.size / 2]
        return CalibrationSummary(
            totalRuns = benchmarks.size,
            averageTokensPerSec = avgTps,
            medianTtftMs = medianTtft,
            meetsTtftTarget = medianTtft <= PRD_TTFT_TARGET_MS,
            matrixCasesTotal = matrixRows.size,
            matrixCasesMatched = matched,
        )
    }

    private data class MatrixScenario(
        val deviceName: String,
        val device: DeviceProfile,
        val group: GgufFileGroup,
        val architecture: String,
        val targetContextLength: Int,
        val expectedLabel: CompatibilityLabel,
    )

    private fun referenceScenarios(): List<MatrixScenario> {
        val entryMtk = matrixDevice("MediaTek", "Helio G99 4GB", "MT6789", 4, 2.1, 12.0, DeviceTier.ENTRY, true, false)
        val entrySd =
            matrixDevice("Qualcomm", "Snapdragon 680 4GB", "SM6225", 4, 2.2, 16.0, DeviceTier.ENTRY, true, true)
        val midTensor = matrixDevice("Google", "Tensor G2 6GB", "GS201", 6, 4.2, 24.0, DeviceTier.MID, true, true)
        val midSd =
            matrixDevice("Qualcomm", "Snapdragon 7+ Gen2 8GB", "SM7475", 8, 5.0, 32.0, DeviceTier.MID, true, true)
        val high12 =
            matrixDevice("Qualcomm", "Snapdragon 8 Gen3 12GB", "SM8650", 12, 7.5, 64.0, DeviceTier.HIGH, true, true)
        val high16 = matrixDevice(
            "Qualcomm",
            "Snapdragon 8 Elite 16GB",
            "SM8750",
            16,
            10.5,
            128.0,
            DeviceTier.HIGH,
            true,
            true,
        )
        val legacy32 = matrixDevice("ARM", "Legacy 32-bit", "armv7", 4, 2.5, 16.0, DeviceTier.ENTRY, false, false)

        return listOf(
            MatrixScenario(
                "Entry 4GB (MTK)",
                entryMtk,
                matrixGroup("SmolLM2-360M-Q4_K_M.gguf", 0.28, "Q4_K_M"),
                "llama",
                2048,
                CompatibilityLabel.EXCELLENT,
            ),
            MatrixScenario(
                "Entry 4GB (MTK)",
                entryMtk,
                matrixGroup("Llama-3.2-1B-Q4_K_M.gguf", 0.80, "Q4_K_M"),
                "llama",
                2048,
                CompatibilityLabel.GOOD,
            ),
            MatrixScenario(
                "Entry 4GB (SD)",
                entrySd,
                matrixGroup("Qwen2.5-1.5B-Q4_K_M.gguf", 1.15, "Q4_K_M"),
                "qwen2",
                2048,
                CompatibilityLabel.LIMITED,
            ),
            MatrixScenario(
                "Entry 4GB (SD)",
                entrySd,
                matrixGroup("Llama-3.1-8B-Q4_K_M.gguf", 4.90, "Q4_K_M"),
                "llama",
                2048,
                CompatibilityLabel.NOT_RECOMMENDED,
            ),
            MatrixScenario(
                "Mid 6GB (Tensor)",
                midTensor,
                matrixGroup("Llama-3.2-1B-Q4_K_M.gguf", 0.80, "Q4_K_M"),
                "llama",
                2048,
                CompatibilityLabel.EXCELLENT,
            ),
            MatrixScenario(
                "Mid 6GB (Tensor)",
                midTensor,
                matrixGroup("Qwen2.5-3B-Q4_K_M.gguf", 2.00, "Q4_K_M"),
                "qwen2",
                2048,
                CompatibilityLabel.GOOD,
            ),
            MatrixScenario(
                "Mid 8GB (Snapdragon)",
                midSd,
                matrixGroup("Qwen2.5-3B-Q4_K_M.gguf", 2.60, "Q4_K_M"),
                "qwen2",
                4096,
                CompatibilityLabel.GOOD,
            ),
            MatrixScenario(
                "High 12GB (Snapdragon)",
                high12,
                matrixGroup("Qwen2.5-3B-Q4_K_M.gguf", 2.00, "Q4_K_M"),
                "qwen2",
                4096,
                CompatibilityLabel.EXCELLENT,
            ),
            MatrixScenario(
                "High 12GB (Snapdragon)",
                high12,
                matrixGroup("Llama-3.1-8B-Q4_K_M.gguf", 4.90, "Q4_K_M"),
                "llama",
                4096,
                CompatibilityLabel.LIMITED,
            ),
            MatrixScenario(
                "High 16GB (Snapdragon)",
                high16,
                matrixGroup("Llama-3.1-8B-Q4_K_M.gguf", 4.90, "Q4_K_M"),
                "llama",
                4096,
                CompatibilityLabel.GOOD,
            ),
            MatrixScenario(
                "Legacy 32-bit Baseline",
                legacy32,
                matrixGroup("SmolLM2-360M-Q4_K_M.gguf", 0.28, "Q4_K_M"),
                "llama",
                1024,
                CompatibilityLabel.UNSUPPORTED,
            ),
        )
    }

    @Suppress("LongParameterList")
    private fun matrixDevice(
        manufacturer: String,
        modelName: String,
        socModel: String,
        totalRamGb: Int,
        availRamGb: Double,
        freeStorageGb: Double,
        tier: DeviceTier,
        supportsArm64: Boolean,
        hasDotProd: Boolean,
    ): DeviceProfile = DeviceProfile(
        manufacturer = manufacturer,
        modelName = modelName,
        socModel = socModel,
        androidVersion = "15",
        sdkInt = 35,
        totalRamBytes = totalRamGb * GIB,
        availableRamBytes = (availRamGb * GIB).toLong(),
        lowMemory = false,
        totalStorageBytes = 128L * GIB,
        freeStorageBytes = (freeStorageGb * GIB).toLong(),
        supportedAbis = if (supportsArm64) listOf("arm64-v8a") else listOf("armeabi-v7a"),
        supportsArm64 = supportsArm64,
        cpuFeatures = CpuFeatures(
            hasNeon = true,
            hasDotProd = hasDotProd,
            hasI8mm = tier == DeviceTier.HIGH,
            hasFp16 = tier != DeviceTier.ENTRY,
            coreCount = 8,
            architecture = if (supportsArm64) "aarch64" else "armv7l",
            cpuInfoReadable = true,
        ),
        backends = BackendAvailability(
            cpuAvailable = true,
            vulkanAvailable = tier != DeviceTier.ENTRY,
            nnapiAvailable = false,
            openClAvailable = false,
        ),
        thermalLevel = ThermalLevel.NONE,
        tier = tier,
        probeStatus = DeviceProbeStatus.COMPLETE,
        capturedAtMillis = 1_700_000_000_000L,
    )

    private fun matrixGroup(displayName: String, sizeGb: Double, quant: String): GgufFileGroup = GgufFileGroup(
        groupId = "matrix-$displayName",
        displayName = displayName,
        quantization = quant,
        totalSizeBytes = (sizeGb * GIB).toLong(),
        shardCount = 1,
        isComplete = true,
        files = emptyList(),
    )

    companion object {
        const val PRD_TTFT_TARGET_MS = 5_000L
        private const val GIB = 1024L * 1024L * 1024L
    }
}
