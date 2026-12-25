package com.phoneuse.ui.setup

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.i18n.tr
import com.phoneuse.phone.PhoneUseNotificationListener
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Every way to Android's notification access goes through here: what is read, how long it is kept and where it goes is
 * said first ([NotificationConsent]), and Android's page opens only after a yes.
 */
object NotificationGate {
    /** Android's page, waiting for a yes. */
    class Wish(val open: () -> Unit)

    private val _wish = MutableStateFlow<Wish?>(null)
    val wish: StateFlow<Wish?> = _wish.asStateFlow()

    /** Runs [open] (Android's page) after a yes, or at once when access is already on: then it is there to turn off. */
    fun ask(context: Context, open: () -> Unit) {
        if (PhoneUseNotificationListener.enabled(context)) open() else _wish.value = Wish(open)
    }

    fun dismiss() {
        _wish.value = null
    }
}

/** Asks before notification access is opened ([NotificationGate]), over any screen of the app. */
@Composable
fun NotificationConsent() {
    val wish by NotificationGate.wish.collectAsState()
    val current = wish ?: return
    val c = pu
    AlertDialog(
        onDismissRequest = NotificationGate::dismiss,
        containerColor = c.surface,
        title = { Text(tr("Let me read your notifications?", "알림을 읽어도 될까요?"), color = c.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Line(tr("I read the notifications your apps show, to sum them up and to start routines you made for them.", "앱에 뜨는 알림을 읽어서 요약하고, 알림에 맞춰 만든 루틴을 시작해요."))
                Line(tr("They are kept on your phone for 7 days.", "알림은 폰 안에 7일 동안 둬요."))
                Line(tr("Their text goes to the AI you chose only when a task or routine of yours needs it, or after you turn on ‘Analyze notification content’ in Settings. It is never sold or used for ads.", "알림 내용은 직접 시킨 작업이나 루틴에 필요할 때, 또는 설정에서 ‘알림 내용 분석’을 켠 뒤에만 선택한 AI로 보내요. 팔거나 광고에 쓰지 않아요."))
                Line(tr("You can turn this off at any time in Android's settings.", "Android 설정에서 언제든 끌 수 있어요."))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                NotificationGate.dismiss()
                current.open()
            }) { Text(tr("Agree and open Settings", "동의하고 설정 열기"), color = c.accentText) }
        },
        dismissButton = { TextButton(onClick = NotificationGate::dismiss) { Text(tr("Not now", "나중에"), color = c.textSub) } },
    )
}

@Composable
private fun Line(text: String) {
    Text(text, fontSize = 14.5.sp, lineHeight = 21.sp, color = pu.text2)
}
