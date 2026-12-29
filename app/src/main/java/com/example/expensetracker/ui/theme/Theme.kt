package com.example.expensetracker.ui.theme

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun ExpenseTrackerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val transition = updateTransition(
        targetState = darkTheme,
        label = "theme-mode",
    )
    val colorScheme = if (reduceMotion) {
        if (darkTheme) DarkColorScheme else LightColorScheme
    } else {
        transition.animateSchemeColor()
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}

@Composable
private fun Transition<Boolean>.animateSchemeColor(): ColorScheme {
    val primary = animateThemeColor(LightColorScheme.primary, DarkColorScheme.primary, "primary")
    val onPrimary = animateThemeColor(LightColorScheme.onPrimary, DarkColorScheme.onPrimary, "on-primary")
    val primaryContainer = animateThemeColor(
        LightColorScheme.primaryContainer,
        DarkColorScheme.primaryContainer,
        "primary-container",
    )
    val onPrimaryContainer = animateThemeColor(
        LightColorScheme.onPrimaryContainer,
        DarkColorScheme.onPrimaryContainer,
        "on-primary-container",
    )
    val secondary = animateThemeColor(LightColorScheme.secondary, DarkColorScheme.secondary, "secondary")
    val onSecondary = animateThemeColor(LightColorScheme.onSecondary, DarkColorScheme.onSecondary, "on-secondary")
    val background = animateThemeColor(LightColorScheme.background, DarkColorScheme.background, "background")
    val onBackground = animateThemeColor(LightColorScheme.onBackground, DarkColorScheme.onBackground, "on-background")
    val surface = animateThemeColor(LightColorScheme.surface, DarkColorScheme.surface, "surface")
    val onSurface = animateThemeColor(LightColorScheme.onSurface, DarkColorScheme.onSurface, "on-surface")
    val surfaceVariant = animateThemeColor(
        LightColorScheme.surfaceVariant,
        DarkColorScheme.surfaceVariant,
        "surface-variant",
    )
    val onSurfaceVariant = animateThemeColor(
        LightColorScheme.onSurfaceVariant,
        DarkColorScheme.onSurfaceVariant,
        "on-surface-variant",
    )
    val outline = animateThemeColor(LightColorScheme.outline, DarkColorScheme.outline, "outline")
    val error = animateThemeColor(LightColorScheme.error, DarkColorScheme.error, "error")
    val onError = animateThemeColor(LightColorScheme.onError, DarkColorScheme.onError, "on-error")

    val targetScheme = if (targetState) DarkColorScheme else LightColorScheme
    return targetScheme.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        outline = outline,
        error = error,
        onError = onError,
    )
}

@Composable
private fun Transition<Boolean>.animateThemeColor(
    lightColor: Color,
    darkColor: Color,
    label: String,
): Color = animateColor(
    transitionSpec = {
        spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        )
    },
    label = label,
) { isDark ->
    if (isDark) darkColor else lightColor
}.value

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)