package com.phoneuse.service

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class HumanMotionTest {
    @Test
    fun `a short stroke stays straight`() {
        assertNull(HumanMotion.control(100, 100, 180, 100, Random(1)))
    }

    @Test
    fun `a long stroke bows sideways but never far`() {
        repeat(50) { seed ->
            val c = HumanMotion.control(540, 1700, 540, 700, Random(seed))
            assertNotNull(c)
            // A vertical stroke: the bow is sideways only, within the cap, and the control point lies between the ends.
            assertTrue(abs(c!!.first - 540f) in 1f..90f)
            assertTrue(c.second in 700f..1700f)
        }
    }

    @Test
    fun `timings vary within a human range`() {
        val taps = (0 until 40).map { HumanMotion.tapMs(Random(it)) }
        assertTrue(taps.all { it in 55L..99L } && taps.distinct().size > 5)
        assertTrue((0 until 40).all { HumanMotion.scrollMs(Random(it)) in 240L..379L })
    }
}
