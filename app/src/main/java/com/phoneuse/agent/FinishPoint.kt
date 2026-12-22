package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen

/**
 * Where finish's reply points, in screen pixels: the bounds of the element it names, or its box on the screenshot.
 * The cursor points there and the app outlines it. Null when neither names one thing on this screen.
 */
internal object FinishPoint {
    /** A box this much of the screen is the page itself, not one thing on it. */
    private const val MAX_SCREEN_SHARE = 0.85
    /** How closely an element must match the model's box to take its place (intersection over union). */
    private const val SNAP_IOU = 0.55
    private const val MIN_PX = 8

    fun resolve(screen: CompressedScreen?, element: Int?, box: List<Double>?): Bounds? {
        if (screen == null || screen.captureBlocked) return null
        return element?.let { element(screen, it) } ?: box?.let { box(screen, it) }
    }

    fun element(screen: CompressedScreen, index: Int): Bounds? {
        val node = screen.elements[index] ?: return null
        return fit(screen, node.uncovered ?: node.bounds)
    }

    /**
     * [box] is [ymin, xmin, ymax, xmax] in 0..1000 of the whole screen (Gemini's own box format). An element of the
     * screen that covers nearly the same area replaces it: its edges are exact, the model's are close.
     */
    fun box(screen: CompressedScreen, box: List<Double>): Bounds? {
        if (box.size != 4 || box.any { it.isNaN() || it < 0.0 || it > 1000.0 }) return null
        val (ymin, xmin, ymax, xmax) = box
        if (ymax <= ymin || xmax <= xmin) return null
        val w = screen.displayWidth
        val h = screen.displayHeight
        fun px(v: Double, size: Int) = Math.round(v / 1000.0 * size).toInt()
        val raw = Bounds(px(xmin, w), px(ymin, h), px(xmax, w), px(ymax, h))
        val snapped = screen.elements.values.asSequence()
            .map { it.uncovered ?: it.bounds }
            .filter { !it.isEmpty }
            .maxByOrNull { iou(it, raw) }
            ?.takeIf { iou(it, raw) >= SNAP_IOU }
        return fit(screen, snapped ?: raw)
    }

    private fun fit(screen: CompressedScreen, b: Bounds): Bounds? {
        // Off the screen altogether (clippedTo keeps such bounds as they are).
        if (!b.intersects(Bounds(0, 0, screen.displayWidth, screen.displayHeight))) return null
        val c = b.clippedTo(screen.displayWidth, screen.displayHeight)
        val w = c.right - c.left
        val h = c.bottom - c.top
        if (c.isEmpty || w < MIN_PX || h < MIN_PX) return null
        val screenArea = screen.displayWidth.toLong() * screen.displayHeight
        if (screenArea > 0 && w.toLong() * h > MAX_SCREEN_SHARE * screenArea) return null
        return c
    }

    internal fun iou(a: Bounds, b: Bounds): Double {
        val iw = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val ih = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        if (iw <= 0 || ih <= 0) return 0.0
        val inter = iw.toLong() * ih
        val union = (a.right - a.left).toLong() * (a.bottom - a.top) + (b.right - b.left).toLong() * (b.bottom - b.top) - inter
        return if (union <= 0) 0.0 else inter.toDouble() / union
    }
}

/**
 * When the reply names nothing to point at, the decision model picks the one element on the screen it is about. It is
 * asked in the finish's own decision request (review, end), so it never adds a call; unsure, nothing is pointed at.
 */
internal object PointQuestion {
    const val NAME = "point"
    const val NONE = "none"
    /** A wrong outline misleads more than none: only a clear pick counts. */
    const val CONFIDENCE = 0.70
    private const val MAX_OPTIONS = 120

    fun questions(screen: CompressedScreen?): Map<String, PilotQuestion> {
        if (screen == null || screen.captureBlocked) return emptyMap()
        val options = LinkedHashMap<String, String>()
        for ((i, _) in screen.elements) {
            if (options.size >= MAX_OPTIONS) break
            val label = screen.labels[i]?.trim().orEmpty()
            if (label.isNotEmpty() && FinishPoint.element(screen, i) != null) options["e$i"] = "[$i] ${label.take(80)}"
        }
        if (options.isEmpty()) return emptyMap()
        options[NONE] = "The reply is not about one particular thing shown on this screen"
        return mapOf(
            NAME to PilotQuestion(
                "The assistant's reply shows on a card over this screen, with a pointer at what it is about. Which one " +
                    "element of the screen is the reply about, so the pointer shows it to the user?",
                options,
            ),
        )
    }

    fun element(reply: PilotReply?): Int? {
        val a = reply?.answers?.get(NAME) ?: return null
        if (a.confidence < CONFIDENCE || !a.choice.startsWith("e")) return null
        return a.choice.drop(1).toIntOrNull()
    }
}

/**
 * A reply that names an element by its number ("at index [11]", "element [6]"): the user never sees those numbers,
 * so the phrase goes, and the element it named is what the app points at. Only numbers of elements on the screen,
 * and only with such a word before them: a bare "[1]" can be a citation.
 */
internal object ElementMentions {
    private val NAMED = Regex(
        """(?:\s+(?:at|in|on|as))?(?:\s+(?:the|an?))?\s+(?:index|element|item|number|position|entry)\s*[*_]{0,3}\[(\d{1,3})][*_]{0,3}""",
        RegexOption.IGNORE_CASE,
    )

    /** [summary] without the element numbers it names, and the first such element. */
    fun strip(summary: String, screen: CompressedScreen?): Pair<String, Int?> {
        if (screen == null) return summary to null
        var first: Int? = null
        val out = NAMED.replace(summary) { m ->
            val index = m.groupValues[1].toIntOrNull()?.takeIf { it in screen.elements } ?: return@replace m.value
            if (first == null) first = index
            ""
        }
        return out to first
    }
}
