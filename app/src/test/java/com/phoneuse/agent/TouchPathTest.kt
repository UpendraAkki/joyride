package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TouchPathTest {
    private fun plan(vararg strokes: List<Int>, smooth: Boolean = false, hold: Boolean = false, together: Boolean = false) =
        TouchPaths.ofPoints(strokes.toList(), 1080, 2400, smooth, hold, together)

    @Test fun theFingerPassesThroughEveryPointAsked() {
        val asked = listOf(100, 200, 500, 900, 900, 300)
        assertEquals(listOf(100 to 200, 500 to 900, 900 to 300), plan(asked).strokes.single().points)
        val curved = plan(asked, smooth = true).strokes.single().points
        assertTrue(curved.containsAll(listOf(100 to 200, 500 to 900, 900 to 300)))
        assertTrue(curved.size > 10)
    }

    @Test fun theCursorIsWhereTheFingerIs() {
        val corner = TouchStroke(listOf(0 to 0, 300 to 0, 300 to 100), 400)
        assertEquals(0f to 0f, corner.at(0f))
        assertEquals(200f to 0f, corner.at(0.5f))
        assertEquals(300f to 50f, corner.at(0.875f))
        assertEquals(300f to 100f, corner.at(1f))
        assertEquals(40f to 50f, TouchStroke(listOf(40 to 50), 60).at(0.7f))
        assertEquals(40f to 50f, TouchStroke(listOf(40 to 50, 40 to 50), 60).at(0.7f))
    }

    @Test fun theFingerRestsBeforeItLiftsUnlessItFlicks() {
        val line = TouchStroke(listOf(100 to 100, 100 to 500), 500)
        val rested = line.resting()
        assertTrue("${rested.ms}", rested.ms - line.ms in 140..160)
        // At the end in the time it always took, and then no more than a pixel from there.
        assertEquals(500f, rested.at(line.ms.toFloat() / rested.ms).second, 3f)
        assertTrue(rested.points.drop(1).all { (x, y) -> y == 500 && x in 99..100 })
        assertEquals(100 to 500, rested.points.last())
        val flick = TouchStroke(listOf(100 to 100, 100 to 900), 200)
        assertEquals(flick, flick.resting())
        val tap = TouchStroke(listOf(100 to 100), 60)
        assertEquals(tap, tap.resting())
    }

    @Test fun theSamePointTwiceIsADoubleTap() {
        val g = plan(listOf(300, 300), listOf(300, 300)).gestures(20).single()
        val gap = g[1].startMs - (g[0].startMs + g[0].stroke.ms)
        // Android takes a second touch 40 to 300 ms later for a double tap.
        assertTrue("$gap", gap in 40..300)
    }

    @Test fun manyStrokesAreSplitAndFingersTogetherAreNot() {
        val dots = Array(45) { listOf(10 * it + 100, 500) }
        val parts = plan(*dots).gestures(20)
        assertEquals(listOf(20, 20, 5), parts.map { it.size })
        assertTrue(parts.all { it.first().startMs == 0L })
        assertEquals(listOf(0L, 0L), plan(listOf(200, 900), listOf(800, 900), together = true).gestures(20).single().map { it.startMs })
    }

    @Test fun whatCannotBeDoneIsSaidNotMoved() {
        assertThrows(ArgException::class.java) { plan(listOf(1200, 300)) }
        assertThrows(ArgException::class.java) { plan(listOf(1, 2, 3)) }
        assertThrows(ArgException::class.java) { plan() }
        assertThrows(ArgException::class.java) { plan(listOf(200, 300), hold = true) }
        assertThrows(ArgException::class.java) { plan(*Array(61) { listOf(200, 300) }) }
    }

    @Test fun aZigzagCoversItsBoxAndNothingElse() {
        val box = Bounds(200, 800, 900, 1300)
        val p = TouchPaths.ofShape("zigzag", box, 60).strokes.single().points
        assertTrue(p.all { (x, y) -> x in 200 until 900 && y in 800 until 1300 })
        assertTrue(p.zipWithNext().all { (a, b) -> abs(a.first - b.first) > 600 && b.second - a.second in 1..70 })
        assertTrue(p.first().second < 840 && p.last().second > 1260)
    }

    @Test fun aCircleIsClosedAndInsideItsBox() {
        val p = TouchPaths.ofShape("circle", Bounds(100, 100, 501, 501), 60).strokes.single().points
        assertEquals(p.first(), p.last())
        assertTrue(p.all { (x, y) -> abs(Math.hypot(x - 300.0, y - 300.0) - 200) < 2 })
    }

    @Test fun theRulerCountsScreenPixels() {
        assertEquals(listOf(200, 400, 600, 800), MarkLayout.ruler(1080))
    }

    // ---- where a scroll goes -------------------------------------------------------------------

    private fun list(b: Bounds, horizontal: Boolean = false, more: Boolean = true) = UiNode(
        windowId = 0, path = listOf(0), className = null, text = null, contentDescription = null, hint = null, viewId = null,
        bounds = b, scrollable = true, moreAfter = more, horizontal = horizontal,
    )

    private fun screen(vararg nodes: UiNode) =
        CompressedScreen("", nodes.withIndex().associate { it.index + 1 to it.value }, emptyMap(), "launcher", emptyMap(), 1080, 2400)

    private val widget = Bounds(60, 200, 700, 700)
    private val pages = Bounds(0, 0, 1080, 2400)

    @Test fun aScrollOnTheHomeScreenGoesIntoTheWidgetsList() {
        val home = screen(list(pages, horizontal = true), list(widget))
        assertEquals(2 to widget, ScrollArea.small("down", home))
        // Its end is reached, or the home pages are meant: nothing small to scroll.
        assertNull(ScrollArea.small("down", screen(list(pages, horizontal = true), list(widget, more = false))))
        assertNull(ScrollArea.small("right", home))
    }

    @Test fun aPageThatFillsTheScreenIsScrolledAsBefore() {
        assertNull(ScrollArea.small("down", screen(list(Bounds(0, 200, 1080, 2300)), list(widget))))
    }

    @Test fun aPointFindsTheListThatMovesThatWay() {
        val row = Bounds(0, 900, 1080, 1200)
        val page = Bounds(0, 200, 1080, 2300)
        val s = screen(list(page), list(row, horizontal = true))
        assertEquals(page, ScrollArea.at(500, 1000, "down", s))
        assertEquals(row, ScrollArea.at(500, 1000, "right", s))
        assertNull(ScrollArea.at(500, 100, "down", s))
    }
}
