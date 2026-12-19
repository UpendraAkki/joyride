package com.phoneuse.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.pu

/** The Live switch, small enough to sit beside the microphone: lit while the phone is listening hands-free. */
@Composable
fun LiveChip(modifier: Modifier = Modifier) {
    val c = pu
    val on by LiveVoice.on.collectAsState()
    val context = LocalContext.current
    val shape = RoundedCornerShape(14.dp)
    val label = if (on) tr("Turn off live voice", "라이브 음성 끄기") else tr("Turn on live voice", "라이브 음성 켜기")
    Box(
        modifier
            .clip(shape)
            .background(if (on) c.accent else c.accentSoft)
            .border(1.dp, c.accentBorder, shape)
            .clickable(role = Role.Button) { LiveVoice.toggle(context) }
            .padding(horizontal = 11.dp, vertical = 7.dp)
            .semantics { contentDescription = label },
    ) {
        Text(if (on) "● Live" else "Live", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) c.onPrimary else c.accentText)
    }
}
