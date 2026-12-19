package com.cairn.domain.repository

import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BatteryTelemetry
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.CrashReport
import com.cairn.domain.model.CrashSource
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.MemorySnapshot
import com.cairn.domain.model.NetworkStatus
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.UserSettings
import kotlinx.coroutines.flow.Flow

interface DeviceProfileRepository {
    fun observeDeviceProfile(): Flow<DeviceProfile?>
    suspend fun analyzeDevice(forceRefresh: Boolean = false): AppResult<DeviceProfile>
}

interface SettingsRepository {
    fun observeSettings(): Flow<UserSettings>
    suspend fun setThemeMode(themeMode: ThemeMode)
    suspend fun setWifiOnlyDownloads(wifiOnly: Boolean)
    suspend fun setOnboardingCompleted(completed: Boolean)
    suspend fun setIdleUnloadMinutes(minutes: Int)
    suspend fun setDynamicColorEnabled(enabled: Boolean)
    suspend fun setBatterySaverThrottle(enabled: Boolean)
}

interface ConnectivityRepository {
    fun observeNetworkStatus(): Flow<NetworkStatus>
    fun currentNetworkStatus(): NetworkStatus
}

interface DeviceDiagnosticsRepository {
    fun observeBatteryTelemetry(): Flow<BatteryTelemetry>
    fun observeMemorySnapshot(): Flow<MemorySnapshot>
    suspend fun captureBatteryTelemetry(): BatteryTelemetry
    suspend fun captureMemorySnapshot(): MemorySnapshot
    suspend fun trimCaches(): MemorySnapshot
    fun recordMemoryTrimLevel(level: Int)
}

interface CrashLogRepository {
    fun observeCrashReports(): Flow<List<CrashReport>>
    suspend fun recordCrash(source: CrashSource, summary: String, rawTrace: String): AppResult<CrashReport>
    suspend fun acknowledgeAll(): AppResult<Unit>
    suspend fun clearAll(): AppResult<Unit>
    suspend fun buildRedactedBundle(
        device: DeviceProfile?,
        memory: MemorySnapshot,
        battery: BatteryTelemetry,
        benchmarks: List<BenchmarkSummary>,
    ): String
}
