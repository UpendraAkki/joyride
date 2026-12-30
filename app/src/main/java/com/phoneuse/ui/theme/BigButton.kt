package com.phoneuse.ui.theme

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The app's action blue: the Live button, where the person talks to the bot. White text reads on both ends. */
val ActionBrush = Brush.linearGradient(listOf(Color(0xFF2F74FF), Color(0xFF1C4FE0)))
val ActionInk = Color(0xFF2C6BF2)

/** The one thing to do on a page: wide, in the text's own colour, and easy to hit with a thumb. */
@Composable
fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false) {
    val shape = RoundedCornerShape(31.dp)
    val touch = remember { MutableInteractionSource() }
    val ink by animateColorAsState(if (enabled) pu.onPrimary else pu.textSub, Motion.fade(), label = "bigInk")
    Box(
        modifier
            .fillMaxWidth()
            .squeeze(touch)
            .clip(shape)
            .then(if (enabled) Modifier.background(pu.primary) else Modifier.background(pu.lineSoft))
            .clickable(touch, LocalIndication.current, enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .heightIn(min = 62.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(loading, transitionSpec = { fadeIn(Motion.fade()) togetherWith fadeOut(Motion.fadeOut()) }, contentAlignment = Alignment.Center, label = "bigLoading") { busy ->
            if (busy) {
                CircularProgressIndicator(Modifier.size(24.dp), color = ink, strokeWidth = 2.5.dp)
            } else {
                Text(text, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium, color = ink, textAlign = TextAlign.Center)
            }
        }
    }
}

/** A quiet choice under a [BigButton]: words only, still 48dp to touch. */
@Composable
fun TextLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = pu.textSub) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = color, textAlign = TextAlign.Center)
    }
}
