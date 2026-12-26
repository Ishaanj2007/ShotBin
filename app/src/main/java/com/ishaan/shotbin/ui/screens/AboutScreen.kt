package com.ishaan.shotbin.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.BuildConfig
import com.ishaan.shotbin.R
import com.ishaan.shotbin.data.updates.AppLinks
import com.ishaan.shotbin.ui.UpdateUiState
import com.ishaan.shotbin.ui.components.DeveloperCard
import com.ishaan.shotbin.ui.components.ShotBinCountPill
import com.ishaan.shotbin.ui.components.ShotBinInsetDivider
import com.ishaan.shotbin.ui.components.ShotBinSectionHeader
import com.ishaan.shotbin.ui.components.ShotBinSurfaceCard
import com.ishaan.shotbin.ui.components.ShotBinTokens
import com.ishaan.shotbin.ui.components.UpdateNotificationCard
import com.ishaan.shotbin.ui.theme.LocalShotBinColors

/**
 * Polished About ShotBin & Developer screen using dynamic BuildConfig version/build info,
 * centralized [com.ishaan.shotbin.data.updates.AppLinks] configuration, and live GitHub update controls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    updateState: UpdateUiState,
    onNavigateBack: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onViewUpdateDetails: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    versionName: String = BuildConfig.VERSION_NAME,
    versionCode: Int = BuildConfig.VERSION_CODE
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val config = updateState.linksConfig
    val semantic = LocalShotBinColors.current

    Scaffold(
        modifier = Modifier
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .testTag("about_screen"),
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
                        modifier = Modifier.testTag("about_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Navigate back"
                        )
                    }
                },
                title = {
                    Text(
                        text = "About ShotBin",
                        style = MaterialTheme.typography.titleLarge
                    )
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
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // 1. App Identity Hero Card
                ShotBinSurfaceCard(
                    shape = ShotBinTokens.HeroShape,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = ShotBinTokens.CardShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier.size(76.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(8.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.shotbin_logo),
                                    contentDescription = "ShotBin logo",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("about_brand_logo")
                                )
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "ShotBin",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Timed Screenshot Remover",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Text(
                            text = "ShotBin helps you manage screenshots with timed decisions, quick cleanup actions and a privacy-first local experience.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ShotBinCountPill(
                                text = "Version $versionName",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.testTag("about_version_badge")
                            )
                            ShotBinCountPill(
                                text = "Build $versionCode",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("about_build_badge")
                            )
                        }
                    }
                }

                // 2. Updates Section
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(title = "Updates")
                    UpdateNotificationCard(
                        updateState = updateState,
                        installedVersion = versionName,
                        onCheckForUpdates = onCheckForUpdates,
                        onViewUpdateDetails = onViewUpdateDetails
                    )
                }

                // 3. Developer Section
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(title = "Developer")
                    DeveloperCard(
                        config = config,
                        onOpenUrl = onOpenExternalUrl
                    )
                }

                // 4. Project Source Section (3 distinct centrally-configured links)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(title = "Project source")
                    ShotBinSurfaceCard {
                        ExternalLinkRow(
                            icon = Icons.Rounded.Code,
                            title = "View Source Code",
                            subtitle = if (config.isRepositoryConfigured) {
                                "${config.githubUsername}/${config.repositoryName}"
                            } else {
                                "Repository not published yet"
                            },
                            enabled = config.isRepositoryConfigured,
                            onClick = { onOpenExternalUrl(config.sourceRepositoryUrl) },
                            testTag = "about_link_source"
                        )
                        ShotBinInsetDivider()
                        ExternalLinkRow(
                            icon = Icons.Rounded.NewReleases,
                            title = "View Releases",
                            subtitle = if (config.isRepositoryConfigured) {
                                "GitHub Releases & changelogs (when published)"
                            } else {
                                "Available after initial release"
                            },
                            enabled = config.isRepositoryConfigured,
                            onClick = { onOpenExternalUrl(config.releasesPageUrl) },
                            testTag = "about_link_releases"
                        )
                        ShotBinInsetDivider()
                        ExternalLinkRow(
                            icon = Icons.Rounded.Description,
                            title = "View License",
                            subtitle = if (config.isRepositoryConfigured) {
                                "MIT License"
                            } else {
                                "MIT License · link pending publication"
                            },
                            enabled = config.isRepositoryConfigured,
                            onClick = { onOpenExternalUrl(config.licenseUrl) },
                            testTag = "about_link_license"
                        )
                    }
                }

                // 4b. More by the developer
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(title = "More projects")
                    ShotBinSurfaceCard {
                        ExternalLinkRow(
                            icon = Icons.Rounded.MusicNote,
                            title = "Explore LyricBar",
                            subtitle = "Another Android project by the developer.",
                            enabled = true,
                            onClick = { onOpenExternalUrl(AppLinks.LYRICBAR_REPOSITORY_URL) },
                            testTag = "about_link_lyricbar"
                        )
                    }
                }

                // 5. Privacy & License Info
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShotBinSectionHeader(title = "Privacy & license")
                    ShotBinSurfaceCard {
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = semantic.kept
                                )
                            },
                            headlineContent = {
                                Text("Local-first privacy", style = MaterialTheme.typography.titleSmall)
                            },
                            supportingContent = {
                                Text(
                                    text = "Screenshots, filenames, folder URIs, and cleanup history stay strictly on your device. Update checks only contact GitHub's public Releases API when enabled.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        )
                        ShotBinInsetDivider()
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Rounded.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            headlineContent = {
                                Text("MIT License", style = MaterialTheme.typography.titleSmall)
                            },
                            supportingContent = {
                                Text(
                                    text = "Free and open-source software with no accounts, ads, or paywalls.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ExternalLinkRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    ListItem(
        modifier = Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.58f)
            .testTag(testTag),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        },
        headlineContent = {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
        },
        supportingContent = {
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall)
        },
        trailingContent = {
            if (enabled) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = "Open $title",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                ShotBinCountPill(
                    text = "Pending",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}
