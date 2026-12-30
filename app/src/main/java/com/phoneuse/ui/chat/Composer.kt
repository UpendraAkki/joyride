package com.phoneuse.ui.chat

import com.phoneuse.i18n.tr
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.live.LiveVoice
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.AppFont
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.SendCircle
import com.phoneuse.ui.theme.StopCircle
import com.phoneuse.ui.theme.pu
import com.phoneuse.ui.voice.VoiceBar
import com.phoneuse.ui.voice.VoicePackButton
import com.phoneuse.ui.voice.rememberDraftVoiceInput

/** What sits at the end of the input: one button at a time, for the one thing that makes sense now. */
private enum class EndSlot { NONE, LIVE, SEND, STOP }

/**
 * The pill-shaped input: the + attach button (× while the attach sheet is open), multi-line text, and one round button
 * that is whatever helps now: Live while there is nothing to send, Send once there is, Stop while the agent runs. On
 * the [home] the big Live button above takes the voice, so the input stays plain. Typing while the agent runs steers
 * it (the small arrow sends the text). [hasAttachments] lets a message without text be sent.
 * There is always one way to speak: Live, or (without control, or during a task) 🎤, which listens in place: the pill
 * turns into [VoiceBar] (waveform, live words, × and ✓) and returns the words to the editable draft.
 */
@Composable
fun Composer(
    conversationId: Long?,
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onAppendSpeech: (String) -> Unit,
    placeholder: String,
    running: Boolean,
    showMic: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    home: Boolean = false,
    attachOpen: Boolean = false,
    onAttach: (() -> Unit)? = null,
    hasAttachments: Boolean = false,
    /** Long-press on Send: the same task, done once later. Gets the "when", for example "in 1 hour". */
    onSendLater: ((String) -> Unit)? = null,
    /** Long-press on Send: ask about something on another app's screen, pointed at with a tap. */
    onPoint: (() -> Unit)? = null,
) {
    val c = pu
    val voice = key(conversationId) {
        rememberDraftVoiceInput(onAppendSpeech, enabled = showMic)
    }
    val listening = voice.state.active
    // A confirmation hides the mic. Keep the words that were already visible.
    LaunchedEffect(voice, showMic) { if (!showMic) voice.interrupt() }
    val hasText = value.text.isNotBlank()
    val controlOn by PhoneUseAccessibilityService.connected.collectAsState()
    val liveOn by LiveVoice.on.collectAsState()
    val slot = when {
        running -> EndSlot.STOP
        hasText || hasAttachments -> EndSlot.SEND
        home -> EndSlot.NONE
        controlOn && !liveOn && showMic -> EndSlot.LIVE
        else -> EndSlot.SEND
    }
    val dictation = showMic && !home && !liveOn && slot != EndSlot.LIVE && !(controlOn && hasText)
    val shape = RoundedCornerShape(26.dp)
    val border by animateColorAsState(
        when {
            listening -> c.accentBorder
            running -> c.line
            else -> c.inputBorder
        },
        label = "composerBorder",
    )
    Box(
        modifier
            .fillMaxWidth()
            .then(if (running) Modifier.shadow(3.dp, shape, ambientColor = c.text, spotColor = c.text) else Modifier)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, border, shape)
            .padding(5.dp),
    ) {
        AnimatedContent(
            targetState = listening,
            transitionSpec = {
                (fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.96f)) togetherWith fadeOut(tween(150))
            },
            label = "composerVoice",
        ) { active ->
            if (active) {
                VoiceBar(voice.state, onCancel = voice::cancel, onDone = voice::done, onRetry = voice::toggle)
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (onAttach != null) AttachButton(attachOpen, onAttach)
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .padding(start = if (onAttach != null) 4.dp else 12.dp, end = 4.dp, top = 11.dp, bottom = 11.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (value.text.isEmpty()) {
                            Text(placeholder, fontSize = 16.sp, lineHeight = 22.sp, color = c.textSub, maxLines = 1)
                        }
                        BasicTextField(
                            value = value,
                            onValueChange = onValueChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .semantics { contentDescription = placeholder },
                            textStyle = TextStyle(fontFamily = AppFont, fontSize = 16.sp, lineHeight = 22.sp, color = c.text),
                            cursorBrush = SolidColor(c.accent),
                            maxLines = 6,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        )
                    }
                    if (dictation) {
                        VoicePackButton { tap ->
                            IconBtn(PuIcons.Mic, tr("Voice input", "음성 입력"), onClick = { tap(voice::toggle) }, tint = c.textSub)
                        }
                    }
                    if (running && hasText) IconBtn(PuIcons.Send, tr("Send instruction", "지시 보내기"), onSend, tint = c.text, iconSize = 20.dp)
                    AnimatedContent(
                        targetState = slot,
                        transitionSpec = {
                            (fadeIn(Motion.fade()) + scaleIn(Motion.Card, initialScale = 0.5f)) togetherWith
                                (fadeOut(Motion.fadeOut()) + scaleOut(Motion.Page, targetScale = 0.5f)) using
                                SizeTransform(clip = false) { _, _ -> Motion.card(IntSize.VisibilityThreshold) }
                        },
                        contentAlignment = Alignment.Center,
                        label = "composerEnd",
                    ) { shown ->
                        when (shown) {
                            EndSlot.NONE -> Spacer(Modifier.height(44.dp))
                            EndSlot.LIVE -> VoicePackButton { tap -> LiveButton(onTurnOn = tap) }
                            EndSlot.STOP -> StopCircle(onStop)
                            EndSlot.SEND -> Box {
                                var later by remember { mutableStateOf(false) }
                                SendCircle(onSend, enabled = hasText || hasAttachments, onLongClick = onSendLater?.takeIf { hasText }?.let { { later = true } })
                                androidx.compose.material3.DropdownMenu(later, { later = false }) {
                                    Text(tr("Do it for me later", "나중에 해 주기"), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 13.sp, color = c.textSub)
                                    LATER_WHEN.forEach { (label, phrase) ->
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text(label) },
                                            onClick = { later = false; onSendLater?.invoke(phrase) },
                                        )
                                    }
                                    if (onPoint != null) {
                                        androidx.compose.material3.HorizontalDivider()
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text(tr("Point at something on screen…", "화면에서 가리키기…")) },
                                            onClick = { later = false; onPoint() },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 44dp circle: + on the soft fill (화면, 사진, 파일 첨부), or a filled × while the sheet is open (ChatPhoto). */
@Composable
private fun AttachButton(open: Boolean, onClick: () -> Unit) {
    val c = pu
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (open) c.primary else c.bg)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (open) tr("Close attachments", "첨부 닫기") else tr("Attach screen, photo or file", "화면, 사진, 파일 첨부") },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (open) PuIcons.Close else PuIcons.Plus,
            contentDescription = null,
            tint = if (open) c.onPrimary else c.text,
            modifier = Modifier.size(if (open) 18.dp else 20.dp),
        )
    }
}

/** The "when" choices of long-press Send: label, and the words the agent gets. */
private val LATER_WHEN get() = listOf(
    tr("In 1 hour", "1시간 뒤") to "in 1 hour from now",
    tr("Tonight, 9 PM", "오늘 밤 9시") to "tonight at 9 PM",
    tr("Tomorrow, 8 AM", "내일 오전 8시") to "tomorrow at 8 AM",
    tr("When I get home", "집에 도착하면") to "when I arrive home",
    tr("When I plug in to charge", "충전을 시작하면") to "the next time I start charging",
)
