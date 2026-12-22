package com.phoneuse.ui.setup

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.KeySetup
import com.phoneuse.app.SettingsStore
import com.phoneuse.i18n.tr
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.launch

private const val AI_STUDIO_KEYS = "https://aistudio.google.com/apikey"

/**
 * "Get it for me", beside the Gemini key field: asks once what will happen (the person signs in, the bot never sees
 * the password or the key), turns control on first when it is off (Play's disclosure, then Android's settings, and
 * the run starts by itself once control is on), then the bot fetches the key ([KeySetup]).
 */
@Composable
fun KeySetupButton(settings: SettingsStore, modifier: Modifier = Modifier) {
    val c = pu
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controlOn by PhoneUseAccessibilityService.connected.collectAsState()
    val state by KeySetup.state.collectAsState()
    var asking by remember { mutableStateOf(false) }
    var disclose by remember { mutableStateOf(false) }

    fun go() {
        scope.launch {
            KeySetup.start(context, settings)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }
    }

    // Back from Android's settings with control on: start without another tap.
    LaunchedEffect(controlOn) { if (controlOn && KeySetup.pendingStart) go() }

    val busy = state.phase == KeySetup.Phase.RUNNING || state.phase == KeySetup.Phase.CHECKING
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.primary)
            .clickable(enabled = !busy, role = Role.Button) { asking = true }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (busy) tr("Getting your key…", "키를 받는 중…") else tr("Get my free key for me", "무료 키를 대신 받아 줘"),
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.onPrimary,
        )
    }

    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(tr("Get your free key, hands-free", "무료 키, 손 안 대고 받기")) },
            text = {
                Text(
                    tr(
                        "I'll open Google AI Studio in Chrome and make a free Gemini key for you.\n\n" +
                            "• If Google asks you to sign in, you do that part. I never see your password.\n" +
                            "• When the key is ready, tap Copy, then Done. I paste it here myself, and the key is never shown to the AI.",
                        "Chrome에서 Google AI Studio를 열고 무료 Gemini 키를 만들어 드릴게요.\n\n" +
                            "• Google이 로그인을 요청하면 그 부분은 직접 해 주세요. 비밀번호는 절대 보지 않아요.\n" +
                            "• 키가 준비되면 복사, 그다음 완료를 누르세요. 여기에 제가 붙여 넣고, 키는 AI에게 보이지 않아요.",
                    ),
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    if (controlOn) go() else {
                        KeySetup.pendingStart = true
                        disclose = true
                    }
                }) { Text(if (controlOn) tr("Start", "시작") else tr("Turn on control and start", "제어 켜고 시작")) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(tr("Not now", "나중에")) } },
        )
    }
    if (disclose) {
        AccessibilityDisclosure(
            onAgree = {
                disclose = false
                openAccessibilitySettings(context)
            },
            onDecline = {
                disclose = false
                KeySetup.pendingStart = false
            },
        )
    }
}

/**
 * What came of "Get it for me", over every screen: checking, saved, or "copy it and tap Paste" (the clipboard is read
 * only here, while the app has focus).
 */
@Composable
fun KeySetupStatus() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by KeySetup.state.collectAsState()
    when (state.phase) {
        KeySetup.Phase.IDLE, KeySetup.Phase.RUNNING -> Unit
        KeySetup.Phase.CHECKING -> AlertDialog(
            onDismissRequest = {},
            title = { Text(tr("Checking your key…", "키를 확인하는 중…")) },
            text = { Text(tr("One moment.", "잠깐만요."), fontSize = 14.sp) },
            confirmButton = {},
        )
        KeySetup.Phase.DONE -> AlertDialog(
            onDismissRequest = { scope.launch { KeySetup.dismiss() } },
            title = { Text(tr("You're all set", "준비 끝")) },
            text = { Text(state.message.orEmpty(), fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = { scope.launch { KeySetup.dismiss() } }) { Text(tr("Great", "좋아요")) } },
        )
        KeySetup.Phase.NEED_PASTE, KeySetup.Phase.FAILED -> AlertDialog(
            onDismissRequest = { scope.launch { KeySetup.dismiss() } },
            title = { Text(tr("Almost there", "거의 다 됐어요")) },
            text = { Text(state.message.orEmpty(), fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { scope.launch { KeySetup.takeFromClipboard(context) } }) { Text(tr("Paste", "붙여넣기")) }
            },
            dismissButton = {
                androidx.compose.foundation.layout.Row {
                    TextButton(onClick = {
                        // Back in the app with the key copied: it is read without another tap.
                        KeySetup.readOnReturn()
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AI_STUDIO_KEYS)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) { Text(tr("Open AI Studio", "AI Studio 열기")) }
                    TextButton(onClick = { scope.launch { KeySetup.dismiss() } }) { Text(tr("Close", "닫기")) }
                }
            },
        )
    }
}
