package com.cairn.domain.compatibility

import com.cairn.domain.model.BackendAvailability
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.CpuFeatures
import com.cairn.domain.model.DeviceProbeStatus
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.DeviceTier
import com.cairn.domain.model.GgufFileGroup
import com.cairn.domain.model.GgufHeaderInfo
import com.cairn.domain.model.ThermalLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompatibilityEvaluatorTest {

    private val evaluator = CompatibilityEvaluator()

    @Test
    fun `table-driven compatibility assessment across RAM, storage, ABI, KV cache, and architectures`() {
        data class Case(
            val name: String,
            val device: DeviceProfile,
            val group: GgufFileGroup,
            val arch: String? = "qwen2",
            val expected: CompatibilityLabel,
        )

        val cases = listOf(
            Case(
                name = "12GB flagship running 2GB Q4_K_M is EXCELLENT",
                device = sampleDevice(totalRamGb = 12, availRamGb = 7.5, freeStorageGb = 30.0),
                group = sampleGroup(sizeGb = 2.0, quant = "Q4_K_M"),
                expected = CompatibilityLabel.EXCELLENT,
            ),
            Case(
                name = "8GB mid device running 2.6GB Q4_K_M is GOOD",
                device = sampleDevice(totalRamGb = 8, availRamGb = 5.0, freeStorageGb = 20.0),
                group = sampleGroup(sizeGb = 2.6, quant = "Q4_K_M"),
                expected = CompatibilityLabel.GOOD,
            ),
            Case(
                name = "6GB device running 2.5GB model is LIMITED",
                device = sampleDevice(totalRamGb = 6, availRamGb = 4.2, freeStorageGb = 12.0),
                group = sampleGroup(sizeGb = 2.5, quant = "Q4_K_M"),
                expected = CompatibilityLabel.LIMITED,
            ),
            Case(
                name = "4GB entry device running 5GB 7B model is NOT_RECOMMENDED",
                device = sampleDevice(totalRamGb = 4, availRamGb = 2.2, freeStorageGb = 20.0),
                group = sampleGroup(sizeGb = 5.0, quant = "Q4_K_M"),
                expected = CompatibilityLabel.NOT_RECOMMENDED,
            ),
            Case(
                name = "sufficient RAM but insufficient free storage is NOT_RECOMMENDED",
                device = sampleDevice(totalRamGb = 12, availRamGb = 8.0, freeStorageGb = 2.1),
                group = sampleGroup(sizeGb = 2.0, quant = "Q4_K_M"),
                expected = CompatibilityLabel.NOT_RECOMMENDED,
            ),
            Case(
                name = "non-arm64 device is UNSUPPORTED",
                device = sampleDevice(totalRamGb = 8, availRamGb = 5.0, freeStorageGb = 20.0, arm64 = false),
                group = sampleGroup(sizeGb = 1.0, quant = "Q4_K_M"),
                expected = CompatibilityLabel.UNSUPPORTED,
            ),
            Case(
                name = "incomplete shard group is UNSUPPORTED",
                device = sampleDevice(totalRamGb = 12, availRamGb = 8.0, freeStorageGb = 30.0),
                group = sampleGroup(sizeGb = 2.0, quant = "Q4_K_M", complete = false, shardCount = 3),
                expected = CompatibilityLabel.UNSUPPORTED,
            ),
            Case(
                name = "unknown architecture is EXPERIMENTAL",
                device = sampleDevice(totalRamGb = 12, availRamGb = 8.0, freeStorageGb = 30.0),
                group = sampleGroup(sizeGb = 2.0, quant = "Q4_K_M"),
                arch = "custom_future_arch",
                expected = CompatibilityLabel.EXPERIMENTAL,
            ),
            Case(
                name = "lowMemory flag downgrades EXCELLENT to GOOD",
                device = sampleDevice(totalRamGb = 12, availRamGb = 8.0, freeStorageGb = 30.0, lowMemory = true),
                group = sampleGroup(sizeGb = 1.8, quant = "Q4_K_M"),
                expected = CompatibilityLabel.GOOD,
            ),
        )

        for (tc in cases) {
            val result = evaluator.evaluate(device = tc.device, fileGroup = tc.group, architecture = tc.arch)
            assertEquals("Failed case: ${tc.name} (reasons=${result.reasons})", tc.expected, result.label)
            assertTrue("Result must always declare itself an estimate", result.isEstimate)
        }
    }

    @Test
    fun `exact GGUF header metadata computes KV cache accurately and prefers Q4_K_M`() {
        val device = sampleDevice(totalRamGb = 12, availRamGb = 8.0, freeStorageGb = 40.0)
        val header = GgufHeaderInfo(
            formatVersion = 3,
            architecture = "llama",
            contextLength = 8192,
            blockCount = 32,
            headCount = 32,
            headCountKv = 8,
            embeddingLength = 4096,
        )
        val q4 = sampleGroup(id = "q4", sizeGb = 2.2, quant = "Q4_K_M", header = header)
        val q8 = sampleGroup(id = "q8", sizeGb = 4.0, quant = "Q8_0", header = header)

        val q4Eval = evaluator.evaluate(device = device, fileGroup = q4, targetContextLength = 4096)
        // 2 * 32 layers * 8 kvHeads * 128 headDim * 4096 ctx * 2 bytes = 536,870,912 bytes (512 MiB)
        assertEquals(536_870_912L, q4Eval.estimatedKvCacheBytes)

        val evaluated = listOf(
            q8.copy(compatibility = evaluator.evaluate(device, q8)),
            q4.copy(compatibility = q4Eval),
        )
        assertEquals("q4", evaluator.pickRecommendedGroupId(evaluated))
    }

    @Test
    fun `speech recognition architectures are marked UNSUPPORTED and ASR filenames emit warning`() {
        val device = sampleDevice(totalRamGb = 12, availRamGb = 8.0, freeStorageGb = 40.0)
        val group = sampleGroup(sizeGb = 1.6, quant = "Q4_K_M")

        val qwen3Asr = evaluator.evaluate(device = device, fileGroup = group, architecture = "qwen3asr")
        assertEquals(CompatibilityLabel.UNSUPPORTED, qwen3Asr.label)

        val whisper = evaluator.evaluate(device = device, fileGroup = group, architecture = "whisper")
        assertEquals(CompatibilityLabel.UNSUPPORTED, whisper.label)

        val asrNamed = group.copy(displayName = "Qwen3-ASR-1.7B-Q4_K_M.gguf")
        val asrEval = evaluator.evaluate(device = device, fileGroup = asrNamed, architecture = "custom_arch")
        assertEquals(CompatibilityLabel.EXPERIMENTAL, asrEval.label)
        assertTrue(asrEval.warnings.any { it.contains("ASR", ignoreCase = true) })
    }

    @Test
    fun `MTP and qwen4exp architectures and filenames are marked UNSUPPORTED and ranked last`() {
        val device = sampleDevice(totalRamGb = 12, availRamGb = 8.0, freeStorageGb = 40.0)
        val group = sampleGroup(sizeGb = 0.85, quant = "Q2_0")

        val qwen4Mtp = evaluator.evaluate(device = device, fileGroup = group, architecture = "qwen4exp-mtp")
        assertEquals(CompatibilityLabel.UNSUPPORTED, qwen4Mtp.label)

        val mtpNamed = group.copy(displayName = "mtp-q2_0.gguf")
        val mtpFileEval = evaluator.evaluate(device = device, fileGroup = mtpNamed, architecture = null)
        assertEquals(CompatibilityLabel.UNSUPPORTED, mtpFileEval.label)

        val summaryMtp = evaluator.estimateSummaryLabel(
            device = device,
            estimatedParamCount = 1_500_000_000L,
            architecture = "qwen4exp-mtp",
            repoId = "org/mtp-q2_0",
        )
        assertEquals(CompatibilityLabel.UNSUPPORTED, summaryMtp)

        assertTrue(
            CompatibilityEvaluator.rankOf(CompatibilityLabel.EXCELLENT) <
                CompatibilityEvaluator.rankOf(CompatibilityLabel.GOOD),
        )
        assertTrue(
            CompatibilityEvaluator.rankOf(CompatibilityLabel.LIMITED) <
                CompatibilityEvaluator.rankOf(CompatibilityLabel.NOT_RECOMMENDED),
        )
        assertTrue(
            CompatibilityEvaluator.rankOf(CompatibilityLabel.NOT_RECOMMENDED) <
                CompatibilityEvaluator.rankOf(CompatibilityLabel.UNSUPPORTED),
        )
    }

    private fun sampleDevice(
        totalRamGb: Int,
        availRamGb: Double,
        freeStorageGb: Double,
        arm64: Boolean = true,
        lowMemory: Boolean = false,
    ): DeviceProfile = DeviceProfile(
        manufacturer = "Test",
        modelName = "TestPhone",
        socModel = "Snapdragon",
        androidVersion = "15",
        sdkInt = 35,
        totalRamBytes = totalRamGb * GIB,
        availableRamBytes = (availRamGb * GIB).toLong(),
        lowMemory = lowMemory,
        totalStorageBytes = 128 * GIB,
        freeStorageBytes = (freeStorageGb * GIB).toLong(),
        supportedAbis = if (arm64) listOf("arm64-v8a") else listOf("armeabi-v7a"),
        supportsArm64 = arm64,
        cpuFeatures = CpuFeatures(
            hasNeon = true,
            hasDotProd = true,
            hasI8mm = true,
            hasFp16 = true,
            coreCount = 8,
            architecture = if (arm64) "aarch64" else "armv7l",
            cpuInfoReadable = true,
        ),
        backends = BackendAvailability(
            cpuAvailable = true,
            vulkanAvailable = true,
            vulkanVersion = "1.3",
            nnapiAvailable = false,
            openClAvailable = false,
        ),
        thermalLevel = ThermalLevel.NONE,
        tier = DeviceTier.HIGH,
        probeStatus = DeviceProbeStatus.COMPLETE,
        capturedAtMillis = 1_700_000_000_000L,
    )

    private fun sampleGroup(
        id: String = "g1",
        sizeGb: Double,
        quant: String,
        complete: Boolean = true,
        shardCount: Int = 1,
        header: GgufHeaderInfo? = null,
    ): GgufFileGroup = GgufFileGroup(
        groupId = id,
        displayName = "model-$quant.gguf",
        quantization = quant,
        totalSizeBytes = (sizeGb * GIB).toLong(),
        shardCount = shardCount,
        isComplete = complete,
        files = emptyList(),
        headerInfo = header,
    )

    companion object {
        private const val GIB = 1024L * 1024L * 1024L
    }
}
