package com.speedplus.app.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Watches the system default network and emits a new [NetworkSnapshot]
 * whenever Android reports a change (switching Wi-Fi/mobile, losing signal,
 * DNS change). It sends no traffic of its own.
 */
class NetworkMonitor(context: Context) {

    private val cm = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    val snapshots: Flow<NetworkSnapshot> = callbackFlow {
        var current: Network? = null
        var caps: NetworkCapabilities? = null
        var props: LinkProperties? = null

        fun publish() {
            val c = caps ?: return
            trySend(build(c, props))
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                current = network
                caps = null
                props = null
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                if (network != current) return
                caps = networkCapabilities
                publish()
            }

            override fun onLinkPropertiesChanged(
                network: Network,
                linkProperties: LinkProperties
            ) {
                if (network != current) return
                props = linkProperties
                publish()
            }

            override fun onLost(network: Network) {
                // A late onLost for the OLD network must not wipe the new one.
                if (network != current) return
                current = null
                caps = null
                props = null
                trySend(NetworkSnapshot.Disconnected)
            }
        }

        if (cm.activeNetwork == null) {
            trySend(NetworkSnapshot.Disconnected)
        }
        cm.registerDefaultNetworkCallback(callback)
        awaitClose { cm.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    private fun build(c: NetworkCapabilities, p: LinkProperties?): NetworkSnapshot {
        val transport = when {
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Transport.CELLULAR
            c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
            else -> Transport.OTHER
        }

        val signal: Int? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && transport == Transport.WIFI) {
                val s = c.signalStrength
                if (s == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) null else s
            } else {
                null
            }

        val dns = p?.dnsServers?.mapNotNull { it.hostAddress } ?: emptyList()
        val privateActive =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && p?.isPrivateDnsActive == true
        val privateHost =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) p?.privateDnsServerName else null

        return NetworkSnapshot(
            connected = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            transport = transport,
            validated = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            metered = !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            vpnActive = c.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
            estDownKbps = c.linkDownstreamBandwidthKbps,
            estUpKbps = c.linkUpstreamBandwidthKbps,
            wifiSignalDbm = signal,
            dnsServers = dns,
            privateDnsActive = privateActive,
            privateDnsHost = privateHost
        )
    }
}
