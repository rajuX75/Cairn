package com.cairn.inference.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.RemoteCallbackList
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.cairn.domain.model.KvCacheType
import com.cairn.inference.api.GenerationRequest
import com.cairn.inference.api.InferenceEngine
import com.cairn.inference.api.InferenceEngineRegistry
import com.cairn.inference.api.InferenceState
import com.cairn.inference.api.LoadParams
import com.cairn.inference.api.LoadState
import com.cairn.inference.api.ModelFormat
import com.cairn.inference.api.TokenEvent
import dagger.hilt.android.AndroidEntryPoint
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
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
 * Isolated (:inference) process Service hosting llama.cpp native weights and KV cache.
 * Strictly offline: zero networking APIs are imported or invoked in :inference:service.
 */
@AndroidEntryPoint
class InferenceProcessService : Service() {

    @Inject
    lateinit var engineRegistry: InferenceEngineRegistry

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val callbacks = RemoteCallbackList<IInferenceCallback>()
    private val idleTimeoutMinutes = AtomicInteger(DEFAULT_IDLE_MINUTES)
    private val currentThermalWarning = AtomicReference<String?>(null)

    private var activeJob: Job? = null
    private var idleUnloadJob: Job? = null
    private var thermalListener: Any? = null

    private val binder = object : IInferenceService.Stub() {
        override fun registerCallback(callback: IInferenceCallback?) {
            if (callback != null) callbacks.register(callback)
        }

        override fun unregisterCallback(callback: IInferenceCallback?) {
            if (callback != null) callbacks.unregister(callback)
        }

        override fun loadModel(
            modelPath: String,
            shardPaths: Array<out String>?,
            contextLength: Int,
            threads: Int,
            useMmap: Boolean,
            gpuLayers: Int,
            kvCacheOrdinal: Int,
        ) {
            cancelIdleTimer()
            val kvType = KvCacheType.entries.getOrElse(kvCacheOrdinal) { KvCacheType.F16 }
            val params = LoadParams(
                contextLength = contextLength,
                threadCount = threads,
                useMmap = useMmap,
                gpuLayers = gpuLayers,
                kvCacheType = kvType,
                shardPaths = shardPaths?.toList().orEmpty(),
            )
            startLoadTask(modelPath, params)
        }

        override fun generate(
            prompt: String,
            maxTokens: Int,
            temperature: Float,
            topP: Float,
            topK: Int,
            repeatPenalty: Float,
            stopSequences: Array<out String>?,
            reuseKvPrefix: Boolean,
        ) {
            cancelIdleTimer()
            val request = GenerationRequest(
                prompt = prompt,
                maxTokens = maxTokens,
                temperature = temperature,
                topP = topP,
                topK = topK,
                repeatPenalty = repeatPenalty,
                stopSequences = stopSequences?.toList().orEmpty(),
                reuseKvPrefix = reuseKvPrefix,
            )
            startGenerateTask(request)
        }

        override fun stopGeneration() {
            val engine = engineRegistry.engineFor(ModelFormat.GGUF) ?: return
            notifyCallbacks {
                it.onStatusChanged(InferenceState.STOPPING.name, currentThermalWarning.get(), null)
            }
            serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
                engine.stop()
            }
        }

        override fun unloadModel() {
            performUnload(reason = "UNLOADED_USER_REQUEST")
        }

        override fun setIdleTimeoutMinutes(minutes: Int) {
            idleTimeoutMinutes.set(minutes.coerceIn(1, 60))
            if (engineRegistry.engineFor(ModelFormat.GGUF)?.stats()?.state == InferenceState.READY) {
                scheduleIdleTimer()
            }
        }

        override fun getBackendInfo(): String =
            engineRegistry.engineFor(ModelFormat.GGUF)?.stats()?.backendInfo ?: "unavailable"
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        registerThermalObserver()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val currentState = engineRegistry.engineFor(ModelFormat.GGUF)?.stats()?.state
        val isIdleLoaded = currentState == InferenceState.READY

        @Suppress("DEPRECATION")
        val criticalPressure = level >= TRIM_MEMORY_COMPLETE || level == TRIM_MEMORY_RUNNING_CRITICAL

        @Suppress("DEPRECATION")
        val backgroundPressure = level >= TRIM_MEMORY_MODERATE
        if (criticalPressure || (backgroundPressure && isIdleLoaded)) {
            performUnload(reason = "UNLOADED_LOW_MEMORY")
        }
    }

    override fun onDestroy() {
        unregisterThermalObserver()
        cancelIdleTimer()
        val engine = engineRegistry.engineFor(ModelFormat.GGUF)
        serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
            runCatching { engine?.stop() }
        }
        activeJob?.cancel()
        serviceScope.launch {
            runCatching {
                engine?.unload()
            }
            serviceScope.cancel()
        }
        callbacks.kill()
        super.onDestroy()
    }

    private fun startLoadTask(modelPath: String, params: LoadParams) {
        val engine = requireEngine() ?: run {
            notifyCallbacks { it.onLoadFailed("ENGINE_CRASH", "No GGUF inference engine registered.") }
            return
        }
        activeJob?.cancel()
        promoteForeground(isLoading = true)
        notifyCallbacks {
            it.onStatusChanged(InferenceState.LOADING.name, currentThermalWarning.get(), null)
        }

        activeJob = serviceScope.launch {
            runCatching {
                engine.load(modelPath, params).collect { state ->
                    when (state) {
                        LoadState.Preparing -> notifyCallbacks {
                            it.onLoadProgress(0.05f, "Checking GGUF header…")
                        }
                        is LoadState.Progress -> notifyCallbacks {
                            it.onLoadProgress(state.fraction, state.stage)
                        }
                        is LoadState.Ready -> {
                            notifyCallbacks {
                                it.onLoadReady(
                                    state.header.version,
                                    state.header.tensorCount,
                                    state.header.metadataKvCount,
                                    state.header.fileSizeBytes,
                                    state.header.architecture.orEmpty(),
                                    state.header.contextLength ?: 0,
                                    state.header.chatTemplate.orEmpty(),
                                    engine.stats().backendInfo,
                                )
                            }
                            scheduleIdleTimer()
                        }
                        is LoadState.Failed -> notifyCallbacks {
                            it.onLoadFailed(
                                state.error.code,
                                state.error.technicalDetail ?: state.error.code,
                            )
                        }
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                notifyCallbacks { it.onLoadFailed("ENGINE_CRASH", err.message ?: "Model load aborted") }
            }
            demoteForegroundSafely()
        }
    }

    private fun startGenerateTask(request: GenerationRequest) {
        val engine = requireEngine() ?: run {
            notifyCallbacks { it.onGenerationFailed("ENGINE_CRASH", "No GGUF inference engine registered.") }
            return
        }
        activeJob?.cancel()
        promoteForeground(isLoading = false)
        notifyCallbacks {
            it.onStatusChanged(InferenceState.GENERATING.name, currentThermalWarning.get(), null)
        }

        activeJob = serviceScope.launch {
            runCatching {
                engine.generate(request).collect { event ->
                    when (event) {
                        is TokenEvent.Token -> notifyCallbacks { it.onToken(event.text, event.tokenId) }
                        is TokenEvent.Done -> {
                            notifyCallbacks {
                                it.onGenerationDone(
                                    event.stats.tokensGenerated,
                                    event.stats.tokensPerSecond,
                                    event.stats.timeToFirstTokenMs,
                                    event.stats.activeContextTokens,
                                    event.stats.sharedPrefixTokens,
                                )
                            }
                            scheduleIdleTimer()
                        }
                        is TokenEvent.Error -> notifyCallbacks {
                            it.onGenerationFailed(
                                event.error.code,
                                event.error.technicalDetail ?: event.error.code,
                            )
                        }
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                notifyCallbacks {
                    it.onGenerationFailed("ENGINE_CRASH", err.message ?: "Generation interrupted")
                }
            }
            demoteForegroundSafely()
        }
    }

    private fun performUnload(reason: String) {
        cancelIdleTimer()
        val engine = engineRegistry.engineFor(ModelFormat.GGUF)
        serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
            runCatching { engine?.stop() }
        }
        activeJob?.cancel()
        serviceScope.launch {
            notifyCallbacks {
                it.onStatusChanged(InferenceState.UNLOADING.name, currentThermalWarning.get(), reason)
            }
            runCatching {
                engine?.unload()
            }
            notifyCallbacks {
                it.onStatusChanged(InferenceState.IDLE.name, currentThermalWarning.get(), reason)
            }
            demoteForegroundSafely()
        }
    }

    private fun scheduleIdleTimer() {
        cancelIdleTimer()
        val delayMs = TimeUnit.MINUTES.toMillis(idleTimeoutMinutes.get().toLong().coerceIn(1L, 60L))
        idleUnloadJob = serviceScope.launch {
            delay(delayMs)
            val state = engineRegistry.engineFor(ModelFormat.GGUF)?.stats()?.state
            if (state == InferenceState.READY) {
                performUnload(reason = "UNLOADED_IDLE_TIMEOUT")
            }
        }
    }

    private fun cancelIdleTimer() {
        idleUnloadJob?.cancel()
        idleUnloadJob = null
    }

    private fun registerThermalObserver() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val powerManager = getSystemService(POWER_SERVICE) as? PowerManager ?: return
        val listener = PowerManager.OnThermalStatusChangedListener { status ->
            when {
                status >= PowerManager.THERMAL_STATUS_CRITICAL -> {
                    val warning = "Critical device temperature reached; local model unloaded to protect hardware."
                    currentThermalWarning.set(warning)
                    performUnload(reason = "UNLOADED_THERMAL_CRITICAL")
                }
                status >= PowerManager.THERMAL_STATUS_SEVERE -> {
                    val warning = "Device is warm; generation speed may be thermally throttled."
                    currentThermalWarning.set(warning)
                    val currentState = engineRegistry.engineFor(ModelFormat.GGUF)?.stats()?.state ?: InferenceState.IDLE
                    notifyCallbacks { it.onStatusChanged(currentState.name, warning, null) }
                }
                else -> {
                    if (currentThermalWarning.getAndSet(null) != null) {
                        val currentState =
                            engineRegistry.engineFor(ModelFormat.GGUF)?.stats()?.state ?: InferenceState.IDLE
                        notifyCallbacks { it.onStatusChanged(currentState.name, null, null) }
                    }
                }
            }
        }
        runCatching { powerManager.addThermalStatusListener(listener) }
        thermalListener = listener
    }

    private fun unregisterThermalObserver() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val listener = thermalListener as? PowerManager.OnThermalStatusChangedListener ?: return
        val powerManager = getSystemService(POWER_SERVICE) as? PowerManager ?: return
        runCatching { powerManager.removeThermalStatusListener(listener) }
        thermalListener = null
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            getString(R.string.inference_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.inference_notification_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun promoteForeground(isLoading: Boolean) {
        val title = getString(
            if (isLoading) {
                R.string.inference_notification_loading_title
            } else {
                R.string.inference_notification_generating_title
            },
        )
        val notification: Notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(title)
            .setContentText(getString(R.string.inference_notification_body))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        runCatching {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        }
    }

    private fun demoteForegroundSafely() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
    }

    private fun requireEngine(): InferenceEngine? = engineRegistry.engineFor(ModelFormat.GGUF)

    private inline fun notifyCallbacks(block: (IInferenceCallback) -> Unit) {
        val count = callbacks.beginBroadcast()
        try {
            for (i in 0 until count) {
                runCatching { block(callbacks.getBroadcastItem(i)) }
            }
        } finally {
            callbacks.finishBroadcast()
        }
    }

    companion object {
        private const val DEFAULT_IDLE_MINUTES = 10
        private const val NOTIFICATION_CHANNEL_ID = "cairn_inference"
        private const val NOTIFICATION_ID = 4104
    }
}
