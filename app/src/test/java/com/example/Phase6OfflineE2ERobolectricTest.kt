package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.domain.model.ChatMessage
import com.cairn.domain.model.ChatRole
import com.cairn.domain.model.CompatibilityAssessment
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.Conversation
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.DownloadState
import com.cairn.domain.model.GgufFileGroup
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.LicenseCategory
import com.cairn.domain.model.LicenseNotice
import com.cairn.domain.model.ModelDetail
import com.cairn.domain.model.ModelSummary
import com.cairn.domain.model.NetworkStatus
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.VisibleChatMessage
import com.cairn.feature.chat.ChatScreen
import com.cairn.feature.chat.ChatUiState
import com.cairn.feature.downloads.DownloadsScreen
import com.cairn.feature.downloads.DownloadsUiState
import com.cairn.feature.explore.ExploreScreen
import com.cairn.feature.explore.ExploreUiState
import com.cairn.feature.home.HomeScreen
import com.cairn.feature.home.HomeUiState
import com.cairn.feature.home.InferenceSpikeOverview
import com.cairn.feature.library.LibraryScreen
import com.cairn.feature.library.LibraryUiState
import com.cairn.feature.modeldetails.ModelDetailsScreen
import com.cairn.feature.modeldetails.ModelDetailsUiState
import com.cairn.feature.settings.AboutScreen
import com.cairn.feature.settings.SettingsEvent
import com.cairn.feature.settings.SettingsScreen
import com.cairn.feature.settings.SettingsUiState
import com.cairn.feature.settings.SettingsWipeAction
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase6OfflineE2ERobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `home screen offline chip opens OfflineModeSheet and dismisses cleanly`() {
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                HomeScreen(
                    uiState = HomeUiState(
                        isLoading = false,
                        networkStatus = NetworkStatus(
                            isOnline = false,
                            isWifi = false,
                            isAirplaneMode = true,
                        ),
                    ),
                    spikeOverview = InferenceSpikeOverview(
                        engineId = "llamacpp",
                        nativeLibraryLoaded = true,
                        llamaCppCompiledIn = false,
                        backendInfo = "CPU offline",
                    ),
                    onRetryProfile = {},
                    onOpenSettings = {},
                    onOpenDeviceAnalysis = {},
                    onOpenExplore = {},
                    onOpenLibrary = {},
                    onOpenDownloads = {},
                    onOpenChats = {},
                    onStartChat = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithTag("offline_status_chip").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("offline_mode_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("Works offline right now").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_sheet_dismiss_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_mode_sheet").assertDoesNotExist()
    }

    @Test
    fun `explore surfaces cached metadata banner and disables pagination when offline`() {
        val sampleSummary = sampleSummary()
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ExploreScreen(
                    uiState = ExploreUiState(
                        isLoading = false,
                        isOffline = true,
                        fromCache = true,
                        models = listOf(sampleSummary),
                        nextCursorUrl = "https://huggingface.co/next",
                    ),
                    onEvent = {},
                    onOpenDeviceAnalysis = {},
                    onOpenModelDetails = {},
                )
            }
        }

        composeRule.onNodeWithTag("explore_offline_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_status_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("explore_model_list")
            .performScrollToNode(hasTestTag("explore_load_more"))
        composeRule.onNodeWithTag("explore_load_more").assertIsNotEnabled()
    }

    @Test
    fun `model details renders cached details offline and disables download button`() {
        val summary = sampleSummary()
        val compat = CompatibilityAssessment(
            label = CompatibilityLabel.EXCELLENT,
            estimatedRamBytes = 2_600_000_000L,
            estimatedKvCacheBytes = 256_000_000L,
            requiredStorageBytes = 2_000_000_000L,
            targetContextLength = 8192,
            reasons = listOf("Fits cleanly in memory."),
        )
        val group = GgufFileGroup(
            groupId = "grp-q4",
            displayName = "qwen2.5-3b-instruct-q4_k_m.gguf",
            quantization = "Q4_K_M",
            totalSizeBytes = 2_000_000_000L,
            shardCount = 1,
            isComplete = true,
            files = emptyList(),
            compatibility = compat,
        )
        val detail = ModelDetail(
            summary = summary,
            defaultRevision = "sha123",
            architecture = "qwen2",
            contextLength = 32768,
            licenseNotice = LicenseNotice(
                identifier = "apache-2.0",
                displayName = "Apache 2.0",
                category = LicenseCategory.PERMISSIVE,
                summary = "Permissive open-source license",
            ),
            fileGroups = listOf(group),
            excludedFileCount = 0,
            recommendedGroupId = "grp-q4",
            readmeBlocks = emptyList(),
            readmeTruncated = false,
            gatedAccessRequired = false,
            fromCache = true,
            syncedAtMillis = 100L,
        )

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ModelDetailsScreen(
                    uiState = ModelDetailsUiState(
                        repoId = detail.summary.repoId,
                        isLoading = false,
                        isOffline = true,
                        detail = detail,
                    ),
                    onEvent = {},
                    onNavigateBack = {},
                    onOpenOnHuggingFace = {},
                    onOpenDownloads = {},
                    onOpenLibrary = {},
                )
            }
        }

        composeRule.onNodeWithTag("model_details_offline_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("model_details_list")
            .performScrollToNode(hasTestTag("download_group_qwen2.5-3b-instruct-q4_k_m.gguf"))
        composeRule.onNodeWithTag("download_group_qwen2.5-3b-instruct-q4_k_m.gguf").assertIsNotEnabled()
    }

    @Test
    fun `downloads screen shows offline banner and disables resume while pause or cancel stay enabled`() {
        val pausedGroup = DownloadGroupSummary(
            groupId = "g-paused",
            repoId = "bartowski/Llama-3.2-3B-Instruct-GGUF",
            displayName = "Llama-3.2-3B-Q4_K_M.gguf",
            quantization = "Q4_K_M",
            revision = "rev-1",
            shardCount = 1,
            completedShards = 0,
            aggregateState = DownloadState.PAUSED,
            bytesDownloaded = 400_000_000L,
            bytesTotal = 2_000_000_000L,
            speedBytesPerSec = 0L,
            etaSeconds = null,
            allRangeSupported = true,
            requiresWifi = true,
            errorCode = null,
            errorDetail = null,
            tasks = emptyList(),
            updatedAtMillis = 100L,
        )

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                DownloadsScreen(
                    uiState = DownloadsUiState(
                        isLoading = false,
                        isOffline = true,
                        groups = listOf(pausedGroup),
                    ),
                    onEvent = {},
                    onNavigateBack = {},
                    onOpenExplore = {},
                    onOpenLibrary = {},
                )
            }
        }

        composeRule.onNodeWithTag("downloads_offline_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("download_resume_g-paused").assertIsNotEnabled()
        composeRule.onNodeWithTag("download_cancel_g-paused").assertIsEnabled()
    }

    @Test
    fun `library screen disables network redownload offline while keeping local load and verify enabled`() {
        val installedCorrupt = sampleInstalledModel("inst-bad", InstalledModelStatus.CORRUPT, isDefault = false)
        val installedReady = sampleInstalledModel("inst-ready", InstalledModelStatus.READY, isDefault = true)

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                LibraryScreen(
                    uiState = LibraryUiState(
                        isLoading = false,
                        isOffline = true,
                        models = listOf(installedReady, installedCorrupt),
                    ),
                    onEvent = {},
                    onOpenExplore = {},
                    onOpenDownloads = {},
                    onOpenStorage = {},
                    onRequestImportGguf = {},
                )
            }
        }

        composeRule.onNodeWithTag("offline_status_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("library_load_inst-ready").assertIsEnabled()
        composeRule.onNodeWithTag("library_verify_inst-ready").assertIsEnabled()
        composeRule.onNodeWithTag("library_list")
            .performScrollToNode(hasTestTag("library_redownload_inst-bad"))
        composeRule.onNodeWithTag("library_redownload_inst-bad").assertIsNotEnabled()
    }

    @Test
    fun `chat screen operates fully offline with local model and enabled composer`() {
        val installedReady = sampleInstalledModel("inst-ready", InstalledModelStatus.READY, isDefault = true)
        val message = ChatMessage(
            id = "u1",
            conversationId = "c1",
            parentId = null,
            role = ChatRole.USER,
            content = "Summarize GGUF mmap benefits offline.",
            modelId = null,
            createdAtMillis = 100L,
        )

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ChatScreen(
                    uiState = ChatUiState(
                        isLoading = false,
                        conversation = Conversation(
                            id = "c1",
                            title = "Offline chat",
                            createdAtMillis = 100L,
                            updatedAtMillis = 200L,
                        ),
                        visibleBranch = listOf(VisibleChatMessage(message, 0, 1, listOf("u1"))),
                        installedModels = listOf(installedReady),
                        selectedModelId = installedReady.id,
                    ),
                    onEvent = {},
                    onNavigateBack = {},
                    onOpenChatSettings = {},
                    onOpenModelLoading = {},
                    onCopyText = {},
                )
            }
        }

        composeRule.onNodeWithTag("chat_message_list").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_composer_input").assertIsEnabled()
    }

    @Test
    fun `settings offline disables HF token configure and triggers local wipe confirmation`() {
        val events = mutableListOf<SettingsEvent>()
        var openedAbout = false

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                SettingsScreen(
                    uiState = SettingsUiState(
                        isOffline = true,
                        pendingWipeAction = SettingsWipeAction.CACHE,
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                    onOpenDeviceAnalysis = {},
                    onOpenAbout = { openedAbout = true },
                )
            }
        }

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_hf_offline_banner"))
        composeRule.onNodeWithTag("settings_hf_offline_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_hf_configure_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("settings_wipe_confirm_button").performClick()
        assertTrue(events.contains(SettingsEvent.ConfirmWipe))

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_open_about_button"))
        composeRule.onNodeWithTag("settings_open_about_button").performClick()
        assertTrue(openedAbout)
    }

    @Test
    fun `about screen displays version privacy guarantee and attributions`() {
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                AboutScreen(
                    appVersion = "0.6.0-phase6 (6)",
                    onNavigateBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("about_version_text").assertIsDisplayed()
        composeRule.onNodeWithTag("about_privacy_card").assertIsDisplayed()
        composeRule.onNodeWithTag("about_list")
            .performScrollToNode(hasTestTag("about_licenses_card"))
        composeRule.onNodeWithTag("about_licenses_card").assertIsDisplayed()
    }

    private fun sampleSummary() = ModelSummary(
        repoId = "Qwen/Qwen2.5-3B-Instruct-GGUF",
        author = "Qwen",
        name = "Qwen2.5-3B-Instruct-GGUF",
        downloads = 95_000L,
        likes = 1200L,
        lastModified = null,
        gated = false,
        license = "apache-2.0",
        pipelineTag = "text-generation",
        tags = listOf("gguf"),
        estimatedParamCount = 3_000_000_000L,
        bestCompatibility = CompatibilityLabel.EXCELLENT,
    )

    private fun sampleInstalledModel(id: String, status: InstalledModelStatus, isDefault: Boolean) = InstalledModel(
        id = id,
        modelId = "bartowski/Llama-3.2-3B",
        repoId = "bartowski/Llama-3.2-3B",
        fileGroupId = "g-$id",
        displayName = "Llama-3.2-3B-Q4_K_M.gguf",
        quantization = "Q4_K_M",
        localPath = "/data/models/llama.gguf",
        totalSizeBytes = 2_000_000_000L,
        installedAtMillis = 100L,
        verifiedAtMillis = 100L,
        status = status,
        isDefault = isDefault,
        sha256Verified = status == InstalledModelStatus.READY,
        isLocalImport = false,
    )
}
