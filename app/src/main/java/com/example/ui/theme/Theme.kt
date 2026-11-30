package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppThemePreference

private val LightColorScheme = lightColorScheme(
    primary = PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = PrimaryBlueContainer,
    onPrimaryContainer = OnPrimaryBlueContainer,
    secondary = SlateTextSecondary,
    onSecondary = Color.White,
    secondaryContainer = AppSurfaceVariantLight,
    onSecondaryContainer = SlateTextPrimary,
    tertiary = SuccessGreen,
    onTertiary = Color.White,
    tertiaryContainer = SuccessGreenContainer,
    onTertiaryContainer = SuccessGreen,
    background = AppBackgroundLight,
    onBackground = SlateTextPrimary,
    surface = AppSurfaceLight,
    onSurface = SlateTextPrimary,
    surfaceVariant = AppSurfaceVariantLight,
    onSurfaceVariant = SlateTextSecondary,
    outline = AppOutlineLight,
    outlineVariant = AppOutlineSubtleLight,
    error = ErrorRed,
    onError = Color.White,
    errorContainer = ErrorRedContainer,
    onErrorContainer = ErrorRed
)

private val DarkColorScheme = darkColorScheme(
    primary = PrimaryBlueDark,
    onPrimary = Color(0xFF06215E),
    primaryContainer = PrimaryBlueContainerDark,
    onPrimaryContainer = OnPrimaryBlueContainerDark,
    secondary = TextSecondaryDark,
    onSecondary = AppBackgroundDark,
    secondaryContainer = AppSurfaceVariantDark,
    onSecondaryContainer = TextPrimaryDark,
    tertiary = Color(0xFF56C999),
    onTertiary = Color(0xFF043824),
    tertiaryContainer = Color(0xFF103B2A),
    onTertiaryContainer = Color(0xFFB5F2D5),
    background = AppBackgroundDark,
    onBackground = TextPrimaryDark,
    surface = AppSurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = AppSurfaceVariantDark,
    onSurfaceVariant = TextSecondaryDark,
    outline = AppOutlineDark,
    outlineVariant = AppOutlineDark,
    error = Color(0xFFF28B82),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF521B1B),
    onErrorContainer = Color(0xFFFAD2CF)
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun ApkIconChangerTheme(
    themePreference: AppThemePreference = AppThemePreference.LIGHT,
    content: @Composable () -> Unit
) {
    val useDarkTheme = when (themePreference) {
        AppThemePreference.LIGHT -> false
        AppThemePreference.DARK -> true
        AppThemePreference.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (useDarkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = AppShapes,
        content = content
    )
}
