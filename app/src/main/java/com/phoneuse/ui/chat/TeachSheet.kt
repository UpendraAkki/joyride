package com.phoneuse.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.phoneuse.i18n.tr
import com.phoneuse.service.UserRecorder
import com.phoneuse.ui.theme.EyeCursor
import com.phoneuse.ui.theme.EyeMood
import com.phoneuse.ui.theme.pu

/** What to do with a task the person just showed: keep it, repeat it now some number of times, or put it on a routine. */
sealed interface TeachChoice {
    val name: String
    data class Save(override val name: String) : TeachChoice
    data class Repeat(override val name: String, val times: Int) : TeachChoice
    data class Routine(override val name: String) : TeachChoice
}

@Composable
fun TeachSheet(steps: List<UserRecorder.Step>, onDismiss: () -> Unit, onChoice: (TeachChoice) -> Unit) {
    val c = pu
    val acted = steps.filter { it.tool != "open_app" }
    // Every step as it will replay, "Open Clock" included; an app opened and left without doing anything is dropped.
    val shown = steps.filterIndexed { i, st -> st.tool != "open_app" || steps.getOrNull(i + 1)?.let { it.tool != "open_app" } ?: false }
    var name by remember { mutableStateOf(defaultName(steps)) }
    var times by remember { mutableIntStateOf(3) }
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.line, shape).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EyeCursor(if (acted.isEmpty()) EyeMood.SAD else EyeMood.HAPPY, Modifier.padding(top = 2.dp).heightIn(max = 64.dp).fillMaxWidth(0.2f))
            if (acted.isEmpty()) {
                Text(tr("I didn't catch any steps", "따라 할 단계를 못 봤어요"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                Text(
                    tr("Tap things with clear labels (buttons, menu items) and I'll pick them up.", "이름이 있는 버튼이나 메뉴를 눌러 주시면 따라갈 수 있어요."),
                    fontSize = 14.sp, color = c.textSub, textAlign = TextAlign.Center,
                )
                Pill(tr("OK", "확인"), primary = true, onClick = onDismiss)
                return@Column
            }
            Text(tr("Got it! ${shown.size} step${if (shown.size == 1) "" else "s"}", "알겠어요! ${shown.size}단계"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = c.text)
            Column(
                Modifier.fillMaxWidth().heightIn(max = 150.dp).clip(RoundedCornerShape(16.dp)).background(c.sunken).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                shown.forEachIndexed { i, s -> Text("${i + 1}. ${s.line}", fontSize = 13.sp, color = c.text2, maxLines = 2) }
            }
            // The name: what the person will call it ("repeat my morning check").
            BasicTextField(
                name, { name = it.take(60) },
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, c.inputBorder, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                textStyle = TextStyle(fontSize = 15.sp, color = c.text),
                cursorBrush = SolidColor(c.accent),
                singleLine = true,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Repeat", "반복"), fontSize = 14.sp, color = c.textSub)
                listOf(1, 3, 5, 10).forEach { n ->
                    val on = times == n
                    Text(
                        "×$n",
                        Modifier.clip(CircleShape).background(if (on) c.primary else c.chip).clickable(role = Role.RadioButton) { times = n }.padding(horizontal = 12.dp, vertical = 7.dp),
                        color = if (on) c.onPrimary else c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    )
                }
            }
            val n = name.trim().ifEmpty { defaultName(steps) }
            Pill(tr("Repeat it now ×$times", "지금 ${times}번 반복"), primary = true) { onChoice(TeachChoice.Repeat(n, times)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(tr("Save shortcut", "바로 하기 저장"), Modifier.weight(1f)) { onChoice(TeachChoice.Save(n)) }
                Pill(tr("Make a routine", "루틴 만들기"), Modifier.weight(1f)) { onChoice(TeachChoice.Routine(n)) }
            }
        }
    }
}

@Composable
private fun Pill(text: String, modifier: Modifier = Modifier.fillMaxWidth(), primary: Boolean = false, onClick: () -> Unit) {
    val c = pu
    Text(
        text,
        modifier
            .clip(CircleShape)
            .background(if (primary) c.primary else c.chip)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 14.dp),
        color = if (primary) c.onPrimary else c.text,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
    )
}

private fun defaultName(steps: List<UserRecorder.Step>): String {
    val app = steps.lastOrNull { it.tool == "open_app" }?.line?.removePrefix("Open ")
    val last = steps.lastOrNull { it.tool == "tap" }?.let { (it.args["target"] as? kotlinx.serialization.json.JsonPrimitive)?.content }
    return listOfNotNull(app, last).joinToString(": ").ifEmpty { tr("My task", "내 작업") }.take(60)
}
