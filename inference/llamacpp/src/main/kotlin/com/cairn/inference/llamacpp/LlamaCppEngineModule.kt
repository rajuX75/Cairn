package com.cairn.inference.llamacpp

import com.cairn.core.common.IoDispatcher
import com.cairn.domain.error.AppError
import com.cairn.domain.model.KvCacheType
import com.cairn.inference.api.EngineStats
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.GgufHeaderSummary
import com.cairn.inference.api.InferenceEngine
import com.cairn.inference.api.InferenceEngineRegistry
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.ModelFormat
import com.cairn.inference.api.TokenEvent
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

@Singleton
@Suppress("TooManyFunctions")
class LlamaCppEngine @Inject constructor(@IoDispatcher private val ioDispatcher: CoroutineDispatcher) :
    InferenceEngine {
    override val engineId: String = "llamacpp-b5120"
    override val supportedFormats: Set<ModelFormat> = setOf(ModelFormat.GGUF)

    private val handleRef = AtomicLong(0L)
    private val stopFlag = AtomicBoolean(false)

    @Volatile
    private var currentStats: EngineStats = initialStats()

    override fun load(modelPath: String, params: LoadParams): Flow<LoadState> = flow {
        emit(LoadState.Preparing)

        val unavailableError = ensureNativeReady()
        if (unavailableError != null) {
            updateState(InferenceState.ERROR)
            emit(LoadState.Failed(unavailableError))
            return@flow
        }

        if (modelPath.isBlank() || modelPath.contains("..")) {
            updateState(InferenceState.ERROR)
            emit(LoadState.Failed(AppError.Corrupt(technicalDetail = "Invalid model file path.")))
            return@flow
        }

        unloadInternal()
        updateState(InferenceState.LOADING)
        emit(LoadState.Progress(fraction = 0.2f, stage = "Validating GGUF header…"))

        val headerValues = LlamaCppNativeBridge.nativeInspectGgufHeader(modelPath)
        if (headerValues == null || headerValues.size < HEADER_FIELD_COUNT) {
            updateState(InferenceState.ERROR)
            emit(LoadState.Failed(AppError.Corrupt(technicalDetail = "File is not a valid GGUF v2/v3 model.")))
            return@flow
        }

        emit(LoadState.Progress(fraction = 0.5f, stage = "Mapping weights into memory…"))
        val newHandle = LlamaCppNativeBridge.nativeLoadModel(
            path = modelPath,
            nCtx = params.contextLength,
            nThreads = params.threadCount,
            useMmap = params.useMmap,
            nGpuLayers = params.gpuLayers,
            kvCacheOrdinal = params.kvCacheType.ordinal,
            reusePrefix = true,
        )
        if (newHandle == 0L) {
            val detail = LlamaCppNativeBridge.nativeGetLastLoadError()
                ?: "Native model load returned null handle."
            updateState(InferenceState.ERROR)
            emit(LoadState.Failed(classifyLoadFailure(detail)))
            return@flow
        }

        handleRef.set(newHandle)
        stopFlag.set(false)

        val metadata = LlamaCppNativeBridge.nativeGetLoadedMetadata(newHandle)
        val header = GgufHeaderSummary(
            version = headerValues[0].toInt(),
            tensorCount = headerValues[1],
            metadataKvCount = headerValues[2],
            fileSizeBytes = headerValues[3],
            architecture = metadata?.getOrNull(0)?.takeIf { it.isNotBlank() },
            contextLength = metadata?.getOrNull(1)?.toIntOrNull(),
            chatTemplate = metadata?.getOrNull(2)?.takeIf { it.isNotBlank() },
        )

        currentStats = currentStats.copy(
            state = InferenceState.READY,
            tokensGenerated = 0,
            tokensPerSecond = 0.0,
            timeToFirstTokenMs = 0L,
            activeContextTokens = 0,
            sharedPrefixTokens = 0,
            kvCacheType = params.kvCacheType,
            nativeLibraryLoaded = true,
            llamaCppCompiledIn = true,
            backendInfo = LlamaCppNativeBridge.nativeGetBackendInfo(),
        )
        emit(LoadState.Progress(fraction = 0.95f, stage = "Ready"))
        emit(LoadState.Ready(header))
    }.flowOn(ioDispatcher)

    override fun generate(request: GenerationRequest): Flow<TokenEvent> = callbackFlow {
        val handle = handleRef.get()
        if (handle == 0L) {
            trySend(TokenEvent.Error(AppError.EngineCrash(technicalDetail = "No model is currently loaded.")))
            close()
            return@callbackFlow
        }

        val workerJob = launch(ioDispatcher) {
            stopFlag.set(false)
            updateState(InferenceState.GENERATING)
            val startNs = System.nanoTime()
            var firstTokenMs = 0L
            var tokenCount = 0
            val pendingUtf8 = ByteArrayOutputStream()
            val accumulated = StringBuilder()
            var emittedLength = 0
            val maxStopLen = request.stopSequences.maxOfOrNull { it.length } ?: 0
            var stoppedBySequence = false

            val callback = object : LlamaCppNativeBridge.TokenCallback {
                override fun onTokenBytes(bytes: ByteArray, tokenId: Int): Boolean {
                    if (stopFlag.get() || handleRef.get() != handle) return false
                    if (tokenCount == 0) {
                        firstTokenMs = ((System.nanoTime() - startNs) / NANOS_PER_MS).coerceAtLeast(1L)
                    }
                    tokenCount++
                    pendingUtf8.write(bytes)
                    val decoded = flushCompleteUtf8(pendingUtf8)
                    if (decoded.isEmpty()) return true

                    accumulated.append(decoded)
                    val matchIdx = findStopSequenceIndex(accumulated, request.stopSequences)
                    if (matchIdx >= 0) {
                        if (matchIdx > emittedLength) {
                            trySend(TokenEvent.Token(accumulated.substring(emittedLength, matchIdx), tokenId))
                            emittedLength = matchIdx
                        }
                        stoppedBySequence = true
                        return false
                    }

                    val safeEnd = if (maxStopLen > 0) {
                        computeSafeEmitEnd(accumulated, request.stopSequences)
                    } else {
                        accumulated.length
                    }
                    if (safeEnd > emittedLength) {
                        trySend(TokenEvent.Token(accumulated.substring(emittedLength, safeEnd), tokenId))
                        emittedLength = safeEnd
                    }
                    return !stopFlag.get() && handleRef.get() == handle
                }
            }

            val rc = LlamaCppNativeBridge.nativeGenerate(
                handlePtr = handle,
                prompt = request.prompt,
                maxTokens = request.maxTokens,
                temperature = request.temperature,
                topP = request.topP,
                topK = request.topK,
                repeatPenalty = request.repeatPenalty,
                callback = callback,
            )
            if (!stoppedBySequence && !stopFlag.get() && accumulated.length > emittedLength) {
                trySend(TokenEvent.Token(accumulated.substring(emittedLength), 0))
            }

            val elapsedSec = ((System.nanoTime() - startNs) / NANOS_PER_SEC).coerceAtLeast(MIN_ELAPSED_SEC)
            val generatedCount = if (rc > 0) rc else tokenCount
            val tokPerSec = if (generatedCount > 0) generatedCount / elapsedSec else 0.0

            val nextState = if (handleRef.get() == handle) InferenceState.READY else InferenceState.IDLE
            currentStats = currentStats.copy(
                state = nextState,
                tokensGenerated = generatedCount,
                tokensPerSecond = tokPerSec,
                timeToFirstTokenMs = firstTokenMs,
            )

            if (rc < 0 && !stopFlag.get() && !stoppedBySequence) {
                trySend(TokenEvent.Error(AppError.EngineCrash(technicalDetail = describeGenerateError(rc))))
            } else {
                trySend(TokenEvent.Done(currentStats))
            }
            close()
        }

        awaitClose {
            stopFlag.set(true)
            LlamaCppNativeBridge.nativeStop(handle)
            workerJob.cancel()
        }
    }

    override suspend fun stop() {
        stopFlag.set(true)
        val handle = handleRef.get()
        if (handle != 0L) {
            updateState(InferenceState.STOPPING)
            LlamaCppNativeBridge.nativeStop(handle)
        }
    }

    override suspend fun unload() {
        unloadInternal()
    }

    override fun stats(): EngineStats = currentStats

    private fun unloadInternal() {
        stopFlag.set(true)
        val existing = handleRef.getAndSet(0L)
        if (existing != 0L && LlamaCppNativeBridge.isLibraryLoaded) {
            LlamaCppNativeBridge.nativeUnload(existing)
        }
        currentStats = initialStats()
    }

    private fun ensureNativeReady(): AppError? {
        if (!LlamaCppNativeBridge.isLibraryLoaded) {
            return AppError.EngineCrash(
                technicalDetail = LlamaCppNativeBridge.loadFailureMessage
                    ?: "Native library libcairn_llama.so failed to load.",
            )
        }
        if (!LlamaCppNativeBridge.nativeIsLlamaCppCompiled()) {
            return AppError.EngineCrash(
                technicalDetail = "libcairn_llama.so was built without vendored llama.cpp (CAIRN_HAS_LLAMA_CPP=0).",
            )
        }
        return null
    }

    private fun classifyLoadFailure(detail: String): AppError {
        val lower = detail.lowercase()
        return when {
            "header validation" in lower || "magic" in lower -> AppError.Corrupt(technicalDetail = detail)
            "architecture" in lower && "unsupported" in lower -> AppError.UnsupportedArchitecture(
                architecture = "unknown",
                technicalDetail = detail,
            )
            else -> AppError.EngineCrash(technicalDetail = detail)
        }
    }

    private fun updateState(state: InferenceState) {
        currentStats = currentStats.copy(state = state)
    }

    private fun initialStats(): EngineStats {
        val loaded = LlamaCppNativeBridge.isLibraryLoaded
        val compiled = loaded && LlamaCppNativeBridge.nativeIsLlamaCppCompiled()
        val backend = if (loaded) {
            LlamaCppNativeBridge.nativeGetBackendInfo()
        } else {
            LlamaCppNativeBridge.loadFailureMessage ?: "native library unavailable"
        }
        return EngineStats(
            state = InferenceState.IDLE,
            kvCacheType = KvCacheType.F16,
            nativeLibraryLoaded = loaded,
            llamaCppCompiledIn = compiled,
            backendInfo = backend,
        )
    }

    private fun flushCompleteUtf8(buffer: ByteArrayOutputStream): String {
        val all = buffer.toByteArray()
        if (all.isEmpty()) return ""
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        // Hold back trailing bytes (at most 3) if they form an incomplete UTF-8 sequence.
        val maxTrim = minOf(MAX_UTF8_CONT_BYTES, all.size)
        for (trim in 0..maxTrim) {
            val end = all.size - trim
            if (end <= 0) break
            try {
                val text = decoder.decode(ByteBuffer.wrap(all, 0, end)).toString()
                buffer.reset()
                if (trim > 0) {
                    buffer.write(all, end, trim)
                }
                return text
            } catch (_: CharacterCodingException) {
                decoder.reset()
            }
        }
        return ""
    }

    private fun findStopSequenceIndex(text: StringBuilder, stops: List<String>): Int {
        for (stop in stops) {
            if (stop.isNotEmpty()) {
                val idx = text.indexOf(stop)
                if (idx >= 0) return idx
            }
        }
        return -1
    }

    private fun computeSafeEmitEnd(text: StringBuilder, stops: List<String>): Int {
        var maxHoldback = 0
        for (stop in stops) {
            if (stop.length <= 1) continue
            val maxPrefix = minOf(stop.length - 1, text.length)
            for (prefixLen in maxPrefix downTo (maxHoldback + 1)) {
                if (text.endsWith(stop.substring(0, prefixLen))) {
                    maxHoldback = prefixLen
                    break
                }
            }
        }
        return (text.length - maxHoldback).coerceAtLeast(0)
    }

    private fun describeGenerateError(code: Int): String = when (code) {
        ERR_INVALID_ARGS -> "Invalid generation arguments."
        ERR_UNLOADED -> "Model was unloaded during generation."
        ERR_PROMPT_STRING -> "Failed to pass prompt across JNI."
        ERR_CALLBACK_MISSING -> "Token callback signature mismatch."
        ERR_TOKENIZE_FAILED -> "Tokenizer returned no tokens for prompt."
        ERR_DECODE_FAILED -> "llama_decode failed during prompt evaluation."
        ERR_BATCH_UNAVAILABLE -> "Native token batch buffer is unavailable."
        else -> "Native generation failed with error code $code."
    }

    companion object {
        private const val HEADER_FIELD_COUNT = 4
        private const val MAX_UTF8_CONT_BYTES = 3
        private const val NANOS_PER_MS = 1_000_000L
        private const val NANOS_PER_SEC = 1_000_000_000.0
        private const val MIN_ELAPSED_SEC = 0.001

        private const val ERR_INVALID_ARGS = -1
        private const val ERR_UNLOADED = -2
        private const val ERR_PROMPT_STRING = -3
        private const val ERR_CALLBACK_MISSING = -4
        private const val ERR_TOKENIZE_FAILED = -5
        private const val ERR_DECODE_FAILED = -6
        private const val ERR_BATCH_UNAVAILABLE = -7
    }
}

@Singleton
class DefaultInferenceEngineRegistry @Inject constructor(private val llamaCppEngine: LlamaCppEngine) :
    InferenceEngineRegistry {
    override fun engineFor(format: ModelFormat): InferenceEngine? =
        if (format in llamaCppEngine.supportedFormats) llamaCppEngine else null

    override fun registeredEngines(): List<InferenceEngine> = listOf(llamaCppEngine)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class LlamaCppEngineModule {
    @Binds
    @Singleton
    abstract fun bindInferenceEngineRegistry(impl: DefaultInferenceEngineRegistry): InferenceEngineRegistry
}
