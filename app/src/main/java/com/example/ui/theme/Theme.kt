package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppThemeMode

// Signature wasmdroid palette extracted from wasmdroid-header-dark.svg and page-dark.png
object WasmdroidColors {
    val MintGreen = Color(0xFF45D483)
    val ElectricTeal = Color(0xFF2EE6C0)
    val WasmViolet = Color(0xFF654FF0)
    val WasmVioletLight = Color(0xFF7F63FF)

    val ObsidianBg = Color(0xFF07110E)
    val DeepForest = Color(0xFF0B1F19)
    val CharcoalSurface = Color(0xFF111816)
    val CharcoalElevated = Color(0xFF17211E)
    val SubtleBorderDark = Color(0xFF25352F)

    val LightBg = Color(0xFFF3F7F5)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceVariant = Color(0xFFE6EFEA)
    val SubtleBorderLight = Color(0xFFC9DBD3)

    val AmberWarning = Color(0xFFFFB74D)
    val CoralDanger = Color(0xFFEF5350)
}

val SpaceGroteskFontFamily = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal),
    Font(R.font.space_grotesk, FontWeight.Medium),
    Font(R.font.space_grotesk, FontWeight.SemiBold),
    Font(R.font.space_grotesk, FontWeight.Bold)
)

val JetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.Bold)
)

val WasmdroidTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 10.sp,
        lineHeight = 14.sp
    )
)

private val DarkColors = darkColorScheme(
    primary = WasmdroidColors.MintGreen,
    onPrimary = Color(0xFF042113),
    primaryContainer = Color(0xFF103828),
    onPrimaryContainer = Color(0xFFA3F8E4),
    secondary = WasmdroidColors.WasmVioletLight,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFF28205C),
    onSecondaryContainer = Color(0xFFE3DCFF),
    tertiary = WasmdroidColors.ElectricTeal,
    onTertiary = Color(0xFF03231D),
    background = WasmdroidColors.ObsidianBg,
    onBackground = Color(0xFFEDEDED),
    surface = WasmdroidColors.CharcoalSurface,
    onSurface = Color(0xFFEDEDED),
    surfaceVariant = WasmdroidColors.CharcoalElevated,
    onSurfaceVariant = Color(0xFF9EB0A8),
    outline = WasmdroidColors.SubtleBorderDark,
    error = WasmdroidColors.CoralDanger,
    onError = Color(0xFFFFFFFF)
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF148551),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC8F5DE),
    onPrimaryContainer = Color(0xFF06341E),
    secondary = WasmdroidColors.WasmViolet,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6E0FF),
    onSecondaryContainer = Color(0xFF1E1546),
    tertiary = Color(0xFF0D8B74),
    onTertiary = Color(0xFFFFFFFF),
    background = WasmdroidColors.LightBg,
    onBackground = Color(0xFF101916),
    surface = WasmdroidColors.LightSurface,
    onSurface = Color(0xFF101916),
    surfaceVariant = WasmdroidColors.LightSurfaceVariant,
    onSurfaceVariant = Color(0xFF475B53),
    outline = WasmdroidColors.SubtleBorderLight,
    error = Color(0xFFC62828),
    onError = Color(0xFFFFFFFF)
)

@Composable
fun WasmdroidTheme(
    themeMode: AppThemeMode,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.AUTO -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (useDark) DarkColors else LightColors,
        typography = WasmdroidTypography,
        content = content
    )
}
