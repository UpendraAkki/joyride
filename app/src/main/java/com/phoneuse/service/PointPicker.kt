package com.phoneuse.service

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.phoneuse.i18n.tr
import com.phoneuse.overlay.OverlayLifecycleOwner
import com.phoneuse.ui.theme.BubbleInk

/**
 * Point and ask: a see-through layer over the screen that waits for one tap, then says what is under it (its words
 * and where it is), so a question like "what is this?" or "save this" knows what "this" is. Only ever started by
 * the person, and only after they allowed it once ([allowed]).
 */
object PointPicker {
    private const val PREFS = "point_ask"

    /** Where the person last pointed, for [answer]. */
    @Volatile private var lastX = 0
    @Volatile private var lastY = 0

    fun allowed(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("allowed", false)
    fun allow(context: Context, on: Boolean) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("allowed", on).apply()

    /**
     * Shows the layer; [onPicked] gets a description of what was tapped ("“Offline Games” (app icon) at 540,820"),
     * or null when the person backed out or the service is off.
     */
    fun pick(onPicked: (String?) -> Unit) {
        val service = PhoneUseAccessibilityService.instance ?: return onPicked(null)
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val owner = OverlayLifecycleOwner().also { it.resume() }
        var done = false
        lateinit var view: ComposeView
        fun finish(result: String?) {
            if (done) return
            done = true
            runCatching { wm.removeView(view) }
            owner.destroy()
            onPicked(result)
        }
        view = ComposeView(service).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent { Hint() }
            setOnTouchListener { _, e ->
                if (e.action == MotionEvent.ACTION_UP) {
                    val x = e.rawX.toInt()
                    val y = e.rawY.toInt()
                    lastX = x
                    lastY = y
                    // Read under the layer once it is gone, so the app's own window is the one hit.
                    runCatching { wm.removeView(this) }
                    postDelayed({ finish(describe(service, x, y)) }, 120)
                }
                true
            }
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; title = "PhoneUse point" }
        runCatching { wm.addView(view, p) }.onFailure { onPicked(null); return }
        // Nobody tapped: give up after a while rather than block the screen.
        view.postDelayed({ finish(null) }, 20_000)
    }

    /**
     * Shows [text] (the answer to a pointed question) in a dark pill right by where the person pointed, so they read it
     * without leaving the app they are in. Tap it or wait to close it.
     */
    fun answer(text: String) {
        val service = PhoneUseAccessibilityService.instance ?: return
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val owner = OverlayLifecycleOwner().also { it.resume() }
        val dm = service.resources.displayMetrics
        lateinit var view: ComposeView
        var gone = false
        fun close() {
            if (gone) return
            gone = true
            runCatching { wm.removeView(view) }
            owner.destroy()
        }
        view = ComposeView(service).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                com.phoneuse.ui.theme.CursorBubble(
                    text.replace(Regex("\\s+"), " ").take(280),
                    Modifier.padding(8.dp),
                    maxLines = 6,
                )
            }
            setOnClickListener { close() }
        }
        val width = (dm.widthPixels * 0.86f).toInt()
        val p = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((dm.widthPixels - width) / 2)
            // Above the point when it is low on the screen, below it otherwise.
            y = if (lastY > dm.heightPixels * 0.6f) (lastY - 420).coerceAtLeast(80) else (lastY + 60)
            title = "PhoneUse point answer"
        }
        runCatching { wm.addView(view, p) }.onFailure { owner.destroy(); return }
        view.postDelayed({ close() }, 12_000)
    }

    /** The smallest element with words under (x, y), its words and kind; or just the point when nothing has words. */
    private fun describe(service: PhoneUseAccessibilityService, x: Int, y: Int): String {
        val root = service.rootInActiveWindow ?: return tr("the spot at $x,$y", "$x,$y 위치")
        var best: AccessibilityNodeInfo? = null
        var bestArea = Long.MAX_VALUE
        val r = Rect()
        fun visit(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 40) return
            n.getBoundsInScreen(r)
            if (!r.contains(x, y)) return
            val words = (n.text ?: n.contentDescription)?.toString()?.trim()
            val area = r.width().toLong() * r.height()
            if (!words.isNullOrEmpty() && !n.isPassword && area < bestArea) { best = n; bestArea = area }
            for (i in 0 until n.childCount) n.getChild(i)?.let { visit(it, depth + 1) }
        }
        visit(root, 0)
        val node = best ?: return tr("the spot at $x,$y (no label there)", "$x,$y 위치 (이름 없음)")
        val words = (node.text ?: node.contentDescription).toString().trim().replace(Regex("\\s+"), " ").take(120)
        val kind = node.className?.toString()?.substringAfterLast('.')?.lowercase().orEmpty()
        return "“$words” ($kind) at $x,$y"
    }
}

@androidx.compose.runtime.Composable
private fun Hint() {
    val pulse by rememberInfiniteTransition(label = "point").animateFloat(0.75f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "p")
    Box(Modifier.fillMaxSize().background(Color(0x33206DF3)), contentAlignment = Alignment.TopCenter) {
        Text(
            tr("Tap what you mean", "말하려는 것을 눌러 주세요"),
            Modifier.padding(top = 56.dp).graphicsLayer { scaleX = pulse; scaleY = pulse }.clip(RoundedCornerShape(24.dp))
                .background(BubbleInk).padding(horizontal = 18.dp, vertical = 10.dp),
            color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium,
        )
    }
}
