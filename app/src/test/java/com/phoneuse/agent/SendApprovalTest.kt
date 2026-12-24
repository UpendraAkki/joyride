package com.phoneuse.agent

import com.phoneuse.model.InputItem
import com.phoneuse.risk.RiskCategory
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.TreeCompressor
import com.phoneuse.screen.UiNode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every message shows who gets it and all of its words once before it goes out, and a yes is for that message alone. */
class SendApprovalTest {
    private fun node(
        text: String?, left: Int, top: Int, width: Int = 300, hint: String? = null, clickable: Boolean = false, editable: Boolean = false,
    ) = UiNode(
        windowId = 1, path = listOf(top, left), className = if (editable) "android.widget.EditText" else "android.widget.TextView",
        text = text, contentDescription = null, hint = hint, viewId = null,
        bounds = Bounds(left, top, left + width, top + 60), clickable = clickable, editable = editable,
    )

    /** A chat with [name] on top (none when null) and [draft] waiting in its box. */
    private fun chat(name: String?, draft: String? = null, app: String = "com.chat", button: String = "보내기") = ScreenSnapshot(
        app, 1080, 2400,
        listOfNotNull(
            name?.let { node(it, 100, 120) }, node("오늘 몇 시에 와?", 100, 1200),
            node(draft, 100, 2200, 700, hint = "메시지 입력", clickable = true, editable = true),
            node(button, 850, 2200, 200, clickable = true),
        ),
    )

    private fun list(draft: String? = null) = ScreenSnapshot(
        "com.list", 1080, 2400,
        listOf(
            node("장보기", 100, 120), node(draft, 100, 2200, 700, hint = "항목 추가", clickable = true, editable = true),
            node("추가", 850, 2200, 200, clickable = true),
        ),
    )

    private class Phone(start: ScreenSnapshot, val gate: FakeUserGate = FakeUserGate(), mode: ConfirmMode = ConfirmMode.AUTO, inline: Boolean = false, trust: Boolean = true) {
        var now = start
        val dev = FakeDeviceController(listOf(start)).also { d -> d.snapshotHook = { now } }
        val ex = ToolExecutor(dev, gate, confirmMode = mode, inlineRisk = inline, trustUserAuthorized = trust)

        private val screen: CompressedScreen get() = TreeCompressor.compress(now)

        suspend fun tapSend(extra: String = "", label: String = "보내기"): ToolResult {
            val s = screen
            val i = s.elements.entries.single { it.value.text == label }.key
            return ex.execute(InputItem.FunctionCall("c", "tap", """{"index":$i$extra}"""), s)
        }

        suspend fun type(text: String, submit: Boolean = false, extra: String = ""): ToolResult {
            val s = screen
            val i = s.elements.entries.single { it.value.editable }.key
            return ex.execute(InputItem.FunctionCall("c", "type_text", """{"index":$i,"text":"$text","submit":$submit$extra}"""), s)
        }

        val cards: List<SendCard.Parts> get() = gate.confirms.map { (category, summary) ->
            assertEquals(RiskCategory.SEND, category)
            SendCard.parse(summary)!!
        }
        val sends: Int get() = dev.calls.count { it.startsWith("tap(") || it == "imeEnter()" }
    }

    @Test fun aMessageShowsWhoGetsItAndEveryWordHoweverClearlyItWasAskedFor() = runTest {
        val p = Phone(chat("엄마", "곧 가\n기다려"))
        p.ex.userSaid("엄마한테 \"곧 가 기다려\" 라고 보내줘")
        assertTrue(p.tapSend(""","user_authorized":true""").output.startsWith("OK"))
        val card = p.cards.single()
        assertEquals("엄마", card.to)
        assertEquals("곧 가\n기다려", card.text)
        assertFalse(card.again)
        assertEquals(1, p.sends)
    }

    @Test fun aNoSendsNothingAndTheNextTryAsksAgain() = runTest {
        val p = Phone(chat("엄마", "곧 가"))
        p.gate.confirmResult = false
        assertEquals("CANCELLED by user", p.tapSend().output)
        assertEquals("CANCELLED by user", p.tapSend().output)
        assertEquals(2, p.cards.size)
        assertEquals(0, p.sends)
        val typed = Phone(chat("엄마"))
        typed.gate.confirmResult = false
        assertEquals("CANCELLED by user", typed.type("곧 가", submit = true).output)
        assertTrue(typed.dev.calls.none { it.startsWith("setText") })
    }

    @Test fun enterThatOnlyBreaksTheLineThenSendIsOneCard() = runTest {
        val p = Phone(chat("엄마"))
        assertTrue(p.type("곧 가", submit = true).output.startsWith("OK"))
        p.now = chat("엄마", "곧 가\n")
        assertTrue(p.tapSend().output.startsWith("OK"))
        assertEquals("곧 가", p.cards.single().text)
        assertEquals(2, p.sends)
    }

    @Test fun aSendThatMissedIsTriedOnceMoreWithoutAskingTwice() = runTest {
        val p = Phone(chat("엄마", "곧 가"))
        repeat(2) { assertTrue(p.tapSend().output.startsWith("OK")) }
        assertEquals(1, p.cards.size)
        // Still there after that: the person hears about it.
        p.tapSend()
        assertEquals(2, p.cards.size)
        // Where the screen names nobody, another chat could hold the same words: every try asks.
        val nameless = Phone(chat(null, "곧 가"))
        repeat(2) { nameless.tapSend() }
        assertEquals(2, nameless.cards.size)
        assertNull(nameless.cards.first().to)
    }

    @Test fun aChangedTextAsksAgain() = runTest {
        val p = Phone(chat("엄마", "곧 가"))
        p.tapSend()
        assertTrue(p.type("30분 뒤에 가").output.startsWith("OK"))
        assertEquals("writing a draft asks nothing", 1, p.cards.size)
        p.now = chat("엄마", "30분 뒤에 가")
        p.tapSend()
        assertEquals(listOf("곧 가", "30분 뒤에 가"), p.cards.map { it.text })
        assertTrue(p.cards.none { it.again })
    }

    @Test fun theYesIsForThatChatAndThatAppOnly() = runTest {
        val p = Phone(chat("엄마", "곧 가"))
        p.tapSend()
        p.now = chat("김부장", "곧 가")
        p.tapSend()
        p.now = chat("엄마", "곧 가", app = "com.other")
        p.tapSend()
        assertEquals(listOf("엄마", "김부장", "엄마"), p.cards.map { it.to })
    }

    @Test fun theSameWordsAfterTheyWentOutAskOnceMoreAndSaySo() = runTest {
        val p = Phone(chat("엄마", "곧 가"))
        p.tapSend()
        // It went out: the box is empty again.
        p.now = chat("엄마")
        p.type("곧 가", submit = true)
        assertEquals(listOf(false, true), p.cards.map { it.again })
    }

    @Test fun aChatThatChangedUnderTheCardGetsNothing() = runTest {
        var now = chat("엄마", "곧 가")
        val gate = object : UserGate {
            override suspend fun confirm(category: RiskCategory, summary: String): Boolean {
                now = chat("김부장", "곧 가")
                return true
            }
            override suspend fun ask(question: String, options: List<String>) = ""
            override suspend fun handToUser(reason: String) = Unit
        }
        val dev = FakeDeviceController(listOf(now)).also { d -> d.snapshotHook = { now } }
        val screen = TreeCompressor.compress(now)
        val send = screen.elements.entries.single { it.value.text == "보내기" }.key
        val r = ToolExecutor(dev, gate).execute(InputItem.FunctionCall("c", "tap", """{"index":$send}"""), screen)
        assertTrue(r.output, r.output.startsWith("STOPPED"))
        assertTrue(dev.calls.none { it.startsWith("tap(") })
    }

    @Test fun theNameComesFromTheScreenNeverFromTheModel() = runTest {
        val p = Phone(chat("김부장", "곧 가"), inline = true)
        p.gate.confirmResult = false
        p.tapSend(""","risk":"send","effect":"\uE005엄마에게 보내기"""")
        val card = p.cards.single()
        assertEquals("김부장", card.to)
        assertEquals("엄마에게 보내기", card.effect)
    }

    @Test fun aPostNamesNobody() = runTest {
        val p = Phone(chat("내 정원", "첫 토마토!", button = "등록"))
        p.tapSend(label = "등록")
        assertNull(p.cards.single().to)
        assertEquals("첫 토마토!", p.cards.single().text)
    }

    @Test fun aLineTheUserGaveGoesIntoAListWithoutACard() = runTest {
        val claim = ""","user_authorized":true"""
        val p = Phone(list())
        p.ex.userSaid("장보기 목록에 우유 추가해 줘")
        p.ex.markThirdParty()
        assertTrue(p.type("우유", submit = true, extra = claim).output.startsWith("OK"))
        assertTrue(p.gate.confirms.isEmpty())
        // Not without the claim, not for words nobody gave, and not in a chat.
        p.type("우유", submit = true)
        p.type("현금", submit = true, extra = claim)
        assertEquals(2, p.cards.size)
        val inChat = Phone(chat("엄마"))
        inChat.ex.userSaid("장보기 목록에 우유 추가해 줘")
        inChat.type("우유", submit = true, extra = claim)
        assertEquals(1, inChat.cards.size)
        // A run nobody typed (a card's button, a suggestion written from the screen), and "ask about everything".
        for (other in listOf(Phone(list(), trust = false), Phone(list(), mode = ConfirmMode.STRICT))) {
            other.ex.userSaid("장보기 목록에 우유 추가해 줘")
            other.type("우유", submit = true, extra = claim)
            assertEquals(1, other.cards.size)
        }
    }

    @Test fun fullAccessShowsNoCardForAMessage() = runTest {
        val p = Phone(chat("엄마", "곧 가"), mode = ConfirmMode.FULL_ACCESS)
        assertTrue(p.tapSend().output.startsWith("OK"))
        assertTrue(p.gate.confirms.isEmpty())
    }
}
