package com.speedplus.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LatencyMathTest {

    @Test
    fun basicStats() {
        val s = LatencyMath.compute(listOf(10.0, 20.0, 30.0, 40.0, 50.0))
        assertEquals(5, s.sent)
        assertEquals(5, s.received)
        assertEquals(10.0, s.minMs!!, 0.0001)
        assertEquals(50.0, s.maxMs!!, 0.0001)
        assertEquals(30.0, s.avgMs!!, 0.0001)
        assertEquals(30.0, s.medianMs!!, 0.0001)
        assertEquals(10.0, s.jitterMs!!, 0.0001)
        assertEquals(0.0, s.failureRate, 0.0001)
    }

    @Test
    fun medianOfEvenCountIsMiddleAverage() {
        val s = LatencyMath.compute(listOf(10.0, 20.0, 30.0, 40.0))
        assertEquals(25.0, s.medianMs!!, 0.0001)
    }

    @Test
    fun failuresAreCountedAndSkippedForJitter() {
        val s = LatencyMath.compute(listOf(10.0, null, 20.0, null))
        assertEquals(4, s.sent)
        assertEquals(2, s.received)
        assertEquals(0.5, s.failureRate, 0.0001)
        assertEquals(10.0, s.jitterMs!!, 0.0001)
    }

    @Test
    fun allFailedHasNoNumbers() {
        val s = LatencyMath.compute(listOf(null, null))
        assertEquals(0, s.received)
        assertEquals(1.0, s.failureRate, 0.0001)
        assertNull(s.avgMs)
        assertNull(s.medianMs)
        assertNull(s.jitterMs)
    }

    @Test
    fun singleSampleHasNoJitter() {
        val s = LatencyMath.compute(listOf(25.0))
        assertNull(s.jitterMs)
        assertEquals(25.0, s.medianMs!!, 0.0001)
    }

    @Test
    fun qualityTiers() {
        assertEquals(Quality.EXCELLENT, classify(List(10) { 20.0 }))
        assertEquals(Quality.GOOD, classify(List(10) { 60.0 }))
        assertEquals(Quality.FAIR, classify(List(10) { 120.0 }))
        assertEquals(Quality.POOR, classify(List(10) { 300.0 }))
    }

    @Test
    fun highFailureRateIsUnstable() {
        val samples: List<Double?> = List(7) { 20.0 } + List(3) { null }
        assertEquals(Quality.UNSTABLE, classify(samples))
    }

    @Test
    fun highJitterIsUnstable() {
        val samples: List<Double?> = List(10) { if (it % 2 == 0) 20.0 else 100.0 }
        assertEquals(Quality.UNSTABLE, classify(samples))
    }

    @Test
    fun tooFewAnswersGivesNoRating() {
        assertNull(classify(listOf(20.0, 20.0)))
    }

    @Test
    fun ratingExistsWithEnoughSamples() {
        assertNotNull(classify(List(5) { 30.0 }))
    }

    private fun classify(samples: List<Double?>): Quality? =
        QualityClassifier.classify(LatencyMath.compute(samples))
}
