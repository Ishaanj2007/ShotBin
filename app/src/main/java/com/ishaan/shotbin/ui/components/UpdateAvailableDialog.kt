package com.ishaan.shotbin.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ishaan.shotbin.data.updates.UpdateDownloadState
import com.ishaan.shotbin.data.updates.UpdateInfo
import com.ishaan.shotbin.ui.UpdateRefreshStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Dedicated in-app Material 3 Expressive dialog for newly discovered GitHub stable releases.
 * Strictly separated from ShotBin's floating screenshot decision popup.
 */
@Composable
fun UpdateAvailableDialog(
    update: UpdateInfo,
    installedVersion: String,
    downloadState: UpdateDownloadState,
    directApkInstallSupported: Boolean,
    onDownloadUpdate: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenUnknownSourcesSettings: () -> Unit,
    onRetryInstall: () -> Unit,
    onViewReleaseNotes: () -> Unit,
    onDismissLater: () -> Unit,
    refreshStatus: UpdateRefreshStatus = UpdateRefreshStatus.Idle,
    onRefreshUpdate: () -> Unit = {}
) {
    val formattedDate = remember(update.publishedAtIso) {
        formatIsoDate(update.publishedAtIso)
    }
    val previewNotes = remember(update.releaseNotes) {
        buildReleaseNotesPreview(update.releaseNotes)
    }
    val apkSizeLabel = remember(update.apkAsset?.sizeBytes) {
        update.apkAsset?.sizeBytes?.takeIf { it > 0L }?.let(::formatMegabytes)
    }
    val isDownloading = downloadState is UpdateDownloadState.Downloading
    val isVerifying = downloadState is UpdateDownloadState.Verifying
    val isRefreshing = refreshStatus is UpdateRefreshStatus.Refreshing

    Dialog(
        onDismissRequest = {
            if (!isDownloading && !isVerifying) onDismissLater()
        },
        properties = DialogProperties(
            dismissOnBackPress = !isDownloading && !isVerifying,
            dismissOnClickOutside = !isDownloading && !isVerifying,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            shape = ShotBinTokens.HeroShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 420.dp)
                .testTag("update_available_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header: Brand mark, badge, title, version comparison
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ShotBinBrandLogo(
                        size = 48.dp,
                        contentDescription = "ShotBin logo"
                    )
                    ShotBinCountPill(
                        text = "Update Available",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "ShotBin ${update.normalizedVersion}",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("update_dialog_title")
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.testTag("update_dialog_version_summary")
                    ) {
                        ShotBinCountPill(
                            text = "v$installedVersion",
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "to",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        ShotBinCountPill(
                            text = "v${update.normalizedVersion}",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    if (formattedDate != null || apkSizeLabel != null) {
                        Text(
                            text = listOfNotNull(
                                formattedDate?.let { "Released $it" },
                                apkSizeLabel
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // Manual refresh feedback banner (keeps current release info intact on error)
                UpdateRefreshStatusBanner(refreshStatus)

                // Release notes preview strictly from GitHub release body
                Surface(
                    shape = ShotBinTokens.CompactCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "What's new",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = previewNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("update_dialog_release_notes")
                        )
                    }
                }

                // Missing APK asset explanation
                if (!update.hasInstallableApk) {
                    Surface(
                        shape = ShotBinTokens.ControlShape,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No installable APK asset was published for this release. Open the release page on GitHub for details.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(12.dp)
                                .testTag("update_missing_apk_notice")
                        )
                    }
                } else if (!directApkInstallSupported && downloadState is UpdateDownloadState.Idle) {
                    Text(
                        text = "Opens the official GitHub release page to download safely.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Live Download / Verification / Permission state feedback
                UpdateDownloadStateBanner(
                    downloadState = downloadState,
                    onOpenUnknownSourcesSettings = onOpenUnknownSourcesSettings,
                    onRetryInstall = onRetryInstall
                )

                // Primary + Secondary + Footer action stack (all >= 48dp touch targets)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isDownloading) {
                        OutlinedButton(
                            onClick = onCancelDownload,
                            shape = ShotBinTokens.ControlShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("update_cancel_download_button")
                        ) {
                            Text("Cancel Download", maxLines = 1)
                        }
                    } else if (update.hasInstallableApk) {
                        Button(
                            onClick = onDownloadUpdate,
                            enabled = !isVerifying,
                            shape = ShotBinTokens.ControlShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("update_download_button")
                        ) {
                            Icon(
                                imageVector = if (directApkInstallSupported) {
                                    Icons.Rounded.Download
                                } else {
                                    Icons.AutoMirrored.Rounded.OpenInNew
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (directApkInstallSupported) "Download Update" else "Open Release Page",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Button(
                            onClick = onViewReleaseNotes,
                            shape = ShotBinTokens.ControlShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("update_open_release_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("View Release on GitHub", maxLines = 1)
                        }
                    }

                    if (update.hasInstallableApk) {
                        OutlinedButton(
                            onClick = onViewReleaseNotes,
                            shape = ShotBinTokens.ControlShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("update_view_notes_button")
                        ) {
                            Text("View Release Notes", maxLines = 1)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onRefreshUpdate,
                            enabled = !isRefreshing,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("update_refresh_button")
                        ) {
                            if (isRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isRefreshing) "Refreshing…" else "Refresh", maxLines = 1)
                        }

                        TextButton(
                            onClick = onDismissLater,
                            enabled = !isDownloading && !isVerifying,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("update_later_button")
                        ) {
                            Text("Later", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateRefreshStatusBanner(refreshStatus: UpdateRefreshStatus) {
    when (refreshStatus) {
        UpdateRefreshStatus.Refreshing -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ShotBinTokens.ControlShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("update_refresh_loading"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Text(
                    text = "Checking GitHub for the latest release…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        is UpdateRefreshStatus.Updated -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ShotBinTokens.ControlShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("update_refresh_updated"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircleOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = refreshStatus.message,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
        is UpdateRefreshStatus.UpToDate -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ShotBinTokens.ControlShape)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("update_refresh_uptodate"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircleOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = refreshStatus.message,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        is UpdateRefreshStatus.Failed -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ShotBinTokens.ControlShape)
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("update_refresh_error"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = refreshStatus.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
        UpdateRefreshStatus.Idle -> Unit
    }
}

@Composable
private fun UpdateDownloadStateBanner(
    downloadState: UpdateDownloadState,
    onOpenUnknownSourcesSettings: () -> Unit,
    onRetryInstall: () -> Unit
) {
    when (downloadState) {
        is UpdateDownloadState.Downloading -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ShotBinTokens.ControlShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val mbDone = formatMegabytes(downloadState.bytesDownloaded)
                val mbTotal = if (downloadState.totalBytes > 0L) {
                    " / ${formatMegabytes(downloadState.totalBytes)}"
                } else ""
                Text(
                    text = "Downloading release APK ($mbDone$mbTotal)…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val progress = downloadState.progressFraction
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(ShotBinTokens.PillShape)
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(ShotBinTokens.PillShape)
                    )
                }
            }
        }
        UpdateDownloadState.Verifying -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ShotBinTokens.ControlShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Text(
                    text = "Verifying APK package and digest…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        is UpdateDownloadState.RequiresInstallPermission -> {
            Surface(
                shape = ShotBinTokens.ControlShape,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Allow ShotBin in Android's \"Install unknown apps\" setting to hand off this verified update to Android's installer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenUnknownSourcesSettings,
                            shape = ShotBinTokens.ControlShape,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("update_open_install_settings_button")
                        ) {
                            Text("Open Settings", maxLines = 1)
                        }
                        Button(
                            onClick = onRetryInstall,
                            shape = ShotBinTokens.ControlShape,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("update_retry_install_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.InstallMobile,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Install", maxLines = 1)
                        }
                    }
                }
            }
        }
        is UpdateDownloadState.DirectInstallUnsupported -> {
            Surface(
                shape = ShotBinTokens.ControlShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = downloadState.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        is UpdateDownloadState.Failed -> {
            Surface(
                shape = ShotBinTokens.ControlShape,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = downloadState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.testTag("update_error_message")
                    )
                }
            }
        }
        UpdateDownloadState.Cancelled -> {
            Surface(
                shape = ShotBinTokens.ControlShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Download cancelled. Tap Download Update to try again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        is UpdateDownloadState.InstallerLaunched -> {
            Surface(
                shape = ShotBinTokens.ControlShape,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircleOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Android installer opened. Confirm the update prompt to finish installing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
        UpdateDownloadState.Idle,
        is UpdateDownloadState.ReadyToInstall -> Unit
    }
}

private fun formatIsoDate(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    return runCatching {
        val instant = Instant.parse(iso.trim())
        val formatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())
            .withZone(ZoneId.systemDefault())
        formatter.format(instant)
    }.getOrNull()
}

private fun buildReleaseNotesPreview(rawBody: String): String {
    val trimmed = rawBody.trim()
    if (trimmed.isEmpty()) {
        return "See the full release notes on GitHub."
    }
    return if (trimmed.length > 600) {
        trimmed.take(597).trimEnd() + "…"
    } else {
        trimmed
    }
}

private fun formatMegabytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
