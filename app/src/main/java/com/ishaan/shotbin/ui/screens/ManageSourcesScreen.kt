package com.ishaan.shotbin.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.domain.FolderMatcher
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.ui.FolderSourceUiModel
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.components.ShotBinCountPill
import com.ishaan.shotbin.ui.components.ShotBinInsetDivider
import com.ishaan.shotbin.ui.components.ShotBinSectionHeader
import com.ishaan.shotbin.ui.components.ShotBinSurfaceCard
import com.ishaan.shotbin.ui.components.ShotBinTokens
import com.ishaan.shotbin.ui.theme.LocalShotBinColors

/**
 * Compact Manage Sources screen accessible from both Home Dashboard and Settings.
 * Displays Default Screenshots and all SAF-selected folders with access status,
 * reconnect action for revoked permissions, and safe source removal.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ManageSourcesScreen(
    folderSources: List<FolderSourceUiModel>,
    legacyCustomFolders: Set<String>,
    defaultScreenshotCount: Int,
    permissionHealth: PermissionHealth,
    onNavigateBack: () -> Unit,
    onAddSafFolder: () -> Unit,
    onReconnectFolder: () -> Unit,
    onRemoveSafFolder: (String) -> Unit,
    onRemoveLegacyCustomFolder: (String) -> Unit,
    onRequestMediaPermission: () -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val semantic = LocalShotBinColors.current

    Scaffold(
        modifier = Modifier
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .testTag("manage_sources_screen"),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("manage_sources_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Navigate back"
                        )
                    }
                },
                title = {
                    Text(
                        text = "Manage Sources",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    FilledTonalButton(
                        onClick = onAddSafFolder,
                        shape = ShotBinTokens.ControlShape,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .heightIn(min = 48.dp)
                            .testTag("manage_sources_add_folder")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ShotBinTokens.ScreenHorizontalPadding, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Built-in Screenshots source
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(title = "Built-in source")
                    ShotBinSurfaceCard {
                        val hasMediaAccess = permissionHealth.mediaAccessLevel == MediaAccessLevel.FULL
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoLibrary,
                                    contentDescription = null,
                                    tint = if (hasMediaAccess) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    }
                                )
                            },
                            headlineContent = {
                                Text("Default Screenshots", style = MaterialTheme.typography.titleSmall)
                            },
                            supportingContent = {
                                val paths = FolderMatcher.defaultScreenshotPathHints.take(2).joinToString(" · ")
                                val statusLine = when (permissionHealth.mediaAccessLevel) {
                                    MediaAccessLevel.FULL -> "Active · $defaultScreenshotCount total tracked (Inbox, Saved, In-app Trash) · $paths"
                                    MediaAccessLevel.PARTIAL -> "Partial access · $defaultScreenshotCount total tracked"
                                    MediaAccessLevel.DENIED -> "Photo access off"
                                }
                                Text(
                                    text = statusLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            trailingContent = {
                                if (hasMediaAccess) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Active",
                                        tint = semantic.kept,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    OutlinedButton(
                                        onClick = onRequestMediaPermission,
                                        shape = ShotBinTokens.ControlShape,
                                        contentPadding = PaddingValues(horizontal = 12.dp),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Grant")
                                    }
                                }
                            }
                        )
                    }
                }

                // Selected SAF folders
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(
                        title = "Selected folders",
                        trailing = if (folderSources.isNotEmpty()) {
                            { ShotBinCountPill(text = "${folderSources.size}") }
                        } else {
                            null
                        }
                    )

                    if (folderSources.isEmpty()) {
                        ShotBinSurfaceCard(
                            modifier = Modifier.testTag("manage_sources_empty")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = "No extra folders selected",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Pick any device image folder to clean alongside screenshots.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = onAddSafFolder,
                                    shape = ShotBinTokens.ControlShape,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CreateNewFolder,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Choose Folder")
                                }
                            }
                        }
                    } else {
                        ShotBinSurfaceCard {
                            folderSources.forEachIndexed { index, source ->
                                if (index > 0) {
                                    ShotBinInsetDivider()
                                }
                                FolderSourceRow(
                                    source = source,
                                    onReconnect = onReconnectFolder,
                                    onRemove = { onRemoveSafFolder(source.sourceId) }
                                )
                            }
                        }
                    }
                }

                // Legacy manually-entered path filters (if any exist)
                if (legacyCustomFolders.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShotBinSectionHeader(title = "Additional path filters")
                        ShotBinSurfaceCard {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(ShotBinTokens.CardPadding),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                legacyCustomFolders.sorted().forEach { path ->
                                    InputChip(
                                        selected = true,
                                        onClick = { onRemoveLegacyCustomFolder(path) },
                                        label = { Text(path) },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Remove $path",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Concise safe-removal note
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Removing a folder stops future scans. Existing files on your device are never deleted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun FolderSourceRow(
    source: FolderSourceUiModel,
    onReconnect: () -> Unit,
    onRemove: () -> Unit
) {
    val semantic = LocalShotBinColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("folder_source_row_${source.sourceId}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (source.hasAccess) Icons.Rounded.Folder else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (source.hasAccess) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(22.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = source.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = source.relativePathHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ShotBinCountPill(
                        text = if (source.hasAccess) "Access active" else "Access revoked",
                        containerColor = if (source.hasAccess) {
                            semantic.keptContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                        contentColor = if (source.hasAccess) {
                            semantic.onKeptContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        }
                    )
                    Text(
                        text = "${source.trackedItemCount} tracked",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("remove_folder_source_${source.sourceId}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Remove ${source.displayName}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!source.hasAccess) {
            OutlinedButton(
                onClick = onReconnect,
                shape = ShotBinTokens.ControlShape,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("reconnect_folder_source_${source.sourceId}")
            ) {
                Text("Reconnect folder")
            }
        }
    }
}
