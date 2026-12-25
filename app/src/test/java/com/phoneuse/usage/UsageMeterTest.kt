package com.phoneuse.usage

import com.phoneuse.app.HostedPlan
import com.phoneuse.i18n.Lang
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class UsageMeterTest {
    private val india = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 24, 10, 0, 0, 0, india).toInstant().toEpochMilli()

    @Before
    fun english() {
        Lang.korean = false
    }

    @After
    fun korean() {
        Lang.korean = true
    }

    private fun trial(used: Int) = UsageMeter.of(true, HostedPlan.Usage("trial", used, 3), 0, 0L, now)!!

    @Test
    fun theFreeTasksFillTheBarOneByOne() {
        assertEquals(0f, trial(0).fraction!!, 0f)
        assertEquals(1f / 3, trial(1).fraction!!, 0.001f)
        assertEquals("1 of 3 free tasks used", UsageWords.title(trial(1)))
        assertEquals("2 free left", UsageWords.pill(trial(1)))
        assertFalse(trial(1).low)
        assertTrue(trial(2).low)
    }

    @Test
    fun usedUpFreeTasksPointToTheOwnKey() {
        val m = trial(3)
        assertTrue(m.out)
        assertFalse(m.low)
        assertEquals(1f, m.fraction!!, 0f)
        assertEquals("All 3 free tasks used", UsageWords.title(m))
        assertEquals("0 free left", UsageWords.pill(m))
        assertEquals("Add your own free key and I keep going.", UsageWords.sub(m, now, india))
        // A count past the limit (two phones on one plan) never reads "4 of 3".
        assertEquals(3, trial(4).used)
    }

    @Test
    fun aMonthSaysWhenItStartsOver() {
        val reset = ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        val m = UsageMeter.of(true, HostedPlan.Usage("pro", 120, 300, reset), 0, 0L, now)!!
        assertEquals(UsageMeter.Plan.PRO, m.plan)
        assertEquals("120 of 300 tasks this month", UsageWords.title(m))
        assertEquals("180 left", UsageWords.pill(m))
        assertEquals("Starts over on January 1", UsageWords.sub(m, now, india))
        assertFalse(m.low)
        assertTrue(m.copy(used = 280).low)
        // Used up, it also says what goes on until then.
        val out = UsageMeter.of(true, HostedPlan.Usage("pro", 300, 300, reset), 0, 0L, now)!!
        assertEquals("Starts over on January 1. Until then your own free key keeps me going.", UsageWords.sub(out, now, india))
    }

    @Test
    fun aPackOfTasksCountsDownAndNeverStartsOver() {
        val m = UsageMeter.of(true, HostedPlan.Usage("trial", 13, 63, packTasks = 60), 0, 0L, now)!!
        assertEquals(UsageMeter.Plan.PACK, m.plan)
        assertEquals("50 of your tasks left", UsageWords.title(m))
        assertEquals("50 left", UsageWords.pill(m))
        assertEquals("They wait for you: there is no end date.", UsageWords.sub(m, now, india))
        val out = UsageMeter.of(true, HostedPlan.Usage("trial", 63, 63, packTasks = 60), 0, 0L, now)!!
        assertTrue(out.out)
        assertEquals("All your tasks are used", UsageWords.title(out))
        assertEquals("Get more tasks, or add your own free key and I keep going.", UsageWords.sub(out, now, india))
        // While Pro is on, its month is what is shown. Plus has no tasks of its own on our AI: there the pack is all there is.
        assertEquals(UsageMeter.Plan.PRO, UsageMeter.of(true, HostedPlan.Usage("pro", 10, 360, packTasks = 60), 0, 0L, now)!!.plan)
        assertEquals(UsageMeter.Plan.PACK, UsageMeter.of(true, HostedPlan.Usage("plus", 0, 60, packTasks = 60), 0, 0L, now)!!.plan)
    }

    @Test
    fun anUnknownCountShowsNoBar() {
        assertNull(UsageMeter.of(true, null, 5, 0L, now))
        assertNull(UsageMeter.of(true, HostedPlan.Usage("plus", 0, 0), 5, 0L, now))
    }

    @Test
    fun theOwnKeyHasNoLimitFromUs() {
        val m = UsageMeter.of(false, null, 12, 0L, now)!!
        assertNull(m.fraction)
        assertEquals("12 requests today", UsageWords.title(m))
        assertEquals("1 request today", UsageWords.title(m.copy(used = 1)))
        assertEquals("12 today", UsageWords.pill(m))
        assertEquals("You're using your own AI, so there's no limit from us.", UsageWords.sub(m, now, india))
    }

    @Test
    fun googlesUsedUpDayFillsTheBarUntilItStartsOver() {
        val until = DailyQuota.nextReset(now)
        val m = UsageMeter.of(false, null, 250, until, now)!!
        assertTrue(m.out)
        assertEquals(1f, m.fraction!!, 0f)
        assertEquals("Google's free amount for today is used up", UsageWords.title(m))
        // Midnight in California is half past one in the afternoon in India (winter time).
        assertEquals("It starts over today at 13:30.", UsageWords.sub(m, now, india))
        // Once that moment has passed it is an ordinary day again.
        assertFalse(UsageMeter.of(false, null, 0, until, until)!!.out)
    }

    @Test
    fun theDailyResetIsTheNextMidnightInCalifornia() {
        val pacific = ZoneId.of("America/Los_Angeles")
        val evening = ZonedDateTime.of(2026, 7, 4, 23, 59, 0, 0, pacific).toInstant().toEpochMilli()
        assertEquals(ZonedDateTime.of(2026, 7, 5, 0, 0, 0, 0, pacific).toInstant().toEpochMilli(), DailyQuota.nextReset(evening))
    }
}
