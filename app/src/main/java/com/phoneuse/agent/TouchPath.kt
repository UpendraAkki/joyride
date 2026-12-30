package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** One finger's way across the screen, through every one of [points], in [ms]. A single point is a tap. */
data class TouchStroke(val points: List<Pair<Int, Int>>, val ms: Long) {
    val length: Double get() = points.zipWithNext { a, b -> hypot((b.first - a.first).toDouble(), (b.second - a.second).toDouble()) }.sum()

    /** Where the finger is after the share [f] of its time: Android moves it evenly along the whole length. */
    fun at(f: Float): Pair<Float, Float> {
        val (x0, y0) = points.first()
        var left = length * f.coerceIn(0f, 1f)
        var x = x0.toFloat()
        var y = y0.toFloat()
        for ((bx, by) in points.drop(1)) {
            val d = hypot(bx - x, by - y)
            if (d >= left && d > 0f) {
                val s = (left / d).toFloat()
                return x + (bx - x) * s to y + (by - y) * s
            }
            left -= d
            x = bx.toFloat()
            y = by.toFloat()
        }
        return x to y
    }

    /**
     * The same way with a short rest before the finger lifts, as a hand does: a slow page that is still drawing when it
     * lifts drops the end of the line. A rest is a one-pixel tremble, since Android moves a stroke evenly along its
     * length. A flick keeps its speed to the end.
     */
    fun resting(): TouchStroke {
        val pace = length / ms.coerceAtLeast(1)
        if (points.size < 2 || length < 1 || pace > FLICK_PACE) return this
        val (x, y) = points.last()
        val beside = (if (x > 0) x - 1 else x + 1) to y
        val trembles = (REST_MS * pace / 2).roundToInt().coerceAtLeast(1)
        return TouchStroke(points + List(trembles) { listOf(beside, x to y) }.flatten(), ms + (2 * trembles / pace).toLong())
    }

    /** True when the finger comes down in or runs through [box]. */
    fun passes(box: Bounds): Boolean {
        fun within(x: Double, y: Double) = x >= box.left && x < box.right && y >= box.top && y < box.bottom
        if (points.any { (x, y) -> within(x.toDouble(), y.toDouble()) }) return true
        return points.zipWithNext().any { (a, b) ->
            val steps = (hypot((b.first - a.first).toDouble(), (b.second - a.second).toDouble()) / PASS_STEP_PX).toInt()
            (1..steps).any { k ->
                val f = k.toDouble() / (steps + 1)
                within(a.first + (b.first - a.first) * f, a.second + (b.second - a.second) * f)
            }
        }
    }

    private companion object {
        /** Finer than any button is wide. */
        const val PASS_STEP_PX = 12
        const val REST_MS = 150
        /** px per ms from which a stroke is a flick, not a line being drawn. */
        const val FLICK_PACE = 2.0
    }
}

/**
 * What a hand does on the screen in one go: [strokes] one after another, or all at once when [together]. With [hold]
 * the finger presses until the thing under it lifts, then moves, rests and lets go: drag and drop.
 */
data class TouchPlan(val strokes: List<TouchStroke>, val hold: Boolean = false, val together: Boolean = false) {
    class Timed(val stroke: TouchStroke, val startMs: Long)

    /** The strokes as gestures of at most [most] strokes each (Android's limit), each with its start in that gesture. */
    fun gestures(most: Int): List<List<Timed>> {
        val strokes = strokes.map { it.resting() }
        if (together) return listOf(strokes.map { Timed(it, 0) })
        return strokes.chunked(most).map { part ->
            var at = 0L
            part.map { s -> Timed(s, at).also { at += s.ms + GAP_MS } }
        }
    }

    companion object {
        /** Between two strokes: long enough to be two touches, short enough that two taps are a double tap. */
        const val GAP_MS = 80L
    }
}

/**
 * Turns the points or the shape the model names into a [TouchPlan]. The shapes are worked out here, since a model that
 * has to write forty corners of a zigzag gets some of them wrong. Pure maths, tested without a device.
 */
internal object TouchPaths {
    const val MAX_STROKES = 60
    const val MAX_FINGERS = 10
    const val MAX_POINTS = 600
    const val MAX_MS = 10_000
    private const val TAP_MS = 60L
    private const val MIN_MS = 120L

    /**
     * Finger speed in px per ms. At 1.6 a slow page saw too few of the points: a house lost its corners. Covering a
     * box needs no such care.
     */
    private const val DRAW_SPEED = 0.8
    private const val SCRATCH_SPEED = 4.0
    private const val DRAG_SPEED = 1.0
    private const val MAX_ROWS = 40
    private const val CIRCLE_STEPS = 36
    private const val CURVE_STEPS = 8

    /** [lists]: each stroke as x, y, x, y, ... in screen pixels of a [width] x [height] display. */
    fun ofPoints(
        lists: List<List<Int>>, width: Int, height: Int, smooth: Boolean = false, hold: Boolean = false,
        together: Boolean = false, ms: Int? = null,
    ): TouchPlan {
        if (lists.isEmpty()) throw ArgException("give strokes or a shape")
        if (lists.size > MAX_STROKES || lists.sumOf { it.size } > 2 * MAX_POINTS) {
            throw ArgException("too long for one call: at most $MAX_STROKES strokes and $MAX_POINTS points; draw it in parts")
        }
        if (hold && lists.size != 1) throw ArgException("hold takes one stroke")
        if (together && lists.size > MAX_FINGERS) throw ArgException("together takes at most $MAX_FINGERS strokes")
        val strokes = lists.map { flat ->
            if (flat.isEmpty() || flat.size % 2 != 0) throw ArgException("a stroke is x, y, x, y, ...")
            val points = flat.chunked(2) { it[0] to it[1] }
            // Points read off the wrong scale would touch something else: said, never quietly moved.
            points.firstOrNull { (x, y) -> x !in 0 until width || y !in 0 until height }?.let { (x, y) ->
                throw ArgException("($x, $y) is off the ${width}x$height screen")
            }
            if (points.size == 1) TouchStroke(points, checked(ms) ?: TAP_MS)
            else stroke(if (smooth) curve(points) else points, if (hold) DRAG_SPEED else DRAW_SPEED, ms)
        }
        if (hold && strokes[0].points.size < 2) throw ArgException("hold needs where to drag it to")
        return TouchPlan(strokes, hold, together)
    }

    /** [shape] drawn to fill [box]; [gapPx]: how far apart the lines of a zigzag are. */
    fun ofShape(shape: String, box: Bounds, gapPx: Int, ms: Int? = null): TouchPlan {
        if (box.isEmpty) throw ArgException("the box is empty")
        return when (shape) {
            "zigzag" -> TouchPlan(listOf(stroke(zigzag(box, gapPx), SCRATCH_SPEED, ms)))
            "circle" -> TouchPlan(listOf(stroke(circle(box), DRAW_SPEED, ms)))
            else -> throw ArgException("shape must be zigzag or circle")
        }
    }

    /** [plan] as large as it goes in [box] with its proportions kept, in the middle, a little off the edges. */
    fun fit(plan: TouchPlan, box: Bounds): TouchPlan {
        val points = plan.strokes.flatMap { it.points }
        val left = points.minOf { it.first }
        val top = points.minOf { it.second }
        val w = (points.maxOf { it.first } - left).coerceAtLeast(1)
        val h = (points.maxOf { it.second } - top).coerceAtLeast(1)
        val room = 1 - 2 * FIT_MARGIN
        val scale = minOf((box.right - box.left) * room / w, (box.bottom - box.top) * room / h)
        val x0 = (box.left + box.right - w * scale) / 2
        val y0 = (box.top + box.bottom - h * scale) / 2
        return plan.copy(strokes = plan.strokes.map { s ->
            TouchStroke(
                s.points.map { (x, y) -> (x0 + (x - left) * scale).roundToInt() to (y0 + (y - top) * scale).roundToInt() },
                // A larger drawing takes longer; a smaller one is drawn no faster.
                (s.ms * maxOf(1.0, scale)).toLong().coerceAtMost(MAX_MS.toLong()),
            )
        })
    }

    private const val FIT_MARGIN = 0.08

    private fun checked(ms: Int?): Long? {
        if (ms != null && ms !in 1..MAX_MS) throw ArgException("duration_ms must be between 1 and $MAX_MS")
        return ms?.toLong()
    }

    private fun stroke(points: List<Pair<Int, Int>>, speed: Double, ms: Int?): TouchStroke {
        val s = TouchStroke(points, 0)
        return s.copy(ms = checked(ms) ?: (s.length / speed).toLong().coerceIn(MIN_MS, MAX_MS.toLong()))
    }

    /** From side to side and down, [gap] px a line, all of [box] covered. */
    fun zigzag(box: Bounds, gap: Int): List<Pair<Int, Int>> {
        val w = box.right - box.left
        val h = box.bottom - box.top
        val inX = minOf(gap / 2, w / 4)
        val inY = minOf(gap / 2, h / 4)
        val left = box.left + inX
        val right = box.right - 1 - inX
        val top = box.top + inY
        val bottom = box.bottom - 1 - inY
        val rows = ((bottom - top).toDouble() / gap.coerceAtLeast(1)).roundToInt().coerceIn(2, MAX_ROWS)
        return (0..rows).map { i -> (if (i % 2 == 0) left else right) to top + (bottom - top) * i / rows }
    }

    /** Once round the largest oval in [box], from its top. */
    fun circle(box: Bounds): List<Pair<Int, Int>> {
        val rx = (box.right - 1 - box.left) / 2.0
        val ry = (box.bottom - 1 - box.top) / 2.0
        return (0..CIRCLE_STEPS).map { i ->
            val a = 2 * PI * i / CIRCLE_STEPS
            (box.left + rx + rx * sin(a)).roundToInt() to (box.top + ry - ry * cos(a)).roundToInt()
        }
    }

    /** A curve through every one of [points] (Catmull-Rom); two points stay a line. */
    fun curve(points: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        if (points.size < 3) return points
        val out = ArrayList<Pair<Int, Int>>()
        out += points.first()
        for (i in 0 until points.size - 1) {
            val p0 = points[maxOf(0, i - 1)]
            val p1 = points[i]
            val p2 = points[i + 1]
            val p3 = points[minOf(points.size - 1, i + 2)]
            fun at(a: Int, b: Int, c: Int, d: Int, t: Double) =
                (0.5 * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t * t * t)).roundToInt()
            // The way between may bulge past the first or last pixel.
            for (k in 1 until CURVE_STEPS) {
                val t = k.toDouble() / CURVE_STEPS
                out += at(p0.first, p1.first, p2.first, p3.first, t).coerceAtLeast(0) to at(p0.second, p1.second, p2.second, p3.second, t).coerceAtLeast(0)
            }
            out += p2
        }
        return out
    }
}
