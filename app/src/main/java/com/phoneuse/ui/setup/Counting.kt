package com.phoneuse.ui.setup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.phoneuse.i18n.tr
import com.phoneuse.stats.Stats
import com.phoneuse.ui.settings.PrivacyPage
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.pu

/**
 * Said under the first button where counting steps needs no yes first: what is counted, what never is, and the way to
 * the page that turns it off. Nothing in a build that doesn't count.
 */
@Composable
internal fun CountingNote(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (!remember { Stats.available && !Stats.asksFirst(context) }) return
    val c = pu
    var privacy by rememberSaveable { mutableStateOf(false) }
    Text(
        buildAnnotatedString {
            append(tr("I count steps like “first task done” to get better. Never your screen or your words.", "더 나아지려고 “첫 작업 완료” 같은 단계를 세요. 화면이나 하신 말은 절대 아니에요."))
            append(" ")
            withStyle(SpanStyle(color = c.accentText)) { append(tr("Privacy", "개인정보")) }
        },
        modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { privacy = true }.padding(horizontal = 10.dp, vertical = 8.dp),
        fontSize = 12.5.sp, lineHeight = 17.sp, color = c.textSub, textAlign = TextAlign.Center,
    )
    if (privacy) PrivacyOver { privacy = false }
}

/** The privacy page over whatever is open, in the text size picked in the app: a dialog starts with the phone's own. */
@Composable
private fun PrivacyOver(onClose: () -> Unit) {
    val textSize = LocalDensity.current
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(LocalDensity provides textSize) {
            Box(Modifier.fillMaxSize().background(pu.bg).systemBarsPadding()) { PrivacyPage(onClose) }
        }
    }
}

/** The same as a question, where the law wants a yes first. It goes once answered, and no answer counts as a no. */
@Composable
internal fun CountingQuestion(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(Stats.asks(context)) }
    var privacy by rememberSaveable { mutableStateOf(false) }
    val c = pu
    fun answer(yes: Boolean) {
        Stats.allow(context, yes)
        open = false
    }
    AnimatedVisibility(open, modifier, exit = fadeOut(Motion.fadeOut()) + shrinkVertically(Motion.card(IntSize.VisibilityThreshold))) {
        val shape = RoundedCornerShape(24.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.line, shape).padding(18.dp)) {
            Text(tr("May I count steps like “first task done”?", "“첫 작업 완료” 같은 단계를 세어도 될까요?"), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = c.text)
            Text(
                tr(
                    "They go to Google Analytics with your phone's model and country, so we see what to fix. Never your screen or your words. You can change it in Settings › Privacy.",
                    "무엇을 고쳐야 할지 알 수 있도록 폰 모델과 국가와 함께 Google Analytics로 보내요. 화면이나 하신 말은 절대 보내지 않아요. 설정 › 개인정보에서 바꿀 수 있어요.",
                ),
                Modifier.padding(top = 4.dp), fontSize = 13.5.sp, lineHeight = 19.sp, color = c.textSub,
            )
            Text(
                tr("Privacy", "개인정보"),
                Modifier.padding(top = 2.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { privacy = true }.padding(vertical = 8.dp),
                fontSize = 13.5.sp, lineHeight = 19.sp, color = c.accentText,
            )
            // Two equal ways: neither is the one the app would like you to take.
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PuButton(tr("No", "아니요"), { answer(false) }, Modifier.weight(1f), kind = ButtonKind.OUTLINE, height = 48.dp)
                PuButton(tr("Yes", "네"), { answer(true) }, Modifier.weight(1f), kind = ButtonKind.OUTLINE, height = 48.dp)
            }
        }
    }
    if (privacy) PrivacyOver { privacy = false }
}
