package com.cairn.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class CompatibilityLabel {
    EXCELLENT,
    GOOD,
    LIMITED,
    NOT_RECOMMENDED,
    UNSUPPORTED,
    EXPERIMENTAL,
}

@Serializable
enum class DeviceTier {
    ENTRY,
    MID,
    HIGH,
}

@Serializable
enum class ThermalLevel {
    NONE,
    LIGHT,
    MODERATE,
    SEVERE,
    CRITICAL,
    UNKNOWN,
}

@Serializable
enum class DeviceProbeStatus {
    COMPLETE,
    PARTIAL,
}

@Serializable
data class CpuFeatures(
    val hasNeon: Boolean,
    val hasDotProd: Boolean,
    val hasI8mm: Boolean,
    val hasFp16: Boolean,
    val coreCount: Int,
    val architecture: String,
    val cpuInfoReadable: Boolean,
)

@Serializable
data class BackendAvailability(
    val cpuAvailable: Boolean,
    val vulkanAvailable: Boolean,
    val vulkanVersion: String? = null,
    val nnapiAvailable: Boolean,
    val openClAvailable: Boolean,
)

@Serializable
data class DeviceProfile(
    val id: String = "current",
    val manufacturer: String,
    val modelName: String,
    val socModel: String,
    val androidVersion: String,
    val sdkInt: Int,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val lowMemory: Boolean,
    val totalStorageBytes: Long,
    val freeStorageBytes: Long,
    val supportedAbis: List<String>,
    val supportsArm64: Boolean,
    val cpuFeatures: CpuFeatures,
    val backends: BackendAvailability,
    val thermalLevel: ThermalLevel,
    val tier: DeviceTier,
    val probeStatus: DeviceProbeStatus,
    val probeWarnings: List<String> = emptyList(),
    val capturedAtMillis: Long,
) {
    val recommendedParameterRange: String
        get() = when (tier) {
            DeviceTier.ENTRY -> "1B – 2B (Q4_K_M)"
            DeviceTier.MID -> "1B – 3B (Q4_K_M)"
            DeviceTier.HIGH -> "7B – 8B (Q4_K_M)"
        }
}

@Serializable
enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM,
}

@Serializable
data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val wifiOnlyDownloads: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val idleUnloadMinutes: Int = 10,
    val dynamicColorEnabled: Boolean = false,
    val telemetryOptIn: Boolean = false,
    val batterySaverThrottle: Boolean = true,
)

@Serializable
enum class ActiveModelStatus {
    NO_MODEL,
    IDLE,
    LOADING,
    READY,
    GENERATING,
    ERROR,
}

@Serializable
data class NetworkStatus(
    val isOnline: Boolean = true,
    val isWifi: Boolean = false,
    val isAirplaneMode: Boolean = false,
)
