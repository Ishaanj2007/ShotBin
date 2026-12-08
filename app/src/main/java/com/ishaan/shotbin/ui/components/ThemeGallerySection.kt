package com.ishaan.shotbin.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.preferences.ThemeMode
import com.ishaan.shotbin.data.preferences.ThemePreset
import com.ishaan.shotbin.ui.theme.DynamicThemeProvider
import com.ishaan.shotbin.ui.theme.resolveIsDarkTheme

/**
 * Two-column Material 3 Expressive theme personalization gallery displaying all 7 presets
 * (6 curated themes + Material You) with live miniature UI previews driven by each theme's
 * actual Light/Dark ColorScheme.
 */
@Composable
fun ThemeGalleryGrid(
    selectedPreset: ThemePreset,
    themeMode: ThemeMode,
    onSelectPreset: (ThemePreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = resolveIsDarkTheme(themeMode)
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val dynamicSupported = remember { DynamicThemeProvider.isDynamicColorSupported() }
    val presets = remember { ThemePreset.entries.toList() }
    val rows = remember(presets) { presets.chunked(2) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup()
            .testTag("theme_gallery_grid"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        rows.forEach { rowPresets ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowPresets.forEach { preset ->
                    val previewScheme = remember(preset, isDark, configuration.uiMode, context) {
                        DynamicThemeProvider.resolveColorScheme(
                            context = context,
                            preset = preset,
                            isDark = isDark
                        )
                    }
                    ThemePreviewCard(
                        preset = preset,
                        previewScheme = previewScheme,
                        isSelected = preset == selectedPreset,
                        dynamicSupported = dynamicSupported,
                        onSelect = { onSelectPreset(preset) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowPresets.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    preset: ThemePreset,
    previewScheme: ColorScheme,
    isSelected: Boolean,
    dynamicSupported: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.965f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "theme_card_scale_${preset.name}"
    )

    val cornerRadius by animateDpAsState(
        targetValue = if (isSelected) 24.dp else 18.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "theme_card_corner_${preset.name}"
    )

    val borderWidth by animateDpAsState(
        targetValue = if (isSelected) 2.5.dp else 1.dp,
        label = "theme_card_border_w_${preset.name}"
    )

    val borderColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        },
        label = "theme_card_border_c_${preset.name}"
    )

    val cardContainerColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        label = "theme_card_bg_${preset.name}"
    )

    val subtitleText = when {
        preset.isDynamic && !dynamicSupported -> "Uses fallback palette"
        else -> preset.subtitle
    }

    val badgeLabel = when {
        preset.isDefault -> "Default"
        preset.isDynamic && dynamicSupported -> "Wallpaper"
        preset.isDynamic -> "Fallback"
        else -> null
    }

    val a11yDescription = buildString {
        append(preset.displayName)
        append(". ")
        append(subtitleText)
        if (isSelected) append(". Selected")
    }

    Surface(
        onClick = {
            if (!isSelected) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSelect()
            }
        },
        interactionSource = interactionSource,
        shape = RoundedCornerShape(cornerRadius),
        color = cardContainerColor,
        border = BorderStroke(borderWidth, borderColor),
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                selected = isSelected
                contentDescription = a11yDescription
            }
            .testTag("theme_card_${preset.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Miniature live Material 3 preview built from actual color roles
            Box(modifier = Modifier.fillMaxWidth()) {
                ThemeMiniatureUiPreview(
                    scheme = previewScheme,
                    isDynamic = preset.isDynamic
                )

                // Selected checkmark badge in top-right corner
                androidx.compose.animation.AnimatedVisibility(
                    visible = isSelected,
                    enter = fadeIn() + scaleIn(initialScale = 0.7f),
                    exit = fadeOut() + scaleOut(targetScale = 0.7f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .size(24.dp)
                            .testTag("theme_selected_badge_${preset.name.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Theme metadata + tonal dots
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = preset.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                        ),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Three-tone palette swatch dots (primary, secondary, tertiary)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SwatchDot(previewScheme.primary)
                        SwatchDot(previewScheme.secondary)
                        SwatchDot(previewScheme.tertiary)
                        SwatchDot(previewScheme.primaryContainer)
                    }

                    if (badgeLabel != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        ) {
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Lightweight composable preview demonstrating each theme's real surface hierarchy:
 * background, hero primary card, tonal secondary/tertiary chips, and miniature analytics bars.
 */
@Composable
private fun ThemeMiniatureUiPreview(
    scheme: ColorScheme,
    isDynamic: Boolean
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = scheme.background,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Miniature header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(scheme.onBackground.copy(alpha = 0.78f))
                )
                if (isDynamic) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(12.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(scheme.surfaceContainerHighest)
                    )
                }
            }

            // Miniature Clean Screenshots hero pill
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = scheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(scheme.onPrimary)
                        )
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(scheme.onPrimary.copy(alpha = 0.65f))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(16.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(scheme.onPrimary.copy(alpha = 0.9f))
                    )
                }
            }

            // Miniature analytics surface card with rounded bars + secondary pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Mini chart card
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = scheme.surfaceContainerLow,
                    modifier = Modifier
                        .weight(1.3f)
                        .fillMaxHeight()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        MiniBar(0.45f, scheme.primaryContainer, Modifier.weight(1f))
                        MiniBar(0.85f, scheme.primary, Modifier.weight(1f))
                        MiniBar(0.62f, scheme.secondary, Modifier.weight(1f))
                        MiniBar(0.95f, scheme.tertiary, Modifier.weight(1f))
                    }
                }

                // Mini secondary + container card
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = scheme.secondaryContainer,
                    modifier = Modifier
                        .weight(0.9f)
                        .fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 5.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(18.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(scheme.onSecondaryContainer.copy(alpha = 0.85f))
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .width(12.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(scheme.secondary.copy(alpha = 0.7f))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniBar(
    heightFraction: Float,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxHeight(heightFraction)
            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
            .background(color)
    )
}

@Composable
private fun SwatchDot(color: androidx.compose.ui.graphics.Color) {
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(color)
    )
}
