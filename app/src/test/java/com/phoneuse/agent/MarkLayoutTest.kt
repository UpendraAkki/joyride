package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkLayoutTest {
    private val measure: (String) -> Float = { it.length * 10f }

    @Test fun tagsSitAtTheTopLeftOfTheirElementScaledToTheImage() {
        val tags = MarkLayout.place(listOf(ScreenMark(7, Bounds(200, 400, 600, 800))), 0.5f, 540, 1200, measure)
        val t = tags.single()
        assertEquals("7", t.label)
        assertEquals(100f, t.box.left)
        assertEquals(200f, t.box.top)
        assertEquals(t.box.left, t.tag.left)
        assertEquals(t.box.top, t.tag.top)
    }

    @Test fun aTagThatWouldCoverAnotherMovesToAFreeCorner() {
        val marks = listOf(ScreenMark(1, Bounds(0, 0, 1080, 300)), ScreenMark(2, Bounds(0, 0, 500, 100)))
        val tags = MarkLayout.place(marks, 1f, 1080, 2400, measure)
        assertFalse(tags[0].tag.overlaps(tags[1].tag))
    }

    // A paint program's tools on the phone: 75 px each, two in a row, no words, and the tag over most of each.
    @Test fun smallIconsWithoutWordsAreShownAgainBesideThePicture() {
        val tools = (0 until 16).map { i ->
            val x = 12 + 75 * (i % 2)
            val y = 335 + 75 * (i / 2)
            ScreenMark(i + 9, Bounds(x, y, x + 75, y + 75), named = false)
        }
        val others = listOf(ScreenMark(1, Bounds(0, 278, 87, 332)), ScreenMark(2, Bounds(0, 275, 1080, 2352), named = false))
        val scale = 1280f / 2400
        val icons = MarkLayout.closeUps(others + tools, scale, 576, 1280, measure)
        assertEquals(tools.map { it.index }, icons.map { it.index })
        for (i in icons) {
            assertTrue(i.icon.left >= 576f && i.icon.bottom <= 1280f && i.textX + measure(i.index.toString()) <= i.icon.left)
            assertTrue(i.icon.right - i.icon.left > 75 * scale)
        }
        for (a in icons) for (b in icons) if (a !== b) assertFalse(a.icon.overlaps(b.icon))
        // The same buttons with names, or large ones, need nothing.
        assertTrue(MarkLayout.closeUps(tools.map { it.copy(named = true) }, scale, 576, 1280, measure).isEmpty())
        assertTrue(MarkLayout.closeUps(others, scale, 576, 1280, measure).isEmpty())
    }

    @Test fun tagsStayInsideTheImageAndEmptyElementsGetNone() {
        val marks = listOf(ScreenMark(1, Bounds(1070, 2390, 1200, 2600)), ScreenMark(2, Bounds(5, 5, 5, 50)))
        val tags = MarkLayout.place(marks, 1f, 1080, 2400, measure)
        assertEquals(listOf(1), tags.map { it.index })
        val t = tags.single().tag
        assertTrue(t.left >= 0 && t.top >= 0 && t.right <= 1080 && t.bottom <= 2400)
    }
}
