package com.speedplus.app.core.network

import kotlin.math.abs

/**
 * Summary of a series of round-trip samples.
 * A null sample means that request failed (timeout, error, unexpected reply).
 * failureRate is the share of failed requests. It is NOT exact packet loss,
 * because a failed HTTP request can fail for reasons other than a lost packet.
 */
data class LatencyStats(
    val sent: Int,
    val received: Int,
    val minMs: Double?,
    val avgMs: Double?,
    val medianMs: Double?,
    val maxMs: Double?,
    val jitterMs: Double?,
    val failureRate: Double
)

object LatencyMath {
    /**
     * Jitter here is the mean absolute difference between consecutive
     * successful samples. It needs at least two successful samples.
     */
    fun compute(samples: List<Double?>): LatencyStats {
        val ok = samples.filterNotNull()
        val sent = samples.size
        val received = ok.size
        val failureRate = if (sent == 0) 0.0 else (sent - received).toDouble() / sent

        if (ok.isEmpty()) {
            return LatencyStats(sent, 0, null, null, null, null, null, failureRate)
        }

        val sorted = ok.sorted()
        val mid = sorted.size / 2
        val median = if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        }
        val jitter = if (ok.size < 2) {
            null
        } else {
            ok.zipWithNext { a, b -> abs(b - a) }.average()
        }

        return LatencyStats(
            sent = sent,
            received = received,
            minMs = sorted.first(),
            avgMs = ok.average(),
            medianMs = median,
            maxMs = sorted.last(),
            jitterMs = jitter,
            failureRate = failureRate
        )
    }
}

enum class Quality(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    POOR("Poor"),
    UNSTABLE("Unstable")
}

/**
 * Adjustable cut-offs. These are practical defaults chosen for this app,
 * not an industry standard. They only judge latency, jitter and failed
 * requests. Throughput is not part of this rating yet.
 */
data class QualityThresholds(
    val excellentMedianMs: Double = 40.0,
    val excellentJitterMs: Double = 8.0,
    val goodMedianMs: Double = 80.0,
    val goodJitterMs: Double = 15.0,
    val goodMaxFailure: Double = 0.05,
    val fairMedianMs: Double = 150.0,
    val fairJitterMs: Double = 30.0,
    val fairMaxFailure: Double = 0.10,
    val unstableFailureRate: Double = 0.20,
    val unstableJitterMs: Double = 50.0,
    val minReceived: Int = 3
)

object QualityClassifier {
    /** Returns null when there are too few answered requests to judge. */
    fun classify(
        stats: LatencyStats,
        t: QualityThresholds = QualityThresholds()
    ): Quality? {
        if (stats.received < t.minReceived) return null
        val median = stats.medianMs ?: return null
        val jitter = stats.jitterMs ?: 0.0
        val failure = stats.failureRate

        return when {
            failure >= t.unstableFailureRate || jitter >= t.unstableJitterMs ->
                Quality.UNSTABLE
            failure == 0.0 && median <= t.excellentMedianMs && jitter <= t.excellentJitterMs ->
                Quality.EXCELLENT
            failure <= t.goodMaxFailure && median <= t.goodMedianMs && jitter <= t.goodJitterMs ->
                Quality.GOOD
            failure <= t.fairMaxFailure && median <= t.fairMedianMs && jitter <= t.fairJitterMs ->
                Quality.FAIR
            else -> Quality.POOR
        }
    }
}
