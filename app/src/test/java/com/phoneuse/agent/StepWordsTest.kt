package com.phoneuse.agent

import com.phoneuse.i18n.Lang
import com.phoneuse.model.InputItem
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.TreeCompressor
import com.phoneuse.screen.UiNode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/** What a person reads while the bot works: never a package, a number or a tool's name. */
class StepWordsTest {
    private val wasKorean = Lang.korean

    @Before fun english() {
        Lang.korean = false
        AppNames.lookup = { if (it == "com.android.settings") "Settings" else null }
    }

    @After fun restore() {
        Lang.korean = wasKorean
        AppNames.lookup = { null }
    }

    private fun screen(): CompressedScreen = TreeCompressor.compress(
        ScreenSnapshot(
            "test.app", 1080, 2400,
            listOf(
                UiNode(0, listOf(0), "android.widget.Button", "Display", null, null, null, Bounds(0, 300, 1080, 450), clickable = true),
                UiNode(0, listOf(1), "android.widget.EditText", null, "Search settings", null, null, Bounds(0, 100, 1080, 220), clickable = true, editable = true),
            ),
        ),
    )

    private fun words(tool: String, args: String, screen: CompressedScreen? = screen()) =
        StepWords.of(InputItem.FunctionCall("c", tool, args), screen, "short form")

    @Test fun anAppIsNamedAsThePhoneNamesItWhateverTheModelPassed() {
        assertEquals("Opening Settings", words("open_app", """{"package":"com.android.settings"}"""))
        assertEquals("Opening Settings", words("open_app", """{"name":"com.android.settings"}"""))
        assertEquals("Opening Settings", words("open_app", """{"name":"Settings"}"""))
        assertEquals("Opening Clock", words("open_app", """{"package":"com.some.deskclock","name":"Clock"}"""))
        // Not installed, no name given: the telling word, never the package.
        assertEquals("Opening Maps", words("open_app", """{"package":"com.google.android.apps.maps"}"""))
        assertEquals("Opening Instagram", words("open_app", """{"package":"com.instagram.android"}"""))
    }

    @Test fun aTapNamesWhatItTouchesAlsoAtAPoint() {
        val s = screen()
        val display = s.labels.entries.first { it.value.contains("Display") }.key
        assertEquals("Tapping “Display”", words("tap", """{"index":$display}""", s))
        assertEquals("Tapping “Display”", words("tap", """{"x":500,"y":380}""", s))
        assertEquals("Tapping the screen", words("tap", """{"x":500,"y":2000}""", s))
        assertEquals("Tapping the screen", words("tap", """{"index":99}""", null))
    }

    @Test fun typingNamesTheFieldNotTheText() {
        val s = screen()
        val field = s.elements.entries.first { it.value.editable }.key
        val said = words("type_text", """{"index":$field,"text":"my secret plan"}""", s)
        assertFalse(said, said.contains("secret"))
        assertEquals("Typing in “Search settings”", said)
    }

    @Test fun severalStepsReadAsTheFirstAndHowManyMore() {
        assertEquals(
            "Opening Settings, then 2 more steps",
            words("batch", """{"actions":[{"tool":"open_app","args":{"package":"com.android.settings"}},{"tool":"tap","args":{"target":"Display"}},{"tool":"tap","args":{"target":"Dark theme"}}]}"""),
        )
        assertEquals("Tapping “Display”", words("batch", """{"actions":[{"tool":"tap","args":{"target":"Display"}}]}"""))
    }

    @Test fun keysAndUnknownToolsAndBrokenArguments() {
        assertEquals("Going back", words("press_key", """{"key":"back"}"""))
        assertEquals("Scrolling down", words("scroll", """{"direction":"down"}"""))
        assertEquals("short form", words("some_connector_tool", """{"q":"x"}"""))
        assertEquals("short form", words("tap", "not json"))
    }
}
