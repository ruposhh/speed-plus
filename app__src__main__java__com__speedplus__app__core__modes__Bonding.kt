package com.speedplus.app.core.modes

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import kotlin.coroutines.resume

/** One leg (Wi-Fi or SIM) of the dual-network check. */
data class BondLeg(
    val name: String,
    val up: Boolean,
    val latencyMs: Double?,
    val mbps: Double?,
    val bytes: Long,
    val error: String?
)

/**
 * Result of measuring Wi-Fi and SIM at the same time.
 * [combinedMbps] is only the sum of the two test downloads that really ran
 * side by side. It is NOT bonding: no other app's traffic is merged, because
 * real bonding needs a server at the other end to stitch the two lines back
 * into one stream.
 */
data class BondResult(
    val wifi: BondLeg,
    val sim: BondLeg,
    val combinedMbps: Double?
)

/**
 * Wi-Fi + SIM dual check.
 *
 * What is real here: Android is asked to bring BOTH networks up at once
 * (requestNetwork for Wi-Fi and for cellular), then each leg is measured
 * through its own network — latency by bound socket, download by a capped
 * test file fetched through that network only, both downloads running at
 * the same moment. The SIM leg really uses SIM data (capped, see
 * [MAX_BYTES_PER_LEG]).
 *
 * What this is not: bonding other apps' traffic. Android gives one app no
 * way to merge Wi-Fi+SIM for the whole phone; that needs a bonding server.
 * The UI says so plainly. The test traffic touches only the speed-test
 * server, never any JAV site, and JAV watching stays on the VPN.
 */
object Bonding {

    const val MAX_BYTES_PER_LEG = 2_000_000L
    private const val REQUEST_TIMEOUT_MS = 10_000
    private const val DOWNLOAD_DEADLINE_MS = 9_000L
    private const val TEST_URL = "https://speed.cloudflare.com/__down?bytes=4000000"

    suspend fun run(context: Context, onPhase: (String) -> Unit): BondResult =
        withContext(Dispatchers.IO) {
            val cm = context.applicationContext
                .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            onPhase("Waking Wi-Fi and SIM up together...")
            coroutineScope {
                val wifiReq = async { requestLeg(cm, NetworkCapabilities.TRANSPORT_WIFI) }
                val simReq = async { requestLeg(cm, NetworkCapabilities.TRANSPORT_CELLULAR) }
                var wifi: Pair<Network, ConnectivityManager.NetworkCallback>? = null
                var sim: Pair<Network, ConnectivityManager.NetworkCallback>? = null
                try {
                    wifi = wifiReq.await()
                    sim = simReq.await()
                    onPhase("Knocking on both lines...")
                    val wifiNet = wifi?.first
                    val simNet = sim?.first
                    val wifiLat = async { wifiNet?.let { latencyMedian(it) } }
                    val simLat = async { simNet?.let { latencyMedian(it) } }
                    val wLat = wifiLat.await()
                    val sLat = simLat.await()
                    onPhase("Measuring both lines at the same time...")
                    val wifiLeg = async { measure("Wi-Fi", wifi, wLat) }
                    val simLeg = async { measure("SIM", sim, sLat) }
                    val w = wifiLeg.await()
                    val s = simLeg.await()
                    val combined = if (w.mbps != null && s.mbps != null) {
                        w.mbps + s.mbps
                    } else {
                        null
                    }
                    BondResult(w, s, combined)
                } finally {
                    wifi?.second?.let { unregister(cm, it) }
                    sim?.second?.let { unregister(cm, it) }
                }
            }
        }

    private fun unregister(cm: ConnectivityManager, callback: ConnectivityManager.NetworkCallback) {
        try {
            cm.unregisterNetworkCallback(callback)
        } catch (e: Exception) {
            // Already gone; fine.
        }
    }

    /** Asks Android for one transport; null if it does not come up in time. */
    private suspend fun requestLeg(
        cm: ConnectivityManager,
        transport: Int
    ): Pair<Network, ConnectivityManager.NetworkCallback>? =
        withTimeoutOrNull(REQUEST_TIMEOUT_MS + 2_000L) {
            suspendCancellableCoroutine { cont ->
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        if (cont.isActive) cont.resume(network to this)
                    }

                    override fun onUnavailable() {
                        if (cont.isActive) cont.resume(null)
                    }
                }
                val request = NetworkRequest.Builder()
                    .addTransportType(transport)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                try {
                    cm.requestNetwork(request, callback, REQUEST_TIMEOUT_MS)
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
                cont.invokeOnCancellation { unregister(cm, callback) }
            }
        }

    private fun measure(
        name: String,
        leg: Pair<Network, ConnectivityManager.NetworkCallback>?,
        latency: Double?
    ): BondLeg {
        if (leg == null) {
            return BondLeg(name, up = false, latencyMs = null, mbps = null, bytes = 0L,
                error = "did not come up")
        }
        val network = leg.first
        var bytes = 0L
        var mbps: Double? = null
        var error: String? = null
        var conn: HttpURLConnection? = null
        try {
            conn = network.openConnection(URL(TEST_URL)) as HttpURLConnection
            conn.connectTimeout = 4_000
            conn.readTimeout = 4_000
            conn.setRequestProperty("User-Agent", "SpeedPlus-Bond/1.0")
            val started = System.nanoTime()
            val deadline = started + DOWNLOAD_DEADLINE_MS * 1_000_000L
            conn.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                while (bytes < MAX_BYTES_PER_LEG && System.nanoTime() < deadline) {
                    val want = minOf(buf.size.toLong(), MAX_BYTES_PER_LEG - bytes).toInt()
                    val read = input.read(buf, 0, want)
                    if (read < 0) break
                    bytes += read
                }
            }
            val seconds = (System.nanoTime() - started) / 1_000_000_000.0
            if (bytes >= 200_000L && seconds > 0.05) {
                mbps = bytes * 8.0 / seconds / 1_000_000.0
            } else {
                error = "too little data came through"
            }
        } catch (e: Exception) {
            error = e.javaClass.simpleName
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
                // Nothing to clean up.
            }
        }
        return BondLeg(name, up = true, latencyMs = latency, mbps = mbps,
            bytes = bytes, error = error)
    }

    /** Median TCP connect time to 1.1.1.1:53 through this network only. */
    private fun latencyMedian(network: Network): Double? {
        val samples = ArrayList<Double>()
        repeat(3) {
            var socket: java.net.Socket? = null
            try {
                val started = System.nanoTime()
                socket = network.socketFactory.createSocket()
                socket.connect(InetSocketAddress("1.1.1.1", 53), 2_500)
                samples.add((System.nanoTime() - started) / 1_000_000.0)
            } catch (e: Exception) {
                // Failed try; the others may still answer.
            } finally {
                try {
                    socket?.close()
                } catch (e: Exception) {
                    // Already closed.
                }
            }
        }
        if (samples.isEmpty()) return null
        samples.sort()
        return samples[samples.size / 2]
    }
}
