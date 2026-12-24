package com.phoneuse.ui.chat

import android.app.Activity
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.phoneuse.i18n.tr
import com.phoneuse.service.PointMode
import com.phoneuse.service.PointPicker
import com.phoneuse.ui.setup.ControlGate
import com.phoneuse.ui.theme.pu

/**
 * Starts "point and ask": the app steps back and the cursor floats over whatever is behind it. Needs control, and asks
 * once what it may read, in its own words, before anything is read.
 */
@Composable
fun rememberPointStart(): () -> Unit {
    val c = pu
    val context = LocalContext.current
    var consent by remember { mutableStateOf(false) }
    fun start() {
        (context as? Activity)?.moveTaskToBack(true)
        PointMode.start(context)
    }
    if (consent) {
        AlertDialog(
            onDismissRequest = { consent = false },
            containerColor = c.surface,
            title = { Text(tr("Allow point and ask?", "가리켜서 묻기를 허용할까요?"), color = c.text) },
            text = {
                Text(
                    tr(
                        "My cursor floats over your apps. Use your phone as usual, drag me onto anything and ask. When you ask, the screen's text (and a picture when the thing has no words) goes to your AI with your question. Nothing is read until you ask. You can turn this off in Settings.",
                        "제 커서가 앱 위에 떠 있어요. 평소처럼 쓰다가 저를 끌어다 놓고 물어보세요. 물어볼 때만 화면 글자(글자가 없으면 사진)가 질문과 함께 AI로 가요. 묻기 전에는 아무것도 읽지 않아요. 설정에서 끌 수 있어요.",
                    ),
                    fontSize = 14.5.sp, lineHeight = 21.sp, color = c.text2,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    consent = false
                    PointPicker.allow(context, true)
                    start()
                }) { Text(tr("Allow", "허용"), color = c.accentText) }
            },
            dismissButton = { TextButton(onClick = { consent = false }) { Text(tr("Not now", "나중에"), color = c.textSub) } },
        )
    }
    return { ControlGate.whenOn { if (PointPicker.allowed(context)) start() else consent = true } }
}
