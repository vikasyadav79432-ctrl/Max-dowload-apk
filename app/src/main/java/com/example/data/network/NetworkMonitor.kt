package com.example.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NetworkState(
    val isConnected: Boolean = true,
    val isWifi: Boolean = false,
    val isMetered: Boolean = false
)

class NetworkMonitor(context: Context) {

    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _networkState = MutableStateFlow(queryCurrentState())
    val networkState: StateFlow<NetworkState> = _networkState.asStateFlow()

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _networkState.value = queryCurrentState()
        }

        override fun onLost(network: Network) {
            _networkState.value = queryCurrentState()
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            _networkState.value = queryCurrentState()
        }
    }

    private var isRegistered = false

    fun start() {
        if (isRegistered) return
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, callback)
            isRegistered = true
            _networkState.value = queryCurrentState()
        }
    }

    fun stop() {
        if (!isRegistered) return
        runCatching {
            connectivityManager.unregisterNetworkCallback(callback)
        }
        isRegistered = false
    }

    fun currentState(): NetworkState {
        val fresh = queryCurrentState()
        _networkState.value = fresh
        return fresh
    }

    private fun queryCurrentState(): NetworkState {
        return runCatching {
            val activeNetwork = connectivityManager.activeNetwork ?: return NetworkState(
                isConnected = false,
                isWifi = false,
                isMetered = false
            )
            val caps = connectivityManager.getNetworkCapabilities(activeNetwork)
                ?: return NetworkState(isConnected = false, isWifi = false, isMetered = false)

            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

            NetworkState(
                isConnected = hasInternet,
                isWifi = isWifi,
                isMetered = isMetered
            )
        }.getOrDefault(NetworkState(isConnected = false))
    }
}
