package com.cairn.core.device

import com.cairn.domain.model.DeviceTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceProfileHeuristicsTest {

    @Test
    fun `classifyTier assigns ENTRY, MID, and HIGH by RAM and ABI`() {
        assertEquals(DeviceTier.ENTRY, DeviceProfileHeuristics.classifyTier(4_000_000_000L, supportsArm64 = true))
        assertEquals(DeviceTier.MID, DeviceProfileHeuristics.classifyTier(6_000_000_000L, supportsArm64 = true))
        assertEquals(DeviceTier.MID, DeviceProfileHeuristics.classifyTier(8_000_000_000L, supportsArm64 = true))
        assertEquals(DeviceTier.HIGH, DeviceProfileHeuristics.classifyTier(12_000_000_000L, supportsArm64 = true))
        assertEquals(DeviceTier.ENTRY, DeviceProfileHeuristics.classifyTier(16_000_000_000L, supportsArm64 = false))
    }

    @Test
    fun `parseCpuInfo extracts ARM64 NEON, dotprod, i8mm, and fp16 flags`() {
        val sample = """
            processor   : 0
            BogoMIPS    : 38.40
            Features    : fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp asimddp i8mm
        """.trimIndent()

        val features = DeviceProfileHeuristics.parseCpuInfo(
            rawCpuInfo = sample,
            coreCount = 8,
            primaryAbi = "arm64-v8a",
        )

        assertTrue(features.cpuInfoReadable)
        assertTrue(features.hasNeon)
        assertTrue(features.hasDotProd)
        assertTrue(features.hasI8mm)
        assertTrue(features.hasFp16)
        assertEquals(8, features.coreCount)
    }

    @Test
    fun `parseCpuInfo falls back conservatively when proc cpuinfo is restricted`() {
        val features = DeviceProfileHeuristics.parseCpuInfo(
            rawCpuInfo = null,
            coreCount = 6,
            primaryAbi = "arm64-v8a",
        )

        assertFalse(features.cpuInfoReadable)
        assertTrue(features.hasNeon)
        assertFalse(features.hasDotProd)
        assertFalse(features.hasI8mm)
    }

    @Test
    fun `formatVulkanVersion decodes packed Vulkan version integer`() {
        val vulkan130 = (1 shl 22) or (3 shl 12) or 0
        assertEquals("1.3.0", DeviceProfileHeuristics.formatVulkanVersion(vulkan130))
    }
}
