package com.phoneuse.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.phoneuse.app.ThemeMode

/** Design tokens for the light and dark themes. */
@Immutable
data class PuColors(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val line: Color,
    val lineSoft: Color,
    val inputBorder: Color,
    val text: Color,
    val textSub: Color,
    /** Secondary body text (step lines, card bodies). */
    val text2: Color,
    val bubble: Color,
    /** Fill of primary buttons, send/stop and switches: the text colour. */
    val primary: Color,
    val onPrimary: Color,
    val accent: Color,
    val accentText: Color,
    val accentSoft: Color,
    val accentBorder: Color,
    val danger: Color,
    val dangerSoft: Color,
    val dangerBorder: Color,
    val money: Color,
    val moneySoft: Color,
    val moneyBorder: Color,
    val secure: Color,
    val secureSoft: Color,
    val secureBorder: Color,
    val success: Color,
    /** Sunken boxes inside cards (file lists, quoted content). */
    val sunken: Color,
    val chip: Color,
    val segmentBg: Color,
    val segmentOn: Color,
    val switchOff: Color,
    val radioOff: Color,
    val scrim: Color,
    val glow: Color,
    val agentDot: Color,
    val liveBg: Color,
    val liveBorder: Color,
    val liveText: Color,
    /** Memory purple: used-memory chips, the "기억했어요" line. */
    val memory: Color,
    val memorySoft: Color,
    val memoryText: Color,
    /** Background of a memory the app is not sure about ("맞나요?"). */
    val guessBg: Color,
)

val LightPu = PuColors(
    dark = false,
    bg = Color(0xFFF5F5F7),
    surface = Color(0xFFFFFFFF),
    line = Color(0xFFE6E6E8),
    lineSoft = Color(0xFFEFEFF1),
    inputBorder = Color(0xFFDCDCE0),
    text = Color(0xFF101014),
    textSub = Color(0xFF6E6E73),
    text2 = Color(0xFF3A3A3F),
    bubble = Color(0xFFE9F1FF),
    primary = Color(0xFF101014),
    onPrimary = Color(0xFFFFFFFF),
    accent = Color(0xFF347AFF),
    accentText = Color(0xFF1967D2),
    accentSoft = Color(0xFFEAF2FF),
    accentBorder = Color(0xFFC9DCFF),
    danger = Color(0xFFD0333A),
    dangerSoft = Color(0xFFFFEEEF),
    dangerBorder = Color(0xFFFFCDD0),
    money = Color(0xFFD9590A),
    moneySoft = Color(0xFFFFF0E2),
    moneyBorder = Color(0xFFFFD8B8),
    secure = Color(0xFF101014),
    secureSoft = Color(0xFFF0F0F2),
    secureBorder = Color(0xFFE6E6E8),
    success = Color(0xFF17A864),
    sunken = Color(0xFFF0F0F2),
    chip = Color(0xFFF0F0F2),
    segmentBg = Color(0xFFEDEDF0),
    segmentOn = Color(0xFFFFFFFF),
    switchOff = Color(0xFFD1D1D6),
    radioOff = Color(0xFFA1A1A6),
    scrim = Color(0x5214161A),
    glow = Color(0xFF347AFF),
    agentDot = Color(0xFF347AFF),
    liveBg = Color(0xFFEAF2FF),
    liveBorder = Color(0xFFC9DCFF),
    liveText = Color(0xFF1967D2),
    memory = Color(0xFF8B5CF6),
    memorySoft = Color(0xFFF2EDFF),
    memoryText = Color(0xFF4C2DB8),
    guessBg = Color(0xFFF5F8FF),
)

val DarkPu = PuColors(
    dark = true,
    bg = Color(0xFF101014),
    surface = Color(0xFF1A1A1E),
    line = Color(0xFF262626),
    lineSoft = Color(0xFF202024),
    inputBorder = Color(0xFF303034),
    text = Color(0xFFE6E6E6),
    textSub = Color(0xFFA1A1A6),
    text2 = Color(0xFFCDCDD2),
    bubble = Color(0xFF1C2A44),
    primary = Color(0xFFFFFFFF),
    onPrimary = Color(0xFF000000),
    accent = Color(0xFF408BFF),
    accentText = Color(0xFF67B3FF),
    accentSoft = Color(0xFF14223A),
    accentBorder = Color(0xFF1F3A66),
    danger = Color(0xFFFF7A80),
    dangerSoft = Color(0xFF3A1C22),
    dangerBorder = Color(0xFF5E2A32),
    money = Color(0xFFFFB27A),
    moneySoft = Color(0xFF3A2518),
    moneyBorder = Color(0xFF5C3A22),
    secure = Color(0xFFE6E6E6),
    secureSoft = Color(0xFF202024),
    secureBorder = Color(0xFF262626),
    success = Color(0xFF4AD98E),
    sunken = Color(0xFF202024),
    chip = Color(0xFF262626),
    segmentBg = Color(0xFF202024),
    segmentOn = Color(0xFF303034),
    switchOff = Color(0xFF3A3A3F),
    radioOff = Color(0xFF6E6E73),
    scrim = Color(0x8C000000),
    glow = Color(0xFF408BFF),
    agentDot = Color(0xFF408BFF),
    liveBg = Color(0xFF14223A),
    liveBorder = Color(0xFF1F3A66),
    liveText = Color(0xFF67B3FF),
    memory = Color(0xFFB9A3FF),
    memorySoft = Color(0xFF2A2440),
    memoryText = Color(0xFFE4DBFF),
    guessBg = Color(0xFF1A2030),
)

val LocalPu = staticCompositionLocalOf { LightPu }

/** Shorthand for the current palette. */
val pu: PuColors
    @Composable get() = LocalPu.current

/**
 * The phone's own typeface for everything: there from the first frame, in every weight and script, on any phone. (A
 * downloaded font arrived late and without its bold weights, so headlines changed under the reader and went thin.)
 */
val AppFont: FontFamily = FontFamily.Default

/** Code and keys, where every letter counts. */
val CodeFont: FontFamily = FontFamily.Monospace

/** A big friendly headline: "Hey! What should I do?" */
val DisplayStyle = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)

/** Figures of one width, for times, distances and counts: they don't jump while they change. */
val MonoStyle = TextStyle(fontFamily = AppFont, fontFeatureSettings = "tnum")

private val BaseText = TextStyle(fontFamily = AppFont, fontSize = 15.sp, lineHeight = 24.sp)

private val PuTypography = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.copy(fontFamily = AppFont, fontWeight = FontWeight.ExtraBold),
        displayMedium = t.displayMedium.copy(fontFamily = AppFont, fontWeight = FontWeight.ExtraBold),
        displaySmall = t.displaySmall.copy(fontFamily = AppFont, fontWeight = FontWeight.ExtraBold),
        headlineLarge = t.headlineLarge.copy(fontFamily = AppFont, fontWeight = FontWeight.ExtraBold),
        headlineMedium = t.headlineMedium.copy(fontFamily = AppFont, fontWeight = FontWeight.ExtraBold),
        headlineSmall = t.headlineSmall.copy(fontFamily = AppFont, fontWeight = FontWeight.ExtraBold),
        titleLarge = t.titleLarge.copy(fontFamily = AppFont, fontWeight = FontWeight.ExtraBold),
        titleMedium = t.titleMedium.copy(fontFamily = AppFont),
        titleSmall = t.titleSmall.copy(fontFamily = AppFont),
        bodyLarge = BaseText,
        bodyMedium = BaseText,
        bodySmall = t.bodySmall.copy(fontFamily = AppFont),
        labelLarge = t.labelLarge.copy(fontFamily = AppFont),
        labelMedium = t.labelMedium.copy(fontFamily = AppFont),
        labelSmall = t.labelSmall.copy(fontFamily = AppFont),
    )
}

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** [fontScale]: Settings "글자 크기", on top of the system font size. */
@Composable
fun PhoneUseTheme(dark: Boolean, fontScale: Float = 1f, content: @Composable () -> Unit) {
    val c = if (dark) DarkPu else LightPu
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.primary, onPrimary = c.onPrimary, background = c.bg, onBackground = c.text,
            surface = c.surface, onSurface = c.text, onSurfaceVariant = c.textSub, outline = c.inputBorder,
            outlineVariant = c.line, error = c.danger, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
            surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface, scrim = Color.Black,
        )
    } else {
        lightColorScheme(
            primary = c.primary, onPrimary = c.onPrimary, background = c.bg, onBackground = c.text,
            surface = c.surface, onSurface = c.text, onSurfaceVariant = c.textSub, outline = c.inputBorder,
            outlineVariant = c.line, error = c.danger, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
            surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface, scrim = Color.Black,
        )
    }
    val selection = TextSelectionColors(handleColor = c.accent, backgroundColor = c.accent.copy(alpha = 0.3f))
    MaterialTheme(colorScheme = scheme, typography = PuTypography) {
        CompositionLocalProvider(
            LocalPu provides c,
            androidx.compose.foundation.text.selection.LocalTextSelectionColors provides selection,
        ) {
            if (fontScale == 1f) {
                content()
            } else {
                val d = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * fontScale), content = content)
            }
        }
    }
}
