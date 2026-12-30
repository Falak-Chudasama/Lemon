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

// Lemon replaces Cherry's Newsreader (Serif) with Azeret Mono strictly for brand/title/network identity.
// Because Azeret Mono glyphs are ~30% wider than Newsreader, display sizes are visually calibrated
// so titles, wordmarks, and counters sit with identical breathing room and never clip.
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

val LemonWordmarkStyle = TextStyle(
    fontFamily = AzeretMono,
    fontSize = 16.sp,
    lineHeight = 18.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = (-0.3).sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false)
)

val LemonPageTitleStyle = TextStyle(
    fontFamily = AzeretMono,
    fontSize = 24.sp,
    lineHeight = 30.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = (-0.6).sp
)

val LemonHeroStyle = TextStyle(
    fontFamily = AzeretMono,
    fontSize = 20.sp,
    lineHeight = 25.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = (-0.4).sp,
    fontFeatureSettings = "tnum"
)

object LemonParityShapes {
    val tag = RoundedCornerShape(6.dp)
    val iconWell = RoundedCornerShape(9.dp)
    val tile = RoundedCornerShape(10.dp)
    val input = RoundedCornerShape(10.dp)
    val card = RoundedCornerShape(20.dp)
    val topRow = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    val bottomRow = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
    val flatRow = RoundedCornerShape(0.dp)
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
    val controlSurface: Color,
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
    val telemetryEmerald: Color,
    val telemetryEmeraldBg: Color,
    val telemetryAmber: Color,
    val telemetryAmberBg: Color,
    val telemetryRose: Color,
    val telemetryRoseBg: Color,
    val focusPurple: Color,
    val focusPurpleSoft: Color
)

val LemonDarkPalette = LemonPalette(
    isDark = true,
    bg = Color(0xFF121211),
    surface = Color(0xFF1C1C1A),
    surfaceElevated = Color(0xFF232320),
    surfaceHover = Color(0xFF232320),
    inputBg = Color(0xFF181816),
    border = Color(0x0FFFFFFF),          // rgba(255,255,255,0.06)
    borderStrong = Color(0x26F4F3EF),    // rgba(244,243,239,0.15)
    cardRim = Color(0x0FFFFFFF),
    ambientShadow = Color(0x40000000),
    spotShadow = Color(0x4D000000),
    iconButtonBg = Color(0xFF262624),
    controlSurface = Color(0xFF262624),
    chipSelectedBg = Color(0xFF2A2A26),
    selectedChipRing = Color(0xFFF4F3EF),
    textPrimary = Color(0xFFF4F3EF),     // 16.88:1 on canvas
    textSecondary = Color(0xFFB3B0A8),   // 8.65:1 on canvas
    textMuted = Color(0xFF8C8980),       // 5.36:1 on canvas
    accent = Color(0xFFFBDB7B),          // Crisp Lemon Yellow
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
    telemetryEmerald = Color(0xFF34D399),
    telemetryEmeraldBg = Color(0x2234D399),
    telemetryAmber = Color(0xFFFACC15),
    telemetryAmberBg = Color(0x24FACC15),
    telemetryRose = Color(0xFFFB7185),
    telemetryRoseBg = Color(0x20FB7185),
    focusPurple = Color(0xFFC084FC),
    focusPurpleSoft = Color(0x24C084FC)
)

val LemonLightPalette = LemonPalette(
    isDark = false,
    bg = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFF7F7F7),
    surfaceHover = Color(0xFFEEEEEE),
    inputBg = Color(0xFFF7F7F7),
    border = Color(0x0F000000),          // rgba(0,0,0,0.06)
    borderStrong = Color(0x24171715),    // rgba(23,23,21,0.14)
    cardRim = Color(0x0A000000),         // rgba(0,0,0,0.04)
    ambientShadow = Color(0x12000000),   // ~7% black
    spotShadow = Color(0x17000000),      // ~9% black
    iconButtonBg = Color(0xFFF2F2F2),
    controlSurface = Color(0xFFFFFFFF),
    chipSelectedBg = Color(0xFFF2F2F2),
    selectedChipRing = Color(0xFF222222),
    textPrimary = Color(0xFF171715),     // 17.95:1 on white
    textSecondary = Color(0xFF55534D),   // 7.69:1 on white
    textMuted = Color(0xFF6D6A63),       // 5.40:1 on white
    accent = Color(0xFFFACC15),          // Vivid Lemon Gold
    accentText = Color(0xFF8A6200),      // WCAG AA 5.49:1 on white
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
    telemetryEmerald = Color(0xFF047857), // WCAG AA 5.48:1
    telemetryEmeraldBg = Color(0x1810B981),
    telemetryAmber = Color(0xFFB45309),   // WCAG AA 5.02:1
    telemetryAmberBg = Color(0x22EAB308),
    telemetryRose = Color(0xFFBE123C),    // WCAG AA 6.29:1
    telemetryRoseBg = Color(0x16F43F5E),
    focusPurple = Color(0xFF7E22CE),
    focusPurpleSoft = Color(0x1E9333EA)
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

fun Modifier.lemonCard(
    p: LemonPalette,
    shape: Shape = LemonParityShapes.card,
    lightElevationDp: Float = 4f
): Modifier = this
    .shadow(
        elevation = if (p.isDark) 0.dp else lightElevationDp.dp,
        shape = shape,
        ambientColor = p.ambientShadow,
        spotColor = p.spotShadow,
        clip = false
    )
    .background(p.surface, shape)
    .border(if (p.isDark) 1.dp else 0.5.dp, p.cardRim, shape)
