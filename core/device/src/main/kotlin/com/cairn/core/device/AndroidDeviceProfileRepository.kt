package com.cairn.core.device

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import com.cairn.core.common.IoDispatcher
import com.cairn.core.database.dao.DeviceProfileDao
import com.cairn.core.database.entity.DeviceProfileEntity
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BackendAvailability
import com.cairn.domain.model.CpuFeatures
import com.cairn.domain.model.DeviceProbeStatus
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.ThermalLevel
import com.cairn.domain.repository.DeviceDiagnosticsRepository
import com.cairn.domain.repository.DeviceProfileRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val MAX_CPUINFO_BYTES = 64 * 1024

@Singleton
class AndroidDeviceProfileRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val deviceProfileDao: DeviceProfileDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : DeviceProfileRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun observeDeviceProfile(): Flow<DeviceProfile?> = runCatching {
        deviceProfileDao
            .observeLatest()
            .map { entity ->
                entity?.let { runCatching { json.decodeFromString<DeviceProfile>(it.json) }.getOrNull() }
            }
            .catch { emit(null) }
    }.getOrElse { flowOf(null) }

    override suspend fun analyzeDevice(forceRefresh: Boolean): AppResult<DeviceProfile> = withContext(ioDispatcher) {
        if (!forceRefresh) {
            val cached = runCatchingExceptCancellation { deviceProfileDao.getLatest() }.getOrNull()
            val decoded = cached?.let { runCatching { json.decodeFromString<DeviceProfile>(it.json) }.getOrNull() }
            if (decoded != null) {
                return@withContext AppResult.Success(decoded)
            }
        }

        val probeResult = runCatchingExceptCancellation {
            val warnings = mutableListOf<String>()
            val memory = probeMemory(warnings)
            val storage = probeStorage(warnings)
            val supportedAbis = runCatching { Build.SUPPORTED_ABIS?.filterNotNull().orEmpty() }
                .getOrElse {
                    warnings += "Supported ABI list could not be read."
                    emptyList()
                }
            val primaryAbi = supportedAbis.firstOrNull().orEmpty().ifBlank { "unknown" }
            val supportsArm64 = supportedAbis.any { it.equals("arm64-v8a", ignoreCase = true) }
            val cpuFeatures = probeCpuInfo(primaryAbi, warnings)
            val backends = probeBackends(warnings)
            val thermalLevel = probeThermalStatus(warnings)
            val socModel = resolveSocModel()
            val tier = DeviceProfileHeuristics.classifyTier(
                totalRamBytes = memory.totalBytes,
                supportsArm64 = supportsArm64,
            )

            val profile = DeviceProfile(
                manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() },
                modelName = Build.MODEL.orEmpty(),
                socModel = socModel,
                androidVersion = Build.VERSION.RELEASE.orEmpty(),
                sdkInt = Build.VERSION.SDK_INT,
                totalRamBytes = memory.totalBytes,
                availableRamBytes = memory.availableBytes,
                lowMemory = memory.lowMemory,
                totalStorageBytes = storage.totalBytes,
                freeStorageBytes = storage.freeBytes,
                supportedAbis = supportedAbis,
                supportsArm64 = supportsArm64,
                cpuFeatures = cpuFeatures,
                backends = backends,
                thermalLevel = thermalLevel,
                tier = tier,
                probeStatus = if (warnings.isEmpty()) DeviceProbeStatus.COMPLETE else DeviceProbeStatus.PARTIAL,
                probeWarnings = warnings,
                capturedAtMillis = System.currentTimeMillis(),
            )

            runCatchingExceptCancellation {
                deviceProfileDao.upsert(
                    DeviceProfileEntity(
                        id = profile.id,
                        json = json.encodeToString(profile),
                        capturedAt = profile.capturedAtMillis,
                    ),
                )
            }

            profile
        }

        probeResult.fold(
            onSuccess = { AppResult.Success(it) },
            onFailure = { throwable ->
                AppResult.Failure(AppError.Unknown(technicalDetail = throwable.message))
            },
        )
    }

    private fun probeMemory(warnings: MutableList<String>): MemoryProbe {
        return runCatching {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (activityManager == null) {
                warnings += "ActivityManager unavailable; RAM metrics could not be read."
                return@runCatching MemoryProbe(0L, 0L, false)
            }
            val memInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memInfo)
            val total = memInfo.totalMem.coerceAtLeast(0L)
            val available = memInfo.availMem.coerceIn(0L, total.coerceAtLeast(memInfo.availMem.coerceAtLeast(0L)))
            MemoryProbe(totalBytes = total, availableBytes = available, lowMemory = memInfo.lowMemory)
        }.getOrElse {
            warnings += "RAM probe failed on this device."
            MemoryProbe(0L, 0L, false)
        }
    }

    private fun probeStorage(warnings: MutableList<String>): StorageProbe = runCatching {
        val candidateDirs = listOfNotNull(
            context.filesDir?.apply { if (!exists()) mkdirs() },
            context.cacheDir?.apply { if (!exists()) mkdirs() },
            context.dataDir,
        )
        val targetDir = candidateDirs.firstOrNull { it.exists() }
            ?: error("No accessible app storage directory found.")
        val stat = StatFs(targetDir.absolutePath)
        val total = stat.totalBytes.coerceAtLeast(0L)
        val free = stat.availableBytes.coerceIn(0L, total.coerceAtLeast(stat.availableBytes.coerceAtLeast(0L)))
        StorageProbe(totalBytes = total, freeBytes = free)
    }.getOrElse {
        warnings += "Storage probe failed for app-private directory."
        StorageProbe(0L, 0L)
    }

    private fun probeCpuInfo(primaryAbi: String, warnings: MutableList<String>): CpuFeatures {
        val rawCpuInfo = runCatching {
            val cpuFile = File("/proc/cpuinfo")
            if (!cpuFile.exists() || !cpuFile.canRead()) {
                null
            } else {
                cpuFile.inputStream().use { input ->
                    val buffer = ByteArray(MAX_CPUINFO_BYTES)
                    var offset = 0
                    while (offset < MAX_CPUINFO_BYTES) {
                        val read = input.read(buffer, offset, MAX_CPUINFO_BYTES - offset)
                        if (read <= 0) break
                        offset += read
                    }
                    if (offset > 0) String(buffer, 0, offset, Charsets.UTF_8) else null
                }
            }
        }.getOrNull()

        if (rawCpuInfo == null) {
            warnings += "/proc/cpuinfo is restricted on this device; CPU extensions are conservative estimates."
        }

        val coreCount = runCatching { Runtime.getRuntime().availableProcessors().coerceAtLeast(1) }.getOrDefault(1)
        return DeviceProfileHeuristics.parseCpuInfo(
            rawCpuInfo = rawCpuInfo,
            coreCount = coreCount,
            primaryAbi = primaryAbi,
        )
    }

    private fun probeBackends(warnings: MutableList<String>): BackendAvailability {
        val pm = runCatching { context.packageManager }.getOrNull()
        val hasVulkan = runCatching {
            pm?.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL) == true
        }.getOrElse {
            warnings += "Vulkan feature query failed."
            false
        }

        val vulkanVersion = if (hasVulkan) {
            runCatching {
                pm?.systemAvailableFeatures
                    ?.asSequence()
                    ?.filterNotNull()
                    ?.firstOrNull { feature -> feature.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION }
                    ?.version
                    ?.let { DeviceProfileHeuristics.formatVulkanVersion(it) }
            }.getOrElse {
                warnings += "Vulkan hardware version could not be inspected."
                null
            }
        } else {
            null
        }

        val hasOpenCl = runCatching {
            listOf(
                "/system/vendor/lib64/libOpenCL.so",
                "/vendor/lib64/libOpenCL.so",
                "/system/lib64/libOpenCL.so",
            ).any { path -> File(path).exists() }
        }.getOrDefault(false)

        return BackendAvailability(
            cpuAvailable = true,
            vulkanAvailable = hasVulkan,
            vulkanVersion = vulkanVersion,
            nnapiAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P,
            openClAvailable = hasOpenCl,
        )
    }

    private fun probeThermalStatus(warnings: MutableList<String>): ThermalLevel {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ThermalLevel.UNKNOWN
        return runCatching {
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                ?: return@runCatching ThermalLevel.UNKNOWN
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
        }.getOrElse {
            warnings += "Thermal status could not be queried."
            ThermalLevel.UNKNOWN
        }
    }

    private fun resolveSocModel(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val soc = runCatching { Build.SOC_MODEL }.getOrNull()
            if (!soc.isNullOrBlank() && !soc.equals("unknown", ignoreCase = true)) {
                return soc
            }
        }
        return Build.HARDWARE.takeIf { !it.isNullOrBlank() } ?: Build.BOARD.orEmpty()
    }

    private inline fun <T> runCatchingExceptCancellation(block: () -> T): Result<T> =
        runCatching(block).onFailure { error ->
            if (error is CancellationException) throw error
        }

    private data class MemoryProbe(val totalBytes: Long, val availableBytes: Long, val lowMemory: Boolean)

    private data class StorageProbe(val totalBytes: Long, val freeBytes: Long)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DeviceBindingsModule {
    @Binds
    @Singleton
    abstract fun bindDeviceProfileRepository(impl: AndroidDeviceProfileRepository): DeviceProfileRepository

    @Binds
    @Singleton
    abstract fun bindDeviceDiagnosticsRepository(impl: AndroidDeviceDiagnosticsRepository): DeviceDiagnosticsRepository
}
