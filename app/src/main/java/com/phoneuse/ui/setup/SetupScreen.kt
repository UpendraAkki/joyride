package com.phoneuse.ui.setup

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.AuthMode
import com.phoneuse.app.SettingsStore
import com.phoneuse.i18n.tr
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.launch

private const val FREE_KEY_URL = "https://aistudio.google.com/apikey"

/** Opens Android's Accessibility settings, where the user turns this app's control on. */
fun openAccessibilitySettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * The first screen a new user sees: two steps and a Start button. Step 1 connects an AI (a free Gemini key by
 * default); step 2 turns on control. Each step shows a tick once done, so coming back from the browser or from
 * Settings shows progress. [onDone] is called on Start or Skip; [onOtherAi] when the user wants another provider.
 */
@Composable
fun SetupScreen(settings: SettingsStore, onDone: () -> Unit, onOtherAi: () -> Unit) {
    val c = pu
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val savedKey by remember(settings) { settings.providerKey(AuthMode.GEMINI) }.collectAsState(initial = "")
    val controlOn by PhoneUseAccessibilityService.connected.collectAsState()
    var draft by remember { mutableStateOf("") }
    // The free trial on our AI counts as connected: no key needed for the first tasks.
    var hosted by remember { mutableStateOf(com.phoneuse.app.HostedPlan.token(context) != null) }
    var starting by remember { mutableStateOf(false) }
    val hasKey = savedKey.isNotBlank() || hosted

    Column(
        Modifier
            .fillMaxSize()
            .background(c.bg)
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(tr("Let's get you set up", "설정을 시작할게요"), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = c.text)
        Text(
            tr("Two quick steps, then just say what you want done on your phone.", "두 단계만 마치면 휴대폰에서 할 일을 말로 시킬 수 있어요."),
            fontSize = 15.sp, color = c.textSub,
        )
        Spacer(Modifier.height(4.dp))

        StepCard(number = 1, done = hasKey, title = tr("Connect your AI (free)", "AI 연결하기 (무료)")) {
            if (hosted && savedKey.isBlank()) {
                Text(tr("You're on our AI: ${com.phoneuse.app.HostedPlan.TRIAL_TASKS} tasks free, no key needed.", "우리 AI로 연결됐어요: 작업 ${com.phoneuse.app.HostedPlan.TRIAL_TASKS}개 무료, 키 필요 없어요."), fontSize = 14.sp, color = c.text2)
            } else if (hasKey) {
                Text(tr("Gemini is connected.", "Gemini가 연결되었어요."), fontSize = 14.sp, color = c.text2)
            } else {
                Box(Modifier.fillMaxWidth()) {
                    PrimaryButton(if (starting) tr("Connecting…", "연결 중…") else tr("Try ${com.phoneuse.app.HostedPlan.TRIAL_TASKS} tasks free, no key", "작업 ${com.phoneuse.app.HostedPlan.TRIAL_TASKS}개 무료 체험, 키 없이"), enabled = !starting, wide = true) {
                        starting = true
                        scope.launch {
                            val problem = com.phoneuse.app.HostedPlan.startTrial(context, settings)
                            starting = false
                            if (problem == null) hosted = true else android.widget.Toast.makeText(context, problem, android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }
                Text(tr("Or use your own free Gemini key:", "또는 내 무료 Gemini 키 사용:"), fontSize = 13.sp, color = c.textSub)
                Text(
                    tr(
                        "Tasks on your own key are free, always. I can get the key from Google for you; you only sign in and tap Copy.",
                        "내 키로 하는 작업은 언제나 무료예요. Google에서 키를 대신 받아 드릴게요. 로그인하고 복사만 누르면 돼요.",
                    ),
                    fontSize = 14.sp, color = c.text2,
                )
                KeySetupButton(settings)
                Text(
                    tr("Or get it yourself and paste it here", "또는 직접 받아서 여기에 붙여 넣기"),
                    fontSize = 13.sp, color = c.accentText,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(FREE_KEY_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }.padding(vertical = 4.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, c.inputBorder, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                    ) {
                        if (draft.isEmpty()) Text("AIza…", fontSize = 15.sp, color = c.textSub)
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it.trim() },
                            singleLine = true,
                            textStyle = TextStyle(color = c.text, fontSize = 15.sp),
                            cursorBrush = SolidColor(c.text),
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    PrimaryButton(tr("Save", "저장"), enabled = draft.length >= 20) {
                        val key = draft
                        scope.launch {
                            settings.setProviderKey(AuthMode.GEMINI, key)
                            settings.setAuthMode(AuthMode.GEMINI)
                            draft = ""
                        }
                    }
                }
                Text(
                    tr("Use ChatGPT, Claude or another AI instead", "ChatGPT, Claude 또는 다른 AI 사용하기"),
                    fontSize = 14.sp, color = c.accentText, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onOtherAi).padding(vertical = 6.dp),
                )
            }
        }

        StepCard(number = 2, done = controlOn, title = tr("Turn on control", "제어 켜기")) {
            if (controlOn) {
                Text(tr("Control is on. The AI can tap, type and scroll for you.", "제어가 켜졌어요. AI가 대신 탭하고 입력하고 스크롤할 수 있어요."), fontSize = 14.sp, color = c.text2)
            } else {
                Text(
                    tr(
                        "This lets the AI tap, type and scroll for you. In the next screen: Downloaded apps → this app → turn it on → Allow.",
                        "AI가 대신 탭하고 입력하고 스크롤할 수 있게 해요. 다음 화면에서: 설치된 앱 → 이 앱 → 켜기 → 허용.",
                    ),
                    fontSize = 14.sp, color = c.text2,
                )
                // Google Play's prominent disclosure: what is read, why, where it goes, and a clear yes before settings open.
                var disclose by remember { mutableStateOf(false) }
                SoftButton(tr("Open Accessibility settings", "접근성 설정 열기")) { disclose = true }
                if (disclose) AccessibilityDisclosure(onAgree = { disclose = false; openAccessibilitySettings(context) }, onDecline = { disclose = false })
            }
        }

        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth()) {
            PrimaryButton(tr("Start", "시작"), enabled = hasKey && controlOn, wide = true, onClick = onDone)
        }
        Text(
            tr("Skip for now", "나중에 하기"),
            fontSize = 14.sp, color = c.textSub,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClick = onDone)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun StepCard(number: Int, done: Boolean, title: String, body: @Composable () -> Unit) {
    val c = pu
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .border(1.dp, if (done) c.accentBorder else c.line, shape)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(if (done) c.accent else c.lineSoft),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (done) "✓" else number.toString(), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (done) c.onPrimary else c.text)
            }
            Spacer(Modifier.width(12.dp))
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.text)
        }
        body()
    }
}

@Composable
private fun PrimaryButton(label: String, enabled: Boolean, wide: Boolean = false, onClick: () -> Unit) {
    val c = pu
    Box(
        (if (wide) Modifier.fillMaxWidth() else Modifier)
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) c.primary else c.lineSoft)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) c.onPrimary else c.textSub)
    }
}

@Composable
private fun SoftButton(label: String, onClick: () -> Unit) {
    val c = pu
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.accentSoft)
            .border(1.dp, c.accentBorder, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.accentText)
    }
}

/** The prominent disclosure Google Play asks for before an app's Accessibility service is turned on. */
@Composable
fun AccessibilityDisclosure(onAgree: () -> Unit, onDecline: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDecline,
        title = { Text(tr("How DoThis bot uses Accessibility", "DoThis bot의 접근성 사용 방법")) },
        text = {
            Text(
                tr(
                    "To do the tasks you ask for, DoThis bot uses the Accessibility service to:\n\n" +
                        "• read what is on your screen (text, buttons, and a screenshot when needed)\n" +
                        "• tap, type, scroll and open apps for you\n\n" +
                        "It only does this while a task you started, or a routine you set up, is running. " +
                        "What it reads is sent to the AI you chose (ours or your own key) to decide each step. " +
                        "It is never sold or used for ads. Payments, sending, deleting and security steps always wait for your tap.\n\n" +
                        "You can turn it off any time in Settings › Accessibility.",
                    "요청하신 일을 하기 위해 DoThis bot은 접근성 서비스로:\n\n" +
                        "• 화면 내용(글자, 버튼, 필요할 때 스크린샷)을 읽고\n" +
                        "• 대신 탭하고 입력하고 스크롤하고 앱을 열어요\n\n" +
                        "직접 시작한 작업이나 설정한 루틴이 실행 중일 때만 그래요. 읽은 내용은 각 단계를 정하기 위해 선택한 AI(우리 AI 또는 내 키)로 보내요. " +
                        "판매하거나 광고에 쓰지 않아요. 결제, 전송, 삭제, 보안 단계는 항상 직접 눌러야 진행돼요.\n\n" +
                        "설정 › 접근성에서 언제든 끌 수 있어요.",
                    ),
                fontSize = 14.sp,
            )
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onAgree) { Text(tr("Agree and continue", "동의하고 계속")) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDecline) { Text(tr("No thanks", "괜찮아요")) } },
    )
}
