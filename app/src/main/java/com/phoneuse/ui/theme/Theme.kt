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
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.phoneuse.R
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
    /** A sheet of glass on the sky ([pane]): its tint from top to bottom, and the light along its edge. */
    val paneTop: Color,
    val paneBottom: Color,
    val paneRim: Color,
    val paneEdge: Color,
)

val LightPu = PuColors(
    dark = false,
    bg = Color(0xFFEFF4FE),
    surface = Color(0xFFFFFFFF),
    line = Color(0xFFDCE5F5),
    lineSoft = Color(0xFFE8EEFA),
    inputBorder = Color(0xFFCAD6EB),
    text = Color(0xFF0D1220),
    textSub = Color(0xFF4B5468),
    text2 = Color(0xFF2E374C),
    bubble = Color(0xFFDCE8FF),
    primary = Color(0xFF0D1220),
    onPrimary = Color(0xFFFFFFFF),
    accent = Color(0xFF2C6BF2),
    accentText = Color(0xFF2259D6),
    accentSoft = Color(0xFFE2ECFF),
    accentBorder = Color(0xFFC2D5FF),
    danger = Color(0xFFD0333A),
    dangerSoft = Color(0xFFFFEEEF),
    dangerBorder = Color(0xFFFFCDD0),
    money = Color(0xFFD9590A),
    moneySoft = Color(0xFFFFF0E2),
    moneyBorder = Color(0xFFFFD8B8),
    secure = Color(0xFF0D1220),
    secureSoft = Color(0xFFE8EEFA),
    secureBorder = Color(0xFFDCE5F5),
    success = Color(0xFF17A864),
    sunken = Color(0xFFE9F0FC),
    chip = Color(0xFFE4ECFA),
    segmentBg = Color(0xFFDFE8F7),
    segmentOn = Color(0xFFFFFFFF),
    switchOff = Color(0xFF9CA7BC),
    radioOff = Color(0xFF8E99AF),
    scrim = Color(0x660A1540),
    glow = Color(0xFF2C6BF2),
    agentDot = Color(0xFF2C6BF2),
    liveBg = Color(0xFFE2ECFF),
    liveBorder = Color(0xFFC2D5FF),
    liveText = Color(0xFF2259D6),
    memory = Color(0xFF8B5CF6),
    memorySoft = Color(0xFFF2EDFF),
    memoryText = Color(0xFF4C2DB8),
    guessBg = Color(0xFFF3F7FF),
    paneTop = Color(0xE0FFFFFF),
    paneBottom = Color(0xB8F1F6FF),
    paneRim = Color(0xF2FFFFFF),
    paneEdge = Color(0x8CFFFFFF),
)

val DarkPu = PuColors(
    dark = true,
    bg = Color(0xFF0D1540),
    surface = Color(0xFF1B2860),
    line = Color(0xFF2C3B78),
    lineSoft = Color(0xFF24326C),
    inputBorder = Color(0xFF40529A),
    text = Color(0xFFF3F6FF),
    textSub = Color(0xFFBAC6E8),
    text2 = Color(0xFFD6DEF6),
    bubble = Color(0xFF2C4AA6),
    primary = Color(0xFFFFFFFF),
    onPrimary = Color(0xFF0D1220),
    accent = Color(0xFF5089FF),
    accentText = Color(0xFFA9C6FF),
    accentSoft = Color(0xFF263C82),
    accentBorder = Color(0xFF3F5CB4),
    danger = Color(0xFFFF9AA0),
    dangerSoft = Color(0xFF43264F),
    dangerBorder = Color(0xFF71406C),
    money = Color(0xFFFFB27A),
    moneySoft = Color(0xFF43304A),
    moneyBorder = Color(0xFF6E4F55),
    secure = Color(0xFFF3F6FF),
    secureSoft = Color(0xFF24326C),
    secureBorder = Color(0xFF2C3B78),
    success = Color(0xFF63E2A4),
    sunken = Color(0xFF152054),
    chip = Color(0xFF2A3A7A),
    segmentBg = Color(0xFF152054),
    segmentOn = Color(0xFF384C9A),
    switchOff = Color(0xFF6E7CA8),
    radioOff = Color(0xFF8492C0),
    scrim = Color(0x99040A26),
    glow = Color(0xFF5089FF),
    agentDot = Color(0xFF6E9DFF),
    liveBg = Color(0xFF263C82),
    liveBorder = Color(0xFF3F5CB4),
    liveText = Color(0xFFA9C6FF),
    memory = Color(0xFFC4B2FF),
    memorySoft = Color(0xFF352F78),
    memoryText = Color(0xFFE4DBFF),
    guessBg = Color(0xFF1F2D6A),
    paneTop = Color(0xD1344A9E),
    paneBottom = Color(0xDB1C2A6C),
    paneRim = Color(0x4DFFFFFF),
    paneEdge = Color(0x1FFFFFFF),
)

val LocalPu = staticCompositionLocalOf { LightPu }

/** Shorthand for the current palette. */
val pu: PuColors
    @Composable get() = LocalPu.current

/**
 * Rethink Sans (SIL Open Font License 1.1, res/raw/rethink_sans_license.txt), one file for every weight. It is part of
 * the app, so it is there from the first frame. It has the Latin letters, Vietnamese included; what it lacks (Korean,
 * Arabic, Telugu, the rupee sign) Android takes from the phone's own typeface, letter by letter.
 */
val AppFont: FontFamily = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
        Font(R.font.rethink_sans, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

/** Code and keys, where every letter counts. */
val CodeFont: FontFamily = FontFamily.Monospace

/** A big friendly headline: "Hey! What should I do?" */
val DisplayStyle = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.Medium, letterSpacing = (-0.028).em, lineBreak = LineBreak.Heading)

/** A line or two under a heading: broken evenly, so no word is left alone on the last line. */
val UnderStyle = TextStyle(fontFamily = AppFont, lineBreak = LineBreak.Heading)

/** Figures of one width, for times, distances and counts: they don't jump while they change. */
val MonoStyle = TextStyle(fontFamily = AppFont, fontFeatureSettings = "tnum")

private val BaseText = TextStyle(fontFamily = AppFont, fontSize = 15.sp, lineHeight = 24.sp)

private val PuTypography = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.copy(fontFamily = AppFont, fontWeight = FontWeight.SemiBold),
        displayMedium = t.displayMedium.copy(fontFamily = AppFont, fontWeight = FontWeight.SemiBold),
        displaySmall = t.displaySmall.copy(fontFamily = AppFont, fontWeight = FontWeight.SemiBold),
        headlineLarge = t.headlineLarge.copy(fontFamily = AppFont, fontWeight = FontWeight.SemiBold),
        headlineMedium = t.headlineMedium.copy(fontFamily = AppFont, fontWeight = FontWeight.SemiBold),
        headlineSmall = t.headlineSmall.copy(fontFamily = AppFont, fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontFamily = AppFont, fontWeight = FontWeight.SemiBold),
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
