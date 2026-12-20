package com.cairn.inference.llamacpp

import com.cairn.core.common.IoDispatcher
import com.cairn.domain.error.AppError
import com.cairn.domain.model.GgufHeaderInfo
import com.cairn.inference.api.EngineStats
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.GgufHeaderSummary
import com.cairn.inference.api.InferenceEngine
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.ModelFormat
import com.cairn.inference.api.TokenEvent
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Full on-device llama.cpp [InferenceEngine] backed by [NativeLlamaBridge].
 * Strict offline guarantees: zero network imports, bounds-checked GGUF validation, safe UTF-8
 * streaming, stop-sequence holdback, and stop-before-unload lifecycle safety.
 */
@Singleton
class LlamaCppEngine @Inject constructor(
    private val nativeBridge: NativeLlamaBridge,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : InferenceEngine {

    override val engineId: String = "llamacpp-b5120"
    override val supportedFormats: Set<ModelFormat> = setOf(ModelFormat.GGUF)

    private val lifecycleMutex = Mutex()
    private val nativeHandle = AtomicLong(0L)
    private val stopRequested = AtomicBoolean(false)

    @Volatile
    private var currentStats: EngineStats = EngineStats(
        state = InferenceState.IDLE,
        nativeLibraryLoaded = nativeBridge.isNativeLibraryLoaded,
        llamaCppCompiledIn = nativeBridge.isLlamaCppCompiled,
        backendInfo = nativeBridge.backendInfo,
    )

    override fun load(modelPath: String, params: LoadParams): Flow<LoadState> = flow {
        emit(LoadState.Preparing)
        unloadInternal()

        val validation = validateAndInspect(modelPath, params)
        if (validation is ValidationResult.Invalid) {
            updateState(InferenceState.ERROR)
            emit(LoadState.Failed(validation.error))
            return@flow
        }
        val valid = validation as ValidationResult.Valid

        emit(LoadState.Progress(fraction = 0.25f, stage = "Validated GGUF header"))
        if (!nativeBridge.isNativeLibraryLoaded || !nativeBridge.isLlamaCppCompiled) {
            val detail = nativeBridge.getLastLoadError() ?: nativeBridge.backendInfo
            updateState(InferenceState.ERROR)
            emit(
                LoadState.Failed(
                    AppError.UnsupportedArchitecture(
                        architecture = "llama.cpp-native",
                        technicalDetail = detail,
                    ),
                ),
            )
            return@flow
        }

        emit(LoadState.Progress(fraction = 0.55f, stage = "Loading model weights into memory"))
        val handle = lifecycleMutex.withLock {
            nativeBridge.loadModel(
                modelPath = modelPath,
                contextLength = params.contextLength,
                threadCount = params.threadCount,
                useMmap = params.useMmap,
                gpuLayers = params.gpuLayers,
                kvCacheOrdinal = params.kvCacheType.ordinal,
                reusePrefix = true,
            )
        }

        if (handle == 0L) {
            val reason = nativeBridge.getLastLoadError() ?: "llama_model_load_from_file returned null"
            updateState(InferenceState.ERROR)
            emit(
                LoadState.Failed(
                    AppError.InvalidModelFile(
                        reason = "Failed to initialize llama.cpp model context.",
                        technicalDetail = reason,
                    ),
                ),
            )
            return@flow
        }

        nativeHandle.set(handle)
        val mergedHeader = GgufHeaderValidator.mergeMetadata(
            base = valid.header,
            nativeMeta = nativeBridge.getLoadedMetadata(handle),
            parsedMeta = valid.parsedMetadata,
        )

        currentStats = EngineStats(
            state = InferenceState.READY,
            kvCacheType = params.kvCacheType,
            nativeLibraryLoaded = nativeBridge.isNativeLibraryLoaded,
            llamaCppCompiledIn = nativeBridge.isLlamaCppCompiled,
            backendInfo = nativeBridge.backendInfo,
        )
        emit(LoadState.Progress(fraction = 0.95f, stage = "Preparing context"))
        emit(LoadState.Ready(mergedHeader))
    }.flowOn(ioDispatcher)

    override fun generate(request: GenerationRequest): Flow<TokenEvent> = channelFlow {
        val handle = nativeHandle.get()
        if (handle == 0L) {
            updateState(InferenceState.ERROR)
            send(
                TokenEvent.Error(
                    AppError.EngineCrash(technicalDetail = "No model loaded in LlamaCppEngine."),
                ),
            )
            return@channelFlow
        }

        stopRequested.set(false)
        updateState(InferenceState.GENERATING)
        val buffer = StreamingUtf8StopBuffer(request.stopSequences)
        val startNanos = System.nanoTime()
        var firstTokenNanos = 0L
        var emittedTokens = 0

        val resultCode = try {
            nativeBridge.generate(
                handle = handle,
                prompt = request.prompt,
                maxTokens = request.maxTokens,
                temperature = request.temperature,
                topP = request.topP,
                topK = request.topK,
                repeatPenalty = request.repeatPenalty,
                callback = NativeTokenCallback { bytes, tokenId ->
                    if (stopRequested.get()) return@NativeTokenCallback false
                    val piece = buffer.pushBytes(bytes)
                    if (piece.isNotEmpty()) {
                        if (firstTokenNanos == 0L) {
                            firstTokenNanos = System.nanoTime()
                        }
                        emittedTokens++
                        trySend(TokenEvent.Token(piece, tokenId))
                    }
                    !stopRequested.get() && !buffer.hitStopSequence
                },
            )
        } catch (ce: CancellationException) {
            nativeBridge.stop(handle)
            updateState(InferenceState.READY)
            throw ce
        }

        val tail = buffer.flush()
        if (tail.isNotEmpty() && !stopRequested.get()) {
            if (firstTokenNanos == 0L) {
                firstTokenNanos = System.nanoTime()
            }
            emittedTokens++
            send(TokenEvent.Token(tail, -1))
        }

        val finishNanos = System.nanoTime()
        val elapsedSec = ((finishNanos - startNanos) / 1_000_000_000.0).coerceAtLeast(0.001)
        val ttftMs = if (firstTokenNanos > 0L) {
            ((firstTokenNanos - startNanos) / 1_000_000L).coerceAtLeast(0L)
        } else {
            0L
        }

        if (resultCode < 0 && !stopRequested.get()) {
            val error = mapNativeError(resultCode)
            updateState(InferenceState.ERROR)
            send(TokenEvent.Error(error))
            return@channelFlow
        }

        val totalGenerated = if (resultCode >= 0) resultCode else emittedTokens
        val tps = if (totalGenerated > 0) totalGenerated / elapsedSec else 0.0
        val doneStats = currentStats.copy(
            state = InferenceState.READY,
            tokensGenerated = totalGenerated,
            tokensPerSecond = tps,
            timeToFirstTokenMs = ttftMs,
            nativeLibraryLoaded = nativeBridge.isNativeLibraryLoaded,
            llamaCppCompiledIn = nativeBridge.isLlamaCppCompiled,
            backendInfo = nativeBridge.backendInfo,
        )
        currentStats = doneStats
        send(TokenEvent.Done(doneStats))
    }.flowOn(ioDispatcher)

    override suspend fun stop() {
        stopRequested.set(true)
        val handle = nativeHandle.get()
        if (handle != 0L) {
            updateState(InferenceState.STOPPING)
            nativeBridge.stop(handle)
            updateState(InferenceState.READY)
        }
    }

    override suspend fun unload() {
        unloadInternal()
    }

    override fun stats(): EngineStats = currentStats.copy(
        nativeLibraryLoaded = nativeBridge.isNativeLibraryLoaded,
        llamaCppCompiledIn = nativeBridge.isLlamaCppCompiled,
        backendInfo = nativeBridge.backendInfo,
    )

    private suspend fun unloadInternal() {
        stopRequested.set(true)
        val existing = nativeHandle.getAndSet(0L)
        if (existing != 0L) {
            updateState(InferenceState.UNLOADING)
            nativeBridge.stop(existing)
            lifecycleMutex.withLock {
                nativeBridge.unload(existing)
            }
        }
        currentStats = EngineStats(
            state = InferenceState.IDLE,
            nativeLibraryLoaded = nativeBridge.isNativeLibraryLoaded,
            llamaCppCompiledIn = nativeBridge.isLlamaCppCompiled,
            backendInfo = nativeBridge.backendInfo,
        )
    }

    private fun validateAndInspect(modelPath: String, params: LoadParams): ValidationResult {
        if (!GgufHeaderValidator.isSafePath(modelPath)) {
            return ValidationResult.Invalid(
                AppError.InvalidModelFile(
                    reason = "Model path is invalid or contains unsafe segments.",
                    technicalDetail = modelPath,
                ),
            )
        }

        if (params.shardPaths.any { !GgufHeaderValidator.isSafePath(it) }) {
            return ValidationResult.Invalid(
                AppError.InvalidModelFile(
                    reason = "One or more shard paths are invalid.",
                    technicalDetail = modelPath,
                ),
            )
        }

        val parsedPair = GgufHeaderValidator.inspectFile(modelPath) ?: return ValidationResult.Invalid(
            AppError.InvalidModelFile(
                reason = "File is missing or does not contain a valid GGUF v2/v3 header.",
                technicalDetail = modelPath,
            ),
        )
        val nativeHeader = nativeBridge.inspectGgufHeader(modelPath)
        val summary = if (nativeHeader != null) {
            GgufHeaderSummary(
                version = nativeHeader.version,
                tensorCount = nativeHeader.tensorCount,
                metadataKvCount = nativeHeader.metadataKvCount,
                fileSizeBytes = nativeHeader.fileSizeBytes,
                architecture = parsedPair.second?.architecture,
                contextLength = parsedPair.second?.contextLength,
                chatTemplate = parsedPair.second?.chatTemplate,
            )
        } else {
            parsedPair.first
        }
        return ValidationResult.Valid(summary, parsedPair.second)
    }

    private fun mapNativeError(code: Int): AppError = when (code) {
        LlamaCppNativeBridge.ERR_LLAMA_NOT_COMPILED -> AppError.UnsupportedArchitecture(
            architecture = "llama.cpp-native",
            technicalDetail = nativeBridge.backendInfo,
        )
        LlamaCppNativeBridge.ERR_INVALID_ARGS -> AppError.Unknown("Invalid generation arguments.")
        LlamaCppNativeBridge.ERR_UNLOADED -> AppError.EngineCrash(technicalDetail = "Model handle unloaded.")
        LlamaCppNativeBridge.ERR_PROMPT_STRING -> AppError.Unknown("Failed to read prompt string across JNI.")
        LlamaCppNativeBridge.ERR_CALLBACK_MISSING -> AppError.EngineCrash(technicalDetail = "JNI callback missing.")
        LlamaCppNativeBridge.ERR_TOKENIZE_FAILED -> AppError.InvalidModelFile(reason = "Tokenization failed.")
        LlamaCppNativeBridge.ERR_BATCH_UNAVAILABLE -> AppError.EngineCrash(technicalDetail = "Native batch missing.")
        else -> AppError.EngineCrash(exitCode = code, technicalDetail = "Native decode error code $code")
    }

    private fun updateState(state: InferenceState) {
        currentStats = currentStats.copy(
            state = state,
            nativeLibraryLoaded = nativeBridge.isNativeLibraryLoaded,
            llamaCppCompiledIn = nativeBridge.isLlamaCppCompiled,
            backendInfo = nativeBridge.backendInfo,
        )
    }

    private sealed interface ValidationResult {
        data class Valid(val header: GgufHeaderSummary, val parsedMetadata: GgufHeaderInfo?) : ValidationResult

        data class Invalid(val error: AppError) : ValidationResult
    }
}
