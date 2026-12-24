package com.phoneuse.app

import com.phoneuse.i18n.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The plans say how much time was saved: a fair estimate per task, shown only once it is worth saying. */
class TimeSavedTest {
    @Test fun aTaskCountsItsStepsAndTheWorkAroundThem() {
        assertEquals(0L, TimeSaved.estimate(0))
        assertEquals(TimeSaved.BASE_SECONDS + 10L * TimeSaved.SECONDS_PER_STEP, TimeSaved.estimate(10))
        // A runaway loop is not time saved.
        assertEquals(TimeSaved.estimate(TimeSaved.MAX_STEPS), TimeSaved.estimate(500))
    }

    @Test fun labels() {
        assertNull(TimeSaved.label(59))
        assertEquals("14분", TimeSaved.label(14 * 60L + 5))
        assertEquals("1시간 12분", TimeSaved.label(72 * 60L))
        Lang.korean = false
        try {
            assertEquals("a minute", TimeSaved.label(60))
            assertEquals("14 minutes", TimeSaved.label(14 * 60L + 5))
            assertEquals("an hour", TimeSaved.label(3600L))
            assertEquals("2 hours", TimeSaved.label(2 * 3600L))
            assertEquals("1 h 12 min", TimeSaved.label(72 * 60L))
        } finally {
            Lang.korean = true
        }
    }
}
