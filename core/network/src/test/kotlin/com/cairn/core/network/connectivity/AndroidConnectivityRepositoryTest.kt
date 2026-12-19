package com.cairn.core.network.connectivity

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidConnectivityRepositoryTest {

    private lateinit var context: Context
    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var repository: AndroidConnectivityRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        repository = AndroidConnectivityRepository(context)
    }

    @Test
    fun `wifi active network without airplane mode reports online wifi`() {
        setAirplaneMode(false)
        setActiveTransport(NetworkCapabilities.TRANSPORT_WIFI)

        val status = repository.currentNetworkStatus()
        assertTrue(status.isOnline)
        assertTrue(status.isWifi)
        assertFalse(status.isAirplaneMode)
    }

    @Test
    fun `no active network reports offline`() {
        setAirplaneMode(false)
        val shadowCm = Shadows.shadowOf(connectivityManager)
        shadowCm.setDefaultNetworkActive(false)
        val activeNetwork = connectivityManager.activeNetwork
        if (activeNetwork != null) {
            shadowCm.setNetworkCapabilities(activeNetwork, ShadowNetworkCapabilities.newInstance())
        }

        val status = repository.currentNetworkStatus()
        assertFalse(status.isOnline)
        assertFalse(status.isWifi)
    }

    @Test
    fun `airplane mode on with cellular-only transport reports offline`() {
        setAirplaneMode(true)
        setActiveTransport(NetworkCapabilities.TRANSPORT_CELLULAR)

        val status = repository.currentNetworkStatus()
        assertTrue(status.isAirplaneMode)
        assertFalse(status.isOnline)
        assertFalse(status.isWifi)
    }

    @Test
    fun `airplane mode on with wifi transport reports online wifi`() {
        setAirplaneMode(true)
        setActiveTransport(NetworkCapabilities.TRANSPORT_WIFI)

        val status = repository.currentNetworkStatus()
        assertTrue(status.isAirplaneMode)
        assertTrue(status.isOnline)
        assertTrue(status.isWifi)
    }

    @Test
    fun `observeNetworkStatus emits updates when airplane mode toggles`() = runTest(UnconfinedTestDispatcher()) {
        setAirplaneMode(false)
        setActiveTransport(NetworkCapabilities.TRANSPORT_CELLULAR)

        val collected = mutableListOf<Boolean>()
        val job = launch {
            repository.observeNetworkStatus()
                .take(2)
                .toList()
                .forEach { collected += it.isOnline }
        }

        setAirplaneMode(true)
        context.sendBroadcast(Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        job.join()

        assertEquals(listOf(true, false), collected)
    }

    private fun setAirplaneMode(enabled: Boolean) {
        Settings.Global.putInt(
            context.contentResolver,
            Settings.Global.AIRPLANE_MODE_ON,
            if (enabled) 1 else 0,
        )
    }

    private fun setActiveTransport(transport: Int) {
        val activeNetwork = connectivityManager.activeNetwork ?: error("Expected active test network")
        val caps = ShadowNetworkCapabilities.newInstance()
        val shadowCaps = Shadows.shadowOf(caps)
        shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowCaps.addTransportType(transport)
        Shadows.shadowOf(connectivityManager).setNetworkCapabilities(activeNetwork, caps)
    }
}
