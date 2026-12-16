package com.speedplus.app.core.modes

import com.speedplus.app.core.network.ByteSample
import com.speedplus.app.core.network.LatencyMath
import com.speedplus.app.core.network.SpeedMath
import java.util.Locale
import kotlin.math.sqrt

// ------------------------------------------------------------------ gaming

/**
 * Cut-offs for judging a latency session for one kind of game.
 * These are practical defaults chosen for this app. They are NOT official
 * requirements of any game, and they are measured to Cloudflare, not to a game server.
 */
data class GamingProfile(
    val id: String,
    val name: String,
    val goodMedianMs: Double,
    val goodP95Ms: Double,
    val goodJitterMs: Double,
    val goodFailurePct: Double,
    val playableMedianMs: Double,
    val playableP95Ms: Double,
    val playableJitterMs: Double,
    val playableFailurePct: Double
)

object GamingProfiles {
    val FAST_SHOOTER = GamingProfile(
        id = "shooter",
        name = "Fast-paced shooter (PUBG Mobile-style)",
        goodMedianMs = 50.0,
        goodP95Ms = 100.0,
        goodJitterMs = 10.0,
        goodFailurePct = 2.0,
        playableMedianMs = 100.0,
        playableP95Ms = 200.0,
        playableJitterMs = 25.0,
        playableFailurePct = 5.0
    )
    val CASUAL = GamingProfile(
        id = "casual",
        name = "Casual or turn-based",
        goodMedianMs = 100.0,
        goodP95Ms = 200.0,
        goodJitterMs = 25.0,
        goodFailurePct = 5.0,
        playableMedianMs = 200.0,
        playableP95Ms = 400.0,
        playableJitterMs = 60.0,
        playableFailurePct = 10.0
    )
    val all: List<GamingProfile> = listOf(FAST_SHOOTER, CASUAL)
}

enum class Readiness(val label: String) {
    GOOD("Good for this game type"),
    PLAYABLE("Playable, expect some lag"),
    RISKY("Likely to lag"),
    UNKNOWN("Collecting data")
}

data class GamingStats(
    val sent: Int,
    val received: Int,
    val medianMs: Double?,
    val p95Ms: Double?,
    val maxMs: Double?,
    val jitterMs: Double?,
    val failurePct: Double,
    val spikes: Int
)

object GamingMath {
    /** Fewer samples than this are not judged. */
    const val MIN_SAMPLES = 10

    /** A reply slower than this counts as a spike. */
    const val SPIKE_MS = 150.0

    /** A null sample means that request failed. */
    fun stats(samples: List<Double?>): GamingStats {
        val base = LatencyMath.compute(samples)
        val ok = samples.filterNotNull()
        return GamingStats(
            sent = base.sent,
            received = base.received,
            medianMs = base.medianMs,
            p95Ms = if (ok.isEmpty()) null else SpeedMath.percentile(ok, 0.95),
            maxMs = base.maxMs,
            jitterMs = base.jitterMs,
            failurePct = base.failureRate * 100.0,
            spikes = ok.count { it >= SPIKE_MS }
        )
    }

    fun readiness(s: GamingStats, p: GamingProfile): Readiness {
        if (s.sent < MIN_SAMPLES) return Readiness.UNKNOWN
        val median = s.medianMs ?: return Readiness.RISKY
        val p95 = s.p95Ms ?: median
        val jitter = s.jitterMs ?: 0.0
        return when {
            s.failurePct <= p.goodFailurePct && median <= p.goodMedianMs &&
                p95 <= p.goodP95Ms && jitter <= p.goodJitterMs -> Readiness.GOOD
            s.failurePct <= p.playableFailurePct && median <= p.playableMedianMs &&
                p95 <= p.playableP95Ms && jitter <= p.playableJitterMs -> Readiness.PLAYABLE
            else -> Readiness.RISKY
        }
    }

    /** Which "good" limits were missed, in plain words. Empty when nothing was missed. */
    fun reasons(s: GamingStats, p: GamingProfile): List<String> {
        if (s.sent < MIN_SAMPLES) return emptyList()
        val out = ArrayList<String>()
        val median = s.medianMs
        if (median == null) {
            out.add("No request was answered.")
            return out
        }
        if (median > p.goodMedianMs) {
            out.add("Median ${f0(median)} ms (aim for ${f0(p.goodMedianMs)} or less)")
        }
        val p95 = s.p95Ms
        if (p95 != null && p95 > p.goodP95Ms) {
            out.add("Slowest 5% above ${f0(p95)} ms (aim for ${f0(p.goodP95Ms)} or less)")
        }
        val jitter = s.jitterMs
        if (jitter != null && jitter > p.goodJitterMs) {
            out.add("Jitter ${f1(jitter)} ms (aim for ${f0(p.goodJitterMs)} or less)")
        }
        if (s.failurePct > p.goodFailurePct) {
            out.add("${f0(s.failurePct)}% of requests failed (aim for ${f0(p.goodFailurePct)}% or less)")
        }
        return out
    }

    private fun f0(v: Double): String = String.format(Locale.US, "%.0f", v)
    private fun f1(v: Double): String = String.format(Locale.US, "%.1f", v)
}

// --------------------------------------------------------------- streaming

data class StreamTarget(val id: String, val label: String, val mbps: Double)

/** Typical video bitrates. Real services differ, so these are rough guides only. */
object StreamTargets {
    val HD = StreamTarget("hd", "HD 720p", 5.0)
    val FULL_HD = StreamTarget("fhd", "Full HD 1080p", 8.0)
    val UHD = StreamTarget("uhd", "4K", 25.0)
    val all: List<StreamTarget> = listOf(HD, FULL_HD, UHD)
}

enum class BufferRisk(val label: String) {
    LOW("Low buffering risk"),
    MEDIUM("Some buffering risk"),
    HIGH("High buffering risk"),
    UNKNOWN("Test too short to judge")
}

data class Playback(val stalls: Int, val stalledSeconds: Double)

data class StreamStats(
    val seconds: Int,
    val avgMbps: Double,
    val minMbps: Double,
    val p10Mbps: Double,
    val variationPct: Double?,
    val secondsBelowTarget: Int,
    val sim: Playback
)

object StreamMath {
    const val SLICE_NS = 1_000_000_000L
    const val WARMUP_NS = 1_000_000_000L

    /** Fewer one-second readings than this are not judged. */
    const val MIN_SLICES = 5

    /**
     * Speed of every full second after the warm-up, in Mbps.
     * A last piece shorter than a second is dropped.
     */
    fun slices(samples: List<ByteSample>, warmupNs: Long = WARMUP_NS): List<Double> {
        val start = samples.firstOrNull { it.timeNs >= warmupNs } ?: return emptyList()
        val out = ArrayList<Double>()
        var prev = start
        for (s in samples) {
            if (s.timeNs <= start.timeNs) continue
            if (s.timeNs - prev.timeNs >= SLICE_NS) {
                out.add(SpeedMath.mbps(s.bytes - prev.bytes, s.timeNs - prev.timeNs))
                prev = s
            }
        }
        return out
    }

    /**
     * A simple model of a video player fed by the measured speeds.
     * Each second the buffer gains (speed / video bitrate) seconds of video and,
     * while playing, loses one. Playback starts at [startupSec] of buffer and, after
     * running dry, resumes at [resumeSec]. This is a simulation from real
     * measurements, not a measurement of any streaming service.
     */
    fun simulate(
        slices: List<Double>,
        targetMbps: Double,
        startupSec: Double = 4.0,
        resumeSec: Double = 2.0
    ): Playback {
        if (targetMbps <= 0.0) return Playback(0, 0.0)
        var buffer = 0.0
        var playing = false
        var started = false
        var stalls = 0
        var stalled = 0.0
        for (rate in slices) {
            buffer += rate / targetMbps
            if (!playing) {
                val need = if (started) resumeSec else startupSec
                if (buffer >= need) {
                    playing = true
                    started = true
                } else if (started) {
                    stalled += 1.0
                }
            } else {
                buffer -= 1.0
                if (buffer <= 0.0) {
                    buffer = 0.0
                    playing = false
                    stalls++
                }
            }
        }
        return Playback(stalls, stalled)
    }

    /** Null when there are too few readings. */
    fun stats(slices: List<Double>, target: StreamTarget): StreamStats? {
        if (slices.size < MIN_SLICES) return null
        val mean = slices.average()
        var sumSq = 0.0
        for (r in slices) sumSq += (r - mean) * (r - mean)
        val std = sqrt(sumSq / slices.size)
        return StreamStats(
            seconds = slices.size,
            avgMbps = mean,
            minMbps = slices.min(),
            p10Mbps = SpeedMath.percentile(slices, 0.1),
            variationPct = if (mean > 0.0) std / mean * 100.0 else null,
            secondsBelowTarget = slices.count { it < target.mbps },
            sim = simulate(slices, target.mbps)
        )
    }

    fun risk(stats: StreamStats?, target: StreamTarget): BufferRisk {
        if (stats == null) return BufferRisk.UNKNOWN
        return when {
            stats.avgMbps < target.mbps || stats.sim.stalls >= 2 -> BufferRisk.HIGH
            stats.sim.stalls == 0 && stats.p10Mbps >= target.mbps &&
                stats.avgMbps >= target.mbps * 1.3 -> BufferRisk.LOW
            else -> BufferRisk.MEDIUM
        }
    }
}
