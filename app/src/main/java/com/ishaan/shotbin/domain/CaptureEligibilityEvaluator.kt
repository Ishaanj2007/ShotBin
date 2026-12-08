package com.ishaan.shotbin.domain

import com.ishaan.shotbin.ReconciliationTrigger
import com.ishaan.shotbin.platform.CaptureEventContext

enum class CaptureEligibilityReason {
    ELIGIBLE_CORRELATED_ITEM_URI,
    ELIGIBLE_POST_BASELINE_OBSERVER,
    ELIGIBLE_RECENT_RECOVERY,
    BASELINE_NOT_ESTABLISHED,
    NON_LIVE_TRIGGER,
    MISSED_ELIGIBILITY_WINDOW,
    OLDER_THAN_WATERMARK
}

data class CaptureEligibilityDecision(
    val eligibleForPopup: Boolean,
    val reason: CaptureEligibilityReason
)

data class DetectionWatermarkState(
    val baselineCompleted: Boolean,
    val lastSuccessfulScanMillis: Long,
    val highestKnownMediaStoreId: Long
)

/**
 * Pure, deterministic policy separating screenshot tracking from live-capture decision popup
 * eligibility.
 *
 * Design guarantees:
 * - Initial baseline scans NEVER trigger popup storms for historical screenshots.
 * - Manual scans and Startup scans discover and track missing screenshots without replaying
 *   historical popups.
 * - Observer events and observer retries preserve eligibility across delayed IS_PENDING / 0-byte /
 *   slow OEM indexing cycles via [CaptureEventContext] and scan watermarks.
 * - App Foreground and WorkManager reconciliation can recover genuinely recent post-baseline
 *   captures missed while backgrounded/killed within a bounded recovery window, without ever
 *   replaying old historical media.
 */
object CaptureEligibilityEvaluator {

    /** Maximum age of a screenshot eligible for live popup during observer/retry reconciliation. */
    const val OBSERVER_RECOVERY_WINDOW_MILLIS = 15L * 60_000L

    /** Maximum age of a missed post-baseline capture recoverable via App Foreground or WorkManager. */
    const val BACKGROUND_RECOVERY_WINDOW_MILLIS = 15L * 60_000L

    /** Grace tolerance for MediaStore DATE_ADDED second-level truncation and minor clock skew. */
    const val TIMESTAMP_GRACE_MILLIS = 60_000L

    /** Allow slight future timestamps due to device clock adjustments. */
    const val FUTURE_CLOCK_SKEW_MILLIS = 60_000L

    fun evaluate(
        candidate: DetectedScreenshot,
        trigger: ReconciliationTrigger,
        watermark: DetectionWatermarkState,
        nowMillis: Long,
        captureContext: CaptureEventContext? = null
    ): CaptureEligibilityDecision {
        // 1. Before initial historical baseline completes, never queue popups for historical scans.
        if (!watermark.baselineCompleted) {
            return CaptureEligibilityDecision(
                eligibleForPopup = false,
                reason = CaptureEligibilityReason.BASELINE_NOT_ESTABLISHED
            )
        }

        // 2. Startup and manual scans track missing files silently without replaying popups.
        if (trigger == ReconciliationTrigger.STARTUP || trigger == ReconciliationTrigger.MANUAL_SCAN) {
            return CaptureEligibilityDecision(
                eligibleForPopup = false,
                reason = CaptureEligibilityReason.NON_LIVE_TRIGGER
            )
        }

        val ageMillis = nowMillis - candidate.dateAddedMillis
        val withinFutureSkew = ageMillis >= -FUTURE_CLOCK_SKEW_MILLIS

        // 3. Observer event or observer retry: preserve eligibility across the full retry lifecycle.
        if (trigger == ReconciliationTrigger.OBSERVER_EVENT || trigger == ReconciliationTrigger.OBSERVER_RETRY) {
            val withinObserverWindow = withinFutureSkew && ageMillis <= OBSERVER_RECOVERY_WINDOW_MILLIS
            if (!withinObserverWindow) {
                return CaptureEligibilityDecision(
                    eligibleForPopup = false,
                    reason = CaptureEligibilityReason.MISSED_ELIGIBILITY_WINDOW
                )
            }

            if (captureContext != null && candidate.mediaStoreId in captureContext.targetMediaStoreIds) {
                return CaptureEligibilityDecision(
                    eligibleForPopup = true,
                    reason = CaptureEligibilityReason.ELIGIBLE_CORRELATED_ITEM_URI
                )
            }

            val newerByMediaId = watermark.highestKnownMediaStoreId > 0L &&
                candidate.mediaStoreId > watermark.highestKnownMediaStoreId
            val referenceCutoff = listOfNotNull(
                watermark.lastSuccessfulScanMillis.takeIf { it > 0L },
                captureContext?.firstEventTimeMillis?.takeIf { it > 0L }
            ).minOrNull() ?: 0L
            val newerByTimestamp = referenceCutoff > 0L &&
                candidate.dateAddedMillis >= (referenceCutoff - TIMESTAMP_GRACE_MILLIS)

            return if (newerByMediaId || newerByTimestamp || watermark.highestKnownMediaStoreId == 0L) {
                CaptureEligibilityDecision(
                    eligibleForPopup = true,
                    reason = CaptureEligibilityReason.ELIGIBLE_POST_BASELINE_OBSERVER
                )
            } else {
                CaptureEligibilityDecision(
                    eligibleForPopup = false,
                    reason = CaptureEligibilityReason.OLDER_THAN_WATERMARK
                )
            }
        }

        // 4. App Foreground / WorkManager recovery: recover genuinely recent post-baseline captures
        // missed while backgrounded or process-dead, within a strict bounded recency window.
        val withinRecoveryWindow = withinFutureSkew && ageMillis <= BACKGROUND_RECOVERY_WINDOW_MILLIS
        if (!withinRecoveryWindow) {
            return CaptureEligibilityDecision(
                eligibleForPopup = false,
                reason = CaptureEligibilityReason.MISSED_ELIGIBILITY_WINDOW
            )
        }

        val newerByMediaId = watermark.highestKnownMediaStoreId > 0L &&
            candidate.mediaStoreId > watermark.highestKnownMediaStoreId
        val newerByTimestamp = watermark.lastSuccessfulScanMillis > 0L &&
            candidate.dateAddedMillis >= (watermark.lastSuccessfulScanMillis - TIMESTAMP_GRACE_MILLIS)

        return if (newerByMediaId || newerByTimestamp) {
            CaptureEligibilityDecision(
                eligibleForPopup = true,
                reason = CaptureEligibilityReason.ELIGIBLE_RECENT_RECOVERY
            )
        } else {
            CaptureEligibilityDecision(
                eligibleForPopup = false,
                reason = CaptureEligibilityReason.OLDER_THAN_WATERMARK
            )
        }
    }
}
