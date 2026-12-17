package com.speedplus.app.core.modes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/** One JAV site or video server we knock on. [server] true = video host, false = website. */
data class JavTarget(val name: String, val host: String, val server: Boolean)

/**
 * How one knock went. Times are milliseconds from the start of the request.
 * A null time means that step never happened. [code] null = no HTTP answer at all.
 * 403/429/503 usually means the site wants a browser verify — shown honestly,
 * never bypassed.
 */
data class JavResult(
    val target: JavTarget,
    val code: Int?,
    val dnsMs: Double?,
    val connectMs: Double?,
    val tlsMs: Double?,
    val ttfbMs: Double?,
    val bytesRead: Long,
    val error: String?
) {
    val answered: Boolean get() = code != null
    val blocked: Boolean get() = code == 403 || code == 429 || code == 503
    /** Only a real page counts as usable; error pages (401/404/451/5xx) do not. */
    val usable: Boolean get() = code != null && code in 200..399 && !blocked
}

data class JavRun(
    val results: List<JavResult>,
    val vpnActive: Boolean,
    val timeMs: Long
) {
    /** Usable answers first (fastest first), then blocked/verify rows,
     *  then no-answer rows. A blocked site must never outrank a working one
     *  just because its verify page answered quickly. */
    val ranked: List<JavResult>
        get() = results.sortedWith(
            compareBy<JavResult> {
                when {
                    it.usable -> 0
                    it.answered -> 1
                    else -> 2
                }
            }.thenBy { it.ttfbMs ?: Double.MAX_VALUE }
        )

    val fastest: JavResult? get() = ranked.firstOrNull { it.usable }
        ?: ranked.firstOrNull { it.answered }
}

/**
 * Knocks on every JAV site and video server Ruposh actually uses (the Onair
 * JAV list of 12, plus TV/FST/ST/VOE) and times each knock: DNS, connect,
 * TLS, first byte, and a tiny read of the homepage. No video is downloaded,
 * no login, no verify bypass — a 403 is a result, shown as blocked.
 *
 * Data-light: at most [MAX_READ_BYTES] read per site. Four knocks at a time,
 * every knock bounded by timeouts, all on the IO dispatcher.
 */
object JavCheck {

    val targets: List<JavTarget> = listOf(
        JavTarget("SupJav", "supjav.com", false),
        JavTarget("MissAV", "missav.ws", false),
        JavTarget("JavGG", "javgg.net", false),
        JavTarget("BestJavPorn", "www.bestjavporn.com", false),
        JavTarget("Javtiful", "javtiful.com", false),
        JavTarget("JAV GIGA", "javgiga.com", false),
        JavTarget("Jav Guru", "jav.guru", false),
        JavTarget("JavMost", "www.javmost.ws", false),
        JavTarget("KissJav", "kissjav.li", false),
        JavTarget("JavHD", "javhd.today", false),
        JavTarget("JavSeen", "javseen.tv", false),
        JavTarget("nJAV", "www.njav.com", false),
        JavTarget("TV server", "emturbovid.com", true),
        JavTarget("FST server", "fc2stream.tv", true),
        JavTarget("ST server", "streamtape.com", true),
        JavTarget("VOE server", "voe.sx", true)
    )

    private const val MAX_READ_BYTES = 64L * 1024L
    private const val PARALLEL = 4

    // A normal phone-browser identity, so sites answer like they answer Ruposh.
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; RMX3363) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    suspend fun run(
        vpnActive: Boolean,
        onProgress: (done: Int, total: Int, latest: JavResult) -> Unit
    ): JavRun = withContext(Dispatchers.IO) {
        val gate = Semaphore(PARALLEL)
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        val results = coroutineScope {
            targets.map { target ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        currentCoroutineContext().ensureActive()
                        val r = probe(target)
                        onProgress(done.incrementAndGet(), targets.size, r)
                        r
                    }
                }
            }.awaitAll()
        }
        JavRun(results, vpnActive, System.currentTimeMillis())
    }

    private fun probe(target: JavTarget): JavResult {
        val timing = Timing()
        val client = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(1, 5, TimeUnit.SECONDS))
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(false)
            .eventListener(timing)
            .build()
        val request = Request.Builder()
            .url("https://" + target.host + "/")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        var code: Int? = null
        var bytes = 0L
        var error: String? = null
        try {
            client.newCall(request).execute().use { resp ->
                code = resp.code
                val stream = resp.body?.byteStream()
                if (stream != null) {
                    val buf = ByteArray(16 * 1024)
                    while (bytes < MAX_READ_BYTES) {
                        val want = minOf(buf.size.toLong(), MAX_READ_BYTES - bytes).toInt()
                        val n = stream.read(buf, 0, want)
                        if (n < 0) break
                        bytes += n
                    }
                }
            }
        } catch (e: IOException) {
            error = e.javaClass.simpleName
        } finally {
            // Already on IO here, so closing sockets cannot hit the main thread.
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
        return JavResult(
            target = target,
            code = code,
            dnsMs = timing.dnsMs(),
            connectMs = timing.connectMs(),
            tlsMs = timing.tlsMs(),
            ttfbMs = timing.ttfbMs(),
            bytesRead = bytes,
            error = error
        )
    }

    /** Step timings from OkHttp events, all relative to call start. */
    private class Timing : EventListener() {
        private var startNs = 0L
        private var dnsEndNs = 0L
        private var connectEndNs = 0L
        private var tlsEndNs = 0L
        private var headersStartNs = 0L

        override fun callStart(call: Call) {
            startNs = System.nanoTime()
        }

        override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
            if (dnsEndNs == 0L) dnsEndNs = System.nanoTime()
        }

        override fun connectEnd(
            call: Call,
            inetSocketAddress: InetSocketAddress,
            proxy: Proxy,
            protocol: Protocol?
        ) {
            if (connectEndNs == 0L) connectEndNs = System.nanoTime()
        }

        override fun secureConnectEnd(call: Call, handshake: okhttp3.Handshake?) {
            if (tlsEndNs == 0L) tlsEndNs = System.nanoTime()
        }

        override fun responseHeadersStart(call: Call) {
            if (headersStartNs == 0L) headersStartNs = System.nanoTime()
        }

        private fun since(ns: Long): Double? =
            if (ns == 0L || startNs == 0L) null else (ns - startNs) / 1_000_000.0

        fun dnsMs(): Double? = since(dnsEndNs)
        fun connectMs(): Double? = since(connectEndNs)
        fun tlsMs(): Double? = since(tlsEndNs)
        fun ttfbMs(): Double? = since(headersStartNs)
    }
}
