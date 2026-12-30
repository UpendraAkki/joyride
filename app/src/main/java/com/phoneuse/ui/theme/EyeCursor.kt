package com.phoneuse.ui.theme

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import com.phoneuse.overlay.TYPE_MS_PER_CHAR
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.delay
import kotlin.math.ceil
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
private const val BOX = 30f
private const val PAD = 3f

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

/** The face changes softly, with a touch of bounce. */
private val FACE = spring<Float>(dampingRatio = 0.62f, stiffness = Spring.StiffnessLow)

/** A look from one side to the other: quick, and settled at once. */
private val GLANCE = spring<Float>(dampingRatio = 0.85f, stiffness = 260f, visibilityThreshold = 0.01f)

/** Breaths after it appears or its mood changes. Then it holds still between blinks: a still picture costs no battery. */
private const val BREATHS = 2

/**
 * DoThis bot's cursor with eyes. [mood] picks the expression; [look] (a direction, about -1..1 on each axis) adds where
 * it is looking, such as where it is about to glide; [press] (0..1) squashes it for a tap; [glow] lights a soft halo for
 * dark screens. Every change is eased; it blinks on its own. What moves is read while drawing only, and the body with
 * its soft shadow is one picture per size, so a frame costs little even over someone else's app.
 */
@Composable
fun EyeCursor(
    mood: EyeMood,
    modifier: Modifier = Modifier,
    look: Offset = Offset.Zero,
    press: () -> Float = { 0f },
    glow: Boolean = false,
    label: String? = null,
    /** Over other apps: it does not breathe, so the phone draws nothing between blinks and glances. */
    calm: Boolean = false,
) {
    val target = pose(mood)
    val open = animateFloatAsState(target.open, FACE, label = "open")
    val scale = animateFloatAsState(target.scale, FACE, label = "scale")
    val happy = animateFloatAsState(target.happy, tween(260, easing = FastOutSlowInEasing), label = "happy")
    val tilt = animateFloatAsState(target.tilt, FACE, label = "tilt")
    val bigRight = animateFloatAsState(target.bigRight, FACE, label = "big")
    val gaze = animateOffsetAsState(
        target.gaze + Offset(look.x.coerceIn(-1f, 1f) * 0.9f, look.y.coerceIn(-1f, 1f) * 0.9f),
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow),
        label = "gaze",
    )
    val breath = remember { Animatable(0f) }
    LaunchedEffect(mood) {
        if (calm || motionOff()) return@LaunchedEffect
        val slow = tween<Float>(if (mood == EyeMood.SLEEPY) 3600 else 2400, easing = FastOutSlowInEasing)
        repeat(BREATHS) {
            breath.animateTo(1f, slow)
            breath.animateTo(0f, slow)
        }
    }
    // Thinking eyes glance about as real ones do: a quick look, a rest, another look. Nothing is drawn while they rest.
    val drift = remember { Animatable(0f) }
    val thinking = mood == EyeMood.THINK
    LaunchedEffect(thinking) {
        if (thinking && !motionOff()) {
            var side = -1f
            while (true) {
                delay(Random.nextLong(450, 1100))
                drift.animateTo(side * (0.55f + 0.45f * Random.nextFloat()), GLANCE)
                side = -side
            }
        } else {
            drift.animateTo(0f, tween(300))
        }
    }
    val lid = remember { Animatable(1f) }
    LaunchedEffect(mood) {
        lid.snapTo(1f)
        if (mood == EyeMood.HAPPY || motionOff()) return@LaunchedEffect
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
    val semantics = if (label != null) Modifier.semantics { contentDescription = label } else Modifier
    Spacer(
        modifier.then(semantics).drawWithCache {
            val u = size.minDimension / BOX
            val middle = Offset(12f + PAD, 12f + PAD) * u
            val tip = Offset(2.6f + PAD, 2.6f + PAD) * u
            val body = if (u > 0f) bodyPicture(u) else null
            val halo = if (glow && u > 0f) Brush.radialGradient(listOf(Color(0x66B9A6FF), Color(0x00B9A6FF)), middle, 14f * u) else null
            onDrawBehind {
                if (body == null) return@onDrawBehind
                val squash = press().coerceIn(0f, 1f)
                translate((size.width - BOX * u) / 2, (size.height - BOX * u) / 2) {
                    if (halo != null) drawCircle(halo, radius = 14f * u, center = middle)
                    // Breathing and a tap press both pivot on the tip, so the point never moves.
                    val breathe = 1f + 0.025f * breath.value
                    scale(breathe * (1f - 0.08f * squash), breathe * (1f - 0.12f * squash), tip) {
                        rotate(tilt.value, middle) {
                            drawImage(body)
                            translate(PAD * u, PAD * u) {
                                val at = gaze.value + Offset(drift.value * 0.8f, 0f)
                                val lids = open.value * lid.value * (1f - 0.35f * squash)
                                drawEye(LEFT_EYE, u, lids, scale.value, happy.value, at)
                                drawEye(RIGHT_EYE, u, lids, scale.value * (1f + bigRight.value), happy.value, at)
                            }
                        }
                    }
                }
            }
        },
    )
}

private val BODY by lazy { PathParser().parsePathString(BODY_PATH).toPath() }

/**
 * The pearl body in its box, [u] pixels to a unit: a drop shadow and a dark outline under it, then a highlight. The
 * pearl reads on dark screens; the outline and shadow keep it apart from white ones, as a pointer's dark edge does.
 */
private fun bodyPicture(u: Float, fine: Boolean = false): ImageBitmap {
    val side = ceil(BOX * u).toInt().coerceAtLeast(1)
    val picture = ImageBitmap(side, side)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(picture), Size(side.toFloat(), side.toFloat())) {
        translate(PAD * u, PAD * u) {
            // In pixels, since a blur's own size does not follow the canvas; small enough to end inside the picture.
            drawIntoCanvas { canvas ->
                val paint = Paint().apply {
                    color = EyeInk
                    asFrameworkPaint().setShadowLayer((if (fine) 1.7f else 1.5f) * u, 0f, (if (fine) 1.2f else 0.8f) * u, Color(if (fine) 0x57060E38 else 0x701B1840).toArgb())
                }
                val shape = Path().apply {
                    addPath(BODY)
                    transform(Matrix().apply { scale(u, u) })
                }
                canvas.drawPath(shape, paint)
            }
            scale(u, u, Offset.Zero) {
                drawPath(BODY, EyeInk.copy(alpha = if (fine) 0.5f else 0.78f), style = Stroke(width = if (fine) 0.7f else 1.5f, join = StrokeJoin.Round))
                drawPath(BODY, Brush.radialGradient(listOf(Pearl0, Pearl1, Pearl2), Offset(6.7f, 6f), 18.2f))
                drawOval(
                    Brush.radialGradient(listOf(Color(0xCCFFFFFF), Color(0x00FFFFFF)), Offset(5.6f, 4.2f), 3.2f),
                    topLeft = Offset(2.6f, 2.2f), size = Size(6f, 4f),
                )
            }
        }
    }
    return picture
}

/**
 * Where the cursor is and how it looks at one moment, for scenes that place it themselves ([drawPearl]): its tip at
 * ([x], [y]), its body [size] wide; where the eyes look, how open they are, how much they smile (0..1), how far it is
 * pressed (0..1) and how it leans, in degrees.
 */
class CursorPose(
    var x: Float = 0f, var y: Float = 0f, var size: Float = 0f,
    var lookX: Float = 0f, var lookY: Float = 0f, var open: Float = 1f, var smile: Float = 0f,
    var press: Float = 0f, var lean: Float = 0f,
) {
    fun set(from: CursorPose) {
        x = from.x; y = from.y; size = from.size
        look(from.lookX, from.lookY, from.open, from.smile)
        press = from.press; lean = from.lean
    }

    fun look(x: Float, y: Float, open: Float = 1f, smile: Float = 0f) {
        lookX = x; lookY = y; this.open = open; this.smile = smile
    }
}

/** The body [drawPearl] draws, sharp up to [size] pixels. Made once; every size on the way is drawn from it. */
fun pearlPicture(size: Float): ImageBitmap = bodyPicture((size / BODY_UNITS).coerceAtLeast(0.5f), fine = true)

private const val BODY_UNITS = 24f

/** Draws the cursor in [pose], from the [body] made by [pearlPicture]. */
fun DrawScope.drawPearl(body: ImageBitmap, pose: CursorPose, alpha: Float = 1f) {
    if (pose.size < 1f || alpha <= 0f) return
    val u = pose.size / BODY_UNITS
    val tip = Offset(2.6f + PAD, 2.6f + PAD) * u
    translate(pose.x - tip.x, pose.y - tip.y) {
        rotate(pose.lean, tip) {
            scale(1f - 0.12f * pose.press, 1f - 0.12f * pose.press, tip) {
                val side = (BOX * u).toInt().coerceAtLeast(1)
                drawImage(
                    body, dstSize = androidx.compose.ui.unit.IntSize(side, side), alpha = alpha,
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
                )
                translate(PAD * u, PAD * u) {
                    drawPlainEye(LEFT_EYE, u, pose, alpha)
                    drawPlainEye(RIGHT_EYE, u, pose, alpha)
                }
            }
        }
    }
}

/** The app's sign, flat: the cursor's shape in [color] with its two eyes, [side] wide at ([x], [y]). */
fun DrawScope.drawMark(x: Float, y: Float, side: Float, color: Color) = translate(x, y) {
    scale(side / BODY_UNITS, side / BODY_UNITS, Offset.Zero) {
        drawPath(BODY, color)
        for (eye in listOf(LEFT_EYE, RIGHT_EYE)) drawOval(EyeInk, Offset(eye.x - EYE_RX, eye.y - EYE_RY), Size(EYE_RX * 2, EYE_RY * 2))
    }
}

private fun DrawScope.drawPlainEye(place: Offset, u: Float, pose: CursorPose, alpha: Float) {
    val smile = pose.smile.coerceIn(0f, 1f)
    if (smile < 0.99f) {
        val rx = EYE_RX * u
        val ry = EYE_RY * pose.open.coerceAtLeast(0.1f) * u
        drawOval(EyeInk, Offset((place.x + pose.lookX) * u - rx, (place.y + pose.lookY) * u - ry), Size(rx * 2, ry * 2), alpha = (1f - smile) * alpha)
    }
    if (smile > 0.01f) {
        val arc = Path().apply {
            moveTo((place.x - 1.4f) * u, (place.y + 0.6f) * u)
            quadraticTo(place.x * u, (place.y - 1.6f) * u, (place.x + 1.4f) * u, (place.y + 0.6f) * u)
        }
        drawPath(arc, EyeInk, alpha = smile * alpha, style = Stroke(width = 0.85f * u, cap = StrokeCap.Round))
    }
}

private fun DrawScope.drawEye(place: Offset, u: Float, open: Float, scale: Float, happy: Float, gaze: Offset) {
    val center = (place + gaze * 0.9f) * u
    val rx = EYE_RX * scale * u
    if (happy < 0.98f) {
        val ry = (EYE_RY * scale * open.coerceIn(0.04f, 1.3f)).coerceAtLeast(0.12f) * u * (1f - happy)
        drawOval(EyeInk, topLeft = Offset(center.x - rx, center.y - ry), size = Size(rx * 2, ry * 2), alpha = 1f - happy * 0.6f)
        if (open > 0.45f && happy < 0.5f) {
            // A tiny catchlight makes the eyes look wet and alive.
            drawCircle(Color.White.copy(alpha = 0.9f), radius = 0.32f * scale * u, center = center + Offset(-0.38f, -0.62f * open.coerceAtMost(1f)) * (scale * u))
        }
    }
    if (happy > 0.02f) {
        // Happy: an upturned arc, like a smile with the eyes.
        val w = rx * 1.15f
        val arc = Path().apply {
            moveTo(center.x - w, center.y + 0.5f * u)
            quadraticTo(center.x, center.y - 1.7f * u * happy, center.x + w, center.y + 0.5f * u)
        }
        drawPath(arc, EyeInk.copy(alpha = happy.coerceIn(0f, 1f)), style = Stroke(width = 0.75f * u, cap = StrokeCap.Round))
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
    reveal: Reveal? = null,
) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    // Typing: the whole text is laid out once and only uncovered, left to right with a soft edge, in the draw phase.
    // No relayout and no recomposition per frame: the edge glides between letters instead of stepping.
    val layout = remember { arrayOfNulls<androidx.compose.ui.text.TextLayoutResult>(1) }
    val progress = remember(reveal?.key) { Animatable((reveal?.from ?: text.length).toFloat()) }
    LaunchedEffect(reveal?.key, text.length) {
        if (reveal == null) return@LaunchedEffect
        val left = text.length - progress.value
        if (left <= 0f) return@LaunchedEffect
        progress.animateTo(
            text.length.toFloat(),
            tween((left * TYPE_MS_PER_CHAR).toInt().coerceAtLeast(1), easing = LinearEasing),
        )
    }
    val fadePx = with(androidx.compose.ui.platform.LocalDensity.current) { (fontSize * REVEAL_FADE_EM).toPx() }
    androidx.compose.material3.Text(
        text,
        modifier
            .glass(shape, container.takeUnless { it == BubbleInk })
            .clip(shape)
            // After the surface, so it is drawn at the animated size; the words inside are clipped to it.
            .then(
                if (animateSize) {
                    Modifier.animateContentSize(
                        Motion.card(androidx.compose.ui.unit.IntSize.VisibilityThreshold),
                    )
                } else Modifier,
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .then(
                if (reveal == null) {
                    Modifier
                } else {
                    Modifier
                        // Its own layer, so the mask below erases letters only, never the card under them.
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            layout[0]?.let { maskUntyped(it, progress.value, fadePx) }
                        }
                },
            ),
        onTextLayout = { layout[0] = it },
        color = Color.White,
        fontSize = fontSize,
        lineHeight = fontSize * 1.18f,
        fontFamily = AppFont,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
        maxLines = maxLines,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    )
}

/**
 * The card types its text: [key] is the line or page (a new key types again), [from] the letters already shown.
 * The speed is the card's typing speed ([TYPE_MS_PER_CHAR]).
 */
data class Reveal(val key: Any, val from: Int = 0)

/** How far back from the typing edge letters fade in, in em: about two letters. */
private const val REVEAL_FADE_EM = 1.1f

/**
 * Erases what is not typed yet at [progress] letters (fractional: the edge moves between letters): the rest of the
 * current line, with a soft fade just behind the edge, and every line after it. Right-to-left lines erase leftwards.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.maskUntyped(
    layout: androidx.compose.ui.text.TextLayoutResult,
    progress: Float,
    fadePx: Float,
) {
    val n = layout.layoutInput.text.length
    if (n == 0 || progress >= n) return
    val i = progress.toInt().coerceIn(0, n - 1)
    val line = layout.getLineForOffset(i)
    // Past what the card can show (cut at its last line): nothing left to uncover.
    if (layout.hasVisualOverflow && line >= layout.lineCount - 1 && i >= layout.getLineEnd(line, visibleEnd = true)) return
    val box = layout.getBoundingBox(i)
    val f = progress - i
    val rtl = layout.getBidiRunDirection(i) == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl
    val edge = if (rtl) box.right - box.width * f else box.left + box.width * f
    val top = layout.getLineTop(line)
    val bottom = layout.getLineBottom(line)
    val out = androidx.compose.ui.graphics.BlendMode.DstOut
    val ink = Color.Black
    if (rtl) {
        drawRect(ink, Offset(0f, top), Size(edge.coerceAtLeast(0f), bottom - top), blendMode = out)
        drawRect(
            Brush.horizontalGradient(listOf(ink, Color.Transparent), startX = edge, endX = edge + fadePx),
            Offset(edge, top), Size(fadePx, bottom - top), blendMode = out,
        )
    } else {
        drawRect(
            Brush.horizontalGradient(listOf(Color.Transparent, ink), startX = edge - fadePx, endX = edge),
            Offset(edge - fadePx, top), Size(fadePx, bottom - top), blendMode = out,
        )
        drawRect(ink, Offset(edge, top), Size((size.width - edge).coerceAtLeast(0f), bottom - top), blendMode = out)
    }
    if (bottom < size.height) drawRect(ink, Offset(0f, bottom), Size(size.width, size.height - bottom), blendMode = out)
}

/** Fill of the speech pill: #111 at 96%. */
val BubbleInk = Color(0xF5111111)
