package com.cairn.domain.compatibility

import com.cairn.domain.model.CompatibilityAssessment
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.GgufFileGroup
import com.cairn.domain.model.GgufHeaderInfo
import javax.inject.Inject
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Estimates whether a GGUF file group can run on a given [DeviceProfile].
 *
 * Formula from Cairn PRD Section 13.1:
 *   estimated_ram = weights_resident + kv_cache + compute_buffers + runtime_overhead
 *
 * Results are always presented as hardware estimates, never guarantees.
 */
class CompatibilityEvaluator @Inject constructor() {

    fun evaluate(
        device: DeviceProfile,
        fileGroup: GgufFileGroup,
        architecture: String? = null,
        paramCount: Long? = null,
        modelContextLength: Int? = null,
        targetContextLength: Int = DEFAULT_CONTEXT_LENGTH,
    ): CompatibilityAssessment {
        val effectiveArch = (fileGroup.headerInfo?.architecture ?: architecture)?.trim()?.lowercase()
        val effectiveContext = resolveTargetContext(
            requested = targetContextLength,
            headerContext = fileGroup.headerInfo?.contextLength,
            modelContext = modelContextLength,
        )

        val weightsResident = fileGroup.totalSizeBytes
        val kvCacheBytes = estimateKvCacheBytes(
            header = fileGroup.headerInfo,
            paramCount = paramCount,
            weightsBytes = weightsResident,
            contextLength = effectiveContext,
        )
        val computeBuffers = estimateComputeBuffers(weightsResident, effectiveContext)
        val estimatedRam = weightsResident + kvCacheBytes + computeBuffers + RUNTIME_OVERHEAD_BYTES
        val requiredStorage = computeRequiredStorage(fileGroup.totalSizeBytes, fileGroup.shardCount)

        checkHardBlockers(
            device = device,
            fileGroup = fileGroup,
            effectiveArch = effectiveArch,
            estimatedRam = estimatedRam,
            kvCacheBytes = kvCacheBytes,
            requiredStorage = requiredStorage,
            effectiveContext = effectiveContext,
        )?.let { return it }

        val ramBudget = computeUsableRamBudget(device)
        val ramRatio = if (ramBudget > 0L) estimatedRam.toDouble() / ramBudget.toDouble() else Double.POSITIVE_INFINITY
        val hasEnoughStorage = device.freeStorageBytes >= requiredStorage
        val warnings = collectWarnings(
            device = device,
            fileGroup = fileGroup,
            effectiveArch = effectiveArch,
            requiredStorage = requiredStorage,
            hasEnoughStorage = hasEnoughStorage,
        )
        val finalLabel = resolveLabel(
            device = device,
            effectiveArch = effectiveArch,
            hasEnoughStorage = hasEnoughStorage,
            ramRatio = ramRatio,
        )
        val reasons = listOf(
            buildPrimaryReason(
                label = finalLabel,
                estimatedRam = estimatedRam,
                ramBudget = ramBudget,
                kvCacheBytes = kvCacheBytes,
                effectiveContext = effectiveContext,
                hasEnoughStorage = hasEnoughStorage,
            ),
            "Estimate only: actual memory usage depends on prompt length, OS background apps, and runtime.",
        )

        return CompatibilityAssessment(
            label = finalLabel,
            estimatedRamBytes = estimatedRam,
            estimatedKvCacheBytes = kvCacheBytes,
            requiredStorageBytes = requiredStorage,
            targetContextLength = effectiveContext,
            reasons = reasons,
            warnings = warnings,
            isEstimate = true,
        )
    }

    private fun checkHardBlockers(
        device: DeviceProfile,
        fileGroup: GgufFileGroup,
        effectiveArch: String?,
        estimatedRam: Long,
        kvCacheBytes: Long,
        requiredStorage: Long,
        effectiveContext: Int,
    ): CompatibilityAssessment? {
        val blocker: Pair<CompatibilityLabel, String>? = when {
            !device.supportsArm64 ->
                CompatibilityLabel.UNSUPPORTED to
                    "Device does not support 64-bit arm64-v8a required for local llama.cpp inference."
            !fileGroup.isComplete ->
                CompatibilityLabel.UNSUPPORTED to
                    "One or more split GGUF shards are missing from this repository revision."
            fileGroup.totalSizeBytes <= 0L ->
                CompatibilityLabel.EXPERIMENTAL to
                    "Model file size could not be verified from Hugging Face metadata."
            effectiveArch != null && isUnsupportedMtpOrAuxiliaryArch(effectiveArch) ->
                CompatibilityLabel.UNSUPPORTED to
                    "Auxiliary multi-token prediction (MTP) / draft architecture '$effectiveArch' is not a standalone text-chat model."
            effectiveArch != null && effectiveArch in UNSUPPORTED_ARCHITECTURES ->
                CompatibilityLabel.UNSUPPORTED to
                    "Architecture '$effectiveArch' is not supported for text chat by Cairn's bundled llama.cpp b5120 runtime."
            MTP_FILENAME_REGEX.containsMatchIn(fileGroup.displayName) ->
                CompatibilityLabel.UNSUPPORTED to
                    "This looks like a multi-token prediction (MTP) or speculative draft file, not a standalone chat model."
            else -> null
        }
        return blocker?.let { (label, reason) ->
            CompatibilityAssessment(
                label = label,
                estimatedRamBytes = estimatedRam,
                estimatedKvCacheBytes = kvCacheBytes,
                requiredStorageBytes = requiredStorage,
                targetContextLength = effectiveContext,
                reasons = listOf(reason),
                warnings = emptyList(),
                isEstimate = true,
            )
        }
    }

    private fun collectWarnings(
        device: DeviceProfile,
        fileGroup: GgufFileGroup,
        effectiveArch: String?,
        requiredStorage: Long,
        hasEnoughStorage: Boolean,
    ): List<String> = buildList {
        if (!hasEnoughStorage) {
            add(
                "Requires ${formatGiB(requiredStorage)} free storage " +
                    "(currently ${formatGiB(device.freeStorageBytes)} free).",
            )
        }
        if (device.lowMemory) {
            add("Android currently reports low-memory pressure; close background apps before loading.")
        }
        if (!device.cpuFeatures.hasDotProd && !device.cpuFeatures.hasI8mm) {
            add("CPU lacks ARM dot-product acceleration; token generation may be slower.")
        }
        if (effectiveArch != null && effectiveArch !in KNOWN_SUPPORTED_ARCHITECTURES) {
            add("Architecture '$effectiveArch' has not been regression-tested in Cairn yet.")
        }
        if (ASR_FILENAME_REGEX.containsMatchIn(fileGroup.displayName)) {
            add(
                "This file appears to be a speech recognition (ASR) model, which may not initialize " +
                    "as a text-chat context in llama.cpp.",
            )
        }
        if (fileGroup.shardCount > 1) {
            add("Split across ${fileGroup.shardCount} shards; all shards must be downloaded together.")
        }
    }

    private fun resolveLabel(
        device: DeviceProfile,
        effectiveArch: String?,
        hasEnoughStorage: Boolean,
        ramRatio: Double,
    ): CompatibilityLabel {
        val baseLabel = when {
            effectiveArch != null && effectiveArch !in KNOWN_SUPPORTED_ARCHITECTURES ->
                CompatibilityLabel.EXPERIMENTAL
            !hasEnoughStorage -> CompatibilityLabel.NOT_RECOMMENDED
            ramRatio <= EXCELLENT_RATIO -> CompatibilityLabel.EXCELLENT
            ramRatio <= GOOD_RATIO -> CompatibilityLabel.GOOD
            ramRatio <= LIMITED_RATIO -> CompatibilityLabel.LIMITED
            else -> CompatibilityLabel.NOT_RECOMMENDED
        }
        return if (baseLabel == CompatibilityLabel.EXCELLENT && device.lowMemory) {
            CompatibilityLabel.GOOD
        } else {
            baseLabel
        }
    }

    /**
     * Picks the best GGUF file group for a device, preferring compatible Q4_K_M / Q4_K_S / Q5_K_M
     * variants that fit comfortably in RAM and storage.
     */
    fun pickRecommendedGroupId(groups: List<GgufFileGroup>): String? {
        val candidates = groups.filter { group ->
            group.isComplete &&
                group.compatibility?.label in setOf(
                    CompatibilityLabel.EXCELLENT,
                    CompatibilityLabel.GOOD,
                    CompatibilityLabel.LIMITED,
                )
        }
        if (candidates.isEmpty()) return null

        return candidates.minWithOrNull(
            compareBy<GgufFileGroup>(
                { labelRank(it.compatibility?.label) },
                { quantPreferenceRank(it.quantization) },
                { it.totalSizeBytes },
            ),
        )?.groupId
    }

    /**
     * Lightweight summary estimate when only repository metadata (not full file tree) is available.
     */
    fun estimateSummaryLabel(
        device: DeviceProfile,
        estimatedParamCount: Long?,
        architecture: String? = null,
        repoId: String? = null,
    ): CompatibilityLabel? {
        if (!device.supportsArm64) return CompatibilityLabel.UNSUPPORTED
        val normalizedArch = architecture?.trim()?.lowercase()
        if (normalizedArch != null) {
            if (normalizedArch in UNSUPPORTED_ARCHITECTURES) return CompatibilityLabel.UNSUPPORTED
            if (isUnsupportedMtpOrAuxiliaryArch(normalizedArch)) return CompatibilityLabel.UNSUPPORTED
        }
        if (repoId != null) {
            if (ASR_FILENAME_REGEX.containsMatchIn(repoId)) return CompatibilityLabel.UNSUPPORTED
            if (MTP_FILENAME_REGEX.containsMatchIn(repoId)) return CompatibilityLabel.UNSUPPORTED
        }
        val params = estimatedParamCount?.takeIf { it > 0L } ?: return null
        // Approximate Q4_K_M footprint (~0.62 bytes/param)
        val estimatedWeights = (params.toDouble() * 0.62).toLong()
        val syntheticGroup = GgufFileGroup(
            groupId = "summary-estimate",
            displayName = "Q4_K_M estimate",
            quantization = "Q4_K_M",
            totalSizeBytes = estimatedWeights,
            shardCount = 1,
            isComplete = true,
            files = emptyList(),
        )
        return evaluate(
            device = device,
            fileGroup = syntheticGroup,
            architecture = normalizedArch,
            paramCount = params,
        ).label
    }

    private fun resolveTargetContext(requested: Int, headerContext: Int?, modelContext: Int?): Int {
        val modelCap = headerContext?.takeIf { it > 0 } ?: modelContext?.takeIf { it > 0 }
        return if (modelCap != null) min(requested, modelCap) else requested
    }

    private fun estimateKvCacheBytes(
        header: GgufHeaderInfo?,
        paramCount: Long?,
        weightsBytes: Long,
        contextLength: Int,
    ): Long {
        val layers = header?.blockCount?.takeIf { it > 0 }
        val headCount = header?.headCount?.takeIf { it > 0 }
        val embeddingLength = header?.embeddingLength?.takeIf { it > 0 }
        if (layers != null && headCount != null && embeddingLength != null) {
            val headDim = max(1, embeddingLength / headCount)
            val kvHeads = header.headCountKv?.takeIf { it > 0 } ?: headCount
            // 2 tensors (K + V) * layers * kv_heads * head_dim * context * 2 bytes (FP16)
            return 2L * layers.toLong() * kvHeads.toLong() * headDim.toLong() * contextLength.toLong() * 2L
        }

        val approxParams = paramCount?.takeIf { it > 0L }
            ?: (weightsBytes.toDouble() / 0.62).toLong().coerceAtLeast(500_000_000L)
        val approxBillions = approxParams.toDouble() / 1_000_000_000.0
        // Heuristic for GQA models at FP16 KV: ~18 MB per 1K context per billion params, bounded sensibly
        val mbPer1kTokens = (approxBillions * 18.0).coerceIn(16.0, 256.0)
        val contextScale = contextLength.toDouble() / 1024.0
        return ceil(mbPer1kTokens * contextScale * BYTES_PER_MIB).toLong()
    }

    private fun estimateComputeBuffers(weightsBytes: Long, contextLength: Int): Long {
        val proportional = (weightsBytes * 0.08).toLong()
        val contextBump = (contextLength.toLong() / 2048L) * 32L * BYTES_PER_MIB
        return max(MIN_COMPUTE_BUFFER_BYTES, proportional + contextBump)
            .coerceAtMost(MAX_COMPUTE_BUFFER_BYTES)
    }

    private fun computeRequiredStorage(totalSizeBytes: Long, shardCount: Int): Long {
        val baseMargin = ceil(totalSizeBytes * STORAGE_SAFETY_MULTIPLIER).toLong()
        val shardMergeAllowance = if (shardCount > 1) 64L * BYTES_PER_MIB else 0L
        return baseMargin + shardMergeAllowance
    }

    fun computeUsableRamBudget(device: DeviceProfile): Long {
        // Reserve OS, kernel, and LMK headroom while respecting live Android available memory.
        val osReservedCap = (device.totalRamBytes - OS_RESERVED_HEADROOM_BYTES).coerceAtLeast(0L)
        val totalCap = min((device.totalRamBytes * TOTAL_RAM_BUDGET_FACTOR).toLong(), osReservedCap)
        val liveCap = (device.availableRamBytes * AVAIL_RAM_BUDGET_FACTOR).toLong()
        return if (liveCap > 0L && totalCap > 0L) min(totalCap, liveCap) else max(totalCap, liveCap)
    }

    private fun buildPrimaryReason(
        label: CompatibilityLabel,
        estimatedRam: Long,
        ramBudget: Long,
        kvCacheBytes: Long,
        effectiveContext: Int,
        hasEnoughStorage: Boolean,
    ): String {
        val ramSummary = "Est. ${formatGiB(estimatedRam)} RAM " +
            "(incl. ${formatMiB(kvCacheBytes)} KV cache at ${effectiveContext / 1024}K ctx) " +
            "vs ${formatGiB(ramBudget)} usable budget."
        return when (label) {
            CompatibilityLabel.EXCELLENT -> "Comfortable memory headroom. $ramSummary"
            CompatibilityLabel.GOOD -> "Expected to run well on this device. $ramSummary"
            CompatibilityLabel.LIMITED ->
                "Tight memory headroom; shorter context or closing apps may be needed. $ramSummary"
            CompatibilityLabel.NOT_RECOMMENDED -> if (!hasEnoughStorage) {
                "Not enough free storage on device. $ramSummary"
            } else {
                "Estimated memory exceeds safe budget for this device. $ramSummary"
            }
            CompatibilityLabel.EXPERIMENTAL -> "Unverified architecture or incomplete metadata. $ramSummary"
            CompatibilityLabel.UNSUPPORTED -> ramSummary
        }
    }

    fun labelRank(label: CompatibilityLabel?): Int = rankOf(label)

    private fun quantPreferenceRank(quant: String?): Int = quantRankOf(quant)

    private fun formatGiB(bytes: Long): String {
        val gib = bytes.toDouble() / BYTES_PER_GIB
        return "%.1f GB".format(gib)
    }

    private fun formatMiB(bytes: Long): String {
        val mib = bytes.toDouble() / BYTES_PER_MIB
        return "%.0f MB".format(mib)
    }

    companion object {
        const val DEFAULT_CONTEXT_LENGTH = 4096
        private const val BYTES_PER_MIB = 1024L * 1024L
        private const val BYTES_PER_GIB = 1024.0 * 1024.0 * 1024.0
        private const val RUNTIME_OVERHEAD_BYTES = 256L * BYTES_PER_MIB
        private const val MIN_COMPUTE_BUFFER_BYTES = 128L * BYTES_PER_MIB
        private const val MAX_COMPUTE_BUFFER_BYTES = 1024L * BYTES_PER_MIB
        private const val STORAGE_SAFETY_MULTIPLIER = 1.25

        private const val OS_RESERVED_HEADROOM_BYTES = 1_342_177_280L // 1.25 GiB
        private const val TOTAL_RAM_BUDGET_FACTOR = 0.58
        private const val AVAIL_RAM_BUDGET_FACTOR = 0.85

        const val EXCELLENT_RATIO = 0.60
        const val GOOD_RATIO = 0.82
        const val LIMITED_RATIO = 0.96

        fun rankOf(label: CompatibilityLabel?): Int = when (label) {
            CompatibilityLabel.EXCELLENT -> 0
            CompatibilityLabel.GOOD -> 1
            CompatibilityLabel.LIMITED -> 2
            CompatibilityLabel.EXPERIMENTAL -> 3
            CompatibilityLabel.NOT_RECOMMENDED -> 4
            CompatibilityLabel.UNSUPPORTED, null -> 5
        }

        fun quantRankOf(quant: String?): Int = when (quant?.uppercase()) {
            "Q4_K_M" -> 0
            "Q4_K_S" -> 1
            "Q5_K_M" -> 2
            "IQ4_XS" -> 3
            "Q5_K_S" -> 4
            "Q3_K_M" -> 5
            "Q6_K" -> 6
            "Q8_0" -> 7
            "Q4_0" -> 8
            else -> 10
        }

        fun isUnsupportedMtpOrAuxiliaryArch(arch: String): Boolean {
            val lower = arch.trim().lowercase()
            return lower == "mtp" ||
                lower.endsWith("-mtp") ||
                lower.endsWith("_mtp") ||
                lower.contains("qwen4exp") ||
                lower.endsWith("-eagle") ||
                lower.endsWith("-medusa") ||
                lower.endsWith("-dflash")
        }

        fun looksLikeAuxiliaryFileName(name: String): Boolean =
            MTP_FILENAME_REGEX.containsMatchIn(name) || ASR_FILENAME_REGEX.containsMatchIn(name)

        // Causal text-chat architectures verified in vendored llama.cpp b5120 llama-arch.cpp
        private val KNOWN_SUPPORTED_ARCHITECTURES = setOf(
            "llama",
            "llama4",
            "qwen",
            "qwen2",
            "qwen2moe",
            "qwen3",
            "qwen3moe",
            "gemma",
            "gemma2",
            "gemma3",
            "phi2",
            "phi3",
            "phimoe",
            "mistral",
            "mixtral",
            "smollm",
            "starcoder2",
            "deepseek",
            "deepseek2",
            "command-r",
            "cohere2",
            "granite",
            "granitemoe",
            "internlm2",
            "minicpm",
            "minicpm3",
            "olmo",
            "olmo2",
            "olmoe",
            "glm4",
            "nemotron",
            "exaone",
            "stablelm",
            "bloom",
            "bitnet",
            "baichuan",
            "falcon",
            "mpt",
            "gpt2",
        )

        private val ASR_FILENAME_REGEX = Regex("(?i)(?:^|[-_./\\s])(asr|whisper)(?:$|[-_./\\s])")
        private val MTP_FILENAME_REGEX = Regex("(?i)(?:^|[-_./\\s])(mtp|eagle|medusa|dflash)(?:$|[-_./\\s])")

        private val UNSUPPORTED_ARCHITECTURES = setOf(
            "mamba-vision-unsupported",
            "onnx",
            "safetensors",
            "tensorrt",
            "mlx",
            "qwen4exp",
            "qwen4exp-mtp",
            "qwen4_exp",
            "qwen4",
            "qwen3asr",
            "qwen3_asr",
            "qwen3-asr",
            "qwen2audio",
            "qwen2_audio",
            "qwen2-audio",
            "whisper",
            "wav2vec2",
            "hubert",
            "conformer",
            "paraformer",
            "sensevoice",
        )
    }
}
