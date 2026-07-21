package com.getquick.posnative.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// ----- Brand palette (matches admin web) -----
val Ink         = Color(0xFF0B1F3A)
val Ink2        = Color(0xFF1E293B)
val Ink3        = Color(0xFF334155)
val Mute        = Color(0xFF64748B)
val Mute2       = Color(0xFF94A3B8)
val Paper       = Color(0xFFEEF2F7)
val Paper2      = Color(0xFFF8FAFC)
val PaperSurf   = Color(0xFFFFFFFF)
val Primary     = Color(0xFF1D4ED8)
val Primary2    = Color(0xFF2563EB)
val PrimaryTint = Color(0xFFDBEAFE)
val PrimaryWash = Color(0xFFEFF6FF)
val Accent      = Color(0xFF0891B2)
// Semantic colors — darkened to the -700/-800 shades so they meet WCAG AA (4.5:1) both as text on
// light surfaces AND as fills under white text (their previous -600 shades were ~3–4:1). Matches admin.
val Good        = Color(0xFF047857)   // emerald-700
val Bad         = Color(0xFFB91C1C)   // red-700
val Warn        = Color(0xFF92400E)   // amber-800 (also passes on the amber offline-banner wash)

private val LightColors = lightColorScheme(
    primary           = Primary,
    onPrimary         = Color.White,
    primaryContainer  = PrimaryTint,
    onPrimaryContainer= Ink,
    secondary         = Accent,
    onSecondary       = Color.White,
    background        = Paper,
    onBackground      = Ink,
    surface           = PaperSurf,
    onSurface         = Ink,
    surfaceVariant    = Paper2,
    onSurfaceVariant  = Ink3,
    outline           = Color(0xFF94A3B8),
    error             = Bad,
    onError           = Color.White,
)

private val DarkColors = darkColorScheme(
    primary    = Color(0xFF60A5FA),
    onPrimary  = Color(0xFF0B1F3A),
    secondary  = Color(0xFF22D3EE),
    background = Color(0xFF0B1F3A),
    onBackground = Color(0xFFE2E8F0),
    surface    = Color(0xFF1E293B),
    onSurface  = Color(0xFFE2E8F0),
)

val Typo = Typography(
    displayLarge   = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,    fontSize = 44.sp, letterSpacing = (-0.6).sp),
    displayMedium  = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,    fontSize = 36.sp, letterSpacing = (-0.5).sp),
    displaySmall   = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,    fontSize = 28.sp, letterSpacing = (-0.4).sp),
    headlineLarge  = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,fontSize = 24.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,fontSize = 20.sp),
    titleLarge     = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,fontSize = 18.sp, letterSpacing = (-0.2).sp),
    titleMedium    = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,  fontSize = 16.sp),
    bodyLarge      = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,  fontSize = 15.sp),
    bodyMedium     = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,  fontSize = 14.sp),
    labelLarge     = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold,fontSize = 13.sp, letterSpacing = 0.4.sp),
    labelMedium    = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,  fontSize = 12.sp, letterSpacing = 0.6.sp),
    labelSmall     = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,  fontSize = 11.sp, letterSpacing = 0.8.sp),
)

@Composable
fun GetQuickTheme(
    darkTheme: Boolean = false,                  // default light; POS readability matters more
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        darkTheme -> DarkColors
        else      -> LightColors
    }

    MaterialTheme(
        colorScheme = colors,
        typography  = Typo,
        content     = content,
    )
}
