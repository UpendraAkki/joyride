package com.phoneuse.overlay

import com.phoneuse.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandPlacementTest {
    private val area = Bounds(0, 100, 1080, 2300)
    private val margin = 24

    @Test fun aClearScreenPutsTheButtonInTheBottomRightCorner() {
        assertEquals((1080 - 24 - 150) to (2300 - 24 - 150), islandSpot(area, 150, 150, emptyList(), margin))
    }

    @Test fun aBottomBarPushesTheButtonAboveIt() {
        // A bottom navigation row across the screen: neither bottom corner is free.
        val nav = (0 until 5).map { Bounds(it * 216, 2140, it * 216 + 216, 2300) }
        val (x, y) = islandSpot(area, 150, 150, nav, margin)
        assertTrue("$x,$y", y + 150 <= 2140)
        assertTrue(nav.none { it.intersects(Bounds(x, y, x + 150, y + 150)) })
    }

    @Test fun theLeftEdgeIsTriedWhenTheRightOneIsTaken() {
        val rightColumn = Bounds(700, 100, 1080, 2300)
        val (x, _) = islandSpot(area, 150, 150, listOf(rightColumn), margin)
        assertEquals(24, x)
    }

    @Test fun aWideBarIsCentredAndClearsTheBottomRow() {
        val nav = Bounds(0, 2140, 1080, 2300)
        val (x, y) = islandSpot(area, 900, 160, listOf(nav), margin)
        assertEquals(90, x)
        assertTrue("$y", y + 160 <= 2140)
    }

    @Test fun whereTheUserDraggedItWinsAndStaysOnScreen() {
        assertEquals(300 to 900, islandSpot(area, 150, 150, listOf(Bounds(0, 0, 1080, 2300)), margin, userAt = 300 to 900))
        assertEquals((1080 - 150) to 100, islandSpot(area, 150, 150, emptyList(), margin, userAt = 5000 to -40))
        // The wide bar keeps only the height the user chose.
        assertEquals(90 to 700, islandSpot(area, 900, 160, emptyList(), margin, userAt = 10 to 700))
    }

    @Test fun nowhereClearFallsBackToTheBottomRightCorner() {
        val everything = Bounds(0, 0, 1080, 2400)
        assertEquals((1080 - 24 - 150) to (2300 - 24 - 150), islandSpot(area, 150, 150, listOf(everything), margin))
    }
}
