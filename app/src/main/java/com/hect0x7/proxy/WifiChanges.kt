package com.hect0x7.proxy

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.Inet4Address
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce

/** Observe physical Wi-Fi even when the default route is a VPN. Never bind the process to it. */
@OptIn(FlowPreview::class)
internal fun Context.wifiChanges(): Flow<Unit> = callbackFlow<Unit> {
    val manager = checkNotNull(getSystemService(ConnectivityManager::class.java))
    val request = NetworkRequest.Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        .build()
    val callback = object : ConnectivityManager.NetworkCallback() {
        // API 26+ delivers link properties directly after onAvailable. Ignore DNS-only updates.
        private val links = mutableMapOf<Network, Set<Inet4Address>>()

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            val addresses = linkProperties.linkAddresses.map { it.address }.filterIsInstance<Inet4Address>().toSet()
            if (links.put(network, addresses) != addresses) trySend(Unit)
        }

        override fun onLost(network: Network) {
            if (links.remove(network) != null) trySend(Unit)
        }
    }
    manager.registerNetworkCallback(request, callback)
    awaitClose { manager.unregisterNetworkCallback(callback) }
}.debounce(750)
