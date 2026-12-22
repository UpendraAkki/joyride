package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FinishPointTest {
    private fun node(b: Bounds) = UiNode(0, emptyList(), "android.widget.TextView", "x", null, null, null, b)

    private val price = Bounds(100, 600, 500, 700)
    private val screen = CompressedScreen(
        text = "",
        elements = mapOf(3 to node(price), 4 to node(Bounds(0, 0, 1080, 2400))),
        labels = emptyMap(),
        packageName = "app",
        fullLabels = emptyMap(),
        displayWidth = 1000,
        displayHeight = 2000,
    )

    @Test fun anElementNumberGivesItsExactBounds() {
        assertEquals(price, FinishPoint.resolve(screen, 3, null))
    }

    @Test fun theWholePageIsNotAThingToPointAt() {
        assertNull(FinishPoint.resolve(screen, 4, null))
    }

    @Test fun anUnknownNumberFallsBackToTheBox() {
        assertEquals(Bounds(200, 200, 400, 300), FinishPoint.resolve(screen, 99, listOf(100.0, 200.0, 150.0, 400.0)))
    }

    @Test fun aBoxIsScaledFromThousandthsToPixels() {
        // [ymin, xmin, ymax, xmax] in 0..1000 of a 1000 x 2000 screen.
        assertEquals(Bounds(500, 1000, 700, 1400), FinishPoint.resolve(screen, null, listOf(500.0, 500.0, 700.0, 700.0)))
    }

    @Test fun aBoxCloseToAnElementSnapsToItsEdges() {
        // Close to the price's 100..500 x 600..700, but a few pixels off.
        assertEquals(price, FinishPoint.resolve(screen, null, listOf(302.0, 98.0, 352.0, 505.0)))
    }

    @Test fun malformedBoxesAreDropped() {
        assertNull(FinishPoint.resolve(screen, null, listOf(500.0, 500.0, 400.0, 700.0)))
        assertNull(FinishPoint.resolve(screen, null, listOf(500.0, 500.0, 1700.0, 700.0)))
        assertNull(FinishPoint.resolve(screen, null, listOf(1.0, 2.0, 3.0)))
    }

    @Test fun noScreenNoPoint() {
        assertNull(FinishPoint.resolve(null, 3, null))
        assertNull(FinishPoint.resolve(screen.copyBlocked(), 3, null))
    }

    private fun CompressedScreen.copyBlocked() = CompressedScreen(
        text, elements, labels, packageName, fullLabels, displayWidth, displayHeight, captureBlocked = true,
    )
}
