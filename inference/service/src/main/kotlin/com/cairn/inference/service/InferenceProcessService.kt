package com.cairn.inference.service

import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.cairn.domain.error.AppError
import com.cairn.domain.model.KvCacheType
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.InferenceEngine
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.TokenEvent
import com.cairn.inference.llamacpp.LlamaCppEngine
import com.cairn.inference.llamacpp.LlamaCppNativeBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Isolated Android service running inside `android:process=":inference"` with zero network
 * permissions or sockets. Handles GGUF load/generate/stop/unload, idle auto-unload, and
 * `onTrimMemory` pressure unloading over Binder [Messenger] IPC.
 */
class InferenceProcessService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine: InferenceEngine = LlamaCppEngine(
        nativeBridge = LlamaCppNativeBridge(),
        ioDispatcher = Dispatchers.IO,
    )

    @Volatile
    private var idleTimeoutMinutes: Int = DEFAULT_IDLE_MINUTES

    private var activeLoadJob: Job? = null
    private var activeGenJob: Job? = null
    private var idleTimerJob: Job? = null

    private val messenger by lazy {
        Messenger(IncomingHandler(Looper.getMainLooper()))
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (shouldUnloadForMemoryPressure(level) && engine.stats().state == InferenceState.READY) {
            serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
                engine.unload()
            }
        }
    }

    override fun onDestroy() {
        idleTimerJob?.cancel()
        activeGenJob?.cancel()
        activeLoadJob?.cancel()
        serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
            engine.unload()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun handleLoad(data: Bundle, replyTo: Messenger?) {
        val sessionId = data.getLong(InferenceIpcProtocol.KEY_SESSION_ID, 0L)
        val modelPath = data.getString(InferenceIpcProtocol.KEY_MODEL_PATH).orEmpty()
        val kvName = data.getString(InferenceIpcProtocol.KEY_KV_TYPE)
        val kvType = kvName?.let { runCatching { KvCacheType.valueOf(it) }.getOrNull() } ?: KvCacheType.F16
        val params = LoadParams(
            contextLength = data.getInt(InferenceIpcProtocol.KEY_CONTEXT_LEN, 2048),
            threadCount = data.getInt(InferenceIpcProtocol.KEY_THREADS, 4),
            useMmap = data.getBoolean(InferenceIpcProtocol.KEY_USE_MMAP, true),
            gpuLayers = data.getInt(InferenceIpcProtocol.KEY_GPU_LAYERS, 0),
            kvCacheType = kvType,
            shardPaths = data.getStringArrayList(InferenceIpcProtocol.KEY_SHARD_PATHS).orEmpty(),
        )

        idleTimerJob?.cancel()
        activeGenJob?.cancel()
        activeLoadJob?.cancel()
        activeLoadJob = serviceScope.launch {
            try {
                engine.load(modelPath, params).collect { state ->
                    when (state) {
                        LoadState.Preparing -> sendEvent(
                            replyTo,
                            InferenceIpcProtocol.EVENT_LOAD_PREPARING,
                            sessionId,
                        )
                        is LoadState.Progress -> sendEvent(
                            replyTo,
                            InferenceIpcProtocol.EVENT_LOAD_PROGRESS,
                            sessionId,
                        ) {
                            putFloat(InferenceIpcProtocol.KEY_PROGRESS_FRACTION, state.fraction)
                            putString(InferenceIpcProtocol.KEY_PROGRESS_STAGE, state.stage)
                        }
                        is LoadState.Ready -> {
                            sendEvent(replyTo, InferenceIpcProtocol.EVENT_LOAD_READY, sessionId) {
                                InferenceIpcProtocol.putHeader(this, state.header)
                                InferenceIpcProtocol.putStats(this, engine.stats())
                            }
                            scheduleIdleUnload(replyTo)
                        }
                        is LoadState.Failed -> sendEvent(
                            replyTo,
                            InferenceIpcProtocol.EVENT_LOAD_FAILED,
                            sessionId,
                        ) {
                            InferenceIpcProtocol.putError(this, state.error)
                            InferenceIpcProtocol.putStats(this, engine.stats())
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Intentional cancellation when starting a new load or unloading.
            } catch (err: UnsatisfiedLinkError) {
                reportLoadCrash(replyTo, sessionId, err)
            } catch (err: IllegalStateException) {
                reportLoadCrash(replyTo, sessionId, err)
            } catch (err: SecurityException) {
                reportLoadCrash(replyTo, sessionId, err)
            }
        }
    }

    private fun handleGenerate(data: Bundle, replyTo: Messenger?) {
        val sessionId = data.getLong(InferenceIpcProtocol.KEY_SESSION_ID, 0L)
        val request = GenerationRequest(
            prompt = data.getString(InferenceIpcProtocol.KEY_PROMPT).orEmpty(),
            maxTokens = data.getInt(InferenceIpcProtocol.KEY_MAX_TOKENS, 256),
            temperature = data.getFloat(InferenceIpcProtocol.KEY_TEMPERATURE, 0.7f),
            topP = data.getFloat(InferenceIpcProtocol.KEY_TOP_P, 0.9f),
            topK = data.getInt(InferenceIpcProtocol.KEY_TOP_K, 40),
            repeatPenalty = data.getFloat(InferenceIpcProtocol.KEY_REPEAT_PENALTY, 1.1f),
            stopSequences = data.getStringArrayList(InferenceIpcProtocol.KEY_STOP_SEQUENCES).orEmpty(),
            reuseKvPrefix = data.getBoolean(InferenceIpcProtocol.KEY_REUSE_KV_PREFIX, true),
        )

        idleTimerJob?.cancel()
        activeGenJob?.cancel()
        activeGenJob = serviceScope.launch {
            try {
                engine.generate(request).collect { event ->
                    when (event) {
                        is TokenEvent.Token -> sendEvent(
                            replyTo,
                            InferenceIpcProtocol.EVENT_TOKEN,
                            sessionId,
                        ) {
                            putString(InferenceIpcProtocol.KEY_TOKEN_TEXT, event.text)
                            putInt(InferenceIpcProtocol.KEY_TOKEN_ID, event.tokenId)
                        }
                        is TokenEvent.Done -> {
                            sendEvent(replyTo, InferenceIpcProtocol.EVENT_DONE, sessionId) {
                                InferenceIpcProtocol.putStats(this, event.stats)
                            }
                            scheduleIdleUnload(replyTo)
                        }
                        is TokenEvent.Error -> sendEvent(
                            replyTo,
                            InferenceIpcProtocol.EVENT_GEN_ERROR,
                            sessionId,
                        ) {
                            InferenceIpcProtocol.putError(this, event.error)
                            InferenceIpcProtocol.putStats(this, engine.stats())
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Intentional cancellation via stop() or unload().
            } catch (err: UnsatisfiedLinkError) {
                reportGenCrash(replyTo, sessionId, err)
            } catch (err: IllegalStateException) {
                reportGenCrash(replyTo, sessionId, err)
            } catch (err: SecurityException) {
                reportGenCrash(replyTo, sessionId, err)
            }
        }
    }

    private fun handleStop() {
        serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
            engine.stop()
        }
    }

    private fun handleUnload(replyTo: Messenger?) {
        idleTimerJob?.cancel()
        activeGenJob?.cancel()
        activeLoadJob?.cancel()
        serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
            engine.unload()
            sendEvent(replyTo, InferenceIpcProtocol.EVENT_STATUS_SNAPSHOT, 0L) {
                InferenceIpcProtocol.putStats(this, engine.stats())
            }
        }
    }

    private fun handleQueryStatus(replyTo: Messenger?) {
        sendEvent(replyTo, InferenceIpcProtocol.EVENT_STATUS_SNAPSHOT, 0L) {
            InferenceIpcProtocol.putStats(this, engine.stats())
        }
    }

    private fun scheduleIdleUnload(replyTo: Messenger?) {
        idleTimerJob?.cancel()
        val minutes = idleTimeoutMinutes
        if (minutes <= 0) return
        idleTimerJob = serviceScope.launch {
            delay(minutes * 60_000L)
            if (engine.stats().state == InferenceState.READY) {
                engine.unload()
                sendEvent(replyTo, InferenceIpcProtocol.EVENT_STATUS_SNAPSHOT, 0L) {
                    InferenceIpcProtocol.putStats(this, engine.stats())
                }
            }
        }
    }

    private fun reportLoadCrash(replyTo: Messenger?, sessionId: Long, err: Throwable) {
        sendEvent(replyTo, InferenceIpcProtocol.EVENT_LOAD_FAILED, sessionId) {
            InferenceIpcProtocol.putError(
                this,
                AppError.EngineCrash(technicalDetail = err.message ?: err::class.simpleName),
            )
        }
    }

    private fun reportGenCrash(replyTo: Messenger?, sessionId: Long, err: Throwable) {
        sendEvent(replyTo, InferenceIpcProtocol.EVENT_GEN_ERROR, sessionId) {
            InferenceIpcProtocol.putError(
                this,
                AppError.EngineCrash(technicalDetail = err.message ?: err::class.simpleName),
            )
        }
    }

    private fun sendEvent(target: Messenger?, what: Int, sessionId: Long, populate: Bundle.() -> Unit = {}) {
        if (target == null) return
        val bundle = Bundle().apply {
            putLong(InferenceIpcProtocol.KEY_SESSION_ID, sessionId)
            populate()
        }
        val msg = Message.obtain(null, what).apply { data = bundle }
        runCatching { target.send(msg) }
    }

    private inner class IncomingHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(msg: Message) {
            val data = msg.data ?: Bundle()
            when (msg.what) {
                InferenceIpcProtocol.MSG_LOAD -> handleLoad(data, msg.replyTo)
                InferenceIpcProtocol.MSG_GENERATE -> handleGenerate(data, msg.replyTo)
                InferenceIpcProtocol.MSG_STOP -> handleStop()
                InferenceIpcProtocol.MSG_UNLOAD -> handleUnload(msg.replyTo)
                InferenceIpcProtocol.MSG_SET_IDLE_TIMEOUT -> {
                    idleTimeoutMinutes = data.getInt(
                        InferenceIpcProtocol.KEY_IDLE_MINUTES,
                        DEFAULT_IDLE_MINUTES,
                    )
                }
                InferenceIpcProtocol.MSG_QUERY_STATUS -> handleQueryStatus(msg.replyTo)
                else -> super.handleMessage(msg)
            }
        }
    }

    companion object {
        private const val DEFAULT_IDLE_MINUTES = 5

        internal fun shouldUnloadForMemoryPressure(level: Int): Boolean =
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level == ComponentCallbacks2.TRIM_MEMORY_MODERATE
    }
}
