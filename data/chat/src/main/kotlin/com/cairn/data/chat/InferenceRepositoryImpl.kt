package com.cairn.data.chat

import com.cairn.core.common.IoDispatcher
import com.cairn.core.database.dao.InstalledModelDao
import com.cairn.core.database.dao.ModelDao
import com.cairn.core.database.entity.InstalledModelEntity
import com.cairn.domain.catalog.GgufHeaderMetadataParser
import com.cairn.domain.compatibility.BenchmarkCalibrationAnalyzer
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.inference.ChatTemplateFormatter
import com.cairn.domain.inference.ContextWindowManager
import com.cairn.domain.inference.InferencePreflightChecker
import com.cairn.domain.model.BenchmarkRunOutcome
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatTurn
import com.cairn.domain.model.CrashSource
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.GgufHeaderInfo
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InferenceStreamEvent
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.model.SamplingParams
import com.cairn.domain.repository.BenchmarkRepository
import com.cairn.domain.repository.CrashLogRepository
import com.cairn.domain.repository.DeviceDiagnosticsRepository
import com.cairn.domain.repository.DeviceProfileRepository
import com.cairn.domain.repository.InferenceRepository
import com.cairn.domain.repository.SettingsRepository
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.TokenEvent
import com.cairn.inference.service.InferenceGateway
import com.cairn.inference.service.InferenceGatewayStatus
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Singleton
@Suppress("TooManyFunctions", "LongParameterList")
class InferenceRepositoryImpl @Inject constructor(
    private val installedModelDao: InstalledModelDao,
    private val modelDao: ModelDao,
    private val deviceProfileRepository: DeviceProfileRepository,
    private val settingsRepository: SettingsRepository,
    private val deviceDiagnosticsRepository: DeviceDiagnosticsRepository,
    private val crashLogRepository: CrashLogRepository,
    private val inferenceGateway: InferenceGateway,
    private val benchmarkRepository: BenchmarkRepository,
    private val preflightChecker: InferencePreflightChecker,
    private val templateFormatter: ChatTemplateFormatter,
    private val contextWindowManager: ContextWindowManager,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : InferenceRepository {

    private val repoScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val runtimeStatusState = MutableStateFlow(InferenceRuntimeStatus())
    private val stopRequested = AtomicBoolean(false)

    @Volatile
    private var activeInstalledModel: InstalledModel? = null

    @Volatile
    private var activeConfig: ModelInferenceConfig = ModelInferenceConfig()

    @Volatile
    private var activePreflightRamBytes: Long = 0L

    @Volatile
    private var previousFormattedPrompt: String? = null

    @Volatile
    private var lastThermalThrottled: Boolean = false

    @Volatile
    private var lastRecordedGatewayError: AppError? = null

    init {
        observeGatewayUpdates()
        observeIdleTimeoutUpdates()
    }

    override fun observeRuntimeStatus(): Flow<InferenceRuntimeStatus> = runtimeStatusState.asStateFlow()

    override suspend fun evaluatePreflight(
        installedModelId: String,
        configOverride: ModelInferenceConfig?,
    ): AppResult<InferencePreflightResult> = withContext(ioDispatcher) {
        val entity = installedModelDao.getById(installedModelId)
            ?: return@withContext AppResult.Failure(AppError.Unknown("Installed model not found."))
        val domainModel = entity.toDomainInstalledModel()
        val device = resolveDeviceProfile()
            ?: return@withContext AppResult.Failure(AppError.Unknown("Device profile unavailable."))
        val modelMeta = modelDao.getById(entity.modelId)
        val batteryTelemetry = deviceDiagnosticsRepository.captureBatteryTelemetry()
        val batteryThrottle = settingsRepository.observeSettings().firstOrNull()?.batterySaverThrottle ?: true
        val config = configOverride ?: domainModel.inferenceConfig
            ?: preflightChecker.defaultConfig(device, domainModel, batteryTelemetry, batteryThrottle)
        val header = readLocalGgufHeader(domainModel.localPath)
            ?: if (runtimeStatusState.value.loadedModelId == installedModelId) {
                inferenceGateway.statusState.value.lastHeader?.let {
                    GgufHeaderInfo(
                        formatVersion = it.version,
                        architecture = it.architecture,
                        contextLength = it.contextLength,
                        chatTemplate = it.chatTemplate,
                    )
                }
            } else {
                null
            }
        val shardsPresent = domainModel.shardPaths.isNotEmpty() &&
            domainModel.shardPaths.all { path -> File(path).let { it.exists() && it.isFile } }

        val result = preflightChecker.evaluate(
            device = device,
            installedModel = domainModel,
            config = config,
            headerInfo = header,
            architecture = modelMeta?.architecture,
            paramCount = modelMeta?.paramCount,
            shardsPresent = shardsPresent,
            batteryTelemetry = batteryTelemetry,
            batterySaverThrottleEnabled = batteryThrottle,
        )
        AppResult.Success(result)
    }

    override suspend fun loadModel(
        installedModelId: String,
        allowNotRecommended: Boolean,
        configOverride: ModelInferenceConfig?,
    ): AppResult<InferenceRuntimeStatus> = withContext(ioDispatcher) {
        val entity = installedModelDao.getById(installedModelId)
            ?: return@withContext AppResult.Failure(AppError.Unknown("Installed model not found."))
        val domainModel = entity.toDomainInstalledModel()
        val device = resolveDeviceProfile()
            ?: return@withContext AppResult.Failure(AppError.Unknown("Device profile unavailable."))
        val batteryTelemetry = deviceDiagnosticsRepository.captureBatteryTelemetry()
        val batteryThrottle = settingsRepository.observeSettings().firstOrNull()?.batterySaverThrottle ?: true
        val effectiveConfig = configOverride ?: domainModel.inferenceConfig
            ?: preflightChecker.defaultConfig(device, domainModel, batteryTelemetry, batteryThrottle)

        val preflight = when (val pf = evaluatePreflight(installedModelId, effectiveConfig)) {
            is AppResult.Success -> pf.data
            is AppResult.Failure -> return@withContext pf
        }

        val blockerError = checkPreflightGate(preflight, domainModel, allowNotRecommended)
        if (blockerError != null) {
            runtimeStatusState.update {
                it.copy(state = InferenceLifecycleState.ERROR, lastError = blockerError)
            }
            return@withContext AppResult.Failure(blockerError)
        }

        previousFormattedPrompt = null
        activeInstalledModel = domainModel
        activeConfig = effectiveConfig
        activePreflightRamBytes = preflight.estimatedRamBytes

        val loadParams = LoadParams(
            contextLength = preflight.effectiveContextLength,
            threadCount = preflight.effectiveThreadCount,
            useMmap = effectiveConfig.useMmap,
            gpuLayers = if (effectiveConfig.experimentalGpuEnabled) effectiveConfig.gpuLayers else 0,
            kvCacheType = effectiveConfig.kvCacheType,
            shardPaths = domainModel.shardPaths,
        )

        val modelMeta = modelDao.getById(entity.modelId)
        val localHeader = readLocalGgufHeader(domainModel.localPath)
        val resolvedArchitecture = localHeader?.architecture ?: modelMeta?.architecture

        val optimizedParams = optimizeLoadParams(
            params = loadParams,
            device = device,
            modelSizeBytes = domainModel.totalSizeBytes,
            architecture = resolvedArchitecture,
        )

        var loadFailure: AppError? = null
        inferenceGateway.load(domainModel.localPath, optimizedParams)
            .catch { err -> loadFailure = AppError.EngineCrash(technicalDetail = err.message) }
            .collect { loadState ->
                when (loadState) {
                    LoadState.Preparing -> runtimeStatusState.update {
                        it.copy(
                            state = InferenceLifecycleState.LOADING,
                            loadedModelId = domainModel.id,
                            loadedModelName = domainModel.displayName,
                            loadProgressFraction = 0.05f,
                            loadStageMessage = "Checking GGUF header…",
                            activeContextLength = optimizedParams.contextLength,
                            estimatedRamBytes = preflight.estimatedRamBytes,
                            kvCacheType = optimizedParams.kvCacheType,
                            lastError = null,
                        )
                    }
                    is LoadState.Progress -> runtimeStatusState.update {
                        it.copy(
                            state = InferenceLifecycleState.LOADING,
                            loadProgressFraction = loadState.fraction,
                            loadStageMessage = loadState.stage,
                        )
                    }
                    is LoadState.Ready -> runtimeStatusState.update {
                        it.copy(
                            state = InferenceLifecycleState.READY,
                            loadProgressFraction = 1f,
                            loadStageMessage = "Ready",
                            detectedChatTemplate = loadState.header.chatTemplate,
                            activeTemplatePreset = effectiveConfig.fallbackTemplate,
                            lastError = null,
                        )
                    }
                    is LoadState.Failed -> {
                        loadFailure = loadState.error
                    }
                }
            }

        val failure = loadFailure
        if (failure != null) {
            activeInstalledModel = null
            previousFormattedPrompt = null
            activePreflightRamBytes = 0L
            runtimeStatusState.update {
                it.copy(
                    state = InferenceLifecycleState.ERROR,
                    loadedModelId = null,
                    loadedModelName = null,
                    estimatedRamBytes = 0L,
                    lastError = failure,
                )
            }
            AppResult.Failure(failure)
        } else {
            AppResult.Success(runtimeStatusState.value)
        }
    }

    override fun generateTurn(
        turns: List<ChatTurn>,
        systemPrompt: String?,
        sampling: SamplingParams,
    ): Flow<InferenceStreamEvent> = flow {
        val loaded = activeInstalledModel
        val statusSnapshot = runtimeStatusState.value
        if (loaded == null || statusSnapshot.state != InferenceLifecycleState.READY) {
            emit(
                InferenceStreamEvent.Failed(
                    AppError.EngineCrash(technicalDetail = "No loaded model is ready for generation."),
                ),
            )
            return@flow
        }

        val loadedContext = statusSnapshot.activeContextLength.coerceAtLeast(512)
        val effectiveContext = sampling.contextLengthOverride
            ?.coerceIn(512, loadedContext)
            ?: loadedContext
        val contextFit = contextWindowManager.fitTurns(
            turns = turns,
            systemPrompt = systemPrompt,
            contextLength = effectiveContext,
            reserveOutputTokens = sampling.maxTokens,
        )
        val formatted = templateFormatter.format(
            turns = contextFit.keptTurns,
            systemPrompt = systemPrompt,
            preset = activeConfig.fallbackTemplate,
            metadataTemplate = statusSnapshot.detectedChatTemplate,
            modelNameHint = loaded.displayName,
            truncatedCount = contextFit.truncatedCount,
            estimatedTokens = contextFit.estimatedPromptTokens,
            nearingLimit = contextFit.nearingLimit,
            previousPrompt = if (activeConfig.reuseKvPrefixCache) previousFormattedPrompt else null,
        )
        previousFormattedPrompt = formatted.promptText
        stopRequested.set(false)
        emit(InferenceStreamEvent.Started(formatted))

        val request = GenerationRequest(
            prompt = formatted.promptText,
            maxTokens = sampling.maxTokens,
            temperature = sampling.temperature,
            topP = sampling.topP,
            topK = sampling.topK,
            repeatPenalty = sampling.repeatPenalty,
            stopSequences = formatted.stopSequences,
            reuseKvPrefix = activeConfig.reuseKvPrefixCache,
        )

        val builder = StringBuilder()
        var tokensCount = 0
        inferenceGateway.generate(request).collect { event ->
            when (event) {
                is TokenEvent.Token -> {
                    builder.append(event.text)
                    tokensCount++
                    emit(InferenceStreamEvent.Token(event.text, event.tokenId))
                }
                is TokenEvent.Done -> {
                    val reply = builder.toString()
                    if (stopRequested.getAndSet(false)) {
                        previousFormattedPrompt = null
                        emit(InferenceStreamEvent.Cancelled(reply, tokensCount))
                    } else {
                        previousFormattedPrompt = formatted.promptText + reply
                        if (event.stats.tokensGenerated > 0) {
                            persistBenchmark(
                                installedModelId = loaded.id,
                                contextLen = statusSnapshot.activeContextLength,
                                tokensPerSec = event.stats.tokensPerSecond,
                                ttftMs = event.stats.timeToFirstTokenMs,
                            )
                        }
                        emit(
                            InferenceStreamEvent.Completed(
                                fullText = reply,
                                tokensGenerated = event.stats.tokensGenerated,
                                tokensPerSecond = event.stats.tokensPerSecond,
                                ttftMs = event.stats.timeToFirstTokenMs,
                            ),
                        )
                    }
                }
                is TokenEvent.Error -> {
                    previousFormattedPrompt = null
                    if (stopRequested.getAndSet(false)) {
                        emit(InferenceStreamEvent.Cancelled(builder.toString(), tokensCount))
                    } else {
                        emit(InferenceStreamEvent.Failed(event.error))
                    }
                }
            }
        }
    }.flowOn(ioDispatcher)

    override suspend fun runQuickBenchmark(installedModelId: String): AppResult<BenchmarkRunOutcome> =
        withContext(ioDispatcher) {
            val currentStatus = runtimeStatusState.value
            val needsLoad = currentStatus.loadedModelId != installedModelId ||
                currentStatus.state != InferenceLifecycleState.READY
            if (needsLoad) {
                when (val loadRes = loadModel(installedModelId = installedModelId, allowNotRecommended = false)) {
                    is AppResult.Failure -> return@withContext loadRes
                    is AppResult.Success -> Unit
                }
            }
            val loaded = activeInstalledModel
                ?: return@withContext AppResult.Failure(
                    AppError.EngineCrash(technicalDetail = "Benchmark model did not stay ready in :inference."),
                )
            val benchmarkTurns = listOf(
                ChatTurn(
                    id = UUID.randomUUID().toString(),
                    role = ChatRole.USER,
                    content = "Respond concisely: count from 1 to 16.",
                ),
            )
            val benchmarkSampling = SamplingParams(
                maxTokens = 32,
                temperature = 0.0f,
                topP = 1.0f,
                topK = 1,
                repeatPenalty = 1.0f,
            )
            var outcome: AppResult<BenchmarkRunOutcome>? = null
            generateTurn(benchmarkTurns, systemPrompt = null, sampling = benchmarkSampling).collect { event ->
                when (event) {
                    is InferenceStreamEvent.Completed -> {
                        val device = deviceProfileRepository.observeDeviceProfile().firstOrNull()
                        val fingerprint =
                            device?.let { "${it.manufacturer}:${it.socModel}:${it.tier.name}" } ?: "unknown"
                        val summary = BenchmarkSummary(
                            id = UUID.randomUUID().toString(),
                            installedModelId = loaded.id,
                            deviceFingerprint = fingerprint,
                            tokensPerSec = event.tokensPerSecond,
                            ttftMs = event.ttftMs,
                            contextLen = runtimeStatusState.value.activeContextLength.coerceAtLeast(512),
                            createdAtMillis = System.currentTimeMillis(),
                        )
                        outcome = AppResult.Success(
                            BenchmarkRunOutcome(
                                summary = summary,
                                modelDisplayName = loaded.displayName,
                                meetsTtftTarget = event.ttftMs <= BenchmarkCalibrationAnalyzer.PRD_TTFT_TARGET_MS,
                            ),
                        )
                    }
                    is InferenceStreamEvent.Failed -> {
                        outcome = AppResult.Failure(event.error)
                    }
                    is InferenceStreamEvent.Cancelled -> {
                        outcome = AppResult.Failure(AppError.Unknown("Quick benchmark cancelled."))
                    }
                    is InferenceStreamEvent.Started, is InferenceStreamEvent.Token -> Unit
                }
            }
            outcome ?: AppResult.Failure(
                AppError.EngineCrash(technicalDetail = "Quick benchmark ended without completion event."),
            )
        }

    override suspend fun stopGeneration(): AppResult<Unit> = withContext(ioDispatcher) {
        stopRequested.set(true)
        inferenceGateway.stop()
        AppResult.Success(Unit)
    }

    override suspend fun unloadModel(): AppResult<Unit> = withContext(ioDispatcher) {
        stopRequested.set(true)
        inferenceGateway.unload()
        activeInstalledModel = null
        previousFormattedPrompt = null
        activePreflightRamBytes = 0L
        runtimeStatusState.update {
            it.copy(
                state = InferenceLifecycleState.IDLE,
                loadedModelId = null,
                loadedModelName = null,
                loadProgressFraction = 0f,
                loadStageMessage = null,
                activeContextLength = 0,
                estimatedRamBytes = 0L,
                detectedChatTemplate = null,
                sharedPrefixTokens = 0,
                lastError = null,
            )
        }
        AppResult.Success(Unit)
    }

    override suspend fun saveModelConfig(installedModelId: String, config: ModelInferenceConfig): AppResult<Unit> =
        withContext(ioDispatcher) {
            val encoded = json.encodeToString(config)
            installedModelDao.updateInferenceConfig(installedModelId, encoded)
            if (activeInstalledModel?.id == installedModelId) {
                activeConfig = config
            }
            AppResult.Success(Unit)
        }

    override suspend fun resetModelConfig(installedModelId: String): AppResult<ModelInferenceConfig> =
        withContext(ioDispatcher) {
            val entity = installedModelDao.getById(installedModelId)
                ?: return@withContext AppResult.Failure(AppError.Unknown("Installed model not found."))
            val device = resolveDeviceProfile()
            val defaults = preflightChecker.defaultConfig(device, entity.toDomainInstalledModel())
            installedModelDao.updateInferenceConfig(installedModelId, json.encodeToString(defaults))
            if (activeInstalledModel?.id == installedModelId) {
                activeConfig = defaults
            }
            AppResult.Success(defaults)
        }

    override fun defaultConfigForDevice(installedModelId: String): ModelInferenceConfig =
        preflightChecker.defaultConfig(device = null, installedModel = null)

    private fun observeGatewayUpdates() {
        repoScope.launch {
            inferenceGateway.statusState.collect { gwStatus ->
                applyGatewayStatus(gwStatus)
            }
        }
    }

    private fun observeIdleTimeoutUpdates() {
        repoScope.launch {
            settingsRepository.observeSettings()
                .catch { /* keep default */ }
                .collect { settings ->
                    inferenceGateway.setIdleTimeoutMinutes(settings.idleUnloadMinutes)
                }
        }
    }

    private fun applyGatewayStatus(gwStatus: InferenceGatewayStatus) {
        val lifecycle = when (gwStatus.state) {
            InferenceState.IDLE -> InferenceLifecycleState.IDLE
            InferenceState.LOADING -> InferenceLifecycleState.LOADING
            InferenceState.READY -> InferenceLifecycleState.READY
            InferenceState.GENERATING -> InferenceLifecycleState.GENERATING
            InferenceState.STOPPING -> InferenceLifecycleState.STOPPING
            InferenceState.UNLOADING -> InferenceLifecycleState.UNLOADING
            InferenceState.ERROR -> InferenceLifecycleState.ERROR
        }
        lastThermalThrottled = gwStatus.thermalWarning != null
        val err = gwStatus.lastError
        if (err is AppError.EngineCrash && err !== lastRecordedGatewayError) {
            lastRecordedGatewayError = err
            repoScope.launch {
                crashLogRepository.recordCrash(
                    source = CrashSource.INFERENCE_PROCESS,
                    summary = "Isolated :inference runtime stopped",
                    rawTrace = err.technicalDetail ?: err.code,
                )
            }
        }
        val clearedByUnload = lifecycle == InferenceLifecycleState.IDLE
        if (clearedByUnload) {
            activeInstalledModel = null
            previousFormattedPrompt = null
            activePreflightRamBytes = 0L
        }
        runtimeStatusState.update { current ->
            current.copy(
                state = lifecycle,
                loadedModelId = if (clearedByUnload) null else current.loadedModelId,
                loadedModelName = if (clearedByUnload) null else current.loadedModelName,
                estimatedRamBytes = if (clearedByUnload) 0L else activePreflightRamBytes,
                kvCacheType = gwStatus.stats.kvCacheType,
                detectedChatTemplate = gwStatus.lastHeader?.chatTemplate ?: current.detectedChatTemplate,
                sharedPrefixTokens = gwStatus.stats.sharedPrefixTokens,
                lastTokensPerSecond = gwStatus.stats.tokensPerSecond,
                lastTimeToFirstTokenMs = gwStatus.stats.timeToFirstTokenMs,
                lastTokensGenerated = gwStatus.stats.tokensGenerated,
                backendInfo = gwStatus.backendInfo,
                thermalWarning = gwStatus.thermalWarning,
                lastError = gwStatus.lastError,
            )
        }
    }

    private suspend fun resolveDeviceProfile(): DeviceProfile? {
        val cached = deviceProfileRepository.observeDeviceProfile().firstOrNull()
        if (cached != null) return cached
        return when (val probed = deviceProfileRepository.analyzeDevice(forceRefresh = false)) {
            is AppResult.Success -> probed.data
            is AppResult.Failure -> null
        }
    }

    private fun checkPreflightGate(
        preflight: InferencePreflightResult,
        model: InstalledModel,
        allowNotRecommended: Boolean,
    ): AppError? = when {
        preflight.isBlocked -> AppError.UnsupportedArchitecture(
            architecture = model.quantization ?: model.displayName,
            technicalDetail = preflight.suggestion ?: preflight.warnings.firstOrNull(),
        )
        preflight.requiresRiskConfirmation && !allowNotRecommended -> AppError.OutOfMemory(
            estimatedBytes = preflight.estimatedRamBytes,
            availableBytes = preflight.usableRamBudgetBytes,
            technicalDetail = preflight.suggestion,
        )
        else -> null
    }

    private suspend fun persistBenchmark(
        installedModelId: String,
        contextLen: Int,
        tokensPerSec: Double,
        ttftMs: Long,
    ) {
        val device = deviceProfileRepository.observeDeviceProfile().firstOrNull()
        val fingerprint = device?.let { "${it.manufacturer}:${it.socModel}:${it.tier.name}" } ?: "unknown"
        benchmarkRepository.recordBenchmark(
            BenchmarkSummary(
                id = UUID.randomUUID().toString(),
                installedModelId = installedModelId,
                deviceFingerprint = fingerprint,
                tokensPerSec = tokensPerSec,
                ttftMs = ttftMs,
                contextLen = contextLen,
                createdAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    private fun InstalledModelEntity.toDomainInstalledModel(): InstalledModel {
        val parsedPaths = runCatching {
            json.decodeFromString<List<String>>(shardPathsJson)
        }.getOrDefault(emptyList()).ifEmpty {
            if (localPath.isNotBlank()) listOf(localPath) else emptyList()
        }
        val parsedStatus = runCatching {
            InstalledModelStatus.valueOf(status)
        }.getOrDefault(InstalledModelStatus.NEEDS_VERIFICATION)
        val parsedConfig = inferenceConfigJson?.let { raw ->
            runCatching { json.decodeFromString<ModelInferenceConfig>(raw) }.getOrNull()
        }
        return InstalledModel(
            id = id,
            modelId = modelId,
            repoId = repoId.ifBlank { modelId },
            fileGroupId = fileGroupId,
            displayName = displayName.ifBlank { localPath.substringAfterLast('/') },
            quantization = quantization,
            revision = revision,
            localPath = localPath,
            shardPaths = parsedPaths,
            shardCount = shardCount.coerceAtLeast(parsedPaths.size.coerceAtLeast(1)),
            totalSizeBytes = totalSizeBytes,
            installedAtMillis = installedAt,
            verifiedAtMillis = verifiedAt,
            status = parsedStatus,
            isDefault = isDefault,
            sha256Verified = sha256Verified,
            isLocalImport = isLocalImport,
            license = license,
            inferenceConfig = parsedConfig,
        )
    }

    private fun readLocalGgufHeader(localPath: String): GgufHeaderInfo? {
        if (localPath.isBlank() || localPath.contains("..")) return null
        val file = File(localPath)
        if (!file.exists() || !file.isFile || file.length() < 24L) return null
        return runCatching {
            val bytesToRead = file.length().coerceAtMost(64L * 1024L).toInt()
            val prefix = ByteArray(bytesToRead)
            file.inputStream().use { input ->
                var offset = 0
                while (offset < bytesToRead) {
                    val read = input.read(prefix, offset, bytesToRead - offset)
                    if (read <= 0) break
                    offset += read
                }
                if (offset < 24) null else headerMetadataParser.parse(prefix.copyOf(offset))
            }
        }.getOrNull()
    }

    /**
     * Applies safe device-aware upper clamps without inflating explicit user or recovery settings.
     */
    private fun optimizeLoadParams(
        params: LoadParams,
        device: DeviceProfile,
        modelSizeBytes: Long,
        architecture: String?,
    ): LoadParams {
        val isFlagship = device.availableRamBytes > 10L * 1024 * 1024 * 1024 &&
            device.cpuFeatures.coreCount >= 8 &&
            device.tier == com.cairn.domain.model.DeviceTier.HIGH

        if (!isFlagship) {
            return params
        }

        val modelSizeGb = modelSizeBytes / (1024.0 * 1024.0 * 1024.0)
        val arch = architecture?.lowercase().orEmpty()
        val isAsr = arch.contains("asr") || arch.contains("whisper")
        val maxFlagshipThreads = (device.cpuFeatures.coreCount - 2).coerceIn(4, 6)
        val safeThreads = params.threadCount.coerceAtMost(maxFlagshipThreads)

        return when {
            isAsr -> params.copy(
                contextLength = params.contextLength.coerceAtMost(2048),
                threadCount = safeThreads,
                kvCacheType = com.cairn.domain.model.KvCacheType.F16,
            )
            modelSizeGb < 2.0 -> params.copy(
                contextLength = params.contextLength.coerceAtMost(8192),
                threadCount = safeThreads,
            )
            modelSizeGb < 4.0 -> params.copy(
                contextLength = params.contextLength.coerceAtMost(4096),
                threadCount = safeThreads,
            )
            else -> params.copy(
                contextLength = params.contextLength.coerceAtMost(2048),
                threadCount = safeThreads,
            )
        }
    }

    private val headerMetadataParser = GgufHeaderMetadataParser()
}
