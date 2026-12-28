package com.ishaan.shotbin.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.preferences.OverlayLayoutStyle
import com.ishaan.shotbin.ui.theme.OverlayThemeConfig

/**
 * Safe, preview-only selector for ShotBin's five screenshot overlay layout presets
 * (the original four layouts plus the independent Quick Ring style).
 *
 * Previews are purely illustrative wireframes driven by the shared [OverlayThemeConfig]
 * and NEVER access user screenshots, trigger decision callbacks, start services, or modify
 * screenshot state.
 */
@Composable
fun OverlayLayoutSelector(
    selectedStyle: OverlayLayoutStyle,
    onSelectStyle: (OverlayLayoutStyle) -> Unit,
    modifier: Modifier = Modifier,
    themeConfig: OverlayThemeConfig? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("overlay_layout_selector"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val rows = listOf(
            OverlayLayoutStyle.MINIMAL to OverlayLayoutStyle.SPLIT_VIEW,
            OverlayLayoutStyle.PREVIEW_FOCUS to OverlayLayoutStyle.BOTTOM_DOCK
        )
        rows.forEach { (left, right) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OverlayLayoutOptionCard(
                    style = left,
                    isSelected = selectedStyle == left,
                    themeConfig = themeConfig,
                    onClick = { onSelectStyle(left) },
                    modifier = Modifier.weight(1f)
                )
                OverlayLayoutOptionCard(
                    style = right,
                    isSelected = selectedStyle == right,
                    themeConfig = themeConfig,
                    onClick = { onSelectStyle(right) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        // Independent fifth style: Quick Ring
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OverlayLayoutOptionCard(
                style = OverlayLayoutStyle.QUICK_RING,
                isSelected = selectedStyle == OverlayLayoutStyle.QUICK_RING,
                themeConfig = themeConfig,
                onClick = { onSelectStyle(OverlayLayoutStyle.QUICK_RING) },
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun OverlayLayoutOptionCard(
    style: OverlayLayoutStyle,
    isSelected: Boolean,
    themeConfig: OverlayThemeConfig?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val border = if (isSelected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    }

    Surface(
        shape = ShotBinTokens.CompactCardShape,
        color = containerColor,
        border = border,
        modifier = modifier
            .heightIn(min = 144.dp)
            .clip(ShotBinTokens.CompactCardShape)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.RadioButton
                selected = isSelected
                contentDescription = "${style.displayName} layout. ${style.description}. ${if (isSelected) "Selected" else "Not selected"}"
            }
            .testTag("overlay_layout_option_${style.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Safe simulated wireframe preview driven by shared OverlayThemeConfig
            OverlayLayoutWireframePreview(
                style = style,
                isSelected = isSelected,
                themeConfig = themeConfig
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = style.displayName,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(18.dp)
                            .testTag("overlay_layout_selected_${style.id}")
                    )
                }
            }

            Text(
                text = style.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OverlayLayoutWireframePreview(
    style: OverlayLayoutStyle,
    isSelected: Boolean,
    themeConfig: OverlayThemeConfig?
) {
    val frameColor = themeConfig?.let {
        Color(if (it.effectiveIsDark) it.surfaceContainerLowest else it.surfaceContainerHighest)
    } ?: MaterialTheme.colorScheme.surfaceContainerHigh
    val cardColor = themeConfig?.let { Color(it.cardSurface) }
        ?: MaterialTheme.colorScheme.surface
    val accent = themeConfig?.let {
        if (isSelected) Color(it.primary) else Color(it.onSurfaceVariant).copy(alpha = 0.7f)
    } ?: if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    }
    val softAccent = themeConfig?.let { Color(it.chipSurface) }
        ?: MaterialTheme.colorScheme.surfaceContainer
    val previewFill = themeConfig?.let { Color(it.previewSurface) }
        ?: MaterialTheme.colorScheme.surfaceContainerLow

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(frameColor)
            .padding(6.dp),
        contentAlignment = if (style == OverlayLayoutStyle.BOTTOM_DOCK) {
            Alignment.BottomCenter
        } else {
            Alignment.Center
        }
    ) {
        when (style) {
            OverlayLayoutStyle.MINIMAL -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(cardColor)
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(Modifier.fillMaxWidth(0.6f).height(4.dp).clip(CircleShape).background(accent.copy(alpha = 0.55f)))
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(softAccent))
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(softAccent))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(softAccent))
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(softAccent))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.weight(1f).height(9.dp).clip(RoundedCornerShape(4.dp)).background(accent.copy(alpha = 0.7f)))
                        Box(Modifier.weight(1f).height(9.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.error.copy(alpha = 0.5f)))
                    }
                }
            }

            OverlayLayoutStyle.SPLIT_VIEW -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth(0.95f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(cardColor)
                        .padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(26.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp))
                            .background(previewFill),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = accent.copy(alpha = 0.75f),
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(Modifier.fillMaxWidth(0.8f).height(4.dp).clip(CircleShape).background(accent.copy(alpha = 0.55f)))
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(softAccent))
                            Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(softAccent))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(Modifier.weight(1f).height(9.dp).clip(RoundedCornerShape(4.dp)).background(accent.copy(alpha = 0.7f)))
                            Box(Modifier.weight(1f).height(9.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.error.copy(alpha = 0.5f)))
                        }
                    }
                }
            }

            OverlayLayoutStyle.PREVIEW_FOCUS -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(cardColor)
                        .padding(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(previewFill),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = accent.copy(alpha = 0.75f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Box(Modifier.fillMaxWidth(0.7f).height(4.dp).clip(CircleShape).background(accent.copy(alpha = 0.5f)))
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(accent.copy(alpha = 0.7f)))
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(softAccent))
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.error.copy(alpha = 0.5f)))
                    }
                }
            }

            OverlayLayoutStyle.BOTTOM_DOCK -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 9.dp, topEnd = 9.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                        .background(cardColor)
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(previewFill)
                        )
                        Box(Modifier.fillMaxWidth(0.55f).height(4.dp).clip(CircleShape).background(accent.copy(alpha = 0.55f)))
                        Spacer(Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(softAccent))
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(softAccent))
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(softAccent))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(accent.copy(alpha = 0.7f)))
                        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.error.copy(alpha = 0.5f)))
                    }
                }
            }

            OverlayLayoutStyle.QUICK_RING -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(cardColor)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Box(Modifier.weight(1f).height(10.dp).clip(CircleShape).background(accent.copy(alpha = 0.65f)))
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier.size(30.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawArc(
                                color = softAccent,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = accent,
                                startAngle = -90f,
                                sweepAngle = 240f,
                                useCenter = false,
                                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                        Box(Modifier.size(8.dp).clip(CircleShape).background(accent.copy(alpha = 0.55f)))
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f).height(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error.copy(alpha = 0.5f)))
                }
            }
        }
    }
}
