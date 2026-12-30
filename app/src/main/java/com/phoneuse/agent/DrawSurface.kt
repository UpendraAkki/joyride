package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import kotlin.math.abs

/**
 * What the pixels say about a drawn stroke: where there is room to draw, and whether a line really appeared. A canvas is
 * in no list of elements, and the model, asked for a spiral, drew it over a colour picker and said it was on the canvas.
 */
internal object DrawSurface {
    /** A stroke from this length on is a drawing, a trace or a scratch; a shorter one is a flick or a move in a game. */
    const val MIN_LENGTH_PX = 400.0
    private const val CELL = 24
    private const val MIN_SIDE = 5
    private const val MIN_SHARE = 0.05
    private const val SAME = 12
    private const val CHANGED = 48
    private const val REACH = 10
    private const val SAMPLES = 200

    fun isDrawing(plan: TouchPlan) = !plan.hold && plan.strokes.sumOf { it.length } >= MIN_LENGTH_PX

    /** The largest box of one even colour that none of [controls] touches, null when none is worth drawing on. */
    fun plain(frame: ScreenFrame, controls: List<Bounds>, within: Bounds): Bounds? {
        val cols = (within.right - within.left) / CELL
        val rows = (within.bottom - within.top) / CELL
        if (cols < MIN_SIDE || rows < MIN_SIDE) return null
        fun box(r0: Int, c0: Int, r1: Int, c1: Int) =
            Bounds(within.left + c0 * CELL, within.top + r0 * CELL, within.left + (c1 + 1) * CELL, within.top + (r1 + 1) * CELL)
        // Each cell's colour, or null where a control is or the cell itself is not even.
        val color = Array(rows) { r ->
            Array(cols) { c ->
                val b = box(r, c, r, c)
                if (controls.any { it.left < b.right && it.right > b.left && it.top < b.bottom && it.bottom > b.top }) return@Array null
                val mid = frame.color(b.left + CELL / 2, b.top + CELL / 2)
                val even = listOf(2 to 2, CELL - 3 to 2, 2 to CELL - 3, CELL - 3 to CELL - 3)
                    .all { (dx, dy) -> apart(mid, frame.color(b.left + dx, b.top + dy)) <= SAME }
                mid.takeIf { even }
            }
        }
        val height = IntArray(cols)
        var best: Bounds? = null
        var most = 0
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val here = color[r][c]
                val above = if (r > 0) color[r - 1][c] else null
                height[c] = if (here == null) 0 else if (above != null && apart(here, above) <= SAME) height[c] + 1 else 1
            }
            for (c in 0 until cols) {
                val first = color[r][c] ?: continue
                var low = height[c]
                for (e in c until cols) {
                    val here = color[r][e] ?: break
                    if (apart(first, here) > SAME) break
                    low = minOf(low, height[e])
                    val wide = e - c + 1
                    if (wide >= MIN_SIDE && low >= MIN_SIDE && wide * low > most) {
                        most = wide * low
                        best = box(r - low + 1, c, r, e)
                    }
                }
            }
        }
        return best?.takeIf { most >= MIN_SHARE * rows * cols }
    }

    /** The share (0 to 1) of the strokes' way that lies in [box]. */
    fun inside(plan: TouchPlan, box: Bounds): Double =
        share(plan) { x, y -> x >= box.left && x < box.right && y >= box.top && y < box.bottom }

    /** The share (0 to 1) of the strokes' way along which [after] looks different from [before]. */
    fun marked(before: ScreenFrame, after: ScreenFrame, plan: TouchPlan): Double {
        val w = minOf(before.width, after.width)
        val h = minOf(before.height, after.height)
        return share(plan) { x, y ->
            (-REACH..REACH step 2).any { dy ->
                (-REACH..REACH step 2).any { dx ->
                    val px = x + dx
                    val py = y + dy
                    px in 0 until w && py in 0 until h && apart(before.color(px, py), after.color(px, py)) > CHANGED
                }
            }
        }
    }

    private fun share(plan: TouchPlan, holds: (Int, Int) -> Boolean): Double {
        val drawn = plan.strokes.filter { it.length > 0 }
        val total = drawn.sumOf { it.length }
        var all = 0
        var hit = 0
        for (s in drawn) {
            val n = (SAMPLES * s.length / total).toInt().coerceAtLeast(2)
            for (k in 0..n) {
                val (x, y) = s.at(k.toFloat() / n)
                all++
                if (holds(x.toInt(), y.toInt())) hit++
            }
        }
        return if (all == 0) 0.0 else hit.toDouble() / all
    }

    /** How far two colours are apart, all three channels together. */
    private fun apart(a: Int, b: Int) =
        abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) + abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) + abs((a and 0xFF) - (b and 0xFF))
}
