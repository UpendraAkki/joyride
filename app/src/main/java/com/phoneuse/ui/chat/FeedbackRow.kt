package com.phoneuse.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.AgentRunner
import com.phoneuse.app.AppGraph
import com.phoneuse.chat.ChatMessage
import com.phoneuse.chat.MessageRole
import com.phoneuse.i18n.tr
import com.phoneuse.memory.LessonStore
import com.phoneuse.ui.theme.AppFont
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.pane
import com.phoneuse.ui.theme.pu

/** What can have gone wrong, as the person reads it and as the model does. */
internal enum class Wrong(val model: String) {
    OTHER_THING("It did something other than what was asked."),
    WRONG_SPOT("It tapped or scrolled the wrong place."),
    TOO_MUCH("It kept repeating steps, or went on for too long."),
    NOT_DONE("It stopped before the task was done.");

    val label: String get() = when (this) {
        OTHER_THING -> tr("Did the wrong thing", "다른 일을 했어요")
        WRONG_SPOT -> tr("Touched the wrong spot", "엉뚱한 곳을 눌렀어요")
        TOO_MUCH -> tr("Kept repeating", "계속 반복했어요")
        NOT_DONE -> tr("Didn't finish", "끝내지 못했어요")
    }
}

internal object Feedback {
    /** Whether [run] wrote [reply] and really ran, however it ended: a task that failed or was stopped has the most to say. */
    fun fits(run: AgentRunner.RunResult?, reply: String): Boolean =
        run != null && !run.needsAi && run.steps > 0 && run.answer?.trim() == reply.trim()

    /** The reasons picked and the person's own words, their words first. */
    fun said(picked: Set<Wrong>, words: String): String =
        (listOfNotNull(words.trim().takeIf { it.isNotEmpty() }) + picked.sorted().map { it.model }).joinToString(" ")
}

private enum class Asked { ASKING, WRONG, GOOD, NOTED }

/** Under the task that has just ended: did it go right? What went wrong is read before the next task like it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FeedbackRow(messages: List<ChatMessage>, reply: ChatMessage) {
    if (messages.maxByOrNull { it.id }?.id != reply.id) return
    val ask = messages.filter { it.role == MessageRole.USER && it.id < reply.id }.maxByOrNull { it.id }?.text?.trim()
    if (ask.isNullOrEmpty()) return
    val run by AppGraph.runner.lastRun.collectAsState()
    // With memory off nothing is learned, so nothing is asked.
    val learns by AppGraph.settings.memoryEnabled.collectAsState(initial = false)
    val ended = run?.takeIf { learns && Feedback.fits(it, reply.text) } ?: return
    val c = pu
    var state by rememberSaveable(reply.id) { mutableStateOf(Asked.ASKING) }
    var picked by rememberSaveable(reply.id) { mutableStateOf(emptyList<Wrong>()) }
    var words by rememberSaveable(reply.id) { mutableStateOf("") }
    AnimatedContent(state, label = "feedback") { now ->
        when (now) {
            Asked.ASKING -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("Did I get this right?", "제대로 했나요?"), Modifier.padding(end = 4.dp), fontSize = 13.5.sp, color = c.textSub)
                Thumb(PuIcons.ThumbUp, tr("Yes, that's right", "네, 맞아요")) {
                    state = Asked.GOOD
                    AppGraph.runner.judge(ended, ask, good = true)
                }
                Thumb(PuIcons.ThumbDown, tr("No, something went wrong", "아니요, 잘못됐어요")) { state = Asked.WRONG }
            }
            Asked.WRONG -> Column(
                Modifier.fillMaxWidth().pane(RoundedCornerShape(24.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(tr("What went wrong?", "무엇이 잘못됐나요?"), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = c.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Wrong.entries.forEach { w ->
                        val on = w in picked
                        Text(
                            w.label,
                            Modifier.clip(CircleShape).background(if (on) c.primary else c.chip)
                                .toggleable(on, role = Role.Checkbox) { picked = if (on) picked - w else picked + w }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) c.onPrimary else c.text,
                        )
                    }
                }
                BasicTextField(
                    words, { words = it.take(LessonStore.MAX_NOTE) },
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surface).border(1.dp, c.inputBorder, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 13.dp),
                    textStyle = TextStyle(fontFamily = AppFont, fontSize = 15.sp, lineHeight = 21.sp, color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    maxLines = 4,
                    decorationBox = { field ->
                        Box {
                            if (words.isEmpty()) Text(tr("What should I do next time?", "다음엔 어떻게 할까요?"), fontSize = 15.sp, lineHeight = 21.sp, color = c.textSub)
                            field()
                        }
                    },
                )
                val said = Feedback.said(picked.toSet(), words)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(tr("Remember this", "기억하기"), primary = true, enabled = said.isNotEmpty()) {
                        state = Asked.NOTED
                        AppGraph.runner.judge(ended, ask, good = false, wrong = said)
                    }
                    Button(tr("Cancel", "취소")) { state = Asked.ASKING }
                }
            }
            Asked.GOOD -> Text(tr("Good. I'll do it this way again.", "좋아요. 다음에도 이렇게 할게요."), fontSize = 13.5.sp, color = c.textSub)
            Asked.NOTED -> Text(tr("Noted. I'll read this before the next task like it.", "알겠어요. 비슷한 일을 하기 전에 다시 볼게요."), fontSize = 13.5.sp, color = c.textSub)
        }
    }
}

@Composable
private fun Thumb(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = pu.text2, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun Button(text: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val c = pu
    Text(
        text,
        Modifier.clip(CircleShape).background(if (primary && enabled) c.primary else c.chip)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 13.dp),
        fontSize = 15.sp, fontWeight = FontWeight.Medium,
        color = if (!enabled) c.textSub else if (primary) c.onPrimary else c.text,
    )
}
