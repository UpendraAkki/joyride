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

    /** A white canvas in the middle of a blue page, as in a paint program, with a dot on it. */
    private class Paint(private val ink: TouchPlan? = null) : ScreenFrame by Page() {
        private val line = ink?.strokes.orEmpty().flatMap { s -> (0..400).map { s.at(it / 400f) } }
        override fun color(x: Int, y: Int): Int = when {
            x !in 180 until 1080 || y !in 520 until 1640 -> 0x3388DD
            x in 600..606 && y in 1000..1006 -> 0
            line.any { (a, b) -> kotlin.math.abs(a - x) <= 5 && kotlin.math.abs(b - y) <= 5 } -> 0
            else -> 0xFFFFFF
        }
    }

    @Test fun theSurfaceReachesItsEdgesPastASmallMark() {
        val sun = TouchPaths.ofPoints(listOf(listOf(400, 300, 800, 300, 800, 900, 400, 900, 400, 300)), 1080, 2400)
        val within = Bounds(0, 120, 1080, 2340)
        val canvas = Bounds(180, 520, 1080, 1640)
        assertEquals(canvas, DrawSurface.surface(Paint(), emptyList(), within, sun))
    }

    @Test fun everyStrokeOfADrawingHasToBeginOnTheCanvas() = runTest {
        val dev = FakeDeviceController(listOf(screen))
        val ex = ToolExecutor(dev, FakeUserGate())
        val seen = TreeCompressor.compress(screen)
        // Most of it is on the canvas, but one ray begins above it.
        dev.frames += Paint()
        val sent = ex.execute(call("""{"strokes":[[400,700,900,700,900,1300,400,1300,400,700],[600,400,600,600]]}"""), seen).output
        assertTrue(sent, "leaves the free area" in sent && "x 180 to 1079, y 520 to 1639" in sent)
        assertTrue(dev.paths.isEmpty())
        val face = """{"strokes":[[400,700,900,700,900,1300,400,1300,400,700]]}"""
        dev.frames += listOf(Paint(), Paint(plan(face)))
        val drawn = ex.execute(call(face), seen).output
        assertTrue(drawn, drawn.startsWith("OK (the picture changed along the whole path"))
        // Later strokes too, short ones as well, however often it happens.
        dev.frames += Paint(plan(face))
        val ray = ex.execute(call("""{"strokes":[[600,400,600,640]]}"""), seen).output
        assertTrue(ray, "leaves the free area" in ray)
        assertEquals(1, dev.paths.size)
        // Inside a shape that is there already, it is still the whole canvas.
        dev.frames += Paint(plan(face))
        ex.execute(call("""{"strokes":[[500,1100,700,1200,750,1100]]}"""), seen)
        assertEquals(2, dev.paths.size)
        // A slider beside the canvas is no part of the drawing.
        dev.frames += Paint(plan(face))
        ex.execute(call("""{"strokes":[[60,1800,160,1800]]}"""), seen)
        assertEquals(3, dev.paths.size)
    }

    @Test fun strokesInABatchAreLookedAtTogether() = runTest {
        val first = """{"strokes":[[400,700,900,700,900,1300]]}"""
        val second = """{"strokes":[[900,1300,400,1300,400,700]]}"""
        val both = TouchPlan(plan(first).strokes + plan(second).strokes)
        for (drawn in listOf(false, true)) {
            val dev = FakeDeviceController(listOf(screen))
            // A capture the steps do not need is not taken, so every later one shows how it ended.
            dev.frames += listOf(Paint()) + List(4) { if (drawn) Paint(both) else Paint() }
            val steps = """{"actions":[{"tool":"touch_path","args":$first},{"tool":"touch_path","args":$second}]}"""
            val said = ToolExecutor(dev, FakeUserGate()).execute(InputItem.FunctionCall("b", "batch", steps), TreeCompressor.compress(screen)).output
            assertEquals(said, 2, dev.paths.size)
            assertEquals(said, !drawn, "NO MARK was left" in said.lineSequence().first())
        }
    }

    @Test fun aStrokeOffTheCanvasIsSentBackOnceAndThenReportedAsNoLine() = runTest {
        val dev = FakeDeviceController(listOf(screen))
        val ex = ToolExecutor(dev, FakeUserGate())
        val seen = TreeCompressor.compress(screen)
        dev.frames += Page()
        val first = ex.execute(call(onPicker), seen).output
        assertTrue(first, first.startsWith("ERROR: nothing was touched: this path leaves the free area") && "x 0 to 2" in first)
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
