package com.phoneuse.overlay

import com.phoneuse.screen.Bounds

/**
 * Where the folded dock (the small round button, or the folded reply) or the reply bar goes, so it does not sit on
 * the app's buttons: clear of [controls] (display coordinates), inside [area] (the display without its system bars).
 * [width] and [height] are the window's size. Returns the window's top-left, in display coordinates.
 *
 * A wide bar (over half the area's width) is centred and moved up from the bottom past the controls in its way (see
 * [handoffBarTop]). A small one tries the bottom corners, right first, then steps up both edges, lowest first (where a
 * thumb reaches). Nowhere clear: the bottom-right corner. [userAt]: where the user dragged it; that wins (kept on the
 * screen), the wide bar keeping only its height.
 */
internal fun islandSpot(
    area: Bounds,
    width: Int,
    height: Int,
    controls: List<Bounds>,
    margin: Int,
    userAt: Pair<Int, Int>? = null,
): Pair<Int, Int> {
    val areaW = (area.right - area.left).coerceAtLeast(1)
    val areaH = (area.bottom - area.top).coerceAtLeast(1)
    val w = width.coerceIn(1, areaW)
    val h = height.coerceIn(1, areaH)
    val minX = area.left
    val maxX = area.right - w
    val minY = area.top
    val maxY = area.bottom - h
    val wide = w * 2 > areaW
    val centredX = area.left + (areaW - w) / 2
    if (userAt != null) {
        val y = userAt.second.coerceIn(minY, maxY)
        return (if (wide) centredX else userAt.first.coerceIn(minX, maxX)) to y
    }
    if (wide) return centredX to handoffBarTop(area, w, h, controls, preferBottom = true, clearance = margin)
    val right = (area.right - margin - w).coerceIn(minX, maxX)
    val left = (area.left + margin).coerceIn(minX, maxX)
    val bottom = (area.bottom - margin - h).coerceIn(minY, maxY)
    fun clear(x: Int, y: Int): Boolean {
        val footprint = Bounds(x - margin / 2, y - margin / 2, x + w + margin / 2, y + h + margin / 2)
        return controls.none { it.intersects(footprint) }
    }
    val step = (h / 2).coerceAtLeast(1)
    var y = bottom
    while (y >= area.top + margin) {
        if (clear(right, y)) return right to y
        if (clear(left, y)) return left to y
        y -= step
    }
    return right to bottom
}
