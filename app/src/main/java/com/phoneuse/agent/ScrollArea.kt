package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.UiNode

/**
 * Where a scroll goes. A list in a home-screen widget, a sheet or half a screen has to be stroked inside its own edges:
 * a stroke through the middle of the screen misses it, or moves what is behind it.
 */
internal object ScrollArea {
    private fun sideways(direction: String) = direction == "left" || direction == "right"

    /** [n] moves along [direction]'s line. An old pager says only that it goes on, not which way. */
    private fun along(n: UiNode, direction: String) = if (sideways(direction)) n.horizontal || !(n.moreAfter || n.moreBefore) else !n.horizontal

    private fun goesOn(n: UiNode, direction: String) = if (direction == "down" || direction == "right") n.moreAfter else n.moreBefore

    private val UiNode.shown: Bounds get() = uncovered ?: bounds
    private fun area(b: Bounds) = (b.right - b.left).toLong() * (b.bottom - b.top)

    /** The smallest list under (x, y) that moves along [direction], cut to the display; null when none does. */
    fun at(x: Int, y: Int, direction: String, screen: CompressedScreen): Bounds? = screen.elements.values
        .filter { it.scrollable && !it.covered && along(it, direction) }
        .map { it.shown }
        .filter { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
        .minByOrNull(::area)?.clippedTo(screen.displayWidth, screen.displayHeight)

    /**
     * The element a scroll without a place is for, when the middle of the screen is not: the largest list that can still
     * go [direction], if it takes up less than half the screen. Null: the middle of the screen is right.
     */
    fun small(direction: String, screen: CompressedScreen): Pair<Int, Bounds>? {
        val (index, node) = screen.elements.entries
            .filter { (_, n) -> n.scrollable && !n.covered && along(n, direction) && goesOn(n, direction) }
            .maxByOrNull { (_, n) -> area(n.shown.clippedTo(screen.displayWidth, screen.displayHeight)) } ?: return null
        val box = node.shown.clippedTo(screen.displayWidth, screen.displayHeight)
        if (2 * area(box) >= screen.displayWidth.toLong() * screen.displayHeight) return null
        return index to box
    }
}
