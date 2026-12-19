package com.cairn.core.network.connectivity

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.cairn.domain.model.NetworkStatus
import com.cairn.domain.repository.ConnectivityRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

@Singleton
class AndroidConnectivityRepository @Inject constructor(@ApplicationContext private val context: Context) :
    ConnectivityRepository {

    override fun currentNetworkStatus(): NetworkStatus {
        val isAirplaneMode = readAirplaneMode()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkStatus(
                isOnline = !isAirplaneMode,
                isWifi = false,
                isAirplaneMode = isAirplaneMode,
            )

        val capabilities = runCatching {
            cm.activeNetwork?.let { network -> cm.getNetworkCapabilities(network) }
        }.getOrNull()

        val hasInternet = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val isWifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val isEthernet = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val isOnline = hasInternet && (!isAirplaneMode || isWifi || isEthernet)

        return NetworkStatus(
            isOnline = isOnline,
            isWifi = isWifi && isOnline,
            isAirplaneMode = isAirplaneMode,
        )
    }

    override fun observeNetworkStatus(): Flow<NetworkStatus> = callbackFlow {
        trySend(currentNetworkStatus())

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(currentNetworkStatus())
            }

            override fun onLost(network: Network) {
                trySend(currentNetworkStatus())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(currentNetworkStatus())
            }

            override fun onUnavailable() {
                trySend(currentNetworkStatus())
            }
        }
        val registeredCallback = if (cm != null) {
            runCatching {
                cm.registerDefaultNetworkCallback(networkCallback)
                true
            }.getOrDefault(false)
        } else {
            false
        }

        val airplaneReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                trySend(currentNetworkStatus())
            }
        }
        val registeredReceiver = runCatching {
            ContextCompat.registerReceiver(
                context,
                airplaneReceiver,
                IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            true
        }.getOrDefault(false)

        awaitClose {
            if (registeredCallback && cm != null) {
                runCatching { cm.unregisterNetworkCallback(networkCallback) }
            }
            if (registeredReceiver) {
                runCatching { context.unregisterReceiver(airplaneReceiver) }
            }
        }
    }.distinctUntilChanged()

    private fun readAirplaneMode(): Boolean = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
    }.getOrDefault(false)
}
