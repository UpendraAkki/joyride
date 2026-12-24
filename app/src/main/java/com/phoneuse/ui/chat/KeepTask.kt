package com.phoneuse.ui.chat

import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.AgentRunner
import com.phoneuse.app.AppGraph
import com.phoneuse.app.HostedPlan
import com.phoneuse.app.RunOutcome
import com.phoneuse.chat.ChatMessage
import com.phoneuse.chat.MessageRole
import com.phoneuse.i18n.tr
import com.phoneuse.plans.Plans
import com.phoneuse.routine.RoutineDraft
import com.phoneuse.stats.Stats
import com.phoneuse.stats.Step
import com.phoneuse.stats.Why
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * What a task that just worked can become: a routine that runs by itself, or a shortcut that replays it in one go.
 * Offered under the task that has just finished, while the person has just seen it work, and never for one in which
 * they said no to a step. This is where someone
 * on the free plan meets what a plan sells: the first phone routine and the first three shortcuts are free.
 */
object KeepOffer {
    /** A routine to finish in the builder: set here, opened by the app, taken by the routines page. */
    val routine = MutableStateFlow<RoutineDraft?>(null)

    /** The routine a task becomes: the same words, every day at 8, to be changed before it is saved. */
    fun draft(ask: String): RoutineDraft = RoutineDraft(title = ask.take(TITLE), prompt = ask, needsDevice = true)

    /** Whether [run] is the run that wrote [reply], finished, and with nothing in it the person said no to. */
    fun fits(run: AgentRunner.RunResult?, reply: String): Boolean =
        run != null && run.outcome == RunOutcome.FINISHED && !run.refused && run.answer?.trim() == reply.trim()

    /** The saved route of [run], when it [fits]. */
    fun shortcut(run: AgentRunner.RunResult?, reply: String): String? = run?.route?.takeIf { fits(run, reply) }

    private const val TITLE = 48
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeepTaskRow(messages: List<ChatMessage>, reply: ChatMessage) {
    // Only under the newest reply: an old task is not offered again every time the chat is opened.
    if (messages.maxByOrNull { it.id }?.id != reply.id) return
    val ask = messages.filter { it.role == MessageRole.USER && it.id < reply.id }.maxByOrNull { it.id }?.text?.trim()
    if (ask.isNullOrEmpty()) return
    val context = LocalContext.current
    val run by AppGraph.runner.lastRun.collectAsState()
    if (!KeepOffer.fits(run, reply.text)) return
    val route = KeepOffer.shortcut(run, reply.text)
    var saved by remember(route) { mutableStateOf(route != null && HostedPlan.isShortcut(context, route)) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(PuIcons.Calendar, tr("Do this every day", "매일 하기")) {
            Stats.count(Step.KEEP_ROUTINE)
            KeepOffer.routine.value = KeepOffer.draft(ask)
        }
        if (route != null) {
            Chip(if (saved) PuIcons.Check else PuIcons.Bolt, if (saved) tr("Shortcut saved", "바로 하기 저장됨") else tr("Save as a shortcut", "바로 하기로 저장")) {
                if (saved) return@Chip
                if (!HostedPlan.mayAddShortcut(context, route)) {
                    Plans.open(Why.SHORTCUTS)
                    return@Chip
                }
                HostedPlan.shortcutSaved(context, route)
                Stats.count(Step.SHORTCUT_SAVED)
                saved = true
                Toast.makeText(context, tr("Saved. Ask for it again and I'll do it in one go", "저장했어요. 다시 말하면 한 번에 해 드려요"), Toast.LENGTH_LONG).show()
            }
        }
    }
}

@Composable
private fun Chip(icon: ImageVector, label: String, onClick: () -> Unit) {
    val c = pu
    Row(
        Modifier
            .clip(CircleShape)
            .border(1.dp, c.line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.accentText, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = c.text)
    }
}
