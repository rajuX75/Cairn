package com.cairn.inference.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.cairn.domain.error.AppError
import com.cairn.inference.api.EngineStats
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.GgufHeaderSummary
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.TokenEvent
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

data class InferenceGatewayStatus(
    val state: InferenceState = InferenceState.IDLE,
    val lastHeader: GgufHeaderSummary? = null,
    val backendInfo: String = "unavailable",
    val thermalWarning: String? = null,
    val unloadReason: String? = null,
    val lastError: AppError? = null,
    val stats: EngineStats = EngineStats(),
)

interface InferenceGateway {
    val statusState: StateFlow<InferenceGatewayStatus>

    fun load(modelPath: String, params: LoadParams): Flow<LoadState>

    fun generate(request: GenerationRequest): Flow<TokenEvent>

    suspend fun stop()

    suspend fun unload()

    suspend fun setIdleTimeoutMinutes(minutes: Int)
}

interface InferenceBinderTransport {
    suspend fun connect(callback: IInferenceCallback, onRemoteDied: () -> Unit): IInferenceService?
    fun disconnect(callback: IInferenceCallback)
}

@Singleton
class AndroidInferenceBinderTransport @Inject constructor(@ApplicationContext private val context: Context) :
    InferenceBinderTransport {

    private val lock = Any()
    private var service: IInferenceService? = null
    private var binderRef: IBinder? = null
    private var deathRecipient: IBinder.DeathRecipient? = null
    private var connection: ServiceConnection? = null

    override suspend fun connect(callback: IInferenceCallback, onRemoteDied: () -> Unit): IInferenceService? {
        synchronized(lock) {
            service?.let { existing ->
                if (binderRef?.isBinderAlive == true) {
                    return existing
                }
            }
        }

        val deferred = CompletableDeferred<IInferenceService?>()
        val intent = Intent(context, InferenceProcessService::class.java)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, rawBinder: IBinder?) {
                val iface = rawBinder?.let { IInferenceService.Stub.asInterface(it) }
                if (iface == null || rawBinder == null) {
                    deferred.complete(null)
                    return
                }
                val recipient = IBinder.DeathRecipient {
                    clearConnectionState()
                    onRemoteDied()
                }
                runCatching { rawBinder.linkToDeath(recipient, 0) }
                runCatching { iface.registerCallback(callback) }
                synchronized(lock) {
                    binderRef = rawBinder
                    service = iface
                    deathRecipient = recipient
                    connection = this
                }
                deferred.complete(iface)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                clearConnectionState()
                onRemoteDied()
                if (!deferred.isCompleted) {
                    deferred.complete(null)
                }
            }
        }

        val bound = runCatching {
            context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) return null

        return withTimeoutOrNull(BIND_TIMEOUT_MS) {
            deferred.await()
        }
    }

    override fun disconnect(callback: IInferenceCallback) {
        val currentService = synchronized(lock) { service }
        runCatching { currentService?.unregisterCallback(callback) }
        val currentConn = synchronized(lock) { connection }
        clearConnectionState()
        if (currentConn != null) {
            runCatching { context.unbindService(currentConn) }
        }
    }

    private fun clearConnectionState() {
        synchronized(lock) {
            val b = binderRef
            val d = deathRecipient
            if (b != null && d != null) {
                runCatching { b.unlinkToDeath(d, 0) }
            }
            binderRef = null
            deathRecipient = null
            service = null
            connection = null
        }
    }

    companion object {
        private const val BIND_TIMEOUT_MS = 5_000L
    }
}

@Singleton
class ServiceInferenceGateway @Inject constructor(private val transport: InferenceBinderTransport) : InferenceGateway {

    private val mutableStatus = MutableStateFlow(InferenceGatewayStatus())
    override val statusState: StateFlow<InferenceGatewayStatus> = mutableStatus.asStateFlow()

    @Volatile
    private var activeLoadListener: ((LoadState) -> Unit)? = null

    @Volatile
    private var activeTokenListener: ((TokenEvent) -> Unit)? = null

    private val binderCallback = object : IInferenceCallback.Stub() {
        override fun onLoadProgress(fraction: Float, stage: String?) {
            val event = LoadState.Progress(fraction = fraction, stage = stage.orEmpty())
            mutableStatus.update { it.copy(state = InferenceState.LOADING, lastError = null) }
            activeLoadListener?.invoke(event)
        }

        override fun onLoadReady(
            ggufVersion: Int,
            tensorCount: Long,
            kvCount: Long,
            fileSizeBytes: Long,
            architecture: String?,
            modelContextLength: Int,
            chatTemplate: String?,
            backendInfo: String?,
        ) {
            val header = GgufHeaderSummary(
                version = ggufVersion,
                tensorCount = tensorCount,
                metadataKvCount = kvCount,
                fileSizeBytes = fileSizeBytes,
                architecture = architecture?.takeIf { it.isNotBlank() },
                contextLength = modelContextLength.takeIf { it > 0 },
                chatTemplate = chatTemplate?.takeIf { it.isNotBlank() },
            )
            mutableStatus.update {
                it.copy(
                    state = InferenceState.READY,
                    lastHeader = header,
                    backendInfo = backendInfo ?: it.backendInfo,
                    lastError = null,
                    unloadReason = null,
                    stats = it.stats.copy(
                        state = InferenceState.READY,
                        backendInfo = backendInfo ?: it.stats.backendInfo,
                    ),
                )
            }
            activeLoadListener?.invoke(LoadState.Ready(header))
        }

        override fun onLoadFailed(errorCode: String?, technicalDetail: String?) {
            val error = AppErrorCodec.toError(errorCode, technicalDetail)
            mutableStatus.update { it.copy(state = InferenceState.ERROR, lastError = error) }
            activeLoadListener?.invoke(LoadState.Failed(error))
        }

        override fun onToken(text: String?, tokenId: Int) {
            val piece = text.orEmpty()
            if (piece.isNotEmpty()) {
                activeTokenListener?.invoke(TokenEvent.Token(text = piece, tokenId = tokenId))
            }
        }

        override fun onGenerationDone(
            tokensGenerated: Int,
            tokensPerSecond: Double,
            ttftMs: Long,
            activeContextTokens: Int,
            sharedPrefixTokens: Int,
        ) {
            val updatedStats = mutableStatus.value.stats.copy(
                state = InferenceState.READY,
                tokensGenerated = tokensGenerated,
                tokensPerSecond = tokensPerSecond,
                timeToFirstTokenMs = ttftMs,
                activeContextTokens = activeContextTokens,
                sharedPrefixTokens = sharedPrefixTokens,
            )
            mutableStatus.update {
                it.copy(state = InferenceState.READY, stats = updatedStats, lastError = null)
            }
            activeTokenListener?.invoke(TokenEvent.Done(updatedStats))
        }

        override fun onGenerationFailed(errorCode: String?, technicalDetail: String?) {
            val error = AppErrorCodec.toError(errorCode, technicalDetail)
            mutableStatus.update {
                it.copy(
                    state = InferenceState.ERROR,
                    lastError = error,
                    stats = it.stats.copy(state = InferenceState.ERROR),
                )
            }
            activeTokenListener?.invoke(TokenEvent.Error(error))
        }

        override fun onStatusChanged(stateName: String?, thermalWarning: String?, unloadReason: String?) {
            val parsedState = runCatching {
                InferenceState.valueOf(stateName.orEmpty())
            }.getOrDefault(mutableStatus.value.state)
            val oomNotice = if (unloadReason == "UNLOADED_LOW_MEMORY") {
                AppError.OutOfMemory(
                    estimatedBytes = 0L,
                    availableBytes = 0L,
                    technicalDetail = "Unloaded model due to Android low-memory trim signal.",
                )
            } else {
                mutableStatus.value.lastError
            }
            mutableStatus.update {
                it.copy(
                    state = parsedState,
                    thermalWarning = thermalWarning?.takeIf { w -> w.isNotBlank() },
                    unloadReason = unloadReason?.takeIf { r -> r.isNotBlank() },
                    lastHeader = if (parsedState == InferenceState.IDLE) null else it.lastHeader,
                    lastError = if (parsedState == InferenceState.IDLE && unloadReason == "UNLOADED_USER_REQUEST") {
                        null
                    } else {
                        oomNotice
                    },
                    stats = it.stats.copy(state = parsedState),
                )
            }
        }
    }

    override fun load(modelPath: String, params: LoadParams): Flow<LoadState> = callbackFlow {
        val listener: (LoadState) -> Unit = { state ->
            trySend(state)
            if (state is LoadState.Ready || state is LoadState.Failed) {
                close()
            }
        }
        activeLoadListener = listener
        trySend(LoadState.Preparing)
        val service = transport.connect(binderCallback, ::handleRemoteProcessDeath)
        if (service == null) {
            val error = AppError.EngineCrash(technicalDetail = "Could not bind isolated inference service.")
            mutableStatus.update { it.copy(state = InferenceState.ERROR, lastError = error) }
            trySend(LoadState.Failed(error))
            close()
        } else {
            mutableStatus.update {
                it.copy(
                    state = InferenceState.LOADING,
                    lastError = null,
                    stats = it.stats.copy(kvCacheType = params.kvCacheType),
                )
            }
            runCatching {
                service.loadModel(
                    modelPath,
                    params.shardPaths.toTypedArray(),
                    params.contextLength,
                    params.threadCount,
                    params.useMmap,
                    params.gpuLayers,
                    params.kvCacheType.ordinal,
                )
            }.onFailure { err ->
                val error = AppError.EngineCrash(technicalDetail = err.message ?: "Remote load IPC failed")
                mutableStatus.update { it.copy(state = InferenceState.ERROR, lastError = error) }
                trySend(LoadState.Failed(error))
                close()
            }
        }
        awaitClose {
            if (activeLoadListener === listener) {
                activeLoadListener = null
            }
        }
    }.buffer(Channel.BUFFERED)

    override fun generate(request: GenerationRequest): Flow<TokenEvent> = callbackFlow {
        val listener: (TokenEvent) -> Unit = { event ->
            trySend(event)
            if (event is TokenEvent.Done || event is TokenEvent.Error) {
                close()
            }
        }
        activeTokenListener = listener
        val service = transport.connect(binderCallback, ::handleRemoteProcessDeath)
        if (service == null) {
            val error = AppError.EngineCrash(technicalDetail = "Isolated inference process unavailable.")
            mutableStatus.update { it.copy(state = InferenceState.ERROR, lastError = error) }
            trySend(TokenEvent.Error(error))
            close()
        } else {
            mutableStatus.update { it.copy(state = InferenceState.GENERATING, lastError = null) }
            runCatching {
                service.generate(
                    request.prompt,
                    request.maxTokens,
                    request.temperature,
                    request.topP,
                    request.topK,
                    request.repeatPenalty,
                    request.stopSequences.toTypedArray(),
                    request.reuseKvPrefix,
                )
            }.onFailure { err ->
                val error = AppError.EngineCrash(technicalDetail = err.message ?: "Remote generate IPC failed")
                mutableStatus.update { it.copy(state = InferenceState.ERROR, lastError = error) }
                trySend(TokenEvent.Error(error))
                close()
            }
        }
        awaitClose {
            if (activeTokenListener === listener) {
                activeTokenListener = null
            }
        }
    }.buffer(Channel.BUFFERED)

    override suspend fun stop() {
        val service = transport.connect(binderCallback, ::handleRemoteProcessDeath) ?: return
        mutableStatus.update { it.copy(state = InferenceState.STOPPING) }
        runCatching { service.stopGeneration() }
    }

    override suspend fun unload() {
        val service = transport.connect(binderCallback, ::handleRemoteProcessDeath) ?: run {
            mutableStatus.update {
                it.copy(state = InferenceState.IDLE, lastHeader = null, unloadReason = null)
            }
            return
        }
        runCatching { service.unloadModel() }
        mutableStatus.update {
            it.copy(state = InferenceState.IDLE, lastHeader = null, unloadReason = "UNLOADED_USER_REQUEST")
        }
    }

    override suspend fun setIdleTimeoutMinutes(minutes: Int) {
        val service = transport.connect(binderCallback, ::handleRemoteProcessDeath) ?: return
        runCatching { service.setIdleTimeoutMinutes(minutes) }
    }

    internal fun handleRemoteProcessDeath() {
        val crashError = AppError.EngineCrash(
            technicalDetail = "Isolated inference process terminated (likely memory pressure). " +
                "UI and chat history remain safe.",
        )
        mutableStatus.update {
            it.copy(
                state = InferenceState.ERROR,
                lastHeader = null,
                lastError = crashError,
                stats = it.stats.copy(state = InferenceState.ERROR),
            )
        }
        val loadListener = activeLoadListener
        val tokenListener = activeTokenListener
        activeLoadListener = null
        activeTokenListener = null
        loadListener?.invoke(LoadState.Failed(crashError))
        tokenListener?.invoke(TokenEvent.Error(crashError))
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class InferenceServiceBindingsModule {
    @Binds
    @Singleton
    abstract fun bindBinderTransport(impl: AndroidInferenceBinderTransport): InferenceBinderTransport

    @Binds
    @Singleton
    abstract fun bindInferenceGateway(impl: ServiceInferenceGateway): InferenceGateway
}
