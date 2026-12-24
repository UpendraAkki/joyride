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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The app's action blue, on what a page wants tapped: the Live button and [BigButton]. White text reads on both ends. */
val ActionBrush = Brush.verticalGradient(listOf(Color(0xFF2F8BFF), Color(0xFF1A5FE8)))
val ActionInk = Color(0xFF1A66F0)

/** The one thing to do on a page: wide, blue, and easy to hit with a thumb. */
@Composable
fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false) {
    val shape = RoundedCornerShape(29.dp)
    val touch = remember { MutableInteractionSource() }
    val ink by animateColorAsState(if (enabled) Color.White else pu.textSub, Motion.fade(), label = "bigInk")
    Box(
        modifier
            .fillMaxWidth()
            .squeeze(touch)
            .then(if (enabled) Modifier.shadow(8.dp, shape, ambientColor = ActionInk, spotColor = ActionInk) else Modifier)
            .clip(shape)
            .then(if (enabled) Modifier.background(ActionBrush) else Modifier.background(pu.lineSoft))
            .clickable(touch, LocalIndication.current, enabled = enabled && !loading, role = Role.Button, onClick = onClick)
            .heightIn(min = 58.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(loading, transitionSpec = { fadeIn(Motion.fade()) togetherWith fadeOut(Motion.fadeOut()) }, contentAlignment = Alignment.Center, label = "bigLoading") { busy ->
            if (busy) {
                CircularProgressIndicator(Modifier.size(24.dp), color = ink, strokeWidth = 2.5.dp)
            } else {
                Text(text, fontSize = 17.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, color = ink, textAlign = TextAlign.Center)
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
        Text(text, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = color, textAlign = TextAlign.Center)
    }
}
