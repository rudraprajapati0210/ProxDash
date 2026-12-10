package com.proxdash.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartSamplingTest {
    @Test fun boundsWorkButPreservesGapAndEndpoints() {
        val samples = (0L..999L).map { it to if (it == 501L) null else (it % 37).toDouble() }
        val sampled = chartSamples(samples, 80)
        assertTrue(sampled.size <= 80)
        assertEquals(samples.first(), sampled.first())
        assertEquals(samples.last(), sampled.last())
        assertTrue(sampled.any { it.second == null })
    }
}
