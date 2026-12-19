package com.cairn.inference.llamacpp

import com.cairn.domain.model.KvCacheType
import com.cairn.inference.api.LoadParams

/**
 * Device-specific optimization strategies for model loading.
 * Tailored for high-end devices like Samsung S25 Ultra (Snapdragon 8 Elite / Exynos 2500).
 */
object DeviceOptimizationStrategy {

    /**
     * Optimizes load parameters based on device capabilities and model characteristics.
     * For Samsung S25 Ultra: 12GB RAM, Snapdragon 8 Elite, advanced CPU features
     */
    fun optimizeForDevice(
        params: LoadParams,
        availableRamBytes: Long,
        deviceTier: String,
        cpuCores: Int,
        modelSizeBytes: Long,
        architecture: String?,
    ): LoadParams {
        val deviceProfile = classifyDevice(availableRamBytes, deviceTier, cpuCores)
        val modelProfile = classifyModel(modelSizeBytes, architecture)

        return when (deviceProfile) {
            DeviceClass.FLAGSHIP -> optimizeForFlagship(params, modelProfile, cpuCores)
            DeviceClass.HIGH_END -> optimizeForHighEnd(params, modelProfile, cpuCores)
            DeviceClass.MID_RANGE -> optimizeForMidRange(params, modelProfile)
            DeviceClass.ENTRY -> optimizeForEntry(params, modelProfile)
        }
    }

    /**
     * Flagship optimization (Samsung S25 Ultra, S24 Ultra, Pixel 9 Pro, etc.)
     * - Aggressive context lengths (8K-16K for small models)
     * - Quantized KV cache for memory efficiency
     * - Maximum thread utilization
     */
    private fun optimizeForFlagship(
        params: LoadParams,
        modelProfile: ModelClass,
        cpuCores: Int,
    ): LoadParams {
        val optimalThreads = when {
            cpuCores >= 8 -> 6 // Leave 2 cores for system
            cpuCores >= 6 -> 4
            else -> cpuCores - 1
        }.coerceAtLeast(2)

        return when (modelProfile) {
            ModelClass.TINY -> params.copy(
                contextLength = params.contextLength.coerceAtMost(8192),
                threadCount = optimalThreads.coerceAtMost(params.threadCount.coerceAtLeast(2)),
                useMmap = params.useMmap,
            )
            ModelClass.SMALL -> params.copy(
                contextLength = params.contextLength.coerceAtMost(4096),
                threadCount = optimalThreads.coerceAtMost(params.threadCount.coerceAtLeast(2)),
                useMmap = params.useMmap,
            )
            ModelClass.MEDIUM -> params.copy(
                contextLength = params.contextLength.coerceAtMost(4096),
                threadCount = optimalThreads.coerceAtMost(params.threadCount.coerceAtLeast(2)),
                useMmap = params.useMmap,
            )
            ModelClass.LARGE -> params.copy(
                contextLength = params.contextLength.coerceAtMost(2048),
                threadCount = optimalThreads.coerceAtMost(params.threadCount.coerceAtLeast(2)),
                useMmap = params.useMmap,
            )
            ModelClass.SPECIALIZED_ASR -> params.copy(
                contextLength = params.contextLength.coerceAtMost(2048),
                threadCount = optimalThreads.coerceAtMost(params.threadCount.coerceAtLeast(2)),
                kvCacheType = KvCacheType.F16,
                useMmap = params.useMmap,
            )
        }
    }

    /**
     * High-end optimization (Flagship devices from 1-2 years ago)
     */
    private fun optimizeForHighEnd(
        params: LoadParams,
        modelProfile: ModelClass,
        cpuCores: Int,
    ): LoadParams {
        val optimalThreads = (cpuCores - 2).coerceIn(2, 4)

        return when (modelProfile) {
            ModelClass.TINY -> params.copy(
                contextLength = params.contextLength.coerceAtMost(4096),
                threadCount = optimalThreads.coerceAtMost(params.threadCount.coerceAtLeast(2)),
                useMmap = params.useMmap,
            )
            ModelClass.SMALL -> params.copy(
                contextLength = params.contextLength.coerceAtMost(4096),
                threadCount = optimalThreads.coerceAtMost(params.threadCount.coerceAtLeast(2)),
                useMmap = params.useMmap,
            )
            ModelClass.MEDIUM -> params.copy(
                contextLength = params.contextLength.coerceAtMost(2048),
                threadCount = optimalThreads.coerceAtMost(params.threadCount.coerceAtLeast(2)),
                useMmap = params.useMmap,
            )
            ModelClass.LARGE -> params.copy(
                contextLength = params.contextLength.coerceAtMost(1024),
                threadCount = optimalThreads.coerceAtMost(params.threadCount.coerceAtLeast(2)),
                useMmap = params.useMmap,
            )
            ModelClass.SPECIALIZED_ASR -> params.copy(
                contextLength = params.contextLength.coerceAtMost(1024),
                threadCount = optimalThreads.coerceAtMost(params.threadCount.coerceAtLeast(2)),
                kvCacheType = KvCacheType.F16,
                useMmap = params.useMmap,
            )
        }
    }

    /**
     * Mid-range optimization
     */
    private fun optimizeForMidRange(
        params: LoadParams,
        modelProfile: ModelClass,
    ): LoadParams {
        return when (modelProfile) {
            ModelClass.TINY -> params.copy(
                contextLength = params.contextLength.coerceAtMost(2048),
                threadCount = params.threadCount.coerceAtMost(4),
                useMmap = params.useMmap,
            )
            ModelClass.SMALL -> params.copy(
                contextLength = params.contextLength.coerceAtMost(2048),
                threadCount = params.threadCount.coerceAtMost(4),
                useMmap = params.useMmap,
            )
            ModelClass.MEDIUM -> params.copy(
                contextLength = params.contextLength.coerceAtMost(1024),
                threadCount = params.threadCount.coerceAtMost(3),
                useMmap = params.useMmap,
            )
            ModelClass.LARGE -> params.copy(
                contextLength = params.contextLength.coerceAtMost(512),
                threadCount = params.threadCount.coerceAtMost(2),
                useMmap = false,
            )
            ModelClass.SPECIALIZED_ASR -> params.copy(
                contextLength = params.contextLength.coerceAtMost(1024),
                threadCount = params.threadCount.coerceAtMost(4),
                kvCacheType = KvCacheType.F16,
                useMmap = params.useMmap,
            )
        }
    }

    /**
     * Entry-level optimization
     */
    private fun optimizeForEntry(
        params: LoadParams,
        modelProfile: ModelClass,
    ): LoadParams {
        return params.copy(
            contextLength = params.contextLength.coerceAtMost(512),
            threadCount = params.threadCount.coerceAtMost(2),
            kvCacheType = if (modelProfile == ModelClass.SPECIALIZED_ASR) KvCacheType.F16 else params.kvCacheType,
            useMmap = false,
        )
    }

    private fun classifyDevice(
        availableRamBytes: Long,
        deviceTier: String,
        cpuCores: Int,
    ): DeviceClass {
        val availableGb = availableRamBytes / (1024.0 * 1024.0 * 1024.0)

        return when {
            availableGb >= 10.0 && cpuCores >= 8 && deviceTier == "HIGH" -> DeviceClass.FLAGSHIP
            availableGb >= 8.0 && cpuCores >= 8 -> DeviceClass.FLAGSHIP
            availableGb >= 6.0 && cpuCores >= 6 -> DeviceClass.HIGH_END
            availableGb >= 4.0 -> DeviceClass.MID_RANGE
            else -> DeviceClass.ENTRY
        }
    }

    private fun classifyModel(
        modelSizeBytes: Long,
        architecture: String?,
    ): ModelClass {
        val sizeMb = modelSizeBytes / (1024.0 * 1024.0)
        val arch = architecture?.lowercase() ?: ""

        return when {
            arch.contains("asr") || arch.contains("whisper") -> ModelClass.SPECIALIZED_ASR
            sizeMb < 1000 -> ModelClass.TINY // <1GB (1B params Q4)
            sizeMb < 2000 -> ModelClass.SMALL // 1-2GB (2B-3B params Q4)
            sizeMb < 4000 -> ModelClass.MEDIUM // 2-4GB (3B-7B params Q4)
            else -> ModelClass.LARGE // >4GB (7B+ params)
        }
    }

    enum class DeviceClass {
        FLAGSHIP,
        HIGH_END,
        MID_RANGE,
        ENTRY,
    }

    enum class ModelClass {
        TINY,
        SMALL,
        MEDIUM,
        LARGE,
        SPECIALIZED_ASR,
    }

    /**
     * Provides intelligent suggestions when loading fails.
     */
    fun suggestAlternatives(
        currentParams: LoadParams,
        availableRamBytes: Long,
        modelSizeBytes: Long,
    ): List<String> {
        val suggestions = mutableListOf<String>()
        val availableGb = availableRamBytes / (1024.0 * 1024.0 * 1024.0)
        val modelGb = modelSizeBytes / (1024.0 * 1024.0 * 1024.0)

        if (currentParams.contextLength > 2048) {
            suggestions.add("Reduce context length to 2048 or 1024 tokens in model settings")
        }

        if (currentParams.kvCacheType != KvCacheType.F16) {
            suggestions.add("Try F16 KV cache if this architecture does not support quantized KV")
        } else {
            suggestions.add("Try Q8_0 KV cache to lower memory usage if supported by the model")
        }

        if (modelGb > availableGb * 0.6) {
            suggestions.add(
                "Model requires ${String.format("%.1f", modelGb)} GB but only " +
                    "${String.format("%.1f", availableGb)} GB is available",
            )
            suggestions.add("Try a smaller quantization (e.g., Q4_K_S instead of Q4_K_M)")
        }

        if (currentParams.useMmap) {
            suggestions.add("Try disabling memory mapping (may help on some devices)")
        }

        suggestions.add("Close background apps and retry")

        return suggestions
    }
}
