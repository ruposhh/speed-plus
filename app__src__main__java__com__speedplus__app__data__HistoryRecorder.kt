package com.speedplus.app.data

import com.speedplus.app.core.modes.BufferRisk
import com.speedplus.app.core.modes.JavRun
import com.speedplus.app.core.modes.GamingProfile
import com.speedplus.app.core.modes.GamingStats
import com.speedplus.app.core.modes.Readiness
import com.speedplus.app.core.modes.StreamStats
import com.speedplus.app.core.modes.StreamTarget
import com.speedplus.app.core.network.SpeedResult
import com.speedplus.app.core.network.Transport
import com.speedplus.app.core.optimize.MetricChange
import com.speedplus.app.core.optimize.Metrics
import com.speedplus.app.core.optimize.Overall
import com.speedplus.app.core.optimize.Verdict
import java.util.Locale

/** Turns finished results into history lines. Only real measured numbers are used. */
object HistoryRecorder {

    private fun now(): Long = System.currentTimeMillis()

    private fun tr(t: Transport): String = when (t) {
        Transport.WIFI -> "Wi-Fi"
        Transport.CELLULAR -> "Mobile data"
        Transport.ETHERNET -> "Ethernet"
        Transport.OTHER -> "Other"
        Transport.NONE -> "No network"
    }

    private fun f0(v: Double): String = String.format(Locale.US, "%.0f", v)
    private fun f1(v: Double): String = String.format(Locale.US, "%.1f", v)

    fun speed(r: SpeedResult, t: Transport): HistoryRecord {
        val down = r.download?.mbps
        val up = r.upload?.mbps
        val lat = r.idle.medianMs
        val parts = ArrayList<String>()
        parts.add("Download " + (down?.let { f1(it) + " Mbps" } ?: "n/a"))
        parts.add("Upload " + (up?.let { f1(it) + " Mbps" } ?: "n/a"))
        parts.add("Latency " + (lat?.let { f0(it) + " ms" } ?: "n/a"))
        r.bloatMs?.let { parts.add("Extra delay under load +" + f0(it) + " ms") }
        return HistoryRecord(0, now(), "speed", tr(t), "Speed test", parts.joinToString("\n"), down, up, lat)
    }

    fun optimize(
        overall: Overall,
        changes: List<MetricChange>,
        after: Metrics,
        t: Transport
    ): HistoryRecord {
        val lines = ArrayList<String>()
        for (c in changes) {
            if (c.verdict == Verdict.UNKNOWN) continue
            val b = c.before ?: continue
            val a = c.after ?: continue
            lines.add(
                c.name + ": " + f1(b) + " to " + f1(a) + " " + c.unit +
                    " (" + c.verdict.name.lowercase(Locale.US) + ")"
            )
        }
        return HistoryRecord(
            0, now(), "optimize", tr(t), "Optimize check: " + overall.label,
            if (lines.isEmpty()) "Nothing could be compared." else lines.joinToString("\n"),
            after.downloadMbps, after.uploadMbps, after.medianMs
        )
    }

    fun gaming(s: GamingStats, p: GamingProfile, r: Readiness, t: Transport): HistoryRecord {
        val parts = ArrayList<String>()
        parts.add(p.name)
        parts.add("Median " + (s.medianMs?.let { f0(it) + " ms" } ?: "n/a"))
        parts.add("Jitter " + (s.jitterMs?.let { f1(it) + " ms" } ?: "n/a"))
        parts.add("Failed requests " + f0(s.failurePct) + "%, spikes " + s.spikes)
        return HistoryRecord(
            0, now(), "gaming", tr(t), "Gaming check: " + r.label,
            parts.joinToString("\n"), null, null, s.medianMs
        )
    }

    fun stream(
        s: StreamStats,
        target: StreamTarget,
        risk: BufferRisk,
        usedBytes: Long,
        t: Transport
    ): HistoryRecord {
        val detail = target.label + "\n" +
            "Average " + f1(s.avgMbps) + " Mbps, lowest second " + f1(s.minMbps) + " Mbps\n" +
            "Simulated pauses " + s.sim.stalls + ", data used " + f1(usedBytes / 1_000_000.0) + " MB"
        return HistoryRecord(
            0, now(), "stream", tr(t), "Streaming check: " + risk.label,
            detail, s.avgMbps, null, null
        )
    }

    /** JAV knock results, fastest first, with the VPN state so on/off runs compare clean. */
    fun jav(run: JavRun, t: Transport): HistoryRecord {
        val lines = ArrayList<String>()
        lines.add(if (run.vpnActive) "VPN was ON for this run." else "VPN was OFF for this run.")
        for (r in run.ranked) {
            val head = r.target.name + " (" + r.target.host + "): "
            lines.add(
                head + when {
                    r.code == null -> "no answer"
                    r.blocked -> "blocked/verify (" + r.code + "), first byte " +
                        (r.ttfbMs?.let { f0(it) + " ms" } ?: "n/a")
                    else -> "first byte " + (r.ttfbMs?.let { f0(it) + " ms" } ?: "n/a") +
                        " (" + r.code + ")"
                }
            )
        }
        return HistoryRecord(
            0, now(), "jav", tr(t),
            "JAV check (VPN " + (if (run.vpnActive) "on" else "off") + ")",
            lines.joinToString("\n"),
            null, null, run.fastest?.ttfbMs
        )
    }
}
