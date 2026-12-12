package com.ishaan.shotbin.platform

import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * Central coordinator for incoming MediaStore change signals.
 *
 * Debounces bursts of [ContentObserver] callbacks, coalesces duplicate signals,
 * serializes reconciliation passes, and guarantees that any signal arriving while a
 * reconciliation pass is already running triggers a follow-up pass.
 */
class DetectionSignalCoordinator(
    private val scope: CoroutineScope,
    private val diagnostics: DetectionDiagnostics,
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
    private val onReconcileRequested: suspend (correlationId: String) -> Unit
) {
    companion object {
        const val DEFAULT_DEBOUNCE_MILLIS = 300L
    }

    private val lock = Any()
    private val correlationCounter = AtomicLong(0L)
    private var debounceJob: Job? = null
    private var workerJob: Job? = null
    private var pendingFollowUp = false
    private var activeCorrelationId: String? = null

    fun submitSignal(volumeName: String? = null, uri: Uri? = null) {
        val corrId: String
        val coalesced: Boolean
        synchronized(lock) {
            if (activeCorrelationId == null) {
                activeCorrelationId = "sig-${correlationCounter.incrementAndGet()}"
                coalesced = false
            } else {
                coalesced = true
            }
            corrId = activeCorrelationId!!

            if (workerJob?.isActive == true) {
                pendingFollowUp = true
            } else {
                debounceJob?.cancel()
                debounceJob = scope.launch {
                    if (debounceMillis > 0L) {
                        delay(debounceMillis)
                    }
                    triggerWorkerIfNeeded()
                }
            }
        }

        if (coalesced) {
            diagnostics.record(
                type = DetectionEventType.CAPTURE_EVENT_CORRELATED,
                detail = "Coalesced MediaStore signal (volume=${volumeName ?: "external"}, hasUri=${uri != null})",
                correlationId = corrId
            )
        }
    }

    private fun triggerWorkerIfNeeded() {
        synchronized(lock) {
            if (workerJob?.isActive == true) {
                pendingFollowUp = true
                return
            }
            val corrId = activeCorrelationId ?: "sig-${correlationCounter.incrementAndGet()}"
            activeCorrelationId = null
            pendingFollowUp = false

            workerJob = scope.launch {
                var currentCorrId = corrId
                while (true) {
                    onReconcileRequested(currentCorrId)
                    val nextCorrId = synchronized(lock) {
                        if (pendingFollowUp) {
                            pendingFollowUp = false
                            val next = activeCorrelationId ?: "sig-${correlationCounter.incrementAndGet()}"
                            activeCorrelationId = null
                            next
                        } else {
                            workerJob = null
                            null
                        }
                    } ?: break
                    currentCorrId = nextCorrId
                }
            }
        }
    }

    fun cancel() {
        synchronized(lock) {
            debounceJob?.cancel()
            debounceJob = null
            workerJob?.cancel()
            workerJob = null
            pendingFollowUp = false
            activeCorrelationId = null
        }
    }
}
