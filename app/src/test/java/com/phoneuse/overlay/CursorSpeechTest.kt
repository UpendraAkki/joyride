package com.phoneuse.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CursorSpeechTest {

    // --- showMs: how long the card shows a final reply ---

    @Test fun aShortReplyIsTypedThenHeldToRead() {
        // 3 characters at 11 ms, then a second to look plus 40 ms a character to read.
        assertEquals(33L + 1_000L + 120L, showMs("Hi."))
    }

    @Test fun aLongerReplyIsHeldLongerToRead() {
        val text = "x".repeat(100)
        assertEquals(100L * 11 + 1_000L + 100L * 40, showMs(text))
    }

    @Test fun aReplyOfSeveralPagesAddsUpEveryPage() {
        val sentence = "A" + "a".repeat(78) + "."
        val text = "$sentence $sentence"
        assertEquals(2, cardPages(text).size)
        assertEquals(2 * (80L * 11 + 1_000L + 80L * 40), showMs(text))
    }

    @Test fun showMsCountsThePlainWordsNotTheMarkdown() {
        assertEquals(showMs("Hi."), showMs("**Hi.**"))
        assertEquals(showMs("Open Settings"), showMs("## Open [Settings](https://example.com)"))
    }

    @Test fun nothingToShowTakesNoTime() {
        assertEquals(0L, showMs(""))
        assertEquals(0L, showMs("   \n  "))
    }

    // --- cardPages: a reply cut into card-sized pages ---

    @Test fun aShortTextIsOnePage() {
        assertEquals(listOf("Hello there."), cardPages("  Hello   there. "))
        assertEquals(emptyList<String>(), cardPages("   "))
    }

    @Test fun sentencesShareAPageWhileTheyFit() {
        assertEquals(listOf("One. Two.", "Three."), cardPages("One. Two. Three.", max = 10))
    }

    @Test fun aSentenceLongerThanAPageIsCutAtAWord() {
        assertEquals(
            listOf("alpha beta…", "gamma delta…", "epsilon"),
            cardPages("alpha beta gamma delta epsilon", max = 12),
        )
    }

    @Test fun aSentenceJustOverAPageSplitsEvenlyNotIntoAPageAndAStrayTail() {
        val reply = "Construction of the Eiffel Tower started in 1887 (lasting until 1889), as stated in the opening " +
            "paragraph of the Wikipedia page."
        val pages = cardPages(reply)
        assertEquals(2, pages.size)
        assertTrue(pages.toString(), pages.all { it.length in 45..PAGE_CHARS + 1 })
        assertEquals(reply.split(' ').size, pages.sumOf { it.split(' ').size })
    }

    @Test fun noPageIsLongerThanACard() {
        val text = (1..40).joinToString(" ") { "Sentence number $it is here." }
        val pages = cardPages(text)
        assertTrue(pages.size > 1)
        assertTrue(pages.all { it.length <= PAGE_CHARS + 1 })
        // Nothing is lost: the pages hold every word.
        assertEquals(text.split(' ').size, pages.sumOf { it.split(' ').size })
    }

    @Test fun anEmojiIsNeverCutInHalf() {
        val pages = cardPages("abcd\uD83D\uDE00efgh", max = 5)
        assertEquals("abcd…", pages.first())
        for (page in pages) {
            assertFalse(page.first().isLowSurrogate())
            assertFalse(page.trimEnd('…').last().isHighSurrogate())
        }
    }

    // --- plainText: Markdown as plain words for the card ---

    @Test fun emphasisCodeAndStrikeMarksGo() {
        assertEquals("Done. Your alarm is set for 7:00.", plainText("**Done.** Your alarm is set for *7:00*."))
        assertEquals("Tap Wi-Fi then really save", plainText("Tap `Wi-Fi` then __really__ save"))
        assertEquals("old new", plainText("~~old~~ new"))
        assertEquals("really good", plainText("_really_ good"))
    }

    @Test fun underscoresAndStarsInsideWordsStay() {
        assertEquals("snake_case_name stays", plainText("snake_case_name stays"))
        assertEquals("2*3*4 is 24", plainText("2*3*4 is 24"))
    }

    @Test fun headingsAndListsBecomeSentences() {
        assertEquals(
            "Steps. Open Settings. Tap Wi-Fi",
            plainText("## Steps\n1. Open **Settings**\n2. Tap `Wi-Fi`"),
        )
        assertEquals("Done. Your alarm is set for 7:00. Snooze: 5 min", plainText("**Done.** Your alarm is set for *7:00*.\n\n- Snooze: 5 min"))
        assertEquals("Note this", plainText("> Note this"))
    }

    @Test fun linksAndImagesBecomeTheirText() {
        assertEquals("See the docs and logo", plainText("See [the docs](https://x.y/z) and ![logo](a.png)"))
        assertEquals("Mail https://x.y", plainText("Mail <https://x.y>"))
    }

    @Test fun tablesBecomeTheirCells() {
        assertEquals("Name, Time. Gym, 7pm", plainText("| Name | Time |\n|---|---|\n| Gym | 7pm |"))
    }

    @Test fun codeFencesKeepTheirContents() {
        assertEquals("Run this: val x = 1. Done", plainText("Run this:\n```kotlin\nval x = 1\n```\nDone"))
    }

    @Test fun linesRunTogetherAsSentences() {
        assertEquals("Above. Below", plainText("Above\n---\nBelow"))
        assertEquals("this line continues here", plainText("this line\ncontinues here"))
        assertEquals("One two", plainText("One<br>two"))
    }

    @Test fun plainTextIsLeftAsItIs() {
        val plain = "Hello, world. It's 7:00 and all set!"
        assertEquals(plain, plainText(plain))
        assertEquals(plain, plainText(plainText(plain)))
        assertEquals("", plainText("   "))
    }

    // --- snippet: unchanged ---

    @Test fun aSnippetIsTheFirstSentence() {
        assertEquals("First one.", snippet("First one. Second."))
        assertTrue(snippet("word ".repeat(60)).endsWith("…"))
    }

    // --- RunPages: what a held run card pages through ---

    @Test fun aHoldStartsOnTheLatestLine() {
        val run = RunPages.of(listOf("Hi.", "Done. All set."), asking = null)
        assertEquals(listOf("Hi.", "Done. All set."), run.pages)
        assertEquals(1, run.lastStart)
        assertEquals(2, run.askStart)
        assertEquals(1, run.start(speech = null, asking = false))
    }

    @Test fun aHoldOnALongReplyStartsOnThePageShowing() {
        val sentence = "A" + "a".repeat(78) + "."
        val run = RunPages.of(listOf("Hi.", "$sentence $sentence"), asking = null)
        assertEquals(3, run.pages.size)
        val second = Speech(sentence, sentence, null, key = 2_001, page = 1, pages = 2, whole = true)
        assertEquals(2, run.start(second, asking = false))
    }

    @Test fun aHoldDuringAQuestionStartsOnTheQuestion() {
        val run = RunPages.of(listOf("Hi."), asking = "Go on?")
        assertEquals(listOf("Hi.", "Go on?"), run.pages)
        assertEquals(1, run.start(speech = null, asking = true))
    }

    @Test fun nothingSaidHasNoPages() {
        val run = RunPages.of(emptyList(), asking = null)
        assertTrue(run.pages.isEmpty())
        assertEquals(0, run.start(speech = null, asking = false))
    }
}
