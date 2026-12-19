package com.cairn.feature.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.components.ModelStatusChip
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

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .testTag("chat_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("chat_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.chat_back_cd),
                        )
                    }
                },
                title = {
                    Text(
                        text = uiState.conversation?.title ?: stringResource(R.string.chat_default_title),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = uiState.conversation != null) {
                            onEvent(ChatEvent.OpenRenameDialog)
                        },
                    )
                },
                actions = {
                    IconButton(
                        onClick = onOpenChatSettings,
                        enabled = uiState.conversation != null,
                        modifier = Modifier.testTag("chat_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.chat_settings_cd),
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.testTag("chat_more_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = stringResource(R.string.chat_more_cd),
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.chats_rename_cta)) },
                                onClick = {
                                    menuExpanded = false
                                    onEvent(ChatEvent.OpenRenameDialog)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.chats_export_md_cta)) },
                                onClick = {
                                    menuExpanded = false
                                    onEvent(ChatEvent.RequestExport(ChatExportFormat.MARKDOWN))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(text = stringResource(R.string.chats_export_json_cta)) },
                                onClick = {
                                    menuExpanded = false
                                    onEvent(ChatEvent.RequestExport(ChatExportFormat.JSON))
                                },
                            )
                            activeModel?.let { model ->
                                DropdownMenuItem(
                                    text = { Text(text = stringResource(R.string.chat_open_runtime_menu)) },
                                    onClick = {
                                        menuExpanded = false
                                        onOpenModelLoading(model.id)
                                    },
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            ChatComposerBar(
                composerText = uiState.composerText,
                isGenerating = uiState.isGenerating,
                isLoadingModel = uiState.runtimeStatus.state == InferenceLifecycleState.LOADING,
                onComposerChange = { onEvent(ChatEvent.UpdateComposer(it)) },
                onSend = { onEvent(ChatEvent.SendMessage()) },
                onStop = { onEvent(ChatEvent.StopGeneration) },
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
                    onEvent = onEvent,
                    onOpenChatSettings = onOpenChatSettings,
                    onOpenModelLoading = onOpenModelLoading,
                    onCopyText = onCopyText,
                )
            }
        }
    }

    if (uiState.isModelSwitcherOpen) {
        ModelSwitcherBottomSheet(
            models = uiState.installedModels,
            selectedModelId = uiState.selectedModelId,
            runtimeStatus = uiState.runtimeStatus,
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

@Composable
private fun ChatBodyContent(
    uiState: ChatUiState,
    onEvent: (ChatEvent) -> Unit,
    onOpenChatSettings: () -> Unit,
    onOpenModelLoading: (String) -> Unit,
    onCopyText: (String) -> Unit,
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

    val listState = rememberLazyListState()
    LaunchedEffect(uiState.visibleBranch.size, uiState.streamingText.length) {
        if (uiState.visibleBranch.isNotEmpty()) {
            listState.scrollToItem(uiState.visibleBranch.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 720.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModelStatusChip(
                status = chipStatus,
                modelName = activeModel?.displayName ?: runtime.loadedModelName,
                onClick = { onEvent(ChatEvent.OpenModelSwitcher) },
                modifier = Modifier.testTag("chat_model_chip"),
            )
            if (runtime.lastTokensPerSecond > 0.0) {
                Text(
                    text = "${"%.1f".format(runtime.lastTokensPerSecond)} tok/s",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (runtime.state == InferenceLifecycleState.LOADING) {
            LinearProgressIndicator(
                progress = { runtime.loadProgressFraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        if (uiState.visibleBranch.isNotEmpty() || uiState.isNearingContextLimit) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                ContextFitBanner(
                    estimatedTokens = uiState.estimatedContextTokens,
                    contextWindow = uiState.activeContextWindow,
                    truncatedTurnCount = uiState.truncatedTurnCount,
                    nearingLimit = uiState.isNearingContextLimit,
                    onOpenChatSettings = onOpenChatSettings,
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("chat_message_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (uiState.visibleBranch.isEmpty()) {
                item(key = "starter_prompts") {
                    ChatStarterPromptsCard(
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
    }
}

@Composable
private fun ChatComposerBar(
    composerText: String,
    isGenerating: Boolean,
    isLoadingModel: Boolean,
    onComposerChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = composerText,
                onValueChange = onComposerChange,
                placeholder = { Text(text = stringResource(R.string.chat_composer_placeholder)) },
                maxLines = 5,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_composer_input"),
            )
            if (isGenerating) {
                FilledIconButton(
                    onClick = onStop,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("chat_stop_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Stop,
                        contentDescription = stringResource(R.string.chat_stop_cd),
                    )
                }
            } else {
                FilledIconButton(
                    onClick = onSend,
                    enabled = composerText.isNotBlank() && !isLoadingModel,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("chat_send_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Send,
                        contentDescription = stringResource(R.string.chat_send_cd),
                    )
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
