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
import com.example.domain.model.AppThemeMode

private val MidnightNavyColorScheme = darkColorScheme(
    primary = ElectricViolet,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2A1D54),
    onPrimaryContainer = Color(0xFFE9DDFF),
    secondary = ElectricBlue,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF172C57),
    onSecondaryContainer = Color(0xFFD6E4FF),
    tertiary = CyanGlow,
    onTertiary = Color(0xFF042230),
    tertiaryContainer = Color(0xFF0C344A),
    onTertiaryContainer = Color(0xFFCFF4FF),
    background = DeepNavyBackground,
    onBackground = TextPrimaryDark,
    surface = DeepNavySurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = DeepNavySurfaceMid,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = Color(0xFF060A14),
    surfaceContainerLow = DeepNavySurfaceLow,
    surfaceContainer = DeepNavySurfaceMid,
    surfaceContainerHigh = DeepNavySurfaceHigh,
    surfaceContainerHighest = DeepNavySurfaceHighest,
    outline = OutlineDark,
    outlineVariant = OutlineSubtleDark,
    error = CoralErrorSoft,
    onError = Color(0xFF3A0606),
    errorContainer = Color(0xFF47151C),
    onErrorContainer = Color(0xFFFFDADA)
)

private val AmoledColorScheme = darkColorScheme(
    primary = ElectricVioletBright,
    onPrimary = Color(0xFF150633),
    primaryContainer = Color(0xFF241748),
    onPrimaryContainer = Color(0xFFE9DDFF),
    secondary = ElectricBlueBright,
    onSecondary = Color(0xFF071B3D),
    secondaryContainer = Color(0xFF122344),
    onSecondaryContainer = Color(0xFFD6E4FF),
    tertiary = CyanGlow,
    onTertiary = Color(0xFF031F2C),
    background = AmoledBackground,
    onBackground = TextPrimaryDark,
    surface = AmoledSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = AmoledSurfaceMid,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = AmoledBackground,
    surfaceContainerLow = AmoledSurfaceLow,
    surfaceContainer = AmoledSurfaceMid,
    surfaceContainerHigh = AmoledSurfaceHigh,
    surfaceContainerHighest = Color(0xFF202D47),
    outline = Color(0xFF2E3D5E),
    outlineVariant = Color(0xFF182238),
    error = CoralErrorSoft,
    onError = Color(0xFF3A0606),
    errorContainer = Color(0xFF3D1118),
    onErrorContainer = Color(0xFFFFDADA)
)

private val LightColorScheme = lightColorScheme(
    primary = ElectricVioletDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE9FE),
    onPrimaryContainer = Color(0xFF3B0764),
    secondary = Color(0xFF2563EB),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDBEAFE),
    onSecondaryContainer = Color(0xFF1E3A8A),
    tertiary = Color(0xFF0284C7),
    onTertiary = Color.White,
    background = LightBackground,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceMid,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = LightSurfaceLow,
    surfaceContainer = LightSurfaceMid,
    surfaceContainerHigh = LightSurfaceHigh,
    surfaceContainerHighest = Color(0xFFCBD8EE),
    outline = OutlineLight,
    outlineVariant = OutlineSubtleLight,
    error = CoralError,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

val VideoMaxShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun VideoMaxTheme(
    themeMode: AppThemeMode = AppThemeMode.MIDNIGHT_NAVY,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val colorScheme = when (themeMode) {
        AppThemeMode.MIDNIGHT_NAVY -> MidnightNavyColorScheme
        AppThemeMode.AMOLED_DARK -> AmoledColorScheme
        AppThemeMode.LIGHT -> LightColorScheme
        AppThemeMode.SYSTEM -> if (systemDark) MidnightNavyColorScheme else LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = VideoMaxTypography,
        shapes = VideoMaxShapes,
        content = content
    )
}
