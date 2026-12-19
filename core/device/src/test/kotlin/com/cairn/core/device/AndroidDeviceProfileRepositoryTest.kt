package com.cairn.core.device

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.cairn.core.database.dao.DeviceProfileDao
import com.cairn.core.database.entity.DeviceProfileEntity
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.DeviceProbeStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidDeviceProfileRepositoryTest {

    @Test
    fun `analyzeDevice handles Vulkan feature queries and version parsing without crashing`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shadowPm = shadowOf(context.packageManager)

        shadowPm.setSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL, true)
        shadowPm.setSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, true)

        val dao = InMemoryDeviceProfileDao()
        val repo = AndroidDeviceProfileRepository(context, dao, Dispatchers.Unconfined)

        val result = repo.analyzeDevice(forceRefresh = true)
        assertTrue("Expected Success when Vulkan features are present", result is AppResult.Success)
        val profile = (result as AppResult.Success).data
        assertTrue(profile.backends.vulkanAvailable)
        assertNotNull(dao.stored)
    }

    @Test
    fun `analyzeDevice and observeDeviceProfile survive Room DAO exceptions gracefully`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val failingDao = object : DeviceProfileDao {
            override fun observeLatest(): Flow<DeviceProfileEntity?> = flow {
                error("Simulated SQLite read failure")
            }

            override suspend fun getLatest(): DeviceProfileEntity? {
                error("Simulated SQLite getLatest failure")
            }

            override suspend fun upsert(profile: DeviceProfileEntity) {
                error("Simulated SQLite write failure")
            }
        }

        val repo = AndroidDeviceProfileRepository(context, failingDao, Dispatchers.Unconfined)
        assertNull(repo.observeDeviceProfile().first())

        val result = repo.analyzeDevice(forceRefresh = false)
        assertTrue("Hardware probe should still succeed when Room fails", result is AppResult.Success)
        val profile = (result as AppResult.Success).data
        assertTrue(
            profile.probeStatus == DeviceProbeStatus.COMPLETE || profile.probeStatus == DeviceProbeStatus.PARTIAL,
        )
    }

    private class InMemoryDeviceProfileDao : DeviceProfileDao {
        var stored: DeviceProfileEntity? = null

        override fun observeLatest(): Flow<DeviceProfileEntity?> = flow { emit(stored) }

        override suspend fun getLatest(): DeviceProfileEntity? = stored

        override suspend fun upsert(profile: DeviceProfileEntity) {
            stored = profile
        }
    }
}
