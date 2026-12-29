package com.ishaan.shotbin.platform

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.net.toUri
import androidx.core.view.isVisible
import com.ishaan.shotbin.R
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.OverlayLayoutStyle
import com.ishaan.shotbin.data.preferences.PopupTimeoutBehaviour
import com.ishaan.shotbin.data.preferences.QuickRingHoldAction
import com.ishaan.shotbin.data.preferences.QuickRingSelectionState
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import com.ishaan.shotbin.ui.theme.DynamicThemeProvider
import com.ishaan.shotbin.ui.theme.OverlayThemeConfig
import com.ishaan.shotbin.ui.theme.OverlayThemeResolver
import com.ishaan.shotbin.ui.theme.ShotBinSemanticColors
import com.ishaan.shotbin.ui.theme.semanticColorsFrom
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Resolved Material 3 Expressive color palette for the floating decision card.
 */
data class OverlayPopupPalette(
    val cardSurface: Int,
    val cardStroke: Int,
    val dragHandle: Int,
    val badgeBg: Int,
    val badgeIcon: Int,
    val titleText: Int,
    val subtitleText: Int,
    val closeBg: Int,
    val closeTint: Int,
    val previewBg: Int,
    val previewStroke: Int,
    val trackBg: Int,
    val progressFill: Int,
    val keepBg: Int,
    val keepText: Int,
    val timerBg: Int,
    val timerText: Int,
    val deleteBg: Int,
    val deleteText: Int,
    val chipBg: Int,
    val chipText: Int,
    val chipStroke: Int,
    val queueBadgeBg: Int,
    val queueBadgeText: Int
) {
    companion object {
        /**
         * Builds the native View palette directly from the single shared [OverlayThemeConfig].
         * Does NOT independently recalculate `isDark` or re-read preferences.
         */
        fun fromThemeConfig(config: OverlayThemeConfig): OverlayPopupPalette = OverlayPopupPalette(
            cardSurface = config.cardSurface,
            cardStroke = withAlpha(config.outlineVariant, if (config.effectiveIsDark) 180 else 210),
            dragHandle = withAlpha(config.onSurfaceVariant, 110),
            badgeBg = config.primaryContainer,
            badgeIcon = config.onPrimaryContainer,
            titleText = config.onSurface,
            subtitleText = config.onSurfaceVariant,
            closeBg = config.closeSurface,
            closeTint = config.onSurfaceVariant,
            previewBg = config.previewSurface,
            previewStroke = withAlpha(config.outlineVariant, 140),
            trackBg = config.surfaceContainerHighest,
            progressFill = config.primary,
            keepBg = config.secondaryContainer,
            keepText = config.onSecondaryContainer,
            timerBg = config.primary,
            timerText = config.onPrimary,
            deleteBg = config.errorContainer,
            deleteText = config.onErrorContainer,
            chipBg = config.chipSurface,
            chipText = config.onSurface,
            chipStroke = withAlpha(config.outline, if (config.effectiveIsDark) 120 else 110),
            queueBadgeBg = config.tertiaryContainer,
            queueBadgeText = config.onTertiaryContainer
        )

        fun fromShotBinTheme(
            context: Context,
            preset: ThemePreset,
            themeMode: ThemeMode
        ): OverlayPopupPalette = fromThemeConfig(
            OverlayThemeResolver.resolve(
                context = context,
                preset = preset,
                requestedMode = themeMode
            )
        )

        fun fromColorScheme(
            scheme: ColorScheme,
            semantic: ShotBinSemanticColors = semanticColorsFrom(scheme),
            isDark: Boolean = isDarkColor(scheme.surface.toArgb())
        ): OverlayPopupPalette = fromThemeConfig(
            OverlayThemeConfig.fromColorScheme(
                scheme = scheme,
                preset = ThemePreset.LAVENDER_PULSE,
                requestedMode = if (isDark) ThemeMode.DARK else ThemeMode.LIGHT,
                effectiveIsDark = isDark
            )
        )

        private fun isDarkColor(argb: Int): Boolean {
            val r = ((argb shr 16) and 0xFF) / 255.0
            val g = ((argb shr 8) and 0xFF) / 255.0
            val b = (argb and 0xFF) / 255.0
            return (0.2126 * r + 0.7152 * g + 0.0722 * b) < 0.5
        }

        private fun withAlpha(argb: Int, alpha: Int): Int =
            (alpha.coerceIn(0, 255) shl 24) or (argb and 0x00FFFFFF)
    }
}

data class OverlayPopupDisplayOptions(
    val themePreset: ThemePreset = ThemePreset.LAVENDER_PULSE,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val themeConfig: OverlayThemeConfig? = null,
    val layoutStyle: OverlayLayoutStyle = OverlayLayoutStyle.DEFAULT,
    val defaultTimerMillis: Long = TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
    val timeoutBehaviour: PopupTimeoutBehaviour = PopupTimeoutBehaviour.DEFAULT,
    val timerChoicesMillis: List<Long> = TimerPresets.defaultCombination.durations,
    val selectedPresetName: String? = null,
    val savedCenterXFraction: Float? = null,
    val savedCenterYFraction: Float? = null,
    val queuePosition: Int = 1,
    val queueTotal: Int = 1,
    val isPreviewDemo: Boolean = false
)

sealed interface OverlayAttachResult {
    data object Attached : OverlayAttachResult
    data object PermissionDenied : OverlayAttachResult
    data class Failed(val reason: String) : OverlayAttachResult
}

/**
 * Displays ShotBin's modern, centered, draggable Material 3 Expressive floating screenshot
 * decision card when `SYSTEM_ALERT_WINDOW` is granted.
 *
 * Design & behavior guarantees:
 * - Centered by default in the usable screen area (respecting status bar, cutouts, nav bar, IME).
 * - Adapts automatically to all 6 curated ShotBin themes, Material You, and Light/Dark modes.
 * - Dedicated drag handle + header drag zone (never conflicts with action button taps).
 * - Persists last dragged position proportionally and re-clamps safely on rotation/resize/IME.
 * - Never steals input focus or dismisses an open keyboard (`FLAG_NOT_FOCUSABLE`).
 * - Confirms real WindowManager.addView() attachment on the main thread before reporting success,
 *   and cleans up partial views and countdown timers on any failure.
 * - Preserves exact ShotBin business rules: 5s timeout -> Keep, manual close -> Keep,
 *   Timer pauses auto-Keep cleanly, Keep / Timer / Delete execute existing lifecycle flows.
 */
open class OverlayPopupController(
    private val context: Context,
    private val overlayPermissionCheck: () -> Boolean = { Settings.canDrawOverlays(context) },
    private val windowAttacher: (WindowManager, View, WindowManager.LayoutParams) -> Unit = { wm, view, params ->
        wm.addView(view, params)
    }
) {

    companion object {
        const val TAG_ROOT = "shotbin_overlay_root"
        const val TAG_DRAG_HANDLE = "shotbin_overlay_drag_handle"
        const val TAG_CLOSE_BUTTON = "shotbin_overlay_close"
        const val TAG_PREVIEW_IMAGE = "shotbin_overlay_preview"
        const val TAG_COUNTDOWN_TEXT = "shotbin_overlay_countdown"
        const val TAG_TIMER_PANEL = "shotbin_overlay_timer_panel"
        const val TAG_KEEP_BUTTON = "shotbin_overlay_keep"
        const val TAG_TIMER_BUTTON = "shotbin_overlay_timer"
        const val TAG_QUICK_RING = "shotbin_overlay_quick_ring"
        const val TAG_DELETE_BUTTON = "shotbin_overlay_delete"
        const val TAG_CUSTOM_TIMER_BUTTON = "shotbin_overlay_custom_timer"
        const val TAG_TIMER_BACK_BUTTON = "shotbin_overlay_timer_back"
        const val TAG_CUSTOM_EDITOR_PANEL = "shotbin_overlay_custom_editor_panel"
        const val TAG_CUSTOM_DAYS_MINUS = "shotbin_overlay_custom_days_minus"
        const val TAG_CUSTOM_DAYS_VALUE = "shotbin_overlay_custom_days_value"
        const val TAG_CUSTOM_DAYS_PLUS = "shotbin_overlay_custom_days_plus"
        const val TAG_CUSTOM_HOURS_MINUS = "shotbin_overlay_custom_hours_minus"
        const val TAG_CUSTOM_HOURS_VALUE = "shotbin_overlay_custom_hours_value"
        const val TAG_CUSTOM_HOURS_PLUS = "shotbin_overlay_custom_hours_plus"
        const val TAG_CUSTOM_MINUTES_MINUS = "shotbin_overlay_custom_minutes_minus"
        const val TAG_CUSTOM_MINUTES_VALUE = "shotbin_overlay_custom_minutes_value"
        const val TAG_CUSTOM_MINUTES_PLUS = "shotbin_overlay_custom_minutes_plus"
        const val TAG_CUSTOM_DURATION_SUMMARY = "shotbin_overlay_custom_summary"
        const val TAG_CUSTOM_BACK_BUTTON = "shotbin_overlay_custom_back"
        const val TAG_CUSTOM_CONFIRM_BUTTON = "shotbin_overlay_custom_confirm"

        const val MAX_CUSTOM_DAYS = TimerPresets.MAX_CUSTOM_DAYS
        const val MAX_CUSTOM_HOURS = TimerPresets.MAX_CUSTOM_HOURS
        const val MAX_CUSTOM_MINUTES = TimerPresets.MAX_CUSTOM_MINUTES
        const val CUSTOM_MINUTE_STEP = TimerPresets.CUSTOM_MINUTE_STEP
        private const val MIN_VALID_DURATION_MILLIS = TimerPresets.MIN_DURATION_MILLIS

        internal fun normalizeCustomTimerComponents(initialDurationMillis: Long): Triple<Int, Int, Int> {
            val maxTotalMinutes = (MAX_CUSTOM_DAYS.toLong() * 24L * 60L) +
                (MAX_CUSTOM_HOURS.toLong() * 60L) +
                MAX_CUSTOM_MINUTES.toLong()
            val clampedMinutes = (initialDurationMillis / MIN_VALID_DURATION_MILLIS)
                .coerceIn(1L, maxTotalMinutes)

            var days = (clampedMinutes / (24L * 60L)).toInt().coerceIn(0, MAX_CUSTOM_DAYS)
            var hours = ((clampedMinutes % (24L * 60L)) / 60L).toInt().coerceIn(0, MAX_CUSTOM_HOURS)
            val rawMinutes = (clampedMinutes % 60L).toInt()
            var minutes = ((rawMinutes + (CUSTOM_MINUTE_STEP / 2)) / CUSTOM_MINUTE_STEP) * CUSTOM_MINUTE_STEP
            if (minutes >= 60) {
                minutes = 0
                if (hours < MAX_CUSTOM_HOURS) {
                    hours += 1
                } else if (days < MAX_CUSTOM_DAYS) {
                    days += 1
                    hours = 0
                } else {
                    hours = MAX_CUSTOM_HOURS
                    minutes = MAX_CUSTOM_MINUTES
                }
            }
            if (days == 0 && hours == 0 && minutes == 0) {
                minutes = CUSTOM_MINUTE_STEP
            }
            return Triple(days, hours, minutes)
        }

        internal fun computeCustomDurationMillis(days: Int, hours: Int, minutes: Int): Long? {
            if (days !in 0..MAX_CUSTOM_DAYS) return null
            if (hours !in 0..MAX_CUSTOM_HOURS) return null
            if (minutes !in 0..MAX_CUSTOM_MINUTES || minutes % CUSTOM_MINUTE_STEP != 0) return null
            val totalMinutes = (days.toLong() * 24L * 60L) + (hours.toLong() * 60L) + minutes.toLong()
            if (totalMinutes < 1L) return null
            return totalMinutes * MIN_VALID_DURATION_MILLIS
        }
    }

    interface Callbacks {
        fun onKeep(mediaStoreId: Long)
        fun onDelete(mediaStoreId: Long)
        fun onSelectTimer(mediaStoreId: Long, durationMillis: Long, isCustomSelection: Boolean = false)
        fun onPopupTimeout(mediaStoreId: Long)
        fun onPopupManualDismiss(mediaStoreId: Long)
        fun onPositionSaved(centerXFraction: Float, centerYFraction: Float) {}
        fun onAttachFailed(mediaStoreId: Long) {}
        fun onTimerStarted(mediaStoreId: Long) {}
        fun onHostRemovedWithoutDecision(mediaStoreId: Long) {}
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    @Volatile
    private var currentView: View? = null

    @Volatile
    private var currentParams: WindowManager.LayoutParams? = null

    @Volatile
    private var currentMediaId: Long? = null

    @Volatile
    private var activeTimer: CountDownTimer? = null

    @Volatile
    private var timerPausedForSelection: Boolean = false

    @Volatile
    private var liveThemeApplier: ((OverlayPopupPalette) -> Unit)? = null

    @Volatile
    private var pendingQuickRingFinalizer: (() -> Unit)? = null

    private fun animatorDurationScale(): Float = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }.getOrDefault(1f)

    private fun scaledDuration(baseMs: Long): Long =
        if (animatorDurationScale() <= 0f) 0L else baseMs

    /**
     * Re-tints an already-attached popup window in place from the shared [OverlayThemeConfig]
     * without detaching, resetting the 5-second countdown, or touching the decision queue.
     */
    fun updateThemeConfig(config: OverlayThemeConfig) {
        runOnMain {
            val applier = liveThemeApplier ?: return@runOnMain
            if (currentView == null) return@runOnMain
            val palette = OverlayPopupPalette.fromThemeConfig(config)
            if (com.ishaan.shotbin.BuildConfig.DEBUG) {
                android.util.Log.d(
                    "ShotBinOverlayTheme",
                    config.toDebugLogString("BACKGROUND_LIVE_UPDATE", currentMediaId?.toString() ?: "none")
                )
            }
            applier(palette)
        }
    }

    open fun canDrawOverlays(): Boolean = runCatching { overlayPermissionCheck() }.getOrDefault(false)

    open fun isShowing(): Boolean = currentView != null

    fun currentMediaStoreId(): Long? = currentMediaId

    fun isCountdownActive(): Boolean = activeTimer != null && !timerPausedForSelection

    internal fun currentViewForTesting(): View? = currentView

    internal fun currentLayoutParamsForTesting(): WindowManager.LayoutParams? = currentParams

    open fun dismissIfShowing(mediaStoreId: Long? = null) {
        runOnMain {
            if (mediaStoreId != null && currentMediaId != mediaStoreId) return@runOnMain
            removeCurrentViewImmediately()
        }
    }

    /**
     * Builds the WindowManager.LayoutParams used to attach the floating card without stealing
     * keyboard focus or interfering with outside touches.
     */
    fun createLayoutParams(
        metrics: PopupScreenMetrics,
        options: OverlayPopupDisplayOptions
    ): WindowManager.LayoutParams {
        if (options.layoutStyle == OverlayLayoutStyle.QUICK_RING) {
            val sizePx = dp(72)
            val placement = OverlayPopupBounds.computePlacement(
                metrics = metrics,
                cardHeightPx = sizePx,
                savedCenterXFraction = options.savedCenterXFraction,
                savedCenterYFraction = options.savedCenterYFraction
            )
            val (clampedX, clampedY) = OverlayPopupBounds.clampPosition(
                metrics = metrics,
                rawX = if (options.savedCenterXFraction != null) {
                    (metrics.usableLeftPx + (metrics.usableWidthPx - sizePx) * options.savedCenterXFraction).roundToInt()
                } else {
                    metrics.usableLeftPx + (metrics.usableWidthPx - sizePx) / 2
                },
                rawY = placement.y,
                cardWidthPx = sizePx,
                cardHeightPx = sizePx
            )
            return WindowManager.LayoutParams(
                sizePx,
                sizePx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = clampedX
                y = clampedY
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
            }
        }
        val placement = if (options.layoutStyle == OverlayLayoutStyle.BOTTOM_DOCK) {
            OverlayPopupBounds.computeBottomDockPlacement(metrics = metrics)
        } else {
            OverlayPopupBounds.computePlacement(
                metrics = metrics,
                savedCenterXFraction = options.savedCenterXFraction,
                savedCenterYFraction = options.savedCenterYFraction
            )
        }
        return WindowManager.LayoutParams(
            placement.cardWidthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = placement.x
            y = placement.y
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
        }
    }

    /**
     * Attaches the floating decision card on the main thread and suspends without blocking
     * until [WindowManager.addView] actually succeeds or fails. Completes at most once and
     * cleans up partial views, animations, and countdown timers on failure or cancellation.
     */
    open suspend fun showForScreenshotAndAwaitAttach(
        entity: ScreenshotEntity,
        options: OverlayPopupDisplayOptions = OverlayPopupDisplayOptions(),
        callbacks: Callbacks
    ): OverlayAttachResult {
        if (!canDrawOverlays()) return OverlayAttachResult.PermissionDenied

        return suspendCancellableCoroutine { cont ->
            val settled = AtomicBoolean(false)
            val attachRunnable = Runnable {
                if (!cont.isActive || !settled.compareAndSet(false, true)) {
                    return@Runnable
                }
                val result = attachPopupOnMain(entity, options, callbacks)
                if (cont.isActive) {
                    cont.resume(result)
                } else if (result is OverlayAttachResult.Attached) {
                    removeCurrentViewImmediately()
                }
            }

            cont.invokeOnCancellation {
                mainHandler.removeCallbacks(attachRunnable)
                if (settled.compareAndSet(false, true)) {
                    // Cancelled before attach executed; nothing attached.
                }
            }

            if (Looper.myLooper() == Looper.getMainLooper()) {
                attachRunnable.run()
            } else {
                val posted = mainHandler.post(attachRunnable)
                if (!posted && settled.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(OverlayAttachResult.Failed("MainHandlerPostFailed"))
                }
            }
        }
    }

    /**
     * Legacy non-suspending entry point retained for direct UI/preview/test callers.
     * Prefer [showForScreenshotAndAwaitAttach] for queue presentation where real attachment
     * confirmation is required before recording display diagnostics.
     */
    fun showForScreenshot(
        entity: ScreenshotEntity,
        options: OverlayPopupDisplayOptions = OverlayPopupDisplayOptions(),
        callbacks: Callbacks
    ): Boolean {
        if (!canDrawOverlays()) return false

        if (Looper.myLooper() == Looper.getMainLooper()) {
            val result = attachPopupOnMain(entity, options, callbacks)
            if (result !is OverlayAttachResult.Attached) {
                callbacks.onAttachFailed(entity.mediaStoreId)
                return false
            }
            return true
        }

        runOnMain {
            val result = attachPopupOnMain(entity, options, callbacks)
            if (result !is OverlayAttachResult.Attached) {
                callbacks.onAttachFailed(entity.mediaStoreId)
            }
        }
        return true
    }

    private fun attachPopupOnMain(
        entity: ScreenshotEntity,
        options: OverlayPopupDisplayOptions,
        callbacks: Callbacks
    ): OverlayAttachResult {
        if (!canDrawOverlays()) {
            removeCurrentViewImmediately()
            return OverlayAttachResult.PermissionDenied
        }

        removeCurrentViewImmediately()
        var createdView: View? = null
        val outcome = runCatching {
            val resolvedConfig = options.themeConfig ?: OverlayThemeResolver.resolve(
                context = context,
                preset = options.themePreset,
                requestedMode = options.themeMode
            )
            val palette = OverlayPopupPalette.fromThemeConfig(resolvedConfig)
            if (com.ishaan.shotbin.BuildConfig.DEBUG) {
                android.util.Log.d(
                    "ShotBinOverlayTheme",
                    resolvedConfig.toDebugLogString("BACKGROUND", options.layoutStyle.id)
                )
            }
            val metrics = OverlayPopupBounds.readScreenMetrics(
                windowManager = windowManager,
                density = context.resources.displayMetrics.density
            )
            val params = createLayoutParams(metrics, options)
            val popupView = if (options.layoutStyle == OverlayLayoutStyle.QUICK_RING) {
                buildQuickRingOnlyView(
                    entity = entity,
                    palette = palette,
                    params = params,
                    callbacks = callbacks
                )
            } else {
                buildPopupView(
                    entity = entity,
                    palette = palette,
                    options = options,
                    params = params,
                    callbacks = callbacks
                )
            }
            createdView = popupView

            windowAttacher(windowManager, popupView, params)
            currentView = popupView
            currentParams = params
            currentMediaId = entity.mediaStoreId

            // Smooth scale + fade entrance animation (respects reduced motion)
            val isQuickRing = options.layoutStyle == OverlayLayoutStyle.QUICK_RING
            val enterDuration = scaledDuration(if (isQuickRing) 210L else 220L)
            if (enterDuration == 0L) {
                popupView.alpha = 1f
                popupView.scaleX = 1f
                popupView.scaleY = 1f
            } else {
                popupView.alpha = 0f
                val startScale = if (isQuickRing) 0.84f else 0.93f
                popupView.scaleX = startScale
                popupView.scaleY = startScale
                popupView.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(enterDuration)
                    .setInterpolator(DecelerateInterpolator(1.6f))
                    .start()
            }
        }

        return if (outcome.isSuccess) {
            OverlayAttachResult.Attached
        } else {
            val err = outcome.exceptionOrNull()
            createdView?.let { partial ->
                partial.animate().setListener(null).cancel()
                runCatching { windowManager.removeView(partial) }
            }
            removeCurrentViewImmediately()
            OverlayAttachResult.Failed(err?.javaClass?.simpleName ?: "AttachFailed")
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildPopupView(
        entity: ScreenshotEntity,
        palette: OverlayPopupPalette,
        options: OverlayPopupDisplayOptions,
        params: WindowManager.LayoutParams,
        callbacks: Callbacks
    ): View {
        var userHasDragged = false
        var remainingMillis = ScreenshotLifecycleEngine.POPUP_AUTO_KEEP_TIMEOUT_MILLIS
        var actionCommitted = false

        val rootContainer = FrameLayout(context).apply {
            tag = TAG_ROOT
            clipChildren = false
            clipToPadding = false
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(palette.cardSurface)
                setStroke(dp(1), palette.cardStroke)
            }
            elevation = dp(14).toFloat()
            setPadding(dp(16), dp(8), dp(16), dp(14))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }

        fun commitAndDismiss(action: () -> Unit) {
            if (actionCommitted) return
            actionCommitted = true
            activeTimer?.cancel()
            activeTimer = null
            animateOutAndRemove(rootContainer) {
                action()
            }
        }

        // ---------------------------------------------------------------------
        // 1. Dedicated Drag Handle + Header (draggable without interfering with buttons)
        // ---------------------------------------------------------------------
        val dragZone = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            tag = TAG_DRAG_HANDLE
            contentDescription = "Drag handle. Drag to move floating screenshot card."
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Pill drag indicator centered at top
        val handleContainer = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(18)
            )
        }
        val handlePill = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(palette.dragHandle)
            }
            layoutParams = FrameLayout.LayoutParams(dp(40), dp(4), Gravity.CENTER)
        }
        handleContainer.addView(handlePill)
        dragZone.addView(handleContainer)

        // Header Row: ShotBin icon mark + Title (+ queue count) + Close button
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
                bottomMargin = dp(10)
            }
        }

        val brandMarkContainer = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(11).toFloat()
                setColor(palette.badgeBg)
            }
        }
        val brandIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_shotbin_notification)
            setColorFilter(palette.badgeIcon)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "ShotBin logo"
            layoutParams = FrameLayout.LayoutParams(
                dp(21),
                dp(21),
                Gravity.CENTER
            )
        }
        brandMarkContainer.addView(brandIcon)

        val titleColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply {
                marginStart = dp(10)
                marginEnd = dp(8)
            }
        }

        val titleLine = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleView = TextView(context).apply {
            text = if (options.isPreviewDemo) "Popup preview" else "Screenshot captured"
            setTextColor(palette.titleText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(Typeface.DEFAULT_BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleLine.addView(titleView)

        if (options.queueTotal > 1) {
            val queueBadge = TextView(context).apply {
                text = context.getString(R.string.overlay_queue_badge, options.queuePosition, options.queueTotal)
                setTextColor(palette.queueBadgeText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(Typeface.DEFAULT_BOLD)
                setPadding(dp(7), dp(2), dp(7), dp(2))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10).toFloat()
                    setColor(palette.queueBadgeBg)
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(6)
                }
            }
            titleLine.addView(queueBadge)
        }

        val timeoutSummaryLabel = when (options.timeoutBehaviour) {
            PopupTimeoutBehaviour.KEEP -> "No action = Keep"
            PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER ->
                "No action = Apply ${TimerPresets.formatDuration(options.defaultTimerMillis)} timer"
        }
        val timeoutStatusPillLabel = when (options.timeoutBehaviour) {
            PopupTimeoutBehaviour.KEEP -> context.getString(R.string.overlay_auto_keep)
            PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER -> "Auto-Timer"
        }
        val hintSubtitle = TextView(context).apply {
            text = timeoutSummaryLabel
            setTextColor(palette.subtitleText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        titleColumn.addView(titleLine)
        titleColumn.addView(hintSubtitle)

        val closeBtn = FrameLayout(context).apply {
            tag = TAG_CLOSE_BUTTON
            contentDescription = "Dismiss and keep screenshot"
            isClickable = true
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            val circle = TextView(context).apply {
                text = "✕"
                setTextColor(palette.closeTint)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(Typeface.DEFAULT_BOLD)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.closeBg)
                }
                layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
            }
            addView(circle)
            applyPressScale(this)
            setOnClickListener {
                commitAndDismiss { callbacks.onPopupManualDismiss(entity.mediaStoreId) }
            }
        }

        headerRow.addView(brandMarkContainer)
        headerRow.addView(titleColumn)
        headerRow.addView(closeBtn)
        dragZone.addView(headerRow)

        // Attach smooth, bounded drag tracking exclusively to dragZone (not buttons!)
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        var startRawX = 0f
        var startRawY = 0f
        var startParamX = 0
        var startParamY = 0
        var isDragging = false

        dragZone.setOnTouchListener { _, event ->
            val activeParams = currentParams ?: params
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startParamX = activeParams.x
                    startParamY = activeParams.y
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startRawX
                    val dy = event.rawY - startRawY
                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                        userHasDragged = true
                        rootContainer.animate().scaleX(1.015f).scaleY(1.015f).setDuration(90L).start()
                    }
                    if (isDragging) {
                        val metrics = OverlayPopupBounds.readScreenMetrics(
                            windowManager,
                            context.resources.displayMetrics.density
                        )
                        val widthPx = rootContainer.width.takeIf { it > 0 } ?: activeParams.width
                        val heightPx = rootContainer.height.takeIf { it > 0 }
                            ?: OverlayPopupBounds.estimatedCardHeightPx(metrics)
                        val (clampedX, clampedY) = OverlayPopupBounds.clampPosition(
                            metrics = metrics,
                            rawX = startParamX + dx.roundToInt(),
                            rawY = startParamY + dy.roundToInt(),
                            cardWidthPx = widthPx,
                            cardHeightPx = heightPx
                        )
                        activeParams.x = clampedX
                        activeParams.y = clampedY
                        runCatching { windowManager.updateViewLayout(rootContainer, activeParams) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        isDragging = false
                        rootContainer.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                        val metrics = OverlayPopupBounds.readScreenMetrics(
                            windowManager,
                            context.resources.displayMetrics.density
                        )
                        val widthPx = rootContainer.width.takeIf { it > 0 } ?: activeParams.width
                        val heightPx = rootContainer.height.takeIf { it > 0 }
                            ?: OverlayPopupBounds.estimatedCardHeightPx(metrics)
                        val (clampedX, clampedY) = OverlayPopupBounds.clampPosition(
                            metrics = metrics,
                            rawX = activeParams.x,
                            rawY = activeParams.y,
                            cardWidthPx = widthPx,
                            cardHeightPx = heightPx
                        )
                        activeParams.x = clampedX
                        activeParams.y = clampedY
                        runCatching { windowManager.updateViewLayout(rootContainer, activeParams) }

                        val (xFrac, yFrac) = OverlayPopupBounds.toNormalizedFractions(
                            metrics = metrics,
                            x = clampedX,
                            y = clampedY,
                            cardWidthPx = widthPx,
                            cardHeightPx = heightPx
                        )
                        callbacks.onPositionSaved(xFrac, yFrac)
                    }
                    true
                }
                else -> false
            }
        }

        // ---------------------------------------------------------------------
        // 2. Compact Rounded Media Preview
        // ---------------------------------------------------------------------
        val previewFrame = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(palette.previewBg)
                setStroke(dp(1), palette.previewStroke)
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(116)
            ).apply {
                bottomMargin = dp(12)
            }
        }

        val placeholderPaddingDp = when (options.layoutStyle) {
            OverlayLayoutStyle.BOTTOM_DOCK -> 10
            OverlayLayoutStyle.SPLIT_VIEW -> 24
            OverlayLayoutStyle.PREVIEW_FOCUS -> 36
            OverlayLayoutStyle.MINIMAL,
            OverlayLayoutStyle.QUICK_RING -> 0
        }
        val thumbView = ImageView(context).apply {
            tag = TAG_PREVIEW_IMAGE
            contentDescription = "Captured screenshot thumbnail"
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            // Lightweight placeholder icon until bitmap decodes off-thread
            setImageResource(R.drawable.ic_shotbin_notification)
            setColorFilter(palette.subtitleText)
            scaleType = ImageView.ScaleType.FIT_CENTER
            val pad = dp(placeholderPaddingDp)
            setPadding(pad, pad, pad, pad)
        }
        previewFrame.addView(thumbView)
        if (options.layoutStyle != OverlayLayoutStyle.MINIMAL) {
            loadPreviewThumbAsync(entity.contentUri, thumbView)
        }

        // ---------------------------------------------------------------------
        // 3. Countdown Text & Smooth Animated Rounded Progress Track
        // ---------------------------------------------------------------------
        val countdownRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6)
            }
        }

        val countdownText = TextView(context).apply {
            tag = TAG_COUNTDOWN_TEXT
            text = context.getString(R.string.overlay_keeping_in_initial)
            setTextColor(palette.titleText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(Typeface.DEFAULT_BOLD)
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        }

        val statusPill = TextView(context).apply {
            text = timeoutStatusPillLabel
            setTextColor(palette.subtitleText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(Typeface.DEFAULT_BOLD)
        }
        countdownRow.addView(countdownText)
        countdownRow.addView(statusPill)

        val progressTrack = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(palette.trackBg)
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(6)
            ).apply {
                bottomMargin = dp(12)
            }
        }

        val progressFill = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(palette.progressFill)
            }
            pivotX = 0f
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        progressTrack.addView(progressFill)

        // Countdown helper (pausable and cleanly restartable)
        fun startCountdown(durationMs: Long) {
            activeTimer?.cancel()
            timerPausedForSelection = false
            statusPill.text = timeoutStatusPillLabel
            progressTrack.visibility = View.VISIBLE
            val safeDuration = durationMs.coerceAtLeast(100L)
            activeTimer = object : CountDownTimer(safeDuration, 33L) {
                override fun onTick(millisUntilFinished: Long) {
                    remainingMillis = millisUntilFinished
                    val secs = millisUntilFinished / 1000.0
                    countdownText.text = when (options.timeoutBehaviour) {
                        PopupTimeoutBehaviour.KEEP ->
                            context.getString(R.string.overlay_keeping_in_seconds, secs)
                        PopupTimeoutBehaviour.APPLY_DEFAULT_TIMER ->
                            String.format(
                                Locale.getDefault(),
                                "Timer (%s) in %.1fs",
                                TimerPresets.formatDuration(options.defaultTimerMillis),
                                secs
                            )
                    }
                    val fraction = (millisUntilFinished.toFloat() /
                        ScreenshotLifecycleEngine.POPUP_AUTO_KEEP_TIMEOUT_MILLIS.toFloat())
                        .coerceIn(0f, 1f)
                    progressFill.scaleX = fraction
                }

                override fun onFinish() {
                    progressFill.scaleX = 0f
                    commitAndDismiss { callbacks.onPopupTimeout(entity.mediaStoreId) }
                }
            }.start()
        }

        fun pauseCountdownForTimerPicker() {
            activeTimer?.cancel()
            activeTimer = null
            timerPausedForSelection = true
            countdownText.text = context.getString(R.string.overlay_choose_expiry_timer)
            statusPill.text = context.getString(R.string.overlay_paused)
            progressTrack.visibility = View.GONE
        }

        // ---------------------------------------------------------------------
        // 4. Compact Expandable Timer Selection Panel & Inline Custom Editor
        // ---------------------------------------------------------------------
        val timerPanel = LinearLayout(context).apply {
            tag = TAG_TIMER_PANEL
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(10)
            }
        }

        val customEditorPanel = LinearLayout(context).apply {
            tag = TAG_CUSTOM_EDITOR_PANEL
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(palette.previewBg)
                setStroke(dp(1), palette.previewStroke)
            }
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val (initDays, initHours, initMinutes) = normalizeCustomTimerComponents(options.defaultTimerMillis)
        var customDays = initDays
        var customHours = initHours
        var customMinutes = initMinutes

        val customHeaderTitle = TextView(context).apply {
            text = context.getString(R.string.overlay_custom_duration)
            setTextColor(palette.titleText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(Typeface.DEFAULT_BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }

        val customSteppersRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }

        val customSummaryText = TextView(context).apply {
            tag = TAG_CUSTOM_DURATION_SUMMARY
            setTextColor(palette.timerText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(Typeface.DEFAULT_BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(palette.timerBg)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }

        val customActionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        lateinit var daysValueView: TextView
        lateinit var hoursValueView: TextView
        lateinit var minutesValueView: TextView
        lateinit var customConfirmBtn: TextView

        fun syncCustomEditorUi() {
            daysValueView.text = String.format(Locale.getDefault(), "%d", customDays)
            hoursValueView.text = String.format(Locale.getDefault(), "%d", customHours)
            minutesValueView.text = String.format(Locale.getDefault(), "%d", customMinutes)

            val validMillis = computeCustomDurationMillis(customDays, customHours, customMinutes)
            if (validMillis != null) {
                customSummaryText.text = context.getString(
                    R.string.overlay_expires_in,
                    TimerPresets.formatDuration(validMillis)
                )
                customSummaryText.setTextColor(palette.timerText)
                (customSummaryText.background as? GradientDrawable)?.setColor(palette.timerBg)
                customConfirmBtn.isEnabled = true
                customConfirmBtn.alpha = 1f
            } else {
                customSummaryText.text = context.getString(R.string.overlay_select_min_one_minute)
                customSummaryText.setTextColor(palette.deleteText)
                (customSummaryText.background as? GradientDrawable)?.setColor(palette.deleteBg)
                customConfirmBtn.isEnabled = false
                customConfirmBtn.alpha = 0.45f
            }
        }

        fun createStepperColumn(
            title: String,
            minusTag: String,
            valueTag: String,
            plusTag: String,
            startMarginDp: Int,
            endMarginDp: Int,
            onMinus: () -> Unit,
            onPlus: () -> Unit
        ): Pair<LinearLayout, TextView> {
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(palette.chipBg)
                    setStroke(dp(1), palette.chipStroke)
                }
                setPadding(dp(4), dp(6), dp(4), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    marginStart = dp(startMarginDp)
                    marginEnd = dp(endMarginDp)
                }
            }

            val labelView = TextView(context).apply {
                text = title
                setTextColor(palette.subtitleText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(Typeface.DEFAULT_BOLD)
                gravity = Gravity.CENTER
            }

            val controlsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(4)
                }
            }

            fun stepperButton(symbol: String, buttonTag: String, action: () -> Unit): TextView =
                TextView(context).apply {
                    tag = buttonTag
                    text = symbol
                    setTextColor(palette.titleText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setTypeface(Typeface.DEFAULT_BOLD)
                    gravity = Gravity.CENTER
                    minWidth = dp(28)
                    minHeight = dp(36)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(10).toFloat()
                        setColor(palette.closeBg)
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        dp(36),
                        1f
                    )
                    applyPressScale(this)
                    setOnClickListener { action() }
                }

            val minusBtn = stepperButton("−", minusTag, onMinus)
            val valueView = TextView(context).apply {
                tag = valueTag
                text = "0"
                setTextColor(palette.titleText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(Typeface.DEFAULT_BOLD)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1.1f
                )
            }
            val plusBtn = stepperButton("+", plusTag, onPlus)

            controlsRow.addView(minusBtn)
            controlsRow.addView(valueView)
            controlsRow.addView(plusBtn)
            column.addView(labelView)
            column.addView(controlsRow)
            return column to valueView
        }

        val (daysCol, daysVal) = createStepperColumn(
            title = "Days",
            minusTag = TAG_CUSTOM_DAYS_MINUS,
            valueTag = TAG_CUSTOM_DAYS_VALUE,
            plusTag = TAG_CUSTOM_DAYS_PLUS,
            startMarginDp = 0,
            endMarginDp = 3,
            onMinus = {
                if (customDays > 0) {
                    customDays -= 1
                    syncCustomEditorUi()
                }
            },
            onPlus = {
                if (customDays < MAX_CUSTOM_DAYS) {
                    customDays += 1
                    syncCustomEditorUi()
                }
            }
        )
        daysValueView = daysVal

        val (hoursCol, hoursVal) = createStepperColumn(
            title = "Hours",
            minusTag = TAG_CUSTOM_HOURS_MINUS,
            valueTag = TAG_CUSTOM_HOURS_VALUE,
            plusTag = TAG_CUSTOM_HOURS_PLUS,
            startMarginDp = 3,
            endMarginDp = 3,
            onMinus = {
                if (customHours > 0) {
                    customHours -= 1
                    syncCustomEditorUi()
                }
            },
            onPlus = {
                if (customHours < MAX_CUSTOM_HOURS) {
                    customHours += 1
                    syncCustomEditorUi()
                }
            }
        )
        hoursValueView = hoursVal

        val (minsCol, minsVal) = createStepperColumn(
            title = "Mins",
            minusTag = TAG_CUSTOM_MINUTES_MINUS,
            valueTag = TAG_CUSTOM_MINUTES_VALUE,
            plusTag = TAG_CUSTOM_MINUTES_PLUS,
            startMarginDp = 3,
            endMarginDp = 0,
            onMinus = {
                customMinutes = (customMinutes - CUSTOM_MINUTE_STEP).coerceAtLeast(0)
                syncCustomEditorUi()
            },
            onPlus = {
                customMinutes = (customMinutes + CUSTOM_MINUTE_STEP).coerceAtMost(MAX_CUSTOM_MINUTES)
                syncCustomEditorUi()
            }
        )
        minutesValueView = minsVal

        customSteppersRow.addView(daysCol)
        customSteppersRow.addView(hoursCol)
        customSteppersRow.addView(minsCol)

        val customBackBtn = createActionPill(
            label = "Back",
            bgColor = palette.chipBg,
            textColor = palette.chipText,
            strokeColor = palette.chipStroke,
            weight = 1f,
            minHeightDp = 44,
            startMarginDp = 0,
            endMarginDp = 4,
            testTag = TAG_CUSTOM_BACK_BUTTON
        ) {
            customEditorPanel.visibility = View.GONE
            timerPanel.visibility = View.VISIBLE
            actionsRow.visibility = View.VISIBLE
            pauseCountdownForTimerPicker()
        }

        customConfirmBtn = createActionPill(
            label = "Set Timer",
            bgColor = palette.timerBg,
            textColor = palette.timerText,
            strokeColor = null,
            weight = 1.4f,
            minHeightDp = 44,
            startMarginDp = 4,
            endMarginDp = 0,
            testTag = TAG_CUSTOM_CONFIRM_BUTTON
        ) {
            val validMillis = computeCustomDurationMillis(customDays, customHours, customMinutes)
                ?: return@createActionPill
            commitAndDismiss {
                callbacks.onSelectTimer(
                    mediaStoreId = entity.mediaStoreId,
                    durationMillis = validMillis,
                    isCustomSelection = true
                )
            }
        }

        syncCustomEditorUi()

        customActionsRow.addView(customBackBtn)
        customActionsRow.addView(customConfirmBtn)

        customEditorPanel.addView(customHeaderTitle)
        customEditorPanel.addView(customSteppersRow)
        customEditorPanel.addView(customSummaryText)
        customEditorPanel.addView(customActionsRow)

        val presetsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6)
            }
        }

        val choices = options.timerChoicesMillis
            .take(3)
            .ifEmpty { TimerPresets.defaultCombination.durations }

        choices.forEachIndexed { index, durationMillis ->
            val shortLabel = TimerPresets.formatDuration(durationMillis)
            val isDefaultChoice = durationMillis == options.defaultTimerMillis
            val chip = createActionPill(
                label = shortLabel,
                bgColor = if (isDefaultChoice) palette.timerBg else palette.chipBg,
                textColor = if (isDefaultChoice) palette.timerText else palette.chipText,
                strokeColor = if (isDefaultChoice) null else palette.chipStroke,
                weight = 1f,
                minHeightDp = 44,
                startMarginDp = if (index == 0) 0 else 4,
                endMarginDp = 4,
                testTag = "shotbin_overlay_preset_$shortLabel"
            ) {
                commitAndDismiss {
                    callbacks.onSelectTimer(
                        mediaStoreId = entity.mediaStoreId,
                        durationMillis = durationMillis,
                        isCustomSelection = false
                    )
                }
            }
            presetsRow.addView(chip)
        }

        val customChip = createActionPill(
            label = "Custom…",
            bgColor = palette.chipBg,
            textColor = palette.chipText,
            strokeColor = palette.chipStroke,
            weight = 1.2f,
            minHeightDp = 44,
            startMarginDp = 4,
            endMarginDp = 0,
            testTag = TAG_CUSTOM_TIMER_BUTTON
        ) {
            pauseCountdownForTimerPicker()
            countdownText.text = context.getString(R.string.overlay_custom_duration)
            timerPanel.visibility = View.GONE
            actionsRow.visibility = View.GONE
            syncCustomEditorUi()
            customEditorPanel.alpha = 0f
            customEditorPanel.visibility = View.VISIBLE
            customEditorPanel.animate().alpha(1f).setDuration(160L).start()
        }
        presetsRow.addView(customChip)

        val timerBackButton = TextView(context).apply {
            tag = TAG_TIMER_BACK_BUTTON
            text = context.getString(R.string.overlay_back_to_actions)
            setTextColor(palette.subtitleText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(Typeface.DEFAULT_BOLD)
            gravity = Gravity.CENTER
            minHeight = dp(40)
            setOnClickListener {
                timerPanel.visibility = View.GONE
                customEditorPanel.visibility = View.GONE
                actionsRow.visibility = View.VISIBLE
                startCountdown(remainingMillis.coerceAtLeast(1_500L))
            }
        }

        timerPanel.addView(presetsRow)
        timerPanel.addView(timerBackButton)

        // ---------------------------------------------------------------------
        // 5. Primary Actions Row: Keep (positive), Timer (secondary), Delete (destructive)
        // ---------------------------------------------------------------------
        val keepBtn = createActionPill(
            label = "Keep",
            bgColor = palette.keepBg,
            textColor = palette.keepText,
            strokeColor = null,
            weight = 1f,
            minHeightDp = 48,
            startMarginDp = 0,
            endMarginDp = 4,
            testTag = TAG_KEEP_BUTTON
        ) {
            commitAndDismiss { callbacks.onKeep(entity.mediaStoreId) }
        }

        val timerBtn = createActionPill(
            label = "Timer",
            bgColor = palette.timerBg,
            textColor = palette.timerText,
            strokeColor = null,
            weight = 1f,
            minHeightDp = 48,
            startMarginDp = 4,
            endMarginDp = 4,
            testTag = TAG_TIMER_BUTTON
        ) {
            if (timerPanel.isVisible || customEditorPanel.isVisible) {
                timerPanel.visibility = View.GONE
                customEditorPanel.visibility = View.GONE
                actionsRow.visibility = View.VISIBLE
                startCountdown(remainingMillis.coerceAtLeast(1_500L))
            } else {
                pauseCountdownForTimerPicker()
                timerPanel.alpha = 0f
                timerPanel.visibility = View.VISIBLE
                timerPanel.animate().alpha(1f).setDuration(180L).start()
            }
        }

        val deleteBtn = createActionPill(
            label = "Delete",
            bgColor = palette.deleteBg,
            textColor = palette.deleteText,
            strokeColor = null,
            weight = 1f,
            minHeightDp = 48,
            startMarginDp = 4,
            endMarginDp = 0,
            testTag = TAG_DELETE_BUTTON
        ) {
            commitAndDismiss { callbacks.onDelete(entity.mediaStoreId) }
        }

        actionsRow.addView(keepBtn)
        actionsRow.addView(timerBtn)
        actionsRow.addView(deleteBtn)

        val layoutApplied = runCatching {
            when (options.layoutStyle) {
                OverlayLayoutStyle.MINIMAL -> {
                    // Intentionally omits screenshot preview for the smallest footprint.
                    card.addView(dragZone)
                    card.addView(countdownRow)
                    card.addView(progressTrack)
                    card.addView(timerPanel)
                    card.addView(customEditorPanel)
                    card.addView(actionsRow)
                }
                OverlayLayoutStyle.SPLIT_VIEW -> {
                    val screenMetrics = OverlayPopupBounds.readScreenMetrics(
                        windowManager = windowManager,
                        density = context.resources.displayMetrics.density
                    )
                    val isNarrow = screenMetrics.usableWidthPx < dp(320)
                    if (isNarrow) {
                        card.addView(dragZone)
                        previewFrame.layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(92)
                        ).apply { bottomMargin = dp(10) }
                        card.addView(previewFrame)
                        card.addView(countdownRow)
                        card.addView(progressTrack)
                        card.addView(timerPanel)
                        card.addView(customEditorPanel)
                        card.addView(actionsRow)
                    } else {
                        card.addView(dragZone)
                        val splitRow = LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = dp(10) }
                        }
                        previewFrame.layoutParams = LinearLayout.LayoutParams(
                            dp(96),
                            dp(132)
                        ).apply { marginEnd = dp(10) }
                        val rightColumn = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(
                                0,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                1f
                            )
                        }
                        rightColumn.addView(countdownRow)
                        rightColumn.addView(progressTrack)
                        val fileLabel = TextView(context).apply {
                            text = entity.displayName.ifBlank { "Screenshot" }
                            setTextColor(palette.subtitleText)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                            maxLines = 2
                            ellipsize = TextUtils.TruncateAt.END
                        }
                        rightColumn.addView(fileLabel)
                        splitRow.addView(previewFrame)
                        splitRow.addView(rightColumn)
                        card.addView(splitRow)
                        card.addView(timerPanel)
                        card.addView(customEditorPanel)
                        card.addView(actionsRow)
                    }
                }
                OverlayLayoutStyle.PREVIEW_FOCUS -> {
                    val screenMetrics = OverlayPopupBounds.readScreenMetrics(
                        windowManager = windowManager,
                        density = context.resources.displayMetrics.density
                    )
                    val maxPreviewPx = (screenMetrics.usableHeightPx * 0.28f).roundToInt()
                        .coerceIn(dp(116), dp(176))
                    previewFrame.layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        maxPreviewPx
                    ).apply { bottomMargin = dp(10) }
                    card.addView(dragZone)
                    card.addView(previewFrame)
                    val fileLabel = TextView(context).apply {
                        text = entity.displayName.ifBlank { "Screenshot" }
                        setTextColor(palette.subtitleText)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(6) }
                    }
                    card.addView(fileLabel)
                    card.addView(countdownRow)
                    card.addView(progressTrack)
                    card.addView(timerPanel)
                    card.addView(customEditorPanel)
                    card.addView(actionsRow)
                }
                OverlayLayoutStyle.BOTTOM_DOCK -> {
                    val dockTopRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(8) }
                    }
                    previewFrame.layoutParams = LinearLayout.LayoutParams(
                        dp(48),
                        dp(48)
                    ).apply { marginEnd = dp(10) }
                    val dockTitleCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f
                        )
                    }
                    val dockTitle = TextView(context).apply {
                        text = if (options.isPreviewDemo) "Popup preview" else "Screenshot captured"
                        setTextColor(palette.titleText)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                        setTypeface(Typeface.DEFAULT_BOLD)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }
                    dockTitleCol.addView(dockTitle)
                    dockTitleCol.addView(countdownRow)
                    (closeBtn.parent as? android.view.ViewGroup)?.removeView(closeBtn)
                    dockTopRow.addView(previewFrame)
                    dockTopRow.addView(dockTitleCol)
                    dockTopRow.addView(closeBtn)
                    card.addView(dockTopRow)
                    card.addView(progressTrack)
                    card.addView(timerPanel)
                    card.addView(customEditorPanel)
                    card.addView(actionsRow)
                }
                OverlayLayoutStyle.QUICK_RING -> Unit // Handled by buildQuickRingOnlyView()
            }
        }
        if (layoutApplied.isFailure) {
            android.util.Log.w(
                "ShotBinOverlay",
                "Failed to render layout=${options.layoutStyle.id}; falling back to default"
            )
            card.removeAllViews()
            listOf(dragZone, previewFrame, countdownRow, progressTrack, timerPanel, customEditorPanel, actionsRow)
                .forEach { v ->
                    (v.parent as? android.view.ViewGroup)?.removeView(v)
                    card.addView(v)
                }
        }
        rootContainer.addView(card)

        // Register in-place theme updater so live theme changes never reset countdown or queue state.
        liveThemeApplier = { p ->
            (card.background as? GradientDrawable)?.apply {
                setColor(p.cardSurface)
                setStroke(dp(1), p.cardStroke)
            }
            (handlePill.background as? GradientDrawable)?.setColor(p.dragHandle)
            (brandMarkContainer.background as? GradientDrawable)?.setColor(p.badgeBg)
            brandIcon.setColorFilter(p.badgeIcon)
            titleView.setTextColor(p.titleText)
            hintSubtitle.setTextColor(p.subtitleText)
            (previewFrame.background as? GradientDrawable)?.apply {
                setColor(p.previewBg)
                setStroke(dp(1), p.previewStroke)
            }
            countdownText.setTextColor(p.titleText)
            statusPill.setTextColor(p.subtitleText)
            (progressTrack.background as? GradientDrawable)?.setColor(p.trackBg)
            (progressFill.background as? GradientDrawable)?.setColor(p.progressFill)
            (keepBtn.background as? GradientDrawable)?.setColor(p.keepBg)
            keepBtn.setTextColor(p.keepText)
            (timerBtn.background as? GradientDrawable)?.setColor(p.timerBg)
            timerBtn.setTextColor(p.timerText)
            (deleteBtn.background as? GradientDrawable)?.setColor(p.deleteBg)
            deleteBtn.setTextColor(p.deleteText)
        }

        // Re-center accurately once actual height is measured and re-clamp on insets/rotation changes
        var settledInitialHeight = false
        fun updateBoundsForCurrentMetrics() {
            val activeParams = currentParams ?: return
            if (currentView !== rootContainer) return
            val measuredHeight = rootContainer.height
            if (measuredHeight <= 0) return

            val metrics = OverlayPopupBounds.readScreenMetrics(
                windowManager = windowManager,
                density = context.resources.displayMetrics.density
            )
            val widthPx = OverlayPopupBounds.computeCardWidthPx(metrics)
            activeParams.width = widthPx

            if (!userHasDragged && !settledInitialHeight) {
                settledInitialHeight = true
                val placement = if (options.layoutStyle == OverlayLayoutStyle.BOTTOM_DOCK) {
                    OverlayPopupBounds.computeBottomDockPlacement(
                        metrics = metrics,
                        cardHeightPx = measuredHeight
                    )
                } else {
                    OverlayPopupBounds.computePlacement(
                        metrics = metrics,
                        cardHeightPx = measuredHeight,
                        savedCenterXFraction = options.savedCenterXFraction,
                        savedCenterYFraction = options.savedCenterYFraction
                    )
                }
                activeParams.x = placement.x
                activeParams.y = placement.y
            } else {
                val (clampedX, clampedY) = OverlayPopupBounds.clampPosition(
                    metrics = metrics,
                    rawX = activeParams.x,
                    rawY = activeParams.y,
                    cardWidthPx = widthPx,
                    cardHeightPx = measuredHeight
                )
                activeParams.x = clampedX
                activeParams.y = clampedY
            }
            runCatching { windowManager.updateViewLayout(rootContainer, activeParams) }
        }

        rootContainer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateBoundsForCurrentMetrics()
        }
        rootContainer.setOnApplyWindowInsetsListener { view, insets ->
            updateBoundsForCurrentMetrics()
            insets
        }

        rootContainer.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if (!actionCommitted && !timerPausedForSelection && activeTimer == null) {
                    startCountdown(ScreenshotLifecycleEngine.POPUP_AUTO_KEEP_TIMEOUT_MILLIS)
                    callbacks.onTimerStarted(entity.mediaStoreId)
                }
            }

            override fun onViewDetachedFromWindow(v: View) {
                activeTimer?.cancel()
                activeTimer = null
                if (!actionCommitted) {
                    callbacks.onHostRemovedWithoutDecision(entity.mediaStoreId)
                }
            }
        })
        return rootContainer
    }

    /**
     * Builds the standalone floating circular Quick Ring overlay with ZERO surrounding card,
     * header, preview, buttons, or visible countdown bar.
     *
     * Internally preserves the existing 5-second timeout: if the user held to confirm a duration,
     * that duration is scheduled through [Callbacks.onSelectTimer]; otherwise [Callbacks.onPopupTimeout]
     * executes the existing auto-Keep / configurable timeout path.
     */
    private fun buildQuickRingOnlyView(
        entity: ScreenshotEntity,
        palette: OverlayPopupPalette,
        params: WindowManager.LayoutParams,
        callbacks: Callbacks
    ): View {
        var quickRingState = QuickRingSelectionState.initial(entity.mediaStoreId)
        var actionCommitted = false
        var visualDismissed = false
        var startParamX = params.x
        var startParamY = params.y
        val sizePx = dp(72)

        lateinit var ringView: QuickRingNativeView

        fun finalizeActionOnce() {
            if (actionCommitted) return
            actionCommitted = true
            pendingQuickRingFinalizer = null
            activeTimer?.cancel()
            activeTimer = null
            val confirmed = quickRingState
                .takeIf { it.mediaStoreId == entity.mediaStoreId }
                ?.confirmedPreset
            if (confirmed != null) {
                callbacks.onSelectTimer(
                    mediaStoreId = entity.mediaStoreId,
                    durationMillis = confirmed.durationMillis,
                    isCustomSelection = false
                )
            } else {
                callbacks.onPopupTimeout(entity.mediaStoreId)
            }
        }

        fun dismissVisualOnlyAfterConfirm() {
            if (visualDismissed || actionCommitted) return
            visualDismissed = true
            pendingQuickRingFinalizer = { finalizeActionOnce() }
            ringView.isEnabled = false

            // Detach visible window quickly (~120ms) while preserving activeTimer to its original 5s deadline.
            val targetView = ringView
            if (currentView === targetView) {
                currentView = null
                currentParams = null
                currentMediaId = null
                liveThemeApplier = null
            }

            val exitMs = scaledDuration(120L)
            if (exitMs == 0L) {
                targetView.cancelForDismissOrSwitch()
                runCatching { windowManager.removeView(targetView) }
                return
            }

            var removed = false
            fun finishRemove() {
                if (removed) return
                removed = true
                targetView.cancelForDismissOrSwitch()
                runCatching { windowManager.removeView(targetView) }
            }
            targetView.animate()
                .alpha(0f)
                .scaleX(0.88f)
                .scaleY(0.88f)
                .setDuration(exitMs)
                .setListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) = finishRemove()
                    override fun onAnimationCancel(animation: android.animation.Animator) = finishRemove()
                })
                .start()
        }

        fun commitAndDismiss(action: () -> Unit) {
            if (actionCommitted) return
            actionCommitted = true
            pendingQuickRingFinalizer = null
            ringView.cancelForDismissOrSwitch()
            activeTimer?.cancel()
            activeTimer = null
            if (visualDismissed) {
                action()
            } else {
                visualDismissed = true
                animateOutAndRemove(ringView, exitDurationMs = 120L, endScale = 0.88f) {
                    action()
                }
            }
        }

        ringView = QuickRingNativeView(
            context = context,
            palette = palette,
            onCyclePreset = {},
            onConfirmPreset = {},
            onDragStart = {
                val activeParams = currentParams ?: params
                startParamX = activeParams.x
                startParamY = activeParams.y
                ringView.animate().scaleX(1.06f).scaleY(1.06f).setDuration(90L).start()
            },
            onDragBy = { dx, dy ->
                val activeParams = currentParams ?: params
                val metrics = OverlayPopupBounds.readScreenMetrics(
                    windowManager,
                    context.resources.displayMetrics.density
                )
                val (clampedX, clampedY) = OverlayPopupBounds.clampPosition(
                    metrics = metrics,
                    rawX = startParamX + dx.roundToInt(),
                    rawY = startParamY + dy.roundToInt(),
                    cardWidthPx = sizePx,
                    cardHeightPx = sizePx
                )
                activeParams.x = clampedX
                activeParams.y = clampedY
                runCatching { windowManager.updateViewLayout(ringView, activeParams) }
            },
            onDragEnd = {
                ringView.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                val activeParams = currentParams ?: params
                val metrics = OverlayPopupBounds.readScreenMetrics(
                    windowManager,
                    context.resources.displayMetrics.density
                )
                val (clampedX, clampedY) = OverlayPopupBounds.clampPosition(
                    metrics = metrics,
                    rawX = activeParams.x,
                    rawY = activeParams.y,
                    cardWidthPx = sizePx,
                    cardHeightPx = sizePx
                )
                activeParams.x = clampedX
                activeParams.y = clampedY
                runCatching { windowManager.updateViewLayout(ringView, activeParams) }

                val (xFrac, yFrac) = OverlayPopupBounds.toNormalizedFractions(
                    metrics = metrics,
                    x = clampedX,
                    y = clampedY,
                    cardWidthPx = sizePx,
                    cardHeightPx = sizePx
                )
                callbacks.onPositionSaved(xFrac, yFrac)
            }
        ).apply {
            tag = TAG_QUICK_RING
            bindState(
                preset = quickRingState.selectedPreset,
                confirmed = quickRingState.isCurrentSelectionConfirmed
            )
        }

        ringView.onCyclePreset = {
            if (!actionCommitted &&
                !visualDismissed &&
                !quickRingState.isSaved &&
                currentMediaId == entity.mediaStoreId
            ) {
                // First tap immediately stops/cancels the 5-second auto-Keep countdown (manual mode).
                activeTimer?.cancel()
                activeTimer = null
                ringView.setCountdownVisible(false)
                quickRingState = quickRingState.cycleNext()
                ringView.bindState(
                    preset = quickRingState.selectedPreset,
                    confirmed = quickRingState.isCurrentSelectionConfirmed,
                    saveSelected = quickRingState.isSaveSelected
                )
            }
        }
        ringView.onConfirmPreset = {
            if (!actionCommitted &&
                !visualDismissed &&
                currentMediaId == entity.mediaStoreId
            ) {
                val result = quickRingState.tryExecuteHoldAction()
                if (result != null) {
                    val (nextState, holdAction) = result
                    quickRingState = nextState
                    commitAndDismiss {
                        when (holdAction) {
                            is QuickRingHoldAction.ScheduleDuration ->
                                callbacks.onSelectTimer(
                                    mediaStoreId = entity.mediaStoreId,
                                    durationMillis = holdAction.preset.durationMillis,
                                    isCustomSelection = false
                                )
                            QuickRingHoldAction.KeepPermanently ->
                                callbacks.onKeep(entity.mediaStoreId)
                        }
                    }
                }
            }
        }

        liveThemeApplier = { p ->
            ringView.updateTheme(p)
        }

        ringView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if (!actionCommitted && activeTimer == null) {
                    val totalMs = ScreenshotLifecycleEngine.POPUP_AUTO_KEEP_TIMEOUT_MILLIS.toFloat()
                    ringView.setCountdownProgress(1f)
                    activeTimer = object : CountDownTimer(
                        ScreenshotLifecycleEngine.POPUP_AUTO_KEEP_TIMEOUT_MILLIS,
                        16L
                    ) {
                        override fun onTick(millisUntilFinished: Long) {
                            ringView.setCountdownProgress(millisUntilFinished.toFloat() / totalMs)
                        }
                        override fun onFinish() {
                            if (actionCommitted || quickRingState.isManualMode || quickRingState.isSaved) {
                                return
                            }
                            ringView.setCountdownProgress(0f)
                            commitAndDismiss {
                                callbacks.onPopupTimeout(entity.mediaStoreId)
                            }
                        }
                    }.start()
                    callbacks.onTimerStarted(entity.mediaStoreId)
                }
            }

            override fun onViewDetachedFromWindow(v: View) {
                ringView.cancelForDismissOrSwitch()
                if (!visualDismissed) {
                    activeTimer?.cancel()
                    activeTimer = null
                    if (!actionCommitted) {
                        callbacks.onHostRemovedWithoutDecision(entity.mediaStoreId)
                    }
                }
            }
        })

        return ringView
    }

    private fun createActionPill(
        label: String,
        bgColor: Int,
        textColor: Int,
        strokeColor: Int?,
        weight: Float,
        minHeightDp: Int,
        startMarginDp: Int,
        endMarginDp: Int,
        testTag: String,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            tag = testTag
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(Typeface.DEFAULT_BOLD)
            gravity = Gravity.CENTER
            minHeight = dp(minHeightDp)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(bgColor)
                if (strokeColor != null) {
                    setStroke(dp(1), strokeColor)
                }
            }
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                weight
            ).apply {
                marginStart = dp(startMarginDp)
                marginEnd = dp(endMarginDp)
            }
            applyPressScale(this)
            setOnClickListener { onClick() }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun applyPressScale(view: View) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80L).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                }
            }
            false // Preserve click handling
        }
    }

    private fun animateOutAndRemove(
        targetView: View,
        exitDurationMs: Long = 140L,
        endScale: Float = 0.94f,
        onRemoved: () -> Unit
    ) {
        if (currentView !== targetView) {
            onRemoved()
            return
        }
        activeTimer?.cancel()
        activeTimer = null
        timerPausedForSelection = false

        // Mark detached immediately so next queued item never collides with exit animation
        currentView = null
        currentParams = null
        currentMediaId = null
        liveThemeApplier = null

        var finished = false
        fun finishCleanup() {
            if (finished) return
            finished = true
            runCatching { windowManager.removeView(targetView) }
            onRemoved()
        }

        val duration = scaledDuration(exitDurationMs)
        if (duration == 0L) {
            finishCleanup()
            return
        }

        targetView.animate()
            .alpha(0f)
            .scaleX(endScale)
            .scaleY(endScale)
            .setDuration(duration)
            .setListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    finishCleanup()
                }

                override fun onAnimationCancel(animation: android.animation.Animator) {
                    finishCleanup()
                }
            })
            .start()
    }

    private fun removeCurrentViewImmediately() {
        val pending = pendingQuickRingFinalizer
        pendingQuickRingFinalizer = null
        if (pending != null) {
            pending()
        }
        activeTimer?.cancel()
        activeTimer = null
        timerPausedForSelection = false
        currentView?.let { view ->
            view.animate().setListener(null).cancel()
            runCatching { windowManager.removeView(view) }
        }
        currentView = null
        currentParams = null
        currentMediaId = null
        liveThemeApplier = null
    }

    private fun loadPreviewThumbAsync(uriString: String, targetView: ImageView) {
        if (uriString.isBlank() || uriString.startsWith("shotbin://")) return
        thread(name = "ShotBinPopupThumb", isDaemon = true) {
            val bitmap = decodePreviewThumb(uriString)
            if (bitmap != null) {
                mainHandler.post {
                    if (currentView != null && targetView.isAttachedToWindow) {
                        targetView.clearColorFilter()
                        targetView.setPadding(0, 0, 0, 0)
                        targetView.scaleType = ImageView.ScaleType.CENTER_CROP
                        targetView.setImageBitmap(bitmap)
                    }
                }
            }
        }
    }

    private fun decodePreviewThumb(uriString: String): Bitmap? {
        return runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, uriString.toUri())
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val maxDim = maxOf(info.size.width, info.size.height).coerceAtLeast(1)
                decoder.setTargetSampleSize((maxDim / 360).coerceAtLeast(1))
            }
        }.getOrNull()
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}
