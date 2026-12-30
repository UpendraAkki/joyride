package com.phoneuse.agent

import com.phoneuse.model.InputItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatGuardTest {
    @Test fun aNumberThatBelongsToTheScrollingIsACount() {
        for ((said, from, to) in listOf(
            Triple("scroll 2 3 posts", 2, 3),
            Triple("Scroll two, three posts on Instagram.", 2, 3),
            Triple("Scroll Instagram too, three posts.", 3, 3),
            Triple("open instagram and scroll two or three posts", 2, 3),
            Triple("swipe 2-3 reels", 2, 3),
            Triple("scroll 23 posts", 23, 23),
            Triple("Like 5 reels", 5, 5),
            Triple("go down three times", 3, 3),
            Triple("Instagram లో రెండు మూడు posts స్క్రోల్ చేయి", 2, 3),
            Triple("इंस्टाग्राम पर दो तीन पोस्ट स्क्रोल करो", 2, 3),
            Triple("do teen reels scroll karo", 2, 3),
        )) assertEquals(said, AskedCount(from, to), AskedCount.of(said))
    }

    @Test fun anyOtherNumberIsNot() {
        for (said in listOf(
            "scroll until you find 3 offers", "scroll and find the 3 best phones", "scroll for 5 minutes", "skip that one",
            "find phones something like 5 of them", "set an alarm for 7", "call the 2 numbers in my chat", "scroll Instagram",
            "scroll down to phones under 500", "do I have 3 meetings today", "open YouTube at 7 and play lofi",
        )) assertNull(said, AskedCount.of(said))
    }

    @Test fun itCountsFromTheNumberAskedForAndStopsFarPastIt() {
        val g = RepeatGuard("scroll 2 3 posts")
        g.did("Scroll (down)")
        assertNull(g.note())
        g.did("Scroll (down)")
        assertTrue(g.note()!!, g.note()!!.contains("2 times in a row. The user asked for 2 to 3"))
        // Tall posts take more than one scroll each.
        repeat(8) { assertNull(g.refusal("Scroll (down)")); g.did("Scroll (down)") }
        assertNull(g.refusal("Scroll (down)"))
        g.did("Scroll (down)")
        assertTrue(g.refusal("Scroll (down)")!!.startsWith("NOT RUN: enough."))
        // Anything else still runs.
        assertNull(g.refusal("Tap: Home"))
    }

    @Test fun withoutANumberItOnlyRemarksNowAndThen() {
        val g = RepeatGuard("scroll Instagram")
        val notes = (1..20).filter { g.did("Scroll (down)"); g.note() != null }
        assertEquals(listOf(6, 12, 18), notes)
        assertNull(g.refusal("Scroll (down)"))
    }

    private fun screen(text: String) = com.phoneuse.screen.CompressedScreen(text, emptyMap(), emptyMap(), "com.app", emptyMap(), 1080, 2400)

    private fun roundsUntilStopped(request: String, screen: (Int) -> String): Int {
        val g = RepeatGuard(request)
        for (n in 1..60) {
            val s = screen(n)
            if (g.circles("Tap: Refresh", screen(s))) return n - 1
            g.acts("Tap: Refresh", screen(s))
        }
        return 60
    }

    @Test fun circlesAreStoppedWhateverWordsTheRequestHas() {
        assertEquals(2, roundsUntilStopped("check my notifications") { "Updated 10:0$it" })
        // "All the", "again" and "keep" used to switch this off: it went on to the step limit.
        assertEquals(9, roundsUntilStopped("check all the notifications again") { "Updated 10:0$it" })
        assertEquals(2, roundsUntilStopped("check all the notifications again") { "No notifications" })
        assertEquals(60, roundsUntilStopped("delete all the notes") { "Note " + "x".repeat(it) })
        assertEquals(6, roundsUntilStopped("tap refresh 5 times") { "Nothing new" })
    }

    @Test fun aBlockOfStepsCountsAsOneRound() {
        val g = RepeatGuard("like 3 reels")
        repeat(3) { g.did("Tap: Like"); g.did("Scroll (down)") }
        assertTrue(g.note()!!.contains("3 times in a row"))
    }

    @Test fun aNewInstructionStartsTheCountAgain() {
        val g = RepeatGuard("scroll 2 3 posts")
        repeat(3) { g.did("Scroll (down)") }
        g.instructed("scroll 5 more posts")
        assertEquals(AskedCount(5, 5), g.asked)
        assertNull(g.note())
        g.did("Scroll (down)")
        g.instructed("now open the profile")
        assertNull(g.asked)
    }

    @Test fun upIsNotDownAndTheTrailSaysHowOften() {
        val down = RepeatGuard.nameOf(InputItem.FunctionCall("a", "scroll", """{"direction":"down"}"""), "Scroll")
        val up = RepeatGuard.nameOf(InputItem.FunctionCall("b", "scroll", """{"direction":"up"}"""), "Scroll")
        assertEquals("Scroll (down)" to "Scroll (up)", down to up)
        assertEquals(listOf("Open app: x", "$down — 12 times in a row", up), RepeatGuard.compact(listOf("Open app: x") + List(12) { down } + up, 10))
    }

    @Test fun stepsAimedByEyeAreToldApartByTheirPlace() {
        fun name(tool: String, args: String) = RepeatGuard.nameOf(InputItem.FunctionCall("a", tool, args), "Do")
        assertEquals("Do (100, 200)", name("tap", """{"x":100,"y":200}"""))
        assertEquals("Do", name("tap", """{"index":3}"""))
        assertEquals("Do (left)", name("swipe", """{"x1":900,"y1":500,"x2":200,"y2":520}"""))
        assertEquals("Do (up right)", name("swipe", """{"x1":200,"y1":900,"x2":800,"y2":300}"""))
        assertTrue(RepeatGuard.byEye(InputItem.FunctionCall("a", "tap", """{"x":1,"y":2}""")))
        assertTrue(!RepeatGuard.byEye(InputItem.FunctionCall("a", "tap", """{"index":2}""")))
    }
}
