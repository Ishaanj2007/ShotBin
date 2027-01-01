package com.ishaan.shotbin.ui.theme

import android.content.Context
import android.content.res.Configuration
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Single application-scoped owner of the resolved [OverlayThemeConfig].
 *
 * Maintains ONE collector over [PreferencesRepository.preferencesFlow] combined with the
 * live system night-mode state updated via `Application.onConfigurationChanged`.
 * Both the foreground Compose popup and the background WindowManager overlay consume
 * identical resolved values from this provider.
 */
class OverlayThemeProvider(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    scope: CoroutineScope,
    private val onConfigChanged: (OverlayThemeConfig) -> Unit = {}
) {
    private val revisionCounter = AtomicLong(0L)
    private val systemIsDarkFlow = MutableStateFlow(OverlayThemeResolver.isSystemInDarkMode(context))

    private val _themeConfig = MutableStateFlow(
        OverlayThemeResolver.resolve(
            context = context,
            preset = ThemePreset.LAVENDER_PULSE,
            requestedMode = ThemeMode.SYSTEM,
            systemIsDark = systemIsDarkFlow.value,
            revision = 0L
        )
    )
    val themeConfig: StateFlow<OverlayThemeConfig> = _themeConfig.asStateFlow()

    init {
        scope.launch {
            combine(
                preferencesRepository.preferencesFlow
                    .map { it.themePreset to it.themeMode }
                    .distinctUntilChanged(),
                systemIsDarkFlow
            ) { (preset, mode), systemIsDark ->
                Triple(preset, mode, systemIsDark)
            }.collect { (preset, mode, systemIsDark) ->
                val candidate = OverlayThemeResolver.resolve(
                    context = context,
                    preset = preset,
                    requestedMode = mode,
                    systemIsDark = systemIsDark,
                    revision = revisionCounter.get()
                )
                val current = _themeConfig.value
                if (!current.hasSameVisualValuesAs(candidate) || current.revision == 0L) {
                    val updated = candidate.copy(revision = revisionCounter.incrementAndGet())
                    _themeConfig.value = updated
                    onConfigChanged(updated)
                }
            }
        }
    }

    fun current(): OverlayThemeConfig = _themeConfig.value

    /**
     * Call from `Application.onConfigurationChanged` so System-mode and Material You
     * dynamic colors refresh immediately without restarting the monitoring service.
     */
    fun onSystemConfigurationChanged(newConfig: Configuration) {
        val isNight = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val previousNight = systemIsDarkFlow.value
        systemIsDarkFlow.value = isNight

        // Re-resolve synchronously whenever Android's night mode flips while System mode is active
        // (applies to both curated presets and Material You dynamic palettes).
        val current = _themeConfig.value
        if (current.requestedMode == ThemeMode.SYSTEM && isNight != previousNight) {
            val candidate = OverlayThemeResolver.resolve(
                context = context,
                preset = current.preset,
                requestedMode = current.requestedMode,
                systemIsDark = isNight,
                revision = revisionCounter.get()
            )
            if (!current.hasSameVisualValuesAs(candidate)) {
                val updated = candidate.copy(revision = revisionCounter.incrementAndGet())
                _themeConfig.value = updated
                onConfigChanged(updated)
            }
        }
    }
}
