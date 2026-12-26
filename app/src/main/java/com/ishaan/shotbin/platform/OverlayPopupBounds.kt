package com.ishaan.shotbin.platform

import android.view.WindowInsets
import android.view.WindowManager
import kotlin.math.roundToInt

/**
 * Display and system-bar/keyboard inset geometry for positioning the floating decision card.
 */
data class PopupScreenMetrics(
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val insetLeftPx: Int,
    val insetTopPx: Int,
    val insetRightPx: Int,
    val insetBottomPx: Int,
    val density: Float
) {
    val edgeMarginPx: Int
        get() = (12f * density).roundToInt().coerceAtLeast(8)

    val usableLeftPx: Int
        get() = (insetLeftPx + edgeMarginPx).coerceAtMost((screenWidthPx - 1).coerceAtLeast(0))

    val usableTopPx: Int
        get() = (insetTopPx + edgeMarginPx).coerceAtMost((screenHeightPx - 1).coerceAtLeast(0))

    val usableRightPx: Int
        get() = (screenWidthPx - insetRightPx - edgeMarginPx).coerceAtLeast(usableLeftPx)

    val usableBottomPx: Int
        get() = (screenHeightPx - insetBottomPx - edgeMarginPx).coerceAtLeast(usableTopPx)

    val usableWidthPx: Int
        get() = (usableRightPx - usableLeftPx).coerceAtLeast(0)

    val usableHeightPx: Int
        get() = (usableBottomPx - usableTopPx).coerceAtLeast(0)
}

data class PopupPlacement(
    val x: Int,
    val y: Int,
    val cardWidthPx: Int
)

/**
 * Pure geometry and boundary-clamping engine for ShotBin's centered, draggable floating card.
 *
 * Guarantees:
 * - Fresh installations default to the exact center of the usable screen area.
 * - Status bar, navigation bar, display cutouts, and visible IME keyboards are respected.
 * - Saved positions are restored proportionally and clamped within the new usable area after
 *   rotation, foldable transitions, or keyboard appearance.
 */
object OverlayPopupBounds {

    private const val MAX_CARD_WIDTH_DP = 344f
    private const val MIN_CARD_WIDTH_DP = 248f
    private const val ESTIMATED_CARD_HEIGHT_DP = 316f

    fun computeCardWidthPx(metrics: PopupScreenMetrics): Int {
        val maxPx = (MAX_CARD_WIDTH_DP * metrics.density).roundToInt()
        val minPx = (MIN_CARD_WIDTH_DP * metrics.density).roundToInt()
        val available = metrics.usableWidthPx.coerceAtLeast(1)
        return available.coerceAtMost(maxPx).coerceAtLeast(minPx.coerceAtMost(available))
    }

    fun estimatedCardHeightPx(metrics: PopupScreenMetrics): Int =
        (ESTIMATED_CARD_HEIGHT_DP * metrics.density).roundToInt()

    fun computePlacement(
        metrics: PopupScreenMetrics,
        cardHeightPx: Int = estimatedCardHeightPx(metrics),
        savedCenterXFraction: Float? = null,
        savedCenterYFraction: Float? = null
    ): PopupPlacement {
        val cardWidthPx = computeCardWidthPx(metrics)
        val effectiveHeight = cardHeightPx.coerceAtLeast(1)
        val maxTravelX = (metrics.usableWidthPx - cardWidthPx).coerceAtLeast(0)
        val maxTravelY = (metrics.usableHeightPx - effectiveHeight).coerceAtLeast(0)

        val xFraction = savedCenterXFraction?.coerceIn(0f, 1f) ?: 0.5f
        val yFraction = savedCenterYFraction?.coerceIn(0f, 1f) ?: 0.5f

        val rawX = metrics.usableLeftPx + (maxTravelX * xFraction).roundToInt()
        val rawY = metrics.usableTopPx + (maxTravelY * yFraction).roundToInt()

        val clamped = clampPosition(
            metrics = metrics,
            rawX = rawX,
            rawY = rawY,
            cardWidthPx = cardWidthPx,
            cardHeightPx = effectiveHeight
        )
        return PopupPlacement(
            x = clamped.first,
            y = clamped.second,
            cardWidthPx = cardWidthPx
        )
    }

    fun computeBottomDockPlacement(
        metrics: PopupScreenMetrics,
        cardHeightPx: Int = estimatedCardHeightPx(metrics)
    ): PopupPlacement {
        val cardWidthPx = computeCardWidthPx(metrics)
        val effectiveHeight = cardHeightPx.coerceAtLeast(1)
        val rawX = metrics.usableLeftPx + ((metrics.usableWidthPx - cardWidthPx).coerceAtLeast(0) / 2)
        val rawY = metrics.usableBottomPx - effectiveHeight
        val clamped = clampPosition(
            metrics = metrics,
            rawX = rawX,
            rawY = rawY,
            cardWidthPx = cardWidthPx,
            cardHeightPx = effectiveHeight
        )
        return PopupPlacement(
            x = clamped.first,
            y = clamped.second,
            cardWidthPx = cardWidthPx
        )
    }

    fun clampPosition(
        metrics: PopupScreenMetrics,
        rawX: Int,
        rawY: Int,
        cardWidthPx: Int,
        cardHeightPx: Int
    ): Pair<Int, Int> {
        val minX = metrics.usableLeftPx
        val maxX = (metrics.usableRightPx - cardWidthPx).coerceAtLeast(minX)
        val minY = metrics.usableTopPx
        val maxY = (metrics.usableBottomPx - cardHeightPx).coerceAtLeast(minY)
        return rawX.coerceIn(minX, maxX) to rawY.coerceIn(minY, maxY)
    }

    fun toNormalizedFractions(
        metrics: PopupScreenMetrics,
        x: Int,
        y: Int,
        cardWidthPx: Int,
        cardHeightPx: Int
    ): Pair<Float, Float> {
        val maxTravelX = (metrics.usableWidthPx - cardWidthPx).coerceAtLeast(0)
        val maxTravelY = (metrics.usableHeightPx - cardHeightPx).coerceAtLeast(0)
        val xFraction = if (maxTravelX == 0) {
            0.5f
        } else {
            ((x - metrics.usableLeftPx).toFloat() / maxTravelX.toFloat()).coerceIn(0f, 1f)
        }
        val yFraction = if (maxTravelY == 0) {
            0.5f
        } else {
            ((y - metrics.usableTopPx).toFloat() / maxTravelY.toFloat()).coerceIn(0f, 1f)
        }
        return xFraction to yFraction
    }

    fun readScreenMetrics(
        windowManager: WindowManager,
        density: Float
    ): PopupScreenMetrics {
        val windowMetrics = windowManager.currentWindowMetrics
        val bounds = windowMetrics.bounds
        val insets = windowMetrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.statusBars() or
                WindowInsets.Type.navigationBars() or
                WindowInsets.Type.displayCutout()
        )
        val imeInsets = windowMetrics.windowInsets.getInsets(WindowInsets.Type.ime())
        val bottomInset = maxOf(insets.bottom, imeInsets.bottom)

        return PopupScreenMetrics(
            screenWidthPx = bounds.width().coerceAtLeast(1),
            screenHeightPx = bounds.height().coerceAtLeast(1),
            insetLeftPx = insets.left.coerceAtLeast(0),
            insetTopPx = insets.top.coerceAtLeast(0),
            insetRightPx = insets.right.coerceAtLeast(0),
            insetBottomPx = bottomInset.coerceAtLeast(0),
            density = density.coerceAtLeast(0.75f)
        )
    }
}
