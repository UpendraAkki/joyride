package com.phoneuse.ui.voice

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.AppGraph
import com.phoneuse.app.SettingsStore
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.pu
import com.phoneuse.voice.PackState
import com.phoneuse.voice.VoicePacks
import com.phoneuse.voice.speechLanguageTag
import kotlinx.coroutines.delay
import java.util.Locale

/** The downloadable voice for the language the person speaks. */
class VoicePackUi internal constructor(val tag: String, val state: PackState) {
    /** The mic brings it up: it is not here, and they were not asked yet (or a download they wanted broke off). */
    val offers: Boolean get() = state == PackState.Missing(asked = false) || state == PackState.Failed

    private val code: String? = VoicePacks.packFor(tag)?.language

    /** The language it is for, in the app's language: "Telugu". */
    private val language: String = code?.let(VoicePacks::nameOf).orEmpty()

    /** Whether that is simply the phone's own language: then it is about "you", not about a language. */
    private val own: Boolean = language.isEmpty() || code == Locale.getDefault().language

    val title: String get() = when {
        state == PackState.Failed -> tr("The download stopped", "다운로드가 멈췄어요")
        own -> tr("I can hear you better", "더 잘 알아들을 수 있어요")
        else -> tr("I can hear $language better", "${language}를 더 잘 알아들을 수 있어요")
    }
    val detail: String get() = if (state == PackState.Failed) tr("It goes on from where it was", "멈춘 곳부터 이어서 받아요") else {
        val size = VoicePacks.megabytes(tag)
        tr("$language, $size MB. Your voice stays on this phone.", "$language, ${size}MB. 음성은 이 폰을 떠나지 않아요.")
    }

    /** While it downloads: "Better English on its way, 42%". */
    val coming: String get() = tr("Better $language on its way, ${percent.orEmpty()}", "더 나은 $language 음성 인식을 받는 중, ${percent.orEmpty()}")

    /** Once it is here. */
    val ready: String get() = if (own) tr("I hear you better now", "이제 더 잘 들려요") else tr("I hear $language better now", "이제 ${language}가 더 잘 들려요")

    /** "42%", while it downloads. */
    val percent: String? get() = (state as? PackState.Downloading)?.let { "${(it.progress * 100).toInt()}%" }

    fun get() = VoicePacks.download(tag)
}

@Composable
fun rememberVoicePack(): VoicePackUi {
    val setting by AppGraph.voiceLanguage.collectAsState()
    val changes by VoicePacks.changes.collectAsState()
    val tag = speechLanguageTag(setting ?: SettingsStore.DEFAULT_VOICE_LANGUAGE, LocalConfiguration.current.locales[0])
    return remember(tag, changes) { VoicePackUi(tag, VoicePacks.state(tag)) }
}

/**
 * The download, drawn as a ring that closes around a round button. It comes in from outside, fills, and once the voice
 * is here it opens outwards and is gone. Everything moves in the draw phase.
 */
@Composable
fun Modifier.packRing(state: PackState, color: Color, gap: Dp = 2.dp, width: Dp = 2.5.dp): Modifier {
    val downloading = state is PackState.Downloading
    val there = animateFloatAsState(if (downloading) 1f else 0f, if (downloading) Motion.Card else tween(520, easing = Motion.EaseOut), label = "ringThere")
    val filled = animateFloatAsState(
        when (state) {
            is PackState.Downloading -> state.progress.coerceAtLeast(0.03f)
            PackState.Ready -> 1f
            else -> 0f
        },
        tween(if (downloading) 420 else 160, easing = Motion.EaseOut),
        label = "ringFilled",
    )
    return drawBehind {
        val v = there.value.coerceIn(0f, 1f)
        if (v < 0.01f) return@drawBehind
        val r = size.minDimension / 2 + gap.toPx() + (1f - v) * 9.dp.toPx()
        val stroke = Stroke(width.toPx(), cap = StrokeCap.Round)
        drawCircle(color.copy(alpha = color.alpha * 0.22f * v), r, style = stroke)
        drawArc(
            color.copy(alpha = color.alpha * v), -90f, 360f * filled.value, useCenter = false,
            topLeft = Offset(center.x - r, center.y - r), size = Size(2 * r, 2 * r), style = stroke,
        )
    }
}

/**
 * A small mic button that offers the better voice in its own place. The first tap opens it into a pill with the size
 * and Get; × means not now, and listens right away. While the voice downloads a ring fills around the button, which
 * goes on working with the phone's own recognizer. [button] gets what to call on a tap, with how to start listening.
 */
@Composable
fun VoicePackButton(modifier: Modifier = Modifier, button: @Composable (tap: (speak: () -> Unit) -> Unit) -> Unit) {
    val pack = rememberVoicePack()
    val haptics = LocalHapticFeedback.current
    var speakAfter by remember { mutableStateOf<(() -> Unit)?>(null) }
    val open = speakAfter != null && pack.offers
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        delay(OFFER_MS)
        speakAfter = null
    }
    AnimatedContent(
        targetState = open,
        modifier = modifier,
        transitionSpec = {
            (fadeIn(Motion.fade()) + scaleIn(Motion.Card, initialScale = 0.8f)) togetherWith
                (fadeOut(Motion.fadeOut()) + scaleOut(Motion.Page, targetScale = 0.8f)) using
                SizeTransform(clip = false) { _, _ -> Motion.card(IntSize.VisibilityThreshold) }
        },
        contentAlignment = Alignment.CenterEnd,
        label = "voicePack",
    ) { offering ->
        if (offering) {
            Offer(
                pack,
                onGet = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    speakAfter = null
                    pack.get()
                },
                onNotNow = {
                    val speak = speakAfter
                    speakAfter = null
                    VoicePacks.decline()
                    speak?.invoke()
                },
            )
        } else {
            Box(Modifier.packRing(pack.state, pu.accent, gap = 0.dp), contentAlignment = Alignment.Center) {
                button { speak -> if (pack.offers) speakAfter = speak else speak() }
            }
        }
    }
}

@Composable
private fun Offer(pack: VoicePackUi, onGet: () -> Unit, onNotNow: () -> Unit) {
    val c = pu
    Row(
        Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(c.sunken).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(tr("Clearer voice", "더 또렷한 음성 인식"), fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = c.text, maxLines = 1, softWrap = false)
            Text(tr("${VoicePacks.megabytes(pack.tag)} MB, once", "${VoicePacks.megabytes(pack.tag)}MB, 한 번만"), fontSize = 11.5.sp, lineHeight = 14.sp, color = c.textSub, maxLines = 1, softWrap = false)
        }
        Box(
            Modifier.padding(start = 10.dp).height(32.dp).clip(RoundedCornerShape(16.dp)).background(c.accent)
                .clickable(role = Role.Button, onClick = onGet).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (pack.state == PackState.Failed) tr("Go on", "이어받기") else tr("Get", "받기"), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onNotNow)
                .semantics { contentDescription = tr("Not now", "나중에") },
            contentAlignment = Alignment.Center,
        ) { Icon(PuIcons.Close, null, tint = c.textSub, modifier = Modifier.size(16.dp)) }
    }
}

/** An offer nobody answers folds back into the button. */
private const val OFFER_MS = 12_000L

/** Settings "Clearer voice": on downloads the voice for the language chosen, off gives its space back. */
@Composable
fun VoicePackSetting(row: @Composable (title: String, sub: String, on: Boolean, change: (Boolean) -> Unit) -> Unit) {
    val pack = rememberVoicePack()
    val size = "${VoicePacks.megabytes(pack.tag)} MB"
    val sub = when (pack.state) {
        PackState.Unsupported -> return
        is PackState.Missing -> tr("Understands you better, and your voice stays on this phone. Downloads $size.", "더 잘 알아듣고, 음성이 이 폰을 떠나지 않아요. ${size}를 받아요.")
        is PackState.Downloading -> tr("Downloading, ${pack.percent}", "받는 중, ${pack.percent}")
        PackState.Failed -> tr("The download stopped. Switch it on to go on.", "다운로드가 멈췄어요. 켜면 이어서 받아요.")
        PackState.Ready -> tr("Understands you better, and your voice stays on this phone.", "더 잘 알아듣고, 음성이 이 폰을 떠나지 않아요.")
    }
    row(tr("Clearer voice", "더 또렷한 음성 인식"), sub, pack.state == PackState.Ready || pack.state is PackState.Downloading) { on ->
        if (on) pack.get() else VoicePacks.remove(pack.tag)
    }
}
