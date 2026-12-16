package com.speedplus.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedMathTest {

    /** Cumulative samples every [stepMs] for a line that moves exactly [mbps]. */
    private fun steady(mbps: Double, seconds: Int, stepMs: Long = 250L): List<ByteSample> {
        val bytesPerStep = (mbps * 1_000_000.0 / 8.0 * (stepMs / 1000.0)).toLong()
        val steps = (seconds * 1000L / stepMs).toInt()
        return List(steps + 1) { i -> ByteSample(i * stepMs * 1_000_000L, i * bytesPerStep) }
    }

    @Test
    fun mbpsFromBytesAndTime() {
        assertEquals(100.0, SpeedMath.mbps(12_500_000L, 1_000_000_000L), 0.0001)
        assertEquals(0.0, SpeedMath.mbps(1_000L, 0L), 0.0001)
    }

    @Test
    fun steadyLineGivesThatSpeed() {
        val w = SpeedMath.window(steady(100.0, 5), warmupNs = 1_000_000_000L)
        assertNotNull(w)
        assertEquals(100.0, w!!.mbps, 0.01)
        assertEquals(100.0, w.lowMbps, 0.5)
        assertEquals(100.0, w.highMbps, 0.5)
        assertEquals(0.0, w.variationPct!!, 0.5)
        assertEquals(4.0, w.seconds, 0.001)
    }

    @Test
    fun warmupIsNotCounted() {
        // First second is slow (10 Mbps), afterwards 100 Mbps.
        val step = 250_000_000L
        val slowStep = (10.0 * 1_000_000.0 / 8.0 * 0.25).toLong()
        val fastStep = (100.0 * 1_000_000.0 / 8.0 * 0.25).toLong()
        val samples = ArrayList<ByteSample>()
        var bytes = 0L
        for (i in 0..20) {
            if (i > 0) bytes += if (i <= 4) slowStep else fastStep
            samples.add(ByteSample(i * step, bytes))
        }
        val w = SpeedMath.window(samples, warmupNs = 1_000_000_000L)
        assertEquals(100.0, w!!.mbps, 0.01)

        val withWarmup = SpeedMath.window(samples, warmupNs = 0L)
        assertTrue(withWarmup!!.mbps < 100.0)
    }

    @Test
    fun tooShortWindowGivesNoNumber() {
        assertNull(SpeedMath.window(steady(100.0, 2), warmupNs = 1_500_000_000L))
        assertNull(SpeedMath.window(emptyList(), warmupNs = 0L))
        assertNull(SpeedMath.window(listOf(ByteSample(0L, 0L)), warmupNs = 0L))
    }

    @Test
    fun spreadShowsHowMuchTheSpeedMoved() {
        // Every 500 ms the rate alternates between 50 and 150 Mbps (average 100).
        val step = 250_000_000L
        val samples = ArrayList<ByteSample>()
        var bytes = 0L
        samples.add(ByteSample(0L, 0L))
        for (i in 1..16) {
            val rate = if (((i - 1) / 2) % 2 == 0) 50.0 else 150.0
            bytes += (rate * 1_000_000.0 / 8.0 * 0.25).toLong()
            samples.add(ByteSample(i * step, bytes))
        }
        val w = SpeedMath.window(samples, warmupNs = 0L)!!
        assertEquals(100.0, w.mbps, 0.01)
        assertEquals(50.0, w.lowMbps, 0.5)
        assertEquals(150.0, w.highMbps, 0.5)
        assertEquals(50.0, w.variationPct!!, 1.0)
    }

    @Test
    fun percentileInterpolates() {
        val v = listOf(10.0, 20.0, 30.0, 40.0, 50.0)
        assertEquals(30.0, SpeedMath.percentile(v, 0.5), 0.0001)
        assertEquals(14.0, SpeedMath.percentile(v, 0.1), 0.0001)
        assertEquals(46.0, SpeedMath.percentile(v, 0.9), 0.0001)
        assertEquals(7.0, SpeedMath.percentile(listOf(7.0), 0.9), 0.0001)
    }

    @Test
    fun bloatIsWorstLoadedMinusIdle() {
        assertEquals(30.0, SpeedMath.bloatMs(20.0, listOf(50.0, null))!!, 0.0001)
        assertEquals(80.0, SpeedMath.bloatMs(20.0, listOf(50.0, 100.0))!!, 0.0001)
        assertNull(SpeedMath.bloatMs(null, listOf(50.0)))
        assertNull(SpeedMath.bloatMs(20.0, listOf(null, null)))
        assertEquals(0.0, SpeedMath.bloatMs(50.0, listOf(40.0))!!, 0.0001)
    }

    @Test
    fun bloatGrades() {
        assertEquals(Bufferbloat.LOW, SpeedMath.bloatGrade(10.0))
        assertEquals(Bufferbloat.MODERATE, SpeedMath.bloatGrade(30.0))
        assertEquals(Bufferbloat.MODERATE, SpeedMath.bloatGrade(99.0))
        assertEquals(Bufferbloat.HIGH, SpeedMath.bloatGrade(100.0))
    }

    @Test
    fun dataBudgetStopsAtTheLimit() {
        val b = DataBudget(100L)
        assertFalse(b.isExhausted())
        assertEquals(50L, b.nextChunk(50L))
        b.consume(60L)
        assertEquals(40L, b.remaining())
        assertEquals(40L, b.nextChunk(50L))
        assertFalse(b.isExhausted())
        b.consume(60L)
        assertTrue(b.isExhausted())
        assertEquals(0L, b.remaining())
        assertEquals(0L, b.nextChunk(50L))
        assertEquals(120L, b.usedBytes)
    }

    @Test
    fun presetsHaveSmallCaps() {
        // The biggest preset must stay well below "hundreds of megabytes".
        assertTrue(SpeedPreset.values().all { it.maxMb <= 160 })
        assertTrue(SpeedPreset.LIGHT.maxMb < SpeedPreset.STANDARD.maxMb)
        assertTrue(SpeedPreset.STANDARD.maxMb < SpeedPreset.THOROUGH.maxMb)
    }
}
