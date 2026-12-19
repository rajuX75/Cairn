package com.cairn.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class KvCacheType(val llamaName: String, val bytesPerElement: Double, val label: String) {
    F16(llamaName = "f16", bytesPerElement = 2.0, label = "F16"),
    Q8_0(llamaName = "q8_0", bytesPerElement = 1.06, label = "Q8_0"),
    Q4_0(llamaName = "q4_0", bytesPerElement = 0.56, label = "Q4_0"),
}

@Serializable
enum class ChatTemplatePreset(val displayLabel: String) {
    AUTO_GGUF("Auto (GGUF metadata)"),
    CHATML("ChatML"),
    LLAMA3("Llama 3"),
    GEMMA("Gemma"),
    PHI3("Phi-3"),
    MISTRAL("Mistral"),
    RAW("Raw"),
}

@Serializable
data class ModelInferenceConfig(
    val threadCount: Int = 4,
    val gpuLayers: Int = 0,
    val experimentalGpuEnabled: Boolean = false,
    val useMmap: Boolean = true,
    val kvCacheType: KvCacheType = KvCacheType.F16,
    val defaultContextLength: Int = 4096,
    val fallbackTemplate: ChatTemplatePreset = ChatTemplatePreset.AUTO_GGUF,
    val reuseKvPrefixCache: Boolean = true,
) {
    companion object {
        val SUPPORTED_CONTEXT_LENGTHS: List<Int> = listOf(512, 1024, 2048, 4096, 8192)
    }
}

@Serializable
data class SamplingParams(
    val maxTokens: Int = 512,
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val topK: Int = 40,
    val repeatPenalty: Float = 1.1f,
    val contextLengthOverride: Int? = null,
)

@Serializable
enum class ChatRole {
    SYSTEM,
    USER,
    ASSISTANT,
}

@Serializable
data class ChatTurn(val id: String, val role: ChatRole, val content: String)

enum class InferenceLifecycleState {
    IDLE,
    LOADING,
    READY,
    GENERATING,
    STOPPING,
    UNLOADING,
    ERROR,
}

data class InferenceRuntimeStatus(
    val state: InferenceLifecycleState = InferenceLifecycleState.IDLE,
    val loadedModelId: String? = null,
    val loadedModelName: String? = null,
    val loadProgressFraction: Float = 0f,
    val loadStageMessage: String? = null,
    val activeContextLength: Int = 0,
    val estimatedRamBytes: Long = 0L,
    val kvCacheType: KvCacheType = KvCacheType.F16,
    val detectedChatTemplate: String? = null,
    val activeTemplatePreset: ChatTemplatePreset = ChatTemplatePreset.AUTO_GGUF,
    val sharedPrefixTokens: Int = 0,
    val lastTokensPerSecond: Double = 0.0,
    val lastTimeToFirstTokenMs: Long = 0L,
    val lastTokensGenerated: Int = 0,
    val backendInfo: String = "unavailable",
    val thermalWarning: String? = null,
    val lastError: com.cairn.domain.error.AppError? = null,
) {
    val activeModelStatus: ActiveModelStatus
        get() = when (state) {
            InferenceLifecycleState.IDLE -> if (loadedModelId !=
                null
            ) {
                ActiveModelStatus.IDLE
            } else {
                ActiveModelStatus.NO_MODEL
            }
            InferenceLifecycleState.LOADING -> ActiveModelStatus.LOADING
            InferenceLifecycleState.READY, InferenceLifecycleState.UNLOADING -> ActiveModelStatus.READY
            InferenceLifecycleState.GENERATING, InferenceLifecycleState.STOPPING -> ActiveModelStatus.GENERATING
            InferenceLifecycleState.ERROR -> ActiveModelStatus.ERROR
        }
}

data class InferencePreflightResult(
    val label: CompatibilityLabel,
    val estimatedRamBytes: Long,
    val estimatedKvCacheBytes: Long,
    val usableRamBudgetBytes: Long,
    val effectiveContextLength: Int,
    val recommendedConfig: ModelInferenceConfig,
    val isBlocked: Boolean,
    val requiresRiskConfirmation: Boolean,
    val showLimitedWarning: Boolean,
    val warnings: List<String>,
    val suggestion: String?,
    val effectiveThreadCount: Int = recommendedConfig.threadCount,
    val batteryThrottled: Boolean = false,
)

data class FormattedPrompt(
    val promptText: String,
    val presetUsed: ChatTemplatePreset,
    val stopSequences: List<String>,
    val estimatedPromptTokens: Int,
    val truncatedTurnCount: Int,
    val nearingContextLimit: Boolean,
    val sharedPrefixChars: Int,
)

@Serializable
data class BenchmarkSummary(
    val id: String,
    val installedModelId: String,
    val deviceFingerprint: String,
    val tokensPerSec: Double,
    val ttftMs: Long,
    val contextLen: Int,
    val createdAtMillis: Long,
)

sealed interface InferenceStreamEvent {
    data class Started(val formattedPrompt: FormattedPrompt) : InferenceStreamEvent
    data class Token(val text: String, val tokenId: Int) : InferenceStreamEvent
    data class Completed(
        val fullText: String,
        val tokensGenerated: Int,
        val tokensPerSecond: Double,
        val ttftMs: Long,
    ) : InferenceStreamEvent
    data class Cancelled(val partialText: String, val tokensGenerated: Int) : InferenceStreamEvent
    data class Failed(val error: com.cairn.domain.error.AppError) : InferenceStreamEvent
}
