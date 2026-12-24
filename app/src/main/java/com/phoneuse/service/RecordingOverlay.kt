package com.phoneuse.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.phoneuse.i18n.tr
import com.phoneuse.overlay.OverlayLifecycleOwner
import com.phoneuse.ui.MainActivity
import com.phoneuse.ui.theme.BubbleInk
import com.phoneuse.ui.theme.AppFont
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The small pill at the top while the person shows a task: a pulsing red dot, how many steps so far, Done and a
 * cancel. Done stops recording and brings DoThis bot back with the save sheet ([finished]).
 */
object RecordingOverlay {
    /** A recording that ended with Done, waiting for the app to offer save / repeat / routine. */
    val finished = MutableStateFlow<List<UserRecorder.Step>?>(null)

    private var view: ComposeView? = null
    private var owner: OverlayLifecycleOwner? = null

    /** Starts recording: the pill comes up and the phone goes to the home screen so the person can begin. */
    fun start(context: Context) {
        val service = PhoneUseAccessibilityService.instance ?: return
        if (view != null) return
        UserRecorder.start(service)
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val o = OverlayLifecycleOwner().also { it.resume() }
        val v = ComposeView(service).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setViewTreeViewModelStoreOwner(o)
            setContent { Pill(onDone = { finish(service, save = true) }, onCancel = { finish(service, save = false) }) }
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (40 * service.resources.displayMetrics.density).toInt()
            title = "PhoneUse recording"
        }
        runCatching { wm.addView(v, p) }.onFailure { UserRecorder.stop(); return }
        view = v
        owner = o
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
    }

    /**
     * [service]'s connection went away and the pill's window with it: the recording ends unsaved. Otherwise the pill
     * would still count as up, and the next [start] would do nothing.
     */
    fun detach(service: PhoneUseAccessibilityService) {
        if (view?.context === service) finish(service, save = false)
    }

    private fun finish(service: PhoneUseAccessibilityService, save: Boolean) {
        val steps = UserRecorder.stop()
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        view?.let { runCatching { wm.removeView(it) } }
        owner?.destroy()
        view = null
        owner = null
        if (!save) return
        finished.value = steps ?: emptyList()
        com.phoneuse.stats.Stats.count(com.phoneuse.stats.Step.SHORTCUT_SHOWN)
        service.startActivity(
            Intent(service, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }
}

@androidx.compose.runtime.Composable
private fun Pill(onDone: () -> Unit, onCancel: () -> Unit) {
    val steps by UserRecorder.steps.collectAsState()
    val pulse by rememberInfiniteTransition(label = "rec").animateFloat(
        0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "dot",
    )
    val shape = RoundedCornerShape(26.dp)
    Row(
        Modifier
            .padding(8.dp)
            .shadow(10.dp, shape, ambientColor = Color(0x66000000), spotColor = Color(0x66000000))
            .clip(shape)
            .background(BubbleInk)
            .border(1.dp, Color(0x26FFFFFF), shape)
            .height(48.dp)
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).graphicsLayer { alpha = pulse }.clip(CircleShape).background(Color(0xFFFF4451)))
        Spacer(Modifier.width(10.dp))
        val n = steps.count { it.tool != "open_app" }
        Text(
            if (n == 0) tr("Show me. I'm watching", "보여 주세요. 보고 있어요") else tr("Watching · $n step${if (n == 1) "" else "s"}", "보는 중 · ${n}단계"),
            color = Color.White, fontSize = 14.sp, fontFamily = AppFont, fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            "✕",
            Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onCancel).padding(horizontal = 10.dp, vertical = 8.dp),
            color = Color(0xB3FFFFFF), fontSize = 15.sp,
        )
        Text(
            tr("Done", "완료"),
            Modifier.clip(CircleShape).background(Color.White).clickable(role = Role.Button, onClick = onDone).padding(horizontal = 16.dp, vertical = 9.dp),
            color = Color.Black, fontSize = 14.sp, fontFamily = AppFont, fontWeight = FontWeight.SemiBold,
        )
    }
}
