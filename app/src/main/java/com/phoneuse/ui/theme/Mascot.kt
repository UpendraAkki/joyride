package com.phoneuse.ui.theme

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty

/**
 * DoThis bot's animated mascot. The motion is Gemini-made Lottie (design/lottie, res/raw/mascot_*.json): smooth 60 fps
 * vector frames with eased squash, stretch and overlap, the same in light and dark. A mood without its animation yet
 * falls back to the drawn [Toon].
 */
enum class MascotClip(val raw: String) {
    HELLO("mascot_hello"),
    FLY_IN("mascot_flyin"),
    THINKING("mascot_think"),
    WORKING("mascot_work"),
    ASK("mascot_ask"),
    YAY("mascot_yay"),
    SLEEPY("mascot_sleep"),
    TAP("mascot_tap"),
}

fun Mood.clip(): MascotClip = when (this) {
    Mood.HELLO -> MascotClip.HELLO
    Mood.THINKING -> MascotClip.THINKING
    Mood.WORKING -> MascotClip.WORKING
    Mood.ASK -> MascotClip.ASK
    Mood.YAY -> MascotClip.YAY
    Mood.SLEEPY -> MascotClip.SLEEPY
}

// Looked up by name so a clip can be added without touching code; res/raw/keep.xml keeps them in release builds.
@SuppressLint("DiscouragedApi")
private fun rawId(context: Context, name: String): Int = context.resources.getIdentifier(name, "raw", context.packageName)

/** The raw resource of [clip], or 0 when it does not ship yet. */
@Composable
fun rawIdOf(clip: MascotClip): Int {
    val context = LocalContext.current
    return remember(clip) { rawId(context, clip.raw) }
}

/** True when the clip's animation ships with the app. */
@Composable
fun hasClip(clip: MascotClip): Boolean {
    val context = LocalContext.current
    return remember(clip) { rawId(context, clip.raw) != 0 }
}

/**
 * Plays [clip]: looping, or once (then holds the last frame and calls [onEnd]). In dark theme the ground shadow turns
 * black so it still reads; the glow behind the character is part of the animation.
 */
@Composable
fun Mascot(
    clip: MascotClip,
    modifier: Modifier = Modifier,
    loop: Boolean = true,
    playing: Boolean = true,
    label: String? = null,
    onEnd: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val id = remember(clip) { rawId(context, clip.raw) }
    val semantics = label?.let { Modifier.semantics { contentDescription = it } } ?: Modifier
    if (id == 0) return
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(id))
    val progress by animateLottieCompositionAsState(
        composition,
        isPlaying = playing,
        iterations = if (loop) LottieConstants.IterateForever else 1,
    )
    if (!loop && onEnd != null && composition != null && progress >= 1f) {
        androidx.compose.runtime.LaunchedEffect(Unit) { onEnd() }
    }
    val dark = pu.dark
    val shadow = if (dark) android.graphics.Color.BLACK else ToonInk.toArgb()
    val props = rememberLottieDynamicProperties(
        rememberLottieDynamicProperty(LottieProperty.COLOR, shadow, "shadow", "**"),
    )
    LottieAnimation(
        composition,
        { progress },
        modifier.aspectRatio(1f).then(semantics),
        dynamicProperties = props,
        // Software-free, smooth on old phones: Lottie picks hardware where it can.
        clipToCompositionBounds = false,
    )
}

/**
 * The mascot in a mood, cross-fading when the mood changes. Uses the Gemini animation when it ships, else the drawn
 * Toon so nothing is ever blank.
 */
@Composable
fun MascotMood(mood: Mood, modifier: Modifier = Modifier, label: String? = null) {
    // One character everywhere: the cursor with eyes. Moods only change its eyes, eased, never a cut.
    EyeCursor(mood.eyes(), modifier, glow = pu.dark, label = label)
}

/** The eye expression for each mascot mood. */
fun Mood.eyes(): EyeMood = when (this) {
    Mood.HELLO -> EyeMood.IDLE
    Mood.THINKING -> EyeMood.THINK
    Mood.WORKING -> EyeMood.FOCUS
    Mood.ASK -> EyeMood.ASK
    Mood.YAY -> EyeMood.HAPPY
    Mood.SLEEPY -> EyeMood.SLEEPY
}
