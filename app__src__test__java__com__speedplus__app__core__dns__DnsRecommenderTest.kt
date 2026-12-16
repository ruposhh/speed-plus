package com.speedplus.app.core.dns

import com.speedplus.app.core.network.LatencyMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DnsRecommenderTest {

    private fun row(
        label: String,
        providerId: String?,
        transport: DnsTransport,
        host: String?,
        ms: Double?,
        failed: Int = 0
    ): DnsRowResult {
        val samples: List<Double?> =
            if (ms == null) listOf(null)
            else List(8 - failed) { ms } + List(failed) { null }
        return DnsRowResult(
            label = label,
            providerId = providerId,
            transport = transport,
            target = "0.0.0.0",
            host = host,
            firstMs = ms,
            stats = LatencyMath.compute(samples)
        )
    }

    private fun system(ms: Double) = row("Network DNS", null, DnsTransport.UDP, null, ms)
    private fun cloudflare(ms: Double?, failed: Int = 0) =
        row("Cloudflare", "cloudflare", DnsTransport.DOT, "one.one.one.one", ms, failed)
    private fun google(ms: Double?) = row("Google", "google", DnsTransport.DOT, "dns.google", ms)

    @Test
    fun suggestsSwitchWhenClearlyFaster() {
        val a = DnsRecommender.recommend(
            listOf(system(60.0), cloudflare(20.0), google(35.0)),
            privateDnsActive = false,
            privateDnsHost = null
        )
        assertEquals(AdviceKind.SWITCH, a.kind)
        assertEquals("one.one.one.one", a.privateDnsHost)
        assertEquals(60.0, a.currentMs!!, 0.0001)
        assertEquals(20.0, a.bestMs!!, 0.0001)
    }

    @Test
    fun keepsWhenGainIsTooSmallInMilliseconds() {
        val a = DnsRecommender.recommend(
            listOf(system(25.0), cloudflare(20.0)),
            privateDnsActive = false,
            privateDnsHost = null
        )
        assertEquals(AdviceKind.KEEP, a.kind)
        assertNull(a.privateDnsHost)
    }

    @Test
    fun keepsWhenGainIsTooSmallInPercent() {
        val a = DnsRecommender.recommend(
            listOf(system(100.0), cloudflare(85.0)),
            privateDnsActive = false,
            privateDnsHost = null
        )
        assertEquals(AdviceKind.KEEP, a.kind)
    }

    @Test
    fun usesPrivateDnsServerAsBaselineWhenSet() {
        val a = DnsRecommender.recommend(
            listOf(system(5.0), cloudflare(10.0), google(40.0)),
            privateDnsActive = true,
            privateDnsHost = "dns.google"
        )
        assertEquals(AdviceKind.SWITCH, a.kind)
        assertEquals(40.0, a.currentMs!!, 0.0001)
    }

    @Test
    fun keepsWhenAlreadyOnTheBestServer() {
        val a = DnsRecommender.recommend(
            listOf(system(80.0), cloudflare(30.0), google(10.0)),
            privateDnsActive = true,
            privateDnsHost = "dns.google"
        )
        assertEquals(AdviceKind.KEEP, a.kind)
    }

    @Test
    fun inconclusiveWhenEncryptedDnsIsUnreachable() {
        val a = DnsRecommender.recommend(
            listOf(system(60.0), cloudflare(null), google(null)),
            privateDnsActive = false,
            privateDnsHost = null
        )
        assertEquals(AdviceKind.INCONCLUSIVE, a.kind)
        assertNull(a.privateDnsHost)
    }

    @Test
    fun noBaselineMeansNoRecommendation() {
        val a = DnsRecommender.recommend(
            listOf(cloudflare(20.0), google(35.0)),
            privateDnsActive = false,
            privateDnsHost = null
        )
        assertEquals(AdviceKind.NO_BASELINE, a.kind)
        assertNull(a.privateDnsHost)
    }

    @Test
    fun unreliableResultsAreIgnored() {
        // Cloudflare answered only 4 of 8, so it must not be recommended.
        val a = DnsRecommender.recommend(
            listOf(system(80.0), cloudflare(10.0, failed = 4), google(30.0)),
            privateDnsActive = false,
            privateDnsHost = null
        )
        assertEquals(AdviceKind.SWITCH, a.kind)
        assertEquals("dns.google", a.privateDnsHost)
    }
}
