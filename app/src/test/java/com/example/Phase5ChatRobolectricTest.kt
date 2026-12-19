package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.domain.error.AppError
import com.cairn.domain.model.ChatMessage
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.ChatSettings
import com.cairn.domain.model.Conversation
import com.cairn.domain.model.ConversationListItem
import com.cairn.domain.model.GenerationStats
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.PromptPreset
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.VisibleChatMessage
import com.cairn.feature.chat.ChatEvent
import com.cairn.feature.chat.ChatScreen
import com.cairn.feature.chat.ChatSettingsEvent
import com.cairn.feature.chat.ChatSettingsScreen
import com.cairn.feature.chat.ChatSettingsUiState
import com.cairn.feature.chat.ChatUiState
import com.cairn.feature.chat.ChatsEvent
import com.cairn.feature.chat.ChatsScreen
import com.cairn.feature.chat.ChatsUiState
import com.cairn.feature.home.HomeScreen
import com.cairn.feature.home.HomeUiState
import com.cairn.feature.home.InferenceSpikeOverview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase5ChatRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `chat screen empty state renders starter prompts and sends prompt on tap`() {
        val events = mutableListOf<ChatEvent>()
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ChatScreen(
                    uiState = ChatUiState(
                        isLoading = false,
                        conversation = sampleConversation(),
                        installedModels = listOf(sampleModel()),
                        selectedModelId = "inst-1",
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                    onOpenChatSettings = {},
                    onOpenModelLoading = {},
                    onCopyText = {},
                )
            }
        }

        composeRule.onNodeWithTag("chat_empty_starters").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_starter_0").assertIsDisplayed().performClick()
        assertTrue(events.any { it is ChatEvent.SendMessage })
    }

    @Test
    fun `chat screen renders markdown code block, streaming stop, and error retry`() {
        val events = mutableListOf<ChatEvent>()
        val u1 = ChatMessage(
            id = "u1",
            conversationId = "conv-1",
            parentId = null,
            role = ChatRole.USER,
            content = "Write a Kotlin sum helper.",
            modelId = null,
            createdAtMillis = 100L,
        )
        val a1 = ChatMessage(
            id = "a1",
            conversationId = "conv-1",
            parentId = "u1",
            role = ChatRole.ASSISTANT,
            content = "Try this helper:\n\n```kotlin\nfun sum(xs: List<Int>) = xs.sum()\n```",
            modelId = "Tiny-Q4_K_M.gguf",
            createdAtMillis = 200L,
            tokenCount = 20,
            stats = GenerationStats(20, 22.0, 150L),
        )

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ChatScreen(
                    uiState = ChatUiState(
                        isLoading = false,
                        conversation = sampleConversation(),
                        visibleBranch = listOf(
                            VisibleChatMessage(u1, 0, 1, listOf("u1")),
                            VisibleChatMessage(a1, 1, 2, listOf("a0", "a1")),
                        ),
                        installedModels = listOf(sampleModel()),
                        selectedModelId = "inst-1",
                        streamingMessageId = "a1",
                        streamingText = "Try this helper:\n\n```kotlin\nfun sum(xs: List<Int>) = xs.sum()\n```",
                        runtimeStatus = InferenceRuntimeStatus(
                            state = InferenceLifecycleState.GENERATING,
                            loadedModelId = "inst-1",
                            loadedModelName = "Tiny-Q4_K_M.gguf",
                        ),
                        error = AppError.EngineCrash(technicalDetail = "Recovered"),
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                    onOpenChatSettings = {},
                    onOpenModelLoading = {},
                    onCopyText = {},
                )
            }
        }

        composeRule.onNodeWithTag("chat_context_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_code_block").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_stop_button").assertIsDisplayed().performClick()
        assertTrue(ChatEvent.StopGeneration in events)

        composeRule.onNodeWithTag("chat_message_list")
            .performScrollToNode(hasTestTag("chat_error_retry_button"))
        composeRule.onNodeWithTag("chat_error_retry_button").performClick()
        assertTrue(ChatEvent.RetryLastTurn in events)
    }

    @Test
    fun `chat screen switches branch cleanly`() {
        val events = mutableListOf<ChatEvent>()
        val u1 = ChatMessage(
            id = "u1",
            conversationId = "conv-1",
            parentId = null,
            role = ChatRole.USER,
            content = "Original prompt",
            modelId = null,
            createdAtMillis = 100L,
        )
        val a1 = ChatMessage(
            id = "a1",
            conversationId = "conv-1",
            parentId = "u1",
            role = ChatRole.ASSISTANT,
            content = "Second branch reply",
            modelId = "Tiny-Q4_K_M.gguf",
            createdAtMillis = 200L,
        )

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.LIGHT) {
                ChatScreen(
                    uiState = ChatUiState(
                        isLoading = false,
                        conversation = sampleConversation(),
                        visibleBranch = listOf(
                            VisibleChatMessage(u1, 0, 1, listOf("u1")),
                            VisibleChatMessage(a1, 1, 2, listOf("a0", "a1")),
                        ),
                        installedModels = listOf(sampleModel()),
                        selectedModelId = "inst-1",
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                    onOpenChatSettings = {},
                    onOpenModelLoading = {},
                    onCopyText = {},
                )
            }
        }

        composeRule.onNodeWithTag("chat_branch_prev_a1").performClick()
        assertTrue(ChatEvent.SwitchBranch("a0") in events)
    }

    @Test
    fun `chat screen opens model switcher sheet and selects model`() {
        val events = mutableListOf<ChatEvent>()
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ChatScreen(
                    uiState = ChatUiState(
                        isLoading = false,
                        conversation = sampleConversation(),
                        installedModels = listOf(sampleModel()),
                        selectedModelId = "inst-1",
                        isModelSwitcherOpen = true,
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                    onOpenChatSettings = {},
                    onOpenModelLoading = {},
                    onCopyText = {},
                )
            }
        }

        composeRule.onNodeWithTag("chat_model_switcher_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_switch_model_item_inst-1").performClick()
        assertTrue(ChatEvent.SelectModel("inst-1") in events)
    }

    @Test
    fun `chats screen renders search input, conversation cards, and new chat action`() {
        val events = mutableListOf<ChatsEvent>()
        var openedConversation: String? = "unset"
        val item = ConversationListItem(
            conversation = sampleConversation(),
            previewText = "Here is a Kotlin helper",
            messageCount = 4,
            lastModelId = "Tiny-Q4_K_M.gguf",
        )

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ChatsScreen(
                    uiState = ChatsUiState(
                        conversations = listOf(item),
                        installedModels = listOf(sampleModel()),
                    ),
                    onEvent = { events += it },
                    onOpenExplore = {},
                    onOpenConversation = { openedConversation = it },
                )
            }
        }

        composeRule.onNodeWithTag("chats_search_input").performTextInput("Kotlin")
        assertTrue(events.any { it is ChatsEvent.UpdateSearch && it.query.contains("Kotlin") })
        composeRule.onNodeWithTag("chats_conversation_card_conv-1").assertIsDisplayed()
        composeRule.onNodeWithTag("chats_new_chat_button").performClick()
        assertEquals(null, openedConversation)
    }

    @Test
    fun `chat settings screen updates prompt, selects preset, and triggers save`() {
        val events = mutableListOf<ChatSettingsEvent>()
        val preset = PromptPreset("p-1", "Concise", "Answer directly.")
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ChatSettingsScreen(
                    uiState = ChatSettingsUiState(
                        isLoading = false,
                        conversationTitle = "Offline Notes",
                        systemPrompt = "",
                        settings = ChatSettings(),
                        presets = listOf(preset),
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("chat_preset_chip_p-1").performClick()
        assertTrue(ChatSettingsEvent.ApplyPreset(preset) in events)

        composeRule.onNodeWithTag("chat_settings_list")
            .performScrollToNode(hasTestTag("chat_settings_save_button"))
        composeRule.onNodeWithTag("chat_settings_save_button").performClick()
        assertTrue(ChatSettingsEvent.SaveSettings in events)
    }

    @Test
    fun `home screen renders start chat cta and recent conversations card`() {
        var startedChatArgs: Pair<String?, String?>? = null
        val convo = ConversationListItem(
            conversation = sampleConversation(),
            previewText = "Preview",
            messageCount = 2,
            lastModelId = "Tiny-Q4_K_M.gguf",
        )

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                HomeScreen(
                    uiState = HomeUiState(
                        isLoading = false,
                        defaultInstalledModel = sampleModel(),
                        installedCount = 1,
                        recentConversations = listOf(convo),
                    ),
                    spikeOverview = InferenceSpikeOverview("llamacpp-jni-v2", true, false, "CPU"),
                    onRetryProfile = {},
                    onOpenSettings = {},
                    onOpenDeviceAnalysis = {},
                    onOpenExplore = {},
                    onStartChat = { cid, mid -> startedChatArgs = cid to mid },
                )
            }
        }

        composeRule.onNodeWithTag("home_list")
            .performScrollToNode(hasTestTag("home_start_chat_button"))
        composeRule.onNodeWithTag("home_start_chat_button").assertIsDisplayed().performClick()
        assertEquals(null to "inst-1", startedChatArgs)

        composeRule.onNodeWithTag("home_list")
            .performScrollToNode(hasTestTag("home_recent_chats_card"))
        composeRule.onNodeWithTag("home_recent_chats_card").assertIsDisplayed()
        composeRule.onNodeWithText("Offline Notes").assertIsDisplayed()
    }

    private fun sampleConversation(): Conversation = Conversation(
        id = "conv-1",
        title = "Offline Notes",
        createdAtMillis = 100L,
        updatedAtMillis = 200L,
        activeLeafId = "a1",
    )

    private fun sampleModel(): InstalledModel = InstalledModel(
        id = "inst-1",
        modelId = "bartowski/Tiny",
        repoId = "bartowski/Tiny",
        fileGroupId = "grp-1",
        displayName = "Tiny-Q4_K_M.gguf",
        quantization = "Q4_K_M",
        localPath = "/data/models/tiny.gguf",
        totalSizeBytes = 1_800_000_000L,
        installedAtMillis = 100L,
        status = InstalledModelStatus.READY,
        isDefault = true,
    )
}
