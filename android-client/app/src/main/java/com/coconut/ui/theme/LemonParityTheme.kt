package com.coconut.ui.theme

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.coconut.R

// Lemon replaces Cherry's Newsreader (Serif) with Azeret Mono everywhere for technical/network identity.
val AzeretMono = FontFamily(
    Font(R.font.azeret_mono_regular, FontWeight.Normal),
    Font(R.font.azeret_mono_medium, FontWeight.Medium),
    Font(R.font.azeret_mono_semibold, FontWeight.SemiBold),
    Font(R.font.azeret_mono_bold, FontWeight.Bold)
)

val CherryHostGrotesk = FontFamily(
    Font(R.font.host_grotesk_regular, FontWeight.Normal),
    Font(R.font.host_grotesk_medium, FontWeight.Medium),
    Font(R.font.host_grotesk_semibold, FontWeight.SemiBold),
    Font(R.font.host_grotesk_bold, FontWeight.Bold)
)

// Locked top-bar "Lemon" wordmark (exact Cherry size/weight/tracking, Mono instead of Serif)
val LemonWordmarkStyle = TextStyle(
    fontFamily = AzeretMono,
    fontSize = 17.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = (-0.34).sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false)
)

val LemonPageTitleStyle = TextStyle(
    fontFamily = AzeretMono,
    fontSize = 26.sp,
    lineHeight = 30.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = (-0.7).sp
)

val LemonHeroStyle = TextStyle(
    fontFamily = AzeretMono,
    fontSize = 22.sp,
    lineHeight = 26.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = (-0.4).sp,
    fontFeatureSettings = "tnum"
)

object LemonParityShapes {
    val tag = RoundedCornerShape(6.dp)
    val tile = RoundedCornerShape(10.dp)
    val input = RoundedCornerShape(10.dp)
    val card = RoundedCornerShape(20.dp)
    val modal = RoundedCornerShape(28.dp)
    val pill = RoundedCornerShape(50)
}

@Immutable
data class LemonPalette(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHover: Color,
    val inputBg: Color,
    val border: Color,
    val borderStrong: Color,
    val cardRim: Color,
    val ambientShadow: Color,
    val spotShadow: Color,
    val iconButtonBg: Color,
    val chipSelectedBg: Color,
    val selectedChipRing: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentText: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val positive: Color,
    val positiveSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val info: Color,
    val infoSoft: Color,
    val monoPurple: Color,
    val monoPurpleSoft: Color
)

val LemonDarkPalette = LemonPalette(
    isDark = true,
    bg = Color(0xFF121211),
    surface = Color(0xFF1C1C1A),
    surfaceElevated = Color(0xFF232320),
    surfaceHover = Color(0xFF232320),
    inputBg = Color(0xFF181816),
    border = Color(0x0FFFFFFF),
    borderStrong = Color(0x26F4F3EF),
    cardRim = Color(0x0FFFFFFF),
    ambientShadow = Color(0x40000000),
    spotShadow = Color(0x4D000000),
    iconButtonBg = Color(0xFF262624),
    chipSelectedBg = Color(0xFF2A2A26),
    selectedChipRing = Color(0xFFF4F3EF),
    textPrimary = Color(0xFFF4F3EF),
    textSecondary = Color(0xFFB3B0A8),
    textMuted = Color(0xFF8C8980),
    accent = Color(0xFFFBDB7B),
    accentText = Color(0xFFFBDB7B),
    accentSoft = Color(0x24FBDB7B),
    onAccent = Color(0xFF171715),
    positive = Color(0xFF4ADE80),
    positiveSoft = Color(0x244ADE80),
    warning = Color(0xFFFACC15),
    warningSoft = Color(0x24FACC15),
    danger = Color(0xFFFF5252),
    dangerSoft = Color(0x24FF5252),
    info = Color(0xFF60A5FA),
    infoSoft = Color(0x1F60A5FA),
    monoPurple = Color(0xFFC084FC),
    monoPurpleSoft = Color(0x24C084FC)
)

val LemonLightPalette = LemonPalette(
    isDark = false,
    bg = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFF7F7F7),
    surfaceHover = Color(0xFFEEEEEE),
    inputBg = Color(0xFFF7F7F7),
    border = Color(0x0F000000),
    borderStrong = Color(0x24171715),
    cardRim = Color(0x0A000000),
    ambientShadow = Color(0x12000000),
    spotShadow = Color(0x17000000),
    iconButtonBg = Color(0xFFF2F2F2),
    chipSelectedBg = Color(0xFFF2F2F2),
    selectedChipRing = Color(0xFF222222),
    textPrimary = Color(0xFF171715),
    textSecondary = Color(0xFF55534D),
    textMuted = Color(0xFF6D6A63),
    accent = Color(0xFFFACC15),
    accentText = Color(0xFF8A6200),
    accentSoft = Color(0x2EEAB308),
    onAccent = Color(0xFF171715),
    positive = Color(0xFF16A34A),
    positiveSoft = Color(0x2422C55E),
    warning = Color(0xFFCA8A04),
    warningSoft = Color(0x26EAB308),
    danger = Color(0xFFDC2626),
    dangerSoft = Color(0x1ADC2626),
    info = Color(0xFF2563EB),
    infoSoft = Color(0x1A2563EB),
    monoPurple = Color(0xFF9333EA),
    monoPurpleSoft = Color(0x1E9333EA)
)

val LocalLemonPalette = staticCompositionLocalOf { LemonDarkPalette }

@Composable
fun LemonParityTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) LemonDarkPalette else LemonLightPalette
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    CompositionLocalProvider(LocalLemonPalette provides palette) {
        content()
    }
}

fun Modifier.lemonCard(p: LemonPalette, shape: Shape = LemonParityShapes.card): Modifier = this
    .shadow(
        elevation = if (p.isDark) 0.dp else 4.dp,
        shape = shape,
        ambientColor = p.ambientShadow,
        spotColor = p.spotShadow,
        clip = false
    )
    .background(p.surface, shape)
    .border(if (p.isDark) 1.dp else 0.5.dp, p.cardRim, shape)
