package com.speedplus.app.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min
import kotlin.random.Random

enum class SpeedStage { LATENCY, DOWNLOAD, UPLOAD }

data class SpeedProgress(
    val stage: SpeedStage,
    val liveMbps: Double?,
    val usedBytes: Long,
    val downloadMbps: Double?
)

data class SpeedResult(
    val preset: SpeedPreset,
    val idle: LatencyStats,
    val download: SpeedWindow?,
    val downloadLoaded: LatencyStats?,
    val upload: SpeedWindow?,
    val uploadLoaded: LatencyStats?,
    val bloatMs: Double?,
    val bloat: Bufferbloat?,
    val usedBytes: Long,
    /** Which download server really sent the data, e.g. "Cloudflare" or "OVH". */
    val downloadServer: String = "Cloudflare"
)

/** An error whose message is meant to be shown to the person as it is. */
class SpeedTestException(message: String) : Exception(message)

/**
 * A real speed test over HTTPS:
 *  1. Idle latency: small requests on a quiet line.
 *  2. Download: several parallel HTTP/1.1 connections (so they are separate TCP
 *     connections) pull fresh, never-cached data. Cloudflare is tried first;
 *     if it sends no data on this network, a fallback server is used instead
 *     (see DownloadSources) and the result names the server that answered.
 *     The first second is ignored (warm-up) and the rest is averaged.
 *  3. Upload: the same, pushing random bytes.
 *  While 2 and 3 run, small requests on a separate connection measure
 *  latency under load. The rise over idle latency is the bufferbloat.
 *
 * Every byte is counted and stopped at the data limit of the chosen preset.
 * Time is measured with System.nanoTime (monotonic).
 * Upload bytes are counted as they are handed to the network, so the upload
 * figure can run slightly high on very short tests.
 */
class SpeedTestEngine(private val preset: SpeedPreset) {

    private val downLimit: Long = preset.maxBytes * 65L / 100L
    private val downBudget = DataBudget(downLimit)
    private val upBudget = DataBudget(preset.maxBytes - downLimit)

    private class Phase {
        val stop = AtomicBoolean(false)
        val calls = ConcurrentLinkedQueue<Call>()

        fun cancelAll() {
            stop.set(true)
            for (c in calls) c.cancel()
        }
    }

    private class PhaseOut(
        val window: SpeedWindow?,
        val loaded: LatencyStats,
        val bytes: Long
    )

    suspend fun run(onProgress: (SpeedProgress) -> Unit): SpeedResult =
        withContext(Dispatchers.IO) {
            // HTTP/1.1 only: HTTP/2 would squeeze all streams into one TCP connection.
            val transfer = OkHttpClient.Builder()
                .protocols(listOf(Protocol.HTTP_1_1))
                .connectionPool(ConnectionPool(8, 30, TimeUnit.SECONDS))
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .build()
            // Separate client and pool: latency requests must not share the busy connections.
            val ping = OkHttpClient.Builder()
                .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(4, TimeUnit.SECONDS)
                .callTimeout(5, TimeUnit.SECONDS)
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .build()

            try {
                onProgress(SpeedProgress(SpeedStage.LATENCY, null, 0L, null))
                val idle = measureIdle(ping)
                if (idle.received < 3) {
                    throw SpeedTestException(
                        "The test server did not answer reliably. Check your connection and try again."
                    )
                }

                // Prove a download server really sends data before the timed
                // phase, so a blocked primary falls back instead of failing.
                val job = currentCoroutineContext()[Job]
                val chosen = DownloadSources.choose(downBudget) { job?.isActive != true }
                currentCoroutineContext().ensureActive()
                val plan = chosen ?: throw SpeedTestException(
                    "No download test server sent data. Tried " +
                        DownloadSources.list().joinToString(", ") { it.name } +
                        ". They may be blocked on this network."
                )

                val down = transferPhase(
                    stage = SpeedStage.DOWNLOAD,
                    seconds = preset.downloadSeconds,
                    budget = downBudget,
                    streams = DOWN_STREAMS,
                    ping = ping,
                    downloadMbps = null,
                    onProgress = onProgress
                ) { phase, total, misses ->
                    downloadLoop(transfer, phase, total, misses, plan)
                }
                if (down.bytes <= 0L) {
                    throw SpeedTestException(
                        "The download test servers stopped sending data. Tried " +
                            plan.allNames() + ". They may be blocked on this network."
                    )
                }

                val up = transferPhase(
                    stage = SpeedStage.UPLOAD,
                    seconds = preset.uploadSeconds,
                    budget = upBudget,
                    streams = UP_STREAMS,
                    ping = ping,
                    downloadMbps = down.window?.mbps,
                    onProgress = onProgress
                ) { phase, total, misses ->
                    uploadLoop(transfer, phase, total, misses)
                }

                val bloat = SpeedMath.bloatMs(
                    idle.medianMs,
                    listOf(medianIfEnough(down.loaded), medianIfEnough(up.loaded))
                )
                SpeedResult(
                    preset = preset,
                    idle = idle,
                    download = down.window,
                    downloadLoaded = down.loaded,
                    upload = up.window,
                    uploadLoaded = up.loaded,
                    bloatMs = bloat,
                    bloat = bloat?.let { SpeedMath.bloatGrade(it) },
                    usedBytes = downBudget.usedBytes + upBudget.usedBytes,
                    downloadServer = plan.usedNames()
                )
            } finally {
                transfer.connectionPool.evictAll()
                ping.connectionPool.evictAll()
            }
        }

    private fun medianIfEnough(s: LatencyStats): Double? =
        if (s.received >= MIN_LOADED_SAMPLES) s.medianMs else null

    // ---------------------------------------------------------------- latency

    private suspend fun measureIdle(client: OkHttpClient): LatencyStats {
        rtt(client, null) // warm-up: opens the connection, not counted
        val samples = ArrayList<Double?>()
        var misses = 0
        for (i in 0 until IDLE_SAMPLES) {
            currentCoroutineContext().ensureActive()
            delay(IDLE_GAP_MS)
            val ms = rtt(client, null)
            samples.add(ms)
            misses = if (ms == null) misses + 1 else 0
            if (misses >= 3) break
        }
        return LatencyMath.compute(samples)
    }

    /** Latency while the line is busy, measured on its own connection until the phase stops. */
    private suspend fun loadedProbe(client: OkHttpClient, phase: Phase): LatencyStats {
        val samples = ArrayList<Double?>()
        rtt(client, phase) // warm-up
        while (!phase.stop.get()) {
            delay(LOADED_GAP_MS)
            if (phase.stop.get()) break
            val ms = rtt(client, phase)
            if (phase.stop.get()) break
            samples.add(ms)
        }
        return LatencyMath.compute(samples)
    }

    /** Time from sending the request to receiving the answer headers (HTTP, not ICMP ping). */
    private fun rtt(client: OkHttpClient, phase: Phase?): Double? {
        val request = Request.Builder()
            .url(PING_URL)
            .header("Cache-Control", "no-cache")
            .build()
        val call = client.newCall(request)
        if (phase != null) track(phase, call)
        val t0 = System.nanoTime()
        return try {
            call.execute().use { resp ->
                if (resp.code == 204) (System.nanoTime() - t0) / 1_000_000.0 else null
            }
        } catch (e: IOException) {
            null
        } finally {
            phase?.calls?.remove(call)
        }
    }

    private fun track(phase: Phase, call: Call) {
        phase.calls.add(call)
        if (phase.stop.get()) call.cancel()
    }

    // --------------------------------------------------------------- transfer

    private suspend fun transferPhase(
        stage: SpeedStage,
        seconds: Int,
        budget: DataBudget,
        streams: Int,
        ping: OkHttpClient,
        downloadMbps: Double?,
        onProgress: (SpeedProgress) -> Unit,
        worker: (Phase, AtomicLong, AtomicInteger) -> Unit
    ): PhaseOut = coroutineScope {
        val phase = Phase()
        val total = AtomicLong(0L)
        val misses = AtomicInteger(0)
        val samples = ArrayList<ByteSample>()

        val workers = List(streams) {
            launch(Dispatchers.IO) { worker(phase, total, misses) }
        }
        val probe = async(Dispatchers.IO) { loadedProbe(ping, phase) }

        val startNs = System.nanoTime()
        samples.add(ByteSample(0L, 0L))
        try {
            while (true) {
                delay(SAMPLE_MS)
                val t = System.nanoTime() - startNs
                samples.add(ByteSample(t, total.get()))
                onProgress(
                    SpeedProgress(
                        stage = stage,
                        liveMbps = liveMbps(samples),
                        usedBytes = downBudget.usedBytes + upBudget.usedBytes,
                        downloadMbps = downloadMbps
                    )
                )
                if (t >= seconds * 1_000_000_000L) break
                if (budget.isExhausted()) break
                if (workers.all { it.isCompleted }) break
            }
        } finally {
            phase.cancelAll()
        }

        PhaseOut(
            window = SpeedMath.window(samples, WARMUP_NS),
            loaded = probe.await(),
            bytes = total.get()
        )
    }

    /** Speed over roughly the last second, for the live number. */
    private fun liveMbps(samples: List<ByteSample>): Double? {
        if (samples.size < 2) return null
        val last = samples.last()
        var i = samples.size - 2
        while (i > 0 && last.timeNs - samples[i].timeNs < 1_000_000_000L) i--
        val a = samples[i]
        val dt = last.timeNs - a.timeNs
        return if (dt < 500_000_000L) null else SpeedMath.mbps(last.bytes - a.bytes, dt)
    }

    private fun downloadLoop(
        client: OkHttpClient,
        phase: Phase,
        total: AtomicLong,
        failures: AtomicInteger,
        plan: DownloadPlan
    ) {
        val buf = ByteArray(64 * 1024)
        var misses = 0
        var first = true
        while (!phase.stop.get() && !downBudget.isExhausted() && misses < 3) {
            // Gentle start: a small first piece, then full-size pieces, so a
            // server that throttles big requests is not hammered at once.
            val want = if (first) FIRST_CHUNK else DOWN_CHUNK
            first = false
            val size = downBudget.nextChunk(want)
            if (size <= 0L) return
            val (sourceIndex, source) = plan.current()
            val call = client.newCall(DownloadSources.request(source, size))
            track(phase, call)
            var got = 0L
            try {
                call.execute().use { resp ->
                    val stream = resp.body?.byteStream()
                    if (resp.isSuccessful && stream != null) {
                        while (!phase.stop.get() && !downBudget.isExhausted()) {
                            val n = stream.read(buf)
                            if (n < 0) break
                            got += n.toLong()
                            total.addAndGet(n.toLong())
                            downBudget.consume(n.toLong())
                        }
                    }
                }
            } catch (e: IOException) {
                // Counted below, together with the empty-answer case.
            } finally {
                phase.calls.remove(call)
            }
            plan.record(sourceIndex, got)
            if (got <= 0L && !phase.stop.get() && !downBudget.isExhausted()) {
                // No data from this server (an empty success counts too):
                // move everyone to the next server and try again there.
                misses++
                plan.advanceFrom(sourceIndex)
            }
        }
        if (misses >= 3) failures.incrementAndGet()
    }

    private fun uploadLoop(
        client: OkHttpClient,
        phase: Phase,
        total: AtomicLong,
        failures: AtomicInteger
    ) {
        val block = ByteArray(64 * 1024)
        Random.nextBytes(block)
        var misses = 0
        while (!phase.stop.get() && !upBudget.isExhausted() && misses < 3) {
            val size = upBudget.nextChunk(UP_CHUNK)
            if (size <= 0L) return
            val request = Request.Builder()
                .url(UP_URL)
                .header("Cache-Control", "no-cache")
                .post(CountingBody(size, phase, upBudget, total, block))
                .build()
            val call = client.newCall(request)
            track(phase, call)
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) misses++
                }
            } catch (e: IOException) {
                if (!phase.stop.get()) misses++
            } finally {
                phase.calls.remove(call)
            }
        }
        if (misses >= 3) failures.incrementAndGet()
    }

    /** A request body of random bytes that counts what it hands to the network. */
    private class CountingBody(
        private val size: Long,
        private val phase: Phase,
        private val budget: DataBudget,
        private val total: AtomicLong,
        private val block: ByteArray
    ) : RequestBody() {
        override fun contentType(): MediaType? = "application/octet-stream".toMediaType()

        override fun contentLength(): Long = size

        override fun writeTo(sink: BufferedSink) {
            var left = size
            while (left > 0L) {
                if (phase.stop.get() || budget.isExhausted()) throw IOException("stopped")
                val n = min(left, block.size.toLong()).toInt()
                sink.write(block, 0, n)
                total.addAndGet(n.toLong())
                budget.consume(n.toLong())
                left -= n
            }
        }
    }

    companion object {
        // Cloudflare's public speed-test and connectivity-check endpoints.
        // Download servers (primary + fallbacks) live in DownloadSources.
        val UP_URL: String get() = com.speedplus.app.core.network.Endpoints.up
        val PING_URL: String get() = com.speedplus.app.core.network.Endpoints.ping

        private const val DOWN_STREAMS = 4
        private const val UP_STREAMS = 3
        private const val DOWN_CHUNK = 10_000_000L
        private const val FIRST_CHUNK = 1_000_000L
        private const val UP_CHUNK = 2_000_000L
        private const val SAMPLE_MS = 250L
        private const val WARMUP_NS = 1_000_000_000L
        private const val IDLE_SAMPLES = 8
        private const val IDLE_GAP_MS = 120L
        private const val LOADED_GAP_MS = 200L
        private const val MIN_LOADED_SAMPLES = 3
    }
}
