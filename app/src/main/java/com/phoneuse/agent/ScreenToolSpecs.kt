package com.phoneuse.agent

import com.phoneuse.model.ToolSpec
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/*
 * The screen tools' specs. Their logic is ToolExecutor's own screen module (it shares the executor's screen
 * state); delegate is run by AgentLoop's helper and is offered only while that helper works.
 */

private val index = prop("integer", "Element number shown as [n] on the screen.")
private val coordX = prop("integer", "X in screen pixels (the ruler along a picture's top edge; a picture is smaller than the screen).")
private val coordY = prop("integer", "Y in screen pixels (the ruler along a picture's left edge).")

internal const val MAX_LINK_LABEL_LENGTH = 120

private val direction = enumProp("Scroll direction.", listOf("up", "down", "left", "right"))

private val batchActions = buildJsonObject {
    put("type", "array")
    put(
        "description",
        "Steps run in order. Allowed tools: tap, long_press, type_text, scroll, swipe, pinch, rotate, two_finger_swipe, touch_path, press_key, " +
            "open_app, open_uri, wait. Use rotate or two_finger_swipe only as the first step, with coordinates and no args.target. " +
            "A step that names an element uses args.index (on the screen you saw) or " +
            "args.target, the element's visible label (button text, tab name, field hint). target works on screens " +
            "you have not seen yet: the step waits up to 3 s for the label to appear, so one batch can run through " +
            "several screens. A step that pays, sends, deletes or changes a setting carries risk and effect in its " +
            "args like the single tool. Stops where a target never appears, an index is gone or a step fails, and " +
            "returns the screen there.",
    )
    putJsonObject("items") {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("tool") { put("type", "string") }
            putJsonObject("args") { put("type", "object") }
        }
        putJsonArray("required") {
            add(JsonPrimitive("tool"))
            add(JsonPrimitive("args"))
        }
    }
}

private val strokes = buildJsonObject {
    put("type", "array")
    put("description", "Each stroke is [x, y, x, y, ...] in screen pixels, in order, with a point at every turn. One point alone is a tap.")
    putJsonObject("items") {
        put("type", "array")
        putJsonObject("items") { put("type", "integer") }
    }
}

internal object ScreenToolSpecs {
    val all: List<ToolSpec> = listOf(
        ToolSpec(
            "tap",
            "Tap an element by index, or a point by x and y. Set user_authorized only if the user explicitly asked for this send/post action.",
            schema(
                props = mapOf(
                    "index" to index, "x" to coordX, "y" to coordY,
                    "user_authorized" to prop("boolean", "True if the user explicitly asked for this send/post action."),
                ) + RiskJudge.PROPS,
            ),
        ),
        ToolSpec(
            "long_press",
            "Long-press an element by index, or a point by x and y.",
            schema(props = mapOf("index" to index, "x" to coordX, "y" to coordY) + RiskJudge.PROPS),
        ),
        ToolSpec(
            "type_text",
            "Type text into an editable element. Set submit to press the keyboard action key afterwards.",
            schema(
                required = listOf("index", "text"),
                props = mapOf(
                    "index" to index,
                    "text" to prop("string", "Text to enter."),
                    "submit" to prop("boolean", "Press Enter/Search after typing."),
                    "user_authorized" to prop("boolean", "True if the user explicitly asked to send this text."),
                ) + RiskJudge.PROPS,
            ),
        ),
        ToolSpec(
            "scroll",
            "Scroll by index (a scrollable element), at a point (x, y: scrolls just the list, carousel, picker, " +
                "dropdown or comment sheet under it), or the main list. A widget on the home screen scrolls only inside itself: pass its index. Pick the size for the situation: " +
                "'nudge' moves a few lines (reveal a half-hidden item, line up a row, step a picker or slider list), " +
                "'half' about half the box, 'page' a full screenful (reading on, next reel or post). A small area " +
                "takes a small scroll inside its own edges.",
            schema(
                required = listOf("direction"),
                props = mapOf(
                    "index" to index, "direction" to direction,
                    "amount" to enumProp("How far: nudge, half or page (default page).", listOf("nudge", "half", "page")),
                    "x" to prop("integer", "X of a point inside the area to scroll (instead of index)."),
                    "y" to prop("integer", "Y of a point inside the area to scroll (instead of index)."),
                    "parts" to prop(
                        "integer",
                        "2-4: read a long page in one call. Scrolls parts-1 pages and returns each part's new " +
                            "text with its place on the page (and a picture strip of only the new rows).",
                    ),
                    "back_to_part" to prop("integer", "After a scan: scroll back to that part, to tap or point at something in it."),
                ),
            ),
        ),
        ToolSpec(
            "swipe",
            "Swipe between two points. Start away from the screen edges: an edge start is the system back/home " +
                "gesture, so starts near an edge are moved inward. Prefer scroll for lists.",
            schema(
                required = listOf("x1", "y1", "x2", "y2"),
                props = mapOf(
                    "x1" to coordX, "y1" to coordY,
                    "x2" to coordX, "y2" to coordY,
                    "duration_ms" to prop("integer", "Swipe duration in milliseconds (default 300)."),
                ) + RiskJudge.PROPS,
            ),
        ),
        ToolSpec(
            "pinch",
            "Two-finger pinch centered on a point: zoom in (fingers spread) or out (fingers close) on a map, photo, " +
                "document or game board. Repeat it to zoom further.",
            schema(
                required = listOf("x", "y", "zoom"),
                props = mapOf(
                    "x" to coordX, "y" to coordY,
                    "zoom" to enumProp("in makes things bigger, out smaller.", listOf("in", "out")),
                ),
            ),
        ),
        ToolSpec(
            "rotate",
            "Turn a selected sticker or a map by twisting two fingers around (x, y). They start to the left and right of the pivot. " +
                "Choose a smaller spread_px to fit both fingers on a narrow target. Near an edge the pivot or spread may change. " +
                "The result reports the actual pivot and finger starts. Check the resulting screen before adjusting.",
            schema(
                required = listOf("x", "y", "direction", "degrees"),
                props = mapOf(
                    "x" to coordX, "y" to coordY,
                    "direction" to enumProp("Turn as viewed on screen.", listOf("clockwise", "counterclockwise")),
                    "degrees" to prop("integer", "Amount of rotation, from 1 to 180 degrees."),
                    "spread_px" to prop("integer", "Optional positive distance between finger starts in pixels. Defaults to about a third of the short screen side, also the maximum. Fitted to even pixels (minimum 2)."),
                ) + RiskJudge.PROPS,
            ),
        ),
        ToolSpec(
            "two_finger_swipe",
            "Move two fingers side by side in the same direction, keeping their spacing. The midpoint travels from (x1, y1) to (x2, y2). " +
                "Use it to pan a drawing canvas or tilt a 3D map when the app supports it. " +
                "Aim away from edges because both contacts can shift inward. Check the resulting screen.",
            schema(
                required = listOf("x1", "y1", "x2", "y2"),
                props = mapOf(
                    "x1" to coordX, "y1" to coordY, "x2" to coordX, "y2" to coordY,
                    "duration_ms" to prop("integer", "Duration in milliseconds, from 1 to 10000 (default 300)."),
                ) + RiskJudge.PROPS,
            ),
        ),
        ToolSpec(
            "touch_path",
            "Move a finger like a hand does: draw, write, trace, scratch a card off, join dots, make a move in a game, double tap " +
                "(the same one-point stroke twice), or drag and drop (hold). The finger passes exactly through your points, one " +
                "stroke after another. Look at the picture before and after; if it landed off, correct by what you see.",
            schema(
                props = mapOf(
                    "strokes" to strokes,
                    "smooth" to prop("boolean", "Curve through the points instead of straight lines."),
                    "fit" to prop("boolean", "Drawing something: the app sizes it and places it on the free canvas for you. Give all its strokes in one call."),
                    "hold" to prop("boolean", "Drag and drop: press the first point until it lifts, move, rest on the last point, let go."),
                    "together" to prop("boolean", "All strokes at once, one finger each."),
                    "shape" to enumProp("Instead of strokes: fill a box with a zigzag (scratching) or draw a circle in it.", listOf("zigzag", "circle")),
                    "index" to prop("integer", "The element whose box the shape fills, or give the box as x1, y1, x2, y2."),
                    "x1" to coordX, "y1" to coordY, "x2" to coordX, "y2" to coordY,
                    "duration_ms" to prop("integer", "Time for each stroke, 1 to 10000. Leave it out for a natural speed."),
                ) + RiskJudge.PROPS,
            ),
        ),
        ToolSpec(
            "press_key",
            "Press a system key.",
            schema(
                required = listOf("key"),
                props = mapOf(
                    "key" to enumProp(
                        "System key.",
                        listOf("back", "home", "recents", "notifications", "quick_settings"),
                    ),
                ),
            ),
        ),
        ToolSpec(
            "open_app",
            "Open an app by package name, or by a part of its label.",
            schema(
                props = mapOf(
                    "package" to prop("string", "Package name."),
                    "name" to prop("string", "App label or part of it."),
                    "fresh" to prop("boolean", "Start the app over at its start screen instead of where it was last left."),
                ),
            ),
        ),
        ToolSpec(
            "open_uri",
            "Open a URI: a web or app link (https:, tel:, geo:, ...), an intent: deep link " +
                "(intent://...#Intent;...;end), or a bare Settings action such as android.settings.DISPLAY_SETTINGS.",
            schema(
                required = listOf("uri"),
                props = mapOf(
                    "uri" to prop("string", "URI, intent: URI, or android.settings.* action name."),
                    "label" to prop("string", "Optional short action label for the chat in the user's language, up to $MAX_LINK_LABEL_LENGTH characters. " +
                        "Describe what you intend to do, for example ‘Find the train timetable’. Omit the URI and any claimed outcome."),
                ),
            ),
        ),
        ToolSpec(
            "list_apps",
            "List installed apps, optionally filtered by label or package.",
            schema(props = mapOf("query" to prop("string", "Case-insensitive filter."))),
        ),
        ToolSpec(
            "screenshot",
            "Capture a screenshot together with the current screen elements.",
            schema(),
        ),
        ToolSpec(
            "wait",
            "Wait before looking at the screen again.",
            schema(required = listOf("ms"), props = mapOf("ms" to prop("integer", "Milliseconds, at most 5000."))),
        ),
        ToolSpec(
            "batch",
            "Run several steps, across several screens, in one call. Every call you save is seconds saved.",
            schema(required = listOf("actions"), props = mapOf("actions" to batchActions)),
        ),
        ToolSpec(
            "delegate",
            "Hand one mechanical, bounded piece of work in the open app to a fast helper model, e.g. scroll the " +
                "whole result list and collect each item's name and price, page through reviews, or repeat a tap. " +
                "The helper acts through the same safety checks, reports back with the screen it ended on, and you " +
                "keep every decision: what to pick, what to answer. Do not delegate judgement, sending or paying.",
            schema(
                required = listOf("task"),
                props = mapOf(
                    "task" to prop("string", "Exactly what to do and what to collect, in one or two sentences."),
                    "done_when" to prop("string", "When to stop, e.g. 'the list ends' or '30 items collected'."),
                    "max_steps" to prop("integer", "Helper model calls allowed (default 15, at most 30)."),
                ),
            ),
        ),
        ToolSpec(
            "get_screen",
            "Look at the phone's current screen (element tree), optionally with a screenshot. Call it when you need the phone state.",
            schema(props = mapOf("screenshot" to prop("boolean", "Also capture a screenshot."))),
        ),
    )
}
