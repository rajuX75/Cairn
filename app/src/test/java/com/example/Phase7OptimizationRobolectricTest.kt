package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.cairn.core.ui.theme.CairnTheme
import com.cairn.domain.model.BatteryTelemetry
import com.cairn.domain.model.BenchmarkRunOutcome
import com.cairn.domain.model.BenchmarkSummary
import com.cairn.domain.model.CalibrationSummary
import com.cairn.domain.model.CompatibilityLabel
import com.cairn.domain.model.CrashReport
import com.cairn.domain.model.CrashSource
import com.cairn.domain.model.InferenceLifecycleState
import com.cairn.domain.model.InferencePreflightResult
import com.cairn.domain.model.InferenceRuntimeStatus
import com.cairn.domain.model.InstalledModel
import com.cairn.domain.model.InstalledModelStatus
import com.cairn.domain.model.MemorySnapshot
import com.cairn.domain.model.ModelInferenceConfig
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.ThermalLevel
import com.cairn.domain.model.UserSettings
import com.cairn.feature.chat.ModelLoadingEvent
import com.cairn.feature.chat.ModelLoadingScreen
import com.cairn.feature.chat.ModelLoadingUiState
import com.cairn.feature.home.HomeScreen
import com.cairn.feature.home.HomeUiState
import com.cairn.feature.home.InferenceSpikeOverview
import com.cairn.feature.settings.DiagnosticsEvent
import com.cairn.feature.settings.DiagnosticsNotice
import com.cairn.feature.settings.DiagnosticsScreen
import com.cairn.feature.settings.DiagnosticsUiState
import com.cairn.feature.settings.SettingsEvent
import com.cairn.feature.settings.SettingsScreen
import com.cairn.feature.settings.SettingsUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase7OptimizationRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `settings screen toggles battery saver throttle and navigates to diagnostics`() {
        val events = mutableListOf<SettingsEvent>()
        var diagnosticsOpened = false

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                SettingsScreen(
                    uiState = SettingsUiState(
                        settings = UserSettings(batterySaverThrottle = true),
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                    onOpenDeviceAnalysis = {},
                    onOpenDiagnostics = { diagnosticsOpened = true },
                )
            }
        }

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_battery_throttle_switch"))
        composeRule.onNodeWithTag("settings_battery_throttle_switch").performClick()
        assertTrue(events.contains(SettingsEvent.SetBatterySaverThrottle(false)))

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_open_diagnostics_button"))
        composeRule.onNodeWithTag("settings_open_diagnostics_button").performClick()
        assertTrue(diagnosticsOpened)
    }

    @Test
    fun `diagnostics screen renders memory target calibration badge crash logs and dispatches actions`() {
        val events = mutableListOf<DiagnosticsEvent>()
        val crash = CrashReport(
            id = "cr-1",
            source = CrashSource.INFERENCE_PROCESS,
            summary = "Isolated :inference runtime stopped",
            sanitizedTrace = "Engine terminated with <redacted_hf_token>",
            appVersion = "0.7.0-phase7",
            sdkInt = 35,
            deviceSummary = "Pixel 9",
            timestampMillis = 1_000L,
        )
        val bench = BenchmarkSummary(
            id = "b-1",
            installedModelId = "m-1",
            deviceFingerprint = "Pixel 9",
            tokensPerSec = 18.4,
            ttftMs = 950L,
            contextLen = 4096,
            createdAtMillis = 1_000L,
        )

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                DiagnosticsScreen(
                    uiState = DiagnosticsUiState(
                        memory = MemorySnapshot(
                            appJvmUsedBytes = 42L * 1024L * 1024L,
                            appJvmMaxBytes = 512L * 1024L * 1024L,
                            nativeHeapAllocatedBytes = 10L * 1024L * 1024L,
                            systemAvailableRamBytes = 5_000_000_000L,
                        ),
                        battery = BatteryTelemetry(
                            levelPercent = 64,
                            isCharging = false,
                            isPowerSaveMode = false,
                            thermalLevel = ThermalLevel.NONE,
                        ),
                        benchmarks = listOf(bench),
                        calibration = CalibrationSummary(
                            totalRuns = 1,
                            averageTokensPerSec = 18.4,
                            medianTtftMs = 950L,
                            meetsTtftTarget = true,
                            matrixCasesTotal = 11,
                            matrixCasesMatched = 11,
                        ),
                        crashReports = listOf(crash),
                        notice = DiagnosticsNotice.BUNDLE_COPIED,
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                )
            }
        }

        composeRule.onNodeWithTag("diagnostics_notice_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostics_memory_target_status").assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostics_trim_button").assertIsEnabled().performClick()
        assertTrue(events.contains(DiagnosticsEvent.TrimCaches))

        composeRule.onNodeWithTag("diagnostics_list")
            .performScrollToNode(hasTestTag("diagnostics_calibration_badge"))
        composeRule.onNodeWithTag("diagnostics_calibration_badge").assertIsDisplayed()
        composeRule.onNodeWithText("11 / 11 matrix cases calibrated (100%)").assertIsDisplayed()

        composeRule.onNodeWithTag("diagnostics_list")
            .performScrollToNode(hasTestTag("diagnostics_copy_bundle_button"))
        composeRule.onNodeWithTag("diagnostics_copy_bundle_button").performClick()
        assertTrue(events.contains(DiagnosticsEvent.PrepareDiagnosticBundle))

        composeRule.onNodeWithTag("diagnostics_list")
            .performScrollToNode(hasTestTag("diagnostics_clear_crashes_button"))
        composeRule.onNodeWithTag("diagnostics_clear_crashes_button").performClick()
        assertTrue(events.contains(DiagnosticsEvent.ClearCrashLogs))
    }

    @Test
    fun `model loading screen displays battery throttle notice and runs quick benchmark`() {
        val events = mutableListOf<ModelLoadingEvent>()
        val model = InstalledModel(
            id = "m-1",
            modelId = "bartowski/Llama-3.2-3B",
            repoId = "bartowski/Llama-3.2-3B",
            fileGroupId = "g-1",
            displayName = "Llama-3.2-3B-Q4_K_M.gguf",
            quantization = "Q4_K_M",
            localPath = "/data/models/llama.gguf",
            totalSizeBytes = 2_000_000_000L,
            installedAtMillis = 100L,
            status = InstalledModelStatus.READY,
            isDefault = true,
        )
        val bench = BenchmarkSummary(
            id = "b-1",
            installedModelId = "m-1",
            deviceFingerprint = "Pixel 9",
            tokensPerSec = 15.0,
            ttftMs = 1200L,
            contextLen = 4096,
            createdAtMillis = 100L,
        )

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                ModelLoadingScreen(
                    uiState = ModelLoadingUiState(
                        isInitializing = false,
                        model = model,
                        preflight = InferencePreflightResult(
                            label = CompatibilityLabel.GOOD,
                            estimatedRamBytes = 2_800_000_000L,
                            estimatedKvCacheBytes = 256_000_000L,
                            usableRamBudgetBytes = 4_800_000_000L,
                            effectiveContextLength = 4096,
                            recommendedConfig = ModelInferenceConfig(threadCount = 2),
                            isBlocked = false,
                            requiresRiskConfirmation = false,
                            showLimitedWarning = false,
                            warnings = emptyList(),
                            suggestion = null,
                            effectiveThreadCount = 2,
                            batteryThrottled = true,
                        ),
                        runtimeStatus = InferenceRuntimeStatus(
                            state = InferenceLifecycleState.READY,
                            loadedModelId = "m-1",
                            loadedModelName = model.displayName,
                            activeContextLength = 4096,
                            backendInfo = "CPU (arm64)",
                        ),
                        recentBenchmarks = listOf(bench),
                        lastBenchmarkOutcome = BenchmarkRunOutcome(
                            summary = bench,
                            modelDisplayName = model.displayName,
                            meetsTtftTarget = true,
                        ),
                    ),
                    onEvent = { events += it },
                    onNavigateBack = {},
                    onOpenModelSettings = {},
                    onOpenExplore = {},
                )
            }
        }

        composeRule.onNodeWithTag("model_loading_battery_throttle_card").assertIsDisplayed()
        composeRule.onNodeWithTag("model_loading_list")
            .performScrollToNode(hasTestTag("model_loading_run_benchmark_button"))
        composeRule.onNodeWithTag("model_loading_run_benchmark_button").assertIsEnabled().performClick()
        assertTrue(events.contains(ModelLoadingEvent.RunQuickBenchmark))

        composeRule.onNodeWithTag("model_loading_list")
            .performScrollToNode(hasTestTag("model_loading_benchmark_target_status"))
        composeRule.onNodeWithTag("model_loading_benchmark_target_status").assertIsDisplayed()
    }

    @Test
    fun `home screen displays unacknowledged crash recovery card and handles actions`() {
        var openedDiagnostics = false
        var dismissed = false

        composeRule.setContent {
            CairnTheme(themeMode = ThemeMode.DARK) {
                HomeScreen(
                    uiState = HomeUiState(
                        isLoading = false,
                        unacknowledgedCrashCount = 2,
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
                    onOpenDiagnostics = { openedDiagnostics = true },
                    onDismissCrashNotice = { dismissed = true },
                )
            }
        }

        composeRule.onNodeWithTag("home_crash_recovery_card").assertIsDisplayed()
        composeRule.onNodeWithTag("home_crash_open_diagnostics_button").performClick()
        assertTrue(openedDiagnostics)
        composeRule.onNodeWithTag("home_crash_dismiss_button").performClick()
        assertTrue(dismissed)
    }
}
