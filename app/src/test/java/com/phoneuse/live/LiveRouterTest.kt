package com.phoneuse.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveRouterTest {
    @Test
    fun `only a whole phrase is a command`() {
        assertEquals(LiveRouter.Heard.Stop, LiveRouter.route("Stop."))
        assertEquals(LiveRouter.Heard.Stop, LiveRouter.route("  cancel that "))
        assertEquals(LiveRouter.Heard.Off, LiveRouter.route("Stop listening"))
        assertEquals(LiveRouter.Heard.Say("stop the music"), LiveRouter.route("stop the music"))
        assertEquals(LiveRouter.Heard.Say("Open Instagram"), LiveRouter.route("Open Instagram"))
        assertNull(LiveRouter.route("   "))
    }

    @Test
    fun `a long answer is cut to its first sentences and tables are skipped`() {
        val answer = "I picked InShot. It has the best rating.\n\n| App | Rating |\n| InShot | 4.7 |\n" + "More detail here. ".repeat(40)
        val spoken = LiveRouter.spokenAnswer(answer)
        assertTrue(spoken.startsWith("I picked InShot."))
        assertTrue(spoken.length <= 261 && "|" !in spoken)
        assertEquals("Done.", LiveRouter.spokenAnswer("Done."))
    }

    @Test
    fun `stop counts however it is said`() {
        for (said in listOf(
            "Stop!", "stop stop stop", "no, stop it right now", "please stop", "Okay, that's enough.", "can you stop that", "Stop what you’re doing", "cancel the task",
            "멈춰", "그만해!", "توقف", "रुको", "arrêtez", "stopp", "止めて", "停下",
        )) {
            assertEquals(said, LiveRouter.Heard.Stop, LiveRouter.route(said))
        }
        for (said in listOf("don't stop", "stop the music", "cancel my alarm for tomorrow", "find the nearest bus stop", "is that enough milk")) {
            assertEquals(said, LiveRouter.Heard.Say(said), LiveRouter.route(said))
        }
    }

    @Test
    fun `wait and no hold it still, and carry on lets it go`() {
        for (said in listOf("wait", "Hold on.", "no no no", "No, not that one", "잠깐만", "لا")) assertEquals(said, LiveRouter.Heard.Wait, LiveRouter.route(said))
        for (said in listOf("carry on", "Continue.", "ok go on", "계속해")) assertEquals(said, LiveRouter.Heard.GoOn, LiveRouter.route(said))
        assertEquals(LiveRouter.Heard.Say("no, the other one"), LiveRouter.route("no, the other one"))
        // From the first word on, before the sentence is over.
        assertTrue(LiveRouter.holdsBack("no the oth"))
        assertTrue(LiveRouter.holdsBack("Hold on, I"))
        assertTrue(LiveRouter.holdsBack("stop"))
        assertFalse(LiveRouter.holdsBack("nothing else"))
        assertFalse(LiveRouter.holdsBack("open the"))
    }

    @Test
    fun `only clear words send a message`() {
        for (said in listOf("Yes.", "send it", "yes, send it", "네", "نعم")) assertEquals(said, true, LiveRouter.sendIt(said))
        for (said in listOf("No.", "don't send it", "stop", "아니요", "not now")) assertEquals(said, false, LiveRouter.sendIt(said))
        // Said to someone else in the room, or part of something longer.
        for (said in listOf("ok", "sure", "go", "yes I told her", "send it to Anna instead")) assertNull(said, LiveRouter.sendIt(said))
        for (said in listOf("no, to Anna", "add that I'm late", "send it to Anna instead", "to Anna instead")) assertTrue(said, LiveRouter.corrects(said))
        for (said in listOf("did you see the game", "wow", "that's what I told her")) assertFalse(said, LiveRouter.corrects(said))
    }
}
