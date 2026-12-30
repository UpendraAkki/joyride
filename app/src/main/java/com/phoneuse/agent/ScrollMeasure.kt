package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen

/**
 * One captured screen, kept as pixels for a scroll scan: its rows' brightness (to measure how far a scroll moved,
 * see [ScrollMeasure.byRows]) and JPEG strips of it at the usual screenshot scale. [recycle] frees it.
 */
interface ScreenFrame {
    val width: Int
    val height: Int
    /** For each pixel row of [box] (top to bottom), [ScrollMeasure.BANDS] numbers: the brightness of its bands. */
    fun rows(box: Bounds): IntArray
    /** Rows [top, bottom) of the whole screen width, as a JPEG at the usual screenshot scale. */
    fun jpeg(top: Int, bottom: Int): ByteArray?
    /** The colour (RGB) of one pixel, which must be on the screen. */
    fun color(x: Int, y: Int): Int = 0
    fun recycle()
}

/**
 * How far a scroll really moved the page, in screen pixels: what a scan uses to cut each new part exactly where the
 * last one ended and to give every part's things their place on the page. The page's own text first (exact); its
 * pixels when it has none (a picture, a video, a canvas).
 */
internal object ScrollMeasure {
    const val BANDS = 3

    /**
     * The distance the content inside [area] moved up between [before] and [after] (down for a negative value): the
     * shift most of the same texts moved by. Only things wholly inside the area in both count (a list clips what it
     * half shows, so those move unevenly). Null when the two share too little text to tell; 0 when nothing moved.
     */
    fun byNodes(before: CompressedScreen, after: CompressedScreen, area: Bounds): Int? {
        val a = placed(before, area)
        val b = placed(after, area)
        val votes = HashMap<Int, Int>()
        for ((key, top) in a) {
            val now = b[key] ?: continue
            votes.merge(top - now, 1, Int::plus)
        }
        if (votes.isEmpty()) return null
        // A header that stays put votes 0; the moved content outvotes it unless nothing moved at all.
        val moved = votes.filterKeys { it != 0 }
        val (shift, count) = (moved.ifEmpty { votes }).maxByOrNull { it.value }?.toPair() ?: return null
        val total = votes.values.sum()
        return shift.takeIf { count >= 2 || total == 1 }
    }

    /** Text (with its left edge and size) to top, for things wholly inside [area]; texts seen twice are left out. */
    private fun placed(s: CompressedScreen, area: Bounds): Map<String, Int> {
        val seen = HashMap<String, Int>()
        val twice = HashSet<String>()
        for ((i, node) in s.elements) {
            val text = s.fullLabels[i]?.trim().orEmpty()
            if (text.isEmpty()) continue
            val b = node.bounds
            if (b.top <= area.top || b.bottom >= area.bottom || b.left < area.left || b.right > area.right) continue
            val key = "$text|${b.left}|${b.right - b.left}|${b.bottom - b.top}"
            if (seen.put(key, b.top) != null) twice += key
        }
        twice.forEach { seen.remove(it) }
        return seen
    }

    /**
     * The same from pixels: the shift s (1 until [maxShift]) at which [before]'s rows from s on best match [after]'s
     * from the top ([BANDS] numbers per row, see [ScreenFrame.rows]). 0 when the picture did not move, null when no
     * shift matches clearly (a plain area, or a page that changed as it moved).
     */
    fun byRows(before: IntArray, after: IntArray, maxShift: Int): Int? {
        val n = minOf(before.size, after.size) / BANDS
        if (n < 8) return null
        val minOverlap = maxOf(4, n / 6)
        val last = minOf(maxShift, n - minOverlap)
        if (last < 1) return null
        fun cost(s: Int): Double {
            var sum = 0L
            val rows = n - s
            for (i in 0 until rows) {
                val p = (i + s) * BANDS
                val q = i * BANDS
                for (k in 0 until BANDS) sum += kotlin.math.abs(before[p + k] - after[q + k])
            }
            return sum.toDouble() / (rows * BANDS)
        }
        val still = cost(0)
        var best = -1
        var bestCost = Double.MAX_VALUE
        val costs = DoubleArray(last + 1)
        for (s in 1..last) {
            val c = cost(s)
            costs[s] = c
            if (c < bestCost) {
                bestCost = c
                best = s
            }
        }
        if (still <= 1.0 && still <= bestCost) return 0
        // A flat area matches every shift equally: only a clear minimum counts.
        val typical = costs.drop(1).sorted().let { it[it.size / 2] }
        if (best < 1 || bestCost > 6.0 || bestCost * 3 > typical) return null
        return best
    }
}
