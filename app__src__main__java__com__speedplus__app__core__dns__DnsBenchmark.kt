package com.speedplus.app.core.dns

import com.speedplus.app.core.network.LatencyMath
import com.speedplus.app.core.network.LatencyStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.random.Random

enum class DnsTransport(val label: String) {
    UDP("Plain DNS (UDP 53)"),
    DOT("DNS-over-TLS (what Android Private DNS uses)"),
    DOH("DNS-over-HTTPS")
}

data class DnsProvider(
    val id: String,
    val name: String,
    val ip: String,
    val dotHost: String,
    val dohUrl: String
)

/**
 * One measured line in the results: one resolver reached in one way.
 * [host] is the DNS-over-TLS hostname (the value Android's Private DNS setting takes).
 * providerId is null for the DNS servers the current network hands out.
 */
data class DnsRowResult(
    val label: String,
    val providerId: String?,
    val transport: DnsTransport,
    val target: String,
    val host: String?,
    val firstMs: Double?,
    val stats: LatencyStats
) {
    val medianMs: Double? get() = stats.medianMs
}

/** Something one DNS query can be sent through, reusing its connection between queries. */
interface QuerySession : Closeable {
    /** Opens the connection if the transport needs one. */
    fun open(): Boolean

    /** Time in ms until a successful answer, or null on any failure. */
    fun query(name: String): Double?
}

/**
 * Compares DNS resolvers with the same method for each:
 *  - one warm-up query (opens the connection; its time is reported as "first query"),
 *  - then [sampleCount] queries for popular domains, on the same connection.
 * Popular domains are normally cached by the resolver, so this measures how fast
 * and how close the resolver is, not how fast it resolves rare names.
 * DNS speed is not download speed: it only affects the moment a connection starts.
 */
class DnsBenchmark(
    private val domains: List<String> = DEFAULT_DOMAINS,
    private val sampleCount: Int = 8
) {

    private class Plan(
        val label: String,
        val providerId: String?,
        val transport: DnsTransport,
        val target: String,
        val host: String?,
        val make: () -> QuerySession
    )

    suspend fun run(
        systemServers: List<String>,
        privateDnsHost: String? = null,
        onProgress: (done: Int, total: Int, label: String, rows: List<DnsRowResult>) -> Unit
    ): List<DnsRowResult> = withContext(Dispatchers.IO) {
        val plans = ArrayList<Plan>()
        for (ip in systemServers.filter { isIpv4(it) }.take(2)) {
            plans.add(Plan("Network DNS", null, DnsTransport.UDP, ip, null) { UdpSession(ip, UDP_TIMEOUT_MS) })
        }
        // Measure the person's own Private DNS too (e.g. dns.adguard.com),
        // otherwise it can never be the baseline and advice is always
        // "no baseline" for anyone not on Cloudflare/Google/Quad9.
        val ownHost = privateDnsHost?.trim()?.lowercase()
        if (!ownHost.isNullOrEmpty() &&
            PROVIDERS.none { it.dotHost.equals(ownHost, ignoreCase = true) }
        ) {
            plans.add(
                Plan("Your Private DNS", "private", DnsTransport.DOT, ownHost, ownHost) {
                    DotSession(ownHost, ownHost, TCP_TIMEOUT_MS)
                }
            )
        }
        for (p in PROVIDERS) {
            plans.add(Plan(p.name, p.id, DnsTransport.UDP, p.ip, null) { UdpSession(p.ip, UDP_TIMEOUT_MS) })
            plans.add(Plan(p.name, p.id, DnsTransport.DOT, p.ip, p.dotHost) { DotSession(p.ip, p.dotHost, TCP_TIMEOUT_MS) })
            plans.add(Plan(p.name, p.id, DnsTransport.DOH, p.ip, null) { DohSession(p.dohUrl, p.ip, TCP_TIMEOUT_MS.toLong()) })
        }

        val rows = ArrayList<DnsRowResult>()
        onProgress(0, plans.size, plans.first().label, rows.toList())
        for ((index, plan) in plans.withIndex()) {
            currentCoroutineContext().ensureActive()
            rows.add(measure(plan))
            val next = plans.getOrNull(index + 1)
            onProgress(index + 1, plans.size, next?.label ?: "Done", rows.toList())
        }
        rows.toList()
    }

    private suspend fun measure(plan: Plan): DnsRowResult {
        val session = plan.make()
        try {
            val t0 = System.nanoTime()
            var first: Double? = null
            if (session.open() && session.query(WARMUP_DOMAIN) != null) {
                first = (System.nanoTime() - t0) / 1_000_000.0
            }

            val samples = ArrayList<Double?>()
            if (first == null) {
                samples.add(null)
            } else {
                var consecutiveFailures = 0
                for (i in 0 until sampleCount) {
                    currentCoroutineContext().ensureActive()
                    val ms = session.query(domains[i % domains.size])
                    samples.add(ms)
                    consecutiveFailures = if (ms == null) consecutiveFailures + 1 else 0
                    if (consecutiveFailures >= 3) break
                }
            }
            return DnsRowResult(
                label = plan.label,
                providerId = plan.providerId,
                transport = plan.transport,
                target = plan.target,
                host = plan.host,
                firstMs = first,
                stats = LatencyMath.compute(samples)
            )
        } finally {
            try {
                session.close()
            } catch (e: IOException) {
                // nothing useful to do if closing fails
            }
        }
    }

    // ------------------------------------------------------------- transports

    private class UdpSession(private val ip: String, timeoutMs: Int) : QuerySession {
        private val socket = DatagramSocket().apply { soTimeout = timeoutMs }
        private val address: InetAddress = InetAddress.getByName(ip)

        override fun open(): Boolean = true

        override fun query(name: String): Double? {
            val id = Random.nextInt(0x10000)
            val packet = DnsPacket.buildQuery(name, id) ?: return null
            val buf = ByteArray(1500)
            val t0 = System.nanoTime()
            try {
                socket.send(DatagramPacket(packet, packet.size, address, 53))
                for (attempt in 0 until 4) {
                    val reply = DatagramPacket(buf, buf.size)
                    socket.receive(reply)
                    val parsed = DnsPacket.parseReply(buf, reply.length)
                    if (parsed != null && parsed.id == id) {
                        val ms = (System.nanoTime() - t0) / 1_000_000.0
                        return if (parsed.rcode == 0 && parsed.answers > 0) ms else null
                    }
                }
                return null
            } catch (e: IOException) {
                return null
            }
        }

        override fun close() {
            socket.close()
        }
    }

    private class DotSession(
        private val ip: String,
        private val host: String,
        private val timeoutMs: Int
    ) : QuerySession {
        private var socket: SSLSocket? = null
        private var input: DataInputStream? = null
        private var output: DataOutputStream? = null

        override fun open(): Boolean {
            val raw = Socket()
            try {
                raw.connect(InetSocketAddress(InetAddress.getByName(ip), 853), timeoutMs)
                raw.soTimeout = timeoutMs
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                // Layering on a socket we connected to the IP ourselves means no
                // system DNS lookup is involved; the hostname is used for SNI and
                // certificate checking.
                val ssl = factory.createSocket(raw, host, 853, true) as SSLSocket
                ssl.soTimeout = timeoutMs
                ssl.startHandshake()
                val verified = HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)
                if (!verified) {
                    ssl.close()
                    return false
                }
                socket = ssl
                input = DataInputStream(BufferedInputStream(ssl.inputStream))
                output = DataOutputStream(BufferedOutputStream(ssl.outputStream))
                return true
            } catch (e: IOException) {
                try {
                    raw.close()
                } catch (ignored: IOException) {
                    // already failing
                }
                return false
            }
        }

        override fun query(name: String): Double? {
            val inp = input ?: return null
            val out = output ?: return null
            val id = Random.nextInt(0x10000)
            val packet = DnsPacket.buildQuery(name, id) ?: return null
            val t0 = System.nanoTime()
            try {
                // DNS over TLS uses the TCP framing: a 2-byte length before the message.
                out.writeShort(packet.size)
                out.write(packet)
                out.flush()
                val length = inp.readUnsignedShort()
                if (length < 12 || length > 4096) return null
                val reply = ByteArray(length)
                inp.readFully(reply)
                val ms = (System.nanoTime() - t0) / 1_000_000.0
                val parsed = DnsPacket.parseReply(reply, length)
                return if (parsed != null && parsed.id == id && parsed.rcode == 0 && parsed.answers > 0) ms else null
            } catch (e: IOException) {
                return null
            }
        }

        override fun close() {
            socket?.close()
        }
    }

    private class DohSession(
        private val url: String,
        ip: String,
        timeoutMs: Long
    ) : QuerySession {
        private val address: InetAddress = InetAddress.getByName(ip)

        // The hostname in the URL is always mapped to the resolver's IP, so the
        // measurement does not depend on the phone's own DNS.
        private val client: OkHttpClient = OkHttpClient.Builder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = listOf(address)
            })
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs * 2, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .build()

        override fun open(): Boolean = true

        override fun query(name: String): Double? {
            // RFC 8484 recommends ID 0 so identical queries can be cached.
            val packet = DnsPacket.buildQuery(name, 0) ?: return null
            val request = Request.Builder()
                .url(url + "?dns=" + DnsPacket.base64Url(packet))
                .header("Accept", "application/dns-message")
                .build()
            val t0 = System.nanoTime()
            return try {
                client.newCall(request).execute().use { resp ->
                    val body = resp.body?.bytes()
                    val ms = (System.nanoTime() - t0) / 1_000_000.0
                    if (!resp.isSuccessful || body == null) {
                        null
                    } else {
                        val parsed = DnsPacket.parseReply(body, body.size)
                        if (parsed != null && parsed.rcode == 0 && parsed.answers > 0) ms else null
                    }
                }
            } catch (e: IOException) {
                null
            }
        }

        override fun close() {
            client.dispatcher.cancelAll()
            client.connectionPool.evictAll()
        }
    }

    companion object {
        const val WARMUP_DOMAIN = "example.com"
        private const val UDP_TIMEOUT_MS = 2000
        private const val TCP_TIMEOUT_MS = 3000

        val DEFAULT_DOMAINS = listOf(
            "google.com", "wikipedia.org", "cloudflare.com", "youtube.com",
            "amazon.com", "facebook.com", "netflix.com", "microsoft.com"
        )

        val PROVIDERS = listOf(
            DnsProvider("cloudflare", "Cloudflare", "1.1.1.1", "one.one.one.one", "https://cloudflare-dns.com/dns-query"),
            DnsProvider("google", "Google", "8.8.8.8", "dns.google", "https://dns.google/dns-query"),
            DnsProvider("quad9", "Quad9", "9.9.9.9", "dns.quad9.net", "https://dns.quad9.net/dns-query")
        )

        fun isIpv4(s: String): Boolean {
            val parts = s.split('.')
            if (parts.size != 4) return false
            return parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }
        }
    }
}
