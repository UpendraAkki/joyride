package com.phoneuse.ui.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.AppGraph
import com.phoneuse.app.AuthMode
import com.phoneuse.chat.ChatMessage
import com.phoneuse.i18n.tr
import com.phoneuse.ui.paywall.SkipKeyButton
import com.phoneuse.ui.setup.KeySetupButton
import com.phoneuse.ui.theme.pane
import com.phoneuse.ui.theme.pu
import com.phoneuse.ui.usage.rememberUsageMeter
import com.phoneuse.usage.UsageMeter

/**
 * Under the answer of the last free task: that it was the last, and how to go on. Said while the result is in front of
 * them, and never over it: the plans themselves open only when they ask for the next task. Not for someone whose own
 * key is on this phone, since that one takes over by itself.
 */
@Composable
internal fun LastFreeTask(messages: List<ChatMessage>, reply: ChatMessage) {
    if (reply.extras.needsAi || messages.maxByOrNull { it.id }?.id != reply.id) return
    val meter = rememberUsageMeter()
    if (meter?.plan != UsageMeter.Plan.FREE_TASKS || !meter.out) return
    val ownKey by remember { AppGraph.settings.providerKey(AuthMode.GEMINI) }.collectAsState(initial = null)
    if (ownKey?.isBlank() != true) return
    val c = pu
    Column(Modifier.fillMaxWidth().padding(top = 6.dp).pane(RoundedCornerShape(24.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("That was your last free task", "마지막 무료 작업이었어요"), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = c.text)
        Text(tr("Add your own free key and I keep going.", "내 무료 키를 넣으면 계속할 수 있어요."), fontSize = 14.5.sp, lineHeight = 20.sp, color = c.textSub)
        KeySetupButton(Modifier.padding(top = 4.dp))
        SkipKeyButton()
    }
}
