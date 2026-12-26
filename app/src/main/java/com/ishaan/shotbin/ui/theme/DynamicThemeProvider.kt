package com.ishaan.shotbin.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import com.ishaan.shotbin.data.preferences.ThemePreset

/**
 * Resolves Android's wallpaper-derived Material You dynamic color schemes on supported devices
 * (Android 12 / API 31+) with a safe, deterministic fallback to [ThemePreset.LAVENDER_PULSE]
 * when dynamic color is unavailable or throws on customized ROMs/test environments.
 */
object DynamicThemeProvider {

    fun isDynamicColorSupported(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt >= Build.VERSION_CODES.S

    fun resolveDynamicColorScheme(
        context: Context,
        isDark: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): ColorScheme {
        val fallback = CuratedThemes.colorSchemeFor(ThemePreset.LAVENDER_PULSE, isDark)
        if (!isDynamicColorSupported(sdkInt)) {
            return fallback
        }
        return runCatching {
            val themedContext = configurationContextForNightMode(context, isDark)
            if (isDark) dynamicDarkColorScheme(themedContext) else dynamicLightColorScheme(themedContext)
        }.getOrElse { fallback }
    }

    private fun configurationContextForNightMode(context: Context, isDark: Boolean): Context {
        val currentUiMode = context.resources.configuration.uiMode
        val desiredNight = if (isDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        if ((currentUiMode and Configuration.UI_MODE_NIGHT_MASK) == desiredNight) {
            return context
        }
        val config = Configuration(context.resources.configuration).apply {
            uiMode = (currentUiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or desiredNight
        }
        return context.createConfigurationContext(config)
    }

    /**
     * Resolves the active Material 3 [ColorScheme] for any [ThemePreset] and dark/light state.
     */
    fun resolveColorScheme(
        context: Context,
        preset: ThemePreset,
        isDark: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): ColorScheme {
        return when (preset) {
            ThemePreset.MATERIAL_YOU -> resolveDynamicColorScheme(context, isDark, sdkInt)
            else -> CuratedThemes.colorSchemeFor(preset, isDark)
        }
    }
}
