package com.cairn.domain.usecase

import com.cairn.domain.error.AppResult
import com.cairn.domain.model.DeviceProfile
import com.cairn.domain.model.NetworkStatus
import com.cairn.domain.model.ThemeMode
import com.cairn.domain.model.UserSettings
import com.cairn.domain.repository.ConnectivityRepository
import com.cairn.domain.repository.DeviceProfileRepository
import com.cairn.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class ObserveDeviceProfileUseCase @Inject constructor(private val repository: DeviceProfileRepository) {
    operator fun invoke(): Flow<DeviceProfile?> = repository.observeDeviceProfile()
}

class AnalyzeDeviceUseCase @Inject constructor(private val repository: DeviceProfileRepository) {
    suspend operator fun invoke(forceRefresh: Boolean = false): AppResult<DeviceProfile> =
        repository.analyzeDevice(forceRefresh = forceRefresh)
}

class ObserveSettingsUseCase @Inject constructor(private val repository: SettingsRepository) {
    operator fun invoke(): Flow<UserSettings> = repository.observeSettings()
}

class CompleteOnboardingUseCase @Inject constructor(private val repository: SettingsRepository) {
    suspend operator fun invoke() {
        repository.setOnboardingCompleted(true)
    }
}

class UpdateThemeModeUseCase @Inject constructor(private val repository: SettingsRepository) {
    suspend operator fun invoke(themeMode: ThemeMode) {
        repository.setThemeMode(themeMode)
    }
}

class UpdateWifiOnlyUseCase @Inject constructor(private val repository: SettingsRepository) {
    suspend operator fun invoke(wifiOnly: Boolean) {
        repository.setWifiOnlyDownloads(wifiOnly)
    }
}

class UpdateIdleUnloadMinutesUseCase @Inject constructor(private val repository: SettingsRepository) {
    suspend operator fun invoke(minutes: Int) {
        repository.setIdleUnloadMinutes(minutes)
    }
}

class ObserveConnectivityUseCase @Inject constructor(private val repository: ConnectivityRepository) {
    operator fun invoke(): Flow<NetworkStatus> = repository.observeNetworkStatus()
}

class UpdateBatterySaverThrottleUseCase @Inject constructor(private val repository: SettingsRepository) {
    suspend operator fun invoke(enabled: Boolean) {
        repository.setBatterySaverThrottle(enabled)
    }
}
