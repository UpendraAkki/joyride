package com.phoneuse.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.i18n.tr
import com.phoneuse.ui.chat.ConfirmCopy
import com.phoneuse.ui.chat.confirmCopy
import com.phoneuse.ui.chat.fadeWhileMore
import com.phoneuse.ui.theme.BubbleInk
import com.phoneuse.ui.theme.AppFont
import com.phoneuse.ui.theme.PuIcons
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The words the cursor says for a card: the question it is asking. */
fun DockCard.spoken(): String? = when (this) {
    is DockCard.Confirm -> confirmCopy(category, summary).question
    is DockCard.Ask -> question
    is DockCard.HandOff -> null
}

/**
 * The answers to what the cursor is asking, floating at the bottom of the screen with no panel behind them (the
 * question itself is in the cursor's pill). An approval is the facts that matter (amount, recipient, files) and two
 * pills; a question or a quiz is its options, each one tap. Pills spring in one after another; a tapped option lights
 * up for a beat before it is sent, so the tap is felt and seen. [onType] opens the keyboard for a typed answer.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnswerSheet(card: DockCard, onResult: (String) -> Unit, onType: () -> Unit, onStop: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    var picked by remember(card.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun answer(value: String, shown: String = value) {
        if (picked != null) return
        picked = shown
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            delay(PICK_MS)
            onResult(value)
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            // A screen reader says what is asked as soon as the answers appear.
            .semantics { card.spoken()?.let { paneTitle = it } }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (card) {
            is DockCard.Confirm -> {
                val copy = confirmCopy(card.category, card.summary)
                card.alarm?.let { ticket ->
                    com.phoneuse.voice.AlarmVoiceEffect(ticket, copy, overlay = true) { yes ->
                        answer(if (yes) OverlayUserGate.CONFIRM_YES else OverlayUserGate.CONFIRM_NO)
                    }
                }
                if (copy.details.any { it.isNotBlank() } || copy.note != null) {
                    // It gets the room the buttons leave: on a small or turned screen they stay whole and the text scrolls.
                    Rise(0, Modifier.weight(1f, fill = false)) { Facts(copy) }
                }
                val danger = card.category.isDangerous()
                Row(Modifier.widthIn(max = 420.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Rise(1, Modifier.weight(1f)) {
                        AnswerPill(tr("Not now", "안 할래요"), PillKind.DARK, picked, Modifier.fillMaxWidth()) {
                            answer(OverlayUserGate.CONFIRM_NO, tr("Not now", "안 할래요"))
                        }
                    }
                    Rise(2, Modifier.weight(1f)) {
                        AnswerPill(copy.allowLabel, if (danger) PillKind.DANGER else PillKind.LIGHT, picked, Modifier.fillMaxWidth()) {
                            answer(OverlayUserGate.CONFIRM_YES, copy.allowLabel)
                        }
                    }
                }
                // Not only yes or no: "to Anna instead", "add that I'm late".
                Below(3, tr("Change it", "바꿀래요"), onType, onStop)
            }
            is DockCard.Ask -> {
                val long = card.options.any { it.length > 22 } || card.options.size > 4
                if (long) {
                    // Longer choices (a quiz, sentences) stack, full width, easy to read and to hit.
                    Column(Modifier.widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        card.options.forEachIndexed { i, option ->
                            Rise(i) { AnswerPill(option, PillKind.DARK, picked, Modifier.fillMaxWidth(), lead = ('A' + i).toString()) { answer(option) } }
                        }
                    }
                } else {
                    FlowRow(
                        Modifier.widthIn(max = 460.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        card.options.forEachIndexed { i, option ->
                            Rise(i) { AnswerPill(option, if (i == 0) PillKind.LIGHT else PillKind.DARK, picked) { answer(option) } }
                        }
                    }
                }
                Below(card.options.size, tr("Type something else", "직접 쓸게요"), onType, onStop)
            }
            is DockCard.HandOff -> Unit
        }
    }
}

private const val PICK_MS = 220L

private enum class PillKind { LIGHT, DARK, DANGER }

private fun com.phoneuse.risk.RiskCategory.isDangerous(): Boolean =
    this == com.phoneuse.risk.RiskCategory.MONEY || this == com.phoneuse.risk.RiskCategory.DELETE ||
        this == com.phoneuse.risk.RiskCategory.SECURITY

/** Under every answer: typing instead, and Stop. "Not now" is a no to this one thing; Stop ends the task. */
@Composable
private fun Below(index: Int, typeLabel: String, onType: () -> Unit, onStop: () -> Unit) {
    Rise(index) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(BubbleInk)
                    .border(1.dp, Color(0x26FFFFFF), CircleShape)
                    .clickable(role = Role.Button, onClick = onType)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(typeLabel, color = Color.White, fontSize = 15.sp, fontFamily = AppFont, fontWeight = FontWeight.Medium)
            }
            StopButton(onStop, height = 48.dp)
        }
    }
}

/** Springs its content up into place, [index] beats after the sheet opens. */
@Composable
private fun Rise(index: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * 45L)
        rise.animateTo(1f, com.phoneuse.ui.theme.Motion.Card)
    }
    Box(
        modifier.graphicsLayer {
            alpha = rise.value.coerceIn(0f, 1f)
            translationY = (1f - rise.value) * 28.dp.toPx()
            val s = 0.92f + 0.08f * rise.value
            scaleX = s
            scaleY = s
        },
    ) { content() }
}

/**
 * White with black text for the main answer, near-black for the others. A risky yes is white too, with its words in
 * red: a red button is Stop, here and everywhere else over other apps, and must never be the one that pays.
 */
@Composable
private fun AnswerPill(
    text: String,
    kind: PillKind,
    picked: String?,
    modifier: Modifier = Modifier,
    lead: String? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val chosen = picked == text
    val faded = picked != null && !chosen
    val scale by animateFloatAsState(
        when {
            pressed -> 0.95f
            chosen -> 1.04f
            else -> 1f
        },
        spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "pill",
    )
    val alpha by animateFloatAsState(if (faded) 0.35f else 1f, tween(160), label = "fade")
    val (bg, fg) = when {
        chosen -> Color(0xFF347AFF) to Color.White
        kind == PillKind.LIGHT -> Color.White to Color.Black
        kind == PillKind.DANGER -> Color.White to Color(0xFFB4232A)
        else -> BubbleInk to Color.White
    }
    val shape = RoundedCornerShape(30.dp)
    Row(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
            .heightIn(min = 52.dp)
            .shadow(10.dp, shape, ambientColor = Color(0x55000000), spotColor = Color(0x55000000))
            .clip(shape)
            .background(bg)
            .border(1.dp, if (kind != PillKind.DARK && !chosen) Color(0x14000000) else Color(0x26FFFFFF), shape)
            .clickable(interactionSource = source, indication = null, role = Role.Button, enabled = picked == null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (lead != null) {
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(Color(0x26FFFFFF)),
                contentAlignment = Alignment.Center,
            ) {
                if (chosen) Icon(PuIcons.Check, null, tint = fg, modifier = Modifier.size(15.dp))
                else Text(lead, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = AppFont)
            }
            androidx.compose.foundation.layout.Spacer(Modifier.size(12.dp))
        }
        Text(
            text,
            Modifier.weight(1f, fill = lead != null),
            color = fg,
            fontSize = 16.sp,
            lineHeight = 20.sp,
            fontFamily = AppFont,
            fontWeight = FontWeight.SemiBold,
            textAlign = if (lead != null) TextAlign.Start else TextAlign.Center,
            maxLines = 3,
        )
    }
}

/**
 * What an approval is about, in one dark panel. A message is headed with who gets it and shown whole: a long one scrolls
 * and fades out at the edge while there is more. Anything else is headed with its kind, then the facts that matter.
 */
@Composable
private fun Facts(copy: ConfirmCopy) {
    val shape = RoundedCornerShape(20.dp)
    val scroll = rememberScrollState()
    val to = copy.to
    Column(
        Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .heightIn(max = FACTS_MAX)
            .shadow(10.dp, shape, ambientColor = Color(0x55000000), spotColor = Color(0x55000000))
            .clip(shape)
            .background(BubbleInk)
            .border(1.dp, Color(0x26FFFFFF), shape)
            .fadeWhileMore(scroll, BubbleInk)
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (to != null) {
            Text(tr("To $to", "받는 사람: $to"), color = FactsBlue, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = AppFont)
            copy.details.forEach { Text(it, color = Color.White, fontSize = 17.sp, lineHeight = 24.sp, fontFamily = AppFont) }
            // A text message's note only names the person once more.
            copy.note?.takeIf { to !in it }?.let { Text(it, color = Color(0xB3FFFFFF), fontSize = 14.sp, lineHeight = 19.sp, fontFamily = AppFont) }
        } else {
            Text(copy.kicker.uppercase(), color = FactsBlue, fontSize = 11.sp, letterSpacing = 0.8.sp, fontWeight = FontWeight.SemiBold, fontFamily = AppFont)
            (copy.details + listOfNotNull(copy.note)).filter { it.isNotBlank() }
                .forEach { Text(it, color = Color.White, fontSize = 15.sp, lineHeight = 21.sp, fontFamily = AppFont) }
        }
    }
}

private val FactsBlue = Color(0xFF67B3FF)

/** About eight lines of a message; more of it scrolls. */
private val FACTS_MAX = 260.dp
