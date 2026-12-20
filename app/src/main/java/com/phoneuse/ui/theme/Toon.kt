package com.phoneuse.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/**
 * Peeky, DoThis bot's character: the dark cursor with white eyes, the same one as the app icon and the agent's on-screen
 * pointer (design/peeky.py draws it as SVG). Its moods are told by the eyes and a small mark beside the tip.
 */
enum class Mood { HELLO, THINKING, WORKING, ASK, YAY, SLEEPY }

// Joyride blues (the user chose them over yellow, 2026-12-20). Names kept from the earlier toon palette.
// Colours sampled from the chosen logo sheet: saturated, flat or with a soft top-to-bottom gradient.
val ToonInk = Color(0xFF211D36)
val ToonCream = Color(0xFFFDF9F8)
val ToonBlush = Color(0xFF37ABFF)
val ToonSun = Color(0xFF8BEFFF)
val ToonLilac = Color(0xFFB380F6)
val ToonSky = Color(0xFF4EADFF)
val ToonPink = Color(0xFFFC517D)
val ToonOrange = Color(0xFF37ABFF)
val ToonCoral = Color(0xFF206DF3)
val ToonMint = Color(0xFF88F8C0)
val ToonCyan = Color(0xFF50D6F3)

/** The sunset of the logo sheet, top to bottom. */
val SunsetBrush = Brush.verticalGradient(listOf(Color(0xFF37ABFF), Color(0xFF206DF3), Color(0xFF163DAF)))
val MintSkyBrush = Brush.verticalGradient(listOf(ToonMint, ToonCyan))

private fun parse(d: String): Path = PathParser().parsePathString(d).toPath()

/** The cursor body in a 200 x 200 box, tip at the top left (60, 34). */
private val BODY by lazy {
    parse(
        "M60 34 C50 36 47 46 48 58 L56 150 C57 168 75 172 84 158 L99 134 L141 126 " +
            "C158 123 162 106 147 97 L76 40 C71 36 66 33 60 34 Z",
    )
}

/**
 * Peeky in a mood. It bobs, blinks now and then and squashes when the mood changes; the mood's mark moves (sparks
 * flick, dots bounce, confetti falls, Zzz drift). [still] draws one frame, for crowded places.
 */
@Composable
fun Toon(mood: Mood, modifier: Modifier = Modifier, still: Boolean = false, label: String? = null) {
    val t by if (still) {
        remember { mutableFloatStateOf(0.25f) }
    } else {
        rememberInfiniteTransition(label = "peeky").animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "t")
    }
    val blink = remember { Animatable(1f) }
    val squash = remember { Animatable(1f) }
    if (!still) {
        LaunchedEffect(mood) {
            while (true) {
                delay(2300L + (mood.ordinal * 410L) % 1600L)
                blink.animateTo(0.1f, tween(70))
                blink.animateTo(1f, tween(120))
            }
        }
        LaunchedEffect(mood) {
            squash.snapTo(0.84f)
            squash.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 380f))
        }
    }
    val semantics = label?.let { Modifier.semantics { contentDescription = it } } ?: Modifier
    Canvas(modifier.aspectRatio(1f).then(semantics)) {
        val k = size.width / 200f
        val wave = sin(t * 2 * PI).toFloat()
        val bob = if (mood == Mood.SLEEPY) wave * 1.5f else wave * 4f
        val sq = squash.value
        withTransform({
            scale(k, k, Offset.Zero)
            translate(0f, bob)
            scale(2f - sq, sq, Offset(100f, 170f))
        }) {
            peeky(mood, t, blink.value)
        }
    }
}

private fun DrawScope.line(p: Path, color: Color = ToonInk, width: Float = 4f) =
    drawPath(p, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))

private fun DrawScope.eye(x: Float, y: Float, rx: Float = 7f, ry: Float = 10f, open: Float = 1f) {
    val h = ry * 2 * open.coerceAtLeast(0.12f)
    drawOval(ToonCream, Offset(x - rx, y - h / 2), Size(rx * 2, h))
}

private fun DrawScope.peeky(mood: Mood, t: Float, blink: Float) {
    drawOval(ToonInk.copy(alpha = 0.10f), Offset(54f, 175f), Size(92f, 14f))
    // The dark cursor of the logo: its silhouette reads as a D and a T, for DoThis.
    // A cream rim keeps it visible on dark backgrounds (dark theme, the floating bar).
    drawPath(BODY, ToonCream, style = Stroke(12f, join = StrokeJoin.Round))
    drawPath(BODY, ToonInk)
    for ((x, y) in listOf(72f to 118f, 118f to 112f)) drawOval(ToonBlush, Offset(x - 7, y - 4), Size(14f, 8f))
    fun pulse(o: Float) = 0.55f + 0.45f * sin((t + o) * 2 * PI).toFloat()
    when (mood) {
        Mood.HELLO -> {
            eye(80f, 98f, open = blink)
            eye(104f, 94f, open = blink)
            // Sparks flick beside the tip.
            val a = pulse(0f)
            line(Path().apply { moveTo(34f, 30f); relativeLineTo(-10f * a, -6f * a); moveTo(30f, 46f); relativeLineTo(-12f * a, 0f); moveTo(46f, 18f); relativeLineTo(-5f * a, -10f * a) }, ToonSun, 5f)
        }
        Mood.THINKING -> {
            // Eyes drift up toward the dots.
            val look = 2f + 2f * sin(t * 2 * PI).toFloat()
            eye(78f, 92f - look, 6.5f, 9f, blink)
            eye(102f, 88f - look, 6.5f, 9f, blink)
            listOf(120f to ToonPink, 140f to ToonLilac, 160f to ToonSky).forEachIndexed { i, (x, c) ->
                val lift = sin((t * 3 - i * 0.22f) * 2 * PI).toFloat().coerceAtLeast(0f) * 7f
                drawCircle(c, 6f, Offset(x, 30f - lift))
            }
        }
        Mood.WORKING -> {
            eye(82f, 100f, open = blink)
            eye(106f, 96f, open = blink)
            drawLine(ToonCream, Offset(72f, 84f), Offset(92f, 88f), 5f, StrokeCap.Round)
            drawLine(ToonCream, Offset(96f, 84f), Offset(116f, 80f), 5f, StrokeCap.Round)
            val dash = (t * 3 % 1f) * 8f
            for ((y, len) in listOf(140f to 14f, 156f to 18f, 172f to 10f)) {
                drawLine(ToonOrange, Offset(166f + dash, y), Offset(166f + dash + len, y), 4f, StrokeCap.Round)
            }
        }
        Mood.ASK -> {
            eye(80f, 98f, 8f, 11f, blink)
            eye(106f, 94f, 8f, 11f, blink)
            val pop = 1f + 0.07f * sin(t * 4 * PI).toFloat()
            scale(pop, pop, Offset(151f, 38f)) {
                drawRoundRect(ToonSun, Offset(128f, 18f), Size(46f, 40f), CornerRadius(14f))
                drawRoundRect(ToonInk, Offset(128f, 18f), Size(46f, 40f), CornerRadius(14f), style = Stroke(5f))
                line(Path().apply { moveTo(143f, 32f); relativeQuadraticTo(8f, -8f, 15f, 0f); relativeQuadraticTo(3f, 8f, -7f, 10f); relativeLineTo(0f, 3f) }, width = 5f)
                drawCircle(ToonInk, 3f, Offset(151f, 50f))
            }
        }
        Mood.YAY -> {
            line(Path().apply { moveTo(72f, 100f); relativeQuadraticTo(8f, -12f, 16f, 0f); moveTo(96f, 96f); relativeQuadraticTo(8f, -12f, 16f, 0f) }, ToonCream, 5f)
            val bits = listOf(
                Triple(26f, 40f, ToonSun), Triple(150f, 40f, ToonPink), Triple(170f, 90f, ToonSky),
                Triple(20f, 110f, ToonLilac), Triple(110f, 10f, ToonMint),
            )
            bits.forEachIndexed { i, (x, y, c) ->
                val fall = ((t + i * 0.2f) % 1f) * 22f
                rotate(i * 37f + t * 360f, Offset(x + 4, y + 7 + fall)) {
                    drawRoundRect(c, Offset(x, y + fall), Size(8f, 14f), CornerRadius(3f))
                }
            }
        }
        Mood.SLEEPY -> {
            line(Path().apply { moveTo(72f, 98f); relativeQuadraticTo(8f, 6f, 16f, 0f); moveTo(96f, 94f); relativeQuadraticTo(8f, 6f, 16f, 0f) }, ToonCream, 5f)
            listOf(Triple(140f, 56f, 16f), Triple(164f, 30f, 12f)).forEachIndexed { i, (x, y, s) ->
                val phase = (t + i * 0.5f) % 1f
                translate(0f, -phase * 10f) {
                    line(Path().apply { moveTo(x, y - s); relativeLineTo(s * 0.9f, 0f); lineTo(x, y); relativeLineTo(s * 0.9f, 0f) }, ToonLilac.copy(alpha = 1f - phase * 0.8f))
                }
            }
        }
    }
}

/**
 * The agent's pointer on screen: Peeky itself, small, its tip exactly on [tip]. [press] 0..1 squishes it as it taps.
 * [unit] is one dp in pixels; Peeky is about 40 dp tall.
 */
fun DrawScope.peekyPointer(tip: Offset, unit: Float, press: Float, blink: Float = 1f) {
    val s = unit * 0.2f
    withTransform({
        translate(tip.x - 60f * s, tip.y - 34f * s)
        scale(s, s, Offset.Zero)
        scale(1f + press * 0.10f, 1f - press * 0.14f, Offset(60f, 34f))
    }) {
        translate(4f, 6f) { drawPath(BODY, ToonInk.copy(alpha = 0.25f)) }
        // A cream rim keeps the dark cursor visible over dark apps too.
        drawPath(BODY, ToonCream, style = Stroke(16f, join = StrokeJoin.Round))
        drawPath(BODY, ToonInk)
        eye(80f, 96f, 8f, 11f, blink)
        eye(104f, 92f, 8f, 11f, blink)
        for ((x, y) in listOf(72f to 118f, 118f to 112f)) drawOval(ToonBlush, Offset(x - 8, y - 5), Size(16f, 10f))
    }
}

private val POP_COLORS = listOf(ToonOrange, ToonPink, ToonLilac, ToonSky, ToonSun, ToonMint, ToonPink, ToonOrange)

/** The confetti pop where Peeky taps. [p] runs 0..1: the burst flies out and fades. */
fun DrawScope.tapPop(at: Offset, unit: Float, p: Float) {
    if (p <= 0f || p >= 1f) return
    val ease = 1f - (1f - p) * (1f - p)
    val alpha = 1f - p
    drawCircle(ToonOrange.copy(alpha = 0.7f * alpha), (8f + 18f * ease) * unit, at, style = Stroke(3f * unit))
    drawCircle(ToonPink.copy(alpha = 0.3f * alpha), 8f * unit * (1f - p * 0.5f), at)
    for (i in 0 until 8) {
        rotate(i * 45f, at) {
            val r0 = (12f + 14f * ease) * unit
            drawLine(POP_COLORS[i].copy(alpha = alpha), Offset(at.x, at.y - r0), Offset(at.x, at.y - r0 - 8f * unit * (1f - p * 0.6f)), 4f * unit, StrokeCap.Round)
        }
    }
}
