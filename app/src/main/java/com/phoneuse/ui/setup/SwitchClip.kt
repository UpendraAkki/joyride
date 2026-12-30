package com.phoneuse.ui.setup

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.CursorPose
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.drawMark
import com.phoneuse.ui.theme.drawPearl
import com.phoneuse.ui.theme.pearlPicture
import com.phoneuse.ui.theme.pu

/** Which steps in Android's settings are shown: turning the switch on, or first allowing it for an app from a file. */
internal enum class Steps { SWITCH, ALLOW }

/**
 * The steps in Android's settings, drawn: one whole settings screen that stays put, so it is always clear where one is;
 * only the cursor moves, to each thing to tap. Like the demo it is a function of its time only. It is [WIDE] by [TALL].
 */
internal class SettingsSteps(measurer: TextMeasurer, private val look: Look, val steps: Steps) {
    private val w = Words(measurer)
    private val question = w.of(tr("Allow DoThis bot to have full control of your device?", "DoThis bot에서 기기를 완전히 제어하도록 허용할까요?"), 19f, 25f, wrap = 280f)
    private val can = w.of(tr("It can view the screen and perform actions.", "화면을 보고 작업을 할 수 있어요."), 15f, 21f, 400, wrap = 280f)
    private val yesY = 96f + 24f + question.size.height + 8f + can.size.height + 6f
    private val menu = w.of(tr("Allow restricted settings", "제한된 설정 허용"), 16f, 52f, fit = 250f)

    private val length = if (steps == Steps.SWITCH) 7.6f else 6f
    private val rest = if (steps == Steps.SWITCH) 5.8f else 4.8f
    private val stills = if (steps == Steps.SWITCH) f(1.35f, 2.6f, 4f, 5.8f) else f(1.2f, 2.7f, 4.8f)
    val captions: List<Pair<Float, String>> = if (steps == Steps.SWITCH) {
        listOf(0f to tr("Tap DoThis bot", "DoThis bot을 누르세요"), 1.75f to tr("Flip the switch", "스위치를 켜세요"), 3.05f to tr("Tap Allow", "허용을 누르세요"), 4.5f to tr("That's all", "이게 전부예요"))
    } else {
        listOf(0f to tr("Tap the three dots", "점 세 개를 누르세요"), 1.7f to tr("Tap Allow restricted settings", "‘제한된 설정 허용’을 누르세요"), 3.1f to tr("Now the switch will work", "이제 스위치가 켜져요"))
    }
    private val way = if (steps == Steps.SWITCH) {
        Track(f(262f, 318f), f(.35f, .95f, 250f, 196f), f(1.85f, .7f, 312f, 164f), f(3.05f, .65f, 226f, yesY + 28f), f(4.55f, .6f, 300f, 268f), f(6.7f, .7f, 262f, 318f))
    } else {
        Track(f(240f, 318f), f(.35f, .9f, 328f, 40f), f(1.7f, .55f, 300f, 92f), f(3.4f, .6f, 262f, 250f), f(5.2f, .7f, 240f, 318f))
    }
    private val taps = if (steps == Steps.SWITCH) f(1.5f, 2.75f, 4.25f) else f(1.35f, 2.85f)
    private val spot = FloatArray(2)

    /** Each step with its number; what comes after the last tap has none. */
    val lines: List<String> = captions.mapIndexed { i, step -> if (i < captions.lastIndex) "${i + 1}. ${step.second}" else step.second }

    /** The moment shown [seconds] after its page came: three rounds, and then it rests on the last step. */
    fun moment(seconds: Float, still: Boolean): Float {
        val v = (seconds - .5f).coerceAtLeast(0f)
        return when {
            still -> stills[(v / 2.2f).toInt().coerceAtMost(stills.lastIndex)]
            v > length * 2 + rest -> rest
            else -> v % length
        }
    }

    /** After this many seconds nothing moves any more. */
    val ends: Float get() = length * 2 + rest + 1f

    fun caption(v: Float): Int = if (v > length - .5f) 0 else captions.indexOfLast { it.first <= v }.coerceAtLeast(0)

    /** Where the cursor is on a screen drawn [wide] dp wide, from its top left corner. */
    fun cursor(v: Float, wide: Float, still: Boolean, out: CursorPose) {
        way.at(v, spot)
        val z = wide / WIDE
        out.x = spot[0] * z
        out.y = spot[1] * z
        out.size = 54f * z
        if (v > taps.last() + .2f && v < length - 1f) out.look(0f, 0f, 1f, 1f) else out.look(-.8f, -.9f, .9f, 0f)
        out.press = if (still) 0f else taps.maxOf { tapped(v, it) }
        out.lean = 0f
    }

    /** The screen at [v], [wide] pixels wide. */
    fun DrawScope.draw(v: Float, wide: Float) = scale(wide / WIDE, wide / WIDE, Offset.Zero) { if (steps == Steps.SWITCH) switch(v) else allow(v) }

    private fun DrawScope.row(y: Float, fill: Color = look.card) = box(fill, 12f, y, 336f, 76f, 22f)

    private fun DrawScope.blank(y: Float, name: Float) {
        row(y)
        box(look.bar, 28f, y + 16f, 44f, 44f, 14f)
        box(look.bar, 86f, y + 22f, name, 11f, 6f)
        box(look.bar, 86f, y + 43f, 34f, 9f, 5f)
    }

    private fun DrawScope.app(y: Float, note: String, held: Boolean = false) {
        row(y, if (held) look.bar else look.card)
        box(Look.Blue, 28f, y + 16f, 44f, 44f, 14f)
        drawMark(36f, y + 24f, 28f, Color.White)
        words(w.of("DoThis bot", 17f, 23f, 400), 86f, y + 17f, look.pageInk)
        words(w.of(note, 14f, 19f, 400), 86f, y + 40f, look.pageGrey)
    }

    /** The top of a settings screen as everyone knows it: the way back, and what the screen is. */
    private fun DrawScope.heading(text: String) {
        val ink = look.pageInk
        drawLine(ink, Offset(26f, 36f), Offset(44f, 36f), 2.2f, StrokeCap.Round)
        drawLine(ink, Offset(26f, 36f), Offset(34f, 28f), 2.2f, StrokeCap.Round)
        drawLine(ink, Offset(26f, 36f), Offset(34f, 44f), 2.2f, StrokeCap.Round)
        words(w.of(text, 28f, 34f, 400, fit = 270f), 24f, 66f, ink)
    }

    private fun DrawScope.switch(v: Float) {
        val isOn = part(v, 4.35f, .22f) * (1f - part(v, 7.4f, .1f))
        heading(tr("Accessibility", "접근성"))
        words(w.of(tr("Downloaded apps", "다운로드한 앱"), 14f, 20f), 24f, 118f, look.pageGrey)
        app(146f, tr("Off", "끔"), held = v > 1.45f && v < 1.95f)
        blank(226f, 92f)
        blank(306f, 120f)
        blank(386f, 74f)
        // Android opens the app's own page over the list.
        val opened = go(v, 1.62f, .4f) * (1f - go(v, 6.95f, .4f))
        if (opened <= 0f) return
        translate((1f - opened) * WIDE, 0f) {
            drawRect(look.page, size = Size(WIDE, TALL))
            heading("DoThis bot")
            row(118f)
            words(w.of(tr("Use DoThis bot", "DoThis bot 사용"), 17f, 23f, 400, fit = 236f), 28f, 144f, look.pageInk)
            toggle(278f, 140f, isOn, look.off)
            words(w.of(tr("Taps, types and scrolls for you while a task is running.", "작업하는 동안 대신 누르고 입력하고 스크롤해요."), 15f, 21f, 400, wrap = 304f), 28f, 210f, look.pageGrey)
            val asks = part(v, 2.85f, .28f) * (1f - part(v, 4.33f, .2f))
            if (asks <= 0f) return@translate
            drawRect(Color(0xFF080A10), size = Size(WIDE, TALL), alpha = .42f * asks)
            val tall = yesY + 48f + 6f + 48f + 14f - 96f
            val size = mix(.94f, 1f, asks)
            scale(size, size, Offset(180f, 96f + tall / 2f)) {
                box(look.card, 20f, 96f, 320f, tall, 28f, asks)
                words(question, 40f, 120f, look.pageInk, asks)
                words(can, 40f, 128f + question.size.height, look.pageGrey, asks)
                val pressed = v > 4.2f
                box(if (pressed) Look.Blue else look.bar, 40f, yesY, 280f, 48f, 24f, asks)
                val yes = w.of(tr("Allow", "허용"), 16f, 22f)
                words(yes, 180f - yes.size.width / 2f, yesY + 13f, if (pressed) Color.White else look.link, asks)
                val no = w.of(tr("Deny", "거부"), 16f, 22f)
                words(no, 180f - no.size.width / 2f, yesY + 67f, look.link, asks)
            }
        }
    }

    private fun DrawScope.allow(v: Float) {
        heading(tr("App info", "앱 정보"))
        for (i in 0..2) drawCircle(look.pageInk, 2.2f, Offset(326f, 29f + i * 7f))
        app(118f, tr("Installed", "설치됨"))
        blank(198f, 110f)
        blank(278f, 84f)
        val open = part(v, 1.42f, .25f) * (1f - part(v, 3f, .2f))
        if (open <= 0f) return
        val size = mix(.8f, 1f, open)
        val wide = menu.size.width + 40f
        scale(size, size, Offset(346f, 52f)) {
            box(Color.Black, 344f - wide, 56f, wide + 4f, 60f, 20f, .12f * open)
            box(if (v > 2.8f && v < 3.2f) look.bar else look.card, 346f - wide, 52f, wide, 60f, 18f, open)
            words(menu, 366f - wide, 56f, look.pageInk, open)
        }
    }

    companion object {
        const val WIDE = 360f
        const val TALL = 384f
    }
}

@Composable
internal fun rememberSettingsSteps(steps: Steps): SettingsSteps {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val dark = pu.dark
    return remember(steps, dark, measurer) { SettingsSteps(measurer, if (dark) Look.Dark else Look.Light, steps) }
}

/**
 * The drawn steps with the line that says each of them. [seconds] is how long the page is there. [cursor]: whether the
 * cursor is drawn here yet; on the first run's pages the page's own cursor walks in first. A screen reader gets the
 * steps from the words around it instead. [maxHeight] is the most the drawn screen may take.
 */
@Composable
internal fun StepsClip(clip: SettingsSteps, seconds: () -> Float, still: Boolean, cursor: () -> Boolean, maxHeight: Dp, modifier: Modifier = Modifier, window: Modifier = Modifier) {
    val c = pu
    Column(modifier.fillMaxWidth().clearAndSetSemantics { }) {
        // The line itself, not its number: while it leaves, the steps may already be other ones, and fewer.
        val line by remember(clip, still, seconds) { derivedStateOf { clip.lines[clip.caption(clip.moment(seconds(), still))] } }
        AnimatedContent(
            line,
            Modifier.fillMaxWidth().clip(RoundedCornerShape(1.dp)),
            transitionSpec = {
                val glide = Motion.page(IntOffset(1, 1))
                (slideInVertically(glide) { it } + fadeIn(Motion.fade())) togetherWith (slideOutVertically(glide) { -it } + fadeOut(Motion.fadeOut())) using SizeTransform(clip = true)
            },
            label = "stepCaption",
        ) { shown -> Text(shown, Modifier.fillMaxWidth(), fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = c.text) }
        Spacer(Modifier.height(10.dp))
        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = maxHeight), contentAlignment = Alignment.TopCenter) {
            // The whole screen, always: where there is less room it is smaller, never cut.
            val wide = minOf(maxWidth, maxHeight * (SettingsSteps.WIDE / SettingsSteps.TALL), 340.dp)
            val shape = RoundedCornerShape(28.dp)
            val page = if (c.dark) Look.Dark.page else Look.Light.page
            Box(window.size(wide, wide * (SettingsSteps.TALL / SettingsSteps.WIDE))) {
                Spacer(
                    Modifier.fillMaxSize().clip(shape).border(1.dp, c.paneEdge, shape).drawBehind {
                        drawRect(page)
                        with(clip) { draw(moment(seconds(), still), size.width) }
                    },
                )
                Spacer(
                    Modifier.fillMaxSize().drawWithCache {
                        val body = pearlPicture(54f * density)
                        val pose = CursorPose()
                        val across = size.width / density
                        onDrawBehind {
                            if (!cursor()) return@onDrawBehind
                            clip.cursor(clip.moment(seconds(), still), across, still, pose)
                            scale(density, density, Offset.Zero) { drawPearl(body, pose) }
                        }
                    },
                )
            }
        }
    }
}
