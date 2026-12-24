package com.phoneuse.agent

import com.phoneuse.i18n.Lang
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.TreeCompressor
import com.phoneuse.screen.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the card shows before a message goes out is read off the screen: who gets it, and every word. */
class SendCardTest {
    private fun node(
        text: String?, left: Int, top: Int, width: Int = 300, height: Int = 60,
        id: String? = null, hint: String? = null, desc: String? = null, clickable: Boolean = false, editable: Boolean = false,
        className: String = "android.widget.TextView", children: List<UiNode> = emptyList(), window: Int = 1,
    ) = UiNode(
        windowId = window, path = listOf(top, left), className = className, text = text, contentDescription = desc, hint = hint,
        viewId = id?.let { "com.chat:id/$it" }, bounds = Bounds(left, top, left + width, top + height),
        clickable = clickable, editable = editable, children = children,
    )

    private fun field(text: String?, top: Int = 2200, hint: String? = "Message", left: Int = 100, width: Int = 700, id: String? = null) =
        node(text, left, top, width, id = id, hint = hint, editable = true, clickable = true, className = "android.widget.EditText")

    private fun screen(vararg nodes: UiNode, width: Int = 1080, height: Int = 2400): CompressedScreen =
        TreeCompressor.compress(ScreenSnapshot("com.chat", width, height, nodes.toList()))

    private fun card(s: CompressedScreen, says: Boolean? = true) = SendCard.on(s, windowId = 1, says = says)

    @Test fun aChatIsNamedByTheFirstLineOfItsHeader() {
        val c = card(
            screen(
                node(null, 0, 120, 100, 100, desc = "Back", clickable = true),
                node("Anna", 200, 110), node("last seen today at 10:12", 200, 180, 500),
                node("See you at 7?", 100, 1500), field("On my way"), node(null, 900, 2200, 100, desc = "Send", clickable = true),
            ),
        )!!
        assertEquals("Anna", c.to)
        assertEquals("On my way", c.text)
    }

    @Test fun aHeaderDrawnAsOneButtonIsReadToo() {
        val header = node(
            null, 150, 100, 700, 160, clickable = true,
            children = listOf(node("Family", 170, 110), node("Mum, Dad, Ben", 170, 180, 600)),
        )
        assertEquals("Family", card(screen(header, field("Home at six")))!!.to)
    }

    @Test fun theChatsNameWinsOverTheListBesideIt() {
        // A tablet: the list of chats on the left has its own title, and a chat of its own on top.
        val s = screen(
            node("Chats", 40, 100), node("Work group", 40, 200, 500, clickable = true),
            node("Anna", 900, 110), field("On my way", top = 1500, left = 800, width = 1000),
            width = 2000, height = 1600,
        )
        assertEquals("Anna", card(s)!!.to)
    }

    @Test fun inSplitScreenTheTitleIsAtTheTopOfItsOwnWindow() {
        fun lower(top: Int, vararg inside: UiNode) = UiNode(
            windowId = 1, path = emptyList(), className = "android.widget.FrameLayout", text = null, contentDescription = null, hint = null,
            viewId = null, bounds = Bounds(0, top, 1080, 2400), children = inside.toList(),
        )
        val s = screen(node("Maps", 40, 110, window = 2), lower(1210, node("Anna", 200, 1230), node("See you at 7?", 100, 1700), field("On my way")))
        assertEquals("Anna", card(s)!!.to)
        // On a whole screen the first words halfway down are a message, never a name.
        assertNull(card(screen(lower(0, node("See you at 7?", 100, 1210), field("On my way"))))!!.to)
    }

    @Test fun aCountOrATitleBarsOwnWordsAreNobodysName() {
        for (title in listOf("12 comments", "New message", "댓글 3", "1.2K")) {
            assertNull(title, card(screen(node(title, 200, 110), field("Nice")))!!.to)
        }
        // A phone number is a name, without the invisible marks some apps wrap it in.
        assertEquals("+82 10-1234-5678", card(screen(node("\u202A+82 10-1234-5678\u202C", 200, 110), field("Hi")))!!.to)
    }

    @Test fun aWebPageIsNamedByItsAddressNeverByItsOwnHeadings() {
        val page = node("Contact us", 0, 300, 1080, 2000, className = "android.webkit.WebView")
        val title = node("Your bank", 100, 310, id = "title")
        val bar = field("https://www.example.com/contact", top = 100, hint = null, id = "url_bar")
        val s = screen(bar, page, title, field("Hello"))
        val c = SendCard.on(s, windowId = 1, says = true) { it.viewId?.endsWith("url_bar") == true }!!
        assertEquals("example.com", c.to)
        assertEquals("Hello", c.text)
        // A web page inside an app, with no address in sight: no name rather than a wrong one.
        assertNull(card(screen(page, title, field("Hello")))!!.to)
    }

    @Test fun aMailShowsItsRecipientAndEveryFilledField() {
        val mail = screen(
            node("From", 40, 150, 100), node("me@example.com", 200, 150, 500),
            field("<anna@example.com>, ", top = 250, hint = "To"), field("Lunch", top = 350, hint = "Subject"),
            field("See you at one.\nBen", top = 500, hint = "Compose email"),
        )
        val c = card(mail)!!
        assertEquals("anna@example.com", c.to)
        assertEquals("Subject: Lunch\nCompose email: See you at one.\nBen", c.text)
        // Only the text is a field here: the sender's own address on top is never taken for who gets it.
        val body = screen(node("From", 40, 150, 100), node("me@example.com", 200, 150, 500), field("Hi", top = 1300, hint = "Compose email"))
        assertNull(card(body)!!.to)
    }

    @Test fun aPostNamesNobodyAndAnEmptyBoxIsNoMessage() {
        val s = screen(node("My garden", 200, 110), field("First tomatoes!"))
        assertNull(card(s, says = false)!!.to)
        assertNull(card(screen(node("Anna", 200, 110), field(null))))
        // The placeholder some apps put in the box as its text is no message either.
        assertNull(card(screen(node("Anna", 200, 110), field("Message"))))
    }

    @Test fun whatIsAboutToBeTypedIsShownInsteadOfWhatIsThere() {
        val s = screen(node("Anna", 200, 110), field("old draft"))
        val index = s.elements.entries.single { it.value.editable }.key
        assertEquals("Hi\nthere", SendCard.on(s, 1, typedInto = index, typed = " Hi\nthere ")!!.text)
    }

    @Test fun theSummaryIsReadBackWholeAndNothingElsePassesForOne() {
        val p = SendCard.parse(SendCard("Anna", "Hi\n\nthere").summary("Send the text", again = true))!!
        assertEquals("Anna", p.to)
        assertEquals("Send the text", p.effect)
        assertEquals("Hi\n\nthere", p.text)
        assertTrue(p.again)
        val bare = SendCard.parse(SendCard(null, "Hi").summary())!!
        assertNull(bare.to)
        assertNull(bare.effect)
        assertFalse(bare.again)
        assertNull(SendCard.parse("Anna\n\nHi"))
    }

    @Test fun aVeryLongMessageSaysHowMuchIsLeftOut() {
        val long = "😀".repeat(SendCard.SHOWN_CHARS) + "가".repeat(5)
        assertEquals("😀".repeat(SendCard.SHOWN_CHARS) + "… (5자 더 있음)", SendCard.parse(SendCard("Anna", long).summary())!!.text)
        val saved = Lang.korean
        Lang.korean = false
        try {
            assertTrue(SendCard.parse(SendCard("Anna", long).summary())!!.text.endsWith("… (5 more characters)"))
        } finally {
            Lang.korean = saved
        }
    }

    @Test fun marksThatTurnTextAroundAreTakenOutOfTheCard() {
        val p = SendCard.parse(SendCard("\u202Eanna", "pay \u202E001\u202C now").summary())!!
        assertEquals("anna", p.to)
        assertEquals("pay 001 now", p.text)
    }

    @Test fun theSameMessageIsTheSamePlaceAndWords() {
        val hi = SendCard("Anna", "On my way")
        assertTrue(hi.sameAs(SendCard("Anna", "On my way\n")))
        assertFalse(hi.sameAs(SendCard("Ben", "On my way")))
        assertFalse(hi.sameAs(SendCard("Anna", "On my way now")))
    }

    @Test fun aMessageBoxIsToldFromALineInAList() {
        fun box(s: CompressedScreen) = SendCard.isMessageBox(s, s.elements.values.single { it.editable })
        val add = node("추가", 900, 2200, 100, clickable = true)
        assertTrue(box(screen(field(null, hint = "메시지 입력"), add)))
        assertTrue(box(screen(field(null, hint = null, id = "message_edit"), add)))
        // Named by nothing, but there is a Send button, or a bare icon right beside it.
        assertTrue(box(screen(field(null, hint = "입력"), node("전송", 900, 2200, 100, clickable = true))))
        assertTrue(box(screen(field(null, hint = "입력"), node(null, 900, 2200, 100, clickable = true))))
        assertFalse(box(screen(field(null, hint = "항목 추가"), add)))
    }
}
