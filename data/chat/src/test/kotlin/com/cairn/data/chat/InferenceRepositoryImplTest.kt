package com.cairn.data.chat

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.cairn.core.database.CairnDatabase
import com.cairn.core.database.entity.InstalledModelEntity
import com.cairn.core.database.entity.ModelEntity
import com.cairn.domain.compatibility.CompatibilityEvaluator
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.inference.ChatTemplateFormatter
import com.cairn.domain.inference.ContextWindowManager
import com.cairn.domain.inference.InferencePreflightChecker
import com.cairn.domain.model.BackendAvailability
import com.cairn.domain.model.BatteryTelemetry
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatTurn
import com.cairn.domain.model.CpuFeatures
import com.cairn.domain.model.CrashReport
import com.cairn.domain.model.CrashSource
import com.cairn.domain.model.DeviceProbeStatus
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.DeviceTier
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferenceStreamEvent
import com.cairn.domain.model.KvCacheType
import com.cairn.domain.model.MemorySnapshot
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.ThermalLevel
import com.cairn.domain.model.UserSettings
import com.cairn.domain.repository.CrashLogRepository
import com.cairn.domain.repository.DeviceDiagnosticsRepository
import com.cairn.domain.repository.DeviceProfileRepository
import com.cairn.domain.repository.SettingsRepository
import com.cairn.inference.api.EngineStats
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.GgufHeaderSummary
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.TokenEvent
import com.cairn.inference.service.InferenceGateway
import com.cairn.inference.service.InferenceGatewayStatus
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InferenceRepositoryImplTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: CairnDatabase
    private lateinit var gateway: FakeInferenceGateway
    private lateinit var deviceRepo: FakeDeviceProfileRepository
    private lateinit var repository: InferenceRepositoryImpl

    private lateinit var diagnosticsRepo: FakeDiagnosticsRepository
    private lateinit var crashLogRepo: FakeCrashLogRepository
    private lateinit var benchmarkRepo: BenchmarkRepositoryImpl

    private val dispatcher = UnconfinedTestDispatcher()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CairnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        gateway = FakeInferenceGateway()
        deviceRepo = FakeDeviceProfileRepository(sampleDevice(supportsArm64 = true, totalGb = 8.0, availGb = 5.5))
        diagnosticsRepo = FakeDiagnosticsRepository()
        crashLogRepo = FakeCrashLogRepository()
        benchmarkRepo = BenchmarkRepositoryImpl(db.benchmarkResultDao(), dispatcher)
        repository = InferenceRepositoryImpl(
            installedModelDao = db.installedModelDao(),
            modelDao = db.modelDao(),
            deviceProfileRepository = deviceRepo,
            settingsRepository = FakeSettingsRepository(),
            deviceDiagnosticsRepository = diagnosticsRepo,
            crashLogRepository = crashLogRepo,
            inferenceGateway = gateway,
            benchmarkRepository = benchmarkRepo,
            preflightChecker = InferencePreflightChecker(CompatibilityEvaluator()),
            templateFormatter = ChatTemplateFormatter(),
            contextWindowManager = ContextWindowManager(),
            json = json,
            ioDispatcher = dispatcher,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `blocks UNSUPPORTED devices and requires explicit confirmation for NOT_RECOMMENDED`() = runTest {
        val gguf = tempFolder.newFile("qwen.gguf").apply { writeBytes(ByteArray(32)) }
        seedModel("inst-1", gguf, sizeBytes = 1_500_000_000L)

        deviceRepo.profile.value = sampleDevice(supportsArm64 = false, totalGb = 8.0, availGb = 6.0)
        val blocked = repository.loadModel("inst-1")
        assertTrue(blocked is AppResult.Failure)
        assertTrue((blocked as AppResult.Failure).error is AppError.UnsupportedArchitecture)

        deviceRepo.profile.value = sampleDevice(supportsArm64 = true, totalGb = 4.0, availGb = 2.0)
        seedModel("inst-big", gguf, sizeBytes = 4_000_000_000L)
        val gated = repository.loadModel("inst-big", allowNotRecommended = false)
        assertTrue(gated is AppResult.Failure)
        assertTrue((gated as AppResult.Failure).error is AppError.OutOfMemory)

        val forced = repository.loadModel("inst-big", allowNotRecommended = true)
        assertTrue(forced is AppResult.Success)
    }

    @Test
    fun `loads, streams tokens, records benchmark, and persists per-model config`() = runTest {
        val gguf = tempFolder.newFile("tiny-3b.gguf").apply { writeBytes(ByteArray(32)) }
        seedModel("inst-ok", gguf, sizeBytes = 1_800_000_000L)

        val customConfig = ModelInferenceConfig(
            threadCount = 6,
            kvCacheType = KvCacheType.Q8_0,
            defaultContextLength = 2048,
        )
        assertTrue(repository.saveModelConfig("inst-ok", customConfig) is AppResult.Success)
        val loaded = repository.loadModel("inst-ok")
        assertTrue(loaded is AppResult.Success)
        assertEquals(KvCacheType.Q8_0, gateway.lastLoadParams?.kvCacheType)
        assertEquals(InferenceLifecycleState.READY, repository.observeRuntimeStatus().first().state)

        val events = repository.generateTurn(
            turns = listOf(ChatTurn("u1", ChatRole.USER, "Hello Cairn")),
            systemPrompt = "Be brief.",
        ).toList()
        assertTrue(events.any { it is InferenceStreamEvent.Completed })

        val benchmarks = db.benchmarkResultDao().observeForInstalledModel("inst-ok").first()
        assertEquals(1, benchmarks.size)
        assertEquals(22.5, benchmarks.first().tokensPerSec, 0.01)

        val reset = repository.resetModelConfig("inst-ok")
        assertTrue(reset is AppResult.Success)
    }

    @Test
    fun `caps threads during power saver, runs quick benchmark, and records inference crashes locally`() = runTest {
        val gguf = tempFolder.newFile("bench-3b.gguf").apply { writeBytes(ByteArray(32)) }
        seedModel("inst-bench", gguf, sizeBytes = 1_500_000_000L)
        repository.saveModelConfig("inst-bench", ModelInferenceConfig(threadCount = 6, defaultContextLength = 2048))

        diagnosticsRepo.battery.value = BatteryTelemetry(
            levelPercent = 12,
            isCharging = false,
            isPowerSaveMode = true,
            thermalLevel = ThermalLevel.NONE,
            capturedAtMillis = 10L,
        )
        val benchOutcome = repository.runQuickBenchmark("inst-bench")
        assertTrue(benchOutcome is AppResult.Success)
        val outcome = (benchOutcome as AppResult.Success).data
        assertEquals(22.5, outcome.summary.tokensPerSec, 0.01)
        assertTrue(outcome.meetsTtftTarget)
        assertEquals(2, gateway.lastLoadParams?.threadCount)
        assertEquals(1, benchmarkRepo.observeAllBenchmarks().first().size)

        benchmarkRepo.clearBenchmarks()
        assertEquals(0, benchmarkRepo.observeAllBenchmarks().first().size)

        gateway.emitCrash()
        assertTrue(crashLogRepo.recorded.isNotEmpty())
        assertEquals(CrashSource.INFERENCE_PROCESS, crashLogRepo.recorded.first().source)
    }

    @Test
    fun `flagship device preserves explicit reduced context and F16 KV cache`() = runTest {
        val gguf = tempFolder.newFile("small-qwen.gguf").apply { writeBytes(ByteArray(32)) }
        seedModel("inst-flagship", gguf, sizeBytes = 1_500_000_000L)
        deviceRepo.profile.value = sampleDevice(
            supportsArm64 = true,
            totalGb = 12.0,
            availGb = 11.0,
        ).copy(tier = DeviceTier.HIGH)

        val reduced = ModelInferenceConfig(
            threadCount = 4,
            kvCacheType = KvCacheType.F16,
            defaultContextLength = 1024,
        )
        val result = repository.loadModel("inst-flagship", configOverride = reduced)
        assertTrue(result is AppResult.Success)
        assertEquals(1024, gateway.lastLoadParams?.contextLength)
        assertEquals(KvCacheType.F16, gateway.lastLoadParams?.kvCacheType)
        assertEquals(1024, repository.observeRuntimeStatus().first().activeContextLength)
    }

    private suspend fun seedModel(id: String, file: File, sizeBytes: Long) {
        db.modelDao().upsert(
            ModelEntity(
                id = "org/model-$id",
                repoId = "org/model-$id",
                author = "org",
                name = "model-$id",
                license = "apache-2.0",
                gated = false,
                pipelineTag = "text-generation",
                architecture = "llama",
                paramCount = 3_000_000_000L,
                contextLength = 4096,
                lastSynced = 1L,
            ),
        )
        db.installedModelDao().upsert(
            InstalledModelEntity(
                id = id,
                modelId = "org/model-$id",
                fileGroupId = "grp-$id",
                localPath = file.absolutePath,
                installedAt = 100L,
                verifiedAt = 100L,
                status = "READY",
                isDefault = true,
                repoId = "org/model-$id",
                displayName = file.name,
                quantization = "Q4_K_M",
                shardCount = 1,
                shardPathsJson = json.encodeToString(listOf(file.absolutePath)),
                totalSizeBytes = sizeBytes,
                sha256Verified = true,
                isLocalImport = false,
            ),
        )
    }

    private class FakeInferenceGateway : InferenceGateway {
        private val status = MutableStateFlow(InferenceGatewayStatus())
        override val statusState: StateFlow<InferenceGatewayStatus> = status.asStateFlow()
        var lastLoadParams: LoadParams? = null

        override fun load(modelPath: String, params: LoadParams): Flow<LoadState> = flow {
            lastLoadParams = params
            emit(LoadState.Preparing)
            emit(LoadState.Progress(0.5f, "Mapping"))
            val header = GgufHeaderSummary(version = 3, tensorCount = 16, metadataKvCount = 4, fileSizeBytes = 32)
            status.value = status.value.copy(state = InferenceState.READY, lastHeader = header, backendInfo = "cpu")
            emit(LoadState.Ready(header))
        }

        override fun generate(request: GenerationRequest): Flow<TokenEvent> = flow {
            emit(TokenEvent.Token("Offline ", 1))
            emit(TokenEvent.Token("response.", 2))
            emit(
                TokenEvent.Done(
                    EngineStats(
                        state = InferenceState.READY,
                        tokensGenerated = 2,
                        tokensPerSecond = 22.5,
                        timeToFirstTokenMs = 35L,
                    ),
                ),
            )
        }

        override suspend fun stop() = Unit

        override suspend fun unload() {
            status.value = status.value.copy(state = InferenceState.IDLE, lastHeader = null)
        }

        fun emitCrash() {
            status.value = status.value.copy(
                state = InferenceState.ERROR,
                lastError = AppError.EngineCrash(exitCode = 139, technicalDetail = "Native worker terminated"),
            )
        }

        override suspend fun setIdleTimeoutMinutes(minutes: Int) = Unit
    }

    private class FakeDeviceProfileRepository(initial: DeviceProfile) : DeviceProfileRepository {
        val profile = MutableStateFlow(initial)
        override fun observeDeviceProfile(): Flow<DeviceProfile?> = profile
        override suspend fun analyzeDevice(forceRefresh: Boolean): AppResult<DeviceProfile> =
            AppResult.Success(profile.value)
    }

    private class FakeSettingsRepository : SettingsRepository {
        private val settings = MutableStateFlow(UserSettings())
        override fun observeSettings(): Flow<UserSettings> = settings
        override suspend fun setThemeMode(themeMode: ThemeMode) = Unit
        override suspend fun setWifiOnlyDownloads(wifiOnly: Boolean) = Unit
        override suspend fun setOnboardingCompleted(completed: Boolean) = Unit
        override suspend fun setIdleUnloadMinutes(minutes: Int) = Unit
        override suspend fun setDynamicColorEnabled(enabled: Boolean) = Unit
        override suspend fun setBatterySaverThrottle(enabled: Boolean) {
            settings.value = settings.value.copy(batterySaverThrottle = enabled)
        }
    }

    private class FakeDiagnosticsRepository : DeviceDiagnosticsRepository {
        val battery = MutableStateFlow(BatteryTelemetry(levelPercent = 85))
        private val memory = MutableStateFlow(MemorySnapshot())
        override fun observeBatteryTelemetry(): Flow<BatteryTelemetry> = battery
        override fun observeMemorySnapshot(): Flow<MemorySnapshot> = memory
        override suspend fun captureBatteryTelemetry(): BatteryTelemetry = battery.value
        override suspend fun captureMemorySnapshot(): MemorySnapshot = memory.value
        override suspend fun trimCaches(): MemorySnapshot = memory.value
        override fun recordMemoryTrimLevel(level: Int) = Unit
    }

    private class FakeCrashLogRepository : CrashLogRepository {
        val recorded = mutableListOf<CrashReport>()
        private val flow = MutableStateFlow<List<CrashReport>>(emptyList())
        override fun observeCrashReports(): Flow<List<CrashReport>> = flow
        override suspend fun recordCrash(
            source: CrashSource,
            summary: String,
            rawTrace: String,
        ): AppResult<CrashReport> {
            val report = CrashReport(
                id = "c-${recorded.size}",
                source = source,
                summary = summary,
                sanitizedTrace = rawTrace,
                appVersion = "0.7.0",
                sdkInt = 35,
                deviceSummary = "Test",
                timestampMillis = 1L,
            )
            recorded += report
            flow.value = recorded.toList()
            return AppResult.Success(report)
        }
        override suspend fun acknowledgeAll(): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun clearAll(): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun buildRedactedBundle(
            device: DeviceProfile?,
            memory: MemorySnapshot,
            battery: BatteryTelemetry,
            benchmarks: List<BenchmarkSummary>,
        ): String = "bundle"
    }

    private fun sampleDevice(supportsArm64: Boolean, totalGb: Double, availGb: Double): DeviceProfile = DeviceProfile(
        manufacturer = "Test",
        modelName = "Device",
        socModel = "SoC",
        androidVersion = "15",
        sdkInt = 35,
        totalRamBytes = (totalGb * 1024 * 1024 * 1024).toLong(),
        availableRamBytes = (availGb * 1024 * 1024 * 1024).toLong(),
        lowMemory = false,
        totalStorageBytes = 128L * 1024 * 1024 * 1024,
        freeStorageBytes = 32L * 1024 * 1024 * 1024,
        supportedAbis = if (supportsArm64) listOf("arm64-v8a") else listOf("x86_64"),
        supportsArm64 = supportsArm64,
        cpuFeatures = CpuFeatures(true, true, true, true, 8, "aarch64", true),
        backends = BackendAvailability(true, true, null, false, false),
        thermalLevel = ThermalLevel.NONE,
        tier = DeviceTier.MID,
        probeStatus = DeviceProbeStatus.COMPLETE,
        capturedAtMillis = 1L,
    )
}
