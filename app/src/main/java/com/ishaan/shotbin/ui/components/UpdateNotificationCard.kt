package com.ishaan.shotbin.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.updates.AppLinks
import com.ishaan.shotbin.data.updates.UpdateCheckResult
import com.ishaan.shotbin.ui.UpdateUiState
import com.ishaan.shotbin.ui.theme.LocalShotBinColors

/**
 * Displays live GitHub release update status inside About ShotBin, allowing manual checks
 * (never blocked by the 24h auto throttle) and reopening update details whenever a newer
 * stable release is available.
 */
@Composable
fun UpdateNotificationCard(
    updateState: UpdateUiState,
    installedVersion: String,
    onCheckForUpdates: () -> Unit,
    onViewUpdateDetails: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalShotBinColors.current
    val isConfigured = updateState.linksConfig.isRepositoryConfigured
    val isChecking = updateState.checkResult is UpdateCheckResult.Checking
    val available = updateState.availableUpdate

    val containerColor = if (available != null) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    val border = if (available != null) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    }

    ShotBinSurfaceCard(
        modifier = modifier.testTag("update_status_card"),
        containerColor = containerColor,
        border = border
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(ShotBinTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    isChecking -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp
                        )
                    }
                    available != null -> {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    !isConfigured -> {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    updateState.checkResult is UpdateCheckResult.UpToDate -> {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = semantic.kept,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    updateState.checkResult is UpdateCheckResult.NetworkError ||
                        updateState.checkResult is UpdateCheckResult.RateLimited ||
                        updateState.checkResult is UpdateCheckResult.InvalidRelease -> {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val (headline, supporting) = when {
                        !isConfigured -> {
                            "GitHub Updates" to AppLinks.UNPUBLISHED_UPDATES_MESSAGE
                        }
                        isChecking -> {
                            "Checking for updates…" to "Querying latest stable GitHub release."
                        }
                        available != null -> {
                            "Update Available · v${available.normalizedVersion}" to
                                "Installed: v$installedVersion. Review release notes or download."
                        }
                        updateState.checkResult is UpdateCheckResult.UpToDate -> {
                            "You're up to date" to "ShotBin v$installedVersion is the latest stable release."
                        }
                        updateState.checkResult is UpdateCheckResult.NoReleasePublished -> {
                            "No published release yet" to "No stable release has been published on GitHub yet."
                        }
                        updateState.checkResult is UpdateCheckResult.RateLimited -> {
                            "GitHub rate limit reached" to updateState.checkResult.message
                        }
                        updateState.checkResult is UpdateCheckResult.NetworkError -> {
                            "Couldn't check for updates" to updateState.checkResult.message
                        }
                        updateState.checkResult is UpdateCheckResult.InvalidRelease -> {
                            "Release could not be verified" to updateState.checkResult.message
                        }
                        else -> {
                            "GitHub Releases" to "Check for new stable ShotBin releases on GitHub."
                        }
                    }

                    Text(
                        text = headline,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("update_status_headline")
                    )
                    Text(
                        text = supporting,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("update_status_message")
                    )
                }
            }

            if (available != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onViewUpdateDetails,
                        shape = ShotBinTokens.ControlShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("about_view_update_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("View Update")
                    }

                    OutlinedButton(
                        onClick = onCheckForUpdates,
                        enabled = isConfigured && !isChecking,
                        shape = ShotBinTokens.ControlShape,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("about_check_updates_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Check again",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            } else {
                FilledTonalButton(
                    onClick = onCheckForUpdates,
                    enabled = isConfigured && !isChecking,
                    shape = ShotBinTokens.ControlShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("about_check_updates_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when {
                            !isConfigured -> "Updates Unavailable"
                            isChecking -> "Checking…"
                            else -> "Check for Updates"
                        }
                    )
                }
            }
        }
    }
}
