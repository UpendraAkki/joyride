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

    /** How much of a strip has the surface's colour when the surface goes on there, looked at every few pixels. */
    private const val STRIP_SHARE = 0.6
    private const val STRIP_STEP = 6
    private const val MOSTLY_IN = 0.9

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

    /**
     * The whole surface [plan] is meant for: the plain area most of it is on, else the largest one, taken as far out as
     * its colour goes. A few marks on it do not end it; its edge, another colour or a control does.
     */
    fun surface(frame: ScreenFrame, controls: List<Bounds>, within: Bounds, plan: TouchPlan): Bounds? {
        val points = plan.strokes.flatMap { it.points }
        val under = Bounds(
            maxOf(within.left, points.minOf { it.first }), maxOf(within.top, points.minOf { it.second }),
            minOf(within.right, points.maxOf { it.first } + 1), minOf(within.bottom, points.maxOf { it.second } + 1),
        )
        val least = MIN_SHARE * area(within)
        val here = if (under.right <= under.left || under.bottom <= under.top) null
        else plain(frame, controls, under)?.let { grown(frame, controls, within, it) }?.takeIf { area(it) >= least }
        val largest = plain(frame, controls, within)?.let { grown(frame, controls, within, it) }
        return listOfNotNull(largest, here).maxByOrNull { inside(plan, it) }
    }

    private fun grown(frame: ScreenFrame, controls: List<Bounds>, within: Bounds, from: Bounds): Bounds {
        val paper = frame.color(from.left + CELL / 2, from.top + CELL / 2)
        // A strip along one side is more of the same when most of it has the colour and no control is on it.
        fun same(b: Bounds): Boolean {
            if (b.left < within.left || b.top < within.top || b.right > within.right || b.bottom > within.bottom) return false
            if (controls.any { it.left < b.right && it.right > b.left && it.top < b.bottom && it.bottom > b.top }) return false
            val stepX = if (b.right - b.left > CELL) STRIP_STEP else 1
            val stepY = if (b.bottom - b.top > CELL) STRIP_STEP else 1
            var all = 0
            var hits = 0
            for (y in b.top until b.bottom step stepY) for (x in b.left until b.right step stepX) {
                all++
                if (apart(paper, frame.color(x, y)) <= SAME) hits++
            }
            return hits >= STRIP_SHARE * all
        }
        var box = from
        // Whole cells first, each of them up to its far side, then the last pixels up to the edge.
        for (by in intArrayOf(CELL, 1)) {
            var more = true
            while (more) {
                more = false
                if (same(Bounds(box.left - by, box.top, box.left, box.bottom)) && same(Bounds(box.left - by, box.top, box.left - by + 1, box.bottom))) { box = box.copy(left = box.left - by); more = true }
                if (same(Bounds(box.right, box.top, box.right + by, box.bottom)) && same(Bounds(box.right + by - 1, box.top, box.right + by, box.bottom))) { box = box.copy(right = box.right + by); more = true }
                if (same(Bounds(box.left, box.top - by, box.right, box.top)) && same(Bounds(box.left, box.top - by, box.right, box.top - by + 1))) { box = box.copy(top = box.top - by); more = true }
                if (same(Bounds(box.left, box.bottom, box.right, box.bottom + by)) && same(Bounds(box.left, box.bottom + by - 1, box.right, box.bottom + by))) { box = box.copy(bottom = box.bottom + by); more = true }
            }
        }
        return box
    }

    /** Whether a stroke of [plan] begins outside [box], where the surface never sees it, or runs well out of it. */
    fun leaves(plan: TouchPlan, box: Bounds): Boolean = plan.strokes.any { s ->
        val (x, y) = s.points.first()
        x !in box.left until box.right || y !in box.top until box.bottom || s.length > 0 && inside(plan.copy(strokes = listOf(s)), box) < MOSTLY_IN
    }

    /** The colour most of [box] has. */
    fun color(frame: ScreenFrame, box: Bounds): Int =
        spots(box).map { (x, y) -> frame.color(x, y) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 0

    /** The share (0 to 1) of [box] that has [color]. */
    fun plainShare(frame: ScreenFrame, box: Bounds, color: Int): Double =
        spots(box).let { all -> if (all.isEmpty()) 0.0 else all.count { (x, y) -> apart(color, frame.color(x, y)) <= SAME }.toDouble() / all.size }

    private fun spots(box: Bounds) =
        (box.top until box.bottom step CELL).flatMap { y -> (box.left until box.right step CELL).map { x -> x to y } }

    private fun area(b: Bounds) = (b.right - b.left).toDouble() * (b.bottom - b.top)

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
