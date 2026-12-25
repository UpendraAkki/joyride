package com.phoneuse.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.chat.ChatMessage
import com.phoneuse.chat.MessageRole
import com.phoneuse.i18n.tr
import com.phoneuse.share.TaskLinks
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.pu

/** "Share task": sends the request that started [reply] as a dothis.bot link. Only the request, never the answer. */
@Composable
internal fun ShareTaskButton(messages: List<ChatMessage>, reply: ChatMessage) {
    val context = LocalContext.current
    val ask = messages.filter { it.role == MessageRole.USER && it.id < reply.id }.maxByOrNull { it.id }?.text?.trim()
    if (ask.isNullOrEmpty()) return
    Row(
        Modifier
            .clip(CircleShape)
            .clickable(role = Role.Button) { TaskLinks.share(context, ask) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(PuIcons.Share, null, tint = pu.textSub, modifier = Modifier.size(15.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
        Text(tr("Share task", "작업 공유"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = pu.textSub)
    }
}
