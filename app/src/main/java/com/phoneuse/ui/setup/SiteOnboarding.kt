package com.phoneuse.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.i18n.tr
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.stats.Via
import com.phoneuse.ui.settings.PermissionKey
import com.phoneuse.ui.settings.Permissions
import com.phoneuse.ui.theme.BigButton
import com.phoneuse.ui.theme.pu

/**
 * The website copy's one ask, after its code has updated from the server ([com.phoneuse.app.SiteUpdate]): the two
 * settings it needs — Accessibility ([ControlSteps], with the way past Android's block for an app that came from a
 * file) and notification access — and then the app is theirs. Shown once; nothing is forced, and both can be turned
 * on later in the app's settings, so "Continue" goes on either way.
 */
@Composable
fun SiteOnboarding(onDone: () -> Unit) {
    val context = LocalContext.current
    val connected by PhoneUseAccessibilityService.connected.collectAsState()
    val c = pu
    Column(
        Modifier.fillMaxSize().background(c.bg).systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        ControlSteps(connected = connected, onLater = null, via = Via.SETUP)
        Spacer(Modifier.height(26.dp))
        Text(
            tr("Let me read your notifications?", "알림을 읽어도 될까요?"),
            fontSize = 22.sp, fontWeight = FontWeight.Bold, color = c.text, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            tr(
                "I read the notifications your apps show, to sum them up and to start routines you made for them. They are kept on your phone for 7 days, and never sold or used for ads.",
                "앱에 뜨는 알림을 읽어서 요약하고, 알림에 맞춰 만든 루틴을 시작해요. 알림은 폰 안에 7일 동안 두고, 팔거나 광고에 쓰지 않아요.",
            ),
            fontSize = 15.sp, lineHeight = 22.sp, color = c.textSub, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        BigButton(tr("Agree and open Settings", "동의하고 설정 열기"), {
            NotificationGate.ask(context) { Permissions.open(context, PermissionKey.NOTIFICATION_ACCESS) }
        })
        Spacer(Modifier.height(12.dp))
        BigButton(tr("Continue to DoThis bot", "DoThis bot으로 계속하기"), onDone)
    }
}