package com.example

import android.app.Application
import androidx.work.Configuration
import com.cairn.core.storage.FileCrashLogRepository
import com.cairn.domain.repository.DeviceDiagnosticsRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class CairnApplication :
    Application(),
    Configuration.Provider {

    @Inject
    lateinit var crashLogRepository: FileCrashLogRepository

    @Inject
    lateinit var deviceDiagnosticsRepository: DeviceDiagnosticsRepository

    override fun onCreate() {
        super.onCreate()
        if (::crashLogRepository.isInitialized) {
            crashLogRepository.installUncaughtExceptionHandler()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::deviceDiagnosticsRepository.isInitialized) {
            deviceDiagnosticsRepository.recordMemoryTrimLevel(level)
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
