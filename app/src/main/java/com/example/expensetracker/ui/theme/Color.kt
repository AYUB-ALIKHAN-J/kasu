package com.example.expensetracker.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

private val BlueLight = Color(0xFF2859D8)
private val BlueLightContent = Color(0xFFFFFFFF)
private val BlueLightContainer = Color(0xFFDCE6FF)
private val BlueLightOnContainer = Color(0xFF10234F)
private val InkLight = Color(0xFF171C27)
private val SurfaceLight = Color(0xFFF5F7FC)
private val SurfaceVariantLight = Color(0xFFE8ECF4)
private val MutedLight = Color(0xFF454D5D)
private val OutlineLight = Color(0xFF798294)

private val BlueDark = Color(0xFF9AB5FF)
private val BlueDarkContent = Color(0xFF102859)
private val BlueDarkContainer = Color(0xFF29498D)
private val BlueDarkOnContainer = Color(0xFFE0E8FF)
private val InkDark = Color(0xFFE9EDF7)
private val SurfaceDark = Color(0xFF141B27)
private val SurfaceVariantDark = Color(0xFF202B3B)
private val MutedDark = Color(0xFFC0C9D9)
private val OutlineDark = Color(0xFF808B9F)

internal val LightColorScheme = lightColorScheme(
    primary = BlueLight,
    onPrimary = BlueLightContent,
    primaryContainer = BlueLightContainer,
    onPrimaryContainer = BlueLightOnContainer,
    secondary = Color(0xFF56627A),
    onSecondary = Color(0xFFFFFFFF),
    background = SurfaceLight,
    onBackground = InkLight,
    surface = SurfaceLight,
    onSurface = InkLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = MutedLight,
    outline = OutlineLight,
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
)

internal val DarkColorScheme = darkColorScheme(
    primary = BlueDark,
    onPrimary = BlueDarkContent,
    primaryContainer = BlueDarkContainer,
    onPrimaryContainer = BlueDarkOnContainer,
    secondary = Color(0xFFB9C5DD),
    onSecondary = Color(0xFF243047),
    background = Color(0xFF0D121B),
    onBackground = InkDark,
    surface = SurfaceDark,
    onSurface = InkDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = MutedDark,
    outline = OutlineDark,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)