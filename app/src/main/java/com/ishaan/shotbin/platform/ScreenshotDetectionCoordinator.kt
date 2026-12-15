package com.ishaan.shotbin.platform

import com.ishaan.shotbin.ReconciliationTrigger
import com.ishaan.shotbin.data.FolderSourceRepository
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.domain.CaptureEligibilityEvaluator
import com.ishaan.shotbin.domain.CaptureEligibilityReason
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.domain.DetectionResult
import com.ishaan.shotbin.domain.ScreenshotLifecycleEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Separates ShotBin's screenshot detection pipeline into two independent paths with
 * properly scoped synchronization:
 *
 * - **Path A — Live Screenshot Fast Path** ([handleLiveItemEvent] & [handleCollectionFallbackEvent]):
 *   Highest priority. Executes immediately on [ioDispatcher] WITHOUT acquiring [fullReconcileMutex],
 *   WITHOUT running full MediaStore collection scans, SAF folder scans, external-deletion
 *   reconciliation, timer reconciliation, or retention maintenance.
 *
 * - **Path B — Full Reconciliation** ([reconcileFull]):
 *   Serialized under [fullReconcileMutex] for startup baseline, foreground resume, manual scans,
 *   and WorkManager periodic maintenance. Handles missed screenshots, SAF custom folder sources,
 *   external deletion reconciliation, watermarks, timers, and 30-day retention deadlines without
 *   ever blocking Path A.
 */
class ScreenshotDetectionCoordinator(
    private val mediaScanner: MediaStoreScanner,
    private val folderSourceRepository: FolderSourceRepository,
    private val preferencesRepository: PreferencesRepository,
    private val lifecycleEngine: ScreenshotLifecycleEngine,
    private val decisionQueueCoordinator: DecisionQueueCoordinator,
    private val notificationManager: ShotBinNotificationManager,
    private val diagnostics: DetectionDiagnostics,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mediaStoreReconciler: MediaStoreReconciler? = null
) {
    private data class DeferredLiveCapture(
        val screenshot: DetectedScreenshot,
        val captureContext: CaptureEventContext
    )

    /** Serializes Path B (full reconciliation) ONLY. Path A NEVER acquires this mutex. */
    private val fullReconcileMutex = Mutex()

    /** Short lock strictly around monotonic watermark writes (never held during I/O scans). */
    private val watermarkMutex = Mutex()

    /** Protects live captures that arrived before the initial historical baseline completed. */
    private val preBaselineLock = Any()
    private val deferredPreBaselineCaptures = linkedMapOf<Long, DeferredLiveCapture>()
    private val deferredPreBaselineCollectionContexts = mutableListOf<CaptureEventContext>()

    /** Tracks live in-flight IS_PENDING IDs so monotonic watermarks never advance past them. */
    private val pendingTrackLock = Any()
    private val activeLivePendingIds = linkedSetOf<Long>()

    /** Observable telemetry counter indicating whether Path B is concurrently running. */
    private val inFlightFullReconcileCount = AtomicInteger(0)

    fun isFullReconciliationRunning(): Boolean = inFlightFullReconcileCount.get() > 0

    // =========================================================================
    // PATH A1 — LIVE ITEM-SPECIFIC FAST PATH (Zero full-scan / lock blocking)
    // =========================================================================

    /**
     * Processes an item-specific MediaStore observer event directly:
     * `query specific item -> validate -> evaluate eligibility -> insert into Room -> enqueue popup`.
     *
     * Never acquires [fullReconcileMutex] and never runs full MediaStore or SAF scans.
     */
    suspend fun handleLiveItemEvent(captureContext: CaptureEventContext): ObserverScanOutcome =
        withContext(ioDispatcher) {
            val correlationId = captureContext.correlationId
            val access = mediaScanner.checkMediaAccessLevel()
            if (access == MediaAccessLevel.DENIED) {
                diagnostics.record(
                    type = DetectionEventType.PERMISSION_CHANGED,
                    detail = "Media access DENIED — skipping live item event",
                    isError = true,
                    correlationId = correlationId
                )
                return@withContext ObserverScanOutcome(
                    hasPendingRecords = false,
                    newMatchesCount = 0,
                    mediaAccessAvailable = false
                )
            }

            val prefs = preferencesRepository.preferencesFlow.first()
            val watermark = prefs.detectionWatermark
            val now = clockMillis()
            val concurrentFull = isFullReconciliationRunning()
            val trigger = if (captureContext.isRetry) {
                ReconciliationTrigger.OBSERVER_RETRY
            } else {
                ReconciliationTrigger.OBSERVER_EVENT
            }

            val resolvedIds = mutableSetOf<Long>()
            val pendingIds = mutableSetOf<Long>()
            val nonMatchingIds = mutableSetOf<Long>()
            val newlyTrackedEligible = mutableListOf<ScreenshotEntity>()
            val eligibleCorrelationIds = mutableMapOf<Long, String>()
            var newlyInsertedCount = 0
            var queryFailed = false

            for (targetId in captureContext.targetMediaStoreIds) {
                when (
                    val itemResult = if (captureContext.volumeName.isNullOrBlank()) {
                        mediaScanner.scanSingleMediaItem(
                            mediaStoreId = targetId,
                            customFolders = prefs.customFolders,
                            correlationId = correlationId
                        )
                    } else {
                        mediaScanner.scanSingleMediaItemForVolume(
                            mediaStoreId = targetId,
                            customFolders = prefs.customFolders,
                            correlationId = correlationId,
                            volumeName = captureContext.volumeName
                        )
                    }
                ) {
                    is SingleMediaItemResult.Resolved -> {
                        val candidate = itemResult.screenshot
                        resolvedIds.add(candidate.mediaStoreId)
                        clearLivePendingId(targetId)
                        clearLivePendingId(candidate.mediaStoreId)

                        diagnostics.record(
                            type = DetectionEventType.CLASSIFICATION_COMPLETED,
                            detail = "Classified live item id=${candidate.mediaStoreId} as screenshot",
                            correlationId = correlationId
                        )
                        diagnostics.record(
                            type = DetectionEventType.CANDIDATE_VALIDATED,
                            detail = "Validated live item id=${candidate.mediaStoreId} (path=item_fast_path, concurrentFullReconcile=$concurrentFull, lockWaitMs=0, retry=${captureContext.isRetry})",
                            correlationId = correlationId
                        )

                        if (!watermark.baselineCompleted) {
                            synchronized(preBaselineLock) {
                                deferredPreBaselineCaptures[candidate.mediaStoreId] = DeferredLiveCapture(
                                    screenshot = candidate,
                                    captureContext = captureContext
                                )
                            }
                            diagnostics.record(
                                type = DetectionEventType.DEFERRED_PRE_BASELINE_CAPTURE,
                                detail = "Retained live capture id=${candidate.mediaStoreId} until initial baseline completes",
                                correlationId = correlationId
                            )
                            // Re-check immediately in case baseline completed right before we stored it
                            if (preferencesRepository.preferencesFlow.first().detectionWatermark.baselineCompleted) {
                                drainDeferredPreBaselineCaptures()
                            }
                            continue
                        }

                        val eligibility = CaptureEligibilityEvaluator.evaluate(
                            candidate = candidate,
                            trigger = trigger,
                            watermark = watermark,
                            nowMillis = now,
                            captureContext = captureContext
                        )
                        diagnostics.record(
                            type = DetectionEventType.ELIGIBILITY_EVALUATED,
                            detail = "Evaluated id=${candidate.mediaStoreId} (eligible=${eligibility.eligibleForPopup}, reason=${eligibility.reason})",
                            correlationId = correlationId
                        )
                        diagnostics.record(
                            type = DetectionEventType.DATABASE_INSERT_STARTED,
                            detail = "Persisting live screenshot id=${candidate.mediaStoreId}",
                            correlationId = correlationId
                        )

                        when (
                            val res = lifecycleEngine.onNewScreenshotDetected(
                                candidate = candidate,
                                queueForDecisionPopup = eligibility.eligibleForPopup
                            )
                        ) {
                            is DetectionResult.NewlyTracked -> {
                                newlyInsertedCount++
                                diagnostics.record(
                                    type = DetectionEventType.NEW_RECORD_INSERTED,
                                    detail = "Tracked live screenshot id=${candidate.mediaStoreId} (path=item_fast_path, eligible=${eligibility.eligibleForPopup}, reason=${eligibility.reason}, concurrentFullReconcile=$concurrentFull)",
                                    correlationId = correlationId
                                )
                                diagnostics.record(
                                    type = DetectionEventType.INGESTION_SNAPSHOT,
                                    detail = "id=${res.entity.mediaStoreId} source=${res.entity.sourceId} state=${res.entity.lifecycleState} dateAdded=${res.entity.dateAddedMillis} detectedAt=${res.entity.detectedAtMillis} inboxEligible=true transition=NEW_PENDING",
                                    correlationId = correlationId
                                )
                                if (eligibility.eligibleForPopup) {
                                    newlyTrackedEligible.add(res.entity)
                                    eligibleCorrelationIds[res.entity.mediaStoreId] = correlationId
                                } else {
                                    recordIneligibleDiagnostics(candidate.mediaStoreId, eligibility.reason, trigger, correlationId)
                                }
                            }
                            DetectionResult.AlreadyTracked -> {
                                diagnostics.record(
                                    type = DetectionEventType.ALREADY_TRACKED,
                                    detail = "Already-tracked live screenshot id=${candidate.mediaStoreId}",
                                    correlationId = correlationId
                                )
                                diagnostics.record(
                                    type = DetectionEventType.DUPLICATE_IGNORED,
                                    detail = "Ignored already-tracked live screenshot id=${candidate.mediaStoreId}",
                                    correlationId = correlationId
                                )
                            }
                        }

                        // Monotonically advance live watermark if no older live pending ID blocks it
                        advanceLiveWatermarkIfSafe(nowMillis = now, resolvedMediaId = candidate.mediaStoreId)
                    }

                    is SingleMediaItemResult.Pending -> {
                        pendingIds.add(itemResult.mediaStoreId)
                        markLivePendingId(itemResult.mediaStoreId)
                    }

                    SingleMediaItemResult.NotMatching -> {
                        nonMatchingIds.add(targetId)
                        clearLivePendingId(targetId)
                    }

                    SingleMediaItemResult.NotFoundYet -> {
                        // Leave unresolved so bounded per-ID retry checks again
                    }

                    is SingleMediaItemResult.QueryFailed -> {
                        queryFailed = true
                    }
                }
            }

            if (newlyTrackedEligible.isNotEmpty()) {
                decisionQueueCoordinator.enqueueFreshScreenshots(
                    entities = newlyTrackedEligible,
                    correlationIds = eligibleCorrelationIds
                )
            }

            ObserverScanOutcome(
                hasPendingRecords = pendingIds.isNotEmpty(),
                newMatchesCount = newlyInsertedCount,
                mediaAccessAvailable = true,
                queryFailed = queryFailed,
                resolvedMediaIds = resolvedIds,
                pendingMediaIds = pendingIds,
                nonMatchingMediaIds = nonMatchingIds
            )
        }

    // =========================================================================
    // PATH A2 — INCREMENTAL COLLECTION FALLBACK (No full library / SAF blocking)
    // =========================================================================

    /**
     * Handles collection-level MediaStore observer events (when no specific item ID is provided)
     * using watermark-scoped incremental discovery ([MediaStoreScanner.scanRecentScreenshots]).
     *
     * Never acquires [fullReconcileMutex] and never runs SAF folder scans, external deletion
     * reconciliation, or timer/retention maintenance.
     */
    suspend fun handleCollectionFallbackEvent(captureContext: CaptureEventContext): ObserverScanOutcome =
        withContext(ioDispatcher) {
            val correlationId = captureContext.correlationId
            val access = mediaScanner.checkMediaAccessLevel()
            if (access == MediaAccessLevel.DENIED) {
                diagnostics.record(
                    type = DetectionEventType.PERMISSION_CHANGED,
                    detail = "Media access DENIED — skipping live item event",
                    isError = true,
                    correlationId = correlationId
                )
                return@withContext ObserverScanOutcome(
                    hasPendingRecords = false,
                    newMatchesCount = 0,
                    mediaAccessAvailable = false
                )
            }

            val prefs = preferencesRepository.preferencesFlow.first()
            val watermark = prefs.detectionWatermark
            val now = clockMillis()
            val concurrentFull = isFullReconciliationRunning()
            val trigger = if (captureContext.isRetry) {
                ReconciliationTrigger.OBSERVER_RETRY
            } else {
                ReconciliationTrigger.OBSERVER_EVENT
            }

            diagnostics.record(
                type = DetectionEventType.COLLECTION_FALLBACK_STARTED,
                detail = "Incremental collection fallback started (concurrentFullReconcile=$concurrentFull, pendingTargets=${captureContext.targetMediaStoreIds.size}, retry=${captureContext.isRetry})",
                correlationId = correlationId
            )

            if (!watermark.baselineCompleted) {
                synchronized(preBaselineLock) {
                    deferredPreBaselineCollectionContexts.add(captureContext)
                }
                diagnostics.record(
                    type = DetectionEventType.DEFERRED_PRE_BASELINE_CAPTURE,
                    detail = "Deferred collection event until initial baseline completes",
                    correlationId = correlationId
                )
                if (preferencesRepository.preferencesFlow.first().detectionWatermark.baselineCompleted) {
                    drainDeferredPreBaselineCaptures()
                }
                return@withContext ObserverScanOutcome(
                    hasPendingRecords = false,
                    newMatchesCount = 0,
                    mediaAccessAvailable = true
                )
            }

            // 1. Check any specific pending IDs carried over from a previous collection attempt
            val directResolvedById = linkedMapOf<Long, DetectedScreenshot>()
            val directPendingIds = mutableSetOf<Long>()
            val directNonMatchingIds = mutableSetOf<Long>()
            var directQueryFailed = false

            for (targetId in captureContext.targetMediaStoreIds) {
                when (val res = mediaScanner.scanSingleMediaItem(targetId, prefs.customFolders, correlationId)) {
                    is SingleMediaItemResult.Resolved -> {
                        directResolvedById[res.screenshot.mediaStoreId] = res.screenshot
                        clearLivePendingId(targetId)
                        clearLivePendingId(res.screenshot.mediaStoreId)
                    }
                    is SingleMediaItemResult.Pending -> {
                        directPendingIds.add(res.mediaStoreId)
                        markLivePendingId(res.mediaStoreId)
                    }
                    SingleMediaItemResult.NotMatching -> {
                        directNonMatchingIds.add(targetId)
                        clearLivePendingId(targetId)
                    }
                    SingleMediaItemResult.NotFoundYet -> Unit
                    is SingleMediaItemResult.QueryFailed -> directQueryFailed = true
                }
            }

            // 2. Run watermark-scoped incremental recent-media query (no full library scan, no SAF)
            val recentScan = mediaScanner.scanRecentScreenshots(
                customFolders = prefs.customFolders,
                sinceMillis = watermark.lastSuccessfulScanMillis,
                sinceMediaStoreId = watermark.highestKnownMediaStoreId,
                correlationId = correlationId
            )

            val allPendingIds = recentScan.pendingMediaIds + directPendingIds
            for (pid in allPendingIds) {
                markLivePendingId(pid)
            }
            val anyQueryFailed = recentScan.queryFailed || directQueryFailed

            val mergedCandidatesById = linkedMapOf<Long, DetectedScreenshot>()
            for (candidate in recentScan.matchingScreenshots) {
                mergedCandidatesById[candidate.mediaStoreId] = candidate
            }
            for ((id, candidate) in directResolvedById) {
                mergedCandidatesById.putIfAbsent(id, candidate)
            }

            val orderedCandidates = mergedCandidatesById.values.sortedWith(
                compareBy<DetectedScreenshot> { it.dateAddedMillis }
                    .thenBy { it.mediaStoreId }
            )

            val newlyTrackedEligible = mutableListOf<ScreenshotEntity>()
            val eligibleCorrelationIds = mutableMapOf<Long, String>()
            val resolvedIds = mutableSetOf<Long>()
            var newlyInsertedCount = 0

            for (candidate in orderedCandidates) {
                resolvedIds.add(candidate.mediaStoreId)
                clearLivePendingId(candidate.mediaStoreId)

                diagnostics.record(
                    type = DetectionEventType.CANDIDATE_VALIDATED,
                    detail = "Validated collection candidate id=${candidate.mediaStoreId} (path=collection_fallback, concurrentFullReconcile=$concurrentFull, lockWaitMs=0)",
                    correlationId = correlationId
                )

                val eligibility = CaptureEligibilityEvaluator.evaluate(
                    candidate = candidate,
                    trigger = trigger,
                    watermark = watermark,
                    nowMillis = now,
                    captureContext = captureContext
                )

                when (
                    val res = lifecycleEngine.onNewScreenshotDetected(
                        candidate = candidate,
                        queueForDecisionPopup = eligibility.eligibleForPopup
                    )
                ) {
                    is DetectionResult.NewlyTracked -> {
                        newlyInsertedCount++
                        diagnostics.record(
                            type = DetectionEventType.NEW_RECORD_INSERTED,
                            detail = "Tracked collection screenshot id=${candidate.mediaStoreId} (path=collection_fallback, eligible=${eligibility.eligibleForPopup}, reason=${eligibility.reason})",
                            correlationId = correlationId
                        )
                        if (eligibility.eligibleForPopup) {
                            newlyTrackedEligible.add(res.entity)
                            eligibleCorrelationIds[res.entity.mediaStoreId] = correlationId
                        } else {
                            recordIneligibleDiagnostics(candidate.mediaStoreId, eligibility.reason, trigger, correlationId)
                        }
                    }
                    DetectionResult.AlreadyTracked -> {
                        if (eligibility.eligibleForPopup) {
                            diagnostics.record(
                                type = DetectionEventType.DUPLICATE_IGNORED,
                                detail = "Ignored already-tracked screenshot id=${candidate.mediaStoreId}",
                                correlationId = correlationId
                            )
                        }
                    }
                }
            }

            // Update live watermark ONLY on valid non-failed incremental scan and never past pending IDs
            if (!recentScan.queryFailed) {
                val safeWatermarkId = computeSafeWatermarkId(
                    highestObservedImageId = recentScan.highestObservedImageId,
                    readyCandidateIds = mergedCandidatesById.keys,
                    pendingIds = allPendingIds
                )
                if (safeWatermarkId > 0L || allPendingIds.isEmpty()) {
                    advanceLiveWatermarkIfSafe(nowMillis = now, resolvedMediaId = safeWatermarkId)
                }
            }

            if (newlyTrackedEligible.isNotEmpty()) {
                decisionQueueCoordinator.enqueueFreshScreenshots(
                    entities = newlyTrackedEligible,
                    correlationIds = eligibleCorrelationIds
                )
            }

            ObserverScanOutcome(
                hasPendingRecords = allPendingIds.isNotEmpty() || recentScan.hasPendingRecords,
                newMatchesCount = newlyInsertedCount,
                mediaAccessAvailable = true,
                queryFailed = anyQueryFailed,
                resolvedMediaIds = resolvedIds,
                pendingMediaIds = allPendingIds,
                nonMatchingMediaIds = directNonMatchingIds
            )
        }

    // =========================================================================
    // PATH B — FULL RECONCILIATION (Background Maintenance & Baseline)
    // =========================================================================

    /**
     * Full reconciliation pipeline serialized under [fullReconcileMutex].
     *
     * Runs independently from Path A so slow MediaStore full scans, SAF folder scans, external
     * deletion reconciliation, and timer/retention maintenance NEVER block live screenshot popups.
     */
    suspend fun reconcileFull(
        trigger: ReconciliationTrigger,
        captureContext: CaptureEventContext? = null
    ): ObserverScanOutcome = withContext(ioDispatcher) {
        fullReconcileMutex.withLock {
            inFlightFullReconcileCount.incrementAndGet()
            try {
                reconcileFullLocked(trigger, captureContext)
            } finally {
                inFlightFullReconcileCount.decrementAndGet()
            }
        }
    }

    private suspend fun reconcileFullLocked(
        trigger: ReconciliationTrigger,
        captureContext: CaptureEventContext?
    ): ObserverScanOutcome {
        val correlationId = captureContext?.correlationId
        val access = mediaScanner.checkMediaAccessLevel()
        diagnostics.record(
            type = DetectionEventType.SCAN_STARTED,
            detail = "Full reconcile started (trigger=$trigger, access=$access, targets=${captureContext?.targetMediaStoreIds?.size ?: 0})",
            correlationId = correlationId
        )

        val prefs = preferencesRepository.preferencesFlow.first()
        val watermark = prefs.detectionWatermark
        val now = clockMillis()

        // 1. Optional targeted ID resolution if caller passed explicit captureContext targets
        val directResolvedById = linkedMapOf<Long, DetectedScreenshot>()
        val directPendingIds = mutableSetOf<Long>()
        val directNonMatchingIds = mutableSetOf<Long>()
        var directQueryFailed = false

        if (access != MediaAccessLevel.DENIED && captureContext != null && captureContext.targetMediaStoreIds.isNotEmpty()) {
            for (targetId in captureContext.targetMediaStoreIds) {
                when (val itemResult = mediaScanner.scanSingleMediaItem(targetId, prefs.customFolders, correlationId)) {
                    is SingleMediaItemResult.Resolved -> {
                        directResolvedById[itemResult.screenshot.mediaStoreId] = itemResult.screenshot
                    }
                    is SingleMediaItemResult.Pending -> {
                        directPendingIds.add(itemResult.mediaStoreId)
                    }
                    SingleMediaItemResult.NotMatching -> {
                        directNonMatchingIds.add(targetId)
                    }
                    SingleMediaItemResult.NotFoundYet -> Unit
                    is SingleMediaItemResult.QueryFailed -> {
                        directQueryFailed = true
                    }
                }
            }
        }

        var newlyInsertedCount = 0
        val fastCommittedIds = mutableSetOf<Long>()
        if (watermark.baselineCompleted && directResolvedById.isNotEmpty()) {
            val fastCandidates = directResolvedById.values.sortedWith(
                compareBy<DetectedScreenshot> { it.dateAddedMillis }
                    .thenBy { it.mediaStoreId }
            )
            val fastEligible = mutableListOf<ScreenshotEntity>()
            val fastCorrelationIds = mutableMapOf<Long, String>()

            for (candidate in fastCandidates) {
                fastCommittedIds.add(candidate.mediaStoreId)
                val eligibility = CaptureEligibilityEvaluator.evaluate(
                    candidate = candidate,
                    trigger = trigger,
                    watermark = watermark,
                    nowMillis = now,
                    captureContext = captureContext
                )
                val itemCorrelationId = correlationId?.let { "${it}#${candidate.mediaStoreId}" }
                when (
                    val res = lifecycleEngine.onNewScreenshotDetected(
                        candidate = candidate,
                        queueForDecisionPopup = eligibility.eligibleForPopup
                    )
                ) {
                    is DetectionResult.NewlyTracked -> {
                        newlyInsertedCount++
                        diagnostics.record(
                            type = DetectionEventType.NEW_RECORD_INSERTED,
                            detail = "Fast-committed targeted screenshot id=${candidate.mediaStoreId} (eligible=${eligibility.eligibleForPopup}, reason=${eligibility.reason}, trigger=$trigger)",
                            correlationId = itemCorrelationId ?: correlationId
                        )
                        if (eligibility.eligibleForPopup) {
                            fastEligible.add(res.entity)
                            if (itemCorrelationId != null) {
                                fastCorrelationIds[res.entity.mediaStoreId] = itemCorrelationId
                            }
                        } else {
                            recordIneligibleDiagnostics(
                                candidate.mediaStoreId,
                                eligibility.reason,
                                trigger,
                                itemCorrelationId ?: correlationId
                            )
                        }
                    }
                    DetectionResult.AlreadyTracked -> {
                        if (eligibility.eligibleForPopup) {
                            diagnostics.record(
                                type = DetectionEventType.DUPLICATE_IGNORED,
                                detail = "Targeted screenshot already tracked id=${candidate.mediaStoreId}",
                                correlationId = itemCorrelationId ?: correlationId
                            )
                        }
                    }
                }
            }

            if (fastEligible.isNotEmpty()) {
                decisionQueueCoordinator.enqueueFreshScreenshots(
                    entities = fastEligible,
                    correlationIds = fastCorrelationIds
                )
            }
        }

        // 2. Run full MediaStore screenshot scan and SAF folder source scan (off the live fast path)
        val scan = mediaScanner.scanScreenshots(
            customFolders = prefs.customFolders,
            correlationId = correlationId
        )
        val safScan = folderSourceRepository.scanAllSources()

        val allPendingIds = scan.pendingMediaIds + directPendingIds
        val hasPendingRecords = scan.hasPendingRecords || directPendingIds.isNotEmpty()
        val anyQueryFailed = scan.queryFailed || directQueryFailed

        val mergedCandidatesById = linkedMapOf<Long, DetectedScreenshot>()
        for (candidate in scan.matchingScreenshots) {
            mergedCandidatesById[candidate.mediaStoreId] = candidate
        }
        for ((id, candidate) in directResolvedById) {
            mergedCandidatesById.putIfAbsent(id, candidate)
        }

        // Reconcile items deleted outside ShotBin ONLY when FULL access is granted and query succeeded
        if (access == MediaAccessLevel.FULL && !scan.queryFailed) {
            val allKnownMediaIds = scan.allExistingScreenshotIds +
                directResolvedById.keys +
                directPendingIds +
                safScan.discoveredMediaStoreIds
            lifecycleEngine.reconcileExternalDeletions(allKnownMediaIds)
        }

        // Snapshot live captures that arrived while initial baseline was in progress so we do NOT
        // swallow them silently as historical items before evaluating them post-baseline.
        val deferredIdsSnapshot: Set<Long> = if (!watermark.baselineCompleted) {
            synchronized(preBaselineLock) { deferredPreBaselineCaptures.keys.toSet() }
        } else {
            emptySet()
        }

        val orderedCandidates = mergedCandidatesById.values.sortedWith(
            compareBy<DetectedScreenshot> { it.dateAddedMillis }
                .thenBy { it.mediaStoreId }
        )

        val newlyTrackedEligible = mutableListOf<ScreenshotEntity>()
        val eligibleCorrelationIds = mutableMapOf<Long, String>()
        val resolvedIds = mutableSetOf<Long>()
        resolvedIds.addAll(fastCommittedIds)

        for (candidate in orderedCandidates) {
            if (candidate.mediaStoreId in fastCommittedIds) {
                continue
            }
            if (candidate.mediaStoreId in deferredIdsSnapshot) {
                // Leave reserved for post-baseline live evaluation with its original captureContext
                continue
            }
            resolvedIds.add(candidate.mediaStoreId)
            val eligibility = CaptureEligibilityEvaluator.evaluate(
                candidate = candidate,
                trigger = trigger,
                watermark = watermark,
                nowMillis = now,
                captureContext = captureContext
            )

            when (
                val res = lifecycleEngine.onNewScreenshotDetected(
                    candidate = candidate,
                    queueForDecisionPopup = eligibility.eligibleForPopup
                )
            ) {
                is DetectionResult.NewlyTracked -> {
                    newlyInsertedCount++
                    val itemCorrelationId = correlationId?.let { "${it}#${candidate.mediaStoreId}" }
                    diagnostics.record(
                        type = DetectionEventType.NEW_RECORD_INSERTED,
                        detail = "Tracked screenshot id=${candidate.mediaStoreId} (eligible=${eligibility.eligibleForPopup}, reason=${eligibility.reason}, trigger=$trigger)",
                        correlationId = itemCorrelationId ?: correlationId
                    )
                    diagnostics.record(
                        type = DetectionEventType.INGESTION_SNAPSHOT,
                        detail = "id=${res.entity.mediaStoreId} source=${res.entity.sourceId} state=${res.entity.lifecycleState} dateAdded=${res.entity.dateAddedMillis} detectedAt=${res.entity.detectedAtMillis} inboxEligible=true transition=RECONCILED_NEW",
                        correlationId = itemCorrelationId ?: correlationId
                    )
                    if (eligibility.eligibleForPopup) {
                        newlyTrackedEligible.add(res.entity)
                        if (itemCorrelationId != null) {
                            eligibleCorrelationIds[res.entity.mediaStoreId] = itemCorrelationId
                        }
                    } else {
                        recordIneligibleDiagnostics(
                            candidate.mediaStoreId,
                            eligibility.reason,
                            trigger,
                            itemCorrelationId ?: correlationId
                        )
                    }
                }
                DetectionResult.AlreadyTracked -> {
                    if (eligibility.eligibleForPopup) {
                        diagnostics.record(
                            type = DetectionEventType.DUPLICATE_IGNORED,
                            detail = "Ignored already-tracked screenshot id=${candidate.mediaStoreId}",
                            correlationId = correlationId
                        )
                    }
                }
            }
        }

        // Update persisted baseline & watermark monotonically ONLY after a valid non-failed scan
        var baselineJustEstablished = false
        if (access != MediaAccessLevel.DENIED && !scan.queryFailed) {
            val nonDeferredReadyIds = mergedCandidatesById.keys - deferredIdsSnapshot - allPendingIds
            val maxObservedExcludingDeferred = if (deferredIdsSnapshot.isEmpty()) {
                scan.highestObservedImageId
            } else {
                nonDeferredReadyIds.maxOrNull() ?: 0L
            }
            val safeWatermarkId = computeSafeWatermarkId(
                highestObservedImageId = maxObservedExcludingDeferred,
                readyCandidateIds = nonDeferredReadyIds,
                pendingIds = allPendingIds
            )
            watermarkMutex.withLock {
                preferencesRepository.recordSuccessfulScanWatermark(
                    scanTimeMillis = now,
                    highestObservedMediaId = safeWatermarkId
                )
            }
            mediaStoreReconciler?.syncVolumeCheckpoints(
                nowMillis = now,
                hasPendingRecords = hasPendingRecords
            )
            if (!watermark.baselineCompleted) {
                baselineJustEstablished = true
                diagnostics.record(
                    type = DetectionEventType.BASELINE_ESTABLISHED,
                    detail = "Initial baseline established (tracked=$newlyInsertedCount, watermarkId=$safeWatermarkId, access=$access)",
                    correlationId = correlationId
                )
            }
        }

        if (newlyTrackedEligible.isNotEmpty()) {
            decisionQueueCoordinator.enqueueFreshScreenshots(
                entities = newlyTrackedEligible,
                correlationIds = eligibleCorrelationIds
            )
        } else if (trigger == ReconciliationTrigger.APP_FOREGROUND || trigger == ReconciliationTrigger.STARTUP) {
            decisionQueueCoordinator.recoverQueueOnStartup()
            decisionQueueCoordinator.presentNextIfIdle()
        } else if (trigger == ReconciliationTrigger.WORK_MANAGER) {
            decisionQueueCoordinator.presentNextIfIdle()
        }

        // Immediately evaluate & deliver any live captures retained during initial startup baseline
        if (baselineJustEstablished) {
            drainDeferredPreBaselineCaptures()
        }

        // Re-evaluate all persisted timers so expired items move silently into Deleted queue
        lifecycleEngine.reconcileTimers()

        // Emit at most one batch notification if any items in Deleted passed their 30-day window
        val newlyDueRetention = lifecycleEngine.reconcileRetentionDeadlines()
        if (newlyDueRetention.isNotEmpty()) {
            notificationManager.showRetentionBatchNotification(newlyDueRetention.size)
        }

        diagnostics.record(
            type = DetectionEventType.SCAN_COMPLETED,
            detail = "Full reconcile done (trigger=$trigger, inserted=$newlyInsertedCount, queued=${newlyTrackedEligible.size}, pending=${allPendingIds.size}, failed=$anyQueryFailed)",
            correlationId = correlationId
        )

        return ObserverScanOutcome(
            hasPendingRecords = hasPendingRecords,
            newMatchesCount = newlyInsertedCount,
            mediaAccessAvailable = access != MediaAccessLevel.DENIED,
            queryFailed = anyQueryFailed,
            resolvedMediaIds = resolvedIds,
            pendingMediaIds = allPendingIds,
            nonMatchingMediaIds = directNonMatchingIds
        )
    }

    /**
     * Evaluates and enqueues live captures that arrived while initial historical baseline was
     * still completing, preserving their original capture context and correlation IDs.
     */
    private suspend fun drainDeferredPreBaselineCaptures() {
        val capturedItems: List<DeferredLiveCapture>
        val capturedCollectionEvents: List<CaptureEventContext>
        synchronized(preBaselineLock) {
            capturedItems = deferredPreBaselineCaptures.values.toList()
            deferredPreBaselineCaptures.clear()
            capturedCollectionEvents = deferredPreBaselineCollectionContexts.toList()
            deferredPreBaselineCollectionContexts.clear()
        }

        if (capturedItems.isNotEmpty()) {
            val freshPrefs = preferencesRepository.preferencesFlow.first()
            val freshWatermark = freshPrefs.detectionWatermark
            val now = clockMillis()

            val ordered = capturedItems.sortedWith(
                compareBy<DeferredLiveCapture> { it.screenshot.dateAddedMillis }
                    .thenBy { it.screenshot.mediaStoreId }
            )
            val eligibleEntities = mutableListOf<ScreenshotEntity>()
            val corrIds = mutableMapOf<Long, String>()

            for (deferred in ordered) {
                val trigger = if (deferred.captureContext.isRetry) {
                    ReconciliationTrigger.OBSERVER_RETRY
                } else {
                    ReconciliationTrigger.OBSERVER_EVENT
                }
                val eligibility = CaptureEligibilityEvaluator.evaluate(
                    candidate = deferred.screenshot,
                    trigger = trigger,
                    watermark = freshWatermark,
                    nowMillis = now,
                    captureContext = deferred.captureContext
                )
                when (
                    val res = lifecycleEngine.onNewScreenshotDetected(
                        candidate = deferred.screenshot,
                        queueForDecisionPopup = eligibility.eligibleForPopup
                    )
                ) {
                    is DetectionResult.NewlyTracked -> {
                        diagnostics.record(
                            type = DetectionEventType.NEW_RECORD_INSERTED,
                            detail = "Tracked deferred pre-baseline capture id=${deferred.screenshot.mediaStoreId} (eligible=${eligibility.eligibleForPopup}, reason=${eligibility.reason})",
                            correlationId = deferred.captureContext.correlationId
                        )
                        if (eligibility.eligibleForPopup) {
                            eligibleEntities.add(res.entity)
                            corrIds[res.entity.mediaStoreId] = deferred.captureContext.correlationId
                        } else {
                            recordIneligibleDiagnostics(
                                deferred.screenshot.mediaStoreId,
                                eligibility.reason,
                                trigger,
                                deferred.captureContext.correlationId
                            )
                        }
                    }
                    DetectionResult.AlreadyTracked -> {
                        diagnostics.record(
                            type = DetectionEventType.DUPLICATE_IGNORED,
                            detail = "Deferred pre-baseline capture already tracked id=${deferred.screenshot.mediaStoreId}",
                            correlationId = deferred.captureContext.correlationId
                        )
                    }
                }
                advanceLiveWatermarkIfSafe(nowMillis = now, resolvedMediaId = deferred.screenshot.mediaStoreId)
            }

            if (eligibleEntities.isNotEmpty()) {
                decisionQueueCoordinator.enqueueFreshScreenshots(
                    entities = eligibleEntities,
                    correlationIds = corrIds
                )
            }
        }

        val lastCollectionContext = capturedCollectionEvents.lastOrNull()
        if (lastCollectionContext != null) {
            handleCollectionFallbackEvent(lastCollectionContext)
        }
    }

    private fun computeSafeWatermarkId(
        highestObservedImageId: Long,
        readyCandidateIds: Set<Long>,
        pendingIds: Set<Long>
    ): Long {
        val lowestPendingId = synchronized(pendingTrackLock) {
            (pendingIds + activeLivePendingIds).minOrNull()
        }
        return if (lowestPendingId != null) {
            readyCandidateIds.filter { it < lowestPendingId }.maxOrNull() ?: 0L
        } else {
            maxOf(highestObservedImageId, readyCandidateIds.maxOrNull() ?: 0L)
        }
    }

    private suspend fun advanceLiveWatermarkIfSafe(nowMillis: Long, resolvedMediaId: Long) {
        val lowestPendingId = synchronized(pendingTrackLock) { activeLivePendingIds.minOrNull() }
        val safeMediaId = if (lowestPendingId != null && resolvedMediaId >= lowestPendingId) {
            0L
        } else {
            resolvedMediaId
        }
        watermarkMutex.withLock {
            preferencesRepository.advanceLiveWatermarkIfBaselined(
                scanTimeMillis = nowMillis,
                resolvedMediaId = safeMediaId
            )
        }
    }

    private fun markLivePendingId(mediaStoreId: Long) {
        if (mediaStoreId <= 0L) return
        synchronized(pendingTrackLock) {
            activeLivePendingIds.add(mediaStoreId)
        }
    }

    private fun clearLivePendingId(mediaStoreId: Long) {
        if (mediaStoreId <= 0L) return
        synchronized(pendingTrackLock) {
            activeLivePendingIds.remove(mediaStoreId)
        }
    }

    private fun recordIneligibleDiagnostics(
        mediaStoreId: Long,
        reason: CaptureEligibilityReason,
        trigger: ReconciliationTrigger,
        correlationId: String?
    ) {
        if (reason == CaptureEligibilityReason.MISSED_ELIGIBILITY_WINDOW) {
            diagnostics.record(
                type = DetectionEventType.CAPTURE_MISSED_WINDOW,
                detail = "Capture id=$mediaStoreId missed popup window (trigger=$trigger)",
                correlationId = correlationId
            )
        }
        diagnostics.record(
            type = DetectionEventType.RECORD_INSERTED_NOT_ELIGIBLE,
            detail = "Inserted id=$mediaStoreId without popup (reason=$reason, trigger=$trigger)",
            correlationId = correlationId
        )
    }
}
