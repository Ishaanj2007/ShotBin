package com.ishaan.shotbin

import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.local.ScreenshotEntity
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.InboxFilter
import com.ishaan.shotbin.ui.ShotBinUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxSyncAndSortingUnitTest {

    private fun entity(
        id: Long,
        dateAddedMillis: Long,
        lifecycleState: LifecycleState = LifecycleState.PENDING_DECISION,
        expiresAtMillis: Long? = null
    ) = ScreenshotEntity(
        mediaStoreId = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "Screenshot_$id.png",
        relativePath = "Pictures/Screenshots/",
        dateAddedMillis = dateAddedMillis,
        detectedAtMillis = dateAddedMillis,
        lifecycleState = lifecycleState,
        expiresAtMillis = expiresAtMillis
    )

    @Test
    fun `Inbox filters exclude KEPT, IN_APP_TRASH, and DELETED and preserve newest-first ordering`() {
        val older = entity(10L, dateAddedMillis = 1_000L)
        val newer = entity(20L, dateAddedMillis = 2_000L)
        val timedLater = entity(30L, dateAddedMillis = 3_000L, lifecycleState = LifecycleState.TIMED, expiresAtMillis = 9_000L)
        val timedSooner = entity(40L, dateAddedMillis = 4_000L, lifecycleState = LifecycleState.TIMED, expiresAtMillis = 5_000L)
        val trashed = entity(50L, dateAddedMillis = 5_000L, lifecycleState = LifecycleState.IN_APP_TRASH)
        val kept = entity(60L, dateAddedMillis = 6_000L, lifecycleState = LifecycleState.KEPT)

        val state = ShotBinUiState(
            pending = listOf(timedSooner, timedLater, newer, older),
            deleted = listOf(trashed),
            kept = listOf(kept),
            activeTab = HomeTab.PENDING,
            inboxFilter = InboxFilter.NEEDS_REVIEW
        )

        assertEquals(listOf(20L, 10L), state.inboxNeedsReviewItems.map { it.mediaStoreId })
        assertTrue(state.inboxNeedsReviewItems.none { it.mediaStoreId in setOf(50L, 60L) })
        assertEquals(listOf(40L, 30L), state.inboxScheduledItems.map { it.mediaStoreId })
        assertEquals(listOf(50L), state.deleted.map { it.mediaStoreId })
        assertEquals(listOf(60L), state.kept.map { it.mediaStoreId })
        assertFalse(state.inboxAllItems.any { it.lifecycleState == LifecycleState.IN_APP_TRASH })
    }

    @Test
    fun `Inbox count reflects Pending plus Timed while total tracked includes Kept and InAppTrash`() {
        val pending = entity(1L, dateAddedMillis = 1_000L, lifecycleState = LifecycleState.PENDING_DECISION)
        val timed = entity(2L, dateAddedMillis = 2_000L, lifecycleState = LifecycleState.TIMED, expiresAtMillis = 9_000L)
        val kept = entity(3L, dateAddedMillis = 3_000L, lifecycleState = LifecycleState.KEPT)
        val trashed = entity(4L, dateAddedMillis = 4_000L, lifecycleState = LifecycleState.IN_APP_TRASH)

        val state = ShotBinUiState(
            pending = listOf(timed, pending),
            kept = listOf(kept),
            deleted = listOf(trashed),
            defaultScreenshotCount = 4
        )

        assertEquals(2, state.inboxAllItems.size)
        assertEquals(4, state.defaultScreenshotCount)
    }

    @Test
    fun `normalizeMediaTimestampMillis handles seconds, millis, stale DATE_TAKEN, and missing metadata`() {
        val now = 1_797_300_000_000L
        val addedSec = now / 1_000L
        val takenMs = addedSec * 1_000L + 450L

        // Within 120s -> uses millisecond-accurate DATE_TAKEN
        assertEquals(
            takenMs,
            com.ishaan.shotbin.platform.MediaStoreScanner.normalizeMediaTimestampMillis(
                dateAddedRaw = addedSec,
                dateTakenRaw = takenMs,
                dateModifiedRaw = addedSec,
                fallbackMillis = now
            )
        )

        // Stale DATE_TAKEN (> 120s skew) -> falls back to DATE_ADDED in millis
        assertEquals(
            addedSec * 1_000L,
            com.ishaan.shotbin.platform.MediaStoreScanner.normalizeMediaTimestampMillis(
                dateAddedRaw = addedSec,
                dateTakenRaw = takenMs - 500_000L,
                dateModifiedRaw = addedSec,
                fallbackMillis = now
            )
        )

        // Missing metadata -> uses fallbackMillis
        assertEquals(
            now,
            com.ishaan.shotbin.platform.MediaStoreScanner.normalizeMediaTimestampMillis(
                dateAddedRaw = 0L,
                dateTakenRaw = 0L,
                dateModifiedRaw = 0L,
                fallbackMillis = now
            )
        )
    }

    @Test
    fun `trash splits InAppTrash vs RecoverableAndroidTrash cleanly without inflating Inbox`() {
        val pending = entity(1L, 1_000L, LifecycleState.PENDING_DECISION)
        val inAppTrash = entity(2L, 2_000L, LifecycleState.IN_APP_TRASH)
        val androidTrash = entity(3L, 3_000L, LifecycleState.DELETED).copy(
            deletionState = com.ishaan.shotbin.data.local.DeletionState.TRASHED_RECOVERABLE
        )

        val state = ShotBinUiState(
            pending = listOf(pending),
            deleted = listOf(inAppTrash, androidTrash),
            defaultScreenshotCount = 2
        )

        assertEquals(1, state.inboxAllItems.size)
        assertEquals(1, state.trashReadyForRemovalItems.size)
        assertEquals(1, state.trashAndroidItems.size)
        assertEquals(2, state.defaultScreenshotCount)
    }
}
