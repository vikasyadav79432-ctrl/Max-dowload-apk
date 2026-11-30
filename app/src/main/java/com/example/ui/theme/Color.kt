package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Core Brand Palette — Deep Navy + Luminous Purple & Electric Blue
val DeepNavyBackground = Color(0xFF090E1A)
val DeepNavySurface = Color(0xFF0D1426)
val DeepNavySurfaceLow = Color(0xFF111A30)
val DeepNavySurfaceMid = Color(0xFF16223D)
val DeepNavySurfaceHigh = Color(0xFF1E2D50)
val DeepNavySurfaceHighest = Color(0xFF273963)

val AmoledBackground = Color(0xFF000000)
val AmoledSurface = Color(0xFF06080F)
val AmoledSurfaceLow = Color(0xFF0C111E)
val AmoledSurfaceMid = Color(0xFF111829)
val AmoledSurfaceHigh = Color(0xFF182238)

val ElectricViolet = Color(0xFF8B5CF6)
val ElectricVioletBright = Color(0xFFA78BFA)
val ElectricVioletDeep = Color(0xFF6D28D9)
val ElectricBlue = Color(0xFF3B82F6)
val ElectricBlueBright = Color(0xFF60A5FA)
val CyanGlow = Color(0xFF38BDF8)

val TextPrimaryDark = Color(0xFFF1F5F9)
val TextSecondaryDark = Color(0xFF94A3B8)
val OutlineDark = Color(0xFF32446B)
val OutlineSubtleDark = Color(0xFF1E2B48)

// Light Theme Palette
val LightBackground = Color(0xFFF3F6FC)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceLow = Color(0xFFEDF2FB)
val LightSurfaceMid = Color(0xFFE4ECF8)
val LightSurfaceHigh = Color(0xFFD8E3F4)
val TextPrimaryLight = Color(0xFF0F172A)
val TextSecondaryLight = Color(0xFF475569)
val OutlineLight = Color(0xFFCBD5E1)
val OutlineSubtleLight = Color(0xFFE2E8F0)

// Semantic Status Accents
val EmeraldSuccess = Color(0xFF10B981)
val AmberWarning = Color(0xFFF59E0B)
val CoralError = Color(0xFFEF4444)
val CoralErrorSoft = Color(0xFFF87171)
val YouTubeAccent = Color(0xFFFF3D57)

object VideoMaxGradients {
    val primaryHorizontal = Brush.horizontalGradient(
        colors = listOf(ElectricViolet, ElectricBlue)
    )

    val primaryDiagonal = Brush.linearGradient(
        colors = listOf(ElectricViolet, ElectricBlue, CyanGlow)
    )

    val subtleCardGlow = Brush.linearGradient(
        colors = listOf(
            ElectricViolet.copy(alpha = 0.18f),
            ElectricBlue.copy(alpha = 0.12f),
            Color.Transparent
        )
    )

    val heroScrimDark = Brush.verticalGradient(
        colors = listOf(
            DeepNavyBackground.copy(alpha = 0.35f),
            DeepNavyBackground.copy(alpha = 0.85f),
            DeepNavyBackground
        )
    )
}
