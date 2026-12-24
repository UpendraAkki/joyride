package com.phoneuse.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyShapesTest {
    // Made up, in the shapes the providers print.
    private val old = "AIza" + "SyD3x4mPl3K3yF0rT3st1ngOnly01234567"
    private val new = "AQ." + "Ab8RN6-x4mPl3K3y_F0rT3st1ngOnly0123456789abcdefg"

    @Test fun takesBothOfGooglesKeyFormats() {
        assertEquals(old, KeyShapes.geminiKey(old))
        assertEquals(new, KeyShapes.geminiKey(new))
    }

    @Test fun findsTheKeyAmongOtherWords() {
        assertEquals(new, KeyShapes.geminiKey("  API key: $new\n"))
        // The full stop that ends the sentence is not part of the key.
        assertEquals(new, KeyShapes.geminiKey("Your key is $new."))
    }

    @Test fun ignoresWhatIsNoKey() {
        assertNull(KeyShapes.geminiKey(""))
        assertNull(KeyShapes.geminiKey("AQ.short"))
        assertNull(KeyShapes.geminiKey("See the FAQ.html_for_more_about_your_account_settings"))
        assertNull(KeyShapes.geminiKey("sk-" + "proj_abcdefghijklmnopqrstuvwx"))
        assertFalse(KeyShapes.hasKey("Tap Copy next to your new key"))
    }

    @Test fun hidesEveryKeyInAText() {
        val hidden = KeyShapes.hide("a $old b $new c sk-" + "ant-abcdefghijklmnopqrstuvwx d", "[key hidden]")
        assertEquals("a [key hidden] b [key hidden] c [key hidden] d", hidden)
        assertTrue(KeyShapes.hasKey("xai-" + "abcdefghijklmnopqrstuvwx"))
    }

    @Test fun masksTheMiddle() {
        val shown = KeyShapes.masked(new)
        assertTrue(shown.startsWith("AQ.Ab8"))
        assertTrue(shown.endsWith(new.takeLast(4)))
        assertFalse(shown.contains(new.substring(6, 14)))
        assertEquals("••••", KeyShapes.masked("short"))
    }
}
