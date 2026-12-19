package com.cairn.feature.explore

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cairn.core.common.ByteFormatter
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.components.CompatibilityBadge
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.compatibility.CompatibilityEvaluator
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.ModelSummary
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale

@Composable
internal fun ExploreDeviceFitCard(
    profile: DeviceProfile,
    onOpenDeviceAnalysis: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ext = CairnThemeTokens.extendedColors
    val ramBudget = remember(profile) { CompatibilityEvaluator().computeUsableRamBudget(profile) }
    val tierLabel = profile.tier.name.lowercase(Locale.US).replaceFirstChar { it.uppercaseChar() }

    CairnCard(
        onClick = onOpenDeviceAnalysis,
        modifier = modifier.testTag("explore_device_fit_card"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ext.offlineReadyContainer,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Memory,
                        contentDescription = null,
                        tint = ext.offlineReady,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.explore_device_fit_title, tierLabel),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        R.string.explore_device_fit_metrics,
                        ByteFormatter.formatBytes(ramBudget),
                        ByteFormatter.formatBytes(profile.freeStorageBytes),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.explore_device_fit_action),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
            ) {
                Text(
                    text = stringResource(R.string.explore_device_fit_range, profile.recommendedParameterRange),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Text(
                text = profile.modelName,
                style = CairnMonoStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
internal fun ModelSummaryCard(model: ModelSummary, onClick: () -> Unit) {
    val ext = CairnThemeTokens.extendedColors
    val cs = MaterialTheme.colorScheme
    val family = remember(model.repoId, model.tags) { detectModelFamily(model) }
    val roleLabel = remember(model.repoId, model.pipelineTag, model.tags) { detectModelRole(model) }
    val estimatedSizeBytes = remember(model.recommendedSizeBytes, model.estimatedParamCount) {
        model.recommendedSizeBytes ?: model.estimatedParamCount?.takeIf { it > 0L }?.let {
            (it.toDouble() * 0.62).toLong()
        }
    }
    val authorInitial = remember(model.author) {
        model.author.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "M"
    }
    val relativeUpdated = remember(model.lastModified) { formatRelativeTime(model.lastModified) }

    val (fitFraction, fitColor) = when (model.bestCompatibility) {
        CompatibilityLabel.EXCELLENT -> 1.0f to ext.offlineReady
        CompatibilityLabel.GOOD -> 0.78f to cs.secondary
        CompatibilityLabel.LIMITED -> 0.52f to ext.warning
        CompatibilityLabel.EXPERIMENTAL -> 0.40f to ext.experimental
        CompatibilityLabel.NOT_RECOMMENDED -> 0.24f to cs.error
        CompatibilityLabel.UNSUPPORTED -> 0.12f to cs.outline
        null -> 0f to Color.Transparent
    }

    CairnCard(
        onClick = onClick,
        modifier = Modifier.testTag("model_card_${model.repoId.replace('/', '_')}"),
    ) {
        // Header: Author avatar + author + badges
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = cs.surfaceVariant,
                modifier = Modifier.size(30.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = authorInitial,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = cs.primary,
                    )
                }
            }
            Text(
                text = model.author,
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (model.gated) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = ext.warningContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = ext.warning,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = stringResource(R.string.explore_gated_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.warning,
                        )
                    }
                }
            }
            model.bestCompatibility?.let { label ->
                CompatibilityBadge(label = label)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Model title
        Text(
            text = model.name,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = cs.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        // Glanceable device fit bar
        if (fitFraction > 0f) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(cs.surfaceVariant),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fitFraction)
                        .height(3.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(fitColor),
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Detailed spec chips (wrapping cleanly at 200% font scale without FlowRow binary mismatch)
        WrappingChipRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = 6.dp,
            verticalSpacing = 6.dp,
        ) {
            model.estimatedParamCount?.let { params ->
                ModelMetaChip(
                    icon = Icons.Outlined.Tune,
                    label = stringResource(R.string.explore_params_format, formatParamCount(params)),
                    monospace = true,
                    containerColor = cs.primaryContainer.copy(alpha = 0.55f),
                    contentColor = cs.onPrimaryContainer,
                )
            }
            estimatedSizeBytes?.let { sizeBytes ->
                ModelMetaChip(
                    icon = Icons.Outlined.SdStorage,
                    label = stringResource(R.string.explore_est_size_format, ByteFormatter.formatBytes(sizeBytes)),
                    monospace = true,
                )
            }
            model.recommendedQuantization?.let { quant ->
                ModelMetaChip(
                    label = quant,
                    monospace = true,
                )
            }
            family?.let { fam ->
                ModelMetaChip(label = fam)
            }
            roleLabel?.let { role ->
                ModelMetaChip(
                    icon = if (role == "Code") Icons.Outlined.Code else Icons.Outlined.AutoAwesome,
                    label = role,
                )
            }
            model.license?.takeIf { it.isNotBlank() }?.let { license ->
                ModelMetaChip(
                    icon = Icons.Outlined.Gavel,
                    label = license,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Footer: Real HF metrics + View files affordance
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f),
            ) {
                MetricInline(
                    icon = Icons.Outlined.Download,
                    text = stringResource(R.string.explore_downloads_format, formatCompactCount(model.downloads)),
                )
                MetricInline(
                    icon = Icons.Outlined.FavoriteBorder,
                    text = stringResource(R.string.explore_likes_format, formatCompactCount(model.likes)),
                )
                relativeUpdated?.let { (resId, value) ->
                    val label = if (value == null) {
                        stringResource(resId)
                    } else {
                        stringResource(resId, value)
                    }
                    MetricInline(
                        icon = Icons.Outlined.Schedule,
                        text = label,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.explore_view_files_cta),
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.primary,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun ModelMetaChip(
    label: String,
    icon: ImageVector? = null,
    monospace: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(12.dp),
                )
            }
            Text(
                text = label,
                style = if (monospace) CairnMonoStyle else MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WrappingChipRow(
    horizontalSpacing: Dp,
    verticalSpacing: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(
        content = content,
        modifier = modifier,
    ) { measurables, constraints ->
        val hGap = horizontalSpacing.roundToPx()
        val vGap = verticalSpacing.roundToPx()
        val maxWidth = constraints.maxWidth
        val itemConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        val rows = mutableListOf<MutableList<Pair<androidx.compose.ui.layout.Placeable, Int>>>()
        var currentRow = mutableListOf<Pair<androidx.compose.ui.layout.Placeable, Int>>()
        var currentRowWidth = 0

        measurables.forEach { measurable ->
            val placeable = measurable.measure(itemConstraints)
            val neededWidth = if (currentRow.isEmpty()) placeable.width else currentRowWidth + hGap + placeable.width
            if (currentRow.isNotEmpty() && neededWidth > maxWidth) {
                rows += currentRow
                currentRow = mutableListOf()
                currentRowWidth = 0
            }
            val x = if (currentRow.isEmpty()) 0 else currentRowWidth + hGap
            currentRow += placeable to x
            currentRowWidth = x + placeable.width
        }
        if (currentRow.isNotEmpty()) {
            rows += currentRow
        }

        val totalHeight = rows.foldIndexed(0) { index, acc, row ->
            val rowHeight = row.maxOf { it.first.height }
            acc + rowHeight + if (index > 0) vGap else 0
        }
        val layoutWidth = if (constraints.hasBoundedWidth) {
            maxWidth
        } else {
            rows.maxOfOrNull { row -> row.maxOf { (p, x) -> x + p.width } } ?: 0
        }

        layout(
            width = layoutWidth.coerceIn(constraints.minWidth, constraints.maxWidth),
            height = totalHeight.coerceIn(constraints.minHeight, constraints.maxHeight),
        ) {
            var y = 0
            rows.forEachIndexed { index, row ->
                if (index > 0) y += vGap
                val rowHeight = row.maxOf { it.first.height }
                row.forEach { (placeable, x) ->
                    placeable.placeRelative(x = x, y = y + (rowHeight - placeable.height) / 2)
                }
                y += rowHeight
            }
        }
    }
}

@Composable
private fun MetricInline(icon: ImageVector, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
internal fun ExploreLoadingSkeleton(count: Int = 3) {
    val transition = rememberInfiniteTransition(label = "explore_shimmer")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "explore_shimmer_alpha",
    )
    val placeholderColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = pulse)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(count) {
            CairnCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(placeholderColor),
                        )
                        Box(
                            modifier = Modifier
                                .width(92.dp)
                                .height(12.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(placeholderColor),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(76.dp)
                            .height(22.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(placeholderColor),
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.78f)
                        .height(18.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(placeholderColor),
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .height(22.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(placeholderColor),
                    )
                    Box(
                        modifier = Modifier
                            .width(72.dp)
                            .height(22.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(placeholderColor),
                    )
                    Box(
                        modifier = Modifier
                            .width(64.dp)
                            .height(22.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(placeholderColor),
                    )
                }
            }
        }
    }
}

private fun detectModelFamily(model: ModelSummary): String? {
    val haystack = "${model.repoId} ${model.tags.joinToString(" ")}".lowercase(Locale.US)
    return when {
        "qwen3" in haystack -> "Qwen 3"
        "qwen2.5" in haystack || "qwen2-5" in haystack -> "Qwen 2.5"
        "qwen" in haystack -> "Qwen"
        "llama-3.2" in haystack || "llama3.2" in haystack -> "Llama 3.2"
        "llama-3.1" in haystack || "llama3.1" in haystack -> "Llama 3.1"
        "llama-3" in haystack || "llama3" in haystack -> "Llama 3"
        "llama" in haystack -> "Llama"
        "gemma-3" in haystack || "gemma3" in haystack -> "Gemma 3"
        "gemma-2" in haystack || "gemma2" in haystack -> "Gemma 2"
        "gemma" in haystack -> "Gemma"
        "deepseek" in haystack -> "DeepSeek"
        "phi-4" in haystack || "phi4" in haystack -> "Phi 4"
        "phi-3" in haystack || "phi3" in haystack -> "Phi 3"
        "mistral" in haystack || "ministral" in haystack -> "Mistral"
        "smollm" in haystack -> "SmolLM"
        "granite" in haystack -> "Granite"
        "internlm" in haystack -> "InternLM"
        "olmo" in haystack -> "OLMo"
        "glm" in haystack -> "GLM"
        "minicpm" in haystack -> "MiniCPM"
        else -> null
    }
}

private fun detectModelRole(model: ModelSummary): String? {
    val haystack = "${model.name} ${model.pipelineTag.orEmpty()} ${model.tags.joinToString(" ")}"
        .lowercase(Locale.US)
    return when {
        "coder" in haystack || "code" in haystack -> "Code"
        "r1" in haystack || "reasoning" in haystack || "thinking" in haystack -> "Reasoning"
        "instruct" in haystack || "chat" in haystack || "it-" in haystack -> "Instruct"
        "asr" in haystack || "whisper" in haystack -> "ASR"
        "vision" in haystack || "vl" in haystack -> "Vision"
        model.pipelineTag == "text-generation" -> "Text Gen"
        else -> null
    }
}

private fun formatRelativeTime(isoString: String?): Pair<Int, Long?>? {
    if (isoString.isNullOrBlank()) return null
    return runCatching {
        val updated = Instant.parse(isoString)
        val days = ChronoUnit.DAYS.between(updated, Instant.now()).coerceAtLeast(0L)
        when {
            days < 1L -> R.string.explore_updated_today to null
            days < 7L -> R.string.explore_updated_days to days
            days < 30L -> R.string.explore_updated_weeks to (days / 7L)
            days < 365L -> R.string.explore_updated_months to (days / 30L)
            else -> R.string.explore_updated_years to (days / 365L)
        }
    }.getOrNull()
}

private fun formatCompactCount(value: Long): String = when {
    value >= 1_000_000L -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
    value >= 1_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0)
    else -> value.toString()
}

private fun formatParamCount(params: Long): String = when {
    params >= 1_000_000_000L -> {
        val billions = params / 1_000_000_000.0
        if (billions >= 10.0) {
            String.format(Locale.US, "%.0fB", billions)
        } else {
            String.format(Locale.US, "%.1fB", billions)
        }
    }
    params >= 1_000_000L -> String.format(Locale.US, "%.0fM", params / 1_000_000.0)
    else -> params.toString()
}
