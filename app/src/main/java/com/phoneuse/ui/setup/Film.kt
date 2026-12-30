package com.phoneuse.ui.setup

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.CursorPose
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * The demo of the very first open: one sentence is said, and the cursor goes through five open apps with it, asks before
 * it pays, and folds everything into one answer. 28 seconds, drawn, no video: a function of the time and nothing else.
 *
 * Its world is 360 units wide and [stageH] tall, scaled as a whole to the screen, so it looks the same on every phone;
 * what a short screen lacks is taken from the space around the panels first.
 */
internal class Film(measurer: TextMeasurer, private val look: Look, private val dark: Boolean) {
    private val w = Words(measurer)

    // The screen it plays on, in dp ([place]).
    private var k = 1f
    private var left = 0f
    private var top = 0f
    private var stageH = 800f
    private var dy = 0f
    private var zf = 1f
    private var halfWide = 180f

    /** Fits the stage into a screen of [wide] by [tall] dp, whose first [above] dp are the status bar's. */
    fun place(wide: Float, tall: Float, above: Float) {
        top = max(0f, above - 28f)
        val h = tall - top
        k = minOf(wide / 360f, 1.25f, h / 620f)
        stageH = h / k
        dy = (stageH - 800f) / 2f
        zf = minOf(1f, (stageH - 202f) / 470f)
        left = (wide - 360f * k) / 2f
        halfWide = wide / k / 2f
    }

    // ---- what is on the phone ----
    private val mails = listOf(
        tr("Bank", "은행") to tr("Your statement is ready", "명세서가 나왔어요"),
        tr("Zoya", "지우") to tr("Photos from Sunday", "일요일에 찍은 사진"),
        tr("Gym", "헬스장") to tr("New class times", "새 수업 시간표"),
        tr("Power company", "전력 회사") to tr("Bill paid, thank you", "요금이 납부됐어요"),
        tr("Airline", "항공사") to tr("Your flight to Delhi", "부산행 항공편"),
        tr("Library", "도서관") to tr("Two books due Friday", "금요일까지 책 2권 반납"),
        tr("Team", "팀") to tr("Notes from Monday", "월요일 회의록"),
    )
    private val rides = listOf(
        Triple(tr("Shuttle", "셔틀버스"), tr("Arrives 6:55", "6:55 도착"), "$9"),
        Triple(tr("Cab", "택시"), tr("Arrives 5:45", "5:45 도착"), "$24"),
        Triple(tr("Taxi", "모범택시"), tr("Arrives 5:40", "5:40 도착"), "$31"),
    )
    private class Tile(val name: String, val before: String, val after: String, val turns: Int, val at: Float)
    private val on = tr("On", "켬")
    private val off = tr("Off", "끔")
    private val tiles = listOf(
        Tile(tr("Do not disturb", "방해 금지"), off, tr("Until 4:30", "4:30까지"), 1, S + 0.62f),
        Tile(tr("Battery saver", "절전 모드"), off, on, 1, S + 1.12f),
        Tile("Wi-Fi", on, on, 0, 99f),
        Tile(tr("Bluetooth", "블루투스"), on, off, -1, S + 1.67f),
    )
    private val done = listOf(
        tr("Alarm at 4:30", "4:30 알람"), tr("Cab at 5:00, $24", "5:00 택시, $24"), tr("Mom knows", "엄마에게 알림"), tr("Phone quiet until 4:30", "4:30까지 방해 금지"),
    )
    private val draft = tr("7:10 tomorrow. I'll call when I land.", "내일 7:10이요. 도착하면 전화할게요.")
    private val seven = tr("7:10 AM", "오전 7:10")

    private val said = tr("My flight is tomorrow morning. Get me ready.", "내일 아침 비행기야. 준비해 줘.")
    private val saidAll = w.of(said, 44f, 50f, tight = -0.03f, wrap = 304f)
    private class Spoken(val text: TextLayoutResult, val x: Float, val y: Float)
    private val spoken: List<Spoken> = Regex("\\S+").findAll(said).map { m ->
        val from = saidAll.getBoundingBox(m.range.first)
        val to = saidAll.getBoundingBox(m.range.last)
        Spoken(w.of(m.value, 44f, 50f, tight = -0.03f), minOf(from.left, to.left), saidAll.getLineTop(saidAll.getLineForOffset(m.range.first)))
    }.toList()

    private val captions = listOf(
        M + 0.1f to tr("Reads your mail", "메일을 읽어요"), C to tr("Sets your alarm", "알람을 맞춰요"), R to tr("Compares prices", "가격을 비교해요"),
        W to tr("Writes for you", "대신 써 드려요"), A to tr("Asks before it pays", "결제 전에 물어봐요"), S to tr("Changes settings", "설정을 바꿔요"),
        B + 0.35f to tr("All from one sentence", "한마디로 전부 다"), B + 2.5f to tr("Repeats it on its own", "다음엔 알아서 해요"), E - 0.25f to "",
    ).map { (at, text) -> at to w.of(text, 31f, 44f, tight = -0.025f, fit = 312f) }

    private val panels = listOf(Panel(312f, 500f, 38f, look), Panel(312f, 350f, 38f, look), Panel(312f, 352f, 38f, look), Panel(312f, 322f, 38f, look), Panel(312f, 322f, 38f, look))
    private val sum = Panel(312f, 388f, 38f, look)
    private val sheet = Panel(340f, 304f, 32f, look, sheet = true)
    private val dockFill = Brush.verticalGradient(listOf(Color(0xDB142054), Color(0xE60C143A)), 0f, 56f)
    private val matrix = android.graphics.Matrix()
    private val values = FloatArray(9)

    // ---- the camera and the cursor ----
    private val cam = Track(
        f(X0, 400f, 1f), f(M + .85f, .7f, X0, 372f, 1.14f), f(M + 1.85f, .7f, X0 - 8, 330f, 1.26f), f(C - .1f, .8f, x(1), 334f, 1.1f), f(C + 1.1f, .6f, x(1) - 3, 322f, 1.18f),
        f(R - .15f, .8f, x(2), 334f, 1.12f), f(W - .15f, .8f, x(3), 320f, 1.12f), f(A, .6f, x(3), 408f, 1f), f(S - .15f, .8f, x(4), 318f, 1.12f), f(B, .85f, x(2), 330f, .24f),
    )
    private val way = Track(
        f(at(0, 120f), 620f, 104f), to(M - .35f, .75f, 0, 214f, 300f, 62f), to(M + 1f, .45f, 0, 214f, 236f, 62f), to(M + 1.55f, .3f, 0, 196f, 222f, 62f),
        to(M + 2.25f, .45f, 0, 206f, 176f, 60f), to(C - .25f, .85f, 1, 222f, 196f, 62f), to(C + 1.95f, .4f, 1, 62f, 310f, 60f), to(R - .2f, .85f, 2, 206f, 124f, 62f),
        to(R + 1.25f, .45f, 2, 206f, 214f, 62f), to(W - .2f, .85f, 3, 62f, 262f, 60f), to(W + .95f, 1.45f, 3, 196f, 276f, 60f), to(A - .05f, .5f, 3, 196f, 150f, 76f),
        to(A + 1.8f, .45f, 3, 206f, 238f, 66f), to(S - .2f, .8f, 4, 112f, 146f, 62f), to(S + .75f, .35f, 4, 250f, 146f, 62f), to(S + 1.25f, .4f, 4, 250f, 262f, 62f),
    )
    private val taps = f(M + 1.86f, C + 1.08f, C + 2.36f, R + 1.72f, W + .72f, S + .62f, S + 1.12f, S + 1.67f)
    private val looks = Looks(
        f(0f, 0f, .6f, .07f, 0f), f(O + .05f, 0f, -.4f, 1.12f, 0f), f(M - .4f, 0f, 0f, 1f, 1f), f(M + .3f, -.9f, -.8f, .85f, 0f), f(M + 2.1f, -.9f, -1.1f, 1f, 0f), f(M + 2.95f, 0f, 0f, 1f, 1f),
        f(C + .3f, -.9f, -.9f, .85f, 0f), f(C + 1.25f, -.7f, -1.2f, 1.12f, 0f), f(C + 2.45f, 0f, 0f, 1f, 1f), f(R + .3f, -.9f, -1f, .8f, 0f), f(R + .9f, 0f, .3f, .62f, 0f),
        f(R + 1.3f, -.9f, -.9f, .9f, 0f), f(R + 1.8f, 0f, 0f, 1f, 1f), f(W + .2f, -.8f, -1f, .85f, 0f), f(A + .05f, 0f, 0f, 1.15f, 0f), f(A + .6f, .2f, 1.3f, 1.05f, 0f), f(A + 1.8f, 0f, 0f, 1f, 1f),
        f(S + .1f, -.9f, -1f, .85f, 0f), f(S + 1.8f, 0f, 0f, 1f, 1f), f(B + 1.4f, 0f, -1.5f, 1.05f, 0f), f(B + 3.5f, 0f, 0f, 1f, 1f), f(E + .9f, 0f, 0f, 1.05f, 0f), f(E + 1.5f, 0f, 0f, 1f, 1f),
    )
    private val now = FloatArray(3)
    private val then = FloatArray(3)
    private val spot = FloatArray(3)
    private val eyes = FloatArray(4)

    fun day(t: Float): Float = go(t, B + .1f, 2.6f) * if (dark) -1f else 1f
    fun ribs(t: Float): Float = max(1f - go(t, O - .15f, 1f), .9f * go(t, E - .1f, 1.2f))

    /** What stands on the sky itself: white in the night, the theme's own ink once it is day. */
    fun ink(t: Float): Color = lerp(Color.White, look.ink, unit((abs(day(t)) - .45f) / .3f))

    /** How far the last page has come up: its words, then its button. */
    fun words(t: Float): Float = part(t, E + .25f, .7f)
    fun button(t: Float): Float = part(t, E + .4f, .6f)

    // The camera at one moment.
    private var zz = 1f
    private var baseX = 0f
    private var baseY = 0f
    private var swing = 0f
    private var rise = 0f
    private fun sx(x: Float) = 180f + (x - baseX) * zz
    private fun sy(y: Float) = baseY + y * zz

    private fun aim(t: Float, still: Boolean) {
        cam.at(t, now)
        cam.at(t - .03f, then)
        val z = now[2]
        swing = if (still) 0f else ((now[0] - then[0]) / z).coerceIn(-22f, 22f)
        rise = 1f - part(t, M - .25f, .8f)
        zz = z * zf
        baseX = now[0]
        val y0 = 413f + dy - (now[1] + 13f / z) * zz
        // Never under the caption, however short the screen.
        baseY = y0 + rise * 640f + max(0f, 118f - (y0 + 150f * zz))
    }

    private inline fun DrawScope.stage(crossinline inside: DrawScope.() -> Unit) {
        val px = density
        withTransform({
            translate(left * px, top * px)
            scale(k * px, k * px, Offset.Zero)
        }) { inside() }
    }

    /** Everything but the cursor. [talk]: seconds that go on by themselves, for the bars that follow the voice. */
    fun DrawScope.back(t: Float, still: Boolean) = stage {
        aim(t, still)
        speech(t)
        if (t > M - .3f && t < B + 1.5f) apps(t)
        summary(t)
        captions(t)
        dock(t)
        askFirst(t)
    }

    private fun DrawScope.speech(t: Float) {
        if (t >= M + .1f) return
        val gone = go(t, M - .45f, .5f)
        val alpha = 1f - unit(gone * 1.5f)
        if (alpha <= 0f) return
        val h = saidAll.size.height.toFloat()
        translate(28f, 196f + dy * .9f + gone * (380f + dy * .3f)) {
            scale(1f - gone * .55f, 1f - gone * .55f, Offset(152f, h)) {
                spoken.forEachIndexed { i, word ->
                    val at = O + .35f + i * SAY_GAP
                    words(word.text, word.x, word.y + (1f - part(t, at, .5f)) * 14f, Color.White, unit((t - at) / .18f) * alpha)
                }
            }
        }
    }

    private fun DrawScope.captions(t: Float) {
        val ink = ink(t)
        clipRect(0f, 70f, 360f, 114f) {
            captions.forEachIndexed { i, (at, text) ->
                val come = part(t, at, .5f)
                val go = captions.getOrNull(i + 1)?.let { part(t, it.first, .5f) } ?: 0f
                if (come > 0f && go < 1f) words(text, 180f - text.size.width / 2f, 70f + (1f - come) * 44f - go * 44f, ink)
            }
        }
    }

    private fun DrawScope.dock(t: Float) {
        val up = part(t, O - .1f, .5f) * (1f - go(t, B, .4f))
        if (up <= 0f) return
        translate(24f, stageH - 88f + (1f - up) * 110f) {
            drawRoundRect(dockFill, size = Size(312f, 56f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(28f))
            drawRoundRect(Color(0x38FFFFFF), Offset(.5f, .5f), Size(311f, 55f), androidx.compose.ui.geometry.CornerRadius(28f), style = Stroke(1f))
            val hearing = t < M - .45f
            val text = w.of(if (hearing) tr("Listening", "듣고 있어요") else tr("My flight is tomorrow. Get me ready.", "내일 아침 비행기야. 준비해 줘."), 15f, 20f, fit = 284f)
            val bars = if (hearing) 37f else 0f
            var x = 156f - (text.size.width + bars) / 2f
            if (hearing) {
                val talking = t > O + .3f && t < M - .55f
                for (i in 0..4) {
                    val h = if (talking) 5f + 13f * abs(sin(t * (7f + i * 1.3f) + i * 1.9f)) else 4f
                    box(Color.White, x + i * 6f, 28f - h / 2f, 3f, h, 1.5f)
                }
                x += bars
            }
            words(text, x, 18f, Color.White)
        }
    }

    private fun DrawScope.apps(t: Float) {
        val fold = go(t, B + .95f, .5f)
        val alpha = 1f - unit((t - B - 1.25f) / .22f)
        for (i in intArrayOf(0, 1, 3, 4, 2)) {
            if (abs(x(i) - baseX) * zz >= halfWide + 176f) continue
            val middle = if (i == 0) 250f else 170f
            val turn = Math.toRadians((swing * 1.05f).toDouble())
            val lean = fold * (i - 2) * 5f
            matrix.reset()
            matrix.postTranslate(-156f, -middle)
            matrix.postRotate(lean)
            values.fill(0f)
            values[0] = cos(turn).toFloat()
            values[4] = 1f
            values[6] = sin(turn).toFloat() / 1100f
            values[8] = 1f
            val tilt = android.graphics.Matrix().apply { setValues(values) }
            if (abs(swing) > .02f) matrix.postConcat(tilt)
            matrix.postScale(zz, zz)
            matrix.postTranslate(sx(mix(x(i), x(2) + (i - 2) * 30f, fold)), sy(150f) + middle * zz)
            drawIntoCanvas { canvas ->
                canvas.save()
                canvas.nativeCanvas.concat(matrix)
                panel(panels[i], 0f, 0f, alpha) { if (alpha > .02f) app(i, t, alpha) }
                canvas.restore()
            }
        }
    }

    private fun DrawScope.title(text: String, y: Float = 24f, size: Float = 25f, a: Float = 1f) =
        words(w.of(text, size, size * 1.2f, tight = -0.02f, fit = 264f), 24f, y, look.ink, a)

    private fun DrawScope.app(i: Int, t: Float, a: Float) = when (i) {
        0 -> mail(t, a)
        1 -> alarm(t, a)
        2 -> rides(t, a)
        3 -> message(t, a)
        else -> settings(t, a)
    }

    private fun DrawScope.mail(t: Float, a: Float) {
        title(tr("Inbox", "받은편지함"), a = a)
        val up = go(t, M + 1f, .5f) * 140f
        clipRect(0f, 66f, 312f, 500f) {
            mails.forEachIndexed { n, (who, what) ->
                val y = 66f + n * 70f - up
                if (y > 0f && y < 490f) {
                    words(w.of(who, 17f, 22f, fit = 260f), 26f, y + 13f, look.ink, a)
                    words(w.of(what, 14f, 18f, 400, fit = 260f), 26f, y + 35f, look.grey, a)
                }
            }
        }
        val open = part(t, M + 1.9f, .5f)
        if (open <= 0f) return
        val x = mix(12f, 16f, open)
        val y = mix(206f, 72f, open)
        box(look.solid, x, y, 312f - 2 * x, mix(66f, 214f, open), 26f, a)
        val seen = unit((open - .45f) * 3f) * a
        words(w.of(tr("Your flight to Delhi", "부산행 항공편"), 17f, 22f, fit = 240f), x + 18f, y + 18f, look.ink, seen)
        val big = w.of(seven, 58f, 70f, tight = -0.04f, fit = 240f)
        val mark = part(t, M + 2.6f, .35f)
        if (mark > 0f) box(Look.Blue, x + 12f, y + 52f, (big.size.width + 12f) * mark, 70f, 14f, .22f * a)
        words(big, x + 18f, y + 52f, look.ink, seen)
        words(w.of(tr("Tomorrow, Terminal 2\nSeat 14C", "내일, 2터미널\n14C 좌석"), 16f, 22f, 400), x + 18f, y + 138f, look.grey, seen)
    }

    private fun DrawScope.alarm(t: Float, a: Float) {
        title(tr("Alarm", "알람"), a = a)
        // The hour, then the minutes, roll to the new time.
        roll(20f, 66f, "7", "4", part(t, C + 1.12f, .65f), a)
        roll(86f, 30f, ":", ":", 0f, a)
        roll(116f, 136f, "00", "30", part(t, C + 1.20f, .65f), a)
        val text = if (t > C + 1.25f) tr("Tomorrow, 2 h 40 min before\nyour flight", "내일, 비행기 타기\n2시간 40분 전") else tr("Weekdays", "평일마다")
        words(w.of(text, 16.5f, 23f, 400), 24f, 218f, look.grey, a)
        toggle(24f, 290f, part(t, C + 2.38f, .22f), look.off)
    }

    private fun DrawScope.roll(x: Float, wide: Float, from: String, to: String, p: Float, a: Float) = clipRect(x, 96f, x + wide, 208f) {
        val one = w.of(from, 112f, 112f, tight = -0.045f)
        val two = w.of(to, 112f, 112f, tight = -0.045f)
        if (p < 1f) words(one, x + (wide - one.size.width) / 2f, 96f - 112f * p, look.ink, a)
        if (p > 0f) words(two, x + (wide - two.size.width) / 2f, 208f - 112f * p, look.ink, a)
    }

    private fun DrawScope.rides(t: Float, a: Float) {
        title(tr("Rides to the airport", "공항 가는 길"), a = a)
        rides.forEachIndexed { n, (name, note, price) ->
            val y = 74f + n * 88f
            // The cheapest one is too late.
            val late = n == 0 && t > R + .85f
            val taken = n == 1 && t > R + 1.75f
            val seen = n == 0 && t > R + .55f && t < R + 1.3f || n == 1 && t > R + 1.5f
            box(if (taken) Look.Blue else if (seen) look.solid else look.soft, 12f, y, 288f, 80f, 24f, a)
            val b = a * if (late) .5f else 1f
            val ink = if (taken) Color.White else look.ink
            words(w.of(name, 17f, 22f, fit = 170f), 26f, y + 20f, ink, b)
            val says = if (late) tr("6:55 is too late", "6:55는 너무 늦어요") else if (taken) tr("Pickup 5:00, arrives 5:45", "5:00 출발, 5:45 도착") else note
            words(w.of(says, 14f, 18f, 400, fit = 186f), 26f, y + 42f, if (taken) Color.White else look.grey, b)
            val cost = w.of(price, 24f, 30f, tight = -0.02f, strike = late)
            words(cost, 286f - cost.size.width, y + 25f, ink, b)
        }
    }

    private fun DrawScope.bubble(text: TextLayoutResult, x: Float, y: Float, fill: Color, ink: Color, a: Float) {
        if (fill.alpha > 0f) box(fill, x, y, text.size.width + 30f, text.size.height + 20f, 21f, a)
        words(text, x + 15f, y + 10f, ink, a)
    }

    private fun DrawScope.message(t: Float, a: Float) {
        title(tr("Mom", "엄마"), a = a)
        bubble(w.of(tr("When do you fly?", "비행기 몇 시야?"), 16.5f, 22f), 20f, 76f, look.softer, look.ink, a)
        box(look.softer, 16f, 222f, 280f, 76f, 26f, a)
        val typed = ((t - W - .95f) * draft.length / 1.4f).toInt().coerceIn(0, draft.length)
        if (typed == 0) return
        // Typed, held until the person says yes, then sent.
        val sent = go(t, A + 1.95f, .4f)
        bubble(
            w.of(draft.take(typed), 16.5f, 22f, wrap = 184f), mix(18f, 80f, sent), mix(232f, 132f, sent),
            Look.Blue.copy(alpha = sent), lerp(look.ink, Color.White, unit((sent - .2f) * 3f)), a,
        )
    }

    private fun DrawScope.settings(t: Float, a: Float) {
        title(tr("Quick settings", "빠른 설정"), a = a)
        tiles.forEachIndexed { n, tile ->
            val changed = t > tile.at
            val lit = if (tile.turns == 1) changed else if (tile.turns == -1) !changed else true
            val x = 24f + n % 2 * 138f
            val y = 76f + n / 2 * 116f
            val down = 1f - .05f * tapped(t, tile.at)
            scale(down, down, Offset(x + 63f, y + 52f)) {
                box(if (lit) Look.Blue else look.soft, x, y, 126f, 104f, 26f, a)
                words(w.of(tile.name, 16f, 20f, wrap = 98f), x + 16f, y + 16f, if (lit) Color.White else look.ink, a)
                words(w.of(if (changed) tile.after else tile.before, 14f, 18f, 400, fit = 98f), x + 16f, y + 72f, if (lit) Color.White else look.grey, a)
            }
        }
    }

    private fun DrawScope.summary(t: Float) {
        val come = part(t, B + 1.3f, .7f)
        val gone = go(t, E - .25f, .55f)
        if (come <= 0f || gone >= 1f) return
        val a = unit(come * 3f)
        val size = mix(.3f, 1f, come)
        translate(24f, 206f + dy - gone * (760f + dy)) {
            scale(size, size, Offset(156f, 194f)) {
                panel(sum, 0f, 0f, a) {
                    title(tr("Ready for 7:10", "7:10 준비 끝"), 26f, 30f, a)
                    done.forEachIndexed { n, line ->
                        val y = 74f + n * 49f
                        tick(24f, y + 15f, 22f, go(t, B + 1.65f + n * .13f, .3f), look.link)
                        words(w.of(line, 17f, 22f, fit = 234f), 58f, y + 15f, look.ink, a)
                    }
                    box(look.softer, 12f, 292f, 288f, 84f, 27f, a)
                    val again = w.of(tr("Do this before\nevery flight", "비행기 탈 때마다\n이렇게 하기"), 17f, 22f, fit = 190f)
                    words(again, 28f, 334f - again.size.height / 2f, look.ink, a)
                    toggle(230f, 318f, part(t, B + 3.47f, .22f), look.off)
                }
            }
        }
    }

    /** It stops, and asks before anything is paid or sent. */
    private fun DrawScope.askFirst(t: Float) {
        val up = part(t, A + .1f, .55f) * (1f - go(t, A + 1.75f, .4f))
        if (up <= 0f) return
        panel(sheet, 10f, stageH - 314f + (1f - up) * 330f) {
            words(w.of(tr("OK to do these?", "이대로 할까요?"), 25f, 30f, tight = -0.02f, fit = 292f), 24f, 26f, look.ink)
            words(w.of(tr("Cab at 5:00", "5:00 택시"), 17f, 22f), 26f, 92f, look.ink)
            val cost = w.of("$24", 24f, 30f, tight = -0.02f)
            words(cost, 314f - cost.size.width, 88f, look.ink)
            words(w.of(tr("Message to Mom", "엄마에게 메시지"), 17f, 22f), 26f, 143f, look.ink)
            words(w.of(draft, 14f, 18f, 400, fit = 288f), 26f, 165f, look.grey)
            box(look.softer, 16f, 230f, 112f, 56f, 28f)
            val no = w.of(tr("Change", "바꾸기"), 17f, 22f, fit = 96f)
            words(no, 72f - no.size.width / 2f, 247f, look.ink)
            val down = 1f - .05f * tapped(t, A + 1.55f)
            scale(down, down, Offset(230f, 258f)) {
                box(look.button, 136f, 230f, 188f, 56f, 28f)
                val yes = w.of(tr("Go ahead", "좋아요"), 17f, 22f, fit = 170f)
                words(yes, 230f - yes.size.width / 2f, 247f, look.onButton)
            }
        }
    }

    /**
     * Where the cursor is, on the screen in dp. At the end it flies to [end], where the last page has room for it; from
     * then on it belongs to the pages that follow.
     */
    fun cursor(t: Float, still: Boolean, end: CursorPose, out: CursorPose) {
        aim(t, still)
        way.at(t, spot)
        var x = sx(spot[0])
        var y = sy(spot[1])
        val near = spot[2] * mix(1f, zz, .6f)
        var size = near
        if (t < M + .6f) {
            val p = go(t, M - .35f, .85f)
            x = mix(136f, x, p)
            y = mix(540f + dy, y - rise * 640f, p)
            size = mix(104f, near, p)
        }
        if (t > B) {
            val p = go(t, B + .1f, .75f)
            val q = go(t, E - .15f, .8f)
            x = mix(mix(x, 150f, p), (end.x - left) / k, q)
            y = mix(mix(y, 612f + dy, p), (end.y - top) / k, q)
            size = mix(mix(size, 74f, p), end.size / k, q)
        }
        looks.at(t, eyes)
        out.x = left + x * k
        out.y = top + y * k
        out.size = size * k
        out.look(eyes[0], eyes[1], eyes[2], eyes[3])
        out.press = if (still) 0f else taps.maxOf { tapped(t, it) }
        out.lean = (swing * .5f).coerceIn(-9f, 9f)
    }

    /** What the cursor carries, and the person's own finger: over everything, the cursor included. */
    fun DrawScope.front(t: Float, cursor: CursorPose) = stage {
        if (t > M + 3f && t < C + 1.3f) {
            val x = (cursor.x - left) / k
            val y = (cursor.y - top) / k
            val s = cursor.size / k
            val drop = go(t, C + 1f, .28f)
            val size = mix(.4f, 1f, part(t, M + 3f, .35f)) * (1f - drop * .7f)
            val text = w.of(seven, 16f, 20f)
            val wide = text.size.width + 26f
            translate(mix(x + s * .5f, x - 150f, drop), mix(y + s * .72f, y - 60f, drop)) {
                scale(size, size, Offset(wide / 2f, 17f)) {
                    box(look.button, 0f, 0f, wide, 34f, 17f, 1f - drop)
                    words(text, 13f, 7f, look.onButton, 1f - drop)
                }
            }
        }
        finger(t, A + 1.05f, A + 1.8f, A + 1.55f, 330f, stageH - 140f, 246f, stageH - 56f)
        finger(t, B + 2.95f, B + 3.75f, B + 3.45f, 330f, dy + 650f, 281f, dy + 540f)
    }

    private fun DrawScope.finger(t: Float, from: Float, until: Float, tap: Float, x0: Float, y0: Float, x1: Float, y1: Float) {
        val a = unit((t - from) / .12f) * (1f - unit((t - until) / .15f))
        if (a <= 0f) return
        val p = go(t, from, .45f)
        val at = Offset(mix(x0, x1, p), mix(y0, y1, p))
        val r = 24f * (1f - .2f * tapped(t, tap))
        drawCircle(Color(0xFF0D1220), r, at, alpha = .24f * a)
        drawCircle(Color(0xFF0D1220), r + .5f, at, alpha = .35f * a, style = Stroke(1f))
        drawCircle(Color.White, r - 1f, at, alpha = .95f * a, style = Stroke(2f))
    }

    companion object {
        // When each part begins, in seconds.
        private const val O = 1.0f
        private const val M = 3.7f
        private const val C = 7.4f
        private const val R = 10.3f
        private const val W = 13.9f
        private const val A = 16.6f
        private const val S = 19.0f
        private const val B = 21.4f
        private const val E = 26.1f
        const val END = 28f

        /** From here on it is over for the person: Skip leads here. */
        const val LAST = E
        private const val SAY_GAP = .2f

        /** With the phone's animations off it is a row of still pictures. */
        val STILLS = f(M - .5f, C - .3f, R - .4f, W - .4f, A + 1f, S - .35f, B - .1f, E - .5f, END)
        const val STILL_SECONDS = 2.4f

        private const val X0 = 180f
        private fun x(i: Int) = i * 336f + 180f
        private fun at(i: Int, x: Float) = x(i) - 156f + x
        private fun to(from: Float, seconds: Float, app: Int, x: Float, y: Float, size: Float) = f(from, seconds, at(app, x), 150f + y, size)
    }
}
