package com.ishaan.shotbin.platform

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

enum class DetectionEventType(val label: String) {
    OBSERVER_REGISTERED("Observer registered"),
    OBSERVER_EVENT_RECEIVED("Observer event"),
    ITEM_URI_PARSED("Item URI parsed"),
    CAPTURE_EVENT_CORRELATED("Capture correlated"),
    ITEM_QUERY_STARTED("Item query started"),
    ITEM_QUERY_COMPLETED("Item query completed"),
    ITEM_QUERY_FAILED("Item query failed"),
    ITEM_NOT_READY("Item not ready"),
    ITEM_URI_RESOLVED("Item URI resolved"),
    COLLECTION_FALLBACK_STARTED("Collection fallback"),
    DEFERRED_PRE_BASELINE_CAPTURE("Deferred pre-baseline"),
    CAPTURE_RETRY_SCHEDULED("Capture retry scheduled"),
    CAPTURE_RETRY_WOKEN("Capture retry woken"),
    CAPTURE_BECAME_VISIBLE("Capture became visible"),
    RETRY_LIMIT_REACHED("Retry limit reached"),
    CAPTURE_MISSED_WINDOW("Capture missed window"),
    BASELINE_ESTABLISHED("Baseline established"),
    SCAN_STARTED("Scan started"),
    SCAN_COMPLETED("Scan completed"),
    QUERY_FAILURE("Query failure"),
    PENDING_RECORD_ENCOUNTERED("Pending record"),
    CLASSIFICATION_COMPLETED("Classification completed"),
    CANDIDATE_VALIDATED("Candidate validated"),
    CANDIDATE_MATCHED("Candidate matched"),
    CANDIDATE_REJECTED("Candidate rejected"),
    ELIGIBILITY_EVALUATED("Eligibility evaluated"),
    DATABASE_INSERT_STARTED("Database insert started"),
    NEW_RECORD_INSERTED("New record inserted"),
    RECORD_INSERTED_NOT_ELIGIBLE("Inserted without popup"),
    ALREADY_TRACKED("Already tracked"),
    DUPLICATE_IGNORED("Duplicate ignored"),
    POPUP_QUEUED("Popup queued"),
    POPUP_QUEUE_ENTERED("Queue entered"),
    POPUP_QUEUE_POSITION_CHANGED("Queue position changed"),
    POPUP_REQUEST_ACCEPTED("Popup request accepted"),
    QUEUE_REJECTED("Queue rejected"),
    POPUP_HOST_SELECTED("Popup host selected"),
    HOST_UNAVAILABLE("Host unavailable"),
    POPUP_QUEUE_BLOCKED_BY_ACTIVE("Queued behind active"),
    POPUP_ATTACHMENT_REQUESTED("Popup attach requested"),
    POPUP_ATTACHMENT_SUCCEEDED("Popup attach succeeded"),
    POPUP_ATTACHMENT_FAILED("Popup attach failed"),
    POPUP_PRESENTATION_FAILED("Popup presentation failed"),
    POPUP_DISPLAYED("Popup displayed"),
    POPUP_TIMER_STARTED("Popup timer started"),
    POPUP_TIMER_COMPLETED("Popup timer completed"),
    POPUP_MANUALLY_DISMISSED("Popup manually dismissed"),
    POPUP_HOST_REMOVED("Popup host removed"),
    POPUP_REQUEUED("Popup requeued"),
    POPUP_QUEUE_RECOVERED("Popup queue recovered"),
    ACTIVE_POPUP_RESOLVED("Active popup resolved"),
    ACTIVE_POPUP_RELEASED("Active popup released"),
    POPUP_QUEUE_ADVANCED("Popup queue advanced"),
    NOTIFICATION_FALLBACK_ATTEMPTED("Fallback attempted"),
    NOTIFICATION_FALLBACK_POSTED("Fallback posted"),
    NOTIFICATION_FALLBACK_UNAVAILABLE("Fallback unavailable"),
    NOTIFICATION_FALLBACK_USED("Notification fallback"),
    DECISION_LEFT_PENDING_IN_APP("Left pending in-app"),
    CUSTOM_PATH_SAVED("Custom path saved"),
    CUSTOM_PATH_REJECTED("Custom path rejected"),
    CUSTOM_PATH_DUPLICATE("Custom path duplicate"),
    CUSTOM_PATH_SCAN_COMPLETED("Custom path scanned"),
    PERMISSION_CHANGED("Permission changed"),
    INBOX_SYNC_UPDATED("Inbox sync updated"),
    INGESTION_SNAPSHOT("Ingestion snapshot")
}

@Immutable
data class DetectionDiagnosticEvent(
    val id: Long,
    val timestampMillis: Long,
    val type: DetectionEventType,
    val detail: String,
    val isError: Boolean = false,
    val correlationId: String? = null,
    val elapsedRealtimeMillis: Long = 0L,
    val elapsedSinceCorrelationStartMillis: Long? = null,
    val stageDeltaMillis: Long? = null
)

/**
 * Lightweight, privacy-safe internal diagnostic tracker for ShotBin's screenshot detection pipeline.
 *
 * Logs structured events under [LOG_TAG] without ever logging private filenames, image bytes,
 * sensitive folder names, or full content URIs. Uses a monotonic clock ([SystemClock.elapsedRealtime])
 * to measure accurate per-stage and end-to-end latency for correlated live captures, immune to
 * wall-clock jumps.
 */
class DetectionDiagnostics(
    private val maxEntries: Int = 200,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val monotonicClockMillis: () -> Long = {
        runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.nanoTime() / 1_000_000L }
    },
    private val logSink: (level: Int, tag: String, message: String) -> Unit = { level, tag, msg ->
        runCatching { Log.println(level, tag, msg) }
    }
) {
    companion object {
        const val LOG_TAG = "ShotBinDetection"
        private const val MAX_TRACKED_CORRELATIONS = 64
    }

    private data class CorrelationTiming(
        val startMonotonicMillis: Long,
        var lastMonotonicMillis: Long
    )

    private val sequence = AtomicLong(0L)
    private val lock = Any()
    private val buffer = ArrayDeque<DetectionDiagnosticEvent>(maxEntries)
    private val correlationTimings = LinkedHashMap<String, CorrelationTiming>()
    private val _events = MutableStateFlow<List<DetectionDiagnosticEvent>>(emptyList())

    val events: StateFlow<List<DetectionDiagnosticEvent>> = _events.asStateFlow()

    fun monotonicNowMillis(): Long = monotonicClockMillis()

    fun record(
        type: DetectionEventType,
        detail: String,
        isError: Boolean = false,
        correlationId: String? = null
    ) {
        val wallNow = clockMillis()
        val monoNow = monotonicClockMillis()
        val event: DetectionDiagnosticEvent
        val snapshot: List<DetectionDiagnosticEvent>

        synchronized(lock) {
            var elapsedSinceStart: Long? = null
            var stageDelta: Long? = null
            if (correlationId != null) {
                val existing = correlationTimings[correlationId]
                if (existing == null) {
                    if (correlationTimings.size >= MAX_TRACKED_CORRELATIONS) {
                        val oldestKey = correlationTimings.entries.firstOrNull()?.key
                        if (oldestKey != null) correlationTimings.remove(oldestKey)
                    }
                    correlationTimings[correlationId] = CorrelationTiming(
                        startMonotonicMillis = monoNow,
                        lastMonotonicMillis = monoNow
                    )
                    elapsedSinceStart = 0L
                    stageDelta = 0L
                } else {
                    elapsedSinceStart = (monoNow - existing.startMonotonicMillis).coerceAtLeast(0L)
                    stageDelta = (monoNow - existing.lastMonotonicMillis).coerceAtLeast(0L)
                    existing.lastMonotonicMillis = monoNow
                }
            }

            event = DetectionDiagnosticEvent(
                id = sequence.incrementAndGet(),
                timestampMillis = wallNow,
                type = type,
                detail = detail,
                isError = isError,
                correlationId = correlationId,
                elapsedRealtimeMillis = monoNow,
                elapsedSinceCorrelationStartMillis = elapsedSinceStart,
                stageDeltaMillis = stageDelta
            )

            if (buffer.size >= maxEntries) {
                buffer.removeFirst()
            }
            buffer.addLast(event)
            snapshot = buffer.toList().asReversed()
        }
        _events.value = snapshot

        val level = when {
            isError -> Log.ERROR
            type == DetectionEventType.QUERY_FAILURE ||
                type == DetectionEventType.POPUP_ATTACHMENT_FAILED -> Log.ERROR
            type == DetectionEventType.PENDING_RECORD_ENCOUNTERED ||
                type == DetectionEventType.PERMISSION_CHANGED ||
                type == DetectionEventType.CAPTURE_MISSED_WINDOW ||
                type == DetectionEventType.NOTIFICATION_FALLBACK_UNAVAILABLE ||
                type == DetectionEventType.DECISION_LEFT_PENDING_IN_APP -> Log.WARN
            else -> Log.DEBUG
        }
        val corrPrefix = correlationId?.let { "[$it] " } ?: ""
        val timingSuffix = if (event.elapsedSinceCorrelationStartMillis != null && event.stageDeltaMillis != null) {
            " (+${event.stageDeltaMillis}ms, total=${event.elapsedSinceCorrelationStartMillis}ms)"
        } else {
            ""
        }
        logSink(level, LOG_TAG, "[${type.name}] $corrPrefix$detail$timingSuffix")
    }

    fun eventsForCorrelation(correlationId: String): List<DetectionDiagnosticEvent> =
        synchronized(lock) {
            buffer.filter { it.correlationId == correlationId }
        }

    fun totalLatencyMillis(correlationId: String): Long? =
        synchronized(lock) {
            val matching = buffer.filter { it.correlationId == correlationId }
            if (matching.isEmpty()) return null
            val first = matching.first().elapsedRealtimeMillis
            val last = matching.last().elapsedRealtimeMillis
            (last - first).coerceAtLeast(0L)
        }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            correlationTimings.clear()
        }
        _events.value = emptyList()
    }

    fun snapshot(): List<DetectionDiagnosticEvent> = _events.value
}
