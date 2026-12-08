package com.ishaan.shotbin.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.domain.AnalyticsBucket
import com.ishaan.shotbin.domain.AnalyticsCalculator
import com.ishaan.shotbin.domain.AnalyticsMetric
import com.ishaan.shotbin.domain.AnalyticsSnapshot
import com.ishaan.shotbin.ui.theme.LocalShotBinColors
import com.ishaan.shotbin.ui.theme.TimerMonoStyle

/**
 * Material 3 Expressive rounded bar chart for ShotBin cleanup analytics.
 * - Adapts automatically to Hourly (Today), Daily (Week/Month), and Monthly (All Time) buckets.
 * - Smoothly interpolates bar heights and accent color when switching periods or metrics.
 * - Keeps the chart visible with a calm empty message ("Your cleanup journey starts here.")
 *   and zero fake bars on fresh installs.
 * - Uses sparse, non-clipping axis ticks and formatted peak/selection values for compact screens.
 */
@Composable
fun AnalyticsBarChart(
    snapshot: AnalyticsSnapshot,
    metric: AnalyticsMetric,
    modifier: Modifier = Modifier
) {
    val semantic = LocalShotBinColors.current
    val buckets = snapshot.buckets

    val barColor by animateColorAsState(
        targetValue = when (metric) {
            AnalyticsMetric.ITEMS_DELETED -> semantic.chartDeletedBar
            AnalyticsMetric.STORAGE_RECLAIMED -> semantic.chartReclaimedBar
        },
        label = "analytics_bar_color"
    )
    val barHighlightColor by animateColorAsState(
        targetValue = when (metric) {
            AnalyticsMetric.ITEMS_DELETED -> MaterialTheme.colorScheme.tertiary
            AnalyticsMetric.STORAGE_RECLAIMED -> MaterialTheme.colorScheme.primary
        },
        label = "analytics_bar_highlight_color"
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
    val gridlineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val baselineColor = MaterialTheme.colorScheme.outlineVariant

    val rawValues = remember(buckets, metric) {
        buckets.map { bucket ->
            when (metric) {
                AnalyticsMetric.ITEMS_DELETED -> bucket.itemsDeleted.toDouble()
                AnalyticsMetric.STORAGE_RECLAIMED -> bucket.bytesReclaimed.toDouble()
            }
        }
    }
    val maxVal = remember(rawValues) { rawValues.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0 }
    val metricHasData = maxVal > 0.0

    var selectedBucketIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(snapshot.period, metric, buckets.size) {
        selectedBucketIndex = -1
    }

    val peakLabel = remember(maxVal, metric) {
        if (maxVal <= 0.0) {
            if (metric == AnalyticsMetric.ITEMS_DELETED) "0" else "0 B"
        } else {
            when (metric) {
                AnalyticsMetric.ITEMS_DELETED -> AnalyticsCalculator.formatCompactCount(maxVal.toInt())
                AnalyticsMetric.STORAGE_RECLAIMED -> AnalyticsCalculator.formatStorageSize(maxVal.toLong())
            }
        }
    }

    val selectedBucket = buckets.getOrNull(selectedBucketIndex)
    val calloutText = remember(selectedBucket, metric, maxVal, snapshot.period) {
        if (selectedBucket != null) {
            val formatted = when (metric) {
                AnalyticsMetric.ITEMS_DELETED ->
                    "${AnalyticsCalculator.formatCompactCount(selectedBucket.itemsDeleted)} deleted"
                AnalyticsMetric.STORAGE_RECLAIMED ->
                    "${AnalyticsCalculator.formatStorageSize(selectedBucket.bytesReclaimed)} reclaimed"
            }
            "${selectedBucket.label} · $formatted"
        } else if (metricHasData) {
            "Peak · $peakLabel"
        } else {
            snapshot.period.intervalCaption
        }
    }

    val chartAccessibility = remember(snapshot, metric, metricHasData) {
        val metricName = metric.label
        val totalText = when (metric) {
            AnalyticsMetric.ITEMS_DELETED -> "${snapshot.totalItemsDeleted} items deleted"
            AnalyticsMetric.STORAGE_RECLAIMED ->
                "${AnalyticsCalculator.formatStorageSize(snapshot.totalBytesReclaimed)} reclaimed"
        }
        if (metricHasData) {
            "$metricName ${snapshot.period.intervalCaption} chart for ${snapshot.period.label}: $totalText"
        } else {
            "$metricName ${snapshot.period.intervalCaption} chart for ${snapshot.period.label}: empty, your cleanup journey starts here."
        }
    }

    Surface(
        shape = ShotBinTokens.CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = chartAccessibility }
            .testTag("analytics_bar_chart")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Compact top bar: Interval label & dynamic peak / tapped-bar callout
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${snapshot.period.label} · ${snapshot.period.intervalCaption}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    shape = ShotBinTokens.PillShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = calloutText,
                        style = TimerMonoStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                            .testTag("analytics_chart_callout")
                    )
                }
            }

            // Compact plot area with minimal gridlines, smooth rounded bars, and tap targets
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp),
                contentAlignment = Alignment.Center
            ) {
                val animatedFractions = buckets.mapIndexed { idx, _ ->
                    val target = if (maxVal > 0.0) {
                        (rawValues[idx] / maxVal).toFloat().coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    animateFloatAsState(
                        targetValue = target,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        ),
                        label = "bar_fraction_${snapshot.period.name}_$idx"
                    ).value
                }

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val chartHeight = size.height
                    val chartWidth = size.width
                    val topPadding = 6.dp.toPx()
                    val bottomBaselineY = chartHeight - 2.dp.toPx()
                    val usableHeight = (bottomBaselineY - topPadding).coerceAtLeast(1f)

                    // Minimal horizontal dashed gridlines (mid and top)
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 7f), 0f)
                    listOf(0f, 0.5f).forEach { ratio ->
                        val y = topPadding + usableHeight * ratio
                        drawLine(
                            color = gridlineColor.copy(alpha = 0.45f),
                            start = Offset(0f, y),
                            end = Offset(chartWidth, y),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dashEffect
                        )
                    }

                    // Clean baseline
                    drawLine(
                        color = baselineColor.copy(alpha = 0.75f),
                        start = Offset(0f, bottomBaselineY),
                        end = Offset(chartWidth, bottomBaselineY),
                        strokeWidth = 1.dp.toPx()
                    )

                    val count = buckets.size
                    if (count > 0) {
                        val slotWidth = chartWidth / count
                        val maxBarWidth = 24.dp.toPx()
                        val minGap = if (count > 20) 2.dp.toPx() else if (count > 10) 4.dp.toPx() else 8.dp.toPx()
                        val barWidth = (slotWidth - minGap).coerceIn(3.dp.toPx(), maxBarWidth)
                        val cornerRadiusPx = (barWidth / 2f).coerceAtMost(8.dp.toPx())

                        for (i in 0 until count) {
                            val left = (i * slotWidth) + ((slotWidth - barWidth) / 2f)
                            val fraction = animatedFractions[i]

                            drawRoundRect(
                                color = trackColor.copy(alpha = 0.4f),
                                topLeft = Offset(left, topPadding),
                                size = Size(barWidth, usableHeight),
                                cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
                            )

                            if (fraction > 0.005f) {
                                val minVisibleHeight = 6.dp.toPx()
                                val barHeight = (usableHeight * fraction).coerceAtLeast(minVisibleHeight)
                                val top = (bottomBaselineY - barHeight).coerceAtLeast(topPadding)
                                val isSelectedBar = i == selectedBucketIndex
                                drawRoundRect(
                                    color = if (isSelectedBar) barHighlightColor else barColor,
                                    topLeft = Offset(left, top),
                                    size = Size(barWidth, bottomBaselineY - top),
                                    cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
                                )
                            }
                        }
                    }
                }

                if (metricHasData && buckets.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        buckets.forEachIndexed { idx, _ ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        selectedBucketIndex = if (selectedBucketIndex == idx) -1 else idx
                                    }
                            )
                        }
                    }
                }

                if (!metricHasData) {
                    Surface(
                        shape = ShotBinTokens.ControlShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .testTag("analytics_chart_empty_message")
                    ) {
                        Text(
                            text = if (snapshot.hasAnyActivity && metric == AnalyticsMetric.STORAGE_RECLAIMED) {
                                "Permanently remove items in Trash to reclaim storage."
                            } else {
                                "Your cleanup journey starts here."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            if (buckets.isNotEmpty()) {
                AxisLabelsRow(buckets = buckets)
            }
        }
    }
}

@Composable
private fun AxisLabelsRow(buckets: List<AnalyticsBucket>) {
    val visibleLabels = remember(buckets) {
        buckets.filter { it.showAxisLabel }
    }
    if (visibleLabels.isEmpty()) return

    if (buckets.size <= 7) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            buckets.forEach { bucket ->
                Text(
                    text = bucket.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            visibleLabels.forEach { bucket ->
                Text(
                    text = bucket.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
