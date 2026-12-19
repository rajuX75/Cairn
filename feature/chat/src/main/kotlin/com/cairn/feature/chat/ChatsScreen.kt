package com.cairn.feature.chat

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.components.CairnEmptyState
import com.cairn.core.ui.components.LocalCairnBottomBarPadding
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.ChatExportFormat
import com.cairn.domain.model.Conversation
import com.cairn.domain.model.ConversationListItem
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.usecase.DeleteConversationUseCase
import com.cairn.domain.usecase.ExportConversationUseCase
import com.cairn.domain.usecase.ObserveConversationsUseCase
import com.cairn.domain.usecase.ObserveInferenceStatusUseCase
import com.cairn.domain.usecase.ObserveInstalledModelsUseCase
import com.cairn.domain.usecase.RenameConversationUseCase
import com.cairn.domain.usecase.SearchConversationsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class ChatsUiState(
    val conversations: List<ConversationListItem> = emptyList(),
    val searchResults: List<ConversationListItem>? = null,
    val searchQuery: String = "",
    val installedModels: List<InstalledModel> = emptyList(),
    val runtimeStatus: InferenceRuntimeStatus = InferenceRuntimeStatus(),
    val pendingRenameConversation: Conversation? = null,
    val pendingDeleteConversation: Conversation? = null,
    val pendingExportContent: String? = null,
    val pendingExportFilename: String? = null,
) {
    val activeOrDefaultModel: InstalledModel?
        get() = installedModels.firstOrNull { it.id == runtimeStatus.loadedModelId }
            ?: installedModels.firstOrNull { it.isDefault }
            ?: installedModels.firstOrNull()

    val displayedConversations: List<ConversationListItem>
        get() = if (searchQuery.isBlank()) conversations else searchResults.orEmpty()
}

sealed interface ChatsEvent {
    data class UpdateSearch(val query: String) : ChatsEvent
    data class RequestRename(val conversation: Conversation) : ChatsEvent
    data object DismissRename : ChatsEvent
    data class ConfirmRename(val conversationId: String, val title: String) : ChatsEvent
    data class RequestDelete(val conversation: Conversation) : ChatsEvent
    data object DismissDelete : ChatsEvent
    data class ConfirmDelete(val conversationId: String) : ChatsEvent
    data class RequestExport(val conversation: Conversation, val format: ChatExportFormat) : ChatsEvent
    data object ConsumeExport : ChatsEvent
}

@HiltViewModel
@Suppress("LongParameterList")
class ChatsViewModel @Inject constructor(
    observeConversationsUseCase: ObserveConversationsUseCase,
    private val searchConversationsUseCase: SearchConversationsUseCase,
    private val renameConversationUseCase: RenameConversationUseCase,
    private val deleteConversationUseCase: DeleteConversationUseCase,
    private val exportConversationUseCase: ExportConversationUseCase,
    observeInstalledModelsUseCase: ObserveInstalledModelsUseCase,
    observeInferenceStatusUseCase: ObserveInferenceStatusUseCase,
) : ViewModel() {

    private val mutableUiState = MutableStateFlow(ChatsUiState())
    val uiState: StateFlow<ChatsUiState> = mutableUiState.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                observeConversationsUseCase(),
                observeInstalledModelsUseCase(),
                observeInferenceStatusUseCase(),
            ) { conversations, models, status ->
                Triple(conversations, models, status)
            }
                .catch { /* preserve last valid snapshot */ }
                .collect { (conversations, models, status) ->
                    mutableUiState.update { state ->
                        state.copy(
                            conversations = conversations,
                            installedModels = models,
                            runtimeStatus = status,
                        )
                    }
                }
        }
    }

    fun onEvent(event: ChatsEvent) {
        when (event) {
            is ChatsEvent.UpdateSearch -> handleSearch(event.query)
            is ChatsEvent.RequestRename -> mutableUiState.update {
                it.copy(pendingRenameConversation = event.conversation)
            }
            ChatsEvent.DismissRename -> mutableUiState.update { it.copy(pendingRenameConversation = null) }
            is ChatsEvent.ConfirmRename -> viewModelScope.launch {
                mutableUiState.update { it.copy(pendingRenameConversation = null) }
                renameConversationUseCase(event.conversationId, event.title)
            }
            is ChatsEvent.RequestDelete -> mutableUiState.update {
                it.copy(pendingDeleteConversation = event.conversation)
            }
            ChatsEvent.DismissDelete -> mutableUiState.update { it.copy(pendingDeleteConversation = null) }
            is ChatsEvent.ConfirmDelete -> viewModelScope.launch {
                mutableUiState.update { it.copy(pendingDeleteConversation = null) }
                deleteConversationUseCase(event.conversationId)
            }
            is ChatsEvent.RequestExport -> handleExport(event.conversation, event.format)
            ChatsEvent.ConsumeExport -> mutableUiState.update {
                it.copy(pendingExportContent = null, pendingExportFilename = null)
            }
        }
    }

    private fun handleSearch(query: String) {
        mutableUiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        if (query.isBlank()) {
            mutableUiState.update { it.copy(searchResults = null) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(150L)
            when (val res = searchConversationsUseCase(query)) {
                is AppResult.Success -> mutableUiState.update { it.copy(searchResults = res.data) }
                is AppResult.Failure -> mutableUiState.update { it.copy(searchResults = emptyList()) }
            }
        }
    }

    private fun handleExport(conversation: Conversation, format: ChatExportFormat) {
        val slug = conversation.title
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .ifEmpty { "cairn-chat" }
        viewModelScope.launch {
            when (val res = exportConversationUseCase(conversation.id, format)) {
                is AppResult.Success -> mutableUiState.update {
                    it.copy(
                        pendingExportContent = res.data,
                        pendingExportFilename = "$slug.${format.extension}",
                    )
                }
                is AppResult.Failure -> Unit
            }
        }
    }
}

@Composable
fun ChatsRoute(
    onOpenExplore: () -> Unit,
    onOpenConversation: (String?) -> Unit = {},
    onOpenModelLoading: (String) -> Unit = {},
    onOpenModelSettings: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: ChatsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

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
        viewModel.onEvent(ChatsEvent.ConsumeExport)
    }

    LaunchedEffect(uiState.pendingExportContent, uiState.pendingExportFilename) {
        val filename = uiState.pendingExportFilename
        if (uiState.pendingExportContent != null && filename != null) {
            exportLauncher.launch(filename)
        }
    }

    ChatsScreen(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onOpenExplore = onOpenExplore,
        onOpenConversation = onOpenConversation,
        onOpenModelLoading = onOpenModelLoading,
        onOpenModelSettings = onOpenModelSettings,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsScreen(
    uiState: ChatsUiState,
    onEvent: (ChatsEvent) -> Unit = {},
    onOpenExplore: () -> Unit,
    onOpenConversation: (String?) -> Unit = {},
    onOpenModelLoading: (String) -> Unit = {},
    onOpenModelSettings: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val activeModel = uiState.activeOrDefaultModel
    val displayed = uiState.displayedConversations

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("chats_screen"),
    ) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.chats_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            actions = {
                if (activeModel != null) {
                    TextButton(
                        onClick = { onOpenConversation(null) },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("chats_new_chat_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AddComment,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(text = stringResource(R.string.chats_new_chat_cta))
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
            ),
        )

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .testTag("chats_list"),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 12.dp,
                    bottom = 12.dp + LocalCairnBottomBarPadding.current,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.conversations.isNotEmpty() || uiState.searchQuery.isNotBlank()) {
                    item(key = "search_bar") {
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = { onEvent(ChatsEvent.UpdateSearch(it)) },
                            placeholder = { Text(text = stringResource(R.string.chats_search_hint)) },
                            singleLine = true,
                            leadingIcon = { Icon(imageVector = Icons.Outlined.Search, contentDescription = null) },
                            trailingIcon = {
                                if (uiState.searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { onEvent(ChatsEvent.UpdateSearch("")) },
                                        modifier = Modifier.testTag("chats_search_clear"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = stringResource(R.string.chats_search_clear_cd),
                                        )
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chats_search_input"),
                        )
                    }
                }

                if (displayed.isEmpty()) {
                    item(key = "empty_state") {
                        if (uiState.searchQuery.isNotBlank()) {
                            CairnEmptyState(
                                title = stringResource(R.string.chats_search_empty_title),
                                description = stringResource(R.string.chats_search_empty_description),
                                icon = Icons.Outlined.Search,
                            )
                        } else {
                            CairnEmptyState(
                                title = stringResource(R.string.chats_empty_title),
                                description = stringResource(R.string.chats_empty_description),
                                icon = Icons.Outlined.Forum,
                                actionLabel = stringResource(
                                    if (activeModel != null) {
                                        R.string.chats_new_chat_cta
                                    } else {
                                        R.string.chats_explore_cta
                                    },
                                ),
                                onAction = {
                                    if (activeModel != null) {
                                        onOpenConversation(null)
                                    } else {
                                        onOpenExplore()
                                    }
                                },
                            )
                        }
                    }
                } else {
                    items(
                        items = displayed,
                        key = { it.conversation.id },
                    ) { item ->
                        ConversationHistoryCard(
                            item = item,
                            onOpen = { onOpenConversation(item.conversation.id) },
                            onRename = { onEvent(ChatsEvent.RequestRename(item.conversation)) },
                            onExportMarkdown = {
                                onEvent(ChatsEvent.RequestExport(item.conversation, ChatExportFormat.MARKDOWN))
                            },
                            onExportJson = {
                                onEvent(ChatsEvent.RequestExport(item.conversation, ChatExportFormat.JSON))
                            },
                            onDelete = { onEvent(ChatsEvent.RequestDelete(item.conversation)) },
                        )
                    }
                }

                if (activeModel != null) {
                    item(key = "runtime_card") {
                        CairnCard(modifier = Modifier.testTag("chats_runtime_launch_card")) {
                            Text(
                                text = stringResource(R.string.chats_ready_card_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(
                                    R.string.chats_ready_card_subtitle,
                                    activeModel.displayName,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val stageLabel = uiState.runtimeStatus.loadStageMessage
                            if (uiState.runtimeStatus.state != InferenceLifecycleState.IDLE && stageLabel != null) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stageLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = { onOpenModelLoading(activeModel.id) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("chats_open_runtime_button"),
                                ) {
                                    Text(text = stringResource(R.string.chats_open_runtime_cta))
                                }
                                OutlinedButton(
                                    onClick = { onOpenModelSettings(activeModel.id) },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("chats_open_settings_button"),
                                ) {
                                    Text(text = stringResource(R.string.chats_open_settings_cta))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    uiState.pendingRenameConversation?.let { target ->
        RenameConversationDialog(
            currentTitle = target.title,
            onDismiss = { onEvent(ChatsEvent.DismissRename) },
            onConfirm = { nextTitle -> onEvent(ChatsEvent.ConfirmRename(target.id, nextTitle)) },
        )
    }

    uiState.pendingDeleteConversation?.let { target ->
        DeleteConversationDialog(
            title = target.title,
            onDismiss = { onEvent(ChatsEvent.DismissDelete) },
            onConfirm = { onEvent(ChatsEvent.ConfirmDelete(target.id)) },
        )
    }
}

@Composable
private fun ConversationHistoryCard(
    item: ConversationListItem,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onExportMarkdown: () -> Unit,
    onExportJson: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val conv = item.conversation
    CairnCard(
        onClick = onOpen,
        modifier = Modifier.testTag("chats_conversation_card_${conv.id}"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = conv.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.testTag("chats_card_menu_${conv.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.chats_more_actions_cd),
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(text = stringResource(R.string.chats_rename_cta)) },
                        onClick = {
                            menuOpen = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(text = stringResource(R.string.chats_export_md_cta)) },
                        onClick = {
                            menuOpen = false
                            onExportMarkdown()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(text = stringResource(R.string.chats_export_json_cta)) },
                        onClick = {
                            menuOpen = false
                            onExportJson()
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.chats_delete_cta),
                                color = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                }
            }
        }
        val snippet = item.matchedSnippet ?: item.previewText
        if (snippet.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = snippet,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        val meta = buildList {
            add(stringResource(R.string.chats_message_count, item.messageCount))
            item.lastModelId?.let { add(it) }
        }.joinToString(" • ")
        Text(
            text = meta,
            style = CairnMonoStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DeleteConversationDialog(title: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.chats_delete_dialog_title)) },
        text = { Text(text = stringResource(R.string.chats_delete_dialog_body, title)) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("chats_delete_confirm_button"),
            ) {
                Text(text = stringResource(R.string.chats_delete_confirm))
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
