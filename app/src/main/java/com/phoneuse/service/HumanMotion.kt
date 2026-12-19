package com.phoneuse.service

import kotlin.math.hypot
import kotlin.random.Random

/**
 * Makes the agent's touches read as a person's instead of a machine's: a finger never moves in a perfectly straight
 * line, at one speed, from the exact same spot every time. Pure maths, so it is testable without a device. The
 * start and end points of a stroke are never changed: only the way between them, and how long it takes.
 */
object HumanMotion {
    /** Strokes shorter than this stay straight: a short drag (a slider, a switch) must not wobble. */
    const val MIN_CURVE_PX = 240f

    /** The bow of a stroke, as a share of its length, and its cap in pixels. */
    private const val BOW_MIN = 0.03f
    private const val BOW_MAX = 0.08f
    private const val BOW_CAP_PX = 90f

    /**
     * The control point of the quadratic curve from ([x1], [y1]) to ([x2], [y2]): pushed sideways off the middle,
     * the way a thumb arcs. Null for a short stroke, which stays a straight line.
     */
    fun control(x1: Int, y1: Int, x2: Int, y2: Int, random: Random = Random.Default): Pair<Float, Float>? {
        val dx = (x2 - x1).toFloat()
        val dy = (y2 - y1).toFloat()
        val length = hypot(dx, dy)
        if (length < MIN_CURVE_PX) return null
        val bow = (length * (BOW_MIN + random.nextFloat() * (BOW_MAX - BOW_MIN))).coerceAtMost(BOW_CAP_PX)
        val side = if (random.nextBoolean()) 1f else -1f
        // Slightly past the middle: a flick speeds up towards its end.
        val t = 0.45f + random.nextFloat() * 0.15f
        val nx = -dy / length
        val ny = dx / length
        return (x1 + dx * t + nx * bow * side) to (y1 + dy * t + ny * bow * side)
    }

    /** How long a tap holds the screen: never the same twice. */
    fun tapMs(random: Random = Random.Default): Long = 55L + random.nextInt(45)

    /** How long a scroll's stroke takes: brisk, with a little variation. */
    fun scrollMs(random: Random = Random.Default): Long = 240L + random.nextInt(140)

    /** How much of a box a scroll covers (each side of its centre), and how far off-centre it starts sideways. */
    fun scrollReach(random: Random = Random.Default): Float = 0.26f + random.nextFloat() * 0.08f

    fun scrollDrift(random: Random = Random.Default): Float = (random.nextFloat() - 0.5f) * 0.16f
}
