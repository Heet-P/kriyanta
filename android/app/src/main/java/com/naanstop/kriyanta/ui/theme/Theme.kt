package com.naanstop.kriyanta.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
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
 * World: Indian Railways station signage. Coach-navy stage, station-board yellow as the one accent
 * (always lettered in ink), signal aspects (green / amber / red) for state. Devanagari sits above English.
 */
object K {
    val Navy950 = Color(0xFF0B1830)
    val Navy900 = Color(0xFF0E1F3A)
    val Navy850 = Color(0xFF112546)
    val Navy800 = Color(0xFF152C52)
    val Navy750 = Color(0xFF1A345F)
    val Navy700 = Color(0xFF213F70)
    val Navy600 = Color(0xFF2E5088)
    val Navy400 = Color(0xFF6F88B3)
    val Navy300 = Color(0xFF9DB0D0)
    val Navy200 = Color(0xFFC5D2E6)
    val Navy100 = Color(0xFFE4EAF4)

    val Yellow = Color(0xFFF5C518)
    val YellowHi = Color(0xFFFFD43A)
    val YellowLo = Color(0xFFD9A900)
    val YellowWash = Color(0xFFFFF4C7)
    val Ink = Color(0xFF111418)

    val Paper = Color(0xFFF3F5F8)
    val Card = Color(0xFFFFFFFF)
    val Text = Color(0xFF16202E)
    val Text2 = Color(0xFF4B5768)

    val Go = Color(0xFF12945A)
    val GoHi = Color(0xFF34C47F)
    val GoWash = Color(0xFFE2F5EA)
    val Stop = Color(0xFFD93A2F)
    val StopHi = Color(0xFFFF5A4C)
    val Slate = Color(0xFF61759A)
    val Amber = Color(0xFFFFB020)

    val OnNavy = Color(0xFFEEF2F8)
}

val Mukta = FontFamily(
    Font(R.font.mukta_regular, FontWeight.Normal),
    Font(R.font.mukta_medium, FontWeight.Medium),
    Font(R.font.mukta_semibold, FontWeight.SemiBold),
    Font(R.font.mukta_bold, FontWeight.Bold),
    Font(R.font.mukta_extrabold, FontWeight.ExtraBold),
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

val KTypography = Typography(
    displayLarge = m(52, 56, FontWeight.ExtraBold, -0.02),
    displayMedium = m(44, 48, FontWeight.ExtraBold, -0.02),
    displaySmall = m(36, 40, FontWeight.ExtraBold, -0.015),
    headlineLarge = m(30, 36, FontWeight.ExtraBold, -0.01),
    headlineMedium = m(26, 32, FontWeight.ExtraBold, -0.01),
    headlineSmall = m(22, 28, FontWeight.Bold),
    titleLarge = m(20, 26, FontWeight.Bold),
    titleMedium = m(17, 22, FontWeight.SemiBold),
    titleSmall = m(15, 20, FontWeight.SemiBold),
    bodyLarge = m(17, 25, FontWeight.Normal),
    bodyMedium = m(15, 22, FontWeight.Normal),
    bodySmall = m(13, 18, FontWeight.Normal),
    labelLarge = m(15, 20, FontWeight.SemiBold),
    labelMedium = m(13, 16, FontWeight.SemiBold),
    labelSmall = m(11, 14, FontWeight.SemiBold, 0.02),
)

/** Devanagari kicker set above an English title, like a station board. */
val DevKicker = TextStyle(fontFamily = Mukta, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, lineHeightStyle = trim)
val MonoSmall = TextStyle(fontFamily = Mono, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
val MonoBody = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)

private val scheme = darkColorScheme(
    primary = K.Yellow,
    onPrimary = K.Ink,
    primaryContainer = K.Navy700,
    onPrimaryContainer = K.YellowHi,
    inversePrimary = K.YellowLo,
    secondary = K.Navy200,
    onSecondary = K.Navy950,
    secondaryContainer = K.Navy700,
    onSecondaryContainer = K.OnNavy,
    tertiary = K.GoHi,
    onTertiary = K.Ink,
    tertiaryContainer = Color(0xFF0F3B2C),
    onTertiaryContainer = Color(0xFFB9F0D2),
    background = K.Navy950,
    onBackground = K.OnNavy,
    surface = K.Navy950,
    onSurface = K.OnNavy,
    surfaceVariant = K.Navy800,
    onSurfaceVariant = K.Navy300,
    surfaceTint = K.Yellow,
    inverseSurface = K.Navy100,
    inverseOnSurface = K.Navy950,
    error = K.StopHi,
    onError = K.Ink,
    errorContainer = Color(0xFF4A1512),
    onErrorContainer = Color(0xFFFFDAD5),
    outline = K.Navy600,
    outlineVariant = K.Navy750,
    scrim = Color(0xFF02060F),
    surfaceBright = K.Navy750,
    surfaceDim = K.Navy950,
    surfaceContainerLowest = Color(0xFF081226),
    surfaceContainerLow = K.Navy900,
    surfaceContainer = K.Navy850,
    surfaceContainerHigh = K.Navy800,
    surfaceContainerHighest = K.Navy750,
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun KriyantaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = KTypography, shapes = shapes, content = content)
}
