package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.domain.error.AppError
import com.cairn.domain.model.ChatTemplatePreset
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.KvCacheType
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.model.ThemeMode
import com.cairn.feature.chat.ChatsScreen
import com.cairn.feature.chat.ChatsUiState
import com.cairn.feature.chat.ModelLoadingEvent
import com.cairn.feature.chat.ModelLoadingScreen
import com.cairn.feature.chat.ModelLoadingUiState
import com.cairn.feature.home.HomeScreen
import com.cairn.feature.home.HomeUiState
import com.cairn.feature.home.InferenceSpikeOverview
import com.cairn.feature.library.ModelSettingsEvent
import com.cairn.feature.library.ModelSettingsScreen
import com.cairn.feature.library.ModelSettingsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase4ScreensRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `model settings screen updates KV cache, threads, and triggers SaveOnly`() {
        val events = mutableListOf<ModelSettingsEvent>()
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ModelSettingsScreen(
                    uiState = ModelSettingsUiState(
                        isLoading = false,
                        model = sampleModel(),
                        config = ModelInferenceConfig(threadCount = 4, kvCacheType = KvCacheType.F16),
                        preflight = samplePreflight(CompatibilityLabel.GOOD),
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                    onSaveAndLoad = {},
                )
            }
        }

        composeRule.onNodeWithTag("threads_increase").performClick()
        composeRule.onNodeWithTag("model_settings_list")
            .performScrollToNode(hasTestTag("kv_chip_Q8_0"))
        composeRule.onNodeWithTag("kv_chip_Q8_0").performClick()
        composeRule.onNodeWithTag("model_settings_list")
            .performScrollToNode(hasTestTag("model_settings_save_button"))
        composeRule.onNodeWithTag("model_settings_save_button").performClick()

        assertTrue(ModelSettingsEvent.SetThreads(5) in events)
        assertTrue(ModelSettingsEvent.SetKvCacheType(KvCacheType.Q8_0) in events)
        assertTrue(ModelSettingsEvent.SaveOnly in events)
    }

    @Test
    fun `model loading screen renders error recovery actions and NOT_RECOMMENDED dialog`() {
        val events = mutableListOf<ModelLoadingEvent>()
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.LIGHT) {
                ModelLoadingScreen(
                    uiState = ModelLoadingUiState(
                        isInitializing = false,
                        model = sampleModel(),
                        preflight = samplePreflight(CompatibilityLabel.NOT_RECOMMENDED),
                        pendingRiskConfirmation = true,
                        runtimeStatus = InferenceRuntimeStatus(
                            state = InferenceLifecycleState.ERROR,
                            loadedModelId = "inst-1",
                            lastError = AppError.OutOfMemory(3_800_000_000L, 2_900_000_000L),
                        ),
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                    onOpenModelSettings = {},
                    onOpenExplore = {},
                )
            }
        }

        composeRule.onNodeWithTag("risk_load_confirm_button").assertIsDisplayed().performClick()
        assertTrue(ModelLoadingEvent.LoadRequested(allowNotRecommended = true) in events)
    }

    @Test
    fun `model loading screen streams prompt output and dispatches Stop while generating`() {
        val events = mutableListOf<ModelLoadingEvent>()
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ModelLoadingScreen(
                    uiState = ModelLoadingUiState(
                        isInitializing = false,
                        model = sampleModel(),
                        preflight = samplePreflight(CompatibilityLabel.EXCELLENT),
                        runtimeStatus = InferenceRuntimeStatus(
                            state = InferenceLifecycleState.GENERATING,
                            loadedModelId = "inst-1",
                            loadedModelName = "Tiny-Q4_K_M.gguf",
                            activeContextLength = 4096,
                            kvCacheType = KvCacheType.F16,
                            activeTemplatePreset = ChatTemplatePreset.CHATML,
                            backendInfo = "cpu-neon",
                        ),
                        outputText = "Privacy stays on device.",
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                    onOpenModelSettings = {},
                    onOpenExplore = {},
                )
            }
        }

        composeRule.onNodeWithTag("model_loading_list")
            .performScrollToNode(hasTestTag("model_loading_sandbox_card"))
        composeRule.onNodeWithTag("model_loading_output_text").assertIsDisplayed()
        composeRule.onNodeWithTag("model_loading_stop_button").assertIsDisplayed().performClick()
        assertEquals(listOf(ModelLoadingEvent.StopGeneration), events)
    }

    @Test
    fun `chats screen shows quick runtime launcher when a model is installed`() {
        var clickedModelId: String? = null
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ChatsScreen(
                    uiState = ChatsUiState(installedModels = listOf(sampleModel())),
                    onOpenExplore = {},
                    onOpenModelLoading = { clickedModelId = it },
                )
            }
        }

        composeRule.onNodeWithTag("chats_list")
            .performScrollToNode(hasTestTag("chats_open_runtime_button"))
        composeRule.onNodeWithTag("chats_runtime_launch_card").assertIsDisplayed()
        composeRule.onNodeWithText("Tiny-Q4_K_M.gguf", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("chats_open_runtime_button").performClick()
        assertEquals("inst-1", clickedModelId)
    }

    @Test
    fun `home screen renders live runtime controls for loaded model`() {
        var unloaded = false
        var openedModelId: String? = null
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                HomeScreen(
                    uiState = HomeUiState(
                        isLoading = false,
                        defaultInstalledModel = sampleModel(),
                        installedCount = 1,
                        runtimeStatus = InferenceRuntimeStatus(
                            state = InferenceLifecycleState.READY,
                            loadedModelId = "inst-1",
                            loadedModelName = "Tiny-Q4_K_M.gguf",
                            loadStageMessage = "Ready (4096 ctx)",
                        ),
                    ),
                    spikeOverview = InferenceSpikeOverview("llamacpp-jni-v2", true, false, "CPU"),
                    onRetryProfile = {},
                    onOpenSettings = {},
                    onOpenDeviceAnalysis = {},
                    onOpenExplore = {},
                    onOpenModelLoading = { openedModelId = it },
                    onUnloadActiveModel = { unloaded = true },
                )
            }
        }

        composeRule.onNodeWithTag("home_list")
            .performScrollToNode(hasTestTag("home_load_runtime_button"))
        composeRule.onNodeWithTag("home_load_runtime_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("home_unload_runtime_button").assertIsDisplayed().performClick()
        assertEquals("inst-1", openedModelId)
        assertTrue(unloaded)
    }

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

    private fun samplePreflight(label: CompatibilityLabel): InferencePreflightResult = InferencePreflightResult(
        label = label,
        estimatedRamBytes = 2_400_000_000L,
        estimatedKvCacheBytes = 256_000_000L,
        usableRamBudgetBytes = 4_200_000_000L,
        effectiveContextLength = 4096,
        recommendedConfig = ModelInferenceConfig(),
        isBlocked = false,
        requiresRiskConfirmation = label == CompatibilityLabel.NOT_RECOMMENDED,
        showLimitedWarning = label == CompatibilityLabel.LIMITED,
        warnings = emptyList(),
        suggestion = "Lower context to 1024 if memory is tight.",
    )
}
