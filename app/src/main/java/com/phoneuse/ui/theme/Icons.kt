package com.phoneuse.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The app's own icons, one family on a 24 grid: what people press or look for is a solid, soft shape; small signs
 * (chevrons, plus, close) are round lines of the same weight. Tint them with `Icon(tint = …)`.
 *
 * bench/screens/icons.py reads this file and writes the sheet to judge them by eye (bench/screens/icons.html) and the
 * widgets' and notifications' drawables, so there is one drawing of each. Run it after a change here.
 */
object PuIcons {
    /** The one line weight. It is 1.6 px wide at 16 dp, as heavy to the eye as the solid shapes. */
    private const val LINE = 2.4f

    private class Part(val path: String, val filled: Boolean, val width: Float)

    /** A filled shape. A shape inside it is cut out. [soft] rounds every corner by drawing round the edge as well. */
    private fun solid(path: String, soft: Float = 0f) = Part(path, true, soft)

    private fun line(path: String, width: Float = LINE) = Part(path, false, width)

    private fun dot(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0Z"

    private fun box(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}" +
            "h${2 * r - w}a$r $r 0 0 1 ${-r} ${-r}v${2 * r - h}a$r $r 0 0 1 $r ${-r}Z"

    private fun icon(name: String, vararg parts: Part) = build(name, parts, turns = false)

    /** An icon that points along the line of reading: it turns round where text runs from right to left (Arabic). */
    private fun pointing(name: String, vararg parts: Part) = build(name, parts, turns = true)

    private fun build(name: String, parts: Array<out Part>, turns: Boolean): ImageVector {
        val ink = SolidColor(Color.Black)
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = turns)
        for (p in parts) {
            b.addPath(
                pathData = addPathNodes(p.path),
                pathFillType = PathFillType.EvenOdd,
                fill = ink.takeIf { p.filled },
                stroke = ink.takeIf { p.width > 0f },
                strokeLineWidth = p.width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    // Small signs.
    val Menu by lazy { pointing("menu", line("M4.5 8.25h15M4.5 15.75h9")) }
    val Plus by lazy { icon("plus", line("M12 5.25v13.5M5.25 12h13.5")) }
    val Close by lazy { icon("close", line("M6.75 6.75l10.5 10.5M17.25 6.75l-10.5 10.5")) }
    val Check by lazy { icon("check", line("M5.25 12.6l3.7 3.7a1 1 0 0 0 1.42 0L18.75 7.9")) }
    val ThumbUp by lazy {
        icon("thumbup", line("M7.5 10.6v8.9H5a1.25 1.25 0 0 1-1.25-1.25v-6.4A1.25 1.25 0 0 1 5 10.6zM7.5 10.6l3.6-6.4a1.9 1.9 0 0 1 2.4 1.9v3.4h4.7a2 2 0 0 1 2 2.35l-1.1 6a2 2 0 0 1-2 1.65H7.5", 2f))
    }
    val ThumbDown by lazy {
        icon("thumbdown", line("M16.5 13.4v-8.9H19a1.25 1.25 0 0 1 1.25 1.25v6.4A1.25 1.25 0 0 1 19 13.4zM16.5 13.4l-3.6 6.4a1.9 1.9 0 0 1-2.4-1.9v-3.4H5.8a2 2 0 0 1-2-2.35l1.1-6a2 2 0 0 1 2-1.65H16.5", 2f))
    }
    val ChevronDown by lazy { icon("down", line("M6.5 9.5l4.8 4.8a1 1 0 0 0 1.4 0l4.8-4.8")) }
    val ChevronUp by lazy { icon("up", line("M6.5 14.5l4.8-4.8a1 1 0 0 1 1.4 0l4.8 4.8")) }
    val ChevronRight by lazy { icon("right", line("M9.5 6.5l4.8 4.8a1 1 0 0 1 0 1.4l-4.8 4.8")) }
    val ChevronLeft by lazy { icon("left", line("M14.5 6.5l-4.8 4.8a1 1 0 0 0 0 1.4l4.8 4.8")) }
    val Back by lazy { pointing("back", line("M14.6 5l-6.3 6.3a1 1 0 0 0 0 1.4l6.3 6.3")) }
    val Step by lazy { pointing("step", line("M5 12h13.5M13 6.2l5.1 5.1a1 1 0 0 1 0 1.4L13 17.8")) }
    val Undo by lazy { pointing("undo", line("M8.6 4.75L4.9 8.45a1 1 0 0 0 0 1.4l3.7 3.7M5.5 9.15h8.75a5.05 5.05 0 0 1 0 10.1H9.5")) }
    val Alert by lazy { icon("alert", line("M12 5.75v7.5", 2.8f), solid(dot(12f, 17.75f, 1.65f))) }
    val More by lazy { icon("more", solid(dot(5.25f, 12f, 1.9f)), solid(dot(12f, 12f, 1.9f)), solid(dot(18.75f, 12f, 1.9f))) }
    val Search by lazy { icon("search", line(dot(10.75f, 10.75f, 6.25f) + "M15.4 15.4l4.35 4.35")) }
    val Expand by lazy {
        icon("expand", line("M14.25 4.5H18.5a1 1 0 0 1 1 1V9.75M9.75 19.5H5.5a1 1 0 0 1-1-1V14.25M18.9 5.1L14 10M5.1 18.9L10 14"))
    }
    val Lines by lazy { pointing("lines", line("M4.75 6.25h14.5M4.75 12h10.5M4.75 17.75h6.5", 2.8f)) }

    // What people press.
    val Mic by lazy {
        icon("mic", solid(box(8.3f, 2.25f, 7.4f, 12f, 3.7f)), line("M5.2 11.4a6.8 6.8 0 0 0 13.6 0M12 18.2v2.9"))
    }

    /** Live: a voice as five bars. */
    val Wave by lazy { icon("wave", line("M3.75 10.6v2.8M7.9 7.2v9.6M12 3.9v16.2M16.1 7.2v9.6M20.25 10.6v2.8", 2.6f)) }
    val Send by lazy { icon("send", line("M12 19.25V5.75M5.9 11.1l5.4-5.4a1 1 0 0 1 1.4 0l5.4 5.4", 2.8f)) }

    /** Start: on the home's tasks, which begin with one tap. */
    val Play by lazy { icon("play", solid("M8.5 6.4v11.2L17.4 12z", 4.4f)) }
    val Stop by lazy { icon("stop", solid(box(4.75f, 4.75f, 14.5f, 14.5f, 4f))) }
    val Bolt by lazy { icon("bolt", solid("M12.6 4.4L6.4 12.7h5.1L11.1 19.6l6.5-8.3h-5.1z", 3.4f)) }

    // Things.
    val Pin by lazy {
        icon("pin", solid("M12 2.25a7.6 7.6 0 0 0-7.6 7.6c0 4.75 3.9 8.9 6.1 10.95a2.2 2.2 0 0 0 3 0c2.2-2.05 6.1-6.2 6.1-10.95A7.6 7.6 0 0 0 12 2.25z" + dot(12f, 9.85f, 2.75f)))
    }
    val Route by lazy {
        icon("route", solid(dot(5.6f, 18f, 2.9f)), solid(dot(18.4f, 6f, 2.9f)), line("M10 18h5.6a3 3 0 0 0 0-6H8.4a3 3 0 0 1 0-6H14"))
    }
    val Photo by lazy {
        icon(
            "photo",
            solid(
                box(2.5f, 3.75f, 19f, 16.5f, 4.5f) + dot(8.1f, 9f, 1.8f) +
                    "M6.55 17.3a.95 .95 0 0 1-.73-1.55l2.1-2.5a1.3 1.3 0 0 1 2 0l1.3 1.55 2.7-3.7a1.3 1.3 0 0 1 2.12 .03l3.1 4.67a.95 .95 0 0 1-.8 1.5z",
            ),
        )
    }
    val Bubble by lazy {
        icon("bubble", solid("M7.25 3.5h9.5a5 5 0 0 1 5 5v4.75a5 5 0 0 1-5 5h-4.2l-4.1 3.05a1 1 0 0 1-1.6-.8v-2.27a5 5 0 0 1-4.6-4.98V8.5a5 5 0 0 1 5-5z"))
    }
    val Calendar by lazy {
        icon(
            "calendar",
            solid("M7.25 4.25h9.5a4.5 4.5 0 0 1 4.5 4.4H2.75a4.5 4.5 0 0 1 4.5-4.4z"),
            solid("M2.75 10.6h18.5v5.9a4.5 4.5 0 0 1-4.5 4.5h-9.5a4.5 4.5 0 0 1-4.5-4.5z" + dot(15.9f, 15.8f, 1.8f)),
            line("M7.75 3v2.5M16.25 3v2.5"),
        )
    }
    val Folder by lazy {
        icon("folder", solid("M6.5 4.25h2.9a3 3 0 0 1 2.2 .97l1 1.07a1.5 1.5 0 0 0 1.1 .46h3.8a4 4 0 0 1 4 4v5a4 4 0 0 1-4 4h-11a4 4 0 0 1-4-4v-7.5a4 4 0 0 1 4-4z"))
    }
    val Question by lazy {
        icon(
            "question",
            solid(
                dot(12f, 12f, 9.75f) + "M8.05 9.45a3.95 3.95 0 1 1 5.85 3.45c-.55 .3-.75 .6-.75 1.05a1.15 1.15 0 0 1-2.3 0" +
                    "c0-1.45 .85-2.4 1.95-3.05a1.65 1.65 0 1 0-2.45-1.45 1.15 1.15 0 0 1-2.3 0z" + dot(12f, 17.2f, 1.35f),
            ),
        )
    }
    val Lock by lazy {
        icon("lock", solid(box(4.5f, 9.75f, 15f, 11.75f, 4f) + dot(12f, 15.6f, 1.75f)), line("M8 10.25V7.4a4 4 0 0 1 8 0v2.85"))
    }
    val Key by lazy {
        icon("key", solid(dot(7.9f, 16.1f, 5.65f) + dot(7.9f, 16.1f, 1.9f)), line("M11.6 12.4l8.4-8.4M18.9 5.1l1.9 1.9M15.4 8.6l2.3 2.3", 2.7f))
    }

    /** A message on its way. */
    val Plane by lazy {
        icon(
            "plane",
            solid("M21.2 6a2.6 2.6 0 0 0-3.3-3.3L4 7.35a2.35 2.35 0 0 0-.35 4.3l5.55 2.9a.6 .6 0 0 1 .25 .25l2.9 5.55a2.35 2.35 0 0 0 4.3-.35zM10.75 12.05l4.4-4.4a.85 .85 0 0 1 1.2 1.2l-4.4 4.4a.85 .85 0 0 1-1.2-1.2z"),
        )
    }
    val Trash by lazy {
        icon(
            "trash",
            solid("M5.4 9.25h13.2l-.72 8.6a4 4 0 0 1-3.98 3.65h-3.8a4 4 0 0 1-3.98-3.65z" + box(9.1f, 12.2f, 1.8f, 6f, 0.9f) + box(13.1f, 12.2f, 1.8f, 6f, 0.9f)),
            line("M4.5 6.6h15M9 6.2V5.4a2 2 0 0 1 2-2h2a2 2 0 0 1 2 2v.8"),
        )
    }
    val Card by lazy {
        icon(
            "card",
            solid("M6.5 4.25h11a4.5 4.5 0 0 1 4.5 4.1H2a4.5 4.5 0 0 1 4.5-4.1z"),
            solid("M2 10.75h20v4.5a4.5 4.5 0 0 1-4.5 4.5h-11a4.5 4.5 0 0 1-4.5-4.5z" + box(5.5f, 14.2f, 4.8f, 1.9f, 0.95f)),
        )
    }
    val Shield by lazy {
        icon(
            "shield",
            solid(
                "M10.85 2.75a3.4 3.4 0 0 1 2.3 0l5.2 1.9a3 3 0 0 1 1.95 2.8v3.6c0 4.75-2.95 8.35-7.05 10.2a3 3 0 0 1-2.5 0c-4.1-1.85-7.05-5.45-7.05-10.2v-3.6a3 3 0 0 1 1.95-2.8z" +
                    "M9.24 11.16L10.98 12.9L14.84 8.87A1.05 1.05 0 0 1 16.36 10.33L11.76 15.13A1.05 1.05 0 0 1 10.26 15.14L7.76 12.64A1.05 1.05 0 0 1 9.24 11.16Z",
            ),
        )
    }
    val Copy by lazy {
        icon("copy", solid(box(8f, 8f, 13.25f, 13.25f, 4f)), line("M5.4 15.1a3 3 0 0 1-1.45-2.55V7A3.05 3.05 0 0 1 7 3.95h5.55a3 3 0 0 1 2.55 1.45", 2.2f))
    }
    val Share by lazy {
        icon("share", solid(dot(17.6f, 5.6f, 3.1f)), solid(dot(6.2f, 12f, 3.1f)), solid(dot(17.6f, 18.4f, 3.1f)), line("M6.2 12l11.4-6.4M6.2 12l11.4 6.4", 2.2f))
    }
    val Phone by lazy {
        icon(
            "phone",
            solid(
                "M7.55 3.25a2.3 2.3 0 0 1 2.15 1.5l.95 2.5a2.3 2.3 0 0 1-.63 2.5l-.92 .85a10.3 10.3 0 0 0 4.3 4.3l.85-.92a2.3 2.3 0 0 1 2.5-.63l2.5 .95a2.3 2.3 0 0 1 1.5 2.15v1.45" +
                    "a2.9 2.9 0 0 1-3.1 2.85C9.85 20.2 3.8 14.15 3.25 6.35A2.9 2.9 0 0 1 6.1 3.25z",
            ),
        )
    }
    val Gear by lazy {
        icon(
            "gear", solid(dot(12f, 12f, 7f) + dot(12f, 12f, 2.9f)),
            line("M12 5V3.9M12 19v1.1M5 12H3.9M19 12h1.1M7.05 7.05l-.78-.78M16.95 16.95l.78 .78M7.05 16.95l-.78 .78M16.95 7.05l.78-.78", 3.8f),
        )
    }

    /** Off limits: what the bot stays out of. */
    val Block by lazy { icon("block", solid(dot(12f, 12f, 9.75f) + box(6.5f, 10.5f, 11f, 3f, 1.5f))) }
    val Star by lazy {
        icon("star", solid("M12 4.25L14.44 9.39L20.08 10.12L15.95 14.03L17 19.63L12 16.9L7 19.63L8.05 14.03L3.92 10.12L9.56 9.39z", 3.8f))
    }

    /** No end to it: a plan without a limit. */
    val Endless by lazy {
        icon("endless", line("M12 12c-1.95-2.85-3.4-4.15-5.3-4.15a4.15 4.15 0 0 0 0 8.3c1.9 0 3.35-1.3 5.3-4.15s3.4-4.15 5.3-4.15a4.15 4.15 0 0 1 0 8.3c-1.9 0-3.35-1.3-5.3-4.15z", 2.8f))
    }

    // Attach sheet (ChatPhoto board).
    val Camera by lazy {
        icon(
            "camera",
            solid("M9.6 3.75h4.8a2.5 2.5 0 0 1 2.1 1.15l.65 1a1.5 1.5 0 0 0 1.05 .67A4.4 4.4 0 0 1 21.75 10.9v4.95a4.4 4.4 0 0 1-4.4 4.4H6.65a4.4 4.4 0 0 1-4.4-4.4V10.9a4.4 4.4 0 0 1 3.55-4.33 1.5 1.5 0 0 0 1.05-.67l.65-1a2.5 2.5 0 0 1 2.1-1.15z" + dot(12f, 13.1f, 4f) + dot(12f, 13.1f, 2f)),
        )
    }
    val Keyboard by lazy {
        icon(
            "keyboard",
            solid(
                box(2f, 5.25f, 20f, 13.5f, 3.75f) + dot(6.5f, 9.75f, 1.15f) + dot(10.17f, 9.75f, 1.15f) + dot(13.83f, 9.75f, 1.15f) +
                    dot(17.5f, 9.75f, 1.15f) + box(7.25f, 13.4f, 9.5f, 2.1f, 1.05f),
            ),
        )
    }
    val Screen by lazy { icon("screen", solid(box(5.5f, 1.9f, 13f, 20.2f, 4f) + box(9.75f, 17.4f, 4.5f, 1.9f, 0.95f))) }
    val File by lazy {
        icon(
            "file",
            solid("M7.75 2.25h4.6a.6 .6 0 0 1 .6 .6V7.4a3.4 3.4 0 0 0 3.4 3.4h3.55a.6 .6 0 0 1 .6 .6v6.1a4.25 4.25 0 0 1-4.25 4.25h-8.5A4.25 4.25 0 0 1 3.5 17.5v-11a4.25 4.25 0 0 1 4.25-4.25z" + box(7.3f, 15.6f, 7f, 1.9f, 0.95f)),
            solid("M15.1 3.35a.65 .65 0 0 1 1.12-.45l3.95 4.35a.65 .65 0 0 1-.48 1.1h-3.3a1.3 1.3 0 0 1-1.29-1.3z"),
        )
    }
}
