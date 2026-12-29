package com.example.net

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * Whether the device has a usable connection. `activeNetwork` alone can be null for a moment (network switch, VPN,
 * Doze, data restrictions) while Wi-Fi or mobile data is working, so any other validated network also counts.
 */
@Suppress("DEPRECATION")
fun ConnectivityManager.hasUsableNetwork(ignore: Network? = null): Boolean {
    val active = activeNetwork?.takeIf { it != ignore }?.let { getNetworkCapabilities(it) }
    if (active?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true) return true
    return allNetworks.any { network ->
        val caps = if (network == ignore) null else getNetworkCapabilities(network)
        caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
