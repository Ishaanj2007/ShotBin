package com.ishaan.shotbin

import com.ishaan.shotbin.data.local.DEFAULT_SCREENSHOT_SOURCE_ID
import com.ishaan.shotbin.data.local.DeletionEventEntity
import com.ishaan.shotbin.data.local.DeletionEventType
import com.ishaan.shotbin.data.preferences.ItemsDeletedCountingRule
import com.ishaan.shotbin.domain.AnalyticsCalculator
import com.ishaan.shotbin.domain.AnalyticsPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AnalyticsCalculatorTest {

    private val zone = ZoneId.of("UTC")
    private val fixedNow = ZonedDateTime.of(2026, 6, 15, 14, 30, 0, 0, zone)
        .toInstant()
        .toEpochMilli()

    private fun event(
        id: Long,
        mediaId: Long,
        type: DeletionEventType,
        bytes: Long,
        atMillis: Long,
        sourceId: String = DEFAULT_SCREENSHOT_SOURCE_ID
    ) = DeletionEventEntity(
        id = id,
        mediaStoreId = mediaId,
        sourceId = sourceId,
        eventType = type,
        bytesReclaimed = bytes,
        occurredAtMillis = atMillis
    )

    @Test
    fun `empty event list yields zero stats and calm empty flag`() {
        for (period in AnalyticsPeriod.entries) {
            val snapshot = AnalyticsCalculator.calculate(
                events = emptyList(),
                period = period,
                countingRule = ItemsDeletedCountingRule.ON_ANDROID_TRASH,
                nowMillis = fixedNow,
                zoneId = zone
            )
            assertEquals(0, snapshot.totalItemsDeleted)
            assertEquals(0L, snapshot.totalBytesReclaimed)
            assertFalse(snapshot.hasAnyActivity)
            assertTrue(snapshot.buckets.all { it.itemsDeleted == 0 && it.bytesReclaimed == 0L })
        }
    }

    @Test
    fun `android trash counts items under ON_ANDROID_TRASH rule but reclaims zero storage bytes`() {
        val events = listOf(
            event(1, 101L, DeletionEventType.MOVED_TO_ANDROID_TRASH, 2_000_000L, fixedNow - 3_600_000L)
        )

        val trashRuleSnapshot = AnalyticsCalculator.calculate(
            events = events,
            period = AnalyticsPeriod.TODAY,
            countingRule = ItemsDeletedCountingRule.ON_ANDROID_TRASH,
            nowMillis = fixedNow,
            zoneId = zone
        )
        assertEquals(1, trashRuleSnapshot.totalItemsDeleted)
        assertEquals(0L, trashRuleSnapshot.totalBytesReclaimed)
        assertTrue(trashRuleSnapshot.hasAnyActivity)
        assertEquals(24, trashRuleSnapshot.buckets.size)

        val permanentOnlySnapshot = AnalyticsCalculator.calculate(
            events = events,
            period = AnalyticsPeriod.TODAY,
            countingRule = ItemsDeletedCountingRule.ON_PERMANENT_DELETE,
            nowMillis = fixedNow,
            zoneId = zone
        )
        assertEquals(0, permanentOnlySnapshot.totalItemsDeleted)
        assertEquals(0L, permanentOnlySnapshot.totalBytesReclaimed)
        assertFalse(permanentOnlySnapshot.hasAnyActivity)
    }

    @Test
    fun `trash followed by permanent delete never double-counts items and reclaims bytes on permanent delete`() {
        val events = listOf(
            event(1, 201L, DeletionEventType.MOVED_TO_ANDROID_TRASH, 5_000_000L, fixedNow - 7_200_000L),
            event(2, 201L, DeletionEventType.PERMANENTLY_DELETED, 5_000_000L, fixedNow - 1_800_000L)
        )

        val onTrashRule = AnalyticsCalculator.calculate(
            events = events,
            period = AnalyticsPeriod.ALL_TIME,
            countingRule = ItemsDeletedCountingRule.ON_ANDROID_TRASH,
            nowMillis = fixedNow,
            zoneId = zone
        )
        assertEquals(1, onTrashRule.totalItemsDeleted)
        assertEquals(5_000_000L, onTrashRule.totalBytesReclaimed)

        val onPermanentRule = AnalyticsCalculator.calculate(
            events = events,
            period = AnalyticsPeriod.ALL_TIME,
            countingRule = ItemsDeletedCountingRule.ON_PERMANENT_DELETE,
            nowMillis = fixedNow,
            zoneId = zone
        )
        assertEquals(1, onPermanentRule.totalItemsDeleted)
        assertEquals(5_000_000L, onPermanentRule.totalBytesReclaimed)
    }

    @Test
    fun `restoring from android trash decrements ON_ANDROID_TRASH count cleanly`() {
        val events = listOf(
            event(1, 301L, DeletionEventType.MOVED_TO_ANDROID_TRASH, 1_500_000L, fixedNow - 3_600_000L),
            event(2, 301L, DeletionEventType.RESTORED_FROM_ANDROID_TRASH, 1_500_000L, fixedNow - 1_800_000L),
            event(3, 302L, DeletionEventType.MOVED_TO_ANDROID_TRASH, 2_500_000L, fixedNow - 1_200_000L)
        )

        val snapshot = AnalyticsCalculator.calculate(
            events = events,
            period = AnalyticsPeriod.TODAY,
            countingRule = ItemsDeletedCountingRule.ON_ANDROID_TRASH,
            nowMillis = fixedNow,
            zoneId = zone
        )

        assertEquals(1, snapshot.totalItemsDeleted)
        assertEquals(0L, snapshot.totalBytesReclaimed)
    }

    @Test
    fun `adaptive time intervals produce correct bucket counts and aggregate across all sources`() {
        val twoDaysAgo = ZonedDateTime.of(2026, 6, 13, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val tenDaysAgo = ZonedDateTime.of(2026, 6, 5, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val twoMonthsAgo = ZonedDateTime.of(2026, 4, 20, 12, 0, 0, 0, zone).toInstant().toEpochMilli()

        val events = listOf(
            event(1, 401L, DeletionEventType.PERMANENTLY_DELETED, 1_000_000L, fixedNow - 600_000L, DEFAULT_SCREENSHOT_SOURCE_ID),
            event(2, 402L, DeletionEventType.PERMANENTLY_DELETED, 3_000_000L, twoDaysAgo, "saf_memes01"),
            event(3, 403L, DeletionEventType.PERMANENTLY_DELETED, 4_000_000L, tenDaysAgo, "saf_downloads"),
            event(4, 404L, DeletionEventType.PERMANENTLY_DELETED, 8_000_000L, twoMonthsAgo, "saf_whatsapp")
        )

        val today = AnalyticsCalculator.calculate(events, AnalyticsPeriod.TODAY, ItemsDeletedCountingRule.ON_ANDROID_TRASH, fixedNow, zone)
        assertEquals(24, today.buckets.size)
        assertEquals(1, today.totalItemsDeleted)
        assertEquals(1_000_000L, today.totalBytesReclaimed)

        val week = AnalyticsCalculator.calculate(events, AnalyticsPeriod.THIS_WEEK, ItemsDeletedCountingRule.ON_ANDROID_TRASH, fixedNow, zone)
        assertEquals(7, week.buckets.size)
        assertEquals(2, week.totalItemsDeleted)
        assertEquals(4_000_000L, week.totalBytesReclaimed)

        val month = AnalyticsCalculator.calculate(events, AnalyticsPeriod.THIS_MONTH, ItemsDeletedCountingRule.ON_ANDROID_TRASH, fixedNow, zone)
        assertEquals(30, month.buckets.size) // June has 30 days
        assertEquals(3, month.totalItemsDeleted)
        assertEquals(8_000_000L, month.totalBytesReclaimed)

        val allTime = AnalyticsCalculator.calculate(events, AnalyticsPeriod.ALL_TIME, ItemsDeletedCountingRule.ON_ANDROID_TRASH, fixedNow, zone)
        assertEquals(4, allTime.totalItemsDeleted)
        assertEquals(16_000_000L, allTime.totalBytesReclaimed)
        assertTrue(allTime.buckets.size >= 3)
    }

    @Test
    fun `compact formatters scale cleanly without overflow`() {
        assertEquals("0", AnalyticsCalculator.formatCompactCount(0))
        assertEquals("42", AnalyticsCalculator.formatCompactCount(42))
        assertEquals("1.2K", AnalyticsCalculator.formatCompactCount(1_240))
        assertEquals("15K", AnalyticsCalculator.formatCompactCount(15_400))
        assertEquals("2.5M", AnalyticsCalculator.formatCompactCount(2_500_000))

        assertEquals("0 B", AnalyticsCalculator.formatStorageSize(0L))
        assertEquals("512 KB", AnalyticsCalculator.formatStorageSize(512L * 1024L))
        assertEquals("14.5 MB", AnalyticsCalculator.formatStorageSize((14.5 * 1024.0 * 1024.0).toLong()))
        assertEquals("2.3 GB", AnalyticsCalculator.formatStorageSize((2.3 * 1024.0 * 1024.0 * 1024.0).toLong()))
    }
}
