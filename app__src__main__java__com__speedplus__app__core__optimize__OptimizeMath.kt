package com.speedplus.app.core.optimize

import com.speedplus.app.core.dns.AdviceKind
import com.speedplus.app.core.dns.DnsAdvice
import com.speedplus.app.core.dns.DnsRowResult
import com.speedplus.app.core.dns.DnsTransport
import com.speedplus.app.core.network.Bufferbloat
import com.speedplus.app.core.network.LatencyResult
import com.speedplus.app.core.network.NetworkSnapshot
import com.speedplus.app.core.network.SpeedMath
import com.speedplus.app.core.network.SpeedResult
import com.speedplus.app.core.network.Transport
import java.util.Locale
import kotlin.math.abs

/** The numbers compared before and after. A null means that value was not measured. */
data class Metrics(
    val medianMs: Double?,
    val jitterMs: Double?,
    val failurePct: Double,
    val downloadMbps: Double?,
    val uploadMbps: Double?,
    val bloatMs: Double?,
    val dnsMs: Double?,
    /** Which download server really sent the data, if speed was tested. */
    val downloadServer: String? = null
)

enum class Verdict { BETTER, SAME, WORSE, UNKNOWN }

data class MetricChange(
    val name: String,
    val unit: String,
    val before: Double?,
    val after: Double?,
    val lowerIsBetter: Boolean,
    val verdict: Verdict
)

enum class Overall(val label: String) {
    IMPROVED("Measurably better"),
    WORSE("Measurably worse"),
    MIXED("Mixed: some better, some worse"),
    NO_CHANGE("No measurable change"),
    INCONCLUSIVE("Not enough data to compare")
}

enum class Severity { INFO, WARN, BAD }

data class Finding(val severity: Severity, val title: String, val detail: String)

/** Adjustable cut-offs for the diagnosis. Practical defaults, not an industry standard. */
data class DiagnoseThresholds(
    val weakWifiDbm: Int = -75,
    val highLatencyMs: Double = 150.0,
    val highJitterMs: Double = 30.0,
    val highFailurePct: Double = 10.0
)

object OptimizeMath {

    /** A DNS row needs at least this many answers to count as a measurement. */
    private const val MIN_DNS_ANSWERS = 5

    /**
     * The DNS the phone uses now, as measured: the Private DNS server if one is set,
     * otherwise the fastest of the network's own DNS servers.
     */
    fun currentDnsMs(
        rows: List<DnsRowResult>,
        privateDnsActive: Boolean,
        privateDnsHost: String?
    ): Double? {
        fun usable(r: DnsRowResult): Boolean =
            r.stats.received >= MIN_DNS_ANSWERS && r.medianMs != null
        return if (privateDnsActive && !privateDnsHost.isNullOrEmpty()) {
            rows.firstOrNull {
                it.transport == DnsTransport.DOT &&
                    it.host.equals(privateDnsHost, ignoreCase = true) &&
                    usable(it)
            }?.medianMs
        } else {
            rows.filter { it.providerId == null && usable(it) }
                .minByOrNull { it.medianMs ?: Double.MAX_VALUE }
                ?.medianMs
        }
    }

    fun metrics(
        latency: LatencyResult,
        rows: List<DnsRowResult>,
        speed: SpeedResult?,
        network: NetworkSnapshot
    ): Metrics = Metrics(
        medianMs = latency.stats.medianMs,
        jitterMs = latency.stats.jitterMs,
        failurePct = latency.stats.failureRate * 100.0,
        downloadMbps = speed?.download?.mbps,
        uploadMbps = speed?.upload?.mbps,
        bloatMs = speed?.bloatMs,
        dnsMs = currentDnsMs(rows, network.privateDnsActive, network.privateDnsHost),
        downloadServer = speed?.downloadServer
    )

    private fun change(
        name: String,
        unit: String,
        before: Double?,
        after: Double?,
        lowerIsBetter: Boolean,
        absMin: Double,
        relMin: Double
    ): MetricChange {
        val verdict = if (before == null || after == null) {
            Verdict.UNKNOWN
        } else {
            val delta = after - before
            val rel = when {
                before != 0.0 -> abs(delta) / abs(before)
                delta != 0.0 -> 1.0
                else -> 0.0
            }
            when {
                abs(delta) < absMin || rel < relMin -> Verdict.SAME
                (delta < 0.0) == lowerIsBetter -> Verdict.BETTER
                else -> Verdict.WORSE
            }
        }
        return MetricChange(name, unit, before, after, lowerIsBetter, verdict)
    }

    /**
     * A change only counts when it is bigger than normal test-to-test noise:
     * both an absolute minimum and a relative minimum must be passed.
     */
    fun compare(before: Metrics, after: Metrics): List<MetricChange> = listOf(
        change("Latency (median)", "ms", before.medianMs, after.medianMs, true, 5.0, 0.15),
        change("Jitter", "ms", before.jitterMs, after.jitterMs, true, 3.0, 0.25),
        change("Failed requests", "%", before.failurePct, after.failurePct, true, 5.0, 0.0),
        change("DNS lookup", "ms", before.dnsMs, after.dnsMs, true, 5.0, 0.20),
        change("Download", "Mbps", before.downloadMbps, after.downloadMbps, false, 2.0, 0.20),
        change("Upload", "Mbps", before.uploadMbps, after.uploadMbps, false, 2.0, 0.20),
        change("Extra delay under load", "ms", before.bloatMs, after.bloatMs, true, 15.0, 0.25)
    )

    fun overall(changes: List<MetricChange>): Overall {
        val known = changes.filter { it.verdict != Verdict.UNKNOWN }
        if (known.isEmpty()) return Overall.INCONCLUSIVE
        val better = known.any { it.verdict == Verdict.BETTER }
        val worse = known.any { it.verdict == Verdict.WORSE }
        return when {
            better && worse -> Overall.MIXED
            better -> Overall.IMPROVED
            worse -> Overall.WORSE
            else -> Overall.NO_CHANGE
        }
    }

    /** Only reports what the measurements and Android's own network info support. */
    fun diagnose(
        network: NetworkSnapshot,
        m: Metrics,
        advice: DnsAdvice,
        t: DiagnoseThresholds = DiagnoseThresholds()
    ): List<Finding> {
        val out = ArrayList<Finding>()

        if (!network.validated) {
            out.add(
                Finding(
                    Severity.WARN,
                    "Android has not verified internet on this network",
                    "A sign-in page (captive portal) or a network without real internet " +
                        "access can cause this."
                )
            )
        }
        if (network.vpnActive) {
            out.add(
                Finding(
                    Severity.INFO,
                    "A VPN is active",
                    "These numbers describe the path through the VPN. The phone's Private DNS " +
                        "setting may not apply while a VPN is on."
                )
            )
        }
        val dbm = network.wifiSignalDbm
        if (network.transport == Transport.WIFI && dbm != null && dbm <= t.weakWifiDbm) {
            out.add(
                Finding(
                    Severity.WARN,
                    "Wi-Fi signal is weak ($dbm dBm)",
                    "Moving closer to the router usually helps more than any setting. " +
                        "An app cannot strengthen a radio signal."
                )
            )
        }
        val median = m.medianMs
        if (median != null && median >= t.highLatencyMs) {
            out.add(
                Finding(
                    Severity.WARN,
                    "High latency",
                    "Median ${f0(median)} ms to Cloudflare. It could be distance, the line or " +
                        "congestion. This test cannot tell which."
                )
            )
        }
        val jitter = m.jitterMs
        if (jitter != null && jitter >= t.highJitterMs) {
            out.add(
                Finding(
                    Severity.WARN,
                    "Latency is unstable",
                    "Jitter is ${f1(jitter)} ms. This is what makes calls and games stutter."
                )
            )
        }
        if (m.failurePct >= t.highFailurePct) {
            out.add(
                Finding(
                    Severity.BAD,
                    "Many test requests failed",
                    "${f0(m.failurePct)}% of the small requests got no answer. That is not exact " +
                        "packet loss, but it points to an unreliable connection."
                )
            )
        }
        val bloat = m.bloatMs
        if (bloat != null) {
            when (SpeedMath.bloatGrade(bloat)) {
                Bufferbloat.HIGH -> out.add(
                    Finding(
                        Severity.WARN,
                        "Delay rises a lot when the line is busy",
                        "About +${f0(bloat)} ms while transferring (bufferbloat). It causes lag " +
                            "when something else uses the connection. A router with smart " +
                            "queue management can reduce it. This app cannot."
                    )
                )
                Bufferbloat.MODERATE -> out.add(
                    Finding(
                        Severity.INFO,
                        "Delay rises moderately when the line is busy",
                        "About +${f0(bloat)} ms while transferring."
                    )
                )
                Bufferbloat.LOW -> Unit
            }
        }
        if (advice.kind == AdviceKind.SWITCH) {
            out.add(
                Finding(
                    Severity.INFO,
                    "A faster encrypted DNS was measured",
                    "See the suggestion below. It shortens DNS lookups only. It does not raise " +
                        "download speed."
                )
            )
        }

        if (out.none { it.severity != Severity.INFO }) {
            out.add(
                0,
                Finding(
                    Severity.INFO,
                    "Nothing wrong found in what was measured",
                    "Latency, jitter and failed requests look healthy for this test."
                )
            )
        }
        return out
    }

    private fun f0(v: Double): String = String.format(Locale.US, "%.0f", v)
    private fun f1(v: Double): String = String.format(Locale.US, "%.1f", v)
}
