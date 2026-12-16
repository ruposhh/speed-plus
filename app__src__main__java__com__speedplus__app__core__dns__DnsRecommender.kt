package com.speedplus.app.core.dns

import java.util.Locale

enum class AdviceKind { SWITCH, KEEP, NO_BASELINE, INCONCLUSIVE }

data class DnsAdvice(
    val kind: AdviceKind,
    val title: String,
    val detail: String,
    /** The hostname to enter in Android's Private DNS setting, when a switch is suggested. */
    val privateDnsHost: String?,
    val currentMs: Double?,
    val bestMs: Double?
)

/**
 * A change is only suggested when it is clearly worth it: at least [minGainMs]
 * and at least [minGainFraction] faster. Smaller differences are within normal noise.
 */
data class DnsAdviceThresholds(
    val minGainMs: Double = 10.0,
    val minGainFraction: Double = 0.20,
    val minAnswered: Int = 5,
    val maxFailure: Double = 0.15
)

object DnsRecommender {

    private const val SPEED_NOTE =
        " This only shortens the lookup before a page or video connection starts. " +
            "It does not raise your download speed."

    /**
     * Only DNS-over-TLS results can be acted on, because Android's Private DNS
     * setting uses DNS-over-TLS. The baseline is what the phone uses now:
     * the Private DNS server if one is set, otherwise the network's own DNS.
     */
    fun recommend(
        rows: List<DnsRowResult>,
        privateDnsActive: Boolean,
        privateDnsHost: String?,
        t: DnsAdviceThresholds = DnsAdviceThresholds()
    ): DnsAdvice {
        fun usable(r: DnsRowResult): Boolean =
            r.stats.received >= t.minAnswered &&
                r.stats.failureRate <= t.maxFailure &&
                r.medianMs != null

        val best = rows
            .filter { it.transport == DnsTransport.DOT && it.providerId != null && usable(it) }
            .minByOrNull { it.medianMs ?: Double.MAX_VALUE }
            ?: return DnsAdvice(
                AdviceKind.INCONCLUSIVE,
                "Encrypted DNS could not be measured",
                "The DNS-over-TLS servers did not answer reliably on this network. " +
                    "Some networks block it. Nothing is recommended." ,
                null, null, null
            )

        val current: DnsRowResult? =
            if (privateDnsActive && !privateDnsHost.isNullOrEmpty()) {
                rows.firstOrNull {
                    it.transport == DnsTransport.DOT &&
                        it.host.equals(privateDnsHost, ignoreCase = true) &&
                        usable(it)
                }
            } else {
                rows.filter { it.providerId == null && usable(it) }
                    .minByOrNull { it.medianMs ?: Double.MAX_VALUE }
            }

        val bestMs = best.medianMs ?: return DnsAdvice(
            AdviceKind.INCONCLUSIVE, "No usable result", "", null, null, null
        )

        if (current == null) {
            return DnsAdvice(
                AdviceKind.NO_BASELINE,
                "No baseline to compare with",
                "Your current DNS could not be measured here, so no change is recommended. " +
                    "The fastest encrypted option was ${best.label} at about ${fmt(bestMs)} ms.",
                null, null, bestMs
            )
        }

        val currentMs = current.medianMs ?: return DnsAdvice(
            AdviceKind.INCONCLUSIVE, "No usable result", "", null, null, bestMs
        )
        val gain = currentMs - bestMs
        val fraction = if (currentMs > 0.0) gain / currentMs else 0.0
        val sameServer = current.transport == DnsTransport.DOT &&
            current.host.equals(best.host, ignoreCase = true)

        return if (!sameServer && gain >= t.minGainMs && fraction >= t.minGainFraction) {
            DnsAdvice(
                AdviceKind.SWITCH,
                "${best.label} looks faster for you",
                "Your current DNS answered in about ${fmt(currentMs)} ms. " +
                    "${best.label} over DNS-over-TLS answered in about ${fmt(bestMs)} ms " +
                    "(${fmt(fraction * 100.0)}% faster)." + SPEED_NOTE,
                best.host,
                currentMs,
                bestMs
            )
        } else {
            DnsAdvice(
                AdviceKind.KEEP,
                "Your current DNS is fine",
                "Your current DNS answered in about ${fmt(currentMs)} ms and the best " +
                    "alternative in about ${fmt(bestMs)} ms. The difference is too small to be " +
                    "worth changing." + SPEED_NOTE,
                null,
                currentMs,
                bestMs
            )
        }
    }

    private fun fmt(v: Double): String = String.format(Locale.US, "%.0f", v)
}
