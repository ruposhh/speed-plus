package com.speedplus.app.core.modes

import com.speedplus.app.core.network.ByteSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ModeMathTest {

    private fun steady(ms: Double, count: Int = 10): List<Double?> = List(count) { ms }

    @Test
    fun steadyLowLatencyIsGoodForShooter() {
        val s = GamingMath.stats(steady(40.0))
        assertEquals(Readiness.GOOD, GamingMath.readiness(s, GamingProfiles.FAST_SHOOTER))
    }

    @Test
    fun mediumLatencyIsPlayableForShooter() {
        val s = GamingMath.stats(steady(80.0))
        assertEquals(Readiness.PLAYABLE, GamingMath.readiness(s, GamingProfiles.FAST_SHOOTER))
    }

    @Test
    fun manyFailuresAreRisky() {
        val samples = List<Double?>(10) { if (it < 3) null else 40.0 }
        val s = GamingMath.stats(samples)
        assertEquals(Readiness.RISKY, GamingMath.readiness(s, GamingProfiles.FAST_SHOOTER))
    }

    @Test
    fun tooFewSamplesAreNotJudged() {
        val s = GamingMath.stats(steady(40.0, 5))
        assertEquals(Readiness.UNKNOWN, GamingMath.readiness(s, GamingProfiles.FAST_SHOOTER))
    }

    @Test
    fun slicesAreOneSecondSpeedsAfterWarmup() {
        // 1,250,000 bytes per second is exactly 10 Mbps.
        val samples = (0..6).map { ByteSample(it * 1_000_000_000L, it * 1_250_000L) }
        val slices = StreamMath.slices(samples)
        assertEquals(5, slices.size)
        for (v in slices) assertEquals(10.0, v, 1e-9)
    }

    @Test
    fun fastSteadyLineDoesNotStall() {
        val sim = StreamMath.simulate(List(10) { 10.0 }, 5.0)
        assertEquals(0, sim.stalls)
    }

    @Test
    fun lineThatDropsToZeroStallsOnce() {
        val slices = listOf(10.0, 10.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        val sim = StreamMath.simulate(slices, 5.0)
        assertEquals(1, sim.stalls)
        assertEquals(1.0, sim.stalledSeconds, 1e-9)
    }

    @Test
    fun tooFewSlicesGiveNoStats() {
        assertNull(StreamMath.stats(listOf(10.0, 10.0), StreamTargets.HD))
    }

    @Test
    fun slowLineIsHighRisk() {
        val stats = StreamMath.stats(List(6) { 3.0 }, StreamTargets.HD)
        assertNotNull(stats)
        assertEquals(BufferRisk.HIGH, StreamMath.risk(stats, StreamTargets.HD))
    }

    @Test
    fun fastSteadyLineIsLowRisk() {
        val stats = StreamMath.stats(List(8) { 20.0 }, StreamTargets.FULL_HD)
        assertEquals(BufferRisk.LOW, StreamMath.risk(stats, StreamTargets.FULL_HD))
    }
}
