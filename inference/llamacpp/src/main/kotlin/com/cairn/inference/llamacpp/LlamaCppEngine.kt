package com.cairn.inference.llamacpp

import com.cairn.core.common.IoDispatcher
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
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
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Local llama.cpp inference engine implementing [InferenceEngine].
 * Strictly offline: zero networking APIs are imported or used in :inference:*.
 */
@Singleton
class LlamaCppEngine @Inject constructor(
    private val nativeBridge: NativeLlamaBridge,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : InferenceEngine {

    override val engineId: String = "llamacpp-b5120-jni"
    override val supportedFormats: Set<ModelFormat> = setOf(ModelFormat.GGUF)

    private val lifecycleMutex = Mutex()
    private val nativeHandle = AtomicLong(0L)
    private val stopRequested = AtomicBoolean(false)

    @Volatile
    private var activeGenerationJob: Job? = null

    @Volatile
    private var lastPromptPrefix: String = ""

    @Volatile
    private var currentStats: EngineStats = EngineStats(
        state = InferenceState.IDLE,
        nativeLibraryLoaded = nativeBridge.isLibraryLoaded,
        llamaCppCompiledIn = nativeBridge.isLlamaCppCompiled(),
        backendInfo = nativeBridge.getBackendInfo(),
    )

    override fun load(modelPath: String, params: LoadParams): Flow<LoadState> = flow {
        emit(LoadState.Preparing)
        currentStats = currentStats.copy(
            state = InferenceState.LOADING,
            kvCacheType = params.kvCacheType,
            sharedPrefixTokens = 0,
        )
        lastPromptPrefix = ""

        val headerResult = GgufHeaderValidator.validateShardGroup(modelPath, params.shardPaths)
        if (headerResult is AppResult.Failure) {
            currentStats = currentStats.copy(state = InferenceState.ERROR)
            emit(LoadState.Failed(headerResult.error))
            return@flow
        }
        val baseHeader = (headerResult as AppResult.Success).data
        emit(LoadState.Progress(fraction = 0.25f, stage = "Validated GGUF v${baseHeader.version} header"))

        val readinessFailure = checkNativeAvailability(baseHeader)
        if (readinessFailure != null) {
            currentStats = currentStats.copy(state = InferenceState.ERROR)
            emit(LoadState.Failed(readinessFailure))
            return@flow
        }

        emit(LoadState.Progress(fraction = 0.55f, stage = "Mapping weights (${params.kvCacheType.label} KV)"))

        // Advanced adaptive loading with multi-stage intelligent fallback
        val loadResult = lifecycleMutex.withLock {
            stopAndAwaitActiveGeneration()
            val previous = nativeHandle.getAndSet(0L)
            if (previous != 0L) {
                nativeBridge.unload(previous)
            }

            adaptiveLoadModel(
                modelPath = modelPath,
                requestedParams = params,
                baseHeader = baseHeader,
                onProgress = { fraction, stage -> emit(LoadState.Progress(fraction, stage)) },
            )
        }

        val handle = loadResult.handle
        if (handle == 0L) {
            currentStats = currentStats.copy(state = InferenceState.ERROR)
            emit(LoadState.Failed(loadResult.error))
            return@flow
        }

        // If adaptive fallback was applied, notify user
        if (loadResult.fallbackApplied != null) {
            emit(
                LoadState.Progress(
                    fraction = 0.92f,
                    stage = "✓ ${loadResult.fallbackApplied}",
                ),
            )
        }

        val nativeMeta = nativeBridge.getLoadedMetadata(handle)
        val mergedHeader = baseHeader.copy(
            architecture = nativeMeta?.architecture ?: baseHeader.architecture,
            contextLength = nativeMeta?.trainContextLength ?: baseHeader.contextLength,
            chatTemplate = nativeMeta?.chatTemplate ?: baseHeader.chatTemplate,
        )

        nativeHandle.set(handle)
        currentStats = currentStats.copy(
            state = InferenceState.READY,
            nativeLibraryLoaded = true,
            llamaCppCompiledIn = true,
            kvCacheType = loadResult.actualKvType,
            backendInfo = nativeBridge.getBackendInfo(),
        )
        emit(LoadState.Ready(mergedHeader))
    }.flowOn(ioDispatcher)

    override fun generate(request: GenerationRequest): Flow<TokenEvent> = callbackFlow {
        val handle = nativeHandle.get()
        if (handle == 0L) {
            trySend(TokenEvent.Error(AppError.EngineCrash(technicalDetail = "No GGUF model loaded in native memory.")))
            close()
            return@callbackFlow
        }

        stopRequested.set(false)
        val sharedTokens = if (request.reuseKvPrefix) {
            estimateSharedPrefixTokens(lastPromptPrefix, request.prompt)
        } else {
            0
        }
        lastPromptPrefix = request.prompt
        currentStats = currentStats.copy(
            state = InferenceState.GENERATING,
            sharedPrefixTokens = sharedTokens,
        )

        val job = launch(ioDispatcher) {
            val startNanos = System.nanoTime()
            var firstTokenNanos = 0L
            var firstTokenMs = 0L
            var tokenCount = 0
            val utf8Decoder = StreamingUtf8Decoder()
            val stopFilter = StopSequenceFilter(request.stopSequences)

            val callback = object : TokenStreamCallback {
                override fun onTokenBytes(bytes: ByteArray, tokenId: Int): Boolean {
                    if (stopRequested.get() || !isActive) return false
                    if (tokenCount == 0) {
                        firstTokenNanos = System.nanoTime()
                        firstTokenMs = (firstTokenNanos - startNanos) / 1_000_000L
                    }
                    tokenCount++

                    val decodedPiece = utf8Decoder.decodeChunk(bytes)
                    if (decodedPiece.isNotEmpty()) {
                        val emitText = stopFilter.push(decodedPiece)
                        if (emitText.isNotEmpty()) {
                            trySend(TokenEvent.Token(text = emitText, tokenId = tokenId))
                        }
                        if (stopFilter.matchedStop) {
                            stopRequested.set(true)
                            nativeBridge.stop(handle)
                            return false
                        }
                    }
                    return !stopRequested.get() && isActive
                }
            }

            val resultCode = nativeBridge.generate(
                handle = handle,
                prompt = request.prompt,
                maxTokens = request.maxTokens,
                temperature = request.temperature,
                topP = request.topP,
                topK = request.topK,
                repeatPenalty = request.repeatPenalty,
                callback = callback,
            )

            // Flush any trailing held-back text if generation completed naturally without hitting a stop token.
            if (!stopFilter.matchedStop && resultCode >= 0) {
                val tail = utf8Decoder.flush() + stopFilter.flush()
                if (tail.isNotEmpty()) {
                    trySend(TokenEvent.Token(text = tail, tokenId = -1))
                }
            }

            val endNanos = System.nanoTime()
            val decodeElapsedSec = if (tokenCount > 1 && firstTokenNanos > 0L) {
                ((endNanos - firstTokenNanos) / 1_000_000_000.0).coerceAtLeast(0.001)
            } else {
                ((endNanos - startNanos) / 1_000_000_000.0).coerceAtLeast(0.001)
            }
            val updated = currentStats.copy(
                state = InferenceState.READY,
                tokensGenerated = tokenCount,
                tokensPerSecond = tokenCount / decodeElapsedSec,
                timeToFirstTokenMs = firstTokenMs,
                activeContextTokens = tokenCount + (request.prompt.length / 4),
            )
            currentStats = updated

            if (resultCode < 0) {
                trySend(
                    TokenEvent.Error(
                        AppError.EngineCrash(
                            exitCode = resultCode,
                            technicalDetail = describeNativeError(resultCode),
                        ),
                    ),
                )
            } else {
                trySend(TokenEvent.Done(updated))
            }
            close()
        }
        activeGenerationJob = job

        awaitClose {
            stopRequested.set(true)
            nativeBridge.stop(handle)
            job.cancel()
            if (activeGenerationJob === job) {
                activeGenerationJob = null
            }
        }
    }.buffer(Channel.BUFFERED)

    override suspend fun stop() {
        stopRequested.set(true)
        val handle = nativeHandle.get()
        if (handle != 0L) {
            currentStats = currentStats.copy(state = InferenceState.STOPPING)
            nativeBridge.stop(handle)
        }
    }

    override suspend fun unload() {
        lifecycleMutex.withLock {
            stopAndAwaitActiveGeneration()
            lastPromptPrefix = ""
            val handle = nativeHandle.getAndSet(0L)
            if (handle != 0L) {
                currentStats = currentStats.copy(state = InferenceState.UNLOADING)
                nativeBridge.unload(handle)
            }
            currentStats = currentStats.copy(
                state = InferenceState.IDLE,
                sharedPrefixTokens = 0,
                activeContextTokens = 0,
            )
        }
    }

    override fun stats(): EngineStats = currentStats

    private suspend fun stopAndAwaitActiveGeneration() {
        stopRequested.set(true)
        val handle = nativeHandle.get()
        if (handle != 0L) {
            nativeBridge.stop(handle)
        }
        val job = activeGenerationJob
        if (job != null && job.isActive) {
            job.cancel()
            job.join()
        }
        activeGenerationJob = null
    }

    private fun checkNativeAvailability(header: GgufHeaderSummary): AppError? = when {
        !nativeBridge.isLibraryLoaded -> AppError.EngineCrash(
            technicalDetail = nativeBridge.loadFailureReason
                ?: "Native library libcairn_llama.so failed to load.",
        )
        !nativeBridge.isLlamaCppCompiled() -> AppError.EngineCrash(
            technicalDetail = "GGUF header valid (v${header.version}, ${header.tensorCount} tensors), " +
                "but llama.cpp C++ sources are not yet vendored under " +
                "inference/llamacpp/src/main/cpp/third_party/llama.cpp. See docs/NATIVE_VERSIONS.md.",
        )
        else -> null
    }

    private fun describeNativeError(code: Int): String = when (code) {
        -1 -> "Invalid arguments passed to native llama.cpp generator."
        -2 -> "Model context was unloaded before generation began."
        -3 -> "Failed to read prompt UTF-8 string across JNI."
        -4 -> "Token callback signature mismatch in native bridge."
        -5 -> "Model tokenizer failed to encode the formatted prompt."
        -6 -> "llama_decode failed during prompt prefill."
        -7 -> "Native token batch buffer was not initialized."
        -100 -> "llama.cpp C++ runtime was not compiled into libcairn_llama.so."
        else -> "Native generation exited with code $code"
    }

    private fun estimateSharedPrefixTokens(previous: String, current: String): Int {
        if (previous.isEmpty() || current.isEmpty()) return 0
        val limit = minOf(previous.length, current.length)
        var i = 0
        while (i < limit && previous[i] == current[i]) {
            i++
        }
        return i / 4
    }

    /**
     * Adaptive model loading with multi-stage fallback (KV cache switch, context reduction,
     * and emergency mmap-disabled recovery) tailored to device memory limits.
     */
    private suspend fun adaptiveLoadModel(
        modelPath: String,
        requestedParams: LoadParams,
        baseHeader: GgufHeaderSummary,
        onProgress: suspend (Float, String) -> Unit,
    ): LoadResult {
        // Stage 1: Try requested configuration (clamped to GGUF trained context when known)
        val initialContext = baseHeader.contextLength
            ?.takeIf { it > 0 && it < requestedParams.contextLength }
            ?.coerceAtLeast(512)
            ?: requestedParams.contextLength
        val effectiveInitialParams = if (initialContext != requestedParams.contextLength) {
            requestedParams.copy(contextLength = initialContext)
        } else {
            requestedParams
        }
        var handle = attemptLoad(modelPath, effectiveInitialParams)
        if (handle != 0L) {
            return LoadResult(
                handle = handle,
                actualContext = effectiveInitialParams.contextLength,
                actualKvType = effectiveInitialParams.kvCacheType,
                success = true,
            )
        }

        val initialNativeError = nativeBridge.getLastLoadError()
        var attempts = 1

        // Stage 2: If quantized KV cache was requested and failed, try F16 KV with same context
        if (effectiveInitialParams.kvCacheType != KvCacheType.F16) {
            onProgress(0.60f, "Retrying with F16 KV cache…")
            val f16Params = effectiveInitialParams.copy(kvCacheType = KvCacheType.F16)
            attempts++
            handle = attemptLoad(modelPath, f16Params)
            if (handle != 0L) {
                return LoadResult(
                    handle = handle,
                    actualContext = effectiveInitialParams.contextLength,
                    actualKvType = KvCacheType.F16,
                    success = true,
                    fallbackApplied = "Switched to F16 KV cache",
                )
            }
        }

        // Stage 3: Intelligent context reduction based on model architecture
        val contextReductionStrategy = determineContextReductionStrategy(
            baseHeader = baseHeader,
            requestedContext = effectiveInitialParams.contextLength,
        )

        for ((attempt, targetContext) in contextReductionStrategy.withIndex()) {
            if (targetContext >= effectiveInitialParams.contextLength) continue

            val progressBase = (0.65f + (attempt * 0.05f)).coerceAtMost(0.82f)
            onProgress(progressBase, "Adapting context to $targetContext tokens…")

            val reducedParams = effectiveInitialParams.copy(
                contextLength = targetContext,
                kvCacheType = KvCacheType.F16,
            )
            attempts++
            handle = attemptLoad(modelPath, reducedParams)
            if (handle != 0L) {
                return LoadResult(
                    handle = handle,
                    actualContext = targetContext,
                    actualKvType = KvCacheType.F16,
                    success = true,
                    fallbackApplied = "Reduced context from ${requestedParams.contextLength} to $targetContext tokens",
                )
            }
        }

        // Stage 4: Last resort - minimal context with mmap disabled (memory pressure recovery)
        val minimalContext = 512
        onProgress(0.85f, "Emergency recovery: minimal context mode…")
        val minimalParams = effectiveInitialParams.copy(
            contextLength = minimalContext,
            kvCacheType = KvCacheType.F16,
            useMmap = false,
        )
        attempts++
        handle = attemptLoad(modelPath, minimalParams)
        if (handle != 0L) {
            return LoadResult(
                handle = handle,
                actualContext = minimalContext,
                actualKvType = KvCacheType.F16,
                success = true,
                fallbackApplied = "Emergency mode: minimal $minimalContext token context, mmap disabled",
            )
        }

        val lastNativeError = nativeBridge.getLastLoadError() ?: initialNativeError
        return LoadResult(
            handle = 0L,
            success = false,
            error = AppError.EngineCrash(
                technicalDetail = buildDetailedErrorMessage(
                    modelPath = modelPath,
                    modelArch = baseHeader.architecture,
                    requestedContext = requestedParams.contextLength,
                    modelSize = baseHeader.fileSizeBytes,
                    attemptsCount = attempts,
                    nativeReason = lastNativeError,
                ),
            ),
        )
    }

    private fun attemptLoad(modelPath: String, params: LoadParams): Long {
        return nativeBridge.loadModel(
            path = modelPath,
            contextLength = params.contextLength,
            threads = params.threadCount,
            useMmap = params.useMmap,
            gpuLayers = params.gpuLayers,
            kvCacheOrdinal = params.kvCacheType.ordinal,
            reusePrefix = true,
        )
    }

    private fun determineContextReductionStrategy(
        baseHeader: GgufHeaderSummary,
        requestedContext: Int,
    ): List<Int> {
        val arch = baseHeader.architecture?.lowercase()
        val modelSizeGb = baseHeader.fileSizeBytes / (1024.0 * 1024.0 * 1024.0)

        val isSpecializedModel = arch?.contains("asr") == true ||
            arch?.contains("whisper") == true ||
            arch?.contains("vision") == true

        return when {
            modelSizeGb > 4.0 -> listOf(
                (requestedContext * 0.75).toInt().coerceAtLeast(2048),
                (requestedContext * 0.50).toInt().coerceAtLeast(1024),
                1024,
            )
            isSpecializedModel -> listOf(2048, 1024, 512)
            modelSizeGb > 2.0 -> listOf(
                (requestedContext * 0.80).toInt().coerceAtLeast(2048),
                (requestedContext * 0.625).toInt().coerceAtLeast(2048),
                2048,
                1024,
            )
            else -> listOf(
                (requestedContext * 0.875).toInt().coerceAtLeast(2048),
                2048,
                1024,
            )
        }.distinct().filter { it < requestedContext }
    }

    private fun buildDetailedErrorMessage(
        modelPath: String,
        modelArch: String?,
        requestedContext: Int,
        modelSize: Long,
        attemptsCount: Int,
        nativeReason: String?,
    ): String {
        val sizeMb = modelSize / (1024.0 * 1024.0)
        val fileName = modelPath.substringAfterLast('/')
        val lowerArch = modelArch?.lowercase().orEmpty()
        val looksLikeMtp = lowerArch == "mtp" ||
            lowerArch.endsWith("-mtp") ||
            lowerArch.endsWith("_mtp") ||
            lowerArch.contains("qwen4exp") ||
            MTP_MODEL_REGEX.containsMatchIn(fileName)
        val looksLikeAsr = lowerArch.contains("asr") ||
            lowerArch.contains("whisper") ||
            ASR_MODEL_REGEX.containsMatchIn(fileName)
        return buildString {
            append("llama.cpp failed to initialize model context after $attemptsCount attempt(s).\n")
            if (!nativeReason.isNullOrBlank()) {
                append("Native detail: $nativeReason\n")
            }
            append("Model: ${modelArch ?: "unknown"} (${String.format("%.1f", sizeMb)} MB) @ $requestedContext ctx")
            when {
                looksLikeMtp -> {
                    append("\n\nThis is a Multi-Token Prediction (MTP) / speculative draft file ")
                    append("or experimental architecture not supported as a standalone chat model ")
                    append("in llama.cpp b5120. Select a full causal text-chat GGUF ")
                    append("(such as Llama-3.2, Qwen2.5/Qwen3 instruct, Gemma-3, or Phi).")
                }
                looksLikeAsr -> {
                    append("\n\nThis looks like a speech recognition (ASR) model. ")
                    append("Cairn's llama.cpp runtime only supports causal text-chat LLMs ")
                    append("(such as Llama, Qwen2/Qwen3 instruct, Gemma, or Phi).")
                }
                else -> {
                    append("\n\nTry reducing context length in Model settings, switching KV cache to F16, ")
                    append("closing background apps, or selecting a smaller text-chat GGUF quantization.")
                }
            }
        }
    }

    private companion object {
        val ASR_MODEL_REGEX = Regex("(?i)(?:^|[-_.\\s])(asr|whisper)(?:$|[-_.\\s])")
        val MTP_MODEL_REGEX = Regex("(?i)(?:^|[-_.\\s])(mtp|eagle|medusa|dflash)(?:$|[-_.\\s])")
    }

    private data class LoadResult(
        val handle: Long,
        val actualContext: Int = 0,
        val actualKvType: KvCacheType = KvCacheType.F16,
        val success: Boolean,
        val fallbackApplied: String? = null,
        val error: AppError = AppError.EngineCrash(technicalDetail = "Unknown error"),
    )
}

/**
 * Decodes streaming UTF-8 byte chunks cleanly even when multi-byte code points (emojis, CJK)
 * are split across consecutive llama.cpp token boundaries.
 */
internal class StreamingUtf8Decoder {
    private val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    private var pending = ByteArray(0)

    fun decodeChunk(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val combined = if (pending.isEmpty()) bytes else pending + bytes
        val input = ByteBuffer.wrap(combined)
        val output = CharBuffer.allocate(combined.size + 4)
        decoder.decode(input, output, false)
        output.flip()
        val remaining = input.remaining()
        pending = if (remaining > 0) {
            ByteArray(remaining).also { input.get(it) }
        } else {
            ByteArray(0)
        }
        return output.toString()
    }

    fun flush(): String {
        if (pending.isEmpty()) return ""
        val input = ByteBuffer.wrap(pending)
        val output = CharBuffer.allocate(pending.size + 4)
        decoder.decode(input, output, true)
        decoder.flush(output)
        output.flip()
        pending = ByteArray(0)
        return output.toString()
    }
}

/**
 * Holds back only the longest possible suffix that could prefix a stop sequence,
 * so stop tokens such as `<|im_end|>` or `<|eot_id|>` never flash in the chat UI.
 */
internal class StopSequenceFilter(stopSequences: List<String>) {
    private val sequences = stopSequences.filter { it.isNotEmpty() }
    private val buffer = StringBuilder()

    var matchedStop: Boolean = false
        private set

    fun push(piece: String): String {
        if (sequences.isEmpty()) return piece
        buffer.append(piece)

        val hit = findEarliestStopIndex()
        if (hit >= 0) {
            matchedStop = true
            val safe = buffer.substring(0, hit)
            buffer.setLength(0)
            return safe
        }

        val holdback = longestPotentialPrefixSuffix()
        val safeLen = buffer.length - holdback
        if (safeLen <= 0) return ""
        val emit = buffer.substring(0, safeLen)
        buffer.delete(0, safeLen)
        return emit
    }

    fun flush(): String {
        if (matchedStop || buffer.isEmpty()) return ""
        val remaining = buffer.toString()
        buffer.setLength(0)
        return remaining
    }

    private fun findEarliestStopIndex(): Int {
        var earliest = -1
        for (seq in sequences) {
            val idx = buffer.indexOf(seq)
            if (idx >= 0 && (earliest < 0 || idx < earliest)) {
                earliest = idx
            }
        }
        return earliest
    }

    private fun longestPotentialPrefixSuffix(): Int {
        var longest = 0
        for (seq in sequences) {
            val maxCheck = minOf(seq.length - 1, buffer.length)
            val match = (maxCheck downTo (longest + 1)).firstOrNull { len -> endsWithRegion(seq, len) }
            if (match != null) {
                longest = match
            }
        }
        return longest
    }

    private fun endsWithRegion(seq: String, len: Int): Boolean {
        val start = buffer.length - len
        for (i in 0 until len) {
            if (buffer[start + i] != seq[i]) return false
        }
        return true
    }
}

@Singleton
class DefaultInferenceEngineRegistry @Inject constructor(private val llamaCppEngine: LlamaCppEngine) :
    InferenceEngineRegistry {
    private val engines: List<InferenceEngine> = listOf(llamaCppEngine)

    override fun engineFor(format: ModelFormat): InferenceEngine? =
        engines.firstOrNull { format in it.supportedFormats }

    override fun registeredEngines(): List<InferenceEngine> = engines
}

@Module
@InstallIn(SingletonComponent::class)
abstract class InferenceBindingsModule {
    @Binds
    @Singleton
    abstract fun bindNativeBridge(impl: LlamaCppNativeBridge): NativeLlamaBridge

    @Binds
    @Singleton
    abstract fun bindInferenceEngine(impl: LlamaCppEngine): InferenceEngine

    @Binds
    @Singleton
    abstract fun bindEngineRegistry(impl: DefaultInferenceEngineRegistry): InferenceEngineRegistry
}
