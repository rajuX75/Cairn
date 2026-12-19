package com.cairn.feature.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cairn.core.ui.components.CairnCard
import com.cairn.core.ui.components.CairnErrorState
import com.cairn.core.ui.components.CairnLoadingState
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.model.ChatSettings
import com.cairn.domain.model.PromptPreset
import com.cairn.domain.model.ThemeMode

@Composable
fun ChatSettingsRoute(
    conversationId: String,
    onNavigateBack: () -> Unit,
    viewModel: ChatSettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(conversationId) {
        viewModel.initialize(conversationId)
    }
    ChatSettingsScreen(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onNavigateBack = onNavigateBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatSettingsScreen(
    uiState: ChatSettingsUiState,
    onEvent: (ChatSettingsEvent) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("chat_settings_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("chat_settings_back"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.chat_settings_back_cd),
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.chat_settings_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                actions = {
                    TextButton(
                        onClick = { onEvent(ChatSettingsEvent.ResetDefaults) },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("chat_settings_reset_button"),
                    ) {
                        Text(text = stringResource(R.string.chat_settings_reset_cta))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            when {
                uiState.isLoading -> {
                    CairnLoadingState(modifier = Modifier.align(Alignment.Center))
                }
                uiState.error != null -> {
                    CairnErrorState(
                        error = uiState.error,
                        modifier = Modifier.padding(20.dp),
                    )
                }
                else -> {
                    ChatSettingsContent(uiState = uiState, onEvent = onEvent)
                }
            }
        }
    }

    if (uiState.showSavePresetDialog) {
        SavePresetDialog(
            onDismiss = { onEvent(ChatSettingsEvent.DismissSavePresetDialog) },
            onSave = { name -> onEvent(ChatSettingsEvent.ConfirmSavePreset(name)) },
        )
    }
}

@Composable
private fun ChatSettingsContent(uiState: ChatSettingsUiState, onEvent: (ChatSettingsEvent) -> Unit) {
    val sampling = uiState.settings.sampling
    val ext = CairnThemeTokens.extendedColors

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .testTag("chat_settings_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (uiState.savedBannerVisible) {
            item(key = "saved_banner") {
                CairnCard(modifier = Modifier.testTag("chat_settings_saved_banner")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.chat_settings_saved_banner),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.offlineReady,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { onEvent(ChatSettingsEvent.DismissBanner) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text(text = stringResource(com.cairn.core.ui.R.string.action_dismiss))
                        }
                    }
                }
            }
        }

        item(key = "system_prompt") {
            CairnCard {
                Text(
                    text = stringResource(R.string.chat_settings_system_prompt_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = uiState.systemPrompt,
                    onValueChange = { onEvent(ChatSettingsEvent.UpdateSystemPrompt(it)) },
                    placeholder = { Text(text = stringResource(R.string.chat_settings_system_prompt_hint)) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_settings_system_prompt_input"),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { onEvent(ChatSettingsEvent.OpenSavePresetDialog) },
                    enabled = uiState.systemPrompt.isNotBlank(),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("chat_settings_save_preset_button"),
                ) {
                    Text(text = stringResource(R.string.chat_settings_save_preset_cta))
                }
            }
        }

        if (uiState.presets.isNotEmpty()) {
            item(key = "presets") {
                CairnCard {
                    Text(
                        text = stringResource(R.string.chat_settings_presets_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        uiState.presets.forEach { preset ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                FilterChip(
                                    selected = uiState.systemPrompt == preset.text,
                                    onClick = { onEvent(ChatSettingsEvent.ApplyPreset(preset)) },
                                    label = { Text(text = preset.name) },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("chat_preset_chip_${preset.id}"),
                                )
                                IconButton(
                                    onClick = { onEvent(ChatSettingsEvent.DeletePreset(preset.id)) },
                                    modifier = Modifier.testTag("chat_preset_delete_${preset.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.chats_delete_cta),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "sampling") {
            CairnCard {
                Text(
                    text = stringResource(R.string.chat_settings_sampling_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.chat_settings_temperature_label, sampling.temperature),
                    style = CairnMonoStyle,
                )
                Slider(
                    value = sampling.temperature,
                    onValueChange = { onEvent(ChatSettingsEvent.SetTemperature(it)) },
                    valueRange = 0f..2f,
                    modifier = Modifier.testTag("chat_settings_temperature_slider"),
                )

                Text(
                    text = stringResource(R.string.chat_settings_top_p_label, sampling.topP),
                    style = CairnMonoStyle,
                )
                Slider(
                    value = sampling.topP,
                    onValueChange = { onEvent(ChatSettingsEvent.SetTopP(it)) },
                    valueRange = 0.1f..1f,
                    modifier = Modifier.testTag("chat_settings_top_p_slider"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.chat_settings_top_k_label, sampling.topK),
                        style = CairnMonoStyle,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                onEvent(ChatSettingsEvent.SetTopK((sampling.topK - 5).coerceAtLeast(1)))
                            },
                            enabled = sampling.topK > 1,
                            modifier = Modifier.testTag("chat_settings_topk_decrease"),
                        ) {
                            Icon(imageVector = Icons.Outlined.Remove, contentDescription = null)
                        }
                        IconButton(
                            onClick = {
                                onEvent(ChatSettingsEvent.SetTopK((sampling.topK + 5).coerceAtMost(200)))
                            },
                            enabled = sampling.topK < 200,
                            modifier = Modifier.testTag("chat_settings_topk_increase"),
                        ) {
                            Icon(imageVector = Icons.Outlined.Add, contentDescription = null)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.chat_settings_repeat_penalty_label, sampling.repeatPenalty),
                    style = CairnMonoStyle,
                )
                Slider(
                    value = sampling.repeatPenalty,
                    onValueChange = { onEvent(ChatSettingsEvent.SetRepeatPenalty(it)) },
                    valueRange = 1f..1.5f,
                    modifier = Modifier.testTag("chat_settings_repeat_slider"),
                )
            }
        }

        item(key = "max_tokens") {
            CairnCard {
                Text(
                    text = stringResource(R.string.chat_settings_max_tokens_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChatSettingsViewModel.MAX_TOKENS_OPTIONS.forEach { count ->
                        FilterChip(
                            selected = sampling.maxTokens == count,
                            onClick = { onEvent(ChatSettingsEvent.SetMaxTokens(count)) },
                            label = { Text(text = count.toString(), style = CairnMonoStyle) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("max_tokens_chip_$count"),
                        )
                    }
                }
            }
        }

        item(key = "context_window") {
            CairnCard {
                Text(
                    text = stringResource(R.string.chat_settings_context_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.chat_settings_context_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChatSettingsViewModel.CONTEXT_LENGTH_OPTIONS.forEach { ctx ->
                        FilterChip(
                            selected = (sampling.contextLengthOverride ?: 4096) == ctx,
                            onClick = { onEvent(ChatSettingsEvent.SetContextLength(ctx)) },
                            label = { Text(text = ctx.toString(), style = CairnMonoStyle) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("chat_context_chip_$ctx"),
                        )
                    }
                }
            }
        }

        item(key = "save_button") {
            Button(
                onClick = { onEvent(ChatSettingsEvent.SaveSettings) },
                enabled = !uiState.isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(bottom = 24.dp)
                    .testTag("chat_settings_save_button"),
            ) {
                Text(text = stringResource(R.string.chat_settings_save_cta))
            }
        }
    }
}

@Composable
private fun SavePresetDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.chat_settings_preset_dialog_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(text = stringResource(R.string.chat_settings_preset_name_label)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("chat_settings_preset_name_input"),
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(name) },
                enabled = name.isNotBlank(),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("chat_settings_preset_save_confirm"),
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

@Preview(name = "Chat Settings Dark", showBackground = true, backgroundColor = 0xFF14161A)
@Preview(name = "Chat Settings Light", showBackground = true, backgroundColor = 0xFFF6F4F0)
@Preview(name = "Chat Settings Large Font", fontScale = 2.0f, showBackground = true, backgroundColor = 0xFF14161A)
@Composable
private fun ChatSettingsPreview() {
    CairnTheme(themeMode = ThemeMode.DARK) {
        ChatSettingsScreen(
            uiState = ChatSettingsUiState(
                isLoading = false,
                conversationTitle = "Architecture Notes",
                systemPrompt = "Be concise and technical.",
                settings = ChatSettings(),
                presets = listOf(PromptPreset("p1", "Concise", "Be concise.")),
            ),
            onEvent = {},
            onNavigateBack = {},
        )
    }
}
