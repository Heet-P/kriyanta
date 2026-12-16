package com.naanstop.kriyanta.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.naanstop.kriyanta.R

/*
 * Kriyanta "shopfront" system, after the team's style reference and robot mascot sheets.
 * A warm cream counter, royal-blue ink for the one thing to press, orange and yellow blobs
 * as decoration only (never text), and the robot showing what the engine is doing.
 *
 * Contrast on Cream #FDF3EC (WCAG, computed):
 *   Ink #12163A 16.0:1 · Ink2 #565A73 6.2:1 · Royal #1E2BE0 7.8:1 · GoText #146F33 5.7:1
 *   StopText #B8291F 5.7:1 · white on Royal 8.5:1; status text on its pastel pill ≥ 4.8:1. Orange and Sun are decoration only.
 */
object K {
    // ---- New palette ----
    val Cream = Color(0xFFFDF3EC)
    val CreamDeep = Color(0xFFF8E9DD)
    val CardWhite = Color(0xFFFFFBF7)
    val Hairline = Color(0xFFEEDFD3)
    val InkC = Color(0xFF12163A)
    val Ink2 = Color(0xFF565A73)
    val Ink3 = Color(0xFF8A8597)
    val Royal = Color(0xFF1E2BE0)
    val RoyalDeep = Color(0xFF1520B0)
    val Midnight = Color(0xFF1A1E6A)
    val Orange = Color(0xFFFF6E3A)
    val Sun = Color(0xFFFFD362)
    val Lilac = Color(0xFFE3E1FC)
    val Peach = Color(0xFFFEE2D4)
    val Butter = Color(0xFFFBE6B5)
    val Mint = Color(0xFFDDF3CF)
    val Rose = Color(0xFFFDE1DE)
    val GoText = Color(0xFF146F33)
    val StopText = Color(0xFFB8291F)
    val WaitText = Color(0xFF8A5A00)

    // ---- Legacy names, remapped by role so every screen reads on the light ground ----
    val Navy950 = Cream            // page ground
    val Navy900 = CreamDeep        // slightly sunk ground
    val Navy850 = CardWhite        // card
    val Navy800 = Color(0xFFF6EBE2) // sunk chip / well
    val Navy750 = Hairline         // hairline border
    val Navy700 = Lilac            // tinted container
    val Navy600 = Color(0xFFCDBFB3) // strong outline
    val Navy400 = Ink3             // disabled, quiet icons
    val Navy300 = Ink2             // secondary text
    val Navy200 = Color(0xFF2A2E4F) // section labels
    val Navy100 = InkC             // high text

    val Yellow = Royal             // the accent: text, icons, fills
    val YellowHi = Color(0xFF3B47F0)
    val YellowLo = RoyalDeep
    val YellowWash = Lilac
    val Ink = Color(0xFFFFFFFF)    // content on the accent

    val Paper = Cream
    val Card = CardWhite
    val Text = InkC
    val Text2 = Ink2

    val Go = GoText
    val GoHi = GoText
    val GoWash = Mint
    val Stop = StopText
    val StopHi = StopText
    val Slate = Ink2
    val Amber = WaitText

    val OnNavy = InkC
}

val Mukta = FontFamily(
    Font(R.font.mukta_regular, FontWeight.Normal),
    Font(R.font.mukta_medium, FontWeight.Medium),
    Font(R.font.mukta_semibold, FontWeight.SemiBold),
    Font(R.font.mukta_bold, FontWeight.Bold),
    Font(R.font.mukta_extrabold, FontWeight.ExtraBold),
)

/** Display face: Fraunces with the SOFT axis at 100, instanced to static files (OFL). Headlines only. */
val Display = FontFamily(
    Font(R.font.fraunces_soft_semibold, FontWeight.SemiBold),
    Font(R.font.fraunces_soft_extrabold, FontWeight.ExtraBold),
    Font(R.font.fraunces_soft_extrabold, FontWeight.Bold),
)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val Mono = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.jetbrains_mono, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.jetbrains_mono, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

private val trim = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)

private fun m(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
    fontFamily = Mukta, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight,
    letterSpacing = tracking.em, lineHeightStyle = trim,
)

private fun d(size: Int, line: Int, weight: FontWeight = FontWeight.ExtraBold, tracking: Double = -0.015) = TextStyle(
    fontFamily = Display, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight,
    letterSpacing = tracking.em, lineHeightStyle = trim,
)

val KTypography = Typography(
    displayLarge = d(46, 50, tracking = -0.025),
    displayMedium = d(40, 44, tracking = -0.02),
    displaySmall = d(34, 38),
    headlineLarge = d(30, 35),
    headlineMedium = d(28, 32),
    headlineSmall = d(22, 27, FontWeight.SemiBold, -0.01),
    titleLarge = m(20, 26, FontWeight.Bold),
    titleMedium = m(17, 22, FontWeight.Bold),
    titleSmall = m(15, 20, FontWeight.SemiBold),
    bodyLarge = m(17, 25, FontWeight.Normal),
    bodyMedium = m(15, 22, FontWeight.Normal),
    bodySmall = m(13, 18, FontWeight.Normal),
    labelLarge = m(16, 20, FontWeight.Bold),
    labelMedium = m(13, 16, FontWeight.SemiBold),
    labelSmall = m(12, 14, FontWeight.SemiBold, 0.01),
)

/** Kept for source compatibility; Devanagari kickers are no longer shown in chrome. */
val DevKicker = TextStyle(fontFamily = Mukta, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, lineHeightStyle = trim)
val MonoSmall = TextStyle(fontFamily = Mono, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
val MonoBody = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)

private val scheme = lightColorScheme(
    primary = K.Royal,
    onPrimary = Color.White,
    primaryContainer = K.Lilac,
    onPrimaryContainer = K.Midnight,
    inversePrimary = Color(0xFFB9BEFF),
    secondary = K.Midnight,
    onSecondary = Color.White,
    secondaryContainer = K.Butter,
    onSecondaryContainer = K.InkC,
    tertiary = K.GoText,
    onTertiary = Color.White,
    tertiaryContainer = K.Mint,
    onTertiaryContainer = Color(0xFF0E4A22),
    background = K.Cream,
    onBackground = K.InkC,
    surface = K.Cream,
    onSurface = K.InkC,
    surfaceVariant = K.Navy800,
    onSurfaceVariant = K.Ink2,
    surfaceTint = Color.Transparent,
    inverseSurface = K.InkC,
    inverseOnSurface = K.Cream,
    error = K.StopText,
    onError = Color.White,
    errorContainer = K.Rose,
    onErrorContainer = Color(0xFF6B1410),
    outline = K.Navy600,
    outlineVariant = K.Hairline,
    scrim = Color(0xFF12163A),
    surfaceBright = K.CardWhite,
    surfaceDim = K.CreamDeep,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = K.CardWhite,
    surfaceContainer = K.CardWhite,
    surfaceContainerHigh = Color(0xFFFBF0E8),
    surfaceContainerHighest = K.Navy800,
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun KriyantaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = KTypography, shapes = shapes, content = content)
}
