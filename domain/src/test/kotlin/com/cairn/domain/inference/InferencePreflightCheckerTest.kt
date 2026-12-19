package com.cairn.domain.inference

import com.cairn.domain.compatibility.CompatibilityEvaluator
import com.cairn.domain.model.BackendAvailability
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.CpuFeatures
import com.cairn.domain.model.DeviceProbeStatus
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.DeviceTier
import com.cairn.domain.model.GgufHeaderInfo
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.KvCacheType
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.model.ThermalLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InferencePreflightCheckerTest {

    private val checker = InferencePreflightChecker(CompatibilityEvaluator())

    @Test
    fun `blocks non-arm64 device and missing shards as UNSUPPORTED`() {
        val x86Device = sampleDevice(supportsArm64 = false, totalGb = 8.0, availGb = 6.0)
        val model = sampleInstalledModel(sizeGb = 1.0)
        val abiResult = checker.evaluate(x86Device, model, ModelInferenceConfig())
        assertEquals(CompatibilityLabel.UNSUPPORTED, abiResult.label)
        assertTrue(abiResult.isBlocked)

        val armDevice = sampleDevice(supportsArm64 = true, totalGb = 8.0, availGb = 6.0)
        val missingShards = checker.evaluate(armDevice, model, ModelInferenceConfig(), shardsPresent = false)
        assertEquals(CompatibilityLabel.UNSUPPORTED, missingShards.label)
        assertTrue(missingShards.isBlocked)
    }

    @Test
    fun `requires confirmation for NOT_RECOMMENDED oversized models and flags LIMITED headroom`() {
        val midDevice = sampleDevice(supportsArm64 = true, totalGb = 6.0, availGb = 3.2, tier = DeviceTier.MID)
        val hugeModel = sampleInstalledModel(sizeGb = 5.2, isLocalImport = true)

        val risky = checker.evaluate(
            device = midDevice,
            installedModel = hugeModel,
            config = ModelInferenceConfig(defaultContextLength = 4096, kvCacheType = KvCacheType.F16),
        )
        assertEquals(CompatibilityLabel.NOT_RECOMMENDED, risky.label)
        assertTrue(risky.requiresRiskConfirmation)
        assertFalse(risky.isBlocked)
        assertTrue(risky.warnings.any { it.contains("unverified", ignoreCase = true) })
        assertTrue(risky.suggestion != null)
    }

    @Test
    fun `clamps requested context length to model header max and scales KV cache by quantization`() {
        val highDevice = sampleDevice(supportsArm64 = true, totalGb = 12.0, availGb = 8.5, tier = DeviceTier.HIGH)
        val model = sampleInstalledModel(sizeGb = 1.8)
        val header = GgufHeaderInfo(formatVersion = 3, architecture = "llama", contextLength = 2048)

        val f16Eval = checker.evaluate(
            device = highDevice,
            installedModel = model,
            config = ModelInferenceConfig(defaultContextLength = 8192, kvCacheType = KvCacheType.F16),
            headerInfo = header,
        )
        val q4Eval = checker.evaluate(
            device = highDevice,
            installedModel = model,
            config = ModelInferenceConfig(defaultContextLength = 8192, kvCacheType = KvCacheType.Q4_0),
            headerInfo = header,
        )

        assertEquals(2048, f16Eval.effectiveContextLength)
        assertTrue(q4Eval.estimatedKvCacheBytes < f16Eval.estimatedKvCacheBytes)
        assertEquals(CompatibilityLabel.EXCELLENT, q4Eval.label)
    }

    @Test
    fun `caps threads at 2 when battery saver throttle is active and low power or saver enabled`() {
        val highDevice = sampleDevice(supportsArm64 = true, totalGb = 12.0, availGb = 8.5, tier = DeviceTier.HIGH)
        val model = sampleInstalledModel(sizeGb = 1.8)
        val lowBattery = com.cairn.domain.model.BatteryTelemetry(
            levelPercent = 12,
            isCharging = false,
            isPowerSaveMode = false,
            thermalLevel = ThermalLevel.NONE,
            capturedAtMillis = 100L,
        )

        val throttled = checker.evaluate(
            device = highDevice,
            installedModel = model,
            config = ModelInferenceConfig(threadCount = 6),
            batteryTelemetry = lowBattery,
            batterySaverThrottleEnabled = true,
        )
        assertTrue(throttled.batteryThrottled)
        assertEquals(2, throttled.effectiveThreadCount)
        assertTrue(throttled.warnings.any { it.contains("threads capped", ignoreCase = true) })

        val disabledGuard = checker.evaluate(
            device = highDevice,
            installedModel = model,
            config = ModelInferenceConfig(threadCount = 6),
            batteryTelemetry = lowBattery,
            batterySaverThrottleEnabled = false,
        )
        assertFalse(disabledGuard.batteryThrottled)
        assertEquals(6, disabledGuard.effectiveThreadCount)
    }

    private fun sampleDevice(
        supportsArm64: Boolean,
        totalGb: Double,
        availGb: Double,
        tier: DeviceTier = DeviceTier.MID,
    ): DeviceProfile = DeviceProfile(
        manufacturer = "Test",
        modelName = "Device",
        socModel = "Snapdragon",
        androidVersion = "15",
        sdkInt = 35,
        totalRamBytes = (totalGb * 1024 * 1024 * 1024).toLong(),
        availableRamBytes = (availGb * 1024 * 1024 * 1024).toLong(),
        lowMemory = false,
        totalStorageBytes = 128L * 1024 * 1024 * 1024,
        freeStorageBytes = 32L * 1024 * 1024 * 1024,
        supportedAbis = if (supportsArm64) listOf("arm64-v8a") else listOf("x86_64"),
        supportsArm64 = supportsArm64,
        cpuFeatures = CpuFeatures(
            hasNeon = true,
            hasDotProd = true,
            hasI8mm = true,
            hasFp16 = true,
            coreCount = 8,
            architecture = "aarch64",
            cpuInfoReadable = true,
        ),
        backends = BackendAvailability(
            cpuAvailable = true,
            vulkanAvailable = true,
            nnapiAvailable = false,
            openClAvailable = false,
        ),
        thermalLevel = ThermalLevel.NONE,
        tier = tier,
        probeStatus = DeviceProbeStatus.COMPLETE,
        capturedAtMillis = 1000L,
    )

    private fun sampleInstalledModel(sizeGb: Double, isLocalImport: Boolean = false): InstalledModel = InstalledModel(
        id = "inst-1",
        modelId = "bartowski/Tiny",
        repoId = "bartowski/Tiny",
        fileGroupId = "grp-1",
        displayName = "Tiny-Q4_K_M.gguf",
        quantization = "Q4_K_M",
        localPath = "/data/models/tiny.gguf",
        shardPaths = listOf("/data/models/tiny.gguf"),
        shardCount = 1,
        totalSizeBytes = (sizeGb * 1024 * 1024 * 1024).toLong(),
        installedAtMillis = 100L,
        status = InstalledModelStatus.READY,
        isDefault = true,
        sha256Verified = !isLocalImport,
        isLocalImport = isLocalImport,
    )
}
