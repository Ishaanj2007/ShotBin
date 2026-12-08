package com.ishaan.shotbin.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.domain.FolderMatcher

/**
 * Compact Material 3 Expressive segmented view-mode selector for switching seamlessly
 * between List, 3-Column Grid, and Polaroid Swipe presentations.
 */
@Composable
fun ViewModeSelector(
    selectedMode: ViewMode,
    onSelectMode: (ViewMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = listOf(
        ConnectedGroupOption(
            value = ViewMode.LIST,
            label = ViewMode.LIST.label,
            selectedIcon = Icons.AutoMirrored.Rounded.ViewList,
            unselectedIcon = Icons.AutoMirrored.Rounded.ViewList,
            testTag = "view_mode_list"
        ),
        ConnectedGroupOption(
            value = ViewMode.GRID,
            label = ViewMode.GRID.label,
            selectedIcon = Icons.Rounded.GridView,
            unselectedIcon = Icons.Rounded.GridView,
            testTag = "view_mode_grid"
        ),
        ConnectedGroupOption(
            value = ViewMode.SWIPE,
            label = ViewMode.SWIPE.label,
            selectedIcon = Icons.Rounded.Style,
            unselectedIcon = Icons.Rounded.Style,
            testTag = "view_mode_swipe"
        )
    )
    ExpressiveConnectedButtonGroup(
        options = options,
        selectedValue = selectedMode,
        onSelect = onSelectMode,
        modifier = modifier.testTag("view_mode_selector")
    )
}

/**
 * Compact modal sheet showing active screenshot and folder sources plus quick actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaSourceSelector(
    customFolders: Set<String>,
    safFolderNames: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onImportViaPhotoPicker: () -> Unit,
    onManageFoldersInSettings: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Media sources",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            ShotBinSurfaceCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
            ) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    headlineContent = {
                        Text("Default Screenshots", style = MaterialTheme.typography.titleSmall)
                    },
                    supportingContent = {
                        Text(
                            text = FolderMatcher.defaultScreenshotPathHints.take(3).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    trailingContent = {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Active",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )

                ShotBinInsetDivider()

                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    },
                    headlineContent = {
                        Text("Selected image folders", style = MaterialTheme.typography.titleSmall)
                    },
                    supportingContent = {
                        val combined = (safFolderNames + customFolders.sorted()).distinct()
                        Text(
                            text = if (combined.isEmpty()) {
                                "None selected"
                            } else {
                                combined.joinToString(" · ")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onManageFoldersInSettings()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("source_manage_folders_button"),
                    shape = ShotBinTokens.ControlShape
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Manage sources", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onImportViaPhotoPicker()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("source_import_picker_button"),
                    shape = ShotBinTokens.ControlShape
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import photo", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
