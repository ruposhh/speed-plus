package com.speedplus.app.core.modes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Smart VPN groundwork, honest version.
 *
 * The plan: only the JAV sites/servers go through a tunnel (so the ISP
 * cannot see them), everything else goes direct (so the rest of the phone
 * stays fast). Android cannot do that by domain alone and a tunnel needs a
 * real server at the other end — Speed Plus has no server yet, so this file
 * does NOT pretend to be a VPN. What it does for real:
 *
 * 1. Holds the exact tunnel list (the same 16 hosts as the JAV check).
 * 2. Knocks on candidate provider edges and times the answer, so when a
 *    tunnel server exists we already know which provider's edge answers
 *    fastest from this line. Edge knock time is route quality, not a
 *    promise of VPN speed.
 */
data class VpnEndpoint(val name: String, val address: String)

data class VpnEndpointResult(
    val endpoint: VpnEndpoint,
    /** Median TCP connect time in ms, null when nothing answered. */
    val medianMs: Double?,
    val tries: Int,
    val fails: Int
)

object SmartVpn {

    /** Exactly what would go through the tunnel. Nothing more, nothing less. */
    val tunnelHosts: List<String> = JavCheck.targets.map { it.host }

    val candidates: List<VpnEndpoint> = listOf(
        VpnEndpoint("Cloudflare edge", "1.1.1.1"),
        VpnEndpoint("Cloudflare edge 2", "1.0.0.1"),
        VpnEndpoint("Quad9 edge", "9.9.9.9"),
        VpnEndpoint("Google edge", "8.8.8.8")
    )

    private const val TRIES = 3
    private const val TIMEOUT_MS = 2500
    private const val PORT = 53

    suspend fun checkEdges(
        onProgress: (done: Int, total: Int) -> Unit
    ): List<VpnEndpointResult> = withContext(Dispatchers.IO) {
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        val results = coroutineScope {
            candidates.map { ep ->
                async(Dispatchers.IO) {
                    val r = probe(ep)
                    onProgress(done.incrementAndGet(), candidates.size)
                    r
                }
            }.awaitAll()
        }
        // Fastest answer first, silent ones last.
        results.sortedBy { it.medianMs ?: Double.MAX_VALUE }
    }

    private fun probe(ep: VpnEndpoint): VpnEndpointResult {
        val times = ArrayList<Double>()
        var fails = 0
        repeat(TRIES) {
            val startNs = System.nanoTime()
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(ep.address, PORT), TIMEOUT_MS)
                }
                times.add((System.nanoTime() - startNs) / 1_000_000.0)
            } catch (e: Exception) {
                fails++
            }
        }
        val median = if (times.isEmpty()) null else {
            val sorted = times.sorted()
            sorted[sorted.size / 2]
        }
        return VpnEndpointResult(ep, median, TRIES, fails)
    }
}
