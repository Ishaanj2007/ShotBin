package com.ishaan.shotbin.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.preferences.DeletionMode
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.data.preferences.UserPreferences
import com.ishaan.shotbin.platform.MediaAccessLevel
import com.ishaan.shotbin.ui.PermissionHealth
import com.ishaan.shotbin.ui.components.ShotBinCountPill
import com.ishaan.shotbin.ui.components.ShotBinSurfaceCard
import com.ishaan.shotbin.ui.components.ShotBinTokens
import com.ishaan.shotbin.ui.components.TimerPickerBottomSheet
import com.ishaan.shotbin.ui.theme.LocalShotBinColors
import com.ishaan.shotbin.ui.theme.TimerMonoStyle
import kotlinx.coroutines.delay

@Composable
fun OnboardingScreen(
    preferences: UserPreferences,
    permissionHealth: PermissionHealth,
    onRequestMediaPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onSelectDefaultTimer: (Long) -> Unit,
    onSelectDeletionMode: (DeletionMode) -> Unit,
    onFinishOnboarding: () -> Unit
) {
    var step by remember { mutableIntStateOf(0) }
    var showCustomDefaultPicker by remember { mutableStateOf(false) }

    val primaryInteractionSource = remember { MutableInteractionSource() }
    val primaryPressed by primaryInteractionSource.collectIsPressedAsState()
    val primaryScale by animateFloatAsState(
        targetValue = if (primaryPressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "onboarding_cta_scale"
    )

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f),
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
                .padding(innerPadding)
                .testTag("onboarding_screen"),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 580.dp)
                    .fillMaxSize()
                    .padding(horizontal = ShotBinTokens.ScreenHorizontalPadding, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Smooth animated 3-step progress bar
                OnboardingStepProgressBar(
                    currentStep = step,
                    totalSteps = 3
                )

                // Animated step content transitions
                AnimatedContent(
                    targetState = step,
                    transitionSpec = {
                        val forward = targetState >= initialState
                        val slideIn = slideInHorizontally(
                            animationSpec = tween(280, easing = FastOutSlowInEasing),
                            initialOffsetX = { if (forward) it / 6 else -it / 6 }
                        ) + fadeIn(tween(240))
                        val slideOut = slideOutHorizontally(
                            animationSpec = tween(220, easing = FastOutSlowInEasing),
                            targetOffsetX = { if (forward) -it / 8 else it / 8 }
                        ) + fadeOut(tween(180))
                        slideIn togetherWith slideOut
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 12.dp),
                    label = "onboarding_step_transition"
                ) { currentStep ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        when (currentStep) {
                            0 -> OnboardingWelcomeStep()
                            1 -> OnboardingPermissionsStep(
                                permissionHealth = permissionHealth,
                                onRequestMediaPermission = onRequestMediaPermission,
                                onRequestNotificationPermission = onRequestNotificationPermission,
                                onOpenOverlaySettings = onOpenOverlaySettings
                            )
                            else -> OnboardingDefaultsStep(
                                preferences = preferences,
                                onSelectDefaultTimer = onSelectDefaultTimer,
                                onOpenCustomTimer = { showCustomDefaultPicker = true },
                                onSelectDeletionMode = onSelectDeletionMode
                            )
                        }
                    }
                }

                // Bottom navigation controls (always visible & accessible)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when (step) {
                            0 -> Spacer(modifier = Modifier.width(8.dp))
                            1 -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    TextButton(
                                        onClick = { step = 0 },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("onboarding_back_button")
                                    ) {
                                        Text("Back")
                                    }
                                    TextButton(
                                        onClick = { step = 2 },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("onboarding_skip_permissions_button")
                                    ) {
                                        Text("Skip for now")
                                    }
                                }
                            }
                            else -> {
                                TextButton(
                                    onClick = { step = 1 },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("onboarding_back_button")
                                ) {
                                    Text("Back")
                                }
                            }
                        }

                        Button(
                            onClick = {
                                if (step < 2) step++ else onFinishOnboarding()
                            },
                            interactionSource = primaryInteractionSource,
                            shape = ShotBinTokens.ControlShape,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .then(if (step == 0) Modifier.fillMaxWidth() else Modifier)
                                .graphicsLayer {
                                    scaleX = primaryScale
                                    scaleY = primaryScale
                                }
                                .testTag("onboarding_next_button")
                        ) {
                            Text(
                                text = when (step) {
                                    0 -> "Get Started"
                                    1 -> "Continue"
                                    else -> "Start using ShotBin"
                                },
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                            if (step < 2) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomDefaultPicker) {
        TimerPickerBottomSheet(
            title = "Global default timer",
            subtitle = "Used whenever you apply your quick default expiry.",
            initialDurationMillis = preferences.defaultTimerMillis,
            onDismiss = { showCustomDefaultPicker = false },
            onConfirmDuration = { millis, _ ->
                onSelectDefaultTimer(millis)
                showCustomDefaultPicker = false
            }
        )
    }
}

@Composable
private fun OnboardingStepProgressBar(
    currentStep: Int,
    totalSteps: Int
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("onboarding_progress_bar"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(totalSteps) { index ->
            val fill by animateFloatAsState(
                targetValue = if (index <= currentStep) 1f else 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessLow
                ),
                label = "step_progress_$index"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(5.dp)
                    .clip(ShotBinTokens.PillShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fill)
                        .height(5.dp)
                        .clip(ShotBinTokens.PillShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}

private enum class DemoFlowStage {
    KEEP,
    TIMER,
    DELETE
}

@Composable
private fun OnboardingWelcomeStep() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Balanced ShotBin Branding
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = ShotBinTokens.CardShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier.size(60.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.AutoDelete,
                        contentDescription = "ShotBin icon",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "ShotBin",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Timed Screenshot Remover",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = "Your screenshots deserve a second look. Keep what matters and let ShotBin help clean up the rest.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }

        // Expressive animated media-card Keep / Timer / Delete composition
        AnimatedDecisionFlowShowcase()

        // Concise local-first guarantee pill row
        Surface(
            shape = ShotBinTokens.CompactCardShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = LocalShotBinColors.current.kept,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Safe by default: ignoring a popup keeps your screenshot, and Android always confirms removals.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Native-Compose animated illustration showing a Polaroid screenshot card moving cleanly
 * through Keep, Timer, and Delete actions so the product communicates itself visually.
 */
@Composable
private fun AnimatedDecisionFlowShowcase() {
    val semantic = LocalShotBinColors.current
    var stageIndex by remember { mutableIntStateOf(0) }
    val stages = remember { DemoFlowStage.entries }
    val currentStage = stages[stageIndex]

    LaunchedEffect(Unit) {
        while (true) {
            delay(2_100L)
            stageIndex = (stageIndex + 1) % stages.size
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "onboarding_float")
    val floatOffsetY by infiniteTransition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "floating_card_y"
    )

    val cardOffsetX by animateDpAsState(
        targetValue = when (currentStage) {
            DemoFlowStage.KEEP -> 14.dp
            DemoFlowStage.TIMER -> 0.dp
            DemoFlowStage.DELETE -> (-14).dp
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "demo_card_offset_x"
    )

    val cardRotation by animateFloatAsState(
        targetValue = when (currentStage) {
            DemoFlowStage.KEEP -> 3.5f
            DemoFlowStage.TIMER -> 0f
            DemoFlowStage.DELETE -> -3.5f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "demo_card_rotation"
    )

    val stageAccentBg by animateColorAsState(
        targetValue = when (currentStage) {
            DemoFlowStage.KEEP -> semantic.keptContainer
            DemoFlowStage.TIMER -> semantic.timerContainer
            DemoFlowStage.DELETE -> MaterialTheme.colorScheme.errorContainer
        },
        animationSpec = tween(320),
        label = "demo_stage_bg"
    )

    val stageAccentFg by animateColorAsState(
        targetValue = when (currentStage) {
            DemoFlowStage.KEEP -> semantic.onKeptContainer
            DemoFlowStage.TIMER -> semantic.onTimerContainer
            DemoFlowStage.DELETE -> MaterialTheme.colorScheme.onErrorContainer
        },
        animationSpec = tween(320),
        label = "demo_stage_fg"
    )

    ShotBinSurfaceCard(
        shape = ShotBinTokens.HeroShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.testTag("onboarding_animated_showcase")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp),
                contentAlignment = Alignment.Center
            ) {
                // Soft ambient backdrop halo
                Box(
                    modifier = Modifier
                        .size(164.dp)
                        .clip(CircleShape)
                        .background(stageAccentBg.copy(alpha = 0.42f))
                )

                // Back layered card for depth
                Surface(
                    shape = ShotBinTokens.CardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .width(196.dp)
                        .height(136.dp)
                        .offset(y = 10.dp)
                        .graphicsLayer {
                            rotationZ = -4f
                            scaleX = 0.93f
                            scaleY = 0.93f
                        }
                ) {}

                // Foreground animated Polaroid screenshot card
                Surface(
                    shape = ShotBinTokens.CardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.5.dp, stageAccentFg.copy(alpha = 0.25f)),
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .width(208.dp)
                        .height(144.dp)
                        .offset(x = cardOffsetX, y = floatOffsetY.dp)
                        .graphicsLayer { rotationZ = cardRotation }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Mock screenshot preview area
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            stageAccentBg.copy(alpha = 0.72f),
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = null,
                                tint = stageAccentFg.copy(alpha = 0.75f),
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Polaroid footer badge
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Receipt_042.png",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Surface(
                                shape = ShotBinTokens.PillShape,
                                color = stageAccentBg
                            ) {
                                Text(
                                    text = when (currentStage) {
                                        DemoFlowStage.KEEP -> "Saved"
                                        DemoFlowStage.TIMER -> "Scheduled"
                                        DemoFlowStage.DELETE -> "Android Trash"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = stageAccentFg,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Interactive-style decision stage indicators
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DecisionFlowPill(
                    icon = Icons.Rounded.CheckCircle,
                    label = "Keep",
                    active = currentStage == DemoFlowStage.KEEP,
                    activeBg = semantic.keptContainer,
                    activeFg = semantic.onKeptContainer,
                    modifier = Modifier.weight(1f)
                )
                DecisionFlowPill(
                    icon = Icons.Rounded.Schedule,
                    label = "Timer",
                    active = currentStage == DemoFlowStage.TIMER,
                    activeBg = semantic.timerContainer,
                    activeFg = semantic.onTimerContainer,
                    modifier = Modifier.weight(1f)
                )
                DecisionFlowPill(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete",
                    active = currentStage == DemoFlowStage.DELETE,
                    activeBg = MaterialTheme.colorScheme.errorContainer,
                    activeFg = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun DecisionFlowPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeBg: Color,
    activeFg: Color,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = if (active) activeBg else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = tween(250),
        label = "flow_pill_bg_$label"
    )
    val fg by animateColorAsState(
        targetValue = if (active) activeFg else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(250),
        label = "flow_pill_fg_$label"
    )

    Surface(
        modifier = modifier,
        shape = ShotBinTokens.PillShape,
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun OnboardingPermissionsStep(
    permissionHealth: PermissionHealth,
    onRequestMediaPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenOverlaySettings: () -> Unit
) {
    val semantic = LocalShotBinColors.current
    var revealIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        revealIndex = 1
        delay(60L)
        revealIndex = 2
        delay(60L)
        revealIndex = 3
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "Permissions, clearly explained",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Grant each permission separately when you're ready. Optional permissions can be skipped or changed anytime in Settings.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    // A. Screenshot Access
    AnimatedVisibility(
        visible = revealIndex >= 1,
        enter = fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 6 }
    ) {
        val mediaLevel = permissionHealth.mediaAccessLevel
        val mediaStatusText = when (mediaLevel) {
            MediaAccessLevel.FULL -> "Full access granted"
            MediaAccessLevel.PARTIAL -> "Limited access"
            MediaAccessLevel.DENIED -> "Permission not granted"
        }
        val mediaActionLabel = when (mediaLevel) {
            MediaAccessLevel.FULL -> "Granted"
            MediaAccessLevel.PARTIAL -> "Manage Access"
            MediaAccessLevel.DENIED -> "Grant Media Access"
        }
        val mediaStatusBg = when (mediaLevel) {
            MediaAccessLevel.FULL -> semantic.keptContainer
            MediaAccessLevel.PARTIAL -> semantic.timerContainer
            MediaAccessLevel.DENIED -> MaterialTheme.colorScheme.surfaceContainerHigh
        }
        val mediaStatusFg = when (mediaLevel) {
            MediaAccessLevel.FULL -> semantic.onKeptContainer
            MediaAccessLevel.PARTIAL -> semantic.onTimerContainer
            MediaAccessLevel.DENIED -> MaterialTheme.colorScheme.onSurfaceVariant
        }

        OnboardingPermissionCard(
            icon = if (mediaLevel == MediaAccessLevel.PARTIAL) Icons.Rounded.WarningAmber else Icons.Rounded.PhotoLibrary,
            title = "Screenshot Access",
            statusLabel = mediaStatusText,
            statusBg = mediaStatusBg,
            statusFg = mediaStatusFg,
            isComplete = mediaLevel == MediaAccessLevel.FULL,
            explanation = "ShotBin needs access to your image library to detect newly saved screenshots and keep their cleanup status updated. Your media stays on your device.",
            highlights = listOf(
                "Full access enables automatic screenshot discovery.",
                "Limited access only shares selected images and may prevent automatic detection.",
                "You can still pick folders via Android's folder picker or import manually via Photo Picker."
            ),
            actionLabel = mediaActionLabel,
            actionEnabled = mediaLevel != MediaAccessLevel.FULL,
            onActionClick = onRequestMediaPermission,
            cardTestTag = "onboarding_card_media",
            statusTestTag = "onboarding_status_media",
            actionTestTag = "onboarding_grant_media"
        )
    }

    // B. Cleanup Notifications
    AnimatedVisibility(
        visible = revealIndex >= 2,
        enter = fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 6 }
    ) {
        val granted = permissionHealth.notificationsGranted
        OnboardingPermissionCard(
            icon = Icons.Rounded.NotificationsActive,
            title = "Cleanup Notifications",
            statusLabel = if (granted) "Allowed" else "Optional · Off",
            statusBg = if (granted) semantic.keptContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            statusFg = if (granted) semantic.onKeptContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            isComplete = granted,
            explanation = "Get important reminders when screenshot timers expire and use quick actions when the floating popup is unavailable.",
            highlights = listOf(
                "Fallback Keep / Timer / Delete decision actions.",
                "Expiry and retention approval reminders.",
                "Future update availability alerts."
            ),
            actionLabel = if (granted) "Granted" else "Enable Notifications",
            actionEnabled = !granted,
            onActionClick = onRequestNotificationPermission,
            cardTestTag = "onboarding_card_notifications",
            statusTestTag = "onboarding_status_notifications",
            actionTestTag = "onboarding_grant_notifications"
        )
    }

    // C. 5-Second Floating Popup (Special Overlay Access)
    AnimatedVisibility(
        visible = revealIndex >= 3,
        enter = fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 6 }
    ) {
        val granted = permissionHealth.overlayGranted
        OnboardingPermissionCard(
            icon = Icons.Rounded.Layers,
            title = "5-Second Floating Popup",
            statusLabel = if (granted) "Enabled" else "Optional · Off",
            statusBg = if (granted) semantic.keptContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            statusFg = if (granted) semantic.onKeptContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            isComplete = granted,
            explanation = "Show a small ShotBin decision card immediately after capturing a screenshot, so you can Keep it, Delete it or set a timer without opening the app.",
            highlights = listOf(
                "Requires Android's Display over other apps special access.",
                "Completely optional — when disabled, ShotBin uses notifications and its in-app manager instead."
            ),
            actionLabel = if (granted) "Enabled" else "Enable Floating Popup",
            actionEnabled = !granted,
            onActionClick = onOpenOverlaySettings,
            cardTestTag = "onboarding_card_overlay",
            statusTestTag = "onboarding_status_overlay",
            actionTestTag = "onboarding_grant_overlay"
        )
    }
}

@Composable
private fun OnboardingPermissionCard(
    icon: ImageVector,
    title: String,
    statusLabel: String,
    statusBg: Color,
    statusFg: Color,
    isComplete: Boolean,
    explanation: String,
    highlights: List<String>,
    actionLabel: String,
    actionEnabled: Boolean,
    onActionClick: () -> Unit,
    cardTestTag: String,
    statusTestTag: String,
    actionTestTag: String
) {
    val semantic = LocalShotBinColors.current
    val containerColor by animateColorAsState(
        targetValue = if (isComplete) {
            semantic.keptContainer.copy(alpha = 0.28f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(260),
        label = "perm_card_bg_$title"
    )

    ShotBinSurfaceCard(
        containerColor = containerColor,
        border = BorderStroke(
            width = 1.dp,
            color = if (isComplete) {
                semantic.kept.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            }
        ),
        modifier = Modifier.testTag(cardTestTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(ShotBinTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            if (isComplete) semantic.keptContainer else MaterialTheme.colorScheme.primaryContainer
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isComplete) Icons.Rounded.CheckCircle else icon,
                        contentDescription = null,
                        tint = if (isComplete) semantic.onKeptContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    ShotBinCountPill(
                        text = statusLabel,
                        containerColor = statusBg,
                        contentColor = statusFg,
                        modifier = Modifier.testTag(statusTestTag)
                    )
                }
            }

            Text(
                text = explanation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                highlights.forEach { point ->
                    Text(
                        text = "• $point",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OutlinedButton(
                onClick = onActionClick,
                enabled = actionEnabled,
                shape = ShotBinTokens.ControlShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(actionTestTag)
            ) {
                if (!actionEnabled) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = semantic.kept,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun OnboardingDefaultsStep(
    preferences: UserPreferences,
    onSelectDefaultTimer: (Long) -> Unit,
    onOpenCustomTimer: () -> Unit,
    onSelectDeletionMode: (DeletionMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "Cleanup defaults",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Choose how long scheduled screenshots stay before becoming ready for removal. You can adjust these anytime in Settings.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    ShotBinSurfaceCard(
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(ShotBinTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Rounded.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text("Default expiry timer", style = MaterialTheme.typography.titleSmall)
                }
                ShotBinCountPill(
                    text = TimerPresets.formatDuration(preferences.defaultTimerMillis),
                    containerColor = LocalShotBinColors.current.timerContainer,
                    contentColor = LocalShotBinColors.current.onTimerContainer
                )
            }

            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TimerPresets.standardPresets.forEach { preset ->
                    FilterChip(
                        selected = preferences.defaultTimerMillis == preset.durationMillis,
                        onClick = { onSelectDefaultTimer(preset.durationMillis) },
                        label = {
                            Text(
                                text = preset.label,
                                style = TimerMonoStyle,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.testTag("onboarding_timer_${preset.label}")
                    )
                }
                val isCustom = TimerPresets.standardPresets.none {
                    it.durationMillis == preferences.defaultTimerMillis
                }
                FilterChip(
                    selected = isCustom,
                    onClick = onOpenCustomTimer,
                    label = {
                        Text(
                            text = "Custom",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.testTag("onboarding_timer_custom")
                )
            }

            Text(
                text = "Used whenever you tap the quick timer action on a screenshot.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    ShotBinSurfaceCard(
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(ShotBinTokens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text("When clearing Trash", style = MaterialTheme.typography.titleSmall)
            }

            DeletionModeOptionCard(
                title = "Move to Android Trash (Recommended)",
                subtitle = "Moves screenshots to your device's Trash after Android confirmation.",
                selected = preferences.deletionMode == DeletionMode.MOVE_TO_TRASH,
                onClick = { onSelectDeletionMode(DeletionMode.MOVE_TO_TRASH) },
                testTag = "onboarding_mode_trash"
            )

            DeletionModeOptionCard(
                title = "Permanent Delete",
                subtitle = "Reclaims storage immediately after Android confirmation. Cannot be undone.",
                selected = preferences.deletionMode == DeletionMode.PERMANENT_DELETE,
                onClick = { onSelectDeletionMode(DeletionMode.PERMANENT_DELETE) },
                testTag = "onboarding_mode_permanent"
            )
        }
    }
}

@Composable
private fun DeletionModeOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = ShotBinTokens.ControlShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
