package com.phoneuse.ui.theme

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * What the cursor feels, shown only with its eyes. The body never changes: the eyes carry everything.
 * Shape and pearl finish after fundotinc/joyride (MIT), whose cursor has the same two oval eyes.
 */
enum class EyeMood {
    /** Awake and friendly: open eyes, blinks now and then. */
    IDLE,
    /** Reading the screen: eyes drift up and to the side, as if thinking. */
    THINK,
    /** About to act: eyes narrow a little and look toward the tip. */
    FOCUS,
    /** Needs the person: head tilts, eyes look straight out, one a touch bigger. */
    ASK,
    /** Done or delighted: eyes turn into happy arcs. */
    HAPPY,
    /** Surprised or just arrived: eyes open wide. */
    WOW,
    /** Waiting a long time or idle: heavy lids, slow breathing. */
    SLEEPY,
    /** Something failed: eyes droop and look down. */
    SAD,
}

/** The cursor's outline in a 24-unit box; its tip is the rounded corner near (2.6, 2.6). */
private val BODY_PATH = "M1.4 5.5C.7 2 2.5 .5 5.4 1.2C10 2.3 17.8 5.2 21.4 7.1C24 8.4 24.3 11.5 21.4 12.5L16.2 14" +
    "C15 14.3 14.4 14.8 13.9 15.8L11.5 21.1C10.2 23.8 7.3 24.1 6 20.9C4.3 16.8 2.4 10.2 1.4 5.5Z"
private val LEFT_EYE = Offset(7.3f, 10f)
private val RIGHT_EYE = Offset(12.3f, 10f)
private const val EYE_RX = 1.2f
private const val EYE_RY = 1.9f

/** Box units: the body spans about 24 units, with room around it for the shadow and the glow. */
private const val BOX = 28f
private const val PAD = 2f

/** Where the tip sits as a share of the cursor's box, for placing it on a point. */
const val EYE_CURSOR_TIP = (2.6f + PAD) / BOX

val EyeInk = Color(0xFF161522)
private val Pearl0 = Color(0xFFFFFFFF)
private val Pearl1 = Color(0xFFE7EBFC)
private val Pearl2 = Color(0xFFA4AFDD)

private class Pose(
    val open: Float, val scale: Float, val happy: Float, val gaze: Offset, val tilt: Float, val bigRight: Float,
)

private fun pose(mood: EyeMood): Pose = when (mood) {
    EyeMood.IDLE -> Pose(1f, 1f, 0f, Offset.Zero, 0f, 0f)
    EyeMood.THINK -> Pose(0.92f, 0.95f, 0f, Offset(0.8f, -0.9f), 0f, 0f)
    EyeMood.FOCUS -> Pose(0.68f, 1f, 0f, Offset(-0.7f, -0.6f), 0f, 0f)
    EyeMood.ASK -> Pose(1.05f, 1.05f, 0f, Offset(0.1f, 0.15f), -9f, 0.14f)
    EyeMood.HAPPY -> Pose(1f, 1f, 1f, Offset.Zero, 4f, 0f)
    EyeMood.WOW -> Pose(1.22f, 1.22f, 0f, Offset.Zero, 0f, 0f)
    EyeMood.SLEEPY -> Pose(0.3f, 1f, 0f, Offset(0f, 0.4f), 6f, 0f)
    EyeMood.SAD -> Pose(0.78f, 0.95f, 0f, Offset(-0.2f, 0.8f), -4f, 0f)
}

/**
 * DoThis bot's cursor with eyes. [mood] picks the expression; [look] (a direction, about -1..1 on each axis) adds where
 * it is looking, such as where it is about to glide; [press] (0..1) squashes it for a tap; [glow] lights a soft halo for
 * dark screens. Every change is eased; it blinks on its own.
 */
@Composable
fun EyeCursor(
    mood: EyeMood,
    modifier: Modifier = Modifier,
    look: Offset = Offset.Zero,
    press: Float = 0f,
    glow: Boolean = false,
    label: String? = null,
) {
    val target = pose(mood)
    val soft = spring<Float>(dampingRatio = 0.62f, stiffness = Spring.StiffnessLow)
    val open by animateFloatAsState(target.open, soft, label = "open")
    val scale by animateFloatAsState(target.scale, soft, label = "scale")
    val happy by animateFloatAsState(target.happy, tween(260, easing = FastOutSlowInEasing), label = "happy")
    val tilt by animateFloatAsState(target.tilt, soft, label = "tilt")
    val bigRight by animateFloatAsState(target.bigRight, soft, label = "big")
    val gaze by animateOffsetAsState(
        target.gaze + Offset(look.x.coerceIn(-1f, 1f) * 0.9f, look.y.coerceIn(-1f, 1f) * 0.9f),
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
        label = "gaze",
    )
    val loop = rememberInfiniteTransition(label = "life")
    val breathMs = if (mood == EyeMood.SLEEPY) 3600 else 2400
    val breath by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(breathMs, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    // Thinking eyes wander a little, never still.
    val drift by loop.animateFloat(-1f, 1f, infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "drift")
    val lid = remember { Animatable(1f) }
    LaunchedEffect(mood) {
        if (mood == EyeMood.HAPPY) return@LaunchedEffect
        while (true) {
            delay(if (mood == EyeMood.SLEEPY) Random.nextLong(1400, 2600) else Random.nextLong(2200, 5200))
            val times = if (Random.nextFloat() < 0.18f) 2 else 1
            repeat(times) {
                lid.animateTo(0.06f, tween(70, easing = LinearEasing))
                lid.animateTo(1f, tween(if (mood == EyeMood.SLEEPY) 260 else 120, easing = FastOutSlowInEasing))
                if (times == 2) delay(90)
            }
        }
    }
    val body = remember { PathParser().parsePathString(BODY_PATH).toPath() }
    val semantics = if (label != null) Modifier.semantics { contentDescription = label } else Modifier
    Canvas(modifier.then(semantics)) {
        val u = size.minDimension / BOX
        val squash = press.coerceIn(0f, 1f)
        val wander = if (mood == EyeMood.THINK) Offset(drift * 0.35f, 0f) else Offset.Zero
        translate((size.width - BOX * u) / 2, (size.height - BOX * u) / 2) {
            if (glow) {
                drawCircle(
                    Brush.radialGradient(listOf(Color(0x66B9A6FF), Color(0x00B9A6FF)), Offset(12f + PAD, 12f + PAD) * u, 14f * u),
                    radius = 14f * u, center = Offset(12f + PAD, 12f + PAD) * u,
                )
            }
            // Breathing and a tap press both pivot on the tip, so the point never moves.
            val tip = Offset(2.6f + PAD, 2.6f + PAD) * u
            val breathe = 1f + 0.025f * breath
            scale(breathe * (1f - 0.08f * squash), breathe * (1f - 0.12f * squash), tip) {
                rotate(tilt, Offset(12f + PAD, 12f + PAD) * u) {
                    translate(PAD * u, PAD * u) {
                        drawBody(body, u)
                        drawEyes(u, open * lid.value * (1f - 0.35f * squash), scale, happy, gaze + wander, bigRight)
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawBody(body: Path, u: Float) {
    scale(u, u, Offset.Zero) {
        // A drop shadow and a dark outline under the pearl body, then a highlight. The pearl reads on dark screens; the
        // outline and shadow keep it apart from white ones, as a pointer's dark edge does.
        drawIntoCanvas { canvas ->
            val paint = Paint().apply {
                color = EyeInk
                asFrameworkPaint().setShadowLayer(2.2f, 0f, 1.1f, Color(0x701B1840).toArgb())
            }
            canvas.drawPath(body, paint)
        }
        drawPath(body, EyeInk.copy(alpha = 0.78f), style = Stroke(width = 1.5f, join = StrokeJoin.Round))
        drawPath(
            body,
            Brush.radialGradient(listOf(Pearl0, Pearl1, Pearl2), Offset(6.7f, 6f), 18.2f),
        )
        drawOval(
            Brush.radialGradient(listOf(Color(0xCCFFFFFF), Color(0x00FFFFFF)), Offset(5.6f, 4.2f), 3.2f),
            topLeft = Offset(2.6f, 2.2f), size = Size(6f, 4f),
        )
    }
}

private fun DrawScope.drawEyes(u: Float, open: Float, scale: Float, happy: Float, gaze: Offset, bigRight: Float) {
    for ((i, c) in listOf(LEFT_EYE, RIGHT_EYE).withIndex()) {
        val s = scale * (if (i == 1) 1f + bigRight else 1f)
        val center = (c + gaze * 0.9f) * u
        val rx = EYE_RX * s * u
        if (happy < 0.98f) {
            val ry = (EYE_RY * s * open.coerceIn(0.04f, 1.3f)).coerceAtLeast(0.12f) * u * (1f - happy)
            drawOval(EyeInk, topLeft = Offset(center.x - rx, center.y - ry), size = Size(rx * 2, ry * 2), alpha = 1f - happy * 0.6f)
            if (open > 0.45f && happy < 0.5f) {
                // A tiny catchlight makes the eyes look wet and alive.
                drawCircle(Color.White.copy(alpha = 0.9f), radius = 0.32f * s * u, center = center + Offset(-0.38f * s * u, -0.62f * s * u * open.coerceAtMost(1f)))
            }
        }
        if (happy > 0.02f) {
            // Happy: an upturned arc, like a smile with the eyes.
            val w = rx * 1.15f
            val arc = Path().apply {
                moveTo(center.x - w, center.y + 0.5f * u)
                quadraticTo(center.x, center.y - 1.7f * u * happy, center.x + w, center.y + 0.5f * u)
            }
            drawPath(arc, EyeInk.copy(alpha = happy), style = Stroke(width = 0.75f * u, cap = StrokeCap.Round))
        }
    }
}

/**
 * Joyride's speech pill: the [glass] material with white medium text, so it reads over any app, light or dark.
 * Pill-round on one line, softer when wrapped. [container] other than [BubbleInk] tints it (Joyride blue for the
 * person's own words). With [animateSize] the pill grows and shrinks with a spring as its text changes (a new line or
 * page) instead of jumping; the shadow, fill and edge follow it.
 *
 * While [text] is being typed out of [full], the card is laid out for all of [full] from the first letter, with the
 * rest invisible: it keeps its final size and place, and no word jumps to the next line as it grows. The newest
 * letters fade in.
 */
@androidx.compose.runtime.Composable
fun CursorBubble(
    text: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 3,
    fontSize: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp),
    container: Color = BubbleInk,
    animateSize: Boolean = false,
    full: String? = null,
) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    androidx.compose.material3.Text(
        typing(text, full),
        modifier
            .glass(shape, container.takeUnless { it == BubbleInk }, elevation = 12.dp)
            .clip(shape)
            // After the surface, so it is drawn at the animated size; the words inside are clipped to it.
            .then(
                if (animateSize) {
                    Modifier.animateContentSize(
                        Motion.card(androidx.compose.ui.unit.IntSize.VisibilityThreshold),
                    )
                } else Modifier,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        color = Color.White,
        fontSize = fontSize,
        lineHeight = fontSize * 1.18f,
        fontFamily = PlexSans,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
        maxLines = maxLines,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    )
}

/**
 * [typed] so far, followed by the rest of [full] in transparent ink so the layout is already final; the last few
 * typed letters are drawn fainter, so the words stream in rather than snap. Just [typed] when it is not a start of
 * [full].
 */
private fun typing(typed: String, full: String?): androidx.compose.ui.text.AnnotatedString {
    if (full == null || full.length <= typed.length || !full.startsWith(typed)) {
        return androidx.compose.ui.text.AnnotatedString(typed)
    }
    val fresh = minOf(TYPING_FADE.size, typed.length)
    return androidx.compose.ui.text.buildAnnotatedString {
        append(typed, 0, typed.length - fresh)
        for (k in fresh downTo 1) {
            pushStyle(androidx.compose.ui.text.SpanStyle(color = Color.White.copy(alpha = TYPING_FADE[k - 1])))
            append(typed[typed.length - k])
            pop()
        }
        pushStyle(androidx.compose.ui.text.SpanStyle(color = Color.Transparent))
        append(full, typed.length, full.length)
        pop()
    }
}

/** Opacity of the newest typed letters, newest first. */
private val TYPING_FADE = floatArrayOf(0.35f, 0.6f, 0.85f)

/** Fill of the speech pill: #111 at 96%. */
val BubbleInk = Color(0xF5111111)
