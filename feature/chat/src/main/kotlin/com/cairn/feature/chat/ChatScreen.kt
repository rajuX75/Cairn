package com.cairn.feature.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.components.ModelStatusChip
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.ActiveModelStatus
import com.cairn.domain.model.ChatExportFormat
import com.cairn.domain.model.ChatMessage
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.Conversation
import com.cairn.domain.model.GenerationStats
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.VisibleChatMessage
import java.text.DateFormat
import java.util.Date

@Composable
fun ChatRoute(
    conversationId: String?,
    initialModelId: String?,
    onNavigateBack: () -> Unit,
    onOpenChatSettings: (String) -> Unit,
    onOpenModelLoading: (String) -> Unit,
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(conversationId, initialModelId) {
        viewModel.initialize(conversationId, initialModelId)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val content = uiState.pendingExportContent
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(content.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                Toast.makeText(context, R.string.chats_export_saved, Toast.LENGTH_SHORT).show()
            }
        }
        viewModel.onEvent(ChatEvent.ConsumeExport)
    }

    LaunchedEffect(uiState.pendingExportContent, uiState.pendingExportFilename) {
        val filename = uiState.pendingExportFilename
        if (uiState.pendingExportContent != null && filename != null) {
            exportLauncher.launch(filename)
        }
    }

    ChatScreen(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onNavigateBack = onNavigateBack,
        onOpenChatSettings = {
            uiState.conversation?.id?.let(onOpenChatSettings)
        },
        onOpenModelLoading = onOpenModelLoading,
        onCopyText = { text ->
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("Cairn", text))
            Toast.makeText(context, R.string.chat_copied_notice, Toast.LENGTH_SHORT).show()
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    uiState: ChatUiState,
    onEvent: (ChatEvent) -> Unit,
    onNavigateBack: () -> Unit,
    onOpenChatSettings: () -> Unit,
    onOpenModelLoading: (String) -> Unit,
    onCopyText: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val palette = rememberChatGlassPalette()

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("chat_screen"),
    ) {
        ChatAmbientBackdrop(palette = palette)

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                ChatHeaderBar(
                    uiState = uiState,
                    palette = palette,
                    menuExpanded = menuExpanded,
                    onMenuExpandedChange = { menuExpanded = it },
                    onNavigateBack = onNavigateBack,
                    onOpenChatSettings = onOpenChatSettings,
                    onOpenModelLoading = onOpenModelLoading,
                    onEvent = onEvent,
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (uiState.isLoading) {
                    CairnLoadingState(modifier = Modifier.align(Alignment.Center))
                } else {
                    ChatBodyContent(
                        uiState = uiState,
                        palette = palette,
                        onEvent = onEvent,
                        onOpenChatSettings = onOpenChatSettings,
                        onOpenModelLoading = onOpenModelLoading,
                        onCopyText = onCopyText,
                    )
                }
            }
        }
    }

    if (uiState.isModelSwitcherOpen) {
        ModelSwitcherBottomSheet(
            models = uiState.installedModels,
            selectedModelId = uiState.selectedModelId,
            runtimeStatus = uiState.runtimeStatus,
            palette = palette,
            onSelectModel = { id -> onEvent(ChatEvent.SelectModel(id)) },
            onOpenModelLoading = { id ->
                onEvent(ChatEvent.DismissModelSwitcher)
                onOpenModelLoading(id)
            },
            onDismiss = { onEvent(ChatEvent.DismissModelSwitcher) },
        )
    }

    uiState.editingMessage?.let { target ->
        EditPromptDialog(
            initialText = target.content,
            onDismiss = { onEvent(ChatEvent.CancelEditMessage) },
            onConfirm = { updated -> onEvent(ChatEvent.ConfirmEditMessage(updated)) },
        )
    }

    if (uiState.isRenameDialogOpen && uiState.conversation != null) {
        RenameConversationDialog(
            currentTitle = uiState.conversation.title,
            onDismiss = { onEvent(ChatEvent.DismissRenameDialog) },
            onConfirm = { nextTitle -> onEvent(ChatEvent.ConfirmRename(nextTitle)) },
        )
    }

    uiState.pendingRiskConfirmationModelId?.let { riskyModelId ->
        val modelName = uiState.installedModels.firstOrNull { it.id == riskyModelId }?.displayName ?: riskyModelId
        ChatRiskConfirmDialog(
            modelName = modelName,
            preflight = uiState.pendingRiskPreflight,
            onConfirm = { onEvent(ChatEvent.ConfirmRiskLoadAndProceed) },
            onDismiss = { onEvent(ChatEvent.DismissRiskConfirmation) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatHeaderBar(
    uiState: ChatUiState,
    palette: ChatGlassPalette,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onNavigateBack: () -> Unit,
    onOpenChatSettings: () -> Unit,
    onOpenModelLoading: (String) -> Unit,
    onEvent: (ChatEvent) -> Unit,
) {
    val activeModel = uiState.activeModel
    val runtime = uiState.runtimeStatus
    val hasMessages = uiState.visibleBranch.isNotEmpty()
    val chipStatus = when {
        runtime.state == InferenceLifecycleState.LOADING -> ActiveModelStatus.LOADING
        runtime.state == InferenceLifecycleState.GENERATING ||
            runtime.state == InferenceLifecycleState.STOPPING -> ActiveModelStatus.GENERATING
        runtime.state == InferenceLifecycleState.ERROR -> ActiveModelStatus.ERROR
        activeModel != null &&
            runtime.loadedModelId == activeModel.id &&
            runtime.state == InferenceLifecycleState.READY -> ActiveModelStatus.READY
        activeModel != null -> ActiveModelStatus.IDLE
        else -> ActiveModelStatus.NO_MODEL
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to palette.headerScrimTop,
                        0.80f to palette.headerScrimTop.copy(alpha = palette.headerScrimTop.alpha * 0.72f),
                        1.0f to palette.headerScrimBottom,
                    ),
                ),
            ),
    ) {
        CenterAlignedTopAppBar(
            navigationIcon = {
                GlassHeaderIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.chat_back_cd),
                    palette = palette,
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .testTag("chat_back_button"),
                )
            },
            title = {
                if (hasMessages) {
                    Text(
                        text = uiState.conversation?.title ?: stringResource(R.string.chat_default_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .clickable(enabled = uiState.conversation != null) {
                                onEvent(ChatEvent.OpenRenameDialog)
                            },
                    )
                }
            },
            actions = {
                if (!hasMessages) {
                    GlassHeaderIconButton(
                        icon = Icons.Outlined.Tune,
                        contentDescription = stringResource(R.string.chat_settings_cd),
                        palette = palette,
                        enabled = uiState.conversation != null,
                        onClick = onOpenChatSettings,
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .testTag("chat_settings_button"),
                    )
                } else {
                    Box(modifier = Modifier.padding(end = 4.dp)) {
                        GlassHeaderIconButton(
                            icon = Icons.Outlined.MoreHoriz,
                            contentDescription = stringResource(R.string.chat_more_cd),
                            palette = palette,
                            onClick = { onMenuExpandedChange(true) },
                            modifier = Modifier.testTag("chat_more_button"),
                        )
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { onMenuExpandedChange(false) },
                            containerColor = palette.sheetContainer,
                        ) {
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.chat_settings_cd)) },
                                onClick = {
                                    onMenuExpandedChange(false)
                                    onOpenChatSettings()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.chats_rename_cta)) },
                                onClick = {
                                    onMenuExpandedChange(false)
                                    onEvent(ChatEvent.OpenRenameDialog)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.chats_export_md_cta)) },
                                onClick = {
                                    onMenuExpandedChange(false)
                                    onEvent(ChatEvent.RequestExport(ChatExportFormat.MARKDOWN))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.chats_export_json_cta)) },
                                onClick = {
                                    onMenuExpandedChange(false)
                                    onEvent(ChatEvent.RequestExport(ChatExportFormat.JSON))
                                },
                            )
                            activeModel?.let { model ->
                                DropdownMenuItem(
                                    text = { Text(text = stringResource(R.string.chat_open_runtime_menu)) },
                                    onClick = {
                                        onMenuExpandedChange(false)
                                        onOpenModelLoading(model.id)
                                    },
                                )
                            }
                        }
                    }
                }
            },
            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent,
            ),
        )

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModelStatusChip(
                        status = chipStatus,
                        modelName = activeModel?.displayName ?: runtime.loadedModelName,
                        onClick = { onEvent(ChatEvent.OpenModelSwitcher) },
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag("chat_model_chip"),
                    )
                    if (runtime.lastTokensPerSecond > 0.0 && hasMessages) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Row(
                            modifier = Modifier
                                .chatLiquidGlassPill(palette = palette)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Speed,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = stringResource(R.string.chat_speed_badge, runtime.lastTokensPerSecond),
                                style = CairnMonoStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = runtime.state == InferenceLifecycleState.LOADING) {
                    LinearProgressIndicator(
                        progress = { runtime.loadProgressFraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        strokeCap = StrokeCap.Round,
                        trackColor = palette.subtleSurface,
                    )
                }

                if (hasMessages || uiState.isNearingContextLimit) {
                    ContextFitBanner(
                        estimatedTokens = uiState.estimatedContextTokens,
                        contextWindow = uiState.activeContextWindow,
                        truncatedTurnCount = uiState.truncatedTurnCount,
                        nearingLimit = uiState.isNearingContextLimit,
                        palette = palette,
                        onOpenChatSettings = onOpenChatSettings,
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassHeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    palette: ChatGlassPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(palette.pillSurface)
                .border(1.dp, palette.pillRim, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                },
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ChatBodyContent(
    uiState: ChatUiState,
    palette: ChatGlassPalette,
    onEvent: (ChatEvent) -> Unit,
    onOpenChatSettings: () -> Unit,
    onOpenModelLoading: (String) -> Unit,
    onCopyText: (String) -> Unit,
) {
    val activeModel = uiState.activeModel
    val density = LocalDensity.current
    val bottomInsets = WindowInsets.ime.union(WindowInsets.navigationBars)
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val lastAssistantId = remember(uiState.visibleBranch) {
        uiState.visibleBranch.lastOrNull { it.message.role == ChatRole.ASSISTANT }?.message?.id
    }

    val listState = rememberLazyListState()
    LaunchedEffect(uiState.visibleBranch.size, uiState.streamingText.length, imeBottomPx > 0) {
        if (uiState.visibleBranch.isNotEmpty()) {
            listState.scrollToItem(uiState.visibleBranch.size)
        }
    }

    val timeLabel = remember(uiState.visibleBranch.firstOrNull()?.message?.createdAtMillis) {
        val ts = uiState.visibleBranch.firstOrNull()?.message?.createdAtMillis ?: System.currentTimeMillis()
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ts))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .align(Alignment.CenterHorizontally)
                .testTag("chat_message_list"),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 6.dp,
                bottom = 14.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (uiState.visibleBranch.isEmpty()) {
                item(key = "starter_prompts") {
                    ChatStarterPromptsCard(
                        palette = palette,
                        onSelectPrompt = { prompt ->
                            onEvent(ChatEvent.SendMessage(promptOverride = prompt))
                        },
                    )
                }
            } else {
                item(key = "conversation_timestamp") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(palette.subtleSurface)
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.chat_today_time, timeLabel),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                itemsIndexed(
                    items = uiState.visibleBranch,
                    key = { _, item -> item.message.id },
                ) { _, visibleItem ->
                    val isStreamingThis = visibleItem.message.id == uiState.streamingMessageId
                    ChatMessageCard(
                        item = visibleItem,
                        isStreamingThisMessage = isStreamingThis,
                        streamingText = uiState.streamingText,
                        isBusy = uiState.isGenerating,
                        isLastAssistantMessage = visibleItem.message.id == lastAssistantId,
                        palette = palette,
                        onCopyText = onCopyText,
                        onRegenerate = { id -> onEvent(ChatEvent.RegenerateAssistant(id)) },
                        onEditUserMessage = { msg -> onEvent(ChatEvent.StartEditMessage(msg)) },
                        onDeleteMessage = { id -> onEvent(ChatEvent.DeleteMessage(id)) },
                        onSwitchBranch = { siblingId -> onEvent(ChatEvent.SwitchBranch(siblingId)) },
                        onSendFollowUp = { prompt ->
                            onEvent(ChatEvent.SendMessage(promptOverride = prompt))
                        },
                    )
                }
            }

            uiState.error?.let { err ->
                item(key = "chat_error_bubble") {
                    ChatErrorBubble(
                        error = err,
                        hasActiveModel = activeModel != null,
                        palette = palette,
                        onRetry = { onEvent(ChatEvent.RetryLastTurn) },
                        onOpenRuntime = {
                            activeModel?.id?.let(onOpenModelLoading)
                                ?: onEvent(ChatEvent.OpenModelSwitcher)
                        },
                        onDismiss = { onEvent(ChatEvent.DismissError) },
                    )
                }
            }
        }

        // Detached floating pill composer + circular Ember action button matching the reference layout.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.40f to palette.bottomScrim.copy(alpha = palette.bottomScrim.alpha * 0.45f),
                            1.0f to palette.bottomScrim,
                        ),
                    ),
                )
                .windowInsetsPadding(bottomInsets),
            contentAlignment = Alignment.BottomCenter,
        ) {
            ChatComposerBar(
                composerText = uiState.composerText,
                isGenerating = uiState.isGenerating,
                isLoadingModel = uiState.runtimeStatus.state == InferenceLifecycleState.LOADING,
                palette = palette,
                onComposerChange = { onEvent(ChatEvent.UpdateComposer(it)) },
                onSend = { onEvent(ChatEvent.SendMessage()) },
                onStop = { onEvent(ChatEvent.StopGeneration) },
                modifier = Modifier.widthIn(max = 720.dp),
            )
        }
    }
}

@Composable
private fun ChatComposerBar(
    composerText: String,
    isGenerating: Boolean,
    isLoadingModel: Boolean,
    palette: ChatGlassPalette,
    onComposerChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val capsuleShape = RoundedCornerShape(999.dp)
    val canSend = composerText.isNotBlank() && !isLoadingModel
    val cs = MaterialTheme.colorScheme
    val ext = CairnThemeTokens.extendedColors
    val placeholder = stringResource(
        if (isLoadingModel) {
            R.string.chat_composer_loading_placeholder
        } else {
            R.string.chat_composer_type_hint
        },
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 50.dp)
                .chatLiquidGlass(
                    shape = capsuleShape,
                    topColor = palette.pillSurface,
                    midColor = palette.pillSurface,
                    bottomColor = palette.bodyBottom,
                    rimTop = palette.rimTop,
                    rimMid = palette.pillRim,
                    rimBottom = palette.rimBottom,
                    sheenTop = palette.sheenTop,
                    shadowOuter = palette.shadowOuter,
                    elevationSpread = 6.dp,
                )
                .padding(start = 18.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (composerText.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = composerText,
                    onValueChange = onComposerChange,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_composer_input"),
                )
            }
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = stringResource(R.string.chat_composer_offline_cd),
                tint = ext.offlineReady.copy(alpha = 0.85f),
                modifier = Modifier.size(18.dp),
            )
        }

        AnimatedContent(
            targetState = isGenerating,
            transitionSpec = {
                (fadeIn() + scaleIn(initialScale = 0.85f)) togetherWith
                    (fadeOut() + scaleOut(targetScale = 0.85f))
            },
            label = "composer_action_swap",
        ) { generating ->
            if (generating) {
                IconButton(
                    onClick = onStop,
                    modifier = Modifier.testTag("chat_stop_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .drawBehind {
                                drawCircle(
                                    color = cs.error.copy(alpha = 0.28f),
                                    radius = size.minDimension * 0.60f,
                                )
                            }
                            .clip(CircleShape)
                            .background(cs.error),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = stringResource(R.string.chat_stop_cd),
                            tint = cs.onError,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            } else {
                IconButton(
                    onClick = onSend,
                    enabled = canSend,
                    modifier = Modifier.testTag("chat_send_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .drawBehind {
                                val glowColor = if (canSend) {
                                    palette.composerGlow
                                } else {
                                    palette.composerGlow.copy(alpha = 0.16f)
                                }
                                drawCircle(
                                    color = glowColor,
                                    radius = size.minDimension * 0.60f,
                                )
                            }
                            .clip(CircleShape)
                            .background(
                                if (canSend) cs.primary else cs.primary.copy(alpha = 0.72f),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.chat_send_cd),
                            tint = cs.onPrimary.copy(alpha = if (canSend) 1f else 0.78f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Chat Active Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "Chat Active Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Composable
private fun ChatScreenPreview() {
    val sampleModel = InstalledModel(
        id = "m1",
        modelId = "Qwen/Qwen2.5-3B",
        repoId = "Qwen/Qwen2.5-3B",
        fileGroupId = "g1",
        displayName = "Qwen2.5-3B-Q4_K_M.gguf",
        quantization = "Q4_K_M",
        localPath = "/data/models/qwen.gguf",
        totalSizeBytes = 2_010_000_000L,
        installedAtMillis = 1000L,
        status = InstalledModelStatus.READY,
        isDefault = true,
    )
    val userMsg = ChatMessage(
        id = "u1",
        conversationId = "c1",
        parentId = null,
        role = ChatRole.USER,
        content = "Write a concise Kotlin sum helper.",
        modelId = null,
        createdAtMillis = 1000L,
    )
    val assistantMsg = ChatMessage(
        id = "a1",
        conversationId = "c1",
        parentId = "u1",
        role = ChatRole.ASSISTANT,
        content = "Here is a clean helper:\n\n```kotlin\nfun sum(items: List<Int>): Int = items.sum()\n```",
        modelId = "Qwen2.5-3B-Q4_K_M.gguf",
        createdAtMillis = 2000L,
        tokenCount = 24,
        stats = GenerationStats(tokensGenerated = 24, tokensPerSecond = 21.4, ttftMs = 180L),
    )
    CairnTheme(themeMode = ThemeMode.DARK) {
        ChatScreen(
            uiState = ChatUiState(
                isLoading = false,
                conversation = Conversation(
                    id = "c1",
                    title = "Kotlin Offline Helpers",
                    createdAtMillis = 1000L,
                    updatedAtMillis = 2000L,
                    activeLeafId = "a1",
                ),
                visibleBranch = listOf(
                    VisibleChatMessage(userMsg, 0, 1, listOf("u1")),
                    VisibleChatMessage(assistantMsg, 1, 2, listOf("a0", "a1")),
                ),
                installedModels = listOf(sampleModel),
                selectedModelId = "m1",
                runtimeStatus = InferenceRuntimeStatus(
                    state = InferenceLifecycleState.READY,
                    loadedModelId = "m1",
                    loadedModelName = sampleModel.displayName,
                    lastTokensPerSecond = 21.4,
                ),
                estimatedContextTokens = 420,
                activeContextWindow = 4096,
            ),
            onEvent = {},
            onNavigateBack = {},
            onOpenChatSettings = {},
            onOpenModelLoading = {},
            onCopyText = {},
        )
    }
}

@Preview(name = "Chat Empty Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "Chat Empty Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Composable
private fun ChatScreenEmptyPreview() {
    CairnTheme(themeMode = ThemeMode.LIGHT) {
        ChatScreen(
            uiState = ChatUiState(
                isLoading = false,
                conversation = Conversation(
                    id = "c1",
                    title = "New chat",
                    createdAtMillis = 1000L,
                    updatedAtMillis = 1000L,
                ),
            ),
            onEvent = {},
            onNavigateBack = {},
            onOpenChatSettings = {},
            onOpenModelLoading = {},
            onCopyText = {},
        )
    }
}
