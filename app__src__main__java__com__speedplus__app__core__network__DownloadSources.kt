package com.speedplus.app.core.network

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min
import kotlin.random.Random

/**
 * One public server that can feed a download test.
 *
 * [rangeFile] servers hold one fixed test file, so a piece of it is asked for
 * with a Range header. The primary server instead takes the piece size in the
 * address (`?bytes=`).
 */
data class DownloadSource(
    val name: String,
    val baseUrl: String,
    val rangeFile: Boolean
)

/**
 * The download servers a test may use, best first.
 *
 * The primary is Cloudflare (or the custom server from Settings). It is not
 * trusted on its own: on Ruposh's line the direct (VPN off) path to
 * Cloudflare's download endpoint sometimes sends no data at all while other
 * servers answer fine, so a test must never dead-end on one server. The
 * fallbacks are public speed-test files that were live-checked to answer a
 * Range request with real data.
 */
object DownloadSources {

    /** Small first taste of a server: enough to prove data really flows. */
    const val PROBE_BYTES: Long = 256L * 1024L

    fun list(): List<DownloadSource> {
        val primary = if (Endpoints.custom.isEmpty()) {
            DownloadSource("Cloudflare", Endpoints.down, rangeFile = false)
        } else {
            DownloadSource("Custom server", Endpoints.down, rangeFile = false)
        }
        return listOf(
            primary,
            DownloadSource("OVH", "https://proof.ovh.net/files/100Mb.dat", rangeFile = true),
            DownloadSource(
                "Vultr (Singapore)",
                "https://sgp-ping.vultr.com/vultr.com.100MB.bin",
                rangeFile = true
            )
        )
    }

    /** A request for [size] fresh bytes from [source]. The random part defeats caches. */
    fun request(source: DownloadSource, size: Long): Request {
        val builder = Request.Builder().header("Cache-Control", "no-cache")
        return if (source.rangeFile) {
            builder
                .url(source.baseUrl + "?r=" + Random.nextLong(Long.MAX_VALUE))
                .header("Range", "bytes=0-" + (size - 1L))
                .build()
        } else {
            builder
                .url(source.baseUrl + "?bytes=" + size + "&r=" + Random.nextLong(Long.MAX_VALUE))
                .build()
        }
    }

    /**
     * Tries each server in order with one small download and returns a plan
     * starting at the first server that really sent data, or null when no
     * server sent anything. Probe bytes count against [budget] like any
     * other test data. Blocking: call on an IO thread only.
     */
    fun choose(budget: DataBudget, cancelled: () -> Boolean = { false }): DownloadPlan? {
        val sources = list()
        val plan = DownloadPlan(sources)
        // Short timeouts: a blocked server must not hold the test hostage.
        val client = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
        try {
            for ((index, source) in sources.withIndex()) {
                if (cancelled() || budget.isExhausted()) return null
                val got = probe(client, source, budget)
                if (got > 0L) {
                    plan.startAt(index)
                    plan.record(index, got)
                    return plan
                }
            }
            return null
        } finally {
            client.connectionPool.evictAll()
        }
    }

    /** Downloads up to [PROBE_BYTES] from [source]; returns how many bytes arrived. */
    private fun probe(client: OkHttpClient, source: DownloadSource, budget: DataBudget): Long {
        val size = min(PROBE_BYTES, budget.remaining())
        if (size <= 0L) return 0L
        var got = 0L
        try {
            client.newCall(request(source, size)).execute().use { resp ->
                val stream = resp.body?.byteStream()
                if (!resp.isSuccessful || stream == null) return 0L
                val buf = ByteArray(32 * 1024)
                while (got < size) {
                    val n = stream.read(buf, 0, min(buf.size.toLong(), size - got).toInt())
                    if (n < 0) break
                    got += n.toLong()
                }
            }
        } catch (e: IOException) {
            // A failed probe just means: try the next server.
        }
        if (got > 0L) budget.consume(got)
        return got
    }
}

/**
 * Which download server a running test is using, shared by its workers.
 *
 * Workers all start on the probed server. If that server stops sending data
 * mid-test, the first worker to notice moves everyone to the next server;
 * the move is forward-only and happens at most once per server, so failures
 * cannot loop or skip a fallback.
 */
class DownloadPlan(private val sources: List<DownloadSource>) {

    private val index = AtomicInteger(0)
    private val bytesPerSource = Array(sources.size) { AtomicLong(0L) }

    fun startAt(i: Int) {
        index.set(i)
    }

    /** The server to use now, with its position so a failure can advance from it. */
    fun current(): Pair<Int, DownloadSource> {
        val i = index.get()
        return i to sources[i]
    }

    /** Moves to the next server, but only if [from] is still the current one. */
    fun advanceFrom(from: Int) {
        if (from < sources.lastIndex) {
            index.compareAndSet(from, from + 1)
        }
    }

    fun record(i: Int, bytes: Long) {
        if (bytes > 0L) bytesPerSource[i].addAndGet(bytes)
    }

    /** Names of the servers that really sent data, e.g. "Cloudflare" or "OVH + Vultr (Singapore)". */
    fun usedNames(): String {
        val used = sources.indices
            .filter { bytesPerSource[it].get() > 0L }
            .map { sources[it].name }
        return if (used.isEmpty()) sources[index.get()].name else used.joinToString(" + ")
    }

    /** Every server that was available to try, for an honest error message. */
    fun allNames(): String = sources.joinToString(", ") { it.name }
}
