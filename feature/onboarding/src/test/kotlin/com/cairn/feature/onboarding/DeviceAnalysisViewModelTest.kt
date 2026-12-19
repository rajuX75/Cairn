package com.cairn.feature.onboarding

import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.BackendAvailability
import com.cairn.domain.model.CpuFeatures
import com.cairn.domain.model.DeviceProbeStatus
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.DeviceTier
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.ThermalLevel
import com.cairn.domain.model.UserSettings
import com.cairn.domain.repository.DeviceProfileRepository
import com.cairn.domain.repository.SettingsRepository
import com.cairn.domain.usecase.AnalyzeDeviceUseCase
import com.cairn.domain.usecase.CompleteOnboardingUseCase
import com.cairn.domain.usecase.ObserveDeviceProfileUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceAnalysisViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `hardware probe failure emits Error UI state and recovers on Retry`() = runTest(testDispatcher) {
        val repo = FakeDeviceProfileRepository(
            analyzeAction = { AppResult.Failure(AppError.Unknown(technicalDetail = "Probe failed")) },
        )
        val settingsRepo = FakeSettingsRepository()
        val viewModel = DeviceAnalysisViewModel(
            analyzeDeviceUseCase = AnalyzeDeviceUseCase(repo),
            observeDeviceProfileUseCase = ObserveDeviceProfileUseCase(repo),
            completeOnboardingUseCase = CompleteOnboardingUseCase(settingsRepo),
        )

        advanceUntilIdle()
        val errorState = viewModel.uiState.value
        assertTrue("Expected Error state on probe failure", errorState is DeviceAnalysisUiState.Error)

        repo.analyzeAction = { AppResult.Success(sampleProfile()) }
        viewModel.onEvent(DeviceAnalysisEvent.Refresh)
        advanceUntilIdle()

        val recovered = viewModel.uiState.value
        assertTrue("Expected Success state after retry", recovered is DeviceAnalysisUiState.Success)
    }

    @Test
    fun `unexpected runtime exception from probe or observer becomes Error state instead of crashing`() =
        runTest(testDispatcher) {
            val repo = FakeDeviceProfileRepository(
                observeFlow = flow { error("Simulated DAO init crash") },
                analyzeAction = { error("Simulated hardware SecurityException") },
            )
            val settingsRepo = FakeSettingsRepository()
            val viewModel = DeviceAnalysisViewModel(
                analyzeDeviceUseCase = AnalyzeDeviceUseCase(repo),
                observeDeviceProfileUseCase = ObserveDeviceProfileUseCase(repo),
                completeOnboardingUseCase = CompleteOnboardingUseCase(settingsRepo),
            )

            advanceUntilIdle()
            val state = viewModel.uiState.value
            assertTrue("Expected Error state instead of uncaught crash", state is DeviceAnalysisUiState.Error)
        }

    @Test
    fun `completing onboarding persists flag and emits ProceedAfterOnboarding effect`() = runTest(testDispatcher) {
        val repo = FakeDeviceProfileRepository(
            analyzeAction = { AppResult.Success(sampleProfile()) },
        )
        val settingsRepo = FakeSettingsRepository()
        val viewModel = DeviceAnalysisViewModel(
            analyzeDeviceUseCase = AnalyzeDeviceUseCase(repo),
            observeDeviceProfileUseCase = ObserveDeviceProfileUseCase(repo),
            completeOnboardingUseCase = CompleteOnboardingUseCase(settingsRepo),
        )

        advanceUntilIdle()
        viewModel.onEvent(DeviceAnalysisEvent.CompleteOnboarding)
        advanceUntilIdle()

        assertTrue(settingsRepo.onboardingCompleted)
        assertEquals(DeviceAnalysisEffect.ProceedAfterOnboarding, viewModel.effects.first())
    }

    private fun sampleProfile(): DeviceProfile = DeviceProfile(
        manufacturer = "TestOEM",
        modelName = "TestPhone",
        socModel = "Snapdragon 8 Gen 3",
        androidVersion = "15",
        sdkInt = 35,
        totalRamBytes = 12L * 1024 * 1024 * 1024,
        availableRamBytes = 8L * 1024 * 1024 * 1024,
        lowMemory = false,
        totalStorageBytes = 128L * 1024 * 1024 * 1024,
        freeStorageBytes = 64L * 1024 * 1024 * 1024,
        supportedAbis = listOf("arm64-v8a"),
        supportsArm64 = true,
        cpuFeatures = CpuFeatures(
            hasNeon = true,
            hasDotProd = true,
            hasI8mm = false,
            hasFp16 = true,
            coreCount = 8,
            architecture = "arm64-v8a",
            cpuInfoReadable = true,
        ),
        backends = BackendAvailability(
            cpuAvailable = true,
            vulkanAvailable = true,
            vulkanVersion = "1.3.0",
            nnapiAvailable = true,
            openClAvailable = false,
        ),
        thermalLevel = ThermalLevel.NONE,
        tier = DeviceTier.HIGH,
        probeStatus = DeviceProbeStatus.COMPLETE,
        capturedAtMillis = 1_700_000_000_000L,
    )

    private class FakeDeviceProfileRepository(
        private val observeFlow: Flow<DeviceProfile?> = MutableStateFlow(null),
        var analyzeAction: suspend () -> AppResult<DeviceProfile>,
    ) : DeviceProfileRepository {
        override fun observeDeviceProfile(): Flow<DeviceProfile?> = observeFlow

        override suspend fun analyzeDevice(forceRefresh: Boolean): AppResult<DeviceProfile> = analyzeAction()
    }

    private class FakeSettingsRepository : SettingsRepository {
        var onboardingCompleted: Boolean = false
        private val settings = MutableStateFlow(UserSettings())

        override fun observeSettings(): Flow<UserSettings> = settings

        override suspend fun setThemeMode(themeMode: ThemeMode) = Unit

        override suspend fun setWifiOnlyDownloads(wifiOnly: Boolean) = Unit

        override suspend fun setOnboardingCompleted(completed: Boolean) {
            onboardingCompleted = completed
            settings.value = settings.value.copy(onboardingCompleted = completed)
        }

        override suspend fun setIdleUnloadMinutes(minutes: Int) = Unit

        override suspend fun setDynamicColorEnabled(enabled: Boolean) = Unit

        override suspend fun setBatterySaverThrottle(enabled: Boolean) = Unit
    }
}
