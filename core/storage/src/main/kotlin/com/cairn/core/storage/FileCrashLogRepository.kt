package com.cairn.core.storage

import android.content.Context
import android.os.Build
import com.cairn.core.common.ByteFormatter
import com.cairn.core.common.IoDispatcher
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BatteryTelemetry
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.CrashReport
import com.cairn.domain.model.CrashSource
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.MemorySnapshot
import com.cairn.domain.repository.CrashLogRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Singleton
class FileCrashLogRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : CrashLogRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val mutex = Mutex()
    private val reportsState = MutableStateFlow<List<CrashReport>>(emptyList())

    @Volatile
    private var uncaughtHandlerInstalled = false

    init {
        reportsState.value = loadReportsSync()
    }

    private val crashDir: File
        get() = File(File(context.filesDir, "diagnostics"), "crashes").apply { mkdirs() }

    override fun observeCrashReports(): Flow<List<CrashReport>> = reportsState.asStateFlow()

    fun installUncaughtExceptionHandler() {
        if (uncaughtHandlerInstalled) return
        synchronized(this) {
            if (uncaughtHandlerInstalled) return
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    val stack = StringWriter().also { writer ->
                        throwable.printStackTrace(PrintWriter(writer))
                    }.toString()
                    val summary = "${throwable::class.java.simpleName}: ${throwable.message.orEmpty()}"
                    writeReportSync(
                        source = CrashSource.UNCAUGHT_EXCEPTION,
                        summary = summary,
                        rawTrace = "Thread: ${thread.name}\n$stack",
                    )
                }
                previous?.uncaughtException(thread, throwable)
            }
            uncaughtHandlerInstalled = true
        }
    }

    override suspend fun recordCrash(source: CrashSource, summary: String, rawTrace: String): AppResult<CrashReport> =
        withContext(ioDispatcher) {
            mutex.withLock {
                runCatching {
                    val report = writeReportSync(source = source, summary = summary, rawTrace = rawTrace)
                    reportsState.value = loadReportsSync()
                    AppResult.Success(report)
                }.getOrElse { err ->
                    AppResult.Failure(AppError.Unknown(err.message))
                }
            }
        }

    override suspend fun acknowledgeAll(): AppResult<Unit> = withContext(ioDispatcher) {
        mutex.withLock {
            runCatching {
                val updated = loadReportsSync().map { report ->
                    if (report.acknowledged) report else report.copy(acknowledged = true)
                }
                updated.forEach { report -> writeExistingReportSync(report) }
                reportsState.value = updated
                AppResult.Success(Unit)
            }.getOrElse { err ->
                AppResult.Failure(AppError.Unknown(err.message))
            }
        }
    }

    override suspend fun clearAll(): AppResult<Unit> = withContext(ioDispatcher) {
        mutex.withLock {
            runCatching {
                val canonicalDir = crashDir.canonicalFile
                crashDir.listFiles().orEmpty().forEach { file ->
                    val resolved = runCatching { file.canonicalFile }.getOrNull()
                    if (resolved != null && resolved.path.startsWith(canonicalDir.path + File.separator)) {
                        resolved.delete()
                    }
                }
                reportsState.value = emptyList()
                AppResult.Success(Unit)
            }.getOrElse { err ->
                AppResult.Failure(AppError.Unknown(err.message))
            }
        }
    }

    override suspend fun buildRedactedBundle(
        device: DeviceProfile?,
        memory: MemorySnapshot,
        battery: BatteryTelemetry,
        benchmarks: List<BenchmarkSummary>,
    ): String = withContext(ioDispatcher) {
        val reports = reportsState.value
        buildString {
            appendLine("=== Cairn Local Diagnostics Bundle (Redacted) ===")
            appendLine("App version: ${resolveAppVersion()}")
            appendLine("Android SDK: ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE.orEmpty()})")
            appendLine(
                "Device tier: ${device?.tier?.name ?: "UNKNOWN"} | " +
                    "SoC: ${device?.socModel ?: "unknown"} | " +
                    "arm64: ${device?.supportsArm64 ?: false}",
            )
            appendLine(
                "Memory footprint: ${ByteFormatter.formatBytes(memory.estimatedAppFootprintBytes)} " +
                    "(idle target <= 150 MB) | " +
                    "Avail RAM: ${ByteFormatter.formatBytes(memory.systemAvailableRamBytes)}",
            )
            appendLine(
                "Battery & thermal: ${battery.levelPercent}% " +
                    "(charging=${battery.isCharging}, powerSave=${battery.isPowerSaveMode}, " +
                    "thermal=${battery.thermalLevel.name})",
            )
            appendLine("Recent benchmarks (${benchmarks.size}):")
            benchmarks.take(5).forEach { bench ->
                appendLine(
                    "  - ${bench.contextLen} ctx: " +
                        "%.1f tok/s | %d ms TTFT".format(bench.tokensPerSec, bench.ttftMs),
                )
            }
            appendLine("Local crash logs (${reports.size}):")
            if (reports.isEmpty()) {
                appendLine("  - None recorded")
            } else {
                reports.take(MAX_CRASH_FILES).forEach { report ->
                    appendLine("  - [${report.source.name}] ${report.summary}")
                    appendLine("    ${report.sanitizedTrace.replace("\n", " | ").take(320)}")
                }
            }
        }.let { CairnCrashSanitizer.sanitizeTrace(it) }
    }

    private fun writeReportSync(source: CrashSource, summary: String, rawTrace: String): CrashReport {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val report = CrashReport(
            id = id,
            source = source,
            summary = CairnCrashSanitizer.sanitizeSummary(summary),
            sanitizedTrace = CairnCrashSanitizer.sanitizeTrace(rawTrace),
            appVersion = resolveAppVersion(),
            sdkInt = Build.VERSION.SDK_INT,
            deviceSummary = "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}".trim().ifEmpty { "Android" },
            timestampMillis = now,
            acknowledged = false,
        )
        writeExistingReportSync(report)
        pruneOldCrashFilesSync()
        return report
    }

    private fun writeExistingReportSync(report: CrashReport) {
        val canonicalDir = crashDir.canonicalFile
        val safeId = report.id.replace(Regex("[^A-Za-z0-9_-]"), "").ifEmpty { "crash" }
        val target = File(canonicalDir, "crash_${report.timestampMillis}_$safeId.json").canonicalFile
        check(target.path.startsWith(canonicalDir.path + File.separator)) {
            "Unsafe crash log path."
        }
        val encoded = json.encodeToString(report).take(MAX_FILE_BYTES)
        target.writeText(encoded, Charsets.UTF_8)
    }

    private fun loadReportsSync(): List<CrashReport> {
        val canonicalDir = crashDir.canonicalFile
        return crashDir.listFiles()
            ?.asSequence()
            ?.filter { file ->
                val canonical = runCatching { file.canonicalFile }.getOrNull()
                file.isFile &&
                    file.name.endsWith(".json") &&
                    canonical != null &&
                    canonical.path.startsWith(canonicalDir.path + File.separator)
            }
            ?.mapNotNull { file ->
                runCatching { json.decodeFromString<CrashReport>(file.readText(Charsets.UTF_8)) }.getOrNull()
            }
            ?.sortedByDescending { it.timestampMillis }
            ?.take(MAX_CRASH_FILES)
            ?.toList()
            .orEmpty()
    }

    private fun pruneOldCrashFilesSync() {
        val canonicalDir = crashDir.canonicalFile
        val files = crashDir.listFiles()
            ?.filter { file ->
                val canonical = runCatching { file.canonicalFile }.getOrNull()
                file.isFile &&
                    file.name.endsWith(".json") &&
                    canonical != null &&
                    canonical.path.startsWith(canonicalDir.path + File.separator)
            }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        files.drop(MAX_CRASH_FILES).forEach { old -> old.delete() }
    }

    private fun resolveAppVersion(): String = runCatching {
        val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        pInfo.versionName ?: "unknown"
    }.getOrDefault("unknown")

    companion object {
        private const val MAX_CRASH_FILES = 5
        private const val MAX_FILE_BYTES = 32 * 1024
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class StorageBindingsModule {
    @Binds
    @Singleton
    abstract fun bindCrashLogRepository(impl: FileCrashLogRepository): CrashLogRepository
}
