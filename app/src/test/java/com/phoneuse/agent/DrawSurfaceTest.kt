package com.phoneuse.agent

import com.phoneuse.model.InputItem
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.TreeCompressor
import com.phoneuse.screen.UiNode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A drawing app as it was on the phone: a white canvas 268 px wide, and beside it a colour picker and its buttons. */
class DrawSurfaceTest {
    private class Page(private val ink: TouchPlan? = null) : ScreenFrame {
        override val width = 1080
        override val height = 2400
        override fun rows(box: Bounds) = IntArray((box.bottom - box.top) * ScrollMeasure.BANDS)
        override fun jpeg(top: Int, bottom: Int): ByteArray? = null
        override fun recycle() {}
        private val line = ink?.strokes.orEmpty().flatMap { s -> (0..400).map { s.at(it / 400f) } }.map { (x, y) -> x.toInt() to y.toInt() }
        override fun color(x: Int, y: Int): Int = when {
            x < 268 -> if (line.any { (a, b) -> kotlin.math.abs(a - x) <= 5 && kotlin.math.abs(b - y) <= 5 }) 0 else 0xFFFFFF
            y in 800..1400 -> (x % 256 shl 16) or (y % 256 shl 8)
            else -> if ((x / 9 + y / 9) % 2 == 0) 0x333333 else 0x777777
        }
    }

    private val screen = ScreenSnapshot("com.android.chrome", 1080, 2400, listOf(
        UiNode(
            windowId = 0, path = listOf(1), className = "android.widget.Button", text = "Brush", contentDescription = null, hint = null,
            viewId = null, bounds = Bounds(280, 400, 380, 500), clickable = true,
        ),
    ))
    private val onPicker = """{"strokes":[[700,900,900,1100,600,1300,500,1000,800,950]]}"""
    private val onCanvas = """{"strokes":[[130,900,220,1100,130,1300,50,1100,130,1000]]}"""
    private fun plan(args: String) = TouchPaths.ofPoints(
        listOf(Regex("\\d+").findAll(args).map { it.value.toInt() }.toList()), 1080, 2400,
    )

    private fun call(args: String) = InputItem.FunctionCall("c", "touch_path", args)

    @Test fun theCanvasIsTheLargestPlainArea() {
        val box = DrawSurface.plain(Page(), listOf(Bounds(0, 300, 160, 380)), Bounds(0, 120, 1080, 2340))!!
        assertTrue("$box", box.left == 0 && box.right in 240..268 && box.top in 380..410 && box.bottom >= 2300)
        val busy = object : ScreenFrame by Page() {
            override fun color(x: Int, y: Int) = (x * 7919 + y * 104729) and 0xFFFFFF
        }
        assertNull(DrawSurface.plain(busy, emptyList(), Bounds(0, 120, 1080, 2340)))
    }

    @Test fun aLineIsSeenOnlyWhereItAppeared() {
        assertEquals(1.0, DrawSurface.marked(Page(), Page(plan(onCanvas)), plan(onCanvas)), 0.05)
        assertEquals(0.0, DrawSurface.marked(Page(), Page(), plan(onPicker)), 0.0)
    }

    @Test fun aStrokeOffTheCanvasIsSentBackOnceAndThenReportedAsNoLine() = runTest {
        val dev = FakeDeviceController(listOf(screen))
        val ex = ToolExecutor(dev, FakeUserGate())
        val seen = TreeCompressor.compress(screen)
        dev.frames += Page()
        val first = ex.execute(call(onPicker), seen).output
        assertTrue(first, first.startsWith("ERROR: nothing was touched: most of this path is outside the free area") && "x 0 to 2" in first)
        assertTrue(dev.paths.isEmpty())
        dev.frames += listOf(Page(), Page())
        val again = ex.execute(call(onPicker), seen).output
        assertTrue(again, again.startsWith("OK (NO MARK was left along the path") && "the largest free area is x 0 to 2" in again)
        // The same drawing with fit lands on the canvas, its proportions kept.
        val box = DrawSurface.plain(Page(), listOf(Bounds(280, 400, 380, 500)), Bounds(0, 120, 1080, 2340))!!
        val fitted = TouchPaths.fit(plan(onPicker), box)
        dev.frames += listOf(Page(), Page(fitted))
        val placed = ex.execute(call(onPicker.dropLast(1) + ""","fit":true}"""), seen).output
        assertTrue(placed, placed.startsWith("OK (the picture changed along the whole path; it fills the largest free area, x 0 to 2"))
        assertEquals(fitted, dev.paths.last())
        assertEquals(1.0, DrawSurface.inside(fitted, box), 0.0)
        dev.frames += listOf(Page(), Page(plan(onCanvas)))
        val drawn = ex.execute(call(onCanvas), seen).output
        assertTrue(drawn, drawn.startsWith("OK (the picture changed along the whole path"))
        assertEquals(3, dev.paths.size)
    }
}
