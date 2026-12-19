package com.cairn.feature.chat

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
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
import androidx.compose.material.icons.outlined.Lock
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cairn.core.common.ByteFormatter
import com.cairn.core.ui.components.CairnLogoMark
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
    val shape = RoundedCornerShape(14.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_context_banner")
            .chatLiquidGlass(
                shape = shape,
                topColor = if (nearingLimit) palette.warningTop else palette.pillSurface,
                midColor = if (nearingLimit) palette.warningBottom else palette.pillSurface.copy(alpha = 0.72f),
                bottomColor = if (nearingLimit) palette.warningBottom else palette.subtleSurface,
                rimTop = if (nearingLimit) palette.warningRim else palette.rimTop,
                rimMid = if (nearingLimit) palette.warningRim else palette.pillRim,
                rimBottom = if (nearingLimit) palette.warningRim.copy(alpha = 0.4f) else palette.rimBottom,
                sheenTop = palette.sheenTop,
            )
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (nearingLimit) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = label,
                style = CairnMonoStyle,
                color = tint,
                maxLines = 2,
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

private data class StarterPromptItem(val text: String, val icon: ImageVector)

@Composable
internal fun ChatStarterPromptsCard(palette: ChatGlassPalette, onSelectPrompt: (String) -> Unit) {
    val starters = listOf(
        StarterPromptItem(stringResource(R.string.chat_starter_1), Icons.Outlined.Summarize),
        StarterPromptItem(stringResource(R.string.chat_starter_2), Icons.Outlined.Code),
        StarterPromptItem(stringResource(R.string.chat_starter_3), Icons.Outlined.Description),
        StarterPromptItem(stringResource(R.string.chat_starter_4), Icons.Outlined.Lightbulb),
    )
    val ext = CairnThemeTokens.extendedColors
    val cs = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .testTag("chat_empty_starters"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Liquid glass welcome hero card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .chatLiquidGlass(
                    shape = RoundedCornerShape(24.dp),
                    topColor = palette.bodyTop,
                    midColor = palette.bodyMid,
                    bottomColor = palette.bodyBottom,
                    rimTop = palette.rimTop,
                    rimMid = palette.rimMid,
                    rimBottom = palette.rimBottom,
                    sheenTop = palette.sheenTop,
                    shadowOuter = palette.shadowOuter,
                    shadowInner = palette.shadowInner,
                    elevationSpread = 8.dp,
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .chatLiquidGlass(
                            shape = RoundedCornerShape(16.dp),
                            topColor = palette.userTop,
                            midColor = palette.pillSurface,
                            bottomColor = palette.subtleSurface,
                            rimTop = palette.userRimTop,
                            rimMid = palette.rimMid,
                            rimBottom = palette.userRimBottom,
                            sheenTop = palette.userSheenTop,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    CairnLogoMark(size = 34.dp, animated = false)
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(ext.offlineReadyContainer.copy(alpha = 0.85f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = ext.offlineReady,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = stringResource(R.string.chat_offline_pill),
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.offlineReady,
                        )
                    }
                    Text(
                        text = stringResource(R.string.chat_empty_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = cs.onSurface,
                    )
                }
            }
            Text(
                text = stringResource(R.string.chat_empty_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
            )
        }

        // Interactive liquid glass starter pills
        starters.forEachIndexed { idx, starter ->
            val pillShape = RoundedCornerShape(18.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .chatLiquidGlass(
                        shape = pillShape,
                        topColor = palette.pillSurface,
                        midColor = palette.bodyMid,
                        bottomColor = palette.subtleSurface,
                        rimTop = palette.rimTop,
                        rimMid = palette.rimMid,
                        rimBottom = palette.rimBottom,
                        sheenTop = palette.sheenTop,
                    )
                    .clickable { onSelectPrompt(starter.text) }
                    .testTag("chat_starter_$idx")
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(cs.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = starter.icon,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = starter.text,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurface,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                    contentDescription = null,
                    tint = cs.primary.copy(alpha = 0.85f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
internal fun ChatMessageCard(
    item: VisibleChatMessage,
    isStreamingThisMessage: Boolean,
    streamingText: String,
    isBusy: Boolean,
    palette: ChatGlassPalette,
    onCopyText: (String) -> Unit,
    onRegenerate: (String) -> Unit,
    onEditUserMessage: (ChatMessage) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onSwitchBranch: (String) -> Unit,
) {
    val message = item.message
    val isUser = message.role == ChatRole.USER
    val cs = MaterialTheme.colorScheme
    val displayText = if (isStreamingThisMessage) {
        streamingText.ifEmpty { stringResource(R.string.chat_streaming_status) }
    } else {
        message.content
    }

    val bubbleShape = if (isUser) {
        RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 6.dp)
    } else {
        RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 22.dp)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (isUser) 44.dp else 0.dp,
                end = if (isUser) 0.dp else 12.dp,
            ),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_message_card_${message.id}")
                .chatLiquidGlass(
                    shape = bubbleShape,
                    topColor = if (isUser) palette.userTop else palette.bodyTop,
                    midColor = if (isUser) palette.userTop.copy(alpha = palette.userTop.alpha * 0.85f) else palette.bodyMid,
                    bottomColor = if (isUser) palette.userBottom else palette.bodyBottom,
                    rimTop = if (isUser) palette.userRimTop else palette.rimTop,
                    rimMid = palette.rimMid,
                    rimBottom = if (isUser) palette.userRimBottom else palette.rimBottom,
                    sheenTop = if (isUser) palette.userSheenTop else palette.sheenTop,
                    shadowOuter = palette.shadowOuter,
                    shadowInner = palette.shadowInner,
                    elevationSpread = 4.dp,
                )
                .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!isUser) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(palette.subtleSurface),
                            contentAlignment = Alignment.Center,
                        ) {
                            CairnLogoMark(size = 16.dp, animated = isStreamingThisMessage)
                        }
                    }
                    Text(
                        text = stringResource(if (isUser) R.string.chat_user_role else R.string.chat_assistant_role),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isUser) cs.primary else cs.onSurface,
                    )
                    if (isStreamingThisMessage) {
                        StreamingPulseDot(color = cs.primary)
                    } else {
                        message.modelId?.takeIf { !isUser && it.isNotBlank() }?.let { modelLabel ->
                            Text(
                                text = modelLabel,
                                style = CairnMonoStyle,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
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
            }

            Spacer(modifier = Modifier.height(8.dp))
            Box(modifier = Modifier.padding(end = 4.dp)) {
                if (isUser) {
                    Text(
                        text = displayText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface,
                    )
                } else {
                    ChatMarkdownMessage(
                        rawMarkdown = displayText,
                        onCopyCode = onCopyText,
                    )
                }
            }

            message.stats?.takeIf { !isStreamingThisMessage && it.tokensGenerated > 0 }?.let { stats ->
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.subtleSurface)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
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

            if (!isStreamingThisMessage) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { onCopyText(message.content) },
                        modifier = Modifier.testTag("chat_copy_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = stringResource(R.string.chat_copy_cd),
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (isUser) {
                        IconButton(
                            onClick = { onEditUserMessage(message) },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("chat_edit_${message.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = stringResource(R.string.chat_edit_cd),
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        IconButton(
                            onClick = { onRegenerate(message.id) },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("chat_regenerate_${message.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = stringResource(R.string.chat_regenerate_cd),
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = { onDeleteMessage(message.id) },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("chat_delete_${message.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.chat_delete_msg_cd),
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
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
                                !(runtimeStatus.loadedModelId == it.id &&
                                    runtimeStatus.state == InferenceLifecycleState.READY)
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp)
                            .chatLiquidGlass(
                                shape = rowShape,
                                topColor = if (isSelected) palette.userTop else palette.pillSurface,
                                midColor = if (isSelected) palette.userTop.copy(alpha = palette.userTop.alpha * 0.8f) else palette.bodyMid,
                                bottomColor = if (isSelected) palette.userBottom else palette.subtleSurface,
                                rimTop = if (isSelected) palette.userRimTop else palette.rimTop,
                                rimMid = palette.rimMid,
                                rimBottom = if (isSelected) palette.userRimBottom else palette.rimBottom,
                                sheenTop = if (isSelected) palette.userSheenTop else palette.sheenTop,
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
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOfNotNull(
                                    model.quantization,
                                    ByteFormatter.formatBytes(model.totalSizeBytes),
                                ).joinToString(" • "),
                                style = CairnMonoStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
