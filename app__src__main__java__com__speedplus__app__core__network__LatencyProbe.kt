package com.speedplus.app.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class LatencyResult(
    val endpoint: String,
    val protocol: String?,
    val dnsMs: Double?,
    val tcpMs: Double?,
    val tlsMs: Double?,
    val firstRequestMs: Double?,
    val stats: LatencyStats,
    val quality: Quality?
)

/**
 * Measures HTTP round-trip time to a small HTTPS endpoint.
 *
 * 1. The first request opens a fresh connection and records DNS, TCP,
 *    TLS and total time separately.
 * 2. The next requests reuse that connection, so each sample is the time
 *    between sending the request and receiving the response headers,
 *    without connection setup. These samples feed latency and jitter.
 *
 * This is HTTP time, not an ICMP ping. Android's DNS cache can make the
 * DNS number very small.
 */
class LatencyProbe(
    private val url: String = DEFAULT_URL,
    private val sampleCount: Int = 10,
    private val intervalMs: Long = 150L
) {

    // Network cleanup must never run on the main thread, so the whole probe runs on IO.
    suspend fun run(): LatencyResult = withContext(Dispatchers.IO) { measure() }

    private suspend fun measure(): LatencyResult {
        val client = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .build()

        try {
            val cold = timedRequest(client)
            if (cold == null) {
                val stats = LatencyMath.compute(listOf<Double?>(null))
                return LatencyResult(url, null, null, null, null, null, stats, null)
            }

            val samples = ArrayList<Double?>(sampleCount)
            var consecutiveFailures = 0
            for (i in 0 until sampleCount) {
                delay(intervalMs)
                val timing = timedRequest(client)
                val rtt = timing?.roundTripMs()
                samples.add(rtt)
                consecutiveFailures = if (rtt == null) consecutiveFailures + 1 else 0
                if (consecutiveFailures >= 3) break
            }

            val stats = LatencyMath.compute(samples)
            return LatencyResult(
                endpoint = url,
                protocol = cold.protocolLabel(),
                dnsMs = cold.dnsMs(),
                tcpMs = cold.tcpMs(),
                tlsMs = cold.tlsMs(),
                firstRequestMs = cold.totalMs(),
                stats = stats,
                quality = QualityClassifier.classify(stats)
            )
        } finally {
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
    }

    private suspend fun timedRequest(base: OkHttpClient): Timing? {
        val timing = Timing()
        val client = base.newBuilder().eventListener(timing).build()
        val request = Request.Builder()
            .url(url)
            .header("Cache-Control", "no-cache")
            .build()
        return try {
            client.newCall(request).awaitResponse().use { response ->
                if (response.code == 204) timing else null
            }
        } catch (e: IOException) {
            null
        }
    }

    companion object {
        // Cloudflare's connectivity-check endpoint: tiny, answers 204 with no body.
        val DEFAULT_URL: String get() = com.speedplus.app.core.network.Endpoints.ping
    }
}

private suspend fun Call.awaitResponse(): Response =
    suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { this@awaitResponse.cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }
        })
    }

/** Records monotonic timestamps (System.nanoTime) for one HTTP call. */
private class Timing : EventListener() {
    @Volatile var callStartNs: Long? = null
    @Volatile var dnsStartNs: Long? = null
    @Volatile var dnsEndNs: Long? = null
    @Volatile var connectStartNs: Long? = null
    @Volatile var secureStartNs: Long? = null
    @Volatile var secureEndNs: Long? = null
    @Volatile var connectEndNs: Long? = null
    @Volatile var requestStartNs: Long? = null
    @Volatile var responseStartNs: Long? = null
    @Volatile var responseEndNs: Long? = null
    @Volatile var negotiated: Protocol? = null

    override fun callStart(call: Call) {
        callStartNs = System.nanoTime()
    }

    override fun dnsStart(call: Call, domainName: String) {
        dnsStartNs = System.nanoTime()
    }

    override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
        dnsEndNs = System.nanoTime()
    }

    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
        connectStartNs = System.nanoTime()
    }

    override fun secureConnectStart(call: Call) {
        secureStartNs = System.nanoTime()
    }

    override fun secureConnectEnd(call: Call, handshake: Handshake?) {
        secureEndNs = System.nanoTime()
    }

    override fun connectEnd(
        call: Call,
        inetSocketAddress: InetSocketAddress,
        proxy: Proxy,
        protocol: Protocol?
    ) {
        connectEndNs = System.nanoTime()
        negotiated = protocol
    }

    override fun requestHeadersStart(call: Call) {
        requestStartNs = System.nanoTime()
    }

    override fun responseHeadersStart(call: Call) {
        responseStartNs = System.nanoTime()
    }

    override fun responseHeadersEnd(call: Call, response: Response) {
        responseEndNs = System.nanoTime()
    }

    private fun ms(start: Long?, end: Long?): Double? =
        if (start != null && end != null && end >= start) (end - start) / 1_000_000.0 else null

    fun dnsMs(): Double? = ms(dnsStartNs, dnsEndNs)
    fun tcpMs(): Double? = ms(connectStartNs, secureStartNs ?: connectEndNs)
    fun tlsMs(): Double? = ms(secureStartNs, secureEndNs)
    fun totalMs(): Double? = ms(callStartNs, responseEndNs)
    fun roundTripMs(): Double? = ms(requestStartNs, responseStartNs)

    fun protocolLabel(): String? = when (negotiated) {
        Protocol.HTTP_2 -> "HTTP/2"
        Protocol.HTTP_1_1 -> "HTTP/1.1"
        null -> null
        else -> negotiated.toString()
    }
}
