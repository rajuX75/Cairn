package com.cairn.core.device

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import com.cairn.core.common.IoDispatcher
import com.cairn.domain.model.BatteryTelemetry
import com.cairn.domain.model.MemorySnapshot
import com.cairn.domain.model.ThermalLevel
import com.cairn.domain.repository.DeviceDiagnosticsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

@Singleton
class AndroidDeviceDiagnosticsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : DeviceDiagnosticsRepository {

    private val batteryState = MutableStateFlow(readBatteryTelemetry())
    private val memoryState = MutableStateFlow(readMemorySnapshot(lastTrim = null))

    @Volatile
    private var lastTrimLevel: Int? = null

    override fun observeBatteryTelemetry(): Flow<BatteryTelemetry> = batteryState.asStateFlow()

    override fun observeMemorySnapshot(): Flow<MemorySnapshot> = memoryState.asStateFlow()

    override suspend fun captureBatteryTelemetry(): BatteryTelemetry = withContext(ioDispatcher) {
        readBatteryTelemetry().also { batteryState.value = it }
    }

    override suspend fun captureMemorySnapshot(): MemorySnapshot = withContext(ioDispatcher) {
        readMemorySnapshot(lastTrim = lastTrimLevel).also { memoryState.value = it }
    }

    override suspend fun trimCaches(): MemorySnapshot = withContext(ioDispatcher) {
        runCatching {
            val cacheDir = context.cacheDir
            if (cacheDir != null && cacheDir.exists()) {
                deleteSafeCacheChildren(cacheDir)
            }
        }
        readMemorySnapshot(lastTrim = lastTrimLevel).also { memoryState.value = it }
    }

    override fun recordMemoryTrimLevel(level: Int) {
        lastTrimLevel = level
        memoryState.value = readMemorySnapshot(lastTrim = level)
    }

    private fun readBatteryTelemetry(): BatteryTelemetry {
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val batteryManager = runCatching {
            context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        }.getOrNull()
        val powerManager = runCatching {
            context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        }.getOrNull()

        val rawLevel = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val rawScale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val intentPct = if (rawLevel >= 0 && rawScale > 0) {
            ((rawLevel * 100f) / rawScale.toFloat()).toInt().coerceIn(0, 100)
        } else {
            null
        }
        val propertyPct = runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        }.getOrNull()?.takeIf { it in 0..100 }
        val levelPercent = intentPct ?: propertyPct ?: 100

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            runCatching { batteryManager?.isCharging == true }.getOrDefault(false)

        val isPowerSaveMode = runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false)
        val thermalLevel = readThermalLevel(powerManager)

        return BatteryTelemetry(
            levelPercent = levelPercent,
            isCharging = isCharging,
            isPowerSaveMode = isPowerSaveMode,
            thermalLevel = thermalLevel,
            capturedAtMillis = System.currentTimeMillis(),
        )
    }

    private fun readMemorySnapshot(lastTrim: Int?): MemorySnapshot {
        val runtime = Runtime.getRuntime()
        val jvmUsed = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)
        val jvmMax = runtime.maxMemory().coerceAtLeast(0L)
        val nativeAllocated = runCatching { Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L) }
            .getOrDefault(0L)

        val activityManager = runCatching {
            context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        }.getOrNull()
        val sysInfo = ActivityManager.MemoryInfo()
        val hasSysInfo = runCatching {
            activityManager?.getMemoryInfo(sysInfo)
            activityManager != null
        }.getOrDefault(false)

        val totalPssBytes = runCatching {
            val info = activityManager?.getProcessMemoryInfo(intArrayOf(Process.myPid()))?.firstOrNull()
            val kb = info?.totalPss?.toLong()?.coerceAtLeast(0L) ?: 0L
            kb * BYTES_PER_KIB
        }.getOrDefault(0L)

        return MemorySnapshot(
            appJvmUsedBytes = jvmUsed,
            appJvmMaxBytes = jvmMax,
            nativeHeapAllocatedBytes = nativeAllocated,
            totalPssBytes = totalPssBytes,
            systemAvailableRamBytes = if (hasSysInfo) sysInfo.availMem.coerceAtLeast(0L) else 0L,
            systemTotalRamBytes = if (hasSysInfo) sysInfo.totalMem.coerceAtLeast(0L) else 0L,
            isLowMemory = hasSysInfo && sysInfo.lowMemory,
            lastTrimLevel = lastTrim,
            capturedAtMillis = System.currentTimeMillis(),
        )
    }

    private fun readThermalLevel(powerManager: PowerManager?): ThermalLevel {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || powerManager == null) return ThermalLevel.UNKNOWN
        return runCatching {
            when (powerManager.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> ThermalLevel.NONE
                PowerManager.THERMAL_STATUS_LIGHT -> ThermalLevel.LIGHT
                PowerManager.THERMAL_STATUS_MODERATE -> ThermalLevel.MODERATE
                PowerManager.THERMAL_STATUS_SEVERE -> ThermalLevel.SEVERE
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN,
                -> ThermalLevel.CRITICAL
                else -> ThermalLevel.UNKNOWN
            }
        }.getOrDefault(ThermalLevel.UNKNOWN)
    }

    private fun deleteSafeCacheChildren(cacheRoot: File) {
        val canonicalRoot = cacheRoot.canonicalFile
        cacheRoot.listFiles().orEmpty().forEach { child ->
            val resolved = runCatching { child.canonicalFile }.getOrNull() ?: return@forEach
            if (resolved.path.startsWith(canonicalRoot.path + File.separator)) {
                resolved.deleteRecursively()
            }
        }
    }

    companion object {
        private const val BYTES_PER_KIB = 1024L
    }
}
