package com.phoneuse.ui.setup

import android.graphics.BlurMaskFilter
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.phoneuse.ui.theme.AppFont
import kotlin.math.ceil
import kotlin.math.pow

/*
 * What the first run's drawn scenes share: time turned into movement, and a pen for panels and words. A scene is a
 * function of its time and nothing else, so any moment of it can be drawn on its own, and playing it costs drawing only.
 */

internal fun mix(a: Float, b: Float, p: Float) = a + (b - a) * p
internal fun unit(v: Float) = v.coerceIn(0f, 1f)

/** Arriving: quick, then settling. */
internal fun arrive(p: Float): Float = if (p >= 1f) 1f else 1f - 2f.pow(-9f * p)

/** Travelling: easing out of one place and into the next. */
internal fun travel(p: Float): Float = if (p < 0.5f) 4 * p * p * p else 1f - (2f - 2f * p).pow(3) / 2f

/** How far something begun at [from] and taking [seconds] is at [t]: arriving, or travelling with [go]. */
internal fun part(t: Float, from: Float, seconds: Float): Float = arrive(unit((t - from) / seconds))
internal fun go(t: Float, from: Float, seconds: Float): Float = travel(unit((t - from) / seconds))

/** How far down a tap at [at] is: 0 up, 1 down. */
internal fun tapped(t: Float, at: Float): Float = when {
    t < at - 0.09f || t > at + 0.2f -> 0f
    t < at -> (t - at + 0.09f) / 0.09f
    else -> 1f - (t - at) / 0.2f
}

/**
 * Places passed one after another: the first row is where it starts, the others are (start, seconds, place…). Written
 * into [out], so that nothing is made while it plays.
 */
internal class Track(private val first: FloatArray, private vararg val rows: FloatArray) {
    fun at(t: Float, out: FloatArray) {
        first.copyInto(out)
        for (r in rows) {
            val p = go(t, r[0], r[1])
            if (p <= 0f) break
            for (i in out.indices) out[i] = mix(out[i], r[i + 2], p)
        }
    }
}

/** Looks: (when, x, y, open, smile), each taken up in a fifth of a second. */
internal class Looks(private vararg val rows: FloatArray) {
    fun at(t: Float, out: FloatArray) {
        for (i in 0..3) out[i] = rows[0][i + 1]
        for (n in 1 until rows.size) {
            val r = rows[n]
            if (t <= r[0]) break
            val p = part(t, r[0], 0.2f)
            for (i in 0..3) out[i] = mix(out[i], r[i + 1], p)
        }
    }
}

internal fun f(vararg v: Float) = v

/**
 * Words for a drawn scene, measured once each and then only drawn. Sizes are in the scene's own units: the scene is
 * scaled as a whole, so its words are too, whatever text size the phone is set to.
 */
internal class Words(private val measurer: TextMeasurer) {
    private data class Key(val text: String, val size: Float, val line: Float, val weight: Int, val tight: Float, val wide: Int, val center: Boolean, val strike: Boolean)

    private val made = HashMap<Key, TextLayoutResult>()

    /** [fit]: never wider than this, made smaller if need be. [wrap]: broken into lines of this width. */
    fun of(
        text: String, size: Float, line: Float = size * 1.3f, weight: Int = 500, tight: Float = 0f,
        fit: Float = 0f, wrap: Float = 0f, center: Boolean = false, strike: Boolean = false,
    ): TextLayoutResult {
        val key = Key(text, size, line, weight, tight, (if (wrap > 0f) wrap else -fit).toInt(), center, strike)
        return made.getOrPut(key) {
            val first = measure(text, size, line, weight, tight, wrap, center, strike)
            if (fit > 0f && first.size.width > fit) {
                val k = (fit / first.size.width * 0.99f).coerceAtLeast(0.55f)
                measure(text, size * k, line, weight, tight, 0f, center, strike)
            } else {
                first
            }
        }
    }

    private fun measure(text: String, size: Float, line: Float, weight: Int, tight: Float, wrap: Float, center: Boolean, strike: Boolean) = measurer.measure(
        text,
        TextStyle(
            fontFamily = AppFont, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, letterSpacing = tight.em,
            textAlign = if (center) TextAlign.Center else TextAlign.Start, textMotion = TextMotion.Animated,
            textDecoration = if (strike) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        ),
        constraints = if (wrap > 0f) Constraints(maxWidth = ceil(wrap).toInt(), minWidth = if (center) ceil(wrap).toInt() else 0) else Constraints(),
        density = UNITS, layoutDirection = LayoutDirection.Ltr,
    )

    private companion object {
        val UNITS = Density(1f, 1f)
    }
}

internal fun DrawScope.words(w: TextLayoutResult, x: Float, y: Float, color: Color, alpha: Float = 1f) {
    if (alpha > 0.004f) drawText(w, color, Offset(x, y), alpha.coerceAtMost(1f))
}

/** Colours of the drawn scenes, for the light theme and the dark one. */
internal class Look(
    val ink: Color, val grey: Color, val paneTop: Color, val paneBottom: Color, val rim: Color, val edge: Color,
    val soft: Color, val softer: Color, val solid: Color, val button: Color, val onButton: Color, val link: Color,
    val sheetTop: Color, val sheetBottom: Color, val off: Color,
    // Android's own pages, drawn plainly.
    val page: Color, val card: Color, val pageInk: Color, val pageGrey: Color, val bar: Color,
) {
    companion object {
        val Blue = Color(0xFF2C6BF2)
        val Light = Look(
            Color(0xFF0D1220), Color(0xFF4B5468), Color(0xE0FFFFFF), Color(0xBAF0F6FF), Color(0xF2FFFFFF), Color(0x6BFFFFFF),
            Color(0x9EFFFFFF), Color(0xC7FFFFFF), Color.White, Color(0xFF0D1220), Color.White, Color(0xFF2259D6),
            Color(0xFFF7FAFF), Color(0xFFE4EEFF), Color(0xFF8E99AF),
            Color(0xFFF3F4F7), Color.White, Color(0xFF17191E), Color(0xFF5B606B), Color(0xFFE3E5EA),
        )
        val Dark = Look(
            Color(0xFFF3F6FF), Color(0xFFBAC6E8), Color(0xD1344A9E), Color(0xDB1C2A6C), Color(0x4DFFFFFF), Color(0x1FFFFFFF),
            Color(0x1AFFFFFF), Color(0x26FFFFFF), Color(0xFF2B3D86), Color.White, Color(0xFF0D1220), Color(0xFFA9C6FF),
            Color(0xFF2A3B80), Color(0xFF1B2860), Color(0xFF6E7CA8),
            Color(0xFF0F1012), Color(0xFF1D1F23), Color(0xFFECEEF2), Color(0xFFA5AAB5), Color(0xFF2E3137),
        )
    }
}

/** A glass panel's own drawing: its tint, the light on its edge and the soft shadow it throws, made once per size. */
internal class Panel(val w: Float, val h: Float, private val r: Float, look: Look, sheet: Boolean = false) {
    private val fill = Brush.linearGradient(
        if (sheet) listOf(look.sheetTop, look.sheetBottom) else listOf(look.paneTop, look.paneBottom),
        Offset(w * 0.37f, 0f), Offset(w * 0.63f, h),
    )
    private val rim = Brush.verticalGradient(listOf(look.rim, look.edge), 0f, 40f)
    private val shadow = softShadow(w, h, r)
    private val round = CornerRadius(r)
    /** Not called size: inside a drawing that would be the whole canvas. */
    private val whole = Size(w, h)
    private val rimSize = Size(w - 1f, h - 1f)
    private val line = Stroke(1f)

    fun DrawScope.draw(alpha: Float = 1f) {
        if (alpha <= 0.004f) return
        val out = SPREAD.toInt()
        drawImage(
            shadow, srcSize = IntSize(shadow.width, shadow.height), dstOffset = IntOffset(-out, -out + FALL),
            dstSize = IntSize(shadow.width * COARSE, shadow.height * COARSE), alpha = alpha,
        )
        drawRoundRect(fill, size = whole, cornerRadius = round, alpha = alpha)
        drawRoundRect(rim, Offset(0.5f, 0.5f), rimSize, round, alpha, line)
    }

    private companion object {
        const val SPREAD = 60f
        const val FALL = 24
        const val COARSE = 6

        /** A soft shadow in a sixth of its size, with the panel itself cut out: glass shows what is behind it, not its shadow. */
        fun softShadow(w: Float, h: Float, r: Float): ImageBitmap {
            val k = 1f / COARSE
            val picture = ImageBitmap(ceil((w + 2 * SPREAD) * k).toInt(), ceil((h + 2 * SPREAD) * k).toInt())
            val canvas = android.graphics.Canvas(picture.asAndroidBitmap())
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x57040C38
                maskFilter = BlurMaskFilter(26f * k, BlurMaskFilter.Blur.NORMAL)
            }
            val x = SPREAD * k
            canvas.drawRoundRect(x + 4 * k, x, x + (w - 4) * k, x + h * k, r * k, r * k, paint)
            val cut = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                blendMode = android.graphics.BlendMode.CLEAR
            }
            canvas.drawRoundRect(x + k, x + (1 - FALL) * k, x + (w - 1) * k, x + (h - 1 - FALL) * k, r * k, r * k, cut)
            return picture
        }
    }
}

internal fun DrawScope.panel(p: Panel, x: Float, y: Float, alpha: Float = 1f, inside: DrawScope.() -> Unit) = translate(x, y) {
    with(p) { draw(alpha) }
    inside()
}

internal fun DrawScope.box(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float, alpha: Float = 1f) =
    drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r), alpha = unit(alpha))

/** A switch, [on] of the way (0..1). */
internal fun DrawScope.toggle(x: Float, y: Float, on: Float, off: Color) {
    box(if (on > 0.5f) Look.Blue else off, x, y, 54f, 32f, 16f)
    drawCircle(Color.White, 12f, Offset(x + 16f + 22f * on, y + 16f))
}

/** A tick that is being drawn, [p] of the way, in a 24-unit box. */
internal fun DrawScope.tick(x: Float, y: Float, side: Float, p: Float, color: Color, width: Float = 3f) {
    if (p <= 0f) return
    val u = side / 24f
    // The short arm is two sevenths of the line.
    val a = Offset(x + 5f * u, y + 12.5f * u)
    val b = Offset(x + 9.5f * u, y + 17f * u)
    val c = Offset(x + 19f * u, y + 7.5f * u)
    val first = unit(p / 0.32f)
    drawLine(color, a, Offset(mix(a.x, b.x, first), mix(a.y, b.y, first)), width * u, androidx.compose.ui.graphics.StrokeCap.Round)
    if (p > 0.32f) {
        val second = unit((p - 0.32f) / 0.68f)
        drawLine(color, b, Offset(mix(b.x, c.x, second), mix(b.y, c.y, second)), width * u, androidx.compose.ui.graphics.StrokeCap.Round)
    }
}
