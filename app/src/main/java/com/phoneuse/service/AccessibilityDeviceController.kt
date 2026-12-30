package com.phoneuse.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityWindowInfo
import com.phoneuse.agent.QuickSettle
import com.phoneuse.agent.AppInfo
import com.phoneuse.agent.DeviceController
import com.phoneuse.agent.GlobalAction
import com.phoneuse.agent.ScreenMark
import com.phoneuse.agent.TouchPlan
import com.phoneuse.agent.TouchStroke
import com.phoneuse.agent.TwoFingerGesture
import com.phoneuse.agent.ServiceUnavailableException
import com.phoneuse.overlay.HandoffControls
import com.phoneuse.overlay.HandoffWindows
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.ScreenBusy
import com.phoneuse.screen.TreeCompressor
import com.phoneuse.agent.SettleKind
import android.os.SystemClock
import com.phoneuse.screen.UiNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.asExecutor
import com.phoneuse.screen.Bounds
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.net.URISyntaxException

import kotlin.coroutines.resume

/**
 * @param service accepted for API symmetry only; the live instance is read from
 * [PhoneUseAccessibilityService.instance] on every call so a killed service surfaces as
 * [ServiceUnavailableException].
 */
class AccessibilityDeviceController(
    @Suppress("unused") service: PhoneUseAccessibilityService? = null,
) : DeviceController {

    @Volatile
    var overlay: OverlayHooks? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    private fun service(): PhoneUseAccessibilityService =
        PhoneUseAccessibilityService.instance ?: throw ServiceUnavailableException()

    /**
     * The person may be using the phone too: their hands come first. What was about to happen is then dropped, since
     * the screen may not be the one it was meant for; the agent looks again.
     */
    private suspend fun handsOff() {
        if (com.phoneuse.overlay.UserHands.awaitIdle()) throw com.phoneuse.agent.ScreenInterruptedException()
    }

    private suspend fun <T> passThrough(x: Int, y: Int, block: suspend () -> T): T =
        passThrough(listOf(x to y), block)

    private suspend fun <T> passThrough(starts: List<Pair<Int, Int>>, block: suspend () -> T): T {
        handsOff()
        return overlay.let { o -> if (o != null) o.passThrough(starts, block) else block() }
    }

    private fun displayBounds(s: PhoneUseAccessibilityService): Rect =
        (s.getSystemService(Context.WINDOW_SERVICE) as WindowManager).currentWindowMetrics.bounds

    /**
     * A screen read: when it started and finished (uptime ms) and what it saw ([snap] may be truncated); its
     * hashes are computed when first needed.
     */
    private class Read(val startedAt: Long, val doneAt: Long, val snap: ScreenSnapshot) {
        /** The hash of the text the model is shown for it (what ToolExecutor and ScreenWatch compare). */
        val textHash: Int by lazy { TreeCompressor.compress(snap).text.hashCode() }
        val stability: Int by lazy { TreeCompressor.stabilityHash(snap) }
    }

    /** A tree read running in the background; callers wait for it only as long as they can. */
    private class InFlight(val startedAt: Long, val budget: ReadBudget, val result: Deferred<Read>)

    private val readScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val readLock = Any()
    private var inFlight: InFlight? = null

    /**
     * The newest complete read that started after [minStart], kept for the read the model gets next (see
     * [reusable]). Set when any read completes, also one nobody waits for any more. Taken by [snapshot].
     */
    @Volatile
    private var settledSample: Read? = null

    /** Reads that started before this (the start of the current settle) show the screen before the action. */
    @Volatile
    private var minStart = Long.MIN_VALUE

    /** How the last settle ended; null once the read after it was taken. */
    @Volatile
    private var lastSettled: Settled? = null

    /** The last few reads handed out by [snapshot], newest first: the screens the model was shown. */
    private val shown = ArrayDeque<Read>()

    /** The element the last [setText] was for, the live field that took the text and the text, for [imeEnter] right after. */
    @Volatile
    private var typedInto: Triple<UiNode, AccessibilityNodeInfo, String>? = null

    /** Place the handoff using the last screen we already showed, without reading the app during private input. */
    /** The app's buttons and fields on the last screen read (any app window), for placing the folded dock. */
    internal fun lastShownTargets(width: Int, height: Int): List<com.phoneuse.screen.Bounds> {
        val screen = synchronized(shown) { shown.firstOrNull()?.snap } ?: return emptyList()
        if (screen.displayWidth != width || screen.displayHeight != height) return emptyList()
        return HandoffWindows(screen.appRoots.map { it.windowId }.toSet()).controlsFrom(screen, width, height).targets
    }

    internal fun lastShownControls(windows: HandoffWindows, width: Int, height: Int): HandoffControls {
        val screen = synchronized(shown) { shown.firstOrNull()?.snap } ?: return HandoffControls()
        return windows.controlsFrom(screen, width, height)
    }

    override suspend fun snapshot(): ScreenSnapshot {
        val s = service()
        val kept = settledSample
        settledSample = null
        val lastEvent = s.idleWaiter.lastEventAt
        // Right after a settle that gave up or saw no change, a read the settle started is as good as a new one.
        val notBefore = if (gaveUp()) minStart else lastEvent
        val read = if (kept != null && reusable(kept, lastEvent)) kept else read(s, notBefore = notBefore, whole = true)
        // The settle's verdict covers only the read right after it.
        lastSettled = null
        synchronized(shown) {
            shown.addFirst(read)
            while (shown.size > SHOWN_KEPT) shown.removeLast()
        }
        return read.snap
    }

    /**
     * Whether [kept] can stand in for a fresh read: complete, just finished, and nothing counted changed since it
     * started. Right after a settle that gave up (CAP, ANIMATED) or saw no change, events during the read do not
     * matter: a newer read would be no more settled, and costs as much again on a busy app.
     */
    private fun reusable(kept: Read, lastEventAt: Long): Boolean {
        if (kept.snap.truncated) return false
        if (SystemClock.uptimeMillis() - kept.doneAt > SAMPLE_REUSE_MS) return false
        if (lastEventAt < kept.startedAt) return true
        return kept.startedAt >= minStart && gaveUp()
    }

    /** The last settle ended without the screen holding still (CAP, ANIMATED) or saw nothing change. */
    private fun gaveUp(): Boolean = lastSettled.let { it == Settled.CAP || it == Settled.ANIMATED || it == Settled.NO_CHANGE }

    /** The structural hash of a screen the model was shown with text hash [textHash], if it is still known. */
    private fun shownStability(textHash: Int): Int? =
        synchronized(shown) { shown.firstOrNull { it.textHash == textHash } }?.stability

    /**
     * A tree read, waited for until [deadline] (uptime ms); a truncated empty read when it did not finish by
     * then. Reads run one at a time in the background: one already running that started at or after
     * [notBefore] is joined (its own deadline extended), an older one is stopped. A read nobody waits for any
     * more still finishes and is kept (see [settledSample]): each binder call into a busy app (a video starting)
     * can take a second, so a read is never thrown away half done to start over. With [whole] the caller waits
     * for the read to end however late (it stops descending at the deadline, so it ends after at most one more
     * binder call) and gets what it saw, truncated or not.
     */
    private suspend fun read(
        s: PhoneUseAccessibilityService,
        deadline: Long = SystemClock.uptimeMillis() + READ_BUDGET_MS,
        notBefore: Long = Long.MIN_VALUE,
        whole: Boolean = false,
    ): Read {
        val f = synchronized(readLock) {
            val cur = inFlight
            if (cur != null && cur.result.isActive && cur.startedAt >= notBefore) {
                cur
            } else {
                if (cur != null && cur.result.isActive) cur.budget.stop()
                startRead(s).also { inFlight = it }
            }
        }
        f.budget.extendTo(deadline)
        if (whole) return f.result.await()
        val wait = deadline - SystemClock.uptimeMillis()
        val done = if (wait > 0) withTimeoutOrNull(wait) { f.result.await() } else null
        if (done != null) return done
        val now = SystemClock.uptimeMillis()
        return Read(now, now, ScreenSnapshot(null, 0, 0, emptyList(), truncated = true))
    }

    private fun startRead(s: PhoneUseAccessibilityService): InFlight {
        val start = SystemClock.uptimeMillis()
        val budget = ReadBudget(start + READ_BUDGET_MS)
        val result = readScope.async {
            val bounds = displayBounds(s)
            val snap = AccessibilityTreeReader(s).snapshot(
                bounds.width(), bounds.height(), s.resources.displayMetrics.density, budget,
            )
            val r = Read(start, SystemClock.uptimeMillis(), snap)
            if (r.doneAt - start > SLOW_READ_MS) {
                android.util.Log.i("PhoneUse", "slow read ${r.doneAt - start}ms nodes=${budget.nodes} cut=${snap.truncated} app=${snap.packageName}")
            }
            if (!snap.truncated && start >= minStart) {
                val prev = settledSample
                if (prev == null || prev.startedAt <= start) settledSample = r
            }
            r
        }
        return InFlight(start, budget, result)
    }

    override suspend fun screenshot(): ByteArray? = shot(emptyList(), ruler = false)

    override suspend fun rulerScreenshot(): ByteArray? = shot(emptyList(), ruler = true)

    override suspend fun canCaptureScreen(): Boolean = capture(copyPixels = false) == ShotResult.Allowed

    override suspend fun markedScreenshot(marks: List<ScreenMark>): ByteArray? = shot(marks, ruler = true)

    suspend fun shot(marks: List<ScreenMark>, ruler: Boolean): ByteArray? {
        val bitmap = (capture(copyPixels = true) as? ShotResult.Ok)?.bitmap ?: return null
        val longest = maxOf(bitmap.width, bitmap.height)
        val scaled = if (longest > MAX_EDGE) {
            val f = MAX_EDGE.toFloat() / longest
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * f).toInt().coerceAtLeast(1),
                (bitmap.height * f).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            bitmap
        }
        val scale = scaled.width.toFloat() / bitmap.width
        val look = lookOf(scaled, scale)
        if (ruler) MarkPainter.ruler(scaled, scale)
        val icons = if (marks.isEmpty()) emptyList() else MarkPainter.closeUps(scaled, marks, scale)
        if (marks.isNotEmpty()) MarkPainter.paint(scaled, marks, scale, icons.mapTo(HashSet()) { it.index })
        val shown = if (icons.isEmpty()) scaled else MarkPainter.beside(scaled, bitmap, icons)
        val out = ByteArrayOutputStream()
        shown.compress(Bitmap.CompressFormat.JPEG, 70, out)
        if (shown !== scaled) shown.recycle()
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        return out.toByteArray().also { jpeg -> synchronized(looks) { looks[jpeg.contentHashCode()] = look } }
    }

    override suspend fun picture(area: Bounds): ByteArray? {
        val bitmap = (capture(copyPixels = true, bare = true) as? ShotResult.Ok)?.bitmap ?: return null
        try {
            val metrics = (service().getSystemService(Context.WINDOW_SERVICE) as WindowManager).currentWindowMetrics
            val scale = bitmap.width.toFloat() / metrics.bounds.width().coerceAtLeast(1)
            // Battery, clock and other apps' notifications are not the result.
            val bars = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
            val left = maxOf(area.left * scale, bars.left * scale).toInt().coerceIn(0, bitmap.width - 1)
            val top = maxOf(area.top * scale, bars.top * scale).toInt().coerceIn(0, bitmap.height - 1)
            val right = minOf(area.right * scale, bitmap.width - bars.right * scale).toInt()
            val bottom = minOf(area.bottom * scale, bitmap.height - bars.bottom * scale).toInt()
            if (right <= left || bottom <= top) return null
            val cut = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
            val (w, h) = com.phoneuse.files.ImageDownscaler.targetSize(cut.width, cut.height, PICTURE_EDGE)
            val sized = if (w == cut.width && h == cut.height) cut else Bitmap.createScaledBitmap(cut, w, h, true)
            val out = ByteArrayOutputStream()
            sized.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, out)
            if (sized !== cut) sized.recycle()
            if (cut !== bitmap) cut.recycle()
            return out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    /** What the last few pictures showed of the app (see [look]), by their bytes. */
    private val looks = object : LinkedHashMap<Int, Int>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Int>) = size > KEPT_LOOKS
    }

    override fun look(shot: ByteArray): Int = shot.contentHashCode().let { key -> synchronized(looks) { looks[key] } ?: key }

    /** Everything below the status bar: its clock and network speed change every second, on a game as on a still page. */
    private fun lookOf(picture: Bitmap, scale: Float): Int {
        val metrics = (service().getSystemService(Context.WINDOW_SERVICE) as WindowManager).currentWindowMetrics
        val bar = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        val top = ((bar * scale).toInt() + 2).coerceIn(0, picture.height - 1)
        val pixels = IntArray(picture.width * (picture.height - top))
        picture.getPixels(pixels, 0, picture.width, 0, top, picture.width, picture.height - top)
        return pixels.contentHashCode()
    }

    override suspend fun captureFrame(): com.phoneuse.agent.ScreenFrame? {
        val bitmap = (capture(copyPixels = true) as? ShotResult.Ok)?.bitmap ?: return null
        return BitmapFrame(bitmap)
    }

    /** A captured screen kept for a scan: brightness rows to measure a scroll, JPEG strips at the screenshot scale. */
    private class BitmapFrame(private val bitmap: Bitmap) : com.phoneuse.agent.ScreenFrame {
        override val width: Int get() = bitmap.width
        override val height: Int get() = bitmap.height

        override fun rows(box: Bounds): IntArray {
            val l = box.left.coerceIn(0, width - 1)
            val r = box.right.coerceIn(l + 1, width)
            val t = box.top.coerceIn(0, height - 1)
            val b = box.bottom.coerceIn(t + 1, height)
            val bands = com.phoneuse.agent.ScrollMeasure.BANDS
            val line = IntArray(r - l)
            val out = IntArray((b - t) * bands)
            val bandWidth = ((r - l) / bands).coerceAtLeast(1)
            for (y in t until b) {
                bitmap.getPixels(line, 0, r - l, l, y, r - l, 1)
                for (k in 0 until bands) {
                    var sum = 0L
                    var n = 0
                    var x = k * bandWidth
                    val end = if (k == bands - 1) r - l else minOf(r - l, (k + 1) * bandWidth)
                    // Every other pixel is plenty for a row's brightness.
                    while (x < end) {
                        val c = line[x]
                        sum += ((c shr 16 and 0xFF) * 3 + (c shr 8 and 0xFF) * 6 + (c and 0xFF)) / 10
                        n++
                        x += 2
                    }
                    out[(y - t) * bands + k] = if (n == 0) 0 else (sum / n).toInt()
                }
            }
            return out
        }

        override fun jpeg(top: Int, bottom: Int): ByteArray? {
            val t = top.coerceIn(0, height - 1)
            val b = bottom.coerceIn(t + 1, height)
            // The same scale as a whole screenshot, so a strip's text is as easy to read as the screen's.
            val f = minOf(1f, MAX_EDGE.toFloat() / maxOf(width, height))
            val strip = Bitmap.createBitmap(bitmap, 0, t, width, b - t)
            val scaled = if (f < 1f) {
                Bitmap.createScaledBitmap(strip, (width * f).toInt().coerceAtLeast(1), ((b - t) * f).toInt().coerceAtLeast(1), true)
            } else strip
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
            if (scaled !== strip) scaled.recycle()
            if (strip !== bitmap) strip.recycle()
            return out.toByteArray()
        }

        override fun color(x: Int, y: Int): Int = bitmap.getPixel(x, y)

        override fun recycle() = bitmap.recycle()
    }

    private sealed interface ShotResult {
        class Ok(val bitmap: Bitmap) : ShotResult
        data object Allowed : ShotResult
        class Error(val code: Int) : ShotResult
    }

    private suspend fun capture(copyPixels: Boolean, bare: Boolean = false): ShotResult {
        val s = service()
        val run: suspend () -> ShotResult = {
            val first = takeScreenshotOnce(s, copyPixels)
            if (first is ShotResult.Error && first.code == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                delay(350)
                takeScreenshotOnce(s, copyPixels)
            } else first
        }
        val o = overlay
        // Only a capture whose pixels are kept needs the overlay off the screen. The check that the screen can be
        // captured at all (every step) reads none: hiding the card for it made the card blink on every step.
        return if (o != null && copyPixels) o.hiddenForCapture(bare, run) else run()
    }

    /** The GPU readback and copy run off the main thread, so the overlay and event delivery do not stall. */
    private suspend fun takeScreenshotOnce(s: PhoneUseAccessibilityService, copyPixels: Boolean): ShotResult =
        withTimeoutOrNull(SCREENSHOT_TIMEOUT_MS) { takeScreenshotUnbounded(s, copyPixels) } ?: ShotResult.Error(-2)

    private suspend fun takeScreenshotUnbounded(s: PhoneUseAccessibilityService, copyPixels: Boolean): ShotResult =
        suspendCancellableCoroutine { cont ->
            s.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                SHOT_EXECUTOR,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        val buffer = screenshot.hardwareBuffer
                        if (!copyPixels) {
                            buffer.close()
                            if (cont.isActive) cont.resume(ShotResult.Allowed)
                            return
                        }
                        val r: ShotResult = try {
                            val hw = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                            val copy = hw?.copy(Bitmap.Config.ARGB_8888, true)
                            hw?.recycle()
                            if (copy != null) ShotResult.Ok(copy) else ShotResult.Error(-1)
                        } catch (_: Throwable) {
                            ShotResult.Error(-1)
                        } finally {
                            buffer.close()
                        }
                        if (cont.isActive) cont.resume(r) else (r as? ShotResult.Ok)?.bitmap?.recycle()
                    }

                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) cont.resume(ShotResult.Error(errorCode))
                    }
                },
            )
        }

    override suspend fun tap(x: Int, y: Int): Boolean {
        overlay?.pointAt(x, y, CursorLabels.TAP)
        overlay?.showTouch(x, y)
        val ms = HumanMotion.tapMs()
        return passThrough(x, y) { dispatch(point(x, y, ms), ms) }
    }

    override suspend fun longPress(x: Int, y: Int): Boolean {
        overlay?.pointAt(x, y, CursorLabels.HOLD)
        overlay?.showTouch(x, y, long = true)
        return passThrough(x, y) { dispatch(point(x, y, LONG_PRESS_MS), LONG_PRESS_MS) }
    }

    override suspend fun click(node: UiNode, long: Boolean): Boolean {
        val live = AccessibilityTreeReader(service()).resolve(node) ?: return false
        val action = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        var cur: AccessibilityNodeInfo? = live
        for (depth in 0..CLICK_PARENT_DEPTH) {
            val n = cur ?: return false
            if (if (long) n.isLongClickable else n.isClickable) {
                // A disabled button does nothing when a person taps it: its parent (a product card, a list row) must
                // not get the click instead.
                if (!n.isEnabled) return false
                if (!n.isVisibleToUser) return false
                overlay?.pointAt(node.bounds.centerX, node.bounds.centerY, CursorLabels.of(if (long) CursorLabels.HOLD else CursorLabels.TAP, node))
                overlay?.showTouch(node.bounds.centerX, node.bounds.centerY, long = long)
                return n.performAction(action)
            }
            cur = n.parent
        }
        return false
    }

    override suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean {
        val g = keepOffEdges(service(), EdgeGuard.Stroke(x1, y1, x2, y2))
        overlay?.pointAt(g.x1, g.y1, CursorLabels.SWIPE)
        overlay?.showTouch(g.x1, g.y1, g.x2, g.y2)
        return passThrough(g.x1, g.y1) {
            overlay?.follow(TouchStroke(listOf(g.x1 to g.y1, g.x2 to g.y2), durationMs), CursorLabels.SWIPE)
            dispatch(line(g.x1, g.y1, g.x2, g.y2, durationMs), durationMs)
        }
    }

    override suspend fun pinch(x: Int, y: Int, zoomIn: Boolean, durationMs: Long): Boolean {
        val e = edges(service())
        val (a, b) = EdgeGuard.pinch(x, y, zoomIn, e.width, e.height, e.side, e.top, e.bottom)
        overlay?.pointAt(x, y, CursorLabels.ZOOM)
        overlay?.showTouch(a.x1, a.y1, a.x2, a.y2)
        overlay?.showTouch(b.x1, b.y1, b.x2, b.y2)
        return dispatchPair(path(a), path(b), listOf(a.x1 to a.y1, b.x1 to b.y1), durationMs)
    }

    override suspend fun touchPath(plan: TouchPlan): Boolean {
        val s = service()
        val e = edges(s)
        // Only where a finger comes down matters to the system's edge gestures; the rest stays exactly as asked.
        val strokes = plan.strokes.map { t ->
            val (x, y) = t.points.first()
            val off = EdgeGuard.keepOff(EdgeGuard.Stroke(x, y, x, y), e.width, e.height, e.side, e.top, e.bottom)
            t.copy(points = listOf(off.x1 to off.y1) + t.points.drop(1))
        }
        val label = if (plan.hold) CursorLabels.DRAG else if (strokes.all { it.points.size == 1 }) CursorLabels.TAP else CursorLabels.DRAW
        strokes.first().points.first().let { (x, y) ->
            overlay?.pointAt(x, y, label)
            overlay?.showTouch(x, y, long = plan.hold)
        }
        val exact = plan.copy(strokes = strokes)
        return passThrough(strokes.map { it.points.first() }) {
            if (exact.hold) drag(exact.strokes.single()) else exact.gestures(GestureDescription.getMaxStrokeCount()).all { part ->
                val gesture = GestureDescription.Builder().apply {
                    part.forEach { addStroke(GestureDescription.StrokeDescription(path(it.stroke.points), it.startMs, it.stroke.ms)) }
                }.build()
                val ms = part.maxOf { it.startMs + it.stroke.ms }
                followed(if (exact.together) part.take(1) else part, label) {
                    withTimeoutOrNull(ms + GESTURE_SLACK_MS) { dispatchUnbounded(s, gesture) } ?: false
                }
            }
        }
    }

    /** Runs [act], the gesture of [part], while the cursor makes the same strokes, and the way from one to the next. */
    private suspend fun <T> followed(part: List<TouchPlan.Timed>, label: String, act: suspend () -> T): T = coroutineScope {
        val cursor = launch {
            var now = 0L
            var at: Pair<Int, Int>? = null
            for (t in part) {
                val gap = t.startMs - now
                if (gap > 0) at?.let { overlay?.follow(TouchStroke(listOf(it, t.stroke.points.first()), gap), label) }
                delay(gap)
                overlay?.follow(t.stroke, label)
                delay(t.stroke.ms)
                now = t.startMs + t.stroke.ms
                at = t.stroke.points.last()
            }
        }
        try {
            act()
        } finally {
            cursor.cancel()
        }
    }

    /**
     * Press until it lifts, move, rest, let go: one finger down throughout, so three strokes that continue each other.
     * Never left half way: a finger that stays down would hold on to what it dragged.
     */
    private suspend fun drag(t: TouchStroke): Boolean = withContext(NonCancellable) {
        val press = GestureDescription.StrokeDescription(path(t.points.take(1)), 0, DRAG_PRESS_MS, true)
        val move = press.continueStroke(path(t.points), 0, t.ms, true)
        val rest = move.continueStroke(path(t.points.takeLast(1)), 0, DRAG_REST_MS, false)
        listOf(press to DRAG_PRESS_MS, move to t.ms, rest to DRAG_REST_MS).all { (stroke, ms) ->
            if (stroke === move) overlay?.follow(t, CursorLabels.DRAG)
            dispatch(GestureDescription.Builder().addStroke(stroke).build(), ms)
        }
    }

    private fun path(points: List<Pair<Int, Int>>) = Path().apply {
        points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat()) }
    }

    override fun planRotate(x: Int, y: Int, degrees: Int, spreadPx: Int?) = edges(service()).rotate(x, y, degrees, spreadPx)

    override fun planTwoFingerSwipe(x1: Int, y1: Int, x2: Int, y2: Int) = edges(service()).twoFingerSwipe(x1, y1, x2, y2)

    override suspend fun executeTwoFinger(plan: TwoFingerGesture, durationMs: Long): Boolean {
        // Refuse a plan if the display changed during confirmation and would now move either contact.
        val paths = when (plan) {
            is TwoFingerGesture.Rotation -> {
                if (planRotate(plan.cx, plan.cy, plan.degrees, 2 * plan.radius) != plan) return false
                fun arc(startAngle: Float) = Path().apply {
                    addArc(
                        (plan.cx - plan.radius).toFloat(), (plan.cy - plan.radius).toFloat(),
                        (plan.cx + plan.radius).toFloat(), (plan.cy + plan.radius).toFloat(),
                        startAngle, plan.degrees.toFloat(),
                    )
                }
                arc(180f) to arc(0f)
            }
            is TwoFingerGesture.Swipe -> {
                if (planTwoFingerSwipe(plan.x1, plan.y1, plan.x2, plan.y2) != plan) return false
                fun track(offset: Int) = path(EdgeGuard.Stroke(plan.x1 + offset, plan.y1, plan.x2 + offset, plan.y2))
                track(-plan.halfSpacing) to track(plan.halfSpacing)
            }
        }
        plan.starts.first().let { (x, y) -> overlay?.pointAt(x, y, if (plan is TwoFingerGesture.Swipe) CursorLabels.SWIPE else "") }
        for ((x, y) in plan.starts) overlay?.showTouch(x, y)
        if (plan is TwoFingerGesture.Swipe) {
            overlay?.follow(TouchStroke(listOf(plan.x1 to plan.y1, plan.x2 to plan.y2), durationMs), CursorLabels.SWIPE)
        }
        return dispatchPair(paths.first, paths.second, plan.starts, durationMs)
    }

    private suspend fun dispatchPair(first: Path, second: Path, starts: List<Pair<Int, Int>>, durationMs: Long): Boolean {
        val ms = durationMs.coerceIn(MIN_GESTURE_MS, MAX_GESTURE_MS)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(first, 0, ms))
            .addStroke(GestureDescription.StrokeDescription(second, 0, ms))
            .build()
        return passThrough(starts) { dispatch(gesture, ms) }
    }

    /** The screen and its system gesture strips, at least [EDGE_SIDE_DP] / [EDGE_TOP_DP] / [EDGE_BOTTOM_DP] wide. */
    private fun edges(s: PhoneUseAccessibilityService): EdgeGuard.Edges {
        val metrics = (s.getSystemService(Context.WINDOW_SERVICE) as WindowManager).currentWindowMetrics
        val gestures = metrics.windowInsets.getInsets(WindowInsets.Type.systemGestures())
        val density = s.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        return EdgeGuard.Edges(
            metrics.bounds.width(),
            metrics.bounds.height(),
            side = maxOf(gestures.left, gestures.right, dp(EDGE_SIDE_DP)),
            top = maxOf(gestures.top, dp(EDGE_TOP_DP)),
            bottom = maxOf(gestures.bottom, dp(EDGE_BOTTOM_DP)),
        )
    }

    private fun keepOffEdges(s: PhoneUseAccessibilityService, stroke: EdgeGuard.Stroke): EdgeGuard.Stroke {
        val e = edges(s)
        return EdgeGuard.keepOff(stroke, e.width, e.height, e.side, e.top, e.bottom)
    }

    private fun path(s: EdgeGuard.Stroke) = Path().apply {
        moveTo(s.x1.toFloat(), s.y1.toFloat())
        lineTo(s.x2.toFloat(), s.y2.toFloat())
    }

    private fun point(x: Int, y: Int, ms: Long): GestureDescription {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, ms.coerceIn(MIN_GESTURE_MS, MAX_GESTURE_MS)))
            .build()
    }

    private fun line(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): GestureDescription {
        // A person's finger arcs a little; the start and end stay exactly where they were asked.
        val bend = HumanMotion.control(x1, y1, x2, y2)
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            if (bend != null) quadTo(bend.first, bend.second, x2.toFloat(), y2.toFloat()) else lineTo(x2.toFloat(), y2.toFloat())
        }
        return GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, ms.coerceIn(MIN_GESTURE_MS, MAX_GESTURE_MS)))
            .build()
    }

    /**
     * Dispatches [gesture] ([ms] long) and waits for its result, at most [ms] + [GESTURE_SLACK_MS]: a callback
     * that never comes (service disconnected, screen turned off) counts as failure instead of hanging the run
     * with the blocker letting touches through.
     */
    private suspend fun dispatch(gesture: GestureDescription, ms: Long): Boolean {
        val s = service()
        val limit = ms.coerceIn(MIN_GESTURE_MS, MAX_GESTURE_MS) + GESTURE_SLACK_MS
        return withTimeoutOrNull(limit) { dispatchUnbounded(s, gesture) } ?: false
    }

    private suspend fun dispatchUnbounded(s: PhoneUseAccessibilityService, gesture: GestureDescription): Boolean {
        return suspendCancellableCoroutine { cont ->
            val accepted = s.dispatchGesture(
                gesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                mainHandler,
            )
            if (!accepted && cont.isActive) cont.resume(false)
        }
    }

    override suspend fun setText(node: UiNode, text: String): Boolean {
        val s = service()
        val reader = AccessibilityTreeReader(s)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val live = reader.resolve(node)
        overlay?.pointAt(node.bounds.centerX, node.bounds.centerY, if (node.password) CursorLabels.typing("") else CursorLabels.typing(text))
        typedInto = null
        handsOff()
        if (live != null && live.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            typedInto = Triple(node, live, text)
            return true
        }
        // Fallback: tap the field and type into whatever took input focus, if it is safe to. The tap goes to the
        // part of the field the keyboard leaves uncovered, or it would type a letter.
        val d = displayBounds(s)
        val b = (node.uncovered ?: node.bounds).clippedTo(d.width(), d.height())
        if (!tap(b.centerX, b.centerY)) return false
        delay(200)
        val focused = s.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val ownWindow = focused.packageName?.toString() == AccessibilityTreeReader.OWN_PACKAGE
        if (focused.isPassword || !focused.isEditable || ownWindow) return false
        // Only the field that was tapped: a missed tap leaves focus where it was, and that field's text must not
        // be replaced.
        val fr = Rect()
        focused.getBoundsInScreen(fr)
        if (!Bounds(fr.left, fr.top, fr.right, fr.bottom).intersects(node.bounds)) return false
        if (!focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
        typedInto = Triple(node, focused, text)
        return true
    }

    /**
     * Enter on the field: the very node [setText] just typed into when it is for [node] and still on screen, else
     * the field found again. Typing changes what the field reads as (the hint gives way to the text, a search bar
     * narrows for its clear button), so finding it again can miss although the text went in.
     */
    override suspend fun imeEnter(node: UiNode): Boolean {
        val typed = typedInto?.takeIf { it.first === node }
        typedInto = null
        val kept = typed?.second?.takeIf { it.refresh() && it.isEditable }
        if (kept != null && kept.isFocused) return kept.performAction(AccessibilityAction.ACTION_IME_ENTER.id)
        // Some fields hand what is typed in them to another one (Chrome's start-page box to its address bar), where
        // Enter on the first does nothing. The keyboard's Enter goes to the field with input focus: send it there
        // when that field now holds the typed text, so it can never submit some other field.
        if (typed != null) {
            val focused = service().findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            val holds = focused?.text?.toString()?.trim()?.startsWith(typed.third.trim(), ignoreCase = true) == true
            if (focused != null && holds && typed.third.isNotBlank() && focused.isEditable && !focused.isPassword &&
                focused.packageName == typed.second.packageName &&
                focused.packageName?.toString() != AccessibilityTreeReader.OWN_PACKAGE
            ) {
                return focused.performAction(AccessibilityAction.ACTION_IME_ENTER.id)
            }
        }
        if (kept != null) return kept.performAction(AccessibilityAction.ACTION_IME_ENTER.id)
        val live = AccessibilityTreeReader(service()).resolve(node) ?: return false
        return live.performAction(AccessibilityAction.ACTION_IME_ENTER.id)
    }

    override suspend fun scroll(node: UiNode?, direction: String): Boolean {
        val s = service()
        if (direction !in DIRECTIONS) return false
        if (node != null) {
            val live = AccessibilityTreeReader(s).resolve(node)
            if (live != null) {
                val directional = when (direction) {
                    "up" -> AccessibilityAction.ACTION_SCROLL_UP
                    "down" -> AccessibilityAction.ACTION_SCROLL_DOWN
                    "left" -> AccessibilityAction.ACTION_SCROLL_LEFT
                    else -> AccessibilityAction.ACTION_SCROLL_RIGHT
                }
                showScroll(s, node.uncovered ?: node.bounds, direction)
                val done = if (live.actionList.contains(directional)) {
                    live.performAction(directional.id)
                } else {
                    val generic = if (direction == "down" || direction == "right") {
                        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    } else {
                        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    }
                    live.performAction(generic)
                }
                if (done) return true
            }
            // The part of the list a window above (the keyboard) leaves uncovered.
            return scrollIn(s, node.uncovered ?: node.bounds, direction)
        }
        val m = displayBounds(s)
        return scrollIn(s, Bounds(0, 0, m.width(), m.height()), direction)
    }

    /** The list moves by itself here, with no finger on it: the cursor shows where and which way. */
    private suspend fun showScroll(s: PhoneUseAccessibilityService, box: Bounds, direction: String) {
        val o = overlay ?: return
        val d = displayBounds(s)
        val b = Bounds(maxOf(box.left, 0), maxOf(box.top, 0), minOf(box.right, d.width()), minOf(box.bottom, d.height()))
        if (b.isEmpty) return
        val g = scrollStroke(b.left, b.top, b.right, b.bottom, direction, null) ?: return
        o.pointAt(g.x1, g.y1, CursorLabels.SWIPE)
        o.showTouch(g.x1, g.y1, g.x2, g.y2)
        o.follow(TouchStroke(listOf(g.x1 to g.y1, g.x2 to g.y2), HumanMotion.scrollMs()), CursorLabels.SWIPE)
    }

    override suspend fun scrollBy(box: com.phoneuse.screen.Bounds?, direction: String, reach: Float): Boolean {
        val s = service()
        if (direction !in DIRECTIONS) return false
        val d = displayBounds(s)
        val b = box ?: com.phoneuse.screen.Bounds(0, 0, d.width(), d.height())
        return scrollIn(s, b, direction, reach.coerceIn(0.05f, 0.45f))
    }

    /**
     * A scroll stroke inside [box], cut to the display and to the part above the keyboard while one is up: a stroke
     * that starts on the keys types (or swipe-types) instead of moving the page. False when too little is left.
     */
    private suspend fun scrollIn(s: PhoneUseAccessibilityService, box: Bounds, direction: String, reach: Float? = null): Boolean {
        val d = displayBounds(s)
        val onScreen = Bounds(maxOf(box.left, 0), maxOf(box.top, 0), minOf(box.right, d.width()), minOf(box.bottom, d.height()))
        if (onScreen.isEmpty) return false
        val minHeight = (MIN_SCROLL_DP * s.resources.displayMetrics.density).toInt()
        val b = EdgeGuard.aboveKeyboard(onScreen, keyboardTop(s), minHeight) ?: return false
        return swipeInside(b.left, b.top, b.right, b.bottom, direction, reach)
    }

    /** The top edge of the keyboard window while one is shown, else null. */
    private fun keyboardTop(s: PhoneUseAccessibilityService): Int? {
        val windows = try {
            s.windows
        } catch (_: RuntimeException) {
            return null
        }
        val ime = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } ?: return null
        val r = Rect()
        ime.getBoundsInScreen(r)
        return if (r.isEmpty) null else r.top
    }

    /**
     * "down" reveals content further down, so the finger moves up. The stroke stays inside the box, so a scroll in a
     * small list or carousel never spills into the page around it. [fixedReach] is half the stroke as a share of
     * the box; by default about a third, a little different each time.
     */
    private suspend fun swipeInside(l: Int, t: Int, r: Int, b: Int, direction: String, fixedReach: Float? = null): Boolean {
        val g = scrollStroke(l, t, r, b, direction, fixedReach) ?: return false
        return swipe(g.x1, g.y1, g.x2, g.y2, HumanMotion.scrollMs())
    }

    private fun scrollStroke(l: Int, t: Int, r: Int, b: Int, direction: String, fixedReach: Float?): EdgeGuard.Stroke? {
        // Not the same stroke every time: a thumb starts a little off-centre and covers a little more or less.
        val reach = fixedReach ?: HumanMotion.scrollReach()
        val vertical = direction == "down" || direction == "up"
        val cx = (l + r) / 2 + if (vertical) ((r - l) * HumanMotion.scrollDrift()).toInt() else 0
        val cy = (t + b) / 2 + if (vertical) 0 else ((b - t) * HumanMotion.scrollDrift()).toInt()
        val dx = ((r - l) * reach).toInt()
        val dy = ((b - t) * reach).toInt()
        return when (direction) {
            "down" -> EdgeGuard.Stroke(cx, cy + dy, cx, cy - dy)
            "up" -> EdgeGuard.Stroke(cx, cy - dy, cx, cy + dy)
            "right" -> EdgeGuard.Stroke(cx + dx, cy, cx - dx, cy)
            "left" -> EdgeGuard.Stroke(cx - dx, cy, cx + dx, cy)
            else -> null
        }
    }

    override suspend fun globalAction(action: GlobalAction): Boolean {
        val code = when (action) {
            GlobalAction.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            GlobalAction.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            GlobalAction.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
            GlobalAction.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            GlobalAction.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
        }
        val s = service()
        // BACK and friends must reach the app, not a focused dock text field.
        overlay?.releaseInputFocus()
        return s.performGlobalAction(code)
    }

    override fun playingOrInCall(): Boolean {
        val audio = PhoneUseAccessibilityService.instance?.getSystemService(AudioManager::class.java) ?: return false
        if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) return true
        // Not isMusicActive: that also counts our own reading aloud, which may run at the end of a task. Apps see only
        // the streams that are playing, so a paused video does not count.
        return audio.activePlaybackConfigurations.any { MediaPlayback.isMedia(it.audioAttributes.usage, it.audioAttributes.contentType) }
    }

    override suspend fun launchApp(packageName: String, fresh: Boolean): Boolean {
        val s = service()
        val intent = s.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Clears the app's back stack, so a finished booking or an old search from last time is not the first screen.
        if (fresh) intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
        return start(s, intent)
    }

    /**
     * Supports intent: URIs, bare Settings actions (android.settings.X) and anything ACTION_VIEW opens. Never our
     * own screens or files ([OpenUriPolicy]); an intent: URI loses its selector, clip data and launch flags (no
     * FLAG_GRANT_* that would hand our files to another app).
     */
    override suspend fun openUri(uri: String): Boolean {
        val s = service()
        if (OpenUriPolicy.refusal(uri, s.packageName) != null) return false
        val intent = try {
            when {
                uri.startsWith("intent:") -> Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                    selector = null
                    clipData = null
                }
                SETTINGS_ACTION.matches(uri) -> Intent(uri)
                else -> Intent(Intent.ACTION_VIEW, Uri.parse(uri))
            }
        } catch (_: URISyntaxException) {
            return false
        }
        // Checked again on the parsed intent, whatever spelling the URI used.
        if (intent.component?.packageName == s.packageName || intent.`package` == s.packageName) return false
        if (intent.data?.authority?.startsWith(s.packageName) == true) return false
        intent.flags = OpenUriPolicy.launchFlags(intent.action)
        return start(s, intent)
    }

    private fun start(s: PhoneUseAccessibilityService, intent: Intent): Boolean =
        try {
            s.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }

    override suspend fun installedApps(): List<AppInfo> {
        val s = service()
        val locale = s.resources.configuration.locales[0].toLanguageTag()
        return withContext(Dispatchers.Default) { AppLabels.list(s.packageManager, locale) }
    }

    /** A plain screen read: a short quiet (or a stable tree, not while loading), capped by [timeoutMs]. */
    override suspend fun waitForIdle(timeoutMs: Long) {
        val scaled = SETTLE.scaled(SettleSpeed.scale)
        val policy = scaled.copy(capMs = minOf(scaled.capMs, timeoutMs))
        settledSample = null
        minStart = SystemClock.uptimeMillis()
        lastSettled = service().idleWaiter.settle(policy, waitForChange = false, sample = ::sample)
    }

    override suspend fun settleAfterAction(baseline: String?, kind: SettleKind): String {
        val (policy, _) = policies(kind, quick = false)
        return settle(policy.scaled(SettleSpeed.scale), baseline) + awaitAppWindow(launching = kind != SettleKind.ACTION)
    }

    override suspend fun settleQuick(baseline: String?, kind: SettleKind): QuickSettle {
        val start = SystemClock.uptimeMillis()
        val (quick, full) = policies(kind, quick = true)
        val scale = SettleSpeed.scale
        val how = settle(quick.scaled(scale), baseline) + awaitAppWindow(launching = kind != SettleKind.ACTION)
        val remaining = full.scaled(scale).capMs - (SystemClock.uptimeMillis() - start)
        return QuickSettle(how, remaining.coerceAtLeast(0))
    }

    /** The policy for [kind] (quick or full) and the full one. */
    private fun policies(kind: SettleKind, quick: Boolean): Pair<SettlePolicy, SettlePolicy> {
        val full = when (kind) {
            SettleKind.ACTION -> SETTLE
            SettleKind.APP -> APP_SETTLE
            SettleKind.LINK -> LINK_SETTLE
        }
        if (!quick) return full to full
        return when (kind) {
            SettleKind.ACTION -> QUICK_SETTLE
            SettleKind.APP -> QUICK_APP_SETTLE
            SettleKind.LINK -> QUICK_LINK_SETTLE
        } to full
    }

    /** One settle after an action; [baseline] is the model text of the screen it acted on. */
    private suspend fun settle(policy: SettlePolicy, baseline: String?): String {
        val waiter = service().idleWaiter
        settledSample = null
        minStart = SystemClock.uptimeMillis()
        // The samples hash structure, not text: find the baseline's structural hash among the screens shown.
        val base = baseline?.let { shownStability(it.hashCode()) }
        val how = waiter.settle(policy, waitForChange = true, baseline = base, sample = ::sample)
        lastSettled = how
        return how.name.lowercase()
    }

    /**
     * Waits (up to [APP_WINDOW_WAIT_MS]) while no app window is up: one activity handing over to the next, or an
     * app still starting after the settle gave up on events. Reading then would show only the status bar. Returns
     * "" when there was an app window right away, else "+window" with the wait, for the step timings. A window
     * with nothing in it yet (a new page not laid out) counts as none. The read is the one the settle left
     * running, if any, and is kept for the model's read right after (see [snapshot]).
     */
    private suspend fun awaitAppWindow(launching: Boolean = false): String {
        val kept = settledSample
        if (kept != null && !kept.snap.truncated && hasWindow(kept.snap, launching)) return ""
        val s = service()
        // An action inside an app (a scroll, a tap) rarely leaves no window, and the window list says so in one quick
        // call. Reading the whole tree for it cost seconds on a heavy page (ads, long articles), and the model's read
        // right after read it all again.
        if (!launching && appWindowUp(s)) return ""
        val start = SystemClock.uptimeMillis()
        var polls = 0
        while (true) {
            val snap = read(s, notBefore = minStart, whole = true).snap
            val waited = SystemClock.uptimeMillis() - start
            if (hasWindow(snap, launching)) return if (polls == 0) "" else "+window${waited}ms"
            // An app starting cold (Amazon, Flipkart) shows no window for 3 s or more: the model's own look after
            // an empty screen costs more than the wait.
            if (waited >= (if (launching) LAUNCH_WINDOW_WAIT_MS else APP_WINDOW_WAIT_MS)) return "+nowindow"
            // A window that stays empty may be a game or camera view: wait for it only briefly.
            if (snap.packageName != null && waited >= BLANK_WAIT_MS) return "+blank"
            polls++
            delay(APP_WINDOW_POLL_MS)
            // The next poll must read the screen anew.
            minStart = SystemClock.uptimeMillis()
        }
    }

    /** As a read names the app in front (the active window, else the first app window), from the window roots only. */
    override suspend fun frontPackage(): String? = try {
        val s = service()
        var active: String? = null
        var firstApp: String? = null
        for (w in s.windows) {
            if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD || w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
            val pkg = w.root?.packageName?.toString() ?: continue
            if (pkg == s.packageName) continue
            if (w.isActive && active == null) active = pkg
            if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION && firstApp == null) firstApp = pkg
        }
        active ?: firstApp
    } catch (e: RuntimeException) {
        null
    }

    /** An app's window with something in it is up, asked of the window list (its roots only, no tree walk). */
    private fun appWindowUp(s: PhoneUseAccessibilityService): Boolean = try {
        s.windows.any { w ->
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) return@any false
            val root = w.root ?: return@any false
            val pkg = root.packageName?.toString()
            pkg != null && pkg != s.packageName && root.childCount > 0
        }
    } catch (e: RuntimeException) {
        false
    }

    /**
     * [launching]: an app or link was just opened from here. Then our own app still in front is the launch not done
     * yet (a run started from the chat), not a window to read: the read would show only the status bar.
     */
    private fun hasWindow(snap: ScreenSnapshot, launching: Boolean = false) =
        (!launching && snap.ownAppInFront) || (snap.packageName != null && !ScreenBusy.isBlank(snap))

    /**
     * The hash of the screen text the model would see now, for the speculation watch (see ScreenWatch): while
     * the screen is structurally the one last handed out (only animations, coordinates or clock digits moved),
     * that read's text hash, so an animating map or player does not count as a change. Null when the read could
     * not finish in time (the watch then stops).
     */
    override suspend fun screenHash(): Int? {
        val s = service()
        val live = read(s, SystemClock.uptimeMillis() + SCREEN_HASH_BUDGET_MS)
        if (live.snap.truncated) return null
        val last = synchronized(shown) { shown.firstOrNull() }
        return if (last != null && last.stability == live.stability) last.textHash else live.textHash
    }

    /** A settle sample, read by [deadline]: the structural hash of the app windows and whether it is loading. */
    private suspend fun sample(deadline: Long): ScreenSample {
        val s = service()
        val r = read(s, deadline, notBefore = minStart)
        val snap = r.snap
        return ScreenSample(if (snap.truncated) 0 else r.stability, ScreenBusy.isBusy(snap), snap.truncated)
    }

    private companion object {
        /** How far up from the named element a clickable parent is looked for (a label inside a list row). */
        const val CLICK_PARENT_DEPTH = 3
        const val TAP_MS = 50L
        const val APP_WINDOW_WAIT_MS = 2000L
        const val LAUNCH_WINDOW_WAIT_MS = 5000L
        const val SLOW_READ_MS = 1500L
        const val APP_WINDOW_POLL_MS = 100L

        /** How long a window with nothing in it is waited for (a page not laid out yet). */
        const val BLANK_WAIT_MS = 1000L
        const val LONG_PRESS_MS = 600L
        const val MAX_EDGE = 1280
        const val MIN_GESTURE_MS = 1L
        const val MAX_GESTURE_MS = 10_000L
        /** A swipe starting this close to an edge reads as 뒤로가기 / 알림창 / 홈 (Samsung's back strip can be wide). */
        const val EDGE_SIDE_DP = 40
        const val EDGE_TOP_DP = 48
        const val EDGE_BOTTOM_DP = 56

        /** The least of a scroll area that must be left above the keyboard: a shorter stroke lands as a tap. */
        const val MIN_SCROLL_DP = 48
        val DIRECTIONS = setOf("up", "down", "left", "right")
        val SETTINGS_ACTION = Regex("""^android\.settings\.[A-Z_]+$""")
        val SETTLE = SettlePolicy()

        /**
         * Opening an app: a cold start can sit on a quiet splash screen, so a stable screen counts only after
         * [SettlePolicy.firstEventMs]; before that only quiet ends the wait.
         */
        val APP_SETTLE = SettlePolicy(firstEventMs = 1500, quietMs = 300, capMs = 3000, animatedCapMs = 2000, sampleFromMs = 1500)

        /** Opening a link or intent: like an app, but a link that changes nothing gives up after 800 ms. */
        val LINK_SETTLE = SettlePolicy(firstEventMs = 800, quietMs = 300, capMs = 3000, animatedCapMs = 1500, sampleFromMs = 800)

        /**
         * Quick settles for speculative steps (see [Speculation]): they end at the first quiet point or a short
         * cap, and the agent loop watches the screen for the rest of the full settle while the model thinks.
         */
        val QUICK_SETTLE = SettlePolicy(firstEventMs = 250, quietMs = 150, capMs = 600, animatedCapMs = 400)
        val QUICK_APP_SETTLE = SettlePolicy(firstEventMs = 600, quietMs = 300, capMs = 1200, animatedCapMs = 900, sampleFromMs = 600)
        val QUICK_LINK_SETTLE = SettlePolicy(firstEventMs = 400, quietMs = 300, capMs = 1200, animatedCapMs = 800, sampleFromMs = 400)

        /** How old a settle sample may be and still stand in for the read after the settle. */
        const val SAMPLE_REUSE_MS = 400L

        /** After a settle that gave up (CAP / ANIMATED), a sample this fresh stands in even though events came. */
        const val CAP_REUSE_MS = 250L

        /** The longest a model read may take; it is cut short (marked truncated) after that. */
        const val READ_BUDGET_MS = 4000L

        /** The speculation watch's reads give up sooner: an unfinished one just stops the watch. */
        const val SCREEN_HASH_BUDGET_MS = 400L

        /** The screens handed out recently, to find a settle baseline's structural hash. */
        const val SHOWN_KEPT = 4

        const val GESTURE_SLACK_MS = 2000L

        /** A picture kept in the chat: its text stays readable at under about 250 KB. */
        const val PICTURE_EDGE = 1600
        const val PICTURE_QUALITY = 82

        /** Longer than any long press, so what is under the finger has lifted before it moves. */
        const val DRAG_PRESS_MS = 700L
        const val KEPT_LOOKS = 8
        /** Still over the target before letting go: a finger lifted on the move throws it. */
        const val DRAG_REST_MS = 300L
        const val SCREENSHOT_TIMEOUT_MS = 3000L
        val SHOT_EXECUTOR: java.util.concurrent.Executor = Dispatchers.Default.asExecutor()
    }
}
