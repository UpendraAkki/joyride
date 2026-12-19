package com.phoneuse.live

import org.junit.Assert.assertEquals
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
}
