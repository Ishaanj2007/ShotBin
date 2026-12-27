package com.ishaan.shotbin.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset

/**
 * Single immutable, platform-neutral, fully resolved theme configuration consumed by BOTH
 * the foreground Compose popup and the background WindowManager native-View overlay.
 *
 * Colors are stored as ARGB integers so Compose (`Color(argb)`) and Android Views (`@ColorInt`)
 * render identical semantic values without independently interpreting preferences or `isDark`.
 */
@Immutable
data class OverlayThemeConfig(
    val preset: ThemePreset,
    val requestedMode: ThemeMode,
    val effectiveIsDark: Boolean,
    val isDynamic: Boolean,
    val revision: Long,
    // Primary / accent roles
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    // Secondary roles
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    // Tertiary roles
    val tertiaryContainer: Int,
    val onTertiaryContainer: Int,
    // Surface & background hierarchy
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    // Outline, error, inverse & scrim
    val outline: Int,
    val outlineVariant: Int,
    val error: Int,
    val onError: Int,
    val errorContainer: Int,
    val onErrorContainer: Int,
    val inverseSurface: Int,
    val inverseOnSurface: Int,
    val scrim: Int
) {
    /** Explicit semantic card/preview/chip surface roles shared by BOTH renderers. */
    val cardSurface: Int
        get() = if (effectiveIsDark) surfaceContainerHigh else surface

    val previewSurface: Int
        get() = if (effectiveIsDark) surfaceContainer else surfaceContainerLow

    val chipSurface: Int
        get() = if (effectiveIsDark) surfaceContainerHighest else surfaceContainer

    val closeSurface: Int
        get() = if (effectiveIsDark) surfaceContainerHighest else surfaceContainer

    /**
     * Reconstructs the exact Material 3 [ColorScheme] from these resolved ARGB tokens
     * so Compose renderers consume identical colors to the native View overlay.
     */
    fun toComposeColorScheme(): ColorScheme {
        val base = if (effectiveIsDark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = Color(primary),
            onPrimary = Color(onPrimary),
            primaryContainer = Color(primaryContainer),
            onPrimaryContainer = Color(onPrimaryContainer),
            secondary = Color(secondary),
            onSecondary = Color(onSecondary),
            secondaryContainer = Color(secondaryContainer),
            onSecondaryContainer = Color(onSecondaryContainer),
            tertiaryContainer = Color(tertiaryContainer),
            onTertiaryContainer = Color(onTertiaryContainer),
            background = Color(background),
            onBackground = Color(onBackground),
            surface = Color(surface),
            onSurface = Color(onSurface),
            surfaceVariant = Color(surfaceVariant),
            onSurfaceVariant = Color(onSurfaceVariant),
            surfaceContainerLowest = Color(surfaceContainerLowest),
            surfaceContainerLow = Color(surfaceContainerLow),
            surfaceContainer = Color(surfaceContainer),
            surfaceContainerHigh = Color(surfaceContainerHigh),
            surfaceContainerHighest = Color(surfaceContainerHighest),
            outline = Color(outline),
            outlineVariant = Color(outlineVariant),
            error = Color(error),
            onError = Color(onError),
            errorContainer = Color(errorContainer),
            onErrorContainer = Color(onErrorContainer),
            inverseSurface = Color(inverseSurface),
            inverseOnSurface = Color(inverseOnSurface),
            scrim = Color(scrim)
        )
    }

    /** Formats a concise debug-only diagnostic line (contains zero filenames or paths). */
    fun toDebugLogString(renderer: String, layoutId: String): String {
        val effectiveMode = if (effectiveIsDark) "DARK" else "LIGHT"
        return "renderer=$renderer preset=${preset.name} requestedMode=${requestedMode.name} " +
            "effectiveMode=$effectiveMode isDark=$effectiveIsDark dynamic=$isDynamic " +
            "rev=$revision layout=$layoutId surface=#%06X surfaceContainer=#%06X card=#%06X primary=#%06X onSurface=#%06X"
                .format(
                    surface and 0xFFFFFF,
                    surfaceContainer and 0xFFFFFF,
                    cardSurface and 0xFFFFFF,
                    primary and 0xFFFFFF,
                    onSurface and 0xFFFFFF
                )
    }

    fun hasSameVisualValuesAs(other: OverlayThemeConfig): Boolean =
        preset == other.preset &&
            requestedMode == other.requestedMode &&
            effectiveIsDark == other.effectiveIsDark &&
            isDynamic == other.isDynamic &&
            primary == other.primary &&
            surface == other.surface &&
            surfaceContainerHigh == other.surfaceContainerHigh &&
            onSurface == other.onSurface

    companion object {
        fun fromColorScheme(
            scheme: ColorScheme,
            preset: ThemePreset,
            requestedMode: ThemeMode,
            effectiveIsDark: Boolean,
            isDynamic: Boolean = preset == ThemePreset.MATERIAL_YOU,
            revision: Long = 0L
        ): OverlayThemeConfig = OverlayThemeConfig(
            preset = preset,
            requestedMode = requestedMode,
            effectiveIsDark = effectiveIsDark,
            isDynamic = isDynamic,
            revision = revision,
            primary = scheme.primary.toArgb(),
            onPrimary = scheme.onPrimary.toArgb(),
            primaryContainer = scheme.primaryContainer.toArgb(),
            onPrimaryContainer = scheme.onPrimaryContainer.toArgb(),
            secondary = scheme.secondary.toArgb(),
            onSecondary = scheme.onSecondary.toArgb(),
            secondaryContainer = scheme.secondaryContainer.toArgb(),
            onSecondaryContainer = scheme.onSecondaryContainer.toArgb(),
            tertiaryContainer = scheme.tertiaryContainer.toArgb(),
            onTertiaryContainer = scheme.onTertiaryContainer.toArgb(),
            background = scheme.background.toArgb(),
            onBackground = scheme.onBackground.toArgb(),
            surface = scheme.surface.toArgb(),
            onSurface = scheme.onSurface.toArgb(),
            surfaceVariant = scheme.surfaceVariant.toArgb(),
            onSurfaceVariant = scheme.onSurfaceVariant.toArgb(),
            surfaceContainerLowest = scheme.surfaceContainerLowest.toArgb(),
            surfaceContainerLow = scheme.surfaceContainerLow.toArgb(),
            surfaceContainer = scheme.surfaceContainer.toArgb(),
            surfaceContainerHigh = scheme.surfaceContainerHigh.toArgb(),
            surfaceContainerHighest = scheme.surfaceContainerHighest.toArgb(),
            outline = scheme.outline.toArgb(),
            outlineVariant = scheme.outlineVariant.toArgb(),
            error = scheme.error.toArgb(),
            onError = scheme.onError.toArgb(),
            errorContainer = scheme.errorContainer.toArgb(),
            onErrorContainer = scheme.onErrorContainer.toArgb(),
            inverseSurface = scheme.inverseSurface.toArgb(),
            inverseOnSurface = scheme.inverseOnSurface.toArgb(),
            scrim = scheme.scrim.toArgb()
        )
    }
}

/**
 * Single authoritative resolver that computes [OverlayThemeConfig] for both the
 * foreground Compose popup and the background WindowManager overlay.
 */
object OverlayThemeResolver {

    fun resolveEffectiveIsDark(mode: ThemeMode, systemIsDark: Boolean): Boolean = when (mode) {
        ThemeMode.SYSTEM -> systemIsDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    fun isSystemInDarkMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    fun resolve(
        context: Context,
        preset: ThemePreset,
        requestedMode: ThemeMode,
        systemIsDark: Boolean = isSystemInDarkMode(context),
        revision: Long = 0L,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): OverlayThemeConfig {
        val effectiveIsDark = resolveEffectiveIsDark(requestedMode, systemIsDark)
        val scheme = DynamicThemeProvider.resolveColorScheme(
            context = context,
            preset = preset,
            isDark = effectiveIsDark,
            sdkInt = sdkInt
        )
        return OverlayThemeConfig.fromColorScheme(
            scheme = scheme,
            preset = preset,
            requestedMode = requestedMode,
            effectiveIsDark = effectiveIsDark,
            isDynamic = preset == ThemePreset.MATERIAL_YOU && DynamicThemeProvider.isDynamicColorSupported(sdkInt),
            revision = revision
        )
    }

    /** Pure JVM overload for curated presets (no Android Context required). */
    fun resolveCurated(
        preset: ThemePreset,
        requestedMode: ThemeMode,
        systemIsDark: Boolean,
        revision: Long = 0L
    ): OverlayThemeConfig {
        val effectivePreset = if (preset.isDynamic) ThemePreset.LAVENDER_PULSE else preset
        val effectiveIsDark = resolveEffectiveIsDark(requestedMode, systemIsDark)
        val scheme = CuratedThemes.colorSchemeFor(effectivePreset, effectiveIsDark)
        return OverlayThemeConfig.fromColorScheme(
            scheme = scheme,
            preset = effectivePreset,
            requestedMode = requestedMode,
            effectiveIsDark = effectiveIsDark,
            isDynamic = false,
            revision = revision
        )
    }
}
