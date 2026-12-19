package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.domain.model.CompatibilityAssessment
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.DownloadGroupSummary
import com.cairn.domain.model.DownloadState
import com.cairn.domain.model.GgufFileGroup
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.LicenseCategory
import com.cairn.domain.model.LicenseNotice
import com.cairn.domain.model.ModelDetail
import com.cairn.domain.model.ModelFileItem
import com.cairn.domain.model.ModelSummary
import com.cairn.domain.model.StorageBreakdown
import com.cairn.domain.model.ThemeMode
import com.cairn.feature.downloads.DownloadsEvent
import com.cairn.feature.downloads.DownloadsScreen
import com.cairn.feature.downloads.DownloadsUiState
import com.cairn.feature.home.HomeScreen
import com.cairn.feature.home.HomeUiState
import com.cairn.feature.home.InferenceSpikeOverview
import com.cairn.feature.library.LibraryEvent
import com.cairn.feature.library.LibraryScreen
import com.cairn.feature.library.LibraryUiState
import com.cairn.feature.library.StorageEvent
import com.cairn.feature.library.StorageScreen
import com.cairn.feature.library.StorageUiState
import com.cairn.feature.modeldetails.ModelDetailsEvent
import com.cairn.feature.modeldetails.ModelDetailsScreen
import com.cairn.feature.modeldetails.ModelDetailsUiState
import com.cairn.feature.modeldetails.PendingDownloadConfirmation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase3ScreensRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `downloads screen displays active transfer non-range note and dispatches pause`() {
        val events = mutableListOf<DownloadsEvent>()
        val group = sampleDownloadGroup(
            groupId = "g-active",
            state = DownloadState.DOWNLOADING,
            allRangeSupported = false,
        )
        val completed = sampleDownloadGroup(
            groupId = "g-done",
            state = DownloadState.COMPLETED,
            allRangeSupported = true,
        )

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                DownloadsScreen(
                    uiState = DownloadsUiState(
                        isLoading = false,
                        groups = listOf(group, completed),
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                    onOpenExplore = {},
                    onOpenLibrary = {},
                )
            }
        }

        composeRule.onNodeWithTag("download_card_g-active").assertIsDisplayed()
        composeRule.onNodeWithText("Server lacks resume", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("download_pause_g-active").performClick()
        assertEquals(listOf(DownloadsEvent.Pause("g-active")), events)

        composeRule.onNodeWithTag("downloads_clear_completed_button").performClick()
        assertTrue(DownloadsEvent.ClearTerminal in events)
    }

    @Test
    fun `library screen flags unverified local import and confirms deletion`() {
        val events = mutableListOf<LibraryEvent>()
        val localModel = InstalledModel(
            id = "inst-local",
            modelId = "local_1",
            repoId = "local/import",
            fileGroupId = "local_1",
            displayName = "user-import-Q4_K_M.gguf",
            quantization = "Q4_K_M",
            localPath = "/data/models/local/user-import-Q4_K_M.gguf",
            totalSizeBytes = 512_000_000L,
            installedAtMillis = 100L,
            status = InstalledModelStatus.READY,
            isDefault = true,
            sha256Verified = false,
            isLocalImport = true,
        )

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.LIGHT) {
                LibraryScreen(
                    uiState = LibraryUiState(
                        isLoading = false,
                        models = listOf(localModel),
                        pendingDeleteModel = localModel,
                    ),
                    onEvent = { events += it },
                    onOpenExplore = {},
                    onOpenDownloads = {},
                    onOpenStorage = {},
                    onRequestImportGguf = {},
                )
            }
        }

        composeRule.onNodeWithTag("unverified_source_badge_inst-local").assertIsDisplayed()
        composeRule.onNodeWithTag("library_delete_confirm_button").performClick()
        assertTrue(LibraryEvent.ConfirmDelete in events)
    }

    @Test
    fun `storage screen toggles between orphan cleanup action and nothing to clean empty state`() {
        val events = mutableListOf<StorageEvent>()
        var hasOrphan by mutableStateOf(true)
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                StorageScreen(
                    uiState = StorageUiState(
                        isLoading = false,
                        breakdown = StorageBreakdown(
                            totalDeviceBytes = 64_000_000_000L,
                            freeDeviceBytes = 20_000_000_000L,
                            installedModelsBytes = 1_000_000_000L,
                            activeDownloadCacheBytes = 0L,
                            orphanedPartBytes = if (hasOrphan) 4_096L else 0L,
                            orphanedPartFilesCount = if (hasOrphan) 1 else 0,
                            installedModels = emptyList(),
                        ),
                    ),
                    onEvent = { event ->
                        events += event
                        if (event == StorageEvent.CleanOrphans) hasOrphan = false
                    },
                    onNavigateBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("storage_clean_orphans_button").assertIsDisplayed().performClick()
        assertEquals(listOf(StorageEvent.CleanOrphans), events)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("storage_list")
            .performScrollToNode(androidx.compose.ui.test.hasText("Nothing to clean"))
        composeRule.onNodeWithText("Nothing to clean").assertIsDisplayed()
    }

    @Test
    fun `model details renders download CTA and license confirmation dialog`() {
        val events = mutableListOf<ModelDetailsEvent>()
        val group = GgufFileGroup(
            groupId = "org/model::sha1::q4",
            displayName = "model-Q4_K_M.gguf",
            quantization = "Q4_K_M",
            files = listOf(
                ModelFileItem(
                    id = "f1",
                    revision = "sha1",
                    path = "model-Q4_K_M.gguf",
                    sizeBytes = 1_500_000_000L,
                    sha256 = "abc",
                    quantization = "Q4_K_M",
                    shardIndex = 1,
                    shardCount = 1,
                    format = "gguf",
                    groupId = "org/model::sha1::q4",
                ),
            ),
            totalSizeBytes = 1_500_000_000L,
            shardCount = 1,
            isComplete = true,
            compatibility = CompatibilityAssessment(
                label = CompatibilityLabel.LIMITED,
                estimatedRamBytes = 2_000_000_000L,
                estimatedKvCacheBytes = 200_000_000L,
                requiredStorageBytes = 1_650_000_000L,
                targetContextLength = 4096,
                reasons = listOf("Tight RAM budget"),
            ),
        )
        val detail = ModelDetail(
            summary = ModelSummary(
                repoId = "org/model",
                author = "org",
                name = "model",
                downloads = 1_000L,
                likes = 42L,
                lastModified = null,
                gated = false,
                license = "llama3",
                pipelineTag = "text-generation",
                tags = listOf("gguf"),
                estimatedParamCount = 3_000_000_000L,
            ),
            defaultRevision = "sha1",
            architecture = "llama",
            contextLength = 4096,
            licenseNotice = LicenseNotice(
                identifier = "llama3",
                displayName = "Llama 3 Community",
                category = LicenseCategory.RESTRICTED_COMMUNITY,
                summary = "Community license terms apply.",
            ),
            fileGroups = listOf(group),
            excludedFileCount = 0,
            recommendedGroupId = group.groupId,
            readmeBlocks = emptyList(),
            readmeTruncated = false,
            gatedAccessRequired = false,
            fromCache = false,
            syncedAtMillis = null,
        )

        var confirmation by mutableStateOf<PendingDownloadConfirmation?>(null)
        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ModelDetailsScreen(
                    uiState = ModelDetailsUiState(
                        repoId = "org/model",
                        detail = detail,
                        isLoading = false,
                        pendingConfirmation = confirmation,
                    ),
                    onEvent = { event ->
                        events += event
                        if (event is ModelDetailsEvent.RequestDownload) {
                            confirmation = PendingDownloadConfirmation(
                                group = group,
                                needsLicenseAck = true,
                                needsLowCompatAck = true,
                            )
                        }
                    },
                    onNavigateBack = {},
                    onOpenOnHuggingFace = {},
                )
            }
        }

        composeRule.onNodeWithTag("model_details_list")
            .performScrollToNode(hasTestTag("download_group_model-Q4_K_M.gguf"))
        composeRule.onNodeWithTag("download_group_model-Q4_K_M.gguf").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("confirm_download_dialog_start").assertIsDisplayed().performClick()
        assertTrue(ModelDetailsEvent.ConfirmPendingDownload in events)
    }

    @Test
    fun `home screen renders live active download and default installed model cards`() {
        val defaultModel = InstalledModel(
            id = "inst-1",
            modelId = "bartowski/Tiny",
            repoId = "bartowski/Tiny",
            fileGroupId = "g1",
            displayName = "Tiny-Q4_K_M.gguf",
            quantization = "Q4_K_M",
            localPath = "/data/models/tiny.gguf",
            totalSizeBytes = 750_000_000L,
            installedAtMillis = 10L,
            status = InstalledModelStatus.READY,
            isDefault = true,
            sha256Verified = true,
            isLocalImport = false,
        )
        val activeDownload = sampleDownloadGroup("g-dl", DownloadState.DOWNLOADING, allRangeSupported = true)

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                HomeScreen(
                    uiState = HomeUiState(
                        isLoading = false,
                        defaultInstalledModel = defaultModel,
                        installedCount = 1,
                        activeDownload = activeDownload,
                    ),
                    spikeOverview = InferenceSpikeOverview("llama.cpp", true, false, "CPU"),
                    onRetryProfile = {},
                    onOpenSettings = {},
                    onOpenDeviceAnalysis = {},
                    onOpenExplore = {},
                )
            }
        }

        composeRule.onNodeWithTag("home_active_download_card").assertIsDisplayed()
        composeRule.onNodeWithTag("home_active_model_card").assertIsDisplayed()
        composeRule.onAllNodesWithText("Tiny-Q4_K_M.gguf").onFirst().assertIsDisplayed()
    }

    private fun sampleDownloadGroup(
        groupId: String,
        state: DownloadState,
        allRangeSupported: Boolean,
    ): DownloadGroupSummary = DownloadGroupSummary(
        groupId = groupId,
        repoId = "bartowski/Llama-3.2-1B-Instruct-GGUF",
        displayName = "Llama-3.2-1B-Q4_K_M.gguf",
        quantization = "Q4_K_M",
        revision = "deadbeef",
        shardCount = 1,
        completedShards = if (state == DownloadState.COMPLETED) 1 else 0,
        aggregateState = state,
        bytesDownloaded = if (state == DownloadState.COMPLETED) 1000L else 500L,
        bytesTotal = 1000L,
        speedBytesPerSec = if (state == DownloadState.DOWNLOADING) 250_000L else 0L,
        etaSeconds = if (state == DownloadState.DOWNLOADING) 10L else null,
        allRangeSupported = allRangeSupported,
        requiresWifi = true,
        errorCode = null,
        errorDetail = null,
        tasks = emptyList(),
        updatedAtMillis = 1234L,
    )
}
