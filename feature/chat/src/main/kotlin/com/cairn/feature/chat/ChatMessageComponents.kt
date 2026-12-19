package com.cairn.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cairn.core.common.ByteFormatter
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.error.AppError
import com.cairn.domain.model.ChatMessage
import com.cairn.domain.model.ChatRole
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
    onOpenChatSettings: () -> Unit,
) {
    val ext = CairnThemeTokens.extendedColors
    val container = if (nearingLimit) ext.warningContainer else MaterialTheme.colorScheme.surfaceVariant
    val tint = if (nearingLimit) ext.warning else MaterialTheme.colorScheme.onSurfaceVariant
    val label = if (truncatedTurnCount > 0 || nearingLimit) {
        stringResource(R.string.chat_context_fit_warn, estimatedTokens, contextWindow, truncatedTurnCount)
    } else {
        stringResource(R.string.chat_context_fit_ok, estimatedTokens, contextWindow)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_context_banner"),
        shape = RoundedCornerShape(12.dp),
        color = container,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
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
}

@Composable
internal fun ChatStarterPromptsCard(onSelectPrompt: (String) -> Unit) {
    val starters = listOf(
        stringResource(R.string.chat_starter_1),
        stringResource(R.string.chat_starter_2),
        stringResource(R.string.chat_starter_3),
        stringResource(R.string.chat_starter_4),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
            .testTag("chat_empty_starters"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CairnCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column {
                    Text(
                        text = stringResource(R.string.chat_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.chat_empty_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        starters.forEachIndexed { idx, prompt ->
            OutlinedButton(
                onClick = { onSelectPrompt(prompt) },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("chat_starter_$idx"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = prompt,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium,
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
    onCopyText: (String) -> Unit,
    onRegenerate: (String) -> Unit,
    onEditUserMessage: (ChatMessage) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onSwitchBranch: (String) -> Unit,
) {
    val message = item.message
    val isUser = message.role == ChatRole.USER
    val displayText = if (isStreamingThisMessage) {
        streamingText.ifEmpty { stringResource(R.string.chat_streaming_status) }
    } else {
        message.content
    }

    val containerColor = if (isUser) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val borderColor = if (isUser) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    } else {
        CairnThemeTokens.extendedColors.cardBorder
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_message_card_${message.id}"),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = if (isUser) 0.dp else 1.dp,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(if (isUser) R.string.chat_user_role else R.string.chat_assistant_role),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    message.modelId?.takeIf { !isUser && it.isNotBlank() }?.let { modelLabel ->
                        Text(
                            text = modelLabel,
                            style = CairnMonoStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (item.siblingCount > 1) {
                    BranchSwitcherBar(
                        messageId = message.id,
                        siblingIndex = item.siblingIndex,
                        siblingIds = item.siblingIds,
                        enabled = !isBusy,
                        onSwitchBranch = onSwitchBranch,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            if (isUser) {
                Text(
                    text = displayText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                ChatMarkdownMessage(
                    rawMarkdown = displayText,
                    onCopyCode = onCopyText,
                )
            }

            message.stats?.takeIf { !isStreamingThisMessage && it.tokensGenerated > 0 }?.let { stats ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${stats.tokensGenerated} tok • " +
                        "${"%.1f".format(stats.tokensPerSecond)} tok/s • ${stats.ttftMs} ms TTFT",
                    style = CairnMonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!isStreamingThisMessage) {
                Spacer(modifier = Modifier.height(4.dp))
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
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BranchSwitcherBar(
    messageId: String,
    siblingIndex: Int,
    siblingIds: List<String>,
    enabled: Boolean,
    onSwitchBranch: (String) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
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
    onRetry: () -> Unit,
    onOpenRuntime: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_error_bubble"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = stringResource(R.string.chat_error_bubble_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Text(
                text = error.technicalDetail ?: error.code,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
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
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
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
    onSelectModel: (String) -> Unit,
    onOpenModelLoading: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val ext = CairnThemeTokens.extendedColors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                models.forEach { model ->
                    val isLoaded = runtimeStatus.loadedModelId == model.id &&
                        runtimeStatus.state == InferenceLifecycleState.READY
                    val isSelected = selectedModelId == model.id
                    Surface(
                        onClick = { onSelectModel(model.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .testTag("chat_switch_model_item_${model.id}"),
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
