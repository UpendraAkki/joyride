package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScrollMeasureTest {
    private val area = Bounds(0, 200, 1080, 2200)

    private fun screen(vararg items: Pair<String, Bounds>): CompressedScreen {
        val elements = LinkedHashMap<Int, UiNode>()
        val labels = LinkedHashMap<Int, String>()
        items.forEachIndexed { i, (text, b) ->
            elements[i + 1] = UiNode(0, emptyList(), "android.widget.TextView", text, null, null, null, b)
            labels[i + 1] = text
        }
        return CompressedScreen("", elements, labels, "app", labels, 1080, 2400)
    }

    private fun row(top: Int, h: Int = 100) = Bounds(40, top, 1000, top + h)

    @Test fun theSameTextsMovingTogetherGiveTheScroll() {
        val before = screen("A" to row(500), "B" to row(900), "C" to row(1500))
        val after = screen("A" to row(260), "B" to row(660), "C" to row(1260), "D" to row(1900))
        assertEquals(240, ScrollMeasure.byNodes(before, after, area))
    }

    @Test fun aHeaderThatStaysPutIsOutvoted() {
        val before = screen("Header" to row(300), "A" to row(800), "B" to row(1200))
        val after = screen("Header" to row(300), "A" to row(400), "B" to row(800))
        assertEquals(400, ScrollMeasure.byNodes(before, after, area))
    }

    @Test fun nothingMovedIsZero() {
        val s = screen("A" to row(500), "B" to row(900))
        assertEquals(0, ScrollMeasure.byNodes(s, s, area))
    }

    @Test fun halfShownTextsDoNotCount() {
        // Cut by the list's top edge: its bounds are clipped, so its move says nothing.
        val before = screen("A" to row(150, 200))
        val after = screen("A" to row(150, 120))
        assertNull(ScrollMeasure.byNodes(before, after, area))
    }

    @Test fun repeatedTextsAreLeftOut() {
        val before = screen("Like" to row(500), "Like" to row(900))
        val after = screen("Like" to row(300), "Like" to row(700))
        assertNull(ScrollMeasure.byNodes(before, after, area))
    }

    private fun picture(rows: Int, seed: Int): IntArray {
        val r = java.util.Random(seed.toLong())
        return IntArray(rows * ScrollMeasure.BANDS) { r.nextInt(256) }
    }

    @Test fun thePictureGivesTheShiftWhenThereIsNoText() {
        val page = picture(3000, 7)
        val shift = 437
        val rows = 1000
        val before = page.copyOfRange(0, rows * ScrollMeasure.BANDS)
        val after = page.copyOfRange(shift * ScrollMeasure.BANDS, (shift + rows) * ScrollMeasure.BANDS)
        assertEquals(shift, ScrollMeasure.byRows(before, after, rows))
    }

    @Test fun aStillPictureIsZero() {
        val p = picture(800, 3)
        assertEquals(0, ScrollMeasure.byRows(p, p, 800))
    }

    @Test fun aPlainAreaCannotBeMeasured() {
        val flat = IntArray(800 * ScrollMeasure.BANDS) { 200 }
        val other = IntArray(800 * ScrollMeasure.BANDS) { 90 }
        assertNull(ScrollMeasure.byRows(flat, other, 800))
    }
}
