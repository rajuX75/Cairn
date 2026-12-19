package com.cairn.core.device

import com.cairn.domain.model.CpuFeatures
import com.cairn.domain.model.DeviceTier

/**
 * Pure, testable parsers and heuristics for device hardware profiling.
 */
object DeviceProfileHeuristics {
    // Android reports slightly less than nominal RAM (e.g., 5.5 GiB on a 6 GB phone, ~11.1 GiB on a 12 GB phone).
    private const val GIB: Long = 1024L * 1024L * 1024L
    private const val MID_TIER_THRESHOLD_BYTES: Long = 5_500_000_000L // ~5.12 GiB nominal 6 GB class
    private const val HIGH_TIER_THRESHOLD_BYTES: Long = 10_500_000_000L // ~9.8 GiB nominal 12 GB+ class

    fun classifyTier(totalRamBytes: Long, supportsArm64: Boolean): DeviceTier {
        if (!supportsArm64) return DeviceTier.ENTRY
        return when {
            totalRamBytes >= HIGH_TIER_THRESHOLD_BYTES -> DeviceTier.HIGH
            totalRamBytes >= MID_TIER_THRESHOLD_BYTES -> DeviceTier.MID
            else -> DeviceTier.ENTRY
        }
    }

    fun parseCpuInfo(rawCpuInfo: String?, coreCount: Int, primaryAbi: String): CpuFeatures {
        if (rawCpuInfo.isNullOrBlank()) {
            // ARMv8-A mandates NEON (ASIMD) on arm64-v8a even if /proc/cpuinfo is restricted.
            val isArm64 = primaryAbi.equals("arm64-v8a", ignoreCase = true)
            return CpuFeatures(
                hasNeon = isArm64,
                hasDotProd = false,
                hasI8mm = false,
                hasFp16 = false,
                coreCount = coreCount.coerceAtLeast(1),
                architecture = primaryAbi,
                cpuInfoReadable = false,
            )
        }

        val featureTokens = rawCpuInfo
            .lineSequence()
            .filter { line ->
                val lower = line.lowercase()
                lower.startsWith("features") || lower.startsWith("flags")
            }
            .flatMap { line ->
                line.substringAfter(':', "")
                    .trim()
                    .split(Regex("\\s+"))
                    .asSequence()
            }
            .map { it.lowercase() }
            .toSet()

        val isArm64 = primaryAbi.equals("arm64-v8a", ignoreCase = true)
        return CpuFeatures(
            hasNeon = isArm64 || "asimd" in featureTokens || "neon" in featureTokens,
            hasDotProd = "asimddp" in featureTokens || "dotprod" in featureTokens,
            hasI8mm = "i8mm" in featureTokens,
            hasFp16 = "fphp" in featureTokens || "asimdhp" in featureTokens || "fp16" in featureTokens,
            coreCount = coreCount.coerceAtLeast(1),
            architecture = primaryAbi,
            cpuInfoReadable = true,
        )
    }

    fun formatVulkanVersion(rawVersion: Int): String {
        val major = (rawVersion ushr 22) and 0x3FF
        val minor = (rawVersion ushr 12) and 0x3FF
        val patch = rawVersion and 0xFFF
        return "$major.$minor.$patch"
    }

    fun bytesToGiB(bytes: Long): Double = bytes.toDouble() / GIB.toDouble()
}
