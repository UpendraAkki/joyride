package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.UiNode
import org.junit.Assert.assertEquals
import org.junit.Test

class ResultPictureTest {
    private fun node(b: Bounds) = UiNode(0, emptyList(), "android.widget.TextView", "x", null, null, null, b)

    private val screen = CompressedScreen(
        text = "",
        elements = mapOf(1 to node(Bounds(300, 700, 800, 800)), 2 to node(Bounds(0, 0, 1000, 2000)), 3 to node(Bounds(300, 1190, 800, 1400))),
        labels = mapOf(1 to "Total", 2 to "Page", 3 to "Next"),
        packageName = "app",
        fullLabels = emptyMap(),
        displayWidth = 1000,
        displayHeight = 2000,
    )

    @Test fun nothingInParticularIsTheWholeScreen() {
        assertEquals(Bounds(0, 0, 1000, 2000), ResultPicture.crop(screen, null))
    }

    @Test fun aTextCutThroughAtTheEdgeIsTakenWholeAndOneBarelyTouchedIsNot() {
        // The box ends in the middle of "Total" and just reaches "Next".
        assertEquals(Bounds(270, 670, 830, 1230), ResultPicture.crop(screen, Bounds(300, 740, 800, 1200)))
    }

    @Test fun aSmallThingIsShownWithWhatIsAroundIt() {
        val c = ResultPicture.crop(screen, Bounds(10, 1900, 60, 1950))
        assertEquals(500, c.right - c.left)
        assertEquals(240, c.bottom - c.top)
        assertEquals(0, c.left)
        assertEquals(2000, c.bottom)
    }

    @Test fun anAlmostFullRowGetsTheFullWidth() {
        val c = ResultPicture.crop(screen, Bounds(60, 1000, 900, 1150))
        assertEquals(0 to 1000, c.left to c.right)
    }

    @Test fun anUnknownWordIsNoPicture() {
        assertEquals(ResultPicture.PART, ResultPicture.of(" Part "))
        assertEquals(ResultPicture.NONE, ResultPicture.of("yes"))
        assertEquals(ResultPicture.NONE, ResultPicture.of(null))
    }
}
