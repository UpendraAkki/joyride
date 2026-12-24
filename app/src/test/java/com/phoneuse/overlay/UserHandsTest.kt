package com.phoneuse.overlay

import android.os.SystemClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One touch anywhere makes the task wait, and what it was about to do is aimed anew afterwards. */
@OptIn(ExperimentalCoroutinesApi::class)
class UserHandsTest {
    @After fun restore() {
        UserHands.handBack()
        UserHands.clock = SystemClock::uptimeMillis
    }

    @Test fun aTouchMakesTheTaskWaitUntilTheHandsAreOff() = runTest {
        UserHands.clock = { 10_000 + currentTime }
        UserHands.handBack()
        assertFalse(UserHands.awaitIdle())
        val before = UserHands.turns
        UserHands.touched()
        assertTrue(UserHands.busy())
        assertEquals("what the agent read before is stale", before + 1, UserHands.turns)
        assertTrue(UserHands.awaitIdle())
        assertTrue("waited $currentTime ms", currentTime in 4_000L..4_400L)
    }

    @Test fun handingBackEndsTheWaitAtOnce() = runTest {
        UserHands.clock = { 10_000 + currentTime }
        UserHands.touched()
        UserHands.handBack()
        assertFalse(UserHands.busy())
        assertFalse(UserHands.touchedWithin(1_500))
    }

    @Test fun readingTheAgentsOwnCardOrTypingToItLeavesTheScreenAsItWas() = runTest {
        UserHands.clock = { 10_000 + currentTime }
        UserHands.handBack()
        val before = UserHands.turns
        UserHands.touched(onApp = false)
        UserHands.hold(12_000)
        assertEquals(before, UserHands.turns)
        assertTrue(UserHands.awaitIdle())
        assertTrue("waited $currentTime ms", currentTime in 12_000L..12_400L)
        UserHands.hold(12_000)
        UserHands.letGo()
        assertFalse(UserHands.busy())
    }

    @Test fun aWaitLastsUntilTheyGoOn() = runTest {
        UserHands.clock = { 10_000 + currentTime }
        UserHands.handBack()
        UserHands.hold(UserHands.WAIT_MS, show = true)
        // A shorter hold, or the end of one, takes nothing away from it.
        UserHands.hold(2_500)
        UserHands.letGo()
        assertTrue(UserHands.asked)
        assertTrue(UserHands.busy())
        UserHands.handBack()
        assertFalse(UserHands.busy())
        assertFalse(UserHands.asked)
    }
}
