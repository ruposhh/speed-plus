package com.speedplus.app.core.modes

import com.speedplus.app.core.network.ByteSample
import com.speedplus.app.core.network.DataBudget
import com.speedplus.app.core.network.DownloadPlan
import com.speedplus.app.core.network.DownloadSources
import com.speedplus.app.core.network.SpeedMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** An error whose message is meant to be shown to the person as it is. */
class StreamTestException(message: String) : Exception(message)

/**
 * One small HTTPS request at a time on a kept-alive connection.
 * The time is from sending the request to receiving the answer headers
 * (HTTP time, not ICMP ping). Returns null when the request failed.
 */
class LivePinger(private val url: String = PING_URL) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(1, 30, TimeUnit.SECONDS))
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(4, TimeUnit.SECONDS)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun ping(): Double? {
        val request = Request.Builder()
            .url(url)
            .header("Cache-Control", "no-cache")
            .build()
        val t0 = System.nanoTime()
        return try {
            client.newCall(request).awaitResp().use { resp ->
                if (resp.code == 204) (System.nanoTime() - t0) / 1_000_000.0 else null
            }
        } catch (e: IOException) {
            null
        }
    }

    fun close() {
        // Called from the screen (main thread), so close sockets on another thread.
        Thread { client.connectionPool.evictAll() }.start()
        client.dispatcher.executorService.shutdown()
    }

    companion object {
        val PING_URL: String get() = com.speedplus.app.core.network.Endpoints.ping
    }
}

private suspend fun Call.awaitResp(): Response =
    suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { this@awaitResp.cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }
        })
    }

data class StreamRun(
    val samples: List<ByteSample>,
    val usedBytes: Long,
    /** Which download server really sent the data, e.g. "Cloudflare" or "OVH". */
    val server: String = "Cloudflare"
)

/**
 * Pulls fresh, never-cached data over two HTTP/1.1 connections for a short
 * time and records the bytes every 250 ms. Cloudflare is tried first; if it
 * sends no data on this network, a fallback server is used instead (see
 * DownloadSources) and the result names the server that answered.
 * The one-second readings come from StreamMath.slices. The download stops at
 * the time limit or at the data limit, whichever comes first.
 */
class StreamTester(
    private val seconds: Int = 12,
    private val maxBytes: Long = 80_000_000L
) {

    suspend fun run(
        onProgress: (liveMbps: Double?, usedBytes: Long, elapsedSec: Double) -> Unit
    ): StreamRun = withContext(Dispatchers.IO) {
        val client = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(4, 30, TimeUnit.SECONDS))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
        val budget = DataBudget(maxBytes)
        // Prove a download server really sends data before the timed run,
        // so a blocked primary falls back instead of failing.
        val job = currentCoroutineContext()[Job]
        val chosen = DownloadSources.choose(budget) { job?.isActive != true }
        currentCoroutineContext().ensureActive()
        val plan = chosen ?: throw StreamTestException(
            "No download test server sent data. Tried " +
                DownloadSources.list().joinToString(", ") { it.name } +
                ". They may be blocked on this network."
        )
        val total = AtomicLong(0L)
        val stop = AtomicBoolean(false)
        val calls = ConcurrentLinkedQueue<Call>()
        val samples = ArrayList<ByteSample>()

        try {
            coroutineScope {
                val workers = List(STREAMS) {
                    launch(Dispatchers.IO) { download(client, stop, calls, budget, total, plan) }
                }
                val startNs = System.nanoTime()
                samples.add(ByteSample(0L, 0L))
                try {
                    while (true) {
                        delay(SAMPLE_MS)
                        val t = System.nanoTime() - startNs
                        samples.add(ByteSample(t, total.get()))
                        onProgress(live(samples), budget.usedBytes, t / 1_000_000_000.0)
                        if (t >= seconds * 1_000_000_000L) break
                        if (budget.isExhausted()) break
                        if (workers.all { it.isCompleted }) break
                    }
                } finally {
                    stop.set(true)
                    for (c in calls) c.cancel()
                }
            }
        } finally {
            client.connectionPool.evictAll()
        }

        if (total.get() <= 0L) {
            throw StreamTestException(
                "The download test servers stopped sending data. Tried " +
                    plan.allNames() + ". They may be blocked on this network."
            )
        }
        StreamRun(samples.toList(), budget.usedBytes, plan.usedNames())
    }

    /** Speed over roughly the last second, for the live number. */
    private fun live(samples: List<ByteSample>): Double? {
        if (samples.size < 2) return null
        val last = samples.last()
        var i = samples.size - 2
        while (i > 0 && last.timeNs - samples[i].timeNs < 1_000_000_000L) i--
        val a = samples[i]
        val dt = last.timeNs - a.timeNs
        return if (dt < 500_000_000L) null else SpeedMath.mbps(last.bytes - a.bytes, dt)
    }

    private fun download(
        client: OkHttpClient,
        stop: AtomicBoolean,
        calls: ConcurrentLinkedQueue<Call>,
        budget: DataBudget,
        total: AtomicLong,
        plan: DownloadPlan
    ) {
        val buf = ByteArray(64 * 1024)
        var misses = 0
        var first = true
        while (!stop.get() && !budget.isExhausted() && misses < 3) {
            // Gentle start: a small first piece, then full-size pieces, so a
            // server that throttles big requests is not hammered at once.
            val want = if (first) FIRST_CHUNK else CHUNK
            first = false
            val size = budget.nextChunk(want)
            if (size <= 0L) return
            val (sourceIndex, source) = plan.current()
            val call = client.newCall(DownloadSources.request(source, size))
            calls.add(call)
            if (stop.get()) call.cancel()
            var got = 0L
            try {
                call.execute().use { resp ->
                    val stream = resp.body?.byteStream()
                    if (resp.isSuccessful && stream != null) {
                        while (!stop.get() && !budget.isExhausted()) {
                            val n = stream.read(buf)
                            if (n < 0) break
                            got += n.toLong()
                            total.addAndGet(n.toLong())
                            budget.consume(n.toLong())
                        }
                    }
                }
            } catch (e: IOException) {
                // Counted below, together with the empty-answer case.
            } finally {
                calls.remove(call)
            }
            plan.record(sourceIndex, got)
            if (got <= 0L && !stop.get() && !budget.isExhausted()) {
                // No data from this server (an empty success counts too):
                // move everyone to the next server and try again there.
                misses++
                plan.advanceFrom(sourceIndex)
            }
        }
    }

    companion object {
        private const val STREAMS = 2
        private const val CHUNK = 10_000_000L
        private const val FIRST_CHUNK = 1_000_000L
        private const val SAMPLE_MS = 250L
    }
}
