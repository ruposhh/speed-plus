package com.speedplus.app.core.network

import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Total bytes received so far. [timeNs] is monotonic time since the phase began. */
data class ByteSample(val timeNs: Long, val bytes: Long)

/**
 * The steady part of a transfer (after the warm-up).
 * [lowMbps] and [highMbps] are the 10th and 90th percentile of half-second
 * slices, so they show how much the speed moved. [variationPct] is the
 * standard deviation of those slices as a share of the average.
 */
data class SpeedWindow(
    val mbps: Double,
    val lowMbps: Double,
    val highMbps: Double,
    val variationPct: Double?,
    val seconds: Double
)

enum class Bufferbloat(val label: String) {
    LOW("Low"),
    MODERATE("Moderate"),
    HIGH("High")
}

/** How much a test may transfer. The biggest preset stays far below hundreds of MB. */
enum class SpeedPreset(
    val label: String,
    val maxMb: Int,
    val downloadSeconds: Int,
    val uploadSeconds: Int
) {
    LIGHT("Light", 40, 6, 4),
    STANDARD("Standard", 100, 8, 6),
    THOROUGH("Thorough", 160, 12, 8);

    val maxBytes: Long get() = maxMb * 1_000_000L
}

/** Counts bytes against a limit so a test can never run away with your data. */
class DataBudget(private val limitBytes: Long) {
    private val used = AtomicLong(0L)

    val usedBytes: Long get() = used.get()

    fun consume(bytes: Long) {
        if (bytes > 0L) used.addAndGet(bytes)
    }

    fun remaining(): Long = max(0L, limitBytes - used.get())

    fun isExhausted(): Boolean = used.get() >= limitBytes

    /** The largest piece (up to [want]) that still fits in what is left. */
    fun nextChunk(want: Long): Long = min(want, remaining())
}

object SpeedMath {
    /** A reading needs at least this much steady time, otherwise no number is shown. */
    const val MIN_WINDOW_NS = 1_000_000_000L
    private const val SLICE_NS = 500_000_000L

    /** Megabits per second (1 Mbps = 1,000,000 bits/s). */
    fun mbps(bytes: Long, nanos: Long): Double =
        if (nanos <= 0L) 0.0 else bytes * 8.0 / (nanos / 1_000_000_000.0) / 1_000_000.0

    /**
     * Speed over the part of [samples] that begins at [warmupNs].
     * Returns null when the steady part is shorter than one second.
     */
    fun window(samples: List<ByteSample>, warmupNs: Long): SpeedWindow? {
        if (samples.size < 2) return null
        val begin = samples.indexOfFirst { it.timeNs >= warmupNs }
        if (begin < 0) return null
        val used = samples.subList(begin, samples.size)
        if (used.size < 2) return null

        val first = used.first()
        val last = used.last()
        val span = last.timeNs - first.timeNs
        if (span < MIN_WINDOW_NS) return null
        val overall = mbps(last.bytes - first.bytes, span)

        val rates = ArrayList<Double>()
        var sliceStart = first
        for (s in used) {
            if (s.timeNs - sliceStart.timeNs >= SLICE_NS) {
                rates.add(mbps(s.bytes - sliceStart.bytes, s.timeNs - sliceStart.timeNs))
                sliceStart = s
            }
        }

        if (rates.size < 2) {
            return SpeedWindow(overall, overall, overall, null, span / 1_000_000_000.0)
        }
        val mean = rates.average()
        var sumSq = 0.0
        for (r in rates) sumSq += (r - mean) * (r - mean)
        val std = sqrt(sumSq / rates.size)
        val variation = if (mean > 0.0) std / mean * 100.0 else null

        return SpeedWindow(
            mbps = overall,
            lowMbps = percentile(rates, 0.1),
            highMbps = percentile(rates, 0.9),
            variationPct = variation,
            seconds = span / 1_000_000_000.0
        )
    }

    /** Percentile with straight-line interpolation. [p] is between 0 and 1. */
    fun percentile(values: List<Double>, p: Double): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        if (sorted.size == 1) return sorted[0]
        val pos = p.coerceIn(0.0, 1.0) * (sorted.size - 1)
        val lo = pos.toInt()
        val hi = min(lo + 1, sorted.size - 1)
        val frac = pos - lo
        return sorted[lo] + (sorted[hi] - sorted[lo]) * frac
    }

    /** Extra delay while the line is busy: the worst loaded latency minus the idle latency. */
    fun bloatMs(idleMs: Double?, loadedMs: List<Double?>): Double? {
        if (idleMs == null) return null
        val worst = loadedMs.filterNotNull().maxOrNull() ?: return null
        return max(0.0, worst - idleMs)
    }

    fun bloatGrade(ms: Double): Bufferbloat = when {
        ms < 30.0 -> Bufferbloat.LOW
        ms < 100.0 -> Bufferbloat.MODERATE
        else -> Bufferbloat.HIGH
    }
}
