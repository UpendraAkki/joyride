package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen

/** finish's picture: what the user is shown of the screen under the reply. */
enum class ResultPicture(val wire: String) {
    NONE("none"),

    /** Only what the reply points at (see [FinishPoint]); all of the screen when that is nothing in particular. */
    PART("part"),
    SCREEN("screen");

    companion object {
        fun of(value: String?): ResultPicture = entries.firstOrNull { it.wire == value?.trim()?.lowercase() } ?: NONE

        /** Room left around a part, and the least of the screen that still reads as a picture. */
        private const val MARGIN = 0.03
        private const val MIN_WIDTH = 0.5
        private const val MIN_HEIGHT = 0.12

        /** A part this wide is shown over the full width: thin strips cut off at the sides look like a mistake. */
        private const val NEARLY_WIDE = 0.75

        /**
         * What to cut out of [screen] for [part], in screen pixels: with a margin, and with no text cut through at its
         * edges. The model's boxes are close, not exact.
         */
        fun crop(screen: CompressedScreen, part: Bounds?): Bounds {
            val w = screen.displayWidth
            val h = screen.displayHeight
            val all = Bounds(0, 0, w, h)
            if (part == null || part.isEmpty || !part.intersects(all)) return all
            var b = part.clippedTo(w, h)
            for ((i, node) in screen.elements) {
                if (screen.labels[i].isNullOrBlank()) continue
                val e = (node.uncovered ?: node.bounds).clippedTo(w, h)
                if (!e.intersects(b) || b.contains(e)) continue
                val inside = area(Bounds(maxOf(b.left, e.left), maxOf(b.top, e.top), minOf(b.right, e.right), minOf(b.bottom, e.bottom)))
                if (inside * 2 >= area(e)) b = Bounds(minOf(b.left, e.left), minOf(b.top, e.top), maxOf(b.right, e.right), maxOf(b.bottom, e.bottom))
            }
            val pad = (w * MARGIN).toInt()
            val (left, right) = span(b.left - pad, b.right + pad, (w * MIN_WIDTH).toInt(), w)
            val (top, bottom) = span(b.top - pad, b.bottom + pad, (h * MIN_HEIGHT).toInt(), h)
            return if (right - left >= w * NEARLY_WIDE) Bounds(0, top, w, bottom) else Bounds(left, top, right, bottom)
        }

        private fun area(b: Bounds): Long = (b.right - b.left).toLong() * (b.bottom - b.top)

        /** From..to, grown about its middle to [least] and moved inside 0..[size]. */
        private fun span(from: Int, to: Int, least: Int, size: Int): Pair<Int, Int> {
            val grow = maxOf(0, least - (to - from)) / 2
            val a = from - grow
            val b = to + grow
            return when {
                b - a >= size -> 0 to size
                a < 0 -> 0 to b - a
                b > size -> size - (b - a) to size
                else -> a to b
            }
        }
    }
}
