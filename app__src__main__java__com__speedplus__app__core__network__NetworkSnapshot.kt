package com.speedplus.app.core.network

enum class Transport { WIFI, CELLULAR, ETHERNET, OTHER, NONE }

/**
 * A point-in-time description of the active network, as reported by Android.
 * Nothing here is a speed measurement. estDownKbps / estUpKbps are the
 * link-capacity hints Android exposes and must not be shown as real speed.
 */
data class NetworkSnapshot(
    val connected: Boolean,
    val transport: Transport,
    val validated: Boolean,
    val metered: Boolean,
    val vpnActive: Boolean,
    val estDownKbps: Int,
    val estUpKbps: Int,
    val wifiSignalDbm: Int?,
    val dnsServers: List<String>,
    val privateDnsActive: Boolean,
    val privateDnsHost: String?
) {
    companion object {
        val Disconnected = NetworkSnapshot(
            connected = false,
            transport = Transport.NONE,
            validated = false,
            metered = false,
            vpnActive = false,
            estDownKbps = 0,
            estUpKbps = 0,
            wifiSignalDbm = null,
            dnsServers = emptyList(),
            privateDnsActive = false,
            privateDnsHost = null
        )
    }
}
