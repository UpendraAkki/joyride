package com.phoneuse.overlay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnTouchTest {
    @Test fun aTapReportedLateIsStillTheAgentsOwn() {
        OwnTouch.begins(1_000)
        assertTrue(OwnTouch.isOwn(1_050))
        OwnTouch.ended(1_100)
        // Reported only now, but made during the gesture.
        assertTrue(OwnTouch.isOwn(1_050))
        // The person's finger, right after it or before it.
        assertFalse(OwnTouch.isOwn(1_101))
        assertFalse(OwnTouch.isOwn(999))
    }
}
