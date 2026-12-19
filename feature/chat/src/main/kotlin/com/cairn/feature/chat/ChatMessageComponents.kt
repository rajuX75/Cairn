package com.cairn.feature.chat

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cairn.core.common.ByteFormatter
import com.cairn.core.ui.components.CompatibilityBadge
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.compatibility.CompatibilityEvaluator
import com.cairn.domain.error.AppError
import com.cairn.domain.model.ChatMessage
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.VisibleChatMessage
import kotlinx.coroutines.launch

/**
 * Circular primary-colored Cairn badge displaying the three stacked stones mark in onPrimary.
 */
@Composable
internal fun CairnEmberBadge(
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
    glowColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
    animated: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val floatProgress = if (animated) {
        val transition = rememberInfiniteTransition(label = "cairn_badge_pulse")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "cairn_badge_float",
        )
        value
    } else {
        0f
    }

    Box(
        modifier = modifier
            .size(size)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor, Color.Transparent),
                        center = center,
                        radius = this.size.minDimension * 0.85f,
                    ),
                    radius = this.size.minDimension * 0.85f,
                )
            }
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(cs.primary, cs.primary.copy(alpha = 0.86f)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size * 0.50f)) {
            val w = this.size.width
            val h = this.size.height
            val lift = h * 0.05f * floatProgress
            val glyph = cs.onPrimary

            val bottomW = w * 0.88f
            val bottomH = h * 0.23f
            drawRoundRect(
                color = glyph.copy(alpha = 0.86f),
                topLeft = Offset((w - bottomW) / 2f, h * 0.72f),
                size = Size(bottomW, bottomH),
                cornerRadius = CornerRadius(bottomH / 2f, bottomH / 2f),
            )

            val middleW = w * 0.66f
            val middleH = h * 0.22f
            drawRoundRect(
                color = glyph.copy(alpha = 0.94f),
                topLeft = Offset((w - middleW) / 2f, h * 0.43f - lift * 0.4f),
                size = Size(middleW, middleH),
                cornerRadius = CornerRadius(middleH / 2f, middleH / 2f),
            )

            val topW = w * 0.44f
            val topH = h * 0.20f
            drawRoundRect(
                color = glyph,
                topLeft = Offset((w - topW) / 2f + w * 0.08f, h * 0.16f - lift),
                size = Size(topW, topH),
                cornerRadius = CornerRadius(topH / 2f, topH / 2f),
            )
        }
    }
}

@Composable
internal fun ContextFitBanner(
    estimatedTokens: Int,
    contextWindow: Int,
    truncatedTurnCount: Int,
    nearingLimit: Boolean,
    palette: ChatGlassPalette,
    onOpenChatSettings: () -> Unit,
) {
    val ext = CairnThemeTokens.extendedColors
    val tint = if (nearingLimit) ext.warning else MaterialTheme.colorScheme.onSurfaceVariant
    val label = if (truncatedTurnCount > 0 || nearingLimit) {
        stringResource(R.string.chat_context_fit_warn, estimatedTokens, contextWindow, truncatedTurnCount)
    } else {
        stringResource(R.string.chat_context_fit_ok, estimatedTokens, contextWindow)
    }
    val shape = RoundedCornerShape(999.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_context_banner")
            .chatLiquidGlass(
                shape = shape,
                topColor = if (nearingLimit) palette.warningTop else palette.pillSurface,
                midColor = if (nearingLimit) palette.warningBottom else palette.pillSurface,
                bottomColor = if (nearingLimit) palette.warningBottom else palette.subtleSurface,
                rimTop = if (nearingLimit) palette.warningRim else palette.rimTop,
                rimMid = if (nearingLimit) palette.warningRim else palette.pillRim,
                rimBottom = if (nearingLimit) palette.warningRim.copy(alpha = 0.4f) else palette.rimBottom,
                sheenTop = palette.sheenTop,
            )
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (nearingLimit) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = label,
                style = CairnMonoStyle,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(
            onClick = onOpenChatSettings,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("chat_context_adjust_button"),
        ) {
            Text(text = stringResource(R.string.chat_context_fit_adjust))
        }
    }
}

private data class StarterChipItem(val label: String, val prompt: String, val icon: ImageVector)

private data class SuggestedCardItem(val text: String, val icon: ImageVector, val tint: Color)

@Composable
internal fun ChatStarterPromptsCard(palette: ChatGlassPalette, onSelectPrompt: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ext = CairnThemeTokens.extendedColors
    val rowState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val chips = listOf(
        StarterChipItem(
            label = stringResource(R.string.chat_chip_summarize),
            prompt = stringResource(R.string.chat_starter_1),
            icon = Icons.Outlined.Summarize,
        ),
        StarterChipItem(
            label = stringResource(R.string.chat_chip_code),
            prompt = stringResource(R.string.chat_starter_2),
            icon = Icons.Outlined.Code,
        ),
        StarterChipItem(
            label = stringResource(R.string.chat_chip_draft),
            prompt = stringResource(R.string.chat_starter_3),
            icon = Icons.Outlined.Description,
        ),
        StarterChipItem(
            label = stringResource(R.string.chat_chip_explain),
            prompt = stringResource(R.string.chat_starter_4),
            icon = Icons.Outlined.Lightbulb,
        ),
    )

    val suggestions = listOf(
        SuggestedCardItem(
            text = stringResource(R.string.chat_suggested_1),
            icon = Icons.Outlined.Summarize,
            tint = cs.primary,
        ),
        SuggestedCardItem(
            text = stringResource(R.string.chat_suggested_2),
            icon = Icons.Outlined.Code,
            tint = ext.offlineReady,
        ),
        SuggestedCardItem(
            text = stringResource(R.string.chat_suggested_3),
            icon = Icons.Outlined.Description,
            tint = ext.warning,
        ),
    )

    val greetingLine2 = buildAnnotatedString {
        append(stringResource(R.string.chat_greeting_prefix))
        withStyle(
            SpanStyle(
                color = cs.primary,
                fontStyle = FontStyle.Italic,
                fontWeight = FontWeight.Bold,
            ),
        ) {
            append(stringResource(R.string.chat_greeting_accent))
        }
        append(stringResource(R.string.chat_greeting_suffix))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 12.dp)
            .testTag("chat_empty_starters"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CairnEmberBadge(
            size = 76.dp,
            glowColor = palette.composerGlow,
            animated = false,
        )

        Spacer(modifier = Modifier.height(26.dp))

        Text(
            text = stringResource(R.string.chat_greeting_line_1),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
            color = cs.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            text = greetingLine2,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = cs.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.chat_greeting_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(24.dp))

        // 2x2 centered quick-action pill grid matching the reference layout.
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StarterActionPill(
                    item = chips[0],
                    palette = palette,
                    onClick = { onSelectPrompt(chips[0].prompt) },
                    modifier = Modifier.testTag("chat_starter_0"),
                )
                StarterActionPill(
                    item = chips[1],
                    palette = palette,
                    onClick = { onSelectPrompt(chips[1].prompt) },
                    modifier = Modifier.testTag("chat_starter_1"),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StarterActionPill(
                    item = chips[2],
                    palette = palette,
                    onClick = { onSelectPrompt(chips[2].prompt) },
                    modifier = Modifier.testTag("chat_starter_2"),
                )
                StarterActionPill(
                    item = chips[3],
                    palette = palette,
                    onClick = { onSelectPrompt(chips[3].prompt) },
                    modifier = Modifier.testTag("chat_starter_3"),
                )
            }
        }

        Spacer(modifier = Modifier.height(30.dp))

        // "Suggested for you" header + horizontal cards carousel.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.chat_suggested_header),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = cs.onSurfaceVariant,
            )
            IconButton(
                onClick = {
                    coroutineScope.launch {
                        val next = (rowState.firstVisibleItemIndex + 1).coerceAtMost(suggestions.lastIndex)
                        rowState.animateScrollToItem(next)
                    }
                },
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(palette.pillSurface)
                        .border(1.dp, palette.pillRim, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.chat_suggested_more_cd),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        LazyRow(
            state = rowState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(suggestions) { _, card ->
                SuggestedPromptCard(
                    item = card,
                    palette = palette,
                    onClick = { onSelectPrompt(card.text) },
                )
            }
        }
    }
}

@Composable
private fun StarterActionPill(
    item: StarterChipItem,
    palette: ChatGlassPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(palette.pillSurface)
            .border(1.dp, palette.pillRim, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = null,
            tint = cs.onSurface,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = cs.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun SuggestedPromptCard(item: SuggestedCardItem, palette: ChatGlassPalette, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier
            .width(166.dp)
            .defaultMinSize(minHeight = 132.dp)
            .clip(shape)
            .background(palette.bodyTop)
            .border(1.dp, palette.pillRim, shape)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(item.tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                tint = item.tint,
                modifier = Modifier.size(19.dp),
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = item.text,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = cs.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
@Suppress("LongParameterList")
internal fun ChatMessageCard(
    item: VisibleChatMessage,
    isStreamingThisMessage: Boolean,
    streamingText: String,
    isBusy: Boolean,
    isLastAssistantMessage: Boolean,
    palette: ChatGlassPalette,
    onCopyText: (String) -> Unit,
    onRegenerate: (String) -> Unit,
    onEditUserMessage: (ChatMessage) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onSwitchBranch: (String) -> Unit,
    onSendFollowUp: (String) -> Unit,
) {
    val message = item.message
    val isUser = message.role == ChatRole.USER
    val cs = MaterialTheme.colorScheme
    val displayText = if (isStreamingThisMessage) {
        streamingText.ifEmpty { stringResource(R.string.chat_streaming_status) }
    } else {
        message.content
    }

    if (isUser) {
        val userShape = RoundedCornerShape(
            topStart = 20.dp,
            topEnd = 20.dp,
            bottomStart = 20.dp,
            bottomEnd = 6.dp,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 52.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .testTag("chat_message_card_${message.id}")
                    .chatLiquidGlass(
                        shape = userShape,
                        topColor = palette.userTop,
                        midColor = palette.userTop,
                        bottomColor = palette.userBottom,
                        rimTop = palette.userRimTop,
                        rimMid = palette.userTop,
                        rimBottom = palette.userRimBottom,
                        sheenTop = palette.userSheenTop,
                        shadowOuter = palette.shadowOuter,
                        elevationSpread = 4.dp,
                    )
                    .padding(horizontal = 16.dp, vertical = 11.dp),
            ) {
                Text(
                    text = displayText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onPrimary,
                )
            }
            if (!isStreamingThisMessage) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    if (item.siblingCount > 1) {
                        BranchSwitcherBar(
                            messageId = message.id,
                            siblingIndex = item.siblingIndex,
                            siblingIds = item.siblingIds,
                            enabled = !isBusy,
                            palette = palette,
                            onSwitchBranch = onSwitchBranch,
                        )
                    }
                    IconButton(
                        onClick = { onCopyText(message.content) },
                        modifier = Modifier.testTag("chat_copy_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.chat_copy_cd),
                            tint = cs.onSurfaceVariant.copy(alpha = 0.72f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(
                        onClick = { onEditUserMessage(message) },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("chat_edit_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = stringResource(R.string.chat_edit_cd),
                            tint = cs.onSurfaceVariant.copy(alpha = 0.72f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(
                        onClick = { onDeleteMessage(message.id) },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("chat_delete_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.chat_delete_msg_cd),
                            tint = cs.onSurfaceVariant.copy(alpha = 0.72f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    } else {
        val assistantShape = RoundedCornerShape(
            topStart = 20.dp,
            topEnd = 20.dp,
            bottomStart = 6.dp,
            bottomEnd = 20.dp,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CairnEmberBadge(
                    size = 30.dp,
                    glowColor = palette.composerGlow.copy(alpha = if (isStreamingThisMessage) 0.4f else 0.16f),
                    animated = isStreamingThisMessage,
                )
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .testTag("chat_message_card_${message.id}")
                        .chatLiquidGlass(
                            shape = assistantShape,
                            topColor = palette.bodyTop,
                            midColor = palette.bodyMid,
                            bottomColor = palette.bodyBottom,
                            rimTop = palette.rimTop,
                            rimMid = palette.rimMid,
                            rimBottom = palette.rimBottom,
                            sheenTop = palette.sheenTop,
                            shadowOuter = palette.shadowOuter,
                            elevationSpread = 4.dp,
                        )
                        .padding(horizontal = 15.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isStreamingThisMessage) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StreamingPulseDot(color = cs.primary)
                            Text(
                                text = stringResource(R.string.chat_assistant_role),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                            )
                        }
                    }
                    ChatMarkdownMessage(
                        rawMarkdown = displayText,
                        onCopyCode = onCopyText,
                    )
                    message.stats?.takeIf { !isStreamingThisMessage && it.tokensGenerated > 0 }?.let { stats ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(palette.subtleSurface)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.chat_stats_summary,
                                    stats.tokensGenerated,
                                    stats.tokensPerSecond,
                                    stats.ttftMs,
                                ),
                                style = CairnMonoStyle,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (!isStreamingThisMessage) {
                Row(
                    modifier = Modifier.padding(start = 36.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (item.siblingCount > 1) {
                        BranchSwitcherBar(
                            messageId = message.id,
                            siblingIndex = item.siblingIndex,
                            siblingIds = item.siblingIds,
                            enabled = !isBusy,
                            palette = palette,
                            onSwitchBranch = onSwitchBranch,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    IconButton(
                        onClick = { onCopyText(message.content) },
                        modifier = Modifier.testTag("chat_copy_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.chat_copy_cd),
                            tint = cs.onSurfaceVariant.copy(alpha = 0.78f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(
                        onClick = { onRegenerate(message.id) },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("chat_regenerate_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.chat_regenerate_cd),
                            tint = cs.onSurfaceVariant.copy(alpha = 0.78f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(
                        onClick = { onDeleteMessage(message.id) },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("chat_delete_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.chat_delete_msg_cd),
                            tint = cs.onSurfaceVariant.copy(alpha = 0.78f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                if (isLastAssistantMessage && !isBusy) {
                    val followUp1 = stringResource(R.string.chat_followup_1)
                    val followUp2 = stringResource(R.string.chat_followup_2)
                    Row(
                        modifier = Modifier.padding(start = 38.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FollowUpPill(
                            label = followUp1,
                            palette = palette,
                            onClick = { onSendFollowUp(followUp1) },
                        )
                        FollowUpPill(
                            label = followUp2,
                            palette = palette,
                            onClick = { onSendFollowUp(followUp2) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowUpPill(label: String, palette: ChatGlassPalette, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(palette.pillSurface)
            .border(1.dp, palette.pillRim, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = cs.primary,
            maxLines = 1,
        )
    }
}

@Composable
private fun StreamingPulseDot(color: Color) {
    val transition = rememberInfiniteTransition(label = "streaming_pulse")
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "streaming_dot_alpha",
    )
    Box(
        modifier = Modifier
            .size(8.dp)
            .alpha(pulseAlpha)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
private fun BranchSwitcherBar(
    messageId: String,
    siblingIndex: Int,
    siblingIds: List<String>,
    enabled: Boolean,
    palette: ChatGlassPalette,
    onSwitchBranch: (String) -> Unit,
) {
    Row(
        modifier = Modifier.chatLiquidGlassPill(palette = palette),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = { onSwitchBranch(siblingIds[siblingIndex - 1]) },
            enabled = enabled && siblingIndex > 0,
            modifier = Modifier.testTag("chat_branch_prev_$messageId"),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.chat_prev_branch_cd),
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = stringResource(R.string.chat_branch_indicator, siblingIndex + 1, siblingIds.size),
            style = CairnMonoStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IconButton(
            onClick = { onSwitchBranch(siblingIds[siblingIndex + 1]) },
            enabled = enabled && siblingIndex < siblingIds.lastIndex,
            modifier = Modifier.testTag("chat_branch_next_$messageId"),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = stringResource(R.string.chat_next_branch_cd),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun ChatErrorBubble(
    error: AppError,
    hasActiveModel: Boolean,
    palette: ChatGlassPalette,
    onRetry: () -> Unit,
    onOpenRuntime: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_error_bubble")
            .chatLiquidGlass(
                shape = RoundedCornerShape(20.dp),
                topColor = palette.errorTop,
                midColor = palette.errorTop.copy(alpha = palette.errorTop.alpha * 0.90f),
                bottomColor = palette.errorBottom,
                rimTop = palette.errorRim,
                rimMid = palette.errorRim.copy(alpha = 0.7f),
                rimBottom = palette.errorRim.copy(alpha = 0.35f),
                sheenTop = palette.sheenTop,
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = cs.onErrorContainer,
            )
            Text(
                text = stringResource(R.string.chat_error_bubble_title),
                style = MaterialTheme.typography.titleSmall,
                color = cs.onErrorContainer,
            )
        }
        Text(
            text = error.technicalDetail ?: error.code,
            style = MaterialTheme.typography.bodySmall,
            color = cs.onErrorContainer,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hasActiveModel) {
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("chat_error_retry_button"),
                ) {
                    Text(text = stringResource(R.string.chat_error_retry))
                }
            } else {
                Button(
                    onClick = onOpenRuntime,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("chat_error_runtime_button"),
                ) {
                    Text(text = stringResource(R.string.chat_no_model_action))
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = stringResource(com.cairn.core.ui.R.string.action_dismiss),
                    color = cs.onErrorContainer,
                )
            }
        }
    }
}

@Composable
internal fun EditPromptDialog(initialText: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var draft by remember(initialText) { mutableStateOf(initialText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.chat_edit_dialog_title)) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                label = { Text(text = stringResource(R.string.chat_edit_dialog_label)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("chat_edit_dialog_input"),
                maxLines = 6,
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(draft) },
                enabled = draft.isNotBlank(),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("chat_edit_dialog_confirm"),
            ) {
                Text(text = stringResource(R.string.chat_edit_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(text = stringResource(R.string.chats_rename_dialog_cancel))
            }
        },
    )
}

@Composable
internal fun RenameConversationDialog(currentTitle: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var title by remember(currentTitle) { mutableStateOf(currentTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.chats_rename_dialog_title)) },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(text = stringResource(R.string.chats_rename_dialog_label)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename_conversation_input"),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title) },
                enabled = title.isNotBlank(),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("rename_conversation_save"),
            ) {
                Text(text = stringResource(R.string.chats_rename_dialog_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(text = stringResource(R.string.chats_rename_dialog_cancel))
            }
        },
    )
}

@Composable
internal fun ChatRiskConfirmDialog(
    modelName: String,
    preflight: InferencePreflightResult?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.model_loading_confirm_title)) },
        text = {
            Text(
                text = stringResource(
                    R.string.model_loading_confirm_body,
                    modelName,
                    ByteFormatter.formatBytes(preflight?.estimatedRamBytes ?: 0L),
                    ByteFormatter.formatBytes(preflight?.usableRamBudgetBytes ?: 0L),
                ),
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("chat_risk_confirm_button"),
            ) {
                Text(text = stringResource(R.string.model_loading_confirm_proceed))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(text = stringResource(R.string.chats_rename_dialog_cancel))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelSwitcherBottomSheet(
    models: List<InstalledModel>,
    selectedModelId: String?,
    runtimeStatus: InferenceRuntimeStatus,
    palette: ChatGlassPalette,
    onSelectModel: (String) -> Unit,
    onOpenModelLoading: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val ext = CairnThemeTokens.extendedColors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.sheetContainer,
        modifier = Modifier.testTag("chat_model_switcher_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.chat_switch_model_title),
                style = MaterialTheme.typography.titleMedium,
            )
            if (models.isEmpty()) {
                Text(
                    text = stringResource(R.string.chat_switch_model_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val sortedModels = remember(models, runtimeStatus.loadedModelId, runtimeStatus.state) {
                    models.sortedWith(
                        compareBy<InstalledModel>(
                            {
                                !(
                                    runtimeStatus.loadedModelId == it.id &&
                                        runtimeStatus.state == InferenceLifecycleState.READY
                                    )
                            },
                            { CompatibilityEvaluator.looksLikeAuxiliaryFileName(it.displayName) },
                            { !it.isDefault },
                            { it.totalSizeBytes },
                        ),
                    )
                }
                sortedModels.forEach { model ->
                    val isLoaded = runtimeStatus.loadedModelId == model.id &&
                        runtimeStatus.state == InferenceLifecycleState.READY
                    val isSelected = selectedModelId == model.id
                    val isAuxiliary = CompatibilityEvaluator.looksLikeAuxiliaryFileName(model.displayName)
                    val rowShape = RoundedCornerShape(16.dp)
                    val cs = MaterialTheme.colorScheme
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp)
                            .chatLiquidGlass(
                                shape = rowShape,
                                topColor = if (isSelected) cs.primaryContainer else palette.pillSurface,
                                midColor = if (isSelected) cs.primaryContainer else palette.bodyMid,
                                bottomColor = if (isSelected) cs.primaryContainer else palette.subtleSurface,
                                rimTop = if (isSelected) cs.primary.copy(alpha = 0.55f) else palette.rimTop,
                                rimMid = palette.rimMid,
                                rimBottom = if (isSelected) cs.primary.copy(alpha = 0.35f) else palette.rimBottom,
                                sheenTop = palette.sheenTop,
                            )
                            .clickable { onSelectModel(model.id) }
                            .testTag("chat_switch_model_item_${model.id}")
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = model.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isSelected) cs.onPrimaryContainer else cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOfNotNull(
                                    model.quantization,
                                    ByteFormatter.formatBytes(model.totalSizeBytes),
                                ).joinToString(" • "),
                                style = CairnMonoStyle,
                                color = if (isSelected) {
                                    cs.onPrimaryContainer.copy(alpha = 0.8f)
                                } else {
                                    cs.onSurfaceVariant
                                },
                            )
                            if (isAuxiliary) {
                                Spacer(modifier = Modifier.height(4.dp))
                                CompatibilityBadge(label = CompatibilityLabel.UNSUPPORTED)
                            }
                        }
                        if (isLoaded) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.CheckCircle,
                                    contentDescription = stringResource(R.string.chat_switch_model_loaded),
                                    tint = ext.offlineReady,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                        }
                        TextButton(
                            onClick = { onOpenModelLoading(model.id) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text(text = stringResource(R.string.chat_switch_model_open_runtime))
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
