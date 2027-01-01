package com.ishaan.shotbin.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwipeLeft
import androidx.compose.material.icons.rounded.SwipeRight
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.preferences.SwipeAction
import com.ishaan.shotbin.data.preferences.TimerPresets
import com.ishaan.shotbin.ui.DeletedActionOutcome
import com.ishaan.shotbin.ui.DeletedActionStatus
import com.ishaan.shotbin.ui.DeletedActionType
import com.ishaan.shotbin.ui.theme.LocalShotBinColors
import com.ishaan.shotbin.ui.theme.ShotBinSemanticColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Mode C — ShotBin's Polaroid-inspired Swipe View card deck for Pending / Kept items.
 *
 * Interaction model:
 * - Swipe left -> [swipeLeftAction] (configurable in Settings)
 * - Swipe right -> [swipeRightAction] (configurable in Settings)
 * - Swipe down -> immediately applies [defaultTimerMillis]
 *
 * Guarantees directional axis locking, single execution (prevents pointer + button double-fire),
 * live Settings closure updates, and clean cancellation below threshold.
 */
@Composable
fun MediaSwipeCard(
    item: MediaItemUiModel,
    nextItem: MediaItemUiModel?,
    currentIndex: Int,
    totalCount: Int,
    nowMillis: Long,
    swipeLeftAction: SwipeAction,
    swipeRightAction: SwipeAction,
    defaultTimerMillis: Long = TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
    gesturesEnabled: Boolean = true,
    interactionLocked: Boolean = false,
    deleteResetEventId: Long = 0L,
    showDirectionHints: Boolean = true,
    onCommitStateChange: (Boolean) -> Unit = {},
    onOpenDetail: () -> Unit,
    onApplyDefaultTimer: (MediaItemUiModel) -> Unit = {},
    onExecuteSwipeAction: (MediaItemUiModel, SwipeAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalShotBinColors.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    val commitThresholdPx = with(density) { 96.dp.toPx() }
    val minVerticalCommitThresholdPx = with(density) { 52.dp.toPx() }
    val hintThresholdPx = with(density) { 26.dp.toPx() }
    val exitHorizontalPx = with(density) { 460.dp.toPx() }
    val exitVerticalPx = with(density) { 520.dp.toPx() }

    val currentItem by rememberUpdatedState(item)
    val currentLeftAction by rememberUpdatedState(swipeLeftAction)
    val currentRightAction by rememberUpdatedState(swipeRightAction)
    val currentDefaultTimerMillis by rememberUpdatedState(defaultTimerMillis)
    val currentOnExecute by rememberUpdatedState(onExecuteSwipeAction)
    val currentOnApplyDefaultTimer by rememberUpdatedState(onApplyDefaultTimer)
    val currentOnCommitStateChange by rememberUpdatedState(onCommitStateChange)
    val currentGesturesEnabled by rememberUpdatedState(gesturesEnabled)
    val currentInteractionLocked by rememberUpdatedState(interactionLocked)

    val dragOffset = remember(item.id) { Animatable(Offset.Zero, Offset.VectorConverter) }
    var isCommitting by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(deleteResetEventId) {
        if (deleteResetEventId > 0L) {
            isCommitting = false
            currentOnCommitStateChange(false)
            dragOffset.animateTo(
                targetValue = Offset.Zero,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    DisposableEffect(item.id) {
        onDispose {
            currentOnCommitStateChange(false)
        }
    }

    val x = dragOffset.value.x
    val y = dragOffset.value.y

    val downProgress = (y / commitThresholdPx).coerceIn(0f, 1f)
    val rightProgress = (x / commitThresholdPx).coerceIn(0f, 1f)
    val leftProgress = (-x / commitThresholdPx).coerceIn(0f, 1f)

    val rawPreviewDirection = if (gesturesEnabled) {
        classifySwipeDirection(x, y, hintThresholdPx, lockedAxis = null)
    } else {
        SwipePreviewDirection.NONE
    }
    val previewDirection = if (
        rawPreviewDirection == SwipePreviewDirection.DOWN_DEFAULT_TIMER &&
        item.lifecycleState != LifecycleState.PENDING_DECISION &&
        item.lifecycleState != LifecycleState.TIMED
    ) {
        SwipePreviewDirection.NONE
    } else {
        rawPreviewDirection
    }

    val nextCardScale = 0.94f + (maxOf(downProgress, rightProgress, leftProgress) * 0.04f)

    Column(
        modifier = modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .testTag("media_swipe_card_${item.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            if (nextItem != null) {
                Surface(
                    shape = ShotBinTokens.HeroShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .graphicsLayer {
                            scaleX = nextCardScale
                            scaleY = nextCardScale
                            translationY = 14.dp.toPx()
                        }
                        .alpha(0.72f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                    ) {
                        AdaptiveMediaPreview(
                            contentUri = nextItem.contentUri,
                            contentDescription = "Next item preview",
                            shape = ShotBinTokens.CompactCardShape,
                            fillAvailableSpace = true,
                            previewTag = "next_swipe_media_preview",
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                        Spacer(modifier = Modifier.height(40.dp))
                    }
                }
            }

            Surface(
                shape = ShotBinTokens.HeroShape,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                tonalElevation = 1.dp,
                shadowElevation = 2.dp,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 4.dp)
                    .graphicsLayer {
                        translationX = x
                        translationY = y
                        rotationZ = (x / 30f).coerceIn(-11f, 11f)
                    }
                    .pointerInput(item.id) {
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (!currentGesturesEnabled || isCommitting || currentInteractionLocked) {
                                return@awaitEachGesture
                            }

                            var rawX = 0f
                            var rawY = 0f
                            var lockedAxis = DragAxis.NONE
                            var dragStarted = false

                            val finished = drag(down.id) { change ->
                                if (!currentGesturesEnabled || isCommitting || currentInteractionLocked) {
                                    return@drag
                                }
                                val delta = change.positionChange()
                                rawX += delta.x
                                rawY += delta.y

                                if (!dragStarted && hypot(rawX, rawY) > touchSlop) {
                                    dragStarted = true
                                    lockedAxis = when {
                                        abs(rawX) >= abs(rawY) -> DragAxis.HORIZONTAL
                                        rawY > 0f -> DragAxis.VERTICAL_DOWN
                                        else -> DragAxis.NONE
                                    }
                                }

                                if (dragStarted && lockedAxis != DragAxis.NONE) {
                                    change.consume()
                                    val clamped = when (lockedAxis) {
                                        DragAxis.HORIZONTAL -> Offset(
                                            x = rawX.coerceIn(-420f, 420f),
                                            y = (rawY * 0.14f).coerceIn(-24f, 36f)
                                        )
                                        DragAxis.VERTICAL_DOWN -> Offset(
                                            x = (rawX * 0.14f).coerceIn(-36f, 36f),
                                            y = rawY.coerceIn(0f, 420f)
                                        )
                                        DragAxis.NONE -> Offset.Zero
                                    }
                                    scope.launch { dragOffset.snapTo(clamped) }
                                }
                            }

                            if (!dragStarted || !currentGesturesEnabled || isCommitting) {
                                return@awaitEachGesture
                            }

                            if (!finished) {
                                if (!isCommitting) {
                                    scope.launch {
                                        dragOffset.animateTo(Offset.Zero, spring())
                                    }
                                }
                                return@awaitEachGesture
                            }

                            val effectiveCommitThresholdPx = if (lockedAxis == DragAxis.VERTICAL_DOWN) {
                                minOf(
                                    commitThresholdPx,
                                    (size.height * 0.42f).coerceAtLeast(minVerticalCommitThresholdPx)
                                )
                            } else {
                                commitThresholdPx
                            }
                            val dir = classifySwipeDirection(rawX, rawY, effectiveCommitThresholdPx, lockedAxis)
                            when (dir) {
                                SwipePreviewDirection.NONE -> {
                                    scope.launch {
                                        dragOffset.animateTo(
                                            targetValue = Offset.Zero,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        )
                                    }
                                }

                                SwipePreviewDirection.DOWN_DEFAULT_TIMER -> {
                                    when (currentItem.lifecycleState) {
                                        LifecycleState.PENDING_DECISION -> {
                                            isCommitting = true
                                            currentOnCommitStateChange(true)
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            scope.launch {
                                                try {
                                                    dragOffset.animateTo(
                                                        targetValue = Offset(
                                                            (rawX * 0.2f).coerceIn(-72f, 72f),
                                                            exitVerticalPx
                                                        ),
                                                        animationSpec = tween(durationMillis = 175)
                                                    )
                                                    currentOnApplyDefaultTimer(currentItem)
                                                } finally {
                                                    delay(160L)
                                                    if (currentItem.id == item.id) {
                                                        dragOffset.snapTo(Offset.Zero)
                                                        isCommitting = false
                                                        currentOnCommitStateChange(false)
                                                    }
                                                }
                                            }
                                        }

                                        LifecycleState.TIMED -> {
                                            isCommitting = true
                                            currentOnCommitStateChange(true)
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch {
                                                try {
                                                    dragOffset.animateTo(
                                                        targetValue = Offset.Zero,
                                                        animationSpec = spring(
                                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                                            stiffness = Spring.StiffnessMedium
                                                        )
                                                    )
                                                    currentOnExecute(currentItem, SwipeAction.CHANGE_TIMER)
                                                } finally {
                                                    isCommitting = false
                                                    currentOnCommitStateChange(false)
                                                }
                                            }
                                        }

                                        else -> {
                                            scope.launch {
                                                dragOffset.animateTo(
                                                    targetValue = Offset.Zero,
                                                    animationSpec = spring(
                                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                                        stiffness = Spring.StiffnessMediumLow
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }

                                SwipePreviewDirection.LEFT,
                                SwipePreviewDirection.RIGHT -> {
                                    val action = if (dir == SwipePreviewDirection.LEFT) {
                                        currentLeftAction
                                    } else {
                                        currentRightAction
                                    }
                                    when (action) {
                                        SwipeAction.NONE -> {
                                            scope.launch {
                                                dragOffset.animateTo(
                                                    targetValue = Offset.Zero,
                                                    animationSpec = spring(
                                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                                        stiffness = Spring.StiffnessMediumLow
                                                    )
                                                )
                                            }
                                        }

                                        SwipeAction.CHANGE_TIMER -> {
                                            isCommitting = true
                                            currentOnCommitStateChange(true)
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch {
                                                try {
                                                    dragOffset.animateTo(
                                                        targetValue = Offset.Zero,
                                                        animationSpec = spring(
                                                            dampingRatio = Spring.DampingRatioNoBouncy,
                                                            stiffness = Spring.StiffnessMedium
                                                        )
                                                    )
                                                    currentOnExecute(currentItem, SwipeAction.CHANGE_TIMER)
                                                } finally {
                                                    isCommitting = false
                                                    currentOnCommitStateChange(false)
                                                }
                                            }
                                        }

                                        SwipeAction.KEEP,
                                        SwipeAction.DELETE -> {
                                            isCommitting = true
                                            currentOnCommitStateChange(true)
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val exitX = if (dir == SwipePreviewDirection.LEFT) {
                                                -exitHorizontalPx
                                            } else {
                                                exitHorizontalPx
                                            }
                                            scope.launch {
                                                try {
                                                    dragOffset.animateTo(
                                                        targetValue = Offset(
                                                            x = exitX,
                                                            y = (rawY * 0.25f).coerceIn(-64f, 120f)
                                                        ),
                                                        animationSpec = tween(durationMillis = 175)
                                                    )
                                                    currentOnExecute(currentItem, action)
                                                } finally {
                                                    delay(80L)
                                                    if (currentItem.id == item.id) {
                                                        dragOffset.snapTo(Offset.Zero)
                                                        isCommitting = false
                                                        currentOnCommitStateChange(false)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clickable(
                                enabled = !isCommitting && !interactionLocked,
                                onClick = onOpenDetail
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        AdaptiveMediaPreview(
                            contentUri = item.contentUri,
                            contentDescription = "Preview of ${item.displayName}",
                            shape = ShotBinTokens.CompactCardShape,
                            fillAvailableSpace = true,
                            previewTag = "swipe_media_preview_${item.id}",
                            modifier = Modifier.fillMaxSize()
                        )

                        val activeProgress = when (previewDirection) {
                            SwipePreviewDirection.LEFT -> leftProgress
                            SwipePreviewDirection.RIGHT -> rightProgress
                            SwipePreviewDirection.DOWN_DEFAULT_TIMER -> downProgress
                            SwipePreviewDirection.NONE -> 0f
                        }
                        val activeFeedbackKind = when (previewDirection) {
                            SwipePreviewDirection.LEFT -> resolveSwipeFeedbackKind(swipeLeftAction)
                            SwipePreviewDirection.RIGHT -> resolveSwipeFeedbackKind(swipeRightAction)
                            SwipePreviewDirection.DOWN_DEFAULT_TIMER -> SwipeFeedbackKind.TIMER_YELLOW
                            SwipePreviewDirection.NONE -> SwipeFeedbackKind.NONE
                        }
                        val gradientAlpha = computeSwipeFeedbackAlpha(activeProgress)
                        val feedbackEdge = when (previewDirection) {
                            SwipePreviewDirection.LEFT -> SwipeFeedbackEdge.RIGHT
                            SwipePreviewDirection.RIGHT -> SwipeFeedbackEdge.LEFT
                            SwipePreviewDirection.DOWN_DEFAULT_TIMER -> SwipeFeedbackEdge.TOP
                            SwipePreviewDirection.NONE -> SwipeFeedbackEdge.LEFT
                        }

                        if (previewDirection != SwipePreviewDirection.NONE &&
                            activeFeedbackKind != SwipeFeedbackKind.NONE &&
                            gradientAlpha > 0f
                        ) {
                            val gradientColor = resolveSwipeFeedbackColor(
                                kind = activeFeedbackKind,
                                colorScheme = MaterialTheme.colorScheme
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        brush = swipeDirectionalGradientBrush(
                                            color = gradientColor,
                                            alpha = gradientAlpha,
                                            edge = feedbackEdge
                                        ),
                                        shape = ShotBinTokens.CompactCardShape
                                    )
                            )
                        }

                        if (previewDirection != SwipePreviewDirection.NONE) {
                            val pillVisuals = swipeOverlayVisuals(
                                direction = previewDirection,
                                leftAction = swipeLeftAction,
                                rightAction = swipeRightAction,
                                defaultTimerMillis = currentDefaultTimerMillis,
                                lifecycleState = item.lifecycleState,
                                semantic = semantic,
                                scheme = MaterialTheme.colorScheme
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        MaterialTheme.colorScheme.scrim.copy(alpha = 0.14f * activeProgress),
                                        ShotBinTokens.CompactCardShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    shape = ShotBinTokens.PillShape,
                                    color = pillVisuals.bg,
                                    shadowElevation = 3.dp,
                                    modifier = Modifier.graphicsLayer {
                                        val pillScale = 0.92f + (0.08f * activeProgress)
                                        scaleX = pillScale
                                        scaleY = pillScale
                                        alpha = 0.45f + (0.55f * activeProgress)
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = pillVisuals.icon,
                                            contentDescription = null,
                                            tint = pillVisuals.fg,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = pillVisuals.text,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = pillVisuals.fg
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = item.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            MediaStatusChip(
                                item = item,
                                nowMillis = nowMillis
                            )
                        }

                        ShotBinCountPill(
                            text = "${currentIndex + 1} of $totalCount",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("swipe_position_indicator")
                        )
                    }
                }
            }
        }

        if (gesturesEnabled && showDirectionHints) {
            SwipeDirectionHintStrip(
                swipeLeftAction = swipeLeftAction,
                swipeRightAction = swipeRightAction,
                defaultTimerMillis = defaultTimerMillis,
                hasActiveTimer = item.lifecycleState == LifecycleState.TIMED,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            )
        }
    }
}

/**
 * Deleted Swipe Mode card deck supporting three real, guarded actions:
 * - Swipe left -> Permanently delete (deliberate threshold, bypasses extra ShotBin confirm dialog
 *   while still respecting Android's native deletion consent UI when required)
 * - Swipe down -> Move to Android Trash (only when item is in ShotBin holding queue)
 * - Swipe right -> Restore (immediate for ShotBin holding queue, Android untrash consent for Trash)
 *
 * Waits for the real operation outcome ([actionOutcome]) before animating off-screen or springing
 * back on cancel/failure; never optimistically dismisses a card.
 */
@Composable
fun DeletedSwipeDeckCard(
    item: MediaItemUiModel,
    nextItem: MediaItemUiModel?,
    currentIndex: Int,
    totalCount: Int,
    nowMillis: Long,
    operationInProgress: Boolean = false,
    actionOutcome: DeletedActionOutcome? = null,
    showDirectionHints: Boolean = true,
    handleExitAnimationInternally: Boolean = true,
    onPendingGestureChange: (Boolean) -> Unit = {},
    onSwipeRestore: (MediaItemUiModel) -> Unit,
    onSwipeMoveToAndroidTrash: (MediaItemUiModel) -> Unit,
    onSwipePermanentDelete: (MediaItemUiModel) -> Unit = {},
    onOpenDetail: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalShotBinColors.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current

    val commitThresholdPx = with(density) { 96.dp.toPx() }
    val destructiveCommitThresholdPx = with(density) { 124.dp.toPx() }
    val hintThresholdPx = with(density) { 26.dp.toPx() }
    val velocityMinDistancePx = with(density) { 44.dp.toPx() }
    val commitVelocityPxPerSec = with(density) { 900.dp.toPx() }
    val destructiveVelocityMinDistancePx = with(density) { 68.dp.toPx() }
    val destructiveCommitVelocityPxPerSec = with(density) { 1150.dp.toPx() }
    val holdHorizontalPx = with(density) { 56.dp.toPx() }
    val holdVerticalPx = with(density) { 56.dp.toPx() }
    val exitHorizontalPx = with(density) { 460.dp.toPx() }
    val exitVerticalPx = with(density) { 520.dp.toPx() }

    val currentItem by rememberUpdatedState(item)
    val currentOperationInProgress by rememberUpdatedState(operationInProgress)
    val currentHandleExitInternally by rememberUpdatedState(handleExitAnimationInternally)
    val currentOnPendingGestureChange by rememberUpdatedState(onPendingGestureChange)
    val currentOnSwipeRestore by rememberUpdatedState(onSwipeRestore)
    val currentOnSwipeMoveToAndroidTrash by rememberUpdatedState(onSwipeMoveToAndroidTrash)
    val currentOnSwipePermanentDelete by rememberUpdatedState(onSwipePermanentDelete)

    val dragOffset = remember(item.id) { Animatable(Offset.Zero, Offset.VectorConverter) }
    var pendingSwipeAction by remember(item.id) { mutableStateOf<DeletedActionType?>(null) }
    var lastHandledOutcomeId by remember(item.id) { mutableStateOf<Long?>(null) }

    val isInteractionLocked = operationInProgress || pendingSwipeAction != null

    DisposableEffect(item.id) {
        onDispose {
            currentOnPendingGestureChange(false)
        }
    }

    LaunchedEffect(actionOutcome?.eventId, item.id) {
        val outcome = actionOutcome ?: return@LaunchedEffect
        if (outcome.eventId == lastHandledOutcomeId) return@LaunchedEffect
        if (item.id !in outcome.mediaIds) return@LaunchedEffect
        lastHandledOutcomeId = outcome.eventId

        when (outcome.status) {
            DeletedActionStatus.SUCCEEDED -> {
                if (currentHandleExitInternally) {
                    val exitTarget = when (outcome.action) {
                        DeletedActionType.RESTORE -> Offset(exitHorizontalPx, 0f)
                        DeletedActionType.MOVE_TO_ANDROID_TRASH -> Offset(0f, exitVerticalPx)
                        DeletedActionType.PERMANENT_DELETE -> Offset(-exitHorizontalPx, 0f)
                    }
                    dragOffset.animateTo(
                        targetValue = exitTarget,
                        animationSpec = tween(durationMillis = 190, easing = FastOutSlowInEasing)
                    )
                }
                pendingSwipeAction = null
                currentOnPendingGestureChange(false)
            }
            DeletedActionStatus.CANCELLED,
            DeletedActionStatus.FAILED -> {
                pendingSwipeAction = null
                currentOnPendingGestureChange(false)
                dragOffset.animateTo(
                    targetValue = Offset.Zero,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }

    val x = dragOffset.value.x
    val y = dragOffset.value.y

    val leftProgress = (-x / destructiveCommitThresholdPx).coerceIn(0f, 1f)
    val rightProgress = (x / commitThresholdPx).coerceIn(0f, 1f)
    val downProgress = if (item.isInShotBinQueue) {
        (y / commitThresholdPx).coerceIn(0f, 1f)
    } else {
        0f
    }

    val previewAction: DeletedActionType? = when {
        pendingSwipeAction != null -> pendingSwipeAction
        x <= -hintThresholdPx && abs(x) > abs(y) * 1.15f -> DeletedActionType.PERMANENT_DELETE
        x >= hintThresholdPx && x > abs(y) * 1.15f -> DeletedActionType.RESTORE
        item.isInShotBinQueue && y >= hintThresholdPx && y > abs(x) * 1.15f -> DeletedActionType.MOVE_TO_ANDROID_TRASH
        else -> null
    }

    val nextCardScale = 0.94f + (maxOf(leftProgress, rightProgress, downProgress) * 0.04f)

    Column(
        modifier = modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .testTag("deleted_swipe_card_${item.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            if (nextItem != null) {
                Surface(
                    shape = ShotBinTokens.HeroShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .graphicsLayer {
                            scaleX = nextCardScale
                            scaleY = nextCardScale
                            translationY = 14.dp.toPx()
                        }
                        .alpha(0.72f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                    ) {
                        AdaptiveMediaPreview(
                            contentUri = nextItem.contentUri,
                            contentDescription = "Next trash item preview",
                            shape = ShotBinTokens.CompactCardShape,
                            fillAvailableSpace = true,
                            previewTag = "deleted_next_swipe_media_preview",
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                        Spacer(modifier = Modifier.height(40.dp))
                    }
                }
            }

            Surface(
                shape = ShotBinTokens.HeroShape,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                tonalElevation = 1.dp,
                shadowElevation = 2.dp,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 4.dp)
                    .graphicsLayer {
                        translationX = x
                        translationY = y
                        rotationZ = (x / 30f).coerceIn(-11f, 11f)
                    }
                    .pointerInput(item.id) {
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (currentOperationInProgress || pendingSwipeAction != null) {
                                return@awaitEachGesture
                            }

                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)

                            var rawX = 0f
                            var rawY = 0f
                            var lockedAxis = DragAxis.NONE
                            var dragStarted = false
                            var thresholdHapticFired = false

                            val finished = drag(down.id) { change ->
                                if (currentOperationInProgress || pendingSwipeAction != null) {
                                    return@drag
                                }
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                val delta = change.positionChange()
                                rawX += delta.x
                                rawY += delta.y

                                if (!dragStarted && hypot(rawX, rawY) > touchSlop) {
                                    dragStarted = true
                                    lockedAxis = when {
                                        abs(rawX) >= abs(rawY) -> DragAxis.HORIZONTAL
                                        rawY > 0f -> DragAxis.VERTICAL_DOWN
                                        else -> DragAxis.NONE
                                    }
                                }

                                if (dragStarted && lockedAxis != DragAxis.NONE) {
                                    change.consume()
                                    val clamped = when (lockedAxis) {
                                        DragAxis.HORIZONTAL -> {
                                            if (rawX >= 0f) {
                                                // Swipe right -> Restore (full responsive tracking)
                                                Offset(
                                                    x = rawX.coerceIn(0f, 440f),
                                                    y = (rawY * 0.14f).coerceIn(-24f, 36f)
                                                )
                                            } else {
                                                // Swipe left -> Permanent delete (full responsive tracking, no rubber-band wall)
                                                Offset(
                                                    x = rawX.coerceIn(-440f, 0f),
                                                    y = (rawY * 0.14f).coerceIn(-24f, 36f)
                                                )
                                            }
                                        }
                                        DragAxis.VERTICAL_DOWN -> {
                                            if (currentItem.isInShotBinQueue) {
                                                // Swipe down -> Android Trash (full responsive tracking)
                                                Offset(
                                                    x = (rawX * 0.14f).coerceIn(-36f, 36f),
                                                    y = rawY.coerceIn(0f, 440f)
                                                )
                                            } else {
                                                // Already in Android Trash -> gently damped, never re-trashes
                                                Offset(
                                                    x = (rawX * 0.08f).coerceIn(-16f, 16f),
                                                    y = (rawY * 0.22f).coerceIn(0f, 48f)
                                                )
                                            }
                                        }
                                        DragAxis.NONE -> Offset.Zero
                                    }

                                    val reachedValidThreshold =
                                        (lockedAxis == DragAxis.HORIZONTAL && rawX >= commitThresholdPx) ||
                                            (lockedAxis == DragAxis.HORIZONTAL && rawX <= -destructiveCommitThresholdPx) ||
                                            (lockedAxis == DragAxis.VERTICAL_DOWN &&
                                                currentItem.isInShotBinQueue &&
                                                rawY >= commitThresholdPx)
                                    if (reachedValidThreshold && !thresholdHapticFired) {
                                        thresholdHapticFired = true
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    } else if (!reachedValidThreshold) {
                                        thresholdHapticFired = false
                                    }

                                    scope.launch { dragOffset.snapTo(clamped) }
                                }
                            }

                            if (!dragStarted || currentOperationInProgress || pendingSwipeAction != null) {
                                return@awaitEachGesture
                            }

                            if (!finished) {
                                scope.launch {
                                    dragOffset.animateTo(
                                        targetValue = Offset.Zero,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMediumLow
                                        )
                                    )
                                }
                                return@awaitEachGesture
                            }

                            val velocity = velocityTracker.calculateVelocity()
                            val commitPermanentDelete = lockedAxis == DragAxis.HORIZONTAL &&
                                (rawX <= -destructiveCommitThresholdPx ||
                                    (rawX <= -destructiveVelocityMinDistancePx &&
                                        velocity.x <= -destructiveCommitVelocityPxPerSec))
                            val commitRestore = lockedAxis == DragAxis.HORIZONTAL &&
                                (rawX >= commitThresholdPx ||
                                    (rawX >= velocityMinDistancePx && velocity.x >= commitVelocityPxPerSec))
                            val commitAndroidTrash = lockedAxis == DragAxis.VERTICAL_DOWN &&
                                currentItem.isInShotBinQueue &&
                                (rawY >= commitThresholdPx ||
                                    (rawY >= velocityMinDistancePx && velocity.y >= commitVelocityPxPerSec))

                            when {
                                commitPermanentDelete -> {
                                    pendingSwipeAction = DeletedActionType.PERMANENT_DELETE
                                    currentOnPendingGestureChange(true)
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val targetItem = currentItem
                                    scope.launch {
                                        dragOffset.animateTo(
                                            targetValue = Offset(-holdHorizontalPx, 0f),
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                    currentOnSwipePermanentDelete(targetItem)
                                }
                                commitRestore -> {
                                    pendingSwipeAction = DeletedActionType.RESTORE
                                    currentOnPendingGestureChange(true)
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val targetItem = currentItem
                                    scope.launch {
                                        dragOffset.animateTo(
                                            targetValue = Offset(holdHorizontalPx, 0f),
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                    currentOnSwipeRestore(targetItem)
                                }
                                commitAndroidTrash -> {
                                    pendingSwipeAction = DeletedActionType.MOVE_TO_ANDROID_TRASH
                                    currentOnPendingGestureChange(true)
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val targetItem = currentItem
                                    scope.launch {
                                        dragOffset.animateTo(
                                            targetValue = Offset(0f, holdVerticalPx),
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                    currentOnSwipeMoveToAndroidTrash(targetItem)
                                }
                                else -> {
                                    // Below threshold, swipe up, or down swipe on already-trashed item
                                    scope.launch {
                                        dragOffset.animateTo(
                                            targetValue = Offset.Zero,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clickable(
                                enabled = !isInteractionLocked,
                                onClick = onOpenDetail
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        AdaptiveMediaPreview(
                            contentUri = item.contentUri,
                            contentDescription = "Trash preview of ${item.displayName}",
                            shape = ShotBinTokens.CompactCardShape,
                            fillAvailableSpace = true,
                            previewTag = "deleted_swipe_media_preview_${item.id}",
                            modifier = Modifier.fillMaxSize()
                        )

                        if (previewAction != null) {
                            val isPending = pendingSwipeAction != null
                            val deletedProgress = when (previewAction) {
                                DeletedActionType.RESTORE -> rightProgress
                                DeletedActionType.PERMANENT_DELETE -> leftProgress
                                DeletedActionType.MOVE_TO_ANDROID_TRASH -> downProgress
                            }.let { if (isPending) 1f else it }
                            val deletedKind = when (previewAction) {
                                DeletedActionType.RESTORE -> SwipeFeedbackKind.SAVE_GREEN
                                DeletedActionType.PERMANENT_DELETE -> SwipeFeedbackKind.DELETE_RED
                                DeletedActionType.MOVE_TO_ANDROID_TRASH -> SwipeFeedbackKind.TRASH_NEUTRAL
                            }
                            val deletedEdge = when (previewAction) {
                                DeletedActionType.RESTORE -> SwipeFeedbackEdge.LEFT
                                DeletedActionType.PERMANENT_DELETE -> SwipeFeedbackEdge.RIGHT
                                DeletedActionType.MOVE_TO_ANDROID_TRASH -> SwipeFeedbackEdge.TOP
                            }
                            val deletedGradientAlpha = computeSwipeFeedbackAlpha(deletedProgress)
                            if (deletedGradientAlpha > 0f) {
                                val deletedColor = resolveSwipeFeedbackColor(
                                    kind = deletedKind,
                                    colorScheme = MaterialTheme.colorScheme
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            brush = swipeDirectionalGradientBrush(
                                                color = deletedColor,
                                                alpha = deletedGradientAlpha,
                                                edge = deletedEdge
                                            ),
                                            shape = ShotBinTokens.CompactCardShape
                                        )
                                )
                            }
                            val (pillBg, pillFg, pillIcon, pillText, pillTag) = when (previewAction) {
                                DeletedActionType.RESTORE -> DeletedBadgeVisuals(
                                    bg = semantic.keptContainer,
                                    fg = semantic.onKeptContainer,
                                    icon = Icons.Rounded.RestoreFromTrash,
                                    text = if (isPending) "Restoring…" else "Restore",
                                    tag = "deleted_swipe_badge_restore"
                                )
                                DeletedActionType.MOVE_TO_ANDROID_TRASH -> DeletedBadgeVisuals(
                                    bg = MaterialTheme.colorScheme.secondaryContainer,
                                    fg = MaterialTheme.colorScheme.onSecondaryContainer,
                                    icon = Icons.Rounded.DeleteOutline,
                                    text = if (isPending) "Moving to Trash…" else "Android Trash",
                                    tag = "deleted_swipe_badge_trash"
                                )
                                DeletedActionType.PERMANENT_DELETE -> DeletedBadgeVisuals(
                                    bg = MaterialTheme.colorScheme.errorContainer,
                                    fg = MaterialTheme.colorScheme.onErrorContainer,
                                    icon = Icons.Rounded.DeleteForever,
                                    text = if (isPending) "Deleting…" else "Delete permanently",
                                    tag = "deleted_swipe_badge_delete"
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        MaterialTheme.colorScheme.scrim.copy(alpha = 0.14f * deletedProgress),
                                        ShotBinTokens.CompactCardShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    shape = ShotBinTokens.PillShape,
                                    color = pillBg,
                                    shadowElevation = 3.dp,
                                    modifier = Modifier
                                        .graphicsLayer {
                                            val pillScale = 0.92f + (0.08f * deletedProgress)
                                            scaleX = pillScale
                                            scaleY = pillScale
                                            alpha = 0.45f + (0.55f * deletedProgress)
                                        }
                                        .testTag(pillTag)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (isPending) {
                                            CircularProgressIndicator(
                                                strokeWidth = 2.dp,
                                                color = pillFg,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = pillIcon,
                                                contentDescription = null,
                                                tint = pillFg,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Text(
                                            text = pillText,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = pillFg
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = item.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            MediaStatusChip(
                                item = item,
                                nowMillis = nowMillis,
                                modifier = Modifier.testTag("deleted_card_status_chip")
                            )
                        }

                        ShotBinCountPill(
                            text = "${currentIndex + 1} of $totalCount",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("deleted_swipe_position_indicator")
                        )
                    }
                }
            }
        }

        if (showDirectionHints) {
            DeletedSwipeDirectionHintStrip(
                isInShotBinQueue = item.isInShotBinQueue,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
            )
        }
    }
}

/**
 * Single-owner non-interactive off-screen exit animation played ONLY after a Deleted Restore,
 * Android Trash, or Permanent Delete operation has been confirmed successful. Immediately unmounts
 * when finished so it never intercepts touches on the incoming card or bottom action bar.
 */
@Composable
fun DeletedSwipeExitingCard(
    item: MediaItemUiModel,
    action: DeletedActionType,
    nowMillis: Long,
    startedFromSwipe: Boolean = true,
    onAnimationFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val exitHorizontalPx = with(density) { 460.dp.toPx() }
    val exitVerticalPx = with(density) { 520.dp.toPx() }
    val holdHorizontalPx = with(density) { 56.dp.toPx() }
    val holdVerticalPx = with(density) { 56.dp.toPx() }
    val startOffset = if (startedFromSwipe) {
        when (action) {
            DeletedActionType.RESTORE -> Offset(holdHorizontalPx, 0f)
            DeletedActionType.MOVE_TO_ANDROID_TRASH -> Offset(0f, holdVerticalPx)
            DeletedActionType.PERMANENT_DELETE -> Offset(-holdHorizontalPx, 0f)
        }
    } else {
        Offset.Zero
    }
    val targetOffset = when (action) {
        DeletedActionType.RESTORE -> Offset(exitHorizontalPx, 0f)
        DeletedActionType.MOVE_TO_ANDROID_TRASH -> Offset(0f, exitVerticalPx)
        DeletedActionType.PERMANENT_DELETE -> Offset(-exitHorizontalPx, 0f)
    }
    val animOffset = remember(item.id, action) { Animatable(startOffset, Offset.VectorConverter) }
    val animAlpha = remember(item.id, action) { Animatable(1f) }
    val currentOnFinished by rememberUpdatedState(onAnimationFinished)

    LaunchedEffect(item.id, action) {
        coroutineScope {
            launch {
                animOffset.animateTo(
                    targetValue = targetOffset,
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                )
            }
            launch {
                animAlpha.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                )
            }
        }
        currentOnFinished()
    }

    val x = animOffset.value.x
    val y = animOffset.value.y

    Surface(
        shape = ShotBinTokens.HeroShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
        shadowElevation = 2.dp,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        modifier = modifier
            .widthIn(max = 460.dp)
            .fillMaxSize()
            .padding(bottom = 4.dp)
            .testTag("deleted_swipe_exiting_card_${item.id}")
            .graphicsLayer {
                translationX = x
                translationY = y
                rotationZ = (x / 30f).coerceIn(-11f, 11f)
                alpha = animAlpha.value
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                AdaptiveMediaPreview(
                    contentUri = item.contentUri,
                    contentDescription = "",
                    shape = ShotBinTokens.CompactCardShape,
                    fillAvailableSpace = true,
                    previewTag = "deleted_swipe_exiting_preview_${item.id}",
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            MediaStatusChip(
                item = item,
                nowMillis = nowMillis,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

/**
 * Clean, arrow-free directional hints for Deleted Swipe Mode aligned directly above the action bar:
 * - Left: Delete permanently
 * - Middle (only when item is waiting in ShotBin): Android Trash
 * - Right: Restore
 */
@Composable
internal fun DeletedSwipeDirectionHintStrip(
    isInShotBinQueue: Boolean,
    modifier: Modifier = Modifier
) {
    val semantic = LocalShotBinColors.current
    Row(
        modifier = modifier.testTag("deleted_swipe_direction_hints"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        DirectionHintChip(
            icon = Icons.Rounded.SwipeLeft,
            label = "Delete permanently",
            tintOverride = MaterialTheme.colorScheme.error,
            modifier = Modifier
                .weight(1f, fill = false)
                .testTag("deleted_swipe_hint_delete")
        )
        if (isInShotBinQueue) {
            DirectionHintChip(
                icon = Icons.Rounded.DeleteOutline,
                label = "Android Trash",
                modifier = Modifier
                    .padding(horizontal = 6.dp)
                    .weight(1f, fill = false)
                    .testTag("deleted_swipe_hint_trash")
            )
        }
        DirectionHintChip(
            icon = Icons.Rounded.SwipeRight,
            label = "Restore",
            tintOverride = semantic.kept,
            modifier = Modifier
                .weight(1f, fill = false)
                .testTag("deleted_swipe_hint_restore")
        )
    }
}

private data class DeletedBadgeVisuals(
    val bg: Color,
    val fg: Color,
    val icon: ImageVector,
    val text: String,
    val tag: String
)

@Composable
internal fun SwipeDirectionHintStrip(
    swipeLeftAction: SwipeAction,
    swipeRightAction: SwipeAction,
    defaultTimerMillis: Long,
    hasActiveTimer: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.testTag("swipe_direction_hints"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center
        ) {
            DirectionHintChip(
                icon = Icons.Rounded.SwipeLeft,
                label = formatDirectionHint(swipeLeftAction),
                enabled = swipeLeftAction != SwipeAction.NONE,
                modifier = Modifier.testTag("swipe_hint_left")
            )
        }
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center
        ) {
            DirectionHintChip(
                icon = Icons.Rounded.Schedule,
                label = if (hasActiveTimer) "Change timer" else TimerPresets.formatDuration(defaultTimerMillis),
                highlighted = true,
                modifier = Modifier.testTag("swipe_hint_down")
            )
        }
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.Center
        ) {
            DirectionHintChip(
                icon = Icons.Rounded.SwipeRight,
                label = formatDirectionHint(swipeRightAction),
                enabled = swipeRightAction != SwipeAction.NONE,
                modifier = Modifier.testTag("swipe_hint_right")
            )
        }
    }
}

internal enum class DragAxis {
    NONE,
    HORIZONTAL,
    VERTICAL_DOWN
}

internal fun classifySwipeDirection(
    dx: Float,
    dy: Float,
    thresholdPx: Float,
    lockedAxis: DragAxis?
): SwipePreviewDirection {
    return when (lockedAxis) {
        DragAxis.VERTICAL_DOWN -> {
            if (dy >= thresholdPx) SwipePreviewDirection.DOWN_DEFAULT_TIMER else SwipePreviewDirection.NONE
        }
        DragAxis.HORIZONTAL -> {
            when {
                dx >= thresholdPx -> SwipePreviewDirection.RIGHT
                dx <= -thresholdPx -> SwipePreviewDirection.LEFT
                else -> SwipePreviewDirection.NONE
            }
        }
        DragAxis.NONE -> SwipePreviewDirection.NONE
        null -> when {
            dy >= thresholdPx && dy > abs(dx) * 1.15f -> SwipePreviewDirection.DOWN_DEFAULT_TIMER
            dx >= thresholdPx && dx > abs(dy) * 1.15f -> SwipePreviewDirection.RIGHT
            dx <= -thresholdPx && abs(dx) > abs(dy) * 1.15f -> SwipePreviewDirection.LEFT
            else -> SwipePreviewDirection.NONE
        }
    }
}

internal fun formatDirectionHint(action: SwipeAction): String = when (action) {
    SwipeAction.KEEP -> "Keep"
    SwipeAction.DELETE -> "Delete"
    SwipeAction.CHANGE_TIMER -> "Timer"
    SwipeAction.NONE -> "Off"
}

private fun swipeOverlayVisuals(
    direction: SwipePreviewDirection,
    leftAction: SwipeAction,
    rightAction: SwipeAction,
    defaultTimerMillis: Long,
    lifecycleState: LifecycleState = LifecycleState.PENDING_DECISION,
    semantic: ShotBinSemanticColors,
    scheme: androidx.compose.material3.ColorScheme
): Quad<Color, Color, ImageVector, String> {
    if (direction == SwipePreviewDirection.DOWN_DEFAULT_TIMER) {
        val label = if (lifecycleState == LifecycleState.TIMED) {
            "Change timer"
        } else {
            "Timer · ${TimerPresets.formatDuration(defaultTimerMillis)}"
        }
        return Quad(
            semantic.timerContainer,
            semantic.onTimerContainer,
            Icons.Rounded.Schedule,
            label
        )
    }

    val action = when (direction) {
        SwipePreviewDirection.LEFT -> leftAction
        SwipePreviewDirection.RIGHT -> rightAction
        else -> SwipeAction.NONE
    }

    return when (action) {
        SwipeAction.KEEP -> Quad(
            semantic.keptContainer,
            semantic.onKeptContainer,
            Icons.Rounded.CheckCircle,
            "Save screenshot"
        )
        SwipeAction.DELETE -> Quad(
            scheme.errorContainer,
            scheme.onErrorContainer,
            Icons.Rounded.DeleteOutline,
            "Move to Trash"
        )
        SwipeAction.CHANGE_TIMER -> Quad(
            semantic.timerContainer,
            semantic.onTimerContainer,
            Icons.Rounded.Schedule,
            "Change timer"
        )
        SwipeAction.NONE -> Quad(
            scheme.surfaceContainerHigh,
            scheme.onSurfaceVariant,
            Icons.Rounded.Block,
            "Disabled"
        )
    }
}

@Composable
private fun DirectionHintChip(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    enabled: Boolean = true,
    tintOverride: Color? = null,
    modifier: Modifier = Modifier
) {
    val semantic = LocalShotBinColors.current
    val tintColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        tintOverride != null -> tintOverride
        highlighted -> semantic.timer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tintColor,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tintColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

internal enum class SwipePreviewDirection {
    NONE,
    LEFT,
    RIGHT,
    DOWN_DEFAULT_TIMER
}

private data class Quad<A, B, C, D>(val bg: A, val fg: B, val icon: C, val text: D)
