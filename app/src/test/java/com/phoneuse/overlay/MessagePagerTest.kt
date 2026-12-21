package com.phoneuse.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagePagerTest {

    @Test fun theRubberBandGivesLessAndLessAndNeverTheWholeCard() {
        assertEquals(0f, PagerMath.rubberBand(0f, 100f), 0f)
        // (1 - 1 / (0.55 + 1)) of the card at a pull of one card width.
        assertEquals(35.48f, PagerMath.rubberBand(100f, 100f), 0.01f)
        val near = PagerMath.rubberBand(20f, 100f)
        val far = PagerMath.rubberBand(400f, 100f)
        assertTrue(near in 0f..20f)
        assertTrue(far > near && far < 100f)
        assertEquals(-PagerMath.rubberBand(50f, 100f), PagerMath.rubberBand(-50f, 100f), 0.0001f)
        assertEquals(0f, PagerMath.rubberBand(50f, 0f), 0f)
    }

    @Test fun theSoftCapIsOneToOneNearRestAndNeverPassesTheCap() {
        assertEquals(10f, PagerMath.softCap(10f, Float.POSITIVE_INFINITY), 0f)
        assertEquals(0.999f, PagerMath.softCap(1f, 20f), 0.001f)
        assertTrue(PagerMath.softCap(1_000f, 20f) <= 20f)
        assertTrue(PagerMath.softCap(1_000f, 20f) > 19.9f)
        assertEquals(-PagerMath.softCap(30f, 20f), PagerMath.softCap(-30f, 20f), 0.0001f)
    }

    @Test fun theCardFollowsTheFingerWhereThereIsAPageAndHoldsBackWhereThereIsNot() {
        assertEquals(30f, PagerMath.follow(30f, 200f, canGo = true), 0f)
        val held = PagerMath.follow(30f, 200f, canGo = false)
        assertTrue(held > 0f && held < 30f)
        assertTrue(PagerMath.follow(300f, 200f, canGo = true, cap = 10f) <= 10f)
        assertTrue(PagerMath.follow(5f, 200f, canGo = true, cap = 10f) in 4.5f..5f)
    }

    @Test fun draggingLeftBringsALaterPage() {
        assertEquals(1, PagerMath.heading(-5f))
        assertEquals(-1, PagerMath.heading(5f))
        assertEquals(0, PagerMath.heading(0f))
    }

    @Test fun aPageTurnsOnceTheFingerGoesTheDistance() {
        assertEquals(1, PagerMath.turnFor(-60f, 50f))
        assertEquals(-1, PagerMath.turnFor(60f, 50f))
        assertEquals(0, PagerMath.turnFor(-40f, 50f))
        assertEquals(0, PagerMath.turnFor(-40f, 0f))
    }

    @Test fun aFastReleaseTurnsAPage() {
        assertEquals(1, PagerMath.flick(-1_000f, 650f))
        assertEquals(-1, PagerMath.flick(1_000f, 650f))
        assertEquals(0, PagerMath.flick(300f, 650f))
    }

    @Test fun theDistanceIsAQuarterOfTheCardButNeverTooShort() {
        // 400 px card: a quarter is 100 px, more than 44 dp at 2x (88 px).
        assertEquals(100f, PagerMath.threshold(400f, 2f), 0f)
        // 100 px card: a quarter is 25 px, so 44 dp (88 px) it is.
        assertEquals(88f, PagerMath.threshold(100f, 2f), 0f)
    }

    @Test fun theArrowLeansTheWayTheDragGoes() {
        assertEquals(0.5f, PagerMath.lean(-25f, 50f, canGo = true), 0f)
        assertEquals(-0.5f, PagerMath.lean(25f, 50f, canGo = true), 0f)
        assertEquals(1f, PagerMath.lean(-100f, 50f, canGo = true), 0f)
        assertEquals(0f, PagerMath.lean(-25f, 50f, canGo = false), 0f)
    }

    @Test fun pagesStopAtBothEnds() {
        assertFalse(PagerMath.canGo(0, 3, -1))
        assertTrue(PagerMath.canGo(0, 3, 1))
        assertFalse(PagerMath.canGo(2, 3, 1))
        assertTrue(PagerMath.canGo(2, 3, -1))
        assertFalse(PagerMath.canGo(1, 3, 0))
        assertFalse(PagerMath.canGo(0, 0, 1))
    }

    @Test fun atMostNineDotsAroundTheCurrentOne() {
        assertEquals(0..2, PagerMath.dotWindow(0, 3))
        assertEquals(6..14, PagerMath.dotWindow(10, 20))
        assertEquals(0..8, PagerMath.dotWindow(1, 20))
        assertEquals(11..19, PagerMath.dotWindow(19, 20))
        assertTrue(PagerMath.dotWindow(0, 0).isEmpty())
    }
}
