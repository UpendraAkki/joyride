package com.phoneuse.service

import com.phoneuse.i18n.tr
import com.phoneuse.screen.UiNode

/** The few words the cursor carries: what the agent is doing right where it points. */
object CursorLabels {
    private const val MAX_NAME = 22
    private const val MAX_TYPED = 18

    val TAP: String get() = tr("Tap", "탭")
    val HOLD: String get() = tr("Hold", "길게 누르기")
    val SWIPE: String get() = tr("Scroll", "스크롤")
    val DRAW: String get() = tr("Draw", "그리기")
    val ZOOM: String get() = tr("Zoom", "확대/축소")
    val DRAG: String get() = tr("Drag", "끌기")

    /** "Tap Search": [verb] and the element's own name, when it has a short readable one. */
    fun of(verb: String, node: UiNode): String {
        val name = (node.text ?: node.contentDescription)?.lineSequence()?.firstOrNull()?.trim().orEmpty()
        if (name.isEmpty()) return verb
        return "$verb " + if (name.length > MAX_NAME) name.take(MAX_NAME - 1) + "…" else name
    }

    /** "Type lofi music": never the whole text, and never more than a glance's worth. */
    fun typing(text: String): String {
        val shown = text.lineSequence().firstOrNull()?.trim().orEmpty()
        val verb = tr("Type", "입력")
        if (shown.isEmpty()) return verb
        return "$verb " + if (shown.length > MAX_TYPED) shown.take(MAX_TYPED - 1) + "…" else shown
    }
}
