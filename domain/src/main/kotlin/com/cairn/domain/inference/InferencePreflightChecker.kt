package com.cairn.domain.inference

import com.cairn.domain.compatibility.CompatibilityEvaluator
import com.cairn.domain.model.BatteryTelemetry
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.DeviceTier
import com.cairn.domain.model.GgufFileGroup
import com.cairn.domain.model.GgufHeaderInfo
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.KvCacheType
import com.cairn.domain.model.ModelFileItem
import com.cairn.domain.model.ModelInferenceConfig
import javax.inject.Inject
import kotlin.math.ceil
import kotlin.math.min

/**
 * Evaluates memory safety and derives recommended parameters before loading a GGUF file
 * into the isolated :inference process.
 */
class InferencePreflightChecker @Inject constructor(private val compatibilityEvaluator: CompatibilityEvaluator) {

    fun defaultConfig(
        device: DeviceProfile?,
        installedModel: InstalledModel? = null,
        batteryTelemetry: BatteryTelemetry? = null,
        batterySaverThrottleEnabled: Boolean = true,
    ): ModelInferenceConfig {
        val rawPerfThreads = when (device?.tier) {
            DeviceTier.HIGH -> (device.cpuFeatures.coreCount.coerceAtLeast(4) / 2).coerceIn(4, 6)
            DeviceTier.MID -> 4
            DeviceTier.ENTRY, null -> 2
        }
        val shouldThrottle = batterySaverThrottleEnabled && (batteryTelemetry?.shouldThrottle == true)
        val perfThreads = if (shouldThrottle) rawPerfThreads.coerceAtMost(THROTTLED_THREAD_CAP) else rawPerfThreads
        val maxThreads = (device?.cpuFeatures?.coreCount ?: 4).coerceIn(2, 8)
        val context = when (device?.tier) {
            DeviceTier.HIGH -> 4096
            DeviceTier.MID -> 2048
            DeviceTier.ENTRY, null -> 1024
        }
        val kv = if (device?.tier == DeviceTier.ENTRY || (installedModel?.totalSizeBytes ?: 0L) > THREE_GIB) {
            KvCacheType.Q8_0
        } else {
            KvCacheType.F16
        }
        return ModelInferenceConfig(
            threadCount = perfThreads.coerceAtMost(maxThreads),
            gpuLayers = 0,
            experimentalGpuEnabled = false,
            useMmap = true,
            kvCacheType = kv,
            defaultContextLength = context,
        )
    }

    @Suppress("LongParameterList")
    fun evaluate(
        device: DeviceProfile,
        installedModel: InstalledModel,
        config: ModelInferenceConfig,
        headerInfo: GgufHeaderInfo? = null,
        architecture: String? = null,
        paramCount: Long? = null,
        shardsPresent: Boolean = true,
        batteryTelemetry: BatteryTelemetry? = null,
        batterySaverThrottleEnabled: Boolean = true,
    ): InferencePreflightResult {
        val clampedContext = clampContext(config.defaultContextLength, headerInfo?.contextLength)
        val syntheticGroup = GgufFileGroup(
            groupId = installedModel.fileGroupId,
            displayName = installedModel.displayName,
            quantization = installedModel.quantization,
            totalSizeBytes = installedModel.totalSizeBytes,
            shardCount = installedModel.shardCount,
            isComplete = shardsPresent && installedModel.shardPaths.isNotEmpty(),
            files = installedModel.shardPaths.mapIndexed { idx, path ->
                ModelFileItem(
                    id = "${installedModel.id}::$idx",
                    path = path,
                    revision = installedModel.revision ?: "local",
                    sizeBytes = installedModel.totalSizeBytes / installedModel.shardCount.coerceAtLeast(1),
                    sha256 = null,
                    quantization = installedModel.quantization,
                    shardIndex = idx + 1,
                    shardCount = installedModel.shardCount,
                    groupId = installedModel.fileGroupId,
                )
            },
            headerInfo = headerInfo,
        )

        val baseAssessment = compatibilityEvaluator.evaluate(
            device = device,
            fileGroup = syntheticGroup,
            architecture = architecture,
            paramCount = paramCount,
            targetContextLength = clampedContext,
        )

        val scaledKvBytes = ceil(
            baseAssessment.estimatedKvCacheBytes * (config.kvCacheType.bytesPerElement / 2.0),
        ).toLong()
        val adjustedRamBytes = (baseAssessment.estimatedRamBytes - baseAssessment.estimatedKvCacheBytes + scaledKvBytes)
            .coerceAtLeast(0L)
        val usableBudget = compatibilityEvaluator.computeUsableRamBudget(device)
        val label = adjustLabel(baseAssessment.label, adjustedRamBytes, usableBudget)
        val batteryThrottled = batterySaverThrottleEnabled &&
            (batteryTelemetry?.shouldThrottle == true) &&
            config.threadCount > THROTTLED_THREAD_CAP
        val effectiveThreadCount = if (batteryThrottled) {
            config.threadCount.coerceAtMost(THROTTLED_THREAD_CAP)
        } else {
            config.threadCount.coerceAtLeast(1)
        }
        val warnings = buildWarnings(
            device = device,
            installedModel = installedModel,
            config = config,
            headerInfo = headerInfo,
            label = label,
            baseWarnings = baseAssessment.warnings,
            batteryTelemetry = batteryTelemetry,
            batteryThrottled = batteryThrottled,
        )

        val isBlocked = label == CompatibilityLabel.UNSUPPORTED
        val requiresRiskConfirmation = label == CompatibilityLabel.NOT_RECOMMENDED
        val showLimitedWarning = label == CompatibilityLabel.LIMITED

        val suggestion = buildSuggestion(
            label = label,
            adjustedRamBytes = adjustedRamBytes,
            usableBudget = usableBudget,
            clampedContext = clampedContext,
            config = config,
        )

        return InferencePreflightResult(
            label = label,
            estimatedRamBytes = adjustedRamBytes,
            estimatedKvCacheBytes = scaledKvBytes,
            usableRamBudgetBytes = usableBudget,
            effectiveContextLength = clampedContext,
            recommendedConfig = defaultConfig(device, installedModel, batteryTelemetry, batterySaverThrottleEnabled),
            isBlocked = isBlocked,
            requiresRiskConfirmation = requiresRiskConfirmation,
            showLimitedWarning = showLimitedWarning,
            warnings = warnings,
            suggestion = suggestion,
            effectiveThreadCount = effectiveThreadCount,
            batteryThrottled = batteryThrottled,
        )
    }

    private fun clampContext(requested: Int, headerContext: Int?): Int {
        val safeRequested = requested.coerceIn(512, 8192)
        val modelCap = headerContext?.takeIf { it > 0 }
        return if (modelCap != null) min(safeRequested, modelCap) else safeRequested
    }

    private fun adjustLabel(
        baseLabel: CompatibilityLabel,
        estimatedRam: Long,
        usableBudget: Long,
    ): CompatibilityLabel {
        if (baseLabel == CompatibilityLabel.UNSUPPORTED || baseLabel == CompatibilityLabel.EXPERIMENTAL) {
            return baseLabel
        }
        val ratio = if (usableBudget > 0L) {
            estimatedRam.toDouble() / usableBudget.toDouble()
        } else {
            Double.POSITIVE_INFINITY
        }
        return when {
            ratio <= CompatibilityEvaluator.EXCELLENT_RATIO -> CompatibilityLabel.EXCELLENT
            ratio <= CompatibilityEvaluator.GOOD_RATIO -> CompatibilityLabel.GOOD
            ratio <= CompatibilityEvaluator.LIMITED_RATIO -> CompatibilityLabel.LIMITED
            else -> CompatibilityLabel.NOT_RECOMMENDED
        }
    }

    @Suppress("LongParameterList")
    private fun buildWarnings(
        device: DeviceProfile,
        installedModel: InstalledModel,
        config: ModelInferenceConfig,
        headerInfo: GgufHeaderInfo?,
        label: CompatibilityLabel,
        baseWarnings: List<String>,
        batteryTelemetry: BatteryTelemetry?,
        batteryThrottled: Boolean,
    ): List<String> = buildList {
        addAll(baseWarnings)
        if (!config.useMmap) {
            add("mmap is disabled; full weight allocation increases low-memory kill risk.")
        }
        if (config.experimentalGpuEnabled && config.gpuLayers > 0) {
            add("GPU offload (${config.gpuLayers} layers) is experimental on Android and may cause instability.")
        }
        if (config.threadCount > device.cpuFeatures.coreCount.coerceAtLeast(1)) {
            add(
                "Configured ${config.threadCount} threads exceeds detected " +
                    "${device.cpuFeatures.coreCount} CPU cores.",
            )
        }
        if (batteryThrottled && batteryTelemetry != null) {
            val reason = when {
                batteryTelemetry.isPowerSaveMode -> "Android Battery Saver is active"
                batteryTelemetry.isLowBattery -> "battery is at ${batteryTelemetry.levelPercent}% (unplugged)"
                else -> "device temperature is elevated (${batteryTelemetry.thermalLevel.name.lowercase()})"
            }
            add("Power optimization active ($reason): inference threads capped at $THROTTLED_THREAD_CAP.")
        }
        val headerCtx = headerInfo?.contextLength
        if (headerCtx != null && config.defaultContextLength > headerCtx) {
            add("Requested context ${config.defaultContextLength} clamped to model max $headerCtx.")
        }
        if (installedModel.isLocalImport) {
            add("Imported GGUF provenance is unverified; load only files from trusted sources.")
        }
        if (label == CompatibilityLabel.LIMITED) {
            add("Tight RAM headroom; reducing context length or closing background apps is advised.")
        }
    }.distinct()

    private fun buildSuggestion(
        label: CompatibilityLabel,
        adjustedRamBytes: Long,
        usableBudget: Long,
        clampedContext: Int,
        config: ModelInferenceConfig,
    ): String? = when (label) {
        CompatibilityLabel.UNSUPPORTED ->
            "This device or model file cannot be loaded locally (incompatible ABI, " +
                "architecture, or missing GGUF shards)."
        CompatibilityLabel.NOT_RECOMMENDED -> {
            val estGb = "%.1f GB".format(adjustedRamBytes / BYTES_PER_GIB)
            val budGb = "%.1f GB".format(usableBudget / BYTES_PER_GIB)
            if (clampedContext > 1024 || config.kvCacheType == KvCacheType.F16) {
                "Estimated $estGb exceeds $budGb usable RAM budget. Lower context to " +
                    "1024 or switch KV cache to Q8_0 / Q4_0 before loading."
            } else {
                "Estimated $estGb exceeds $budGb usable RAM budget. Use a smaller " +
                    "quantization (e.g. Q4_K_S or Q3_K_M)."
            }
        }
        CompatibilityLabel.LIMITED ->
            "Memory headroom is tight at $clampedContext-token context; reduce context " +
                "or enable Q8_0 KV cache if slowdowns occur."
        else -> null
    }

    companion object {
        private const val THREE_GIB = 3L * 1024L * 1024L * 1024L
        private const val BYTES_PER_GIB = 1024.0 * 1024.0 * 1024.0
        const val THROTTLED_THREAD_CAP = 2
    }
}
