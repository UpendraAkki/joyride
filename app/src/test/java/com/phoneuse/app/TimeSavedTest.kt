package com.phoneuse.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The paywall leads with time saved: a fair estimate per task, shown only once it is worth saying. */
class TimeSavedTest {
    @Test fun aTaskCountsItsStepsAndTheWorkAroundThem() {
        assertEquals(0L, TimeSaved.estimate(0))
        assertEquals(TimeSaved.BASE_SECONDS + 10L * TimeSaved.SECONDS_PER_STEP, TimeSaved.estimate(10))
        // A runaway loop is not time saved.
        assertEquals(TimeSaved.estimate(TimeSaved.MAX_STEPS), TimeSaved.estimate(500))
    }

    @Test fun labels() {
        assertNull(TimeSaved.label(59))
        assertEquals("14m", TimeSaved.label(14 * 60L + 5))
        assertEquals("2h", TimeSaved.label(2 * 3600L))
        assertEquals("1h 12m", TimeSaved.label(72 * 60L))
    }
}
