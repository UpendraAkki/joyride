package com.phoneuse.ui.setup

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.ActionBrush
import com.phoneuse.ui.theme.EYE_CURSOR_TIP
import com.phoneuse.ui.theme.EyeCursor
import com.phoneuse.ui.theme.EyeMood
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.PuSwitch
import com.phoneuse.ui.theme.pu
import com.phoneuse.ui.theme.tapPop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Where the little story is: each beat shows everything before it too. */
private enum class Beat { QUIET, SAID, WEATHER, ALARM, DONE }

/** The size the story is drawn for (dp); it is scaled to fit whatever room there is. */
private const val STAGE_W = 304f
private const val STAGE_H = 318f
private const val HAND = 66f

private val OUTSIDE = Offset(STAGE_W + 110f, STAGE_H + 20f)
private val ON_WEATHER = Offset(214f, 146f)
private val ON_ALARM = Offset(254f, 226f)
private val ASIDE = Offset(196f, 264f)

/** Enough times to be understood; then it rests on the last picture, and a still picture costs no battery. */
private const val ROUNDS = 3

/**
 * A pointer that glides along a gentle bow, as a hand moves, instead of a straight line. Its place is read while
 * drawing, so nothing is composed on the way.
 */
@Stable
internal class Glide(start: Offset) {
    private var from by mutableStateOf(start)
    private var to by mutableStateOf(start)
    private val way = Animatable(1f)

    val now: Offset
        get() {
            val p = way.value
            val q = 1f - p
            val step = to - from
            val bow = (from + to) / 2f + Offset(-step.y, step.x) * 0.16f
            return from * (q * q) + bow * (2f * q * p) + to * (p * p)
        }

    suspend fun to(target: Offset, ms: Int) {
        val start = now
        way.snapTo(0f)
        from = start
        to = target
        way.animateTo(1f, tween(ms, easing = FastOutSlowInEasing))
    }

    suspend fun jump(target: Offset) {
        way.snapTo(1f)
        from = target
        to = target
    }
}

/**
 * What the bot does, shown instead of told: someone says one sentence, the cursor reads the weather, moves the alarm
 * and is pleased with itself. Plays [ROUNDS] times.
 */
@Composable
internal fun HelloDemo(modifier: Modifier = Modifier) {
    // It is a picture of one phone: it doesn't turn round for Arabic, and large text would burst it.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f)) {
        Story(modifier)
    }
}

@Composable
private fun Story(modifier: Modifier) {
    val c = pu
    val said = tr("Someone asks: if it rains tomorrow, wake me earlier. DoThis bot checks the weather and moves the alarm from 7:00 to 6:45.", "누군가 “내일 비 오면 더 일찍 깨워 줘”라고 말하면, DoThis bot이 날씨를 보고 알람을 7:00에서 6:45로 옮겨요.")
    var beat by remember { mutableStateOf(Beat.QUIET) }
    var mood by remember { mutableStateOf(EyeMood.IDLE) }
    val hand = remember { Glide(OUTSIDE) }
    val press = remember { Animatable(0f) }
    val pop = remember { Animatable(0f) }
    var popAt by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(Unit) {
        suspend fun tap(at: Offset, then: Beat) {
            popAt = at
            press.animateTo(1f, tween(90))
            beat = then
            launch {
                pop.snapTo(0f)
                pop.animateTo(1f, tween(460, easing = LinearEasing))
            }
            press.animateTo(0f, Motion.Card)
        }
        for (round in 1..ROUNDS) {
            delay(if (round == 1) 450 else 300)
            beat = Beat.SAID
            delay(1150)
            mood = EyeMood.FOCUS
            hand.to(ON_WEATHER, 900)
            tap(ON_WEATHER, Beat.WEATHER)
            mood = EyeMood.THINK
            delay(750)
            mood = EyeMood.FOCUS
            hand.to(ON_ALARM, 720)
            tap(ON_ALARM, Beat.ALARM)
            delay(350)
            mood = EyeMood.HAPPY
            beat = Beat.DONE
            hand.to(ASIDE, 620)
            if (round < ROUNDS) {
                delay(2600)
                mood = EyeMood.IDLE
                hand.to(OUTSIDE, 700)
                beat = Beat.QUIET
                delay(500)
            }
        }
    }

    BoxWithConstraints(modifier.clearAndSetSemantics { contentDescription = said }, contentAlignment = Alignment.Center) {
        val fit = minOf(maxWidth / STAGE_W.dp, maxHeight / STAGE_H.dp, 1.12f)
        Box(Modifier.size((STAGE_W * fit).dp, (STAGE_H * fit).dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.requiredSize(STAGE_W.dp, STAGE_H.dp).graphicsLayer {
                    scaleX = fit
                    scaleY = fit
                },
            ) {
                Screen()
                Words(beat >= Beat.SAID, Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 14.dp))
                WeatherCard(beat >= Beat.WEATHER, Modifier.offset(x = 16.dp, y = 98.dp))
                AlarmCard(beat >= Beat.ALARM, Modifier.offset(x = 16.dp, y = 178.dp))
                DonePill(beat >= Beat.DONE, Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 16.dp))
                Canvas(Modifier.fillMaxSize()) {
                    val p = pop.value
                    if (p > 0f && p < 1f) tapPop(Offset(popAt.x.dp.toPx(), popAt.y.dp.toPx()), 1.dp.toPx(), p)
                }
                EyeCursor(
                    mood,
                    Modifier.size(HAND.dp).graphicsLayer {
                        // The tip, not the box, is what lands on the spot.
                        val at = hand.now
                        translationX = (at.x - HAND * EYE_CURSOR_TIP).dp.toPx()
                        translationY = (at.y - HAND * EYE_CURSOR_TIP).dp.toPx()
                    },
                    press = { press.value },
                    glow = c.dark,
                )
            }
        }
    }
}

/** The phone the story plays on. */
@Composable
private fun Screen() {
    val c = pu
    val shape = RoundedCornerShape(40.dp)
    Box(
        Modifier
            .fillMaxSize()
            .shadow(18.dp, shape, ambientColor = Color(0x33163DAF), spotColor = Color(0x40163DAF))
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(Modifier.padding(top = 10.dp).size(54.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(c.line))
    }
}

@Composable
private fun Words(shown: Boolean, modifier: Modifier) {
    AnimatedVisibility(
        shown, modifier,
        // It comes out of the corner a speech bubble hangs on.
        enter = scaleIn(Motion.Card, 0.6f, TransformOrigin(1f, 1f)) + fadeIn(Motion.fade()),
        exit = scaleOut(Motion.Page, 0.9f, TransformOrigin(1f, 1f)) + fadeOut(Motion.fadeOut()),
    ) {
        val shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp)
        Row(
            Modifier.clip(shape).background(ActionBrush).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(PuIcons.Mic, null, tint = Color.White, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
            Text(tr("If it rains, wake me earlier", "비 오면 더 일찍 깨워 줘"), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
        }
    }
}

@Composable
private fun DemoCard(lit: Boolean, tile: Color, icon: @Composable () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    val c = pu
    val shape = RoundedCornerShape(22.dp)
    val edge by animateColorAsState(if (lit) c.accentBorder else c.line, tween(300), label = "demoEdge")
    val fill by animateColorAsState(if (lit) c.accentSoft else c.bg, tween(300), label = "demoFill")
    Row(
        modifier
            .size((STAGE_W - 32f).dp, 72.dp)
            .clip(shape)
            .background(fill)
            .border(1.dp, edge, shape)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(tile), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.width(13.dp))
        content()
    }
}

@Composable
private fun WeatherCard(known: Boolean, modifier: Modifier) {
    val c = pu
    val rain = animateFloatAsState(if (known) 1f else 0f, tween(420, easing = FastOutSlowInEasing), label = "rain")
    DemoCard(known, Color(0xFF347AFF), { WeatherIcon { rain.value } }, modifier) {
        Column {
            Text(tr("Tomorrow, 7 AM", "내일 오전 7시"), fontSize = 13.5.sp, lineHeight = 18.sp, color = c.textSub, maxLines = 1)
            AnimatedContent(known, transitionSpec = { rollUp() }, label = "forecast") { rainy ->
                Text(if (rainy) tr("Rain", "비") else tr("Weather", "날씨"), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, color = c.text, maxLines = 1)
            }
        }
    }
}

@Composable
private fun AlarmCard(moved: Boolean, modifier: Modifier) {
    val c = pu
    DemoCard(moved, Color(0xFF5C4CDB), { ClockIcon() }, modifier) {
        Column(Modifier.width(118.dp)) {
            Text(tr("Alarm", "알람"), fontSize = 13.5.sp, lineHeight = 18.sp, color = c.textSub, maxLines = 1)
            Row {
                // Each figure rolls on its own, one just after the other.
                (if (moved) "6:45" else "7:00").forEachIndexed { i, figure ->
                    AnimatedContent(figure, transitionSpec = { rollUp(i * 45) }, label = "figure$i") {
                        Text(it.toString(), fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, color = c.text)
                    }
                }
            }
        }
        Spacer(Modifier.width(18.dp))
        PuSwitch(true, {}, "", enabled = false)
    }
}

/** The new one comes from below and the old one leaves upwards. */
private fun <S> AnimatedContentTransitionScope<S>.rollUp(delayMs: Int = 0): ContentTransform =
    (slideInVertically(tween(360, delayMs, FastOutSlowInEasing)) { it } + fadeIn(tween(240, delayMs))) togetherWith
        (slideOutVertically(tween(320, delayMs, FastOutSlowInEasing)) { -it } + fadeOut(tween(200, delayMs))) using
        SizeTransform(clip = false)

@Composable
private fun DonePill(shown: Boolean, modifier: Modifier) {
    val c = pu
    AnimatedVisibility(
        shown, modifier,
        enter = scaleIn(Motion.Card, 0.7f, TransformOrigin(0f, 0.5f)) + fadeIn(Motion.fade()) + slideInVertically(Motion.card(IntOffset.VisibilityThreshold)) { it / 2 },
        exit = fadeOut(Motion.fadeOut()),
    ) {
        Row(
            Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(c.success.copy(alpha = 0.14f)).padding(start = 11.dp, end = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(PuIcons.Check, null, tint = c.success, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
            Text(tr("Done", "완료"), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = c.success)
        }
    }
}

/** A sun that a cloud slides over; then it rains. [rain] runs 0..1 and is read while drawing. */
@Composable
private fun WeatherIcon(rain: () -> Float) {
    Canvas(Modifier.size(30.dp)) {
        val u = size.width / 30f
        val r = rain()
        drawCircle(Color(0xFFFFD35A), 6.6f * u, Offset((15f + 5f * r) * u, (15f - 5f * r) * u))
        for (i in 0 until 8) {
            val a = i * Math.PI / 4
            val dir = Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
            drawLine(
                Color(0xFFFFD35A).copy(alpha = 1f - r), Offset(15f, 15f) * u + dir * (9.4f * u), Offset(15f, 15f) * u + dir * (12.2f * u),
                2f * u, StrokeCap.Round,
            )
        }
        if (r > 0f) {
            val x = (-9f * (1f - r)) * u
            val cloud = Color.White.copy(alpha = r)
            drawCircle(cloud, 5.4f * u, Offset(11f * u + x, 13.5f * u))
            drawCircle(cloud, 6.6f * u, Offset(17.5f * u + x, 12f * u))
            drawRoundRect(cloud, Offset(4.5f * u + x, 12.5f * u), Size(20f * u, 7.4f * u), CornerRadius(3.7f * u))
            for (i in 0 until 3) {
                val drop = ((r - 0.45f - i * 0.12f) / 0.3f).coerceIn(0f, 1f)
                val top = Offset((9.5f + i * 5.2f) * u, 22.2f * u)
                if (drop > 0f) drawLine(Color(0xFFBFE4FF).copy(alpha = drop), top, top + Offset(-1.2f * u, 4.6f * u * drop), 2f * u, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun ClockIcon() {
    Canvas(Modifier.size(28.dp)) {
        val u = size.width / 28f
        val m = Offset(14f, 15f) * u
        val ink = Color.White
        drawCircle(ink, 9.2f * u, m, style = androidx.compose.ui.graphics.drawscope.Stroke(2.3f * u))
        drawLine(ink, m, m + Offset(0f, -5f * u), 2.3f * u, StrokeCap.Round)
        drawLine(ink, m, m + Offset(3.4f * u, 2f * u), 2.3f * u, StrokeCap.Round)
        drawLine(ink, Offset(3.4f, 6.8f) * u, Offset(6.8f, 3.6f) * u, 2.3f * u, StrokeCap.Round)
        drawLine(ink, Offset(24.6f, 6.8f) * u, Offset(21.2f, 3.6f) * u, 2.3f * u, StrokeCap.Round)
    }
}
