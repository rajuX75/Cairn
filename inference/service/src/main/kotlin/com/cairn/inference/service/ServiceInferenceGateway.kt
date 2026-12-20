package com.cairn.inference.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.cairn.domain.error.AppError
import com.cairn.inference.api.EngineStats
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.InferenceEngineRegistry
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.ModelFormat
import com.cairn.inference.api.TokenEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Client-side [InferenceGateway] binding to [InferenceProcessService] running inside `:inference`.
 * Recovers cleanly from remote process deaths via [IBinder.DeathRecipient] and guards active
 * callback cleanup by session identity so cancelled streams cannot clobber newer requests.
 */
@Singleton
class ServiceInferenceGateway @Inject constructor(
    @ApplicationContext private val context: Context,
    engineRegistry: InferenceEngineRegistry,
) : InferenceGateway {

    private val _statusState = MutableStateFlow(
        run {
            val stats = engineRegistry.engineFor(ModelFormat.GGUF)?.stats() ?: EngineStats()
            InferenceGatewayStatus(
                state = stats.state,
                stats = stats,
                backendInfo = stats.backendInfo,
            )
        },
    )
    override val statusState: StateFlow<InferenceGatewayStatus> = _statusState.asStateFlow()

    private val bindMutex = Mutex()
    private val sessionSeq = AtomicLong(1L)

    @Volatile
    private var serviceMessenger: Messenger? = null

    @Volatile
    private var connectedBinder: IBinder? = null

    @Volatile
    private var pendingBind: CompletableDeferred<Messenger?>? = null

    @Volatile
    private var activeLoadListener: Pair<Long, (LoadState) -> Unit>? = null

    @Volatile
    private var activeGenListener: Pair<Long, (TokenEvent) -> Unit>? = null

    private val replyMessenger by lazy {
        Messenger(ReplyHandler(Looper.getMainLooper()))
    }

    private val deathRecipient = IBinder.DeathRecipient {
        handleRemoteDeath()
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service == null) {
                pendingBind?.complete(null)
                return
            }
            connectedBinder = service
            runCatching { service.linkToDeath(deathRecipient, 0) }
            val messenger = Messenger(service)
            serviceMessenger = messenger
            pendingBind?.complete(messenger)
            sendToService(InferenceIpcProtocol.MSG_QUERY_STATUS)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            handleRemoteDeath()
        }
    }

    override fun load(modelPath: String, params: LoadParams): Flow<LoadState> = callbackFlow {
        val sessionId = sessionSeq.getAndIncrement()
        val listener: (LoadState) -> Unit = { state ->
            trySend(state)
            if (state is LoadState.Ready || state is LoadState.Failed) {
                close()
            }
        }
        activeLoadListener = sessionId to listener

        val messenger = ensureBound()
        if (messenger == null) {
            val err = AppError.EngineCrash(technicalDetail = "Could not bind isolated :inference service.")
            _statusState.update { it.copy(state = InferenceState.ERROR, lastError = err) }
            trySend(LoadState.Failed(err))
            close()
        } else {
            val sent = sendToService(InferenceIpcProtocol.MSG_LOAD) {
                putLong(InferenceIpcProtocol.KEY_SESSION_ID, sessionId)
                putString(InferenceIpcProtocol.KEY_MODEL_PATH, modelPath)
                putInt(InferenceIpcProtocol.KEY_CONTEXT_LEN, params.contextLength)
                putInt(InferenceIpcProtocol.KEY_THREADS, params.threadCount)
                putBoolean(InferenceIpcProtocol.KEY_USE_MMAP, params.useMmap)
                putInt(InferenceIpcProtocol.KEY_GPU_LAYERS, params.gpuLayers)
                putString(InferenceIpcProtocol.KEY_KV_TYPE, params.kvCacheType.name)
                putStringArrayList(InferenceIpcProtocol.KEY_SHARD_PATHS, ArrayList(params.shardPaths))
            }
            if (!sent) {
                val err = AppError.EngineCrash(technicalDetail = "IPC send failed during model load.")
                _statusState.update { it.copy(state = InferenceState.ERROR, lastError = err) }
                trySend(LoadState.Failed(err))
                close()
            }
        }

        awaitClose {
            val current = activeLoadListener
            if (current != null && current.first == sessionId && current.second === listener) {
                activeLoadListener = null
            }
        }
    }

    override fun generate(request: GenerationRequest): Flow<TokenEvent> = callbackFlow {
        val sessionId = sessionSeq.getAndIncrement()
        val listener: (TokenEvent) -> Unit = { event ->
            trySend(event)
            if (event is TokenEvent.Done || event is TokenEvent.Error) {
                close()
            }
        }
        activeGenListener = sessionId to listener

        val messenger = ensureBound()
        if (messenger == null) {
            val err = AppError.EngineCrash(technicalDetail = "Could not bind isolated :inference service.")
            _statusState.update { it.copy(state = InferenceState.ERROR, lastError = err) }
            trySend(TokenEvent.Error(err))
            close()
        } else {
            _statusState.update { it.copy(state = InferenceState.GENERATING, lastError = null) }
            val sent = sendToService(InferenceIpcProtocol.MSG_GENERATE) {
                putLong(InferenceIpcProtocol.KEY_SESSION_ID, sessionId)
                putString(InferenceIpcProtocol.KEY_PROMPT, request.prompt)
                putInt(InferenceIpcProtocol.KEY_MAX_TOKENS, request.maxTokens)
                putFloat(InferenceIpcProtocol.KEY_TEMPERATURE, request.temperature)
                putFloat(InferenceIpcProtocol.KEY_TOP_P, request.topP)
                putInt(InferenceIpcProtocol.KEY_TOP_K, request.topK)
                putFloat(InferenceIpcProtocol.KEY_REPEAT_PENALTY, request.repeatPenalty)
                putStringArrayList(InferenceIpcProtocol.KEY_STOP_SEQUENCES, ArrayList(request.stopSequences))
                putBoolean(InferenceIpcProtocol.KEY_REUSE_KV_PREFIX, request.reuseKvPrefix)
            }
            if (!sent) {
                val err = AppError.EngineCrash(technicalDetail = "IPC send failed during generation.")
                _statusState.update { it.copy(state = InferenceState.ERROR, lastError = err) }
                trySend(TokenEvent.Error(err))
                close()
            }
        }

        awaitClose {
            val current = activeGenListener
            if (current != null && current.first == sessionId && current.second === listener) {
                activeGenListener = null
            }
        }
    }

    override suspend fun stop() {
        sendToService(InferenceIpcProtocol.MSG_STOP)
    }

    override suspend fun unload() {
        val sent = sendToService(InferenceIpcProtocol.MSG_UNLOAD)
        if (!sent) {
            _statusState.update {
                it.copy(state = InferenceState.IDLE, lastHeader = null, lastError = null)
            }
        }
    }

    override suspend fun setIdleTimeoutMinutes(minutes: Int) {
        sendToService(InferenceIpcProtocol.MSG_SET_IDLE_TIMEOUT) {
            putInt(InferenceIpcProtocol.KEY_IDLE_MINUTES, minutes.coerceAtLeast(1))
        }
    }

    private suspend fun ensureBound(): Messenger? = bindMutex.withLock {
        serviceMessenger?.takeIf { connectedBinder?.isBinderAlive == true }?.let { return it }

        val deferred = CompletableDeferred<Messenger?>()
        pendingBind = deferred
        val intent = Intent(context, InferenceProcessService::class.java)
        val bound = runCatching {
            context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) {
            pendingBind = null
            return null
        }

        val resolved = withTimeoutOrNull(BIND_TIMEOUT_MS) { deferred.await() }
        pendingBind = null
        return resolved
    }

    private fun sendToService(what: Int, populate: Bundle.() -> Unit = {}): Boolean {
        val target = serviceMessenger ?: return false
        val msg = Message.obtain(null, what).apply {
            data = Bundle().apply(populate)
            replyTo = replyMessenger
        }
        return runCatching {
            target.send(msg)
            true
        }.getOrDefault(false)
    }

    private fun handleRemoteDeath() {
        connectedBinder?.let { binder ->
            runCatching { binder.unlinkToDeath(deathRecipient, 0) }
        }
        connectedBinder = null
        serviceMessenger = null
        val crashError = AppError.EngineCrash(
            technicalDetail = "Isolated :inference process terminated unexpectedly.",
        )
        _statusState.update {
            it.copy(
                state = InferenceState.ERROR,
                lastHeader = null,
                lastError = crashError,
            )
        }
        activeLoadListener?.second?.invoke(LoadState.Failed(crashError))
        activeLoadListener = null
        activeGenListener?.second?.invoke(TokenEvent.Error(crashError))
        activeGenListener = null
        pendingBind?.complete(null)
    }

    private inner class ReplyHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(msg: Message) {
            val data = msg.data ?: Bundle()
            val sessionId = data.getLong(InferenceIpcProtocol.KEY_SESSION_ID, 0L)
            when (msg.what) {
                InferenceIpcProtocol.EVENT_LOAD_PREPARING -> {
                    _statusState.update { it.copy(state = InferenceState.LOADING, lastError = null) }
                    activeLoadListener?.takeIf { it.first == sessionId }?.second?.invoke(LoadState.Preparing)
                }
                InferenceIpcProtocol.EVENT_LOAD_PROGRESS -> {
                    val progress = LoadState.Progress(
                        fraction = data.getFloat(InferenceIpcProtocol.KEY_PROGRESS_FRACTION, 0f),
                        stage = data.getString(InferenceIpcProtocol.KEY_PROGRESS_STAGE).orEmpty(),
                    )
                    activeLoadListener?.takeIf { it.first == sessionId }?.second?.invoke(progress)
                }
                InferenceIpcProtocol.EVENT_LOAD_READY -> {
                    val header = InferenceIpcProtocol.readHeader(data)
                    val stats = InferenceIpcProtocol.readStats(data)
                    _statusState.update {
                        it.copy(
                            state = InferenceState.READY,
                            lastHeader = header,
                            stats = stats,
                            backendInfo = stats.backendInfo,
                            lastError = null,
                        )
                    }
                    activeLoadListener?.takeIf { it.first == sessionId }?.second?.invoke(LoadState.Ready(header))
                }
                InferenceIpcProtocol.EVENT_LOAD_FAILED -> {
                    val error = InferenceIpcProtocol.readError(data)
                    val stats = InferenceIpcProtocol.readStats(data)
                    _statusState.update {
                        it.copy(
                            state = InferenceState.ERROR,
                            lastHeader = null,
                            stats = stats,
                            backendInfo = stats.backendInfo,
                            lastError = error,
                        )
                    }
                    activeLoadListener?.takeIf { it.first == sessionId }?.second?.invoke(LoadState.Failed(error))
                }
                InferenceIpcProtocol.EVENT_TOKEN -> {
                    val token = TokenEvent.Token(
                        text = data.getString(InferenceIpcProtocol.KEY_TOKEN_TEXT).orEmpty(),
                        tokenId = data.getInt(InferenceIpcProtocol.KEY_TOKEN_ID, -1),
                    )
                    activeGenListener?.takeIf { it.first == sessionId }?.second?.invoke(token)
                }
                InferenceIpcProtocol.EVENT_DONE -> {
                    val stats = InferenceIpcProtocol.readStats(data)
                    _statusState.update {
                        it.copy(
                            state = InferenceState.READY,
                            stats = stats,
                            backendInfo = stats.backendInfo,
                        )
                    }
                    activeGenListener?.takeIf { it.first == sessionId }?.second?.invoke(TokenEvent.Done(stats))
                }
                InferenceIpcProtocol.EVENT_GEN_ERROR -> {
                    val error = InferenceIpcProtocol.readError(data)
                    val stats = InferenceIpcProtocol.readStats(data)
                    _statusState.update {
                        it.copy(
                            state = InferenceState.ERROR,
                            stats = stats,
                            backendInfo = stats.backendInfo,
                            lastError = error,
                        )
                    }
                    activeGenListener?.takeIf { it.first == sessionId }?.second?.invoke(TokenEvent.Error(error))
                }
                InferenceIpcProtocol.EVENT_STATUS_SNAPSHOT -> {
                    val stats = InferenceIpcProtocol.readStats(data)
                    _statusState.update {
                        it.copy(
                            state = stats.state,
                            stats = stats,
                            backendInfo = stats.backendInfo,
                            lastHeader = if (stats.state == InferenceState.IDLE) null else it.lastHeader,
                        )
                    }
                }
                else -> super.handleMessage(msg)
            }
        }
    }

    companion object {
        private const val BIND_TIMEOUT_MS = 10_000L
    }
}
