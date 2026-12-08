package com.ishaan.shotbin.domain

import androidx.compose.runtime.Immutable
import com.ishaan.shotbin.data.local.DeletionEventEntity
import com.ishaan.shotbin.data.local.DeletionEventType
import com.ishaan.shotbin.data.preferences.ItemsDeletedCountingRule
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

enum class AnalyticsPeriod(val label: String, val intervalCaption: String) {
    TODAY("Today", "Hourly"),
    THIS_WEEK("This Week", "Daily"),
    THIS_MONTH("This Month", "Daily"),
    ALL_TIME("All Time", "Monthly")
}

enum class AnalyticsMetric(val label: String) {
    ITEMS_DELETED("Items Deleted"),
    STORAGE_RECLAIMED("Storage Reclaimed")
}

@Immutable
data class AnalyticsBucket(
    val key: String,
    val label: String,
    val showAxisLabel: Boolean,
    val itemsDeleted: Int,
    val bytesReclaimed: Long
)

@Immutable
data class AnalyticsSnapshot(
    val period: AnalyticsPeriod = AnalyticsPeriod.ALL_TIME,
    val totalItemsDeleted: Int = 0,
    val totalBytesReclaimed: Long = 0L,
    val buckets: List<AnalyticsBucket> = emptyList(),
    val hasAnyActivity: Boolean = false
)

/**
 * Pure, deterministic analytics engine derived exclusively from persisted DeletionEventEntity records.
 *
 * Accuracy invariants:
 * 1. Storage Reclaimed sums bytesReclaimed ONLY from confirmed PERMANENTLY_DELETED events.
 *    Swipe actions, internal IN_APP_TRASH, and Android Trash (MOVED_TO_ANDROID_TRASH) NEVER reclaim storage.
 * 2. Items Deleted respects [ItemsDeletedCountingRule]:
 *    - ON_ANDROID_TRASH: counts items once confirmed moved to Android Trash (or permanently deleted directly),
 *      never double-counting an item that moves Trash -> Permanent, and subtracting if restored from Trash.
 *    - ON_PERMANENT_DELETE: counts only confirmed PERMANENTLY_DELETED events.
 * 3. Aggregates across ALL managed sources (screenshots + user-selected SAF folders).
 */
object AnalyticsCalculator {

    fun calculate(
        events: List<DeletionEventEntity>,
        period: AnalyticsPeriod,
        countingRule: ItemsDeletedCountingRule,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): AnalyticsSnapshot {
        val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val today = nowZoned.toLocalDate()

        val sortedEvents = events.sortedWith(
            compareBy<DeletionEventEntity> { it.occurredAtMillis }.thenBy { it.id }
        )

        // Build exact period time window & bucket structure
        val bucketSpecs: List<BucketSpec> = when (period) {
            AnalyticsPeriod.TODAY -> buildTodayHourlyBuckets(today, zoneId)
            AnalyticsPeriod.THIS_WEEK -> buildWeekDailyBuckets(today, zoneId)
            AnalyticsPeriod.THIS_MONTH -> buildMonthDailyBuckets(today, zoneId)
            AnalyticsPeriod.ALL_TIME -> buildAllTimeMonthlyBuckets(sortedEvents, today, zoneId)
        }

        if (bucketSpecs.isEmpty()) {
            return AnalyticsSnapshot(period = period)
        }

        val windowStart = bucketSpecs.first().startMillis
        val windowEnd = bucketSpecs.last().endMillis

        val bucketDeletedCounts = IntArray(bucketSpecs.size)
        val bucketReclaimedBytes = LongArray(bucketSpecs.size)

        // Track per-mediaStoreId state across time so Trash -> Permanent never double counts,
        // and Restore from Trash rolls back prior Trash count accurately.
        val trashedBucketIndexByMedia = mutableMapOf<Long, Int?>()
        val permanentlyDeletedMedia = mutableSetOf<Long>()

        for (event in sortedEvents) {
            val idx = bucketIndexFor(event.occurredAtMillis, windowStart, windowEnd, bucketSpecs)
            when (event.eventType) {
                DeletionEventType.MOVED_TO_ANDROID_TRASH -> {
                    if (countingRule == ItemsDeletedCountingRule.ON_ANDROID_TRASH &&
                        event.mediaStoreId !in permanentlyDeletedMedia &&
                        !trashedBucketIndexByMedia.containsKey(event.mediaStoreId)
                    ) {
                        trashedBucketIndexByMedia[event.mediaStoreId] = idx
                        if (idx != null) {
                            bucketDeletedCounts[idx]++
                        }
                    }
                    // Storage Reclaimed is strictly 0 for Android Trash.
                }

                DeletionEventType.RESTORED_FROM_ANDROID_TRASH -> {
                    if (countingRule == ItemsDeletedCountingRule.ON_ANDROID_TRASH &&
                        event.mediaStoreId !in permanentlyDeletedMedia
                    ) {
                        val previousBucket = trashedBucketIndexByMedia.remove(event.mediaStoreId)
                        if (previousBucket != null && bucketDeletedCounts[previousBucket] > 0) {
                            bucketDeletedCounts[previousBucket]--
                        }
                    }
                }

                DeletionEventType.PERMANENTLY_DELETED -> {
                    if (event.mediaStoreId !in permanentlyDeletedMedia) {
                        permanentlyDeletedMedia.add(event.mediaStoreId)
                        if (idx != null) {
                            bucketReclaimedBytes[idx] += event.bytesReclaimed.coerceAtLeast(0L)
                        }
                        when (countingRule) {
                            ItemsDeletedCountingRule.ON_PERMANENT_DELETE -> {
                                if (idx != null) {
                                    bucketDeletedCounts[idx]++
                                }
                            }
                            ItemsDeletedCountingRule.ON_ANDROID_TRASH -> {
                                // Only increment if this item wasn't already counted when moved to Trash.
                                if (!trashedBucketIndexByMedia.containsKey(event.mediaStoreId) && idx != null) {
                                    bucketDeletedCounts[idx]++
                                }
                            }
                        }
                    }
                }
            }
        }

        val buckets = bucketSpecs.mapIndexed { index, spec ->
            AnalyticsBucket(
                key = spec.key,
                label = spec.label,
                showAxisLabel = spec.showAxisLabel,
                itemsDeleted = bucketDeletedCounts[index],
                bytesReclaimed = bucketReclaimedBytes[index]
            )
        }

        val totalDeleted = buckets.sumOf { it.itemsDeleted }
        val totalReclaimed = buckets.sumOf { it.bytesReclaimed }

        return AnalyticsSnapshot(
            period = period,
            totalItemsDeleted = totalDeleted,
            totalBytesReclaimed = totalReclaimed,
            buckets = buckets,
            hasAnyActivity = totalDeleted > 0 || totalReclaimed > 0L
        )
    }

    private data class BucketSpec(
        val key: String,
        val label: String,
        val showAxisLabel: Boolean,
        val startMillis: Long,
        val endMillis: Long
    )

    private fun buildTodayHourlyBuckets(today: LocalDate, zoneId: ZoneId): List<BucketSpec> {
        val dayStart = today.atStartOfDay(zoneId)
        return (0 until 24).map { hour ->
            val start = dayStart.plusHours(hour.toLong()).toInstant().toEpochMilli()
            val end = dayStart.plusHours(hour.toLong() + 1L).toInstant().toEpochMilli()
            val shortLabel = when (hour) {
                0 -> "12a"
                12 -> "12p"
                in 1..11 -> "${hour}a"
                else -> "${hour - 12}p"
            }
            BucketSpec(
                key = "h_$hour",
                label = shortLabel,
                showAxisLabel = hour % 4 == 0,
                startMillis = start,
                endMillis = end
            )
        }
    }

    private fun buildWeekDailyBuckets(today: LocalDate, zoneId: ZoneId): List<BucketSpec> {
        return (6 downTo 0).map { daysAgo ->
            val date = today.minusDays(daysAgo.toLong())
            val start = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val end = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val label = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            BucketSpec(
                key = date.toString(),
                label = label,
                showAxisLabel = true,
                startMillis = start,
                endMillis = end
            )
        }
    }

    private fun buildMonthDailyBuckets(today: LocalDate, zoneId: ZoneId): List<BucketSpec> {
        val ym = YearMonth.from(today)
        val daysInMonth = ym.lengthOfMonth()
        return (1..daysInMonth).map { day ->
            val date = ym.atDay(day)
            val start = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val end = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val show = day == 1 || day == 8 || day == 15 || day == 22 || day == daysInMonth
            BucketSpec(
                key = date.toString(),
                label = day.toString(),
                showAxisLabel = show,
                startMillis = start,
                endMillis = end
            )
        }
    }

    private fun buildAllTimeMonthlyBuckets(
        sortedEvents: List<DeletionEventEntity>,
        today: LocalDate,
        zoneId: ZoneId
    ): List<BucketSpec> {
        val currentMonth = YearMonth.from(today)
        val earliestEventMonth = sortedEvents.firstOrNull()?.let {
            YearMonth.from(Instant.ofEpochMilli(it.occurredAtMillis).atZone(zoneId).toLocalDate())
        }
        val minStartMonth = currentMonth.minusMonths(11)
        val defaultStartMonth = currentMonth.minusMonths(5)
        val startMonth = when {
            earliestEventMonth == null -> defaultStartMonth
            earliestEventMonth.isBefore(minStartMonth) -> minStartMonth
            earliestEventMonth.isBefore(defaultStartMonth) -> earliestEventMonth
            else -> defaultStartMonth
        }

        val months = mutableListOf<YearMonth>()
        var cursor = startMonth
        while (!cursor.isAfter(currentMonth)) {
            months.add(cursor)
            cursor = cursor.plusMonths(1)
        }

        val totalMonths = months.size
        return months.mapIndexed { index, ym ->
            val start = ym.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val end = ym.plusMonths(1).atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val label = ym.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            val showLabel = if (totalMonths <= 6) {
                true
            } else {
                index % 2 == 0 || index == totalMonths - 1
            }
            BucketSpec(
                key = ym.toString(),
                label = label,
                showAxisLabel = showLabel,
                startMillis = start,
                endMillis = end
            )
        }
    }

    private fun bucketIndexFor(
        timestampMillis: Long,
        windowStart: Long,
        windowEnd: Long,
        specs: List<BucketSpec>
    ): Int? {
        if (timestampMillis < windowStart || timestampMillis >= windowEnd) return null
        val index = specs.indexOfFirst { timestampMillis >= it.startMillis && timestampMillis < it.endMillis }
        return if (index >= 0) index else null
    }

    fun formatCompactCount(count: Int): String {
        val safe = count.coerceAtLeast(0)
        return when {
            safe >= 1_000_000 -> String.format(Locale.US, "%.1fM", safe / 1_000_000.0)
                .replace(".0M", "M")
            safe >= 10_000 -> String.format(Locale.US, "%dK", safe / 1_000)
            safe >= 1_000 -> String.format(Locale.US, "%.1fK", safe / 1_000.0)
                .replace(".0K", "K")
            else -> safe.toString()
        }
    }

    fun formatStorageSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe == 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        val tb = gb * 1024.0
        return when {
            safe >= tb -> String.format(Locale.US, "%.2f TB", safe / tb)
            safe >= gb -> String.format(Locale.US, "%.1f GB", safe / gb)
            safe >= mb -> String.format(Locale.US, "%.1f MB", safe / mb)
            safe >= kb -> String.format(Locale.US, "%.0f KB", safe / kb)
            else -> "$safe B"
        }
    }
}
