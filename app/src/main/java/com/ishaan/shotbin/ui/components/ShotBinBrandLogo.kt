package com.ishaan.shotbin.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.R

/**
 * Single-layer, theme-adaptive ShotBin brand mark.
 * Automatically adapts to all 6 curated themes and Material You dynamic colors
 * in both light and dark modes, with zero redundant outer border or double squircle.
 */
@Composable
fun ShotBinBrandLogo(
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = "ShotBin logo"
) {
    val cornerRadius = size * 0.28f
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(id = R.drawable.ic_shotbin_notification),
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(size * 0.62f)
            )
        }
    }
}
