package com.ishaan.shotbin.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset

/**
 * Semantic status & analytics tokens derived directly from the active Material 3 [ColorScheme],
 * guaranteeing that Kept, Timer, Pending/Alert badges, and Analytics bars harmonize completely
 * with all 6 curated themes as well as Material You wallpaper-derived palettes.
 */
@Immutable
data class ShotBinSemanticColors(
    val kept: Color,
    val keptContainer: Color,
    val onKeptContainer: Color,
    val timer: Color,
    val timerContainer: Color,
    val onTimerContainer: Color,
    val expired: Color,
    val expiredContainer: Color,
    val onExpiredContainer: Color,
    val chartDeletedBar: Color,
    val chartReclaimedBar: Color
)

fun semanticColorsFrom(scheme: ColorScheme): ShotBinSemanticColors = ShotBinSemanticColors(
    kept = scheme.secondary,
    keptContainer = scheme.secondaryContainer,
    onKeptContainer = scheme.onSecondaryContainer,
    timer = scheme.primary,
    timerContainer = scheme.primaryContainer,
    onTimerContainer = scheme.onPrimaryContainer,
    expired = scheme.tertiary,
    expiredContainer = scheme.tertiaryContainer,
    onExpiredContainer = scheme.onTertiaryContainer,
    chartDeletedBar = scheme.primary,
    chartReclaimedBar = scheme.secondary
)

val LocalShotBinColors = staticCompositionLocalOf {
    semanticColorsFrom(CuratedThemes.LavenderPulseLight)
}

val ShotBinShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun resolveIsDarkTheme(themeMode: ThemeMode): Boolean =
    OverlayThemeResolver.resolveEffectiveIsDark(
        mode = themeMode,
        systemIsDark = isSystemInDarkTheme()
    )

/**
 * Centralized Material 3 Expressive theme entry point for ShotBin.
 *
 * - Supports all 6 curated themes plus Material You wallpaper-derived dynamic color.
 * - Re-evaluates dynamic color schemes whenever Android configuration changes (e.g. wallpaper
 *   or night-mode updates).
 * - Smoothly transitions surface, container, and accent roles without recreating the Activity
 *   or disturbing navigation/media state.
 */
@Composable
fun ShotBinTheme(
    themePreset: ThemePreset = ThemePreset.LAVENDER_PULSE,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    useDynamicColor: Boolean? = null,
    animateTransitions: Boolean = true,
    content: @Composable () -> Unit
) {
    val effectivePreset = when {
        useDynamicColor == true -> ThemePreset.MATERIAL_YOU
        useDynamicColor == false && themePreset == ThemePreset.MATERIAL_YOU -> ThemePreset.LAVENDER_PULSE
        else -> themePreset
    }

    val isDark = resolveIsDarkTheme(themeMode)
    val context = LocalContext.current
    val configuration = LocalConfiguration.current

    val targetScheme = remember(effectivePreset, isDark, configuration.uiMode, context) {
        DynamicThemeProvider.resolveColorScheme(
            context = context,
            preset = effectivePreset,
            isDark = isDark
        )
    }

    val activeScheme = if (animateTransitions) {
        animateColorSchemeAsState(targetScheme)
    } else {
        targetScheme
    }

    val semanticColors = remember(activeScheme) {
        semanticColorsFrom(activeScheme)
    }

    CompositionLocalProvider(LocalShotBinColors provides semanticColors) {
        MaterialTheme(
            colorScheme = activeScheme,
            typography = ShotBinTypography,
            shapes = ShotBinShapes,
            content = content
        )
    }
}

@Composable
private fun animateColorSchemeAsState(target: ColorScheme): ColorScheme {
    val spec = remember { tween<Color>(durationMillis = 220, easing = FastOutSlowInEasing) }

    val primary by animateColorAsState(target.primary, spec, label = "scheme_primary")
    val onPrimary by animateColorAsState(target.onPrimary, spec, label = "scheme_onPrimary")
    val primaryContainer by animateColorAsState(target.primaryContainer, spec, label = "scheme_primaryContainer")
    val onPrimaryContainer by animateColorAsState(target.onPrimaryContainer, spec, label = "scheme_onPrimaryContainer")
    val inversePrimary by animateColorAsState(target.inversePrimary, spec, label = "scheme_inversePrimary")

    val secondary by animateColorAsState(target.secondary, spec, label = "scheme_secondary")
    val onSecondary by animateColorAsState(target.onSecondary, spec, label = "scheme_onSecondary")
    val secondaryContainer by animateColorAsState(target.secondaryContainer, spec, label = "scheme_secondaryContainer")
    val onSecondaryContainer by animateColorAsState(target.onSecondaryContainer, spec, label = "scheme_onSecondaryContainer")

    val tertiary by animateColorAsState(target.tertiary, spec, label = "scheme_tertiary")
    val onTertiary by animateColorAsState(target.onTertiary, spec, label = "scheme_onTertiary")
    val tertiaryContainer by animateColorAsState(target.tertiaryContainer, spec, label = "scheme_tertiaryContainer")
    val onTertiaryContainer by animateColorAsState(target.onTertiaryContainer, spec, label = "scheme_onTertiaryContainer")

    val background by animateColorAsState(target.background, spec, label = "scheme_background")
    val onBackground by animateColorAsState(target.onBackground, spec, label = "scheme_onBackground")
    val surface by animateColorAsState(target.surface, spec, label = "scheme_surface")
    val onSurface by animateColorAsState(target.onSurface, spec, label = "scheme_onSurface")
    val surfaceVariant by animateColorAsState(target.surfaceVariant, spec, label = "scheme_surfaceVariant")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, spec, label = "scheme_onSurfaceVariant")
    val surfaceTint by animateColorAsState(target.surfaceTint, spec, label = "scheme_surfaceTint")

    val surfaceContainerLowest by animateColorAsState(target.surfaceContainerLowest, spec, label = "scheme_scLowest")
    val surfaceContainerLow by animateColorAsState(target.surfaceContainerLow, spec, label = "scheme_scLow")
    val surfaceContainer by animateColorAsState(target.surfaceContainer, spec, label = "scheme_sc")
    val surfaceContainerHigh by animateColorAsState(target.surfaceContainerHigh, spec, label = "scheme_scHigh")
    val surfaceContainerHighest by animateColorAsState(target.surfaceContainerHighest, spec, label = "scheme_scHighest")

    val inverseSurface by animateColorAsState(target.inverseSurface, spec, label = "scheme_inverseSurface")
    val inverseOnSurface by animateColorAsState(target.inverseOnSurface, spec, label = "scheme_inverseOnSurface")
    val outline by animateColorAsState(target.outline, spec, label = "scheme_outline")
    val outlineVariant by animateColorAsState(target.outlineVariant, spec, label = "scheme_outlineVariant")

    val error by animateColorAsState(target.error, spec, label = "scheme_error")
    val onError by animateColorAsState(target.onError, spec, label = "scheme_onError")
    val errorContainer by animateColorAsState(target.errorContainer, spec, label = "scheme_errorContainer")
    val onErrorContainer by animateColorAsState(target.onErrorContainer, spec, label = "scheme_onErrorContainer")

    return target.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        inversePrimary = inversePrimary,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceTint = surfaceTint,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        inverseSurface = inverseSurface,
        inverseOnSurface = inverseOnSurface,
        outline = outline,
        outlineVariant = outlineVariant,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer
    )
}
