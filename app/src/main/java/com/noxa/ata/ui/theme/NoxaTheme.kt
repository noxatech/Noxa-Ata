package com.noxa.ata.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.noxa.ata.core.config.VisualMode

@Immutable
data class NoxaTacticalColors(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val statusOk: Color,
    val statusWarn: Color,
    val statusDanger: Color,
    val statusInfo: Color,
    val disabledBg: Color,
    val disabledText: Color
)

private val StandardDarkPalette = NoxaTacticalColors(
    background = Color(0xFF0B0E11),
    surface = Color(0xFF131920),
    surfaceElevated = Color(0xFF1B242E),
    border = Color(0xFF283644),
    textPrimary = Color(0xFFE6EEF4),
    textSecondary = Color(0xFF8FA3B5),
    accent = Color(0xFF00E676),
    statusOk = Color(0xFF00E676),
    statusWarn = Color(0xFFFFB300),
    statusDanger = Color(0xFFFF5252),
    statusInfo = Color(0xFF40C4FF),
    disabledBg = Color(0xFF10151A),
    disabledText = Color(0xFF5A6B7A)
)

// Gece Görüşü (NVG / LCD koruması): Mavi ve yeşil bileşen sıfıra yakın tutulur
private val NightRedPalette = NoxaTacticalColors(
    background = Color(0xFF050000),
    surface = Color(0xFF110202),
    surfaceElevated = Color(0xFF1C0404),
    border = Color(0xFF3E0A0A),
    textPrimary = Color(0xFFFF3B30),
    textSecondary = Color(0xFFA82420),
    accent = Color(0xFFFF2D20),
    statusOk = Color(0xFFD93829),
    statusWarn = Color(0xFFFF5E3A),
    statusDanger = Color(0xFFFF1A1A),
    statusInfo = Color(0xFFCC3328),
    disabledBg = Color(0xFF0B0101),
    disabledText = Color(0xFF5C1513)
)

// Güneş / Kar Kontrast: Açık alan ve kar parlamasında yüksek okunurluk
private val SunlightContrastPalette = NoxaTacticalColors(
    background = Color(0xFFF4F6F8),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFE6ECF1),
    border = Color(0xFF1C2630),
    textPrimary = Color(0xFF0A0E12),
    textSecondary = Color(0xFF344352),
    accent = Color(0xFF006B38),
    statusOk = Color(0xFF006B38),
    statusWarn = Color(0xFFB26A00),
    statusDanger = Color(0xFFC62828),
    statusInfo = Color(0xFF01579B),
    disabledBg = Color(0xFFE2E6EA),
    disabledText = Color(0xFF6B7785)
)

private val StandardDarkMaterial: ColorScheme = darkColorScheme(
    primary = StandardDarkPalette.accent,
    onPrimary = Color(0xFF04140B),
    secondary = StandardDarkPalette.statusInfo,
    onSecondary = Color(0xFF04121A),
    tertiary = StandardDarkPalette.statusWarn,
    onTertiary = Color(0xFF1A1200),
    background = StandardDarkPalette.background,
    onBackground = StandardDarkPalette.textPrimary,
    surface = StandardDarkPalette.surface,
    onSurface = StandardDarkPalette.textPrimary,
    surfaceVariant = StandardDarkPalette.surfaceElevated,
    onSurfaceVariant = StandardDarkPalette.textSecondary,
    outline = StandardDarkPalette.border,
    error = StandardDarkPalette.statusDanger,
    onError = Color(0xFF1A0000)
)

private val NightRedMaterial: ColorScheme = darkColorScheme(
    primary = NightRedPalette.accent,
    onPrimary = Color(0xFF0A0000),
    secondary = NightRedPalette.statusInfo,
    onSecondary = Color(0xFF0A0000),
    tertiary = NightRedPalette.statusWarn,
    onTertiary = Color(0xFF0A0000),
    background = NightRedPalette.background,
    onBackground = NightRedPalette.textPrimary,
    surface = NightRedPalette.surface,
    onSurface = NightRedPalette.textPrimary,
    surfaceVariant = NightRedPalette.surfaceElevated,
    onSurfaceVariant = NightRedPalette.textSecondary,
    outline = NightRedPalette.border,
    error = NightRedPalette.statusDanger,
    onError = Color(0xFF0A0000)
)

private val SunlightContrastMaterial: ColorScheme = lightColorScheme(
    primary = SunlightContrastPalette.accent,
    onPrimary = Color.White,
    secondary = SunlightContrastPalette.statusInfo,
    onSecondary = Color.White,
    tertiary = SunlightContrastPalette.statusWarn,
    onTertiary = Color.White,
    background = SunlightContrastPalette.background,
    onBackground = SunlightContrastPalette.textPrimary,
    surface = SunlightContrastPalette.surface,
    onSurface = SunlightContrastPalette.textPrimary,
    surfaceVariant = SunlightContrastPalette.surfaceElevated,
    onSurfaceVariant = SunlightContrastPalette.textSecondary,
    outline = SunlightContrastPalette.border,
    error = SunlightContrastPalette.statusDanger,
    onError = Color.White
)

private val NoxaTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.5.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.4.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.6.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.8.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp
    )
)

val LocalNoxaColors = staticCompositionLocalOf { StandardDarkPalette }

object NoxaThemeTokens {
    val colors: NoxaTacticalColors
        @Composable get() = LocalNoxaColors.current
}

@Composable
fun NoxaAtaTheme(
    visualMode: VisualMode,
    content: @Composable () -> Unit
) {
    val tacticalPalette = when (visualMode) {
        VisualMode.DARK_STANDARD -> StandardDarkPalette
        VisualMode.NIGHT_RED -> NightRedPalette
        VisualMode.SUNLIGHT_CONTRAST -> SunlightContrastPalette
    }

    val materialScheme = when (visualMode) {
        VisualMode.DARK_STANDARD -> StandardDarkMaterial
        VisualMode.NIGHT_RED -> NightRedMaterial
        VisualMode.SUNLIGHT_CONTRAST -> SunlightContrastMaterial
    }

    CompositionLocalProvider(LocalNoxaColors provides tacticalPalette) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = NoxaTypography,
            content = content
        )
    }
}
