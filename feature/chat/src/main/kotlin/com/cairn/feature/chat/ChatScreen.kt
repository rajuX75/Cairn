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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
    val activeModel = uiState.activeModel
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
                ChatLiquidGlassTopBar(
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
private fun ChatLiquidGlassTopBar(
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
                        0.76f to palette.headerScrimTop.copy(alpha = palette.headerScrimTop.alpha * 0.85f),
                        1.0f to palette.headerScrimBottom,
                    ),
                ),
            ),
    ) {
        TopAppBar(
            navigationIcon = {
                GlassHeaderIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.chat_back_cd),
                    palette = palette,
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("chat_back_button"),
                )
            },
            title = {
                Text(
                    text = uiState.conversation?.title ?: stringResource(R.string.chat_default_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .clickable(enabled = uiState.conversation != null) {
                            onEvent(ChatEvent.OpenRenameDialog)
                        },
                )
            },
            actions = {
                GlassHeaderIconButton(
                    icon = Icons.Outlined.Tune,
                    contentDescription = stringResource(R.string.chat_settings_cd),
                    palette = palette,
                    enabled = uiState.conversation != null,
                    onClick = onOpenChatSettings,
                    modifier = Modifier.testTag("chat_settings_button"),
                )
                Box {
                    GlassHeaderIconButton(
                        icon = Icons.Outlined.MoreVert,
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
            },
            colors = TopAppBarDefaults.topAppBarColors(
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
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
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
                    if (runtime.lastTokensPerSecond > 0.0) {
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

                if (uiState.visibleBranch.isNotEmpty() || uiState.isNearingContextLimit) {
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
                .size(38.dp)
                .chatLiquidGlassPill(palette = palette, shape = CircleShape),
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

    val listState = rememberLazyListState()
    LaunchedEffect(uiState.visibleBranch.size, uiState.streamingText.length, imeBottomPx > 0) {
        if (uiState.visibleBranch.isNotEmpty()) {
            listState.scrollToItem(uiState.visibleBranch.lastIndex)
        }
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
                bottom = 12.dp,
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
                items(
                    items = uiState.visibleBranch,
                    key = { it.message.id },
                ) { visibleItem ->
                    val isStreamingThis = visibleItem.message.id == uiState.streamingMessageId
                    ChatMessageCard(
                        item = visibleItem,
                        isStreamingThisMessage = isStreamingThis,
                        streamingText = uiState.streamingText,
                        isBusy = uiState.isGenerating,
                        palette = palette,
                        onCopyText = onCopyText,
                        onRegenerate = { id -> onEvent(ChatEvent.RegenerateAssistant(id)) },
                        onEditUserMessage = { msg -> onEvent(ChatEvent.StartEditMessage(msg)) },
                        onDeleteMessage = { id -> onEvent(ChatEvent.DeleteMessage(id)) },
                        onSwitchBranch = { siblingId -> onEvent(ChatEvent.SwitchBranch(siblingId)) },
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

        // Floating liquid glass composer pinned cleanly above ime.union(navigationBars) with zero gap.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.35f to palette.bottomScrim.copy(alpha = palette.bottomScrim.alpha * 0.45f),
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
    val capsuleShape = RoundedCornerShape(28.dp)
    val canSend = composerText.isNotBlank() && !isLoadingModel
    val cs = MaterialTheme.colorScheme
    val placeholder = stringResource(
        if (isLoadingModel) {
            R.string.chat_composer_loading_placeholder
        } else {
            R.string.chat_composer_placeholder
        },
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .chatLiquidGlass(
                shape = capsuleShape,
                topColor = palette.bodyTop,
                midColor = palette.bodyMid,
                bottomColor = palette.bodyBottom,
                rimTop = if (canSend || isGenerating) palette.userRimTop else palette.rimTop,
                rimMid = palette.rimMid,
                rimBottom = if (canSend || isGenerating) palette.userRimBottom else palette.rimBottom,
                sheenTop = palette.sheenTop,
                shadowOuter = palette.shadowOuter,
                shadowInner = palette.shadowInner,
                strokeWidth = 1.dp,
                elevationSpread = 10.dp,
            )
            .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 40.dp)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (composerText.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = composerText,
                onValueChange = onComposerChange,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                maxLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("chat_composer_input"),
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
                            .size(40.dp)
                            .drawBehind {
                                drawCircle(
                                    color = cs.error.copy(alpha = 0.24f),
                                    radius = size.minDimension * 0.62f,
                                )
                            }
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(cs.error, cs.error.copy(alpha = 0.82f)),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = stringResource(R.string.chat_stop_cd),
                            tint = cs.onError,
                            modifier = Modifier.size(20.dp),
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
                            .size(40.dp)
                            .drawBehind {
                                if (canSend) {
                                    drawCircle(
                                        color = palette.composerGlow,
                                        radius = size.minDimension * 0.62f,
                                    )
                                }
                            }
                            .clip(CircleShape)
                            .background(
                                if (canSend) {
                                    Brush.linearGradient(
                                        colors = listOf(cs.primary, cs.primary.copy(alpha = 0.82f)),
                                    )
                                } else {
                                    Brush.linearGradient(
                                        colors = listOf(palette.subtleSurface, palette.subtleSurface),
                                    )
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.chat_send_cd),
                            tint = if (canSend) cs.onPrimary else cs.onSurfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Chat Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "Chat Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Preview(name = "Chat Large Font", fontScale = 2.0f, showBackground = true, backgroundColor = 0xFF14161A)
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
