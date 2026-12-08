package com.sheepclass.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.sheepclass.app.data.prefs.ThemeMode
import com.sheepclass.app.data.prefs.ThemePalette

fun resolveIsDarkTheme(themeMode: ThemeMode, systemDark: Boolean): Boolean {
    return when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
}

private fun buildColorScheme(isDark: Boolean, palette: ThemePalette): ColorScheme {
    if (!isDark) {
        val (primary, container, onContainer) = when (palette) {
            ThemePalette.OCEAN_BLUE -> Triple(BlueLightPrimary, BlueLightContainer, BlueLightOnContainer)
            ThemePalette.MONO_INK -> Triple(MonoLightPrimary, MonoLightContainer, MonoLightOnContainer)
            ThemePalette.INDIGO_VIOLET -> Triple(VioletLightPrimary, VioletLightContainer, VioletLightOnContainer)
            ThemePalette.WARM_TEAL -> Triple(TealLightPrimary, TealLightContainer, TealLightOnContainer)
        }
        return lightColorScheme(
            primary = primary,
            onPrimary = Color.White,
            primaryContainer = container,
            onPrimaryContainer = onContainer,
            secondary = primary,
            onSecondary = Color.White,
            secondaryContainer = LightSurfaceVariant,
            onSecondaryContainer = LightOnSurface,
            tertiary = LightAmberTertiary,
            tertiaryContainer = LightAmberContainer,
            onTertiaryContainer = LightOnAmberContainer,
            background = LightBackground,
            onBackground = LightOnSurface,
            surface = LightSurface,
            onSurface = LightOnSurface,
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = LightOnSurfaceVariant,
            outline = LightOutline
        )
    }

    val (primary, onPrimary, container, onContainer) = when (palette) {
        ThemePalette.OCEAN_BLUE -> listOf(BlueDarkPrimary, BlueDarkOnPrimary, BlueDarkContainer, BlueDarkOnContainer)
        ThemePalette.MONO_INK -> listOf(MonoDarkPrimary, MonoDarkOnPrimary, MonoDarkContainer, MonoDarkOnContainer)
        ThemePalette.INDIGO_VIOLET -> listOf(VioletDarkPrimary, VioletDarkOnPrimary, VioletDarkContainer, VioletDarkOnContainer)
        ThemePalette.WARM_TEAL -> listOf(TealDarkPrimary, TealDarkOnPrimary, TealDarkContainer, TealDarkOnContainer)
    }
    return darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = primary,
        onSecondary = onPrimary,
        secondaryContainer = DarkSurfaceVariant,
        onSecondaryContainer = DarkOnSurface,
        tertiary = DarkAmberTertiary,
        tertiaryContainer = DarkAmberContainer,
        onTertiaryContainer = DarkOnAmberContainer,
        background = DarkBackground,
        onBackground = DarkOnSurface,
        surface = DarkSurface,
        onSurface = DarkOnSurface,
        surfaceVariant = DarkSurfaceVariant,
        onSurfaceVariant = DarkOnSurfaceVariant,
        outline = DarkOutline
    )
}

@Composable
private fun animateColor(target: Color): Color {
    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 260),
        label = "themeColor"
    )
    return animated
}

@Composable
fun SheepClassTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    themePalette: ThemePalette = ThemePalette.MONO_INK,
    content: @Composable () -> Unit
) {
    val isDark = resolveIsDarkTheme(themeMode, isSystemInDarkTheme())
    val targetScheme = buildColorScheme(isDark = isDark, palette = themePalette)
    val animatedScheme = targetScheme.copy(
        primary = animateColor(targetScheme.primary),
        onPrimary = animateColor(targetScheme.onPrimary),
        primaryContainer = animateColor(targetScheme.primaryContainer),
        onPrimaryContainer = animateColor(targetScheme.onPrimaryContainer),
        secondary = animateColor(targetScheme.secondary),
        secondaryContainer = animateColor(targetScheme.secondaryContainer),
        onSecondaryContainer = animateColor(targetScheme.onSecondaryContainer),
        tertiary = animateColor(targetScheme.tertiary),
        tertiaryContainer = animateColor(targetScheme.tertiaryContainer),
        onTertiaryContainer = animateColor(targetScheme.onTertiaryContainer),
        background = animateColor(targetScheme.background),
        onBackground = animateColor(targetScheme.onBackground),
        surface = animateColor(targetScheme.surface),
        onSurface = animateColor(targetScheme.onSurface),
        surfaceVariant = animateColor(targetScheme.surfaceVariant),
        onSurfaceVariant = animateColor(targetScheme.onSurfaceVariant),
        outline = animateColor(targetScheme.outline)
    )

    MaterialTheme(
        colorScheme = animatedScheme,
        typography = SheepTypography,
        content = content
    )
}
