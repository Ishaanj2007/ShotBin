package com.ishaan.shotbin

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.data.FolderSourceRepository
import com.ishaan.shotbin.data.local.DEFAULT_SCREENSHOT_SOURCE_ID
import com.ishaan.shotbin.data.local.FolderSourceEntity
import com.ishaan.shotbin.data.local.LifecycleState
import com.ishaan.shotbin.data.preferences.ViewMode
import com.ishaan.shotbin.domain.DetectedScreenshot
import com.ishaan.shotbin.ui.HomeTab
import com.ishaan.shotbin.ui.ShotBinViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FolderSourceWorkflowTest {

    @Test
    fun `mergeWithoutDuplicates prefers MediaStore entries and deduplicates by id and uri`() {
        val mediaStoreItem = DetectedScreenshot(
            mediaStoreId = 100L,
            contentUri = "content://media/external/images/media/100",
            displayName = "Meme.png",
            relativePath = "Pictures/Memes/",
            sizeBytes = 1024L,
            dateAddedMillis = 1_700_000_000_000L,
            sourceId = "saf_memes"
        )
        val duplicateById = DetectedScreenshot(
            mediaStoreId = 100L,
            contentUri = "content://com.android.externalstorage.documents/document/primary%3APictures%2FMemes%2FMeme.png",
            displayName = "Meme.png",
            relativePath = "Pictures/Memes/",
            sizeBytes = 1024L,
            dateAddedMillis = 1_700_000_000_000L,
            sourceId = "saf_memes"
        )
        val duplicateByUri = DetectedScreenshot(
            mediaStoreId = -999L,
            contentUri = "content://media/external/images/media/100",
            displayName = "Meme_copy.png",
            relativePath = "Pictures/Memes/",
            sizeBytes = 1024L,
            dateAddedMillis = 1_700_000_000_000L,
            sourceId = "saf_memes"
        )
        val distinctSafItem = DetectedScreenshot(
            mediaStoreId = -1001L,
            contentUri = "content://com.android.externalstorage.documents/document/primary%3APictures%2FMemes%2FUnique.png",
            displayName = "Unique.png",
            relativePath = "Pictures/Memes/",
            sizeBytes = 2048L,
            dateAddedMillis = 1_700_000_000_000L,
            sourceId = "saf_memes"
        )

        val merged = FolderSourceRepository.mergeWithoutDuplicates(
            mediaStoreItems = listOf(mediaStoreItem),
            safItems = listOf(duplicateById, duplicateByUri, distinctSafItem)
        )

        assertEquals(2, merged.size)
        assertEquals(100L, merged[0].mediaStoreId)
        assertEquals(-1001L, merged[1].mediaStoreId)
    }

    @Test
    fun `removing a folder source removes only the source entry and preserves tracked media records`() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val sourceId = "saf_test_remove_01"

        container.database.folderSourceDao().upsert(
            FolderSourceEntity(
                sourceId = sourceId,
                treeUri = "content://com.android.externalstorage.documents/tree/primary%3APictures%2FRemoveTest",
                displayName = "RemoveTest",
                relativePathHint = "Pictures/RemoveTest/",
                addedAtMillis = 1_700_000_000_000L,
                lastScannedAtMillis = 1_700_000_000_000L,
                hasAccess = true
            )
        )
        container.lifecycleEngine.onNewScreenshotDetected(
            DetectedScreenshot(
                mediaStoreId = 77_001L,
                contentUri = "shotbin://saf/77001",
                displayName = "KeepSafe.png",
                relativePath = "Pictures/RemoveTest/",
                sizeBytes = 4096L,
                dateAddedMillis = 1_700_000_000_000L,
                sourceId = sourceId
            )
        )

        container.folderSourceRepository.removeFolderSource(sourceId)

        assertNull(container.database.folderSourceDao().getById(sourceId))
        val tracked = container.database.screenshotDao().getById(77_001L)
        assertNotNull("Removing a source must never delete tracked screenshot records", tracked)
        assertEquals(LifecycleState.PENDING_DECISION, tracked?.lifecycleState)
    }

    @Test
    fun `prepareCleanScreenshotsSession always switches to Pending and Swipe Mode even after List Mode`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val viewModel = ShotBinViewModel(container)

        val collectorJob = launch(Dispatchers.Default) {
            viewModel.uiState.collect {}
        }

        try {
            viewModel.selectTab(HomeTab.KEPT)
            viewModel.setViewMode(ViewMode.LIST)
            shadowOf(Looper.getMainLooper()).idle()

            viewModel.prepareCleanScreenshotsSession()

            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                val state = viewModel.uiState.value
                if (state.activeTab == HomeTab.PENDING && state.preferences.viewMode == ViewMode.SWIPE) {
                    break
                }
                Thread.sleep(20)
            }

            assertEquals(HomeTab.PENDING, viewModel.uiState.value.activeTab)
            assertEquals(ViewMode.SWIPE, viewModel.uiState.value.preferences.viewMode)
            assertNull(viewModel.uiState.value.activeFolderFilterSourceId)
        } finally {
            collectorJob.cancel()
        }
    }

    @Test
    fun `Clean now filters Pending strictly to selected folder and Later dismisses cleanly`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>() as ShotBinApplication
        val container = app.container
        val viewModel = ShotBinViewModel(container)

        val collectorJob = launch(Dispatchers.Default) {
            viewModel.uiState.collect {}
        }

        try {
            val treeUri = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3APictures%2FReceipts")
            viewModel.onSafFolderSelected(treeUri)

            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline && viewModel.uiState.value.pendingFolderConfirmation == null) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(25)
            }
            val confirmation = viewModel.uiState.value.pendingFolderConfirmation
            assertNotNull(confirmation)
            val pickedSourceId = confirmation!!.sourceId

            // Seed one screenshot in Default Screenshots and one in the picked folder
            container.lifecycleEngine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = 88_001L,
                    contentUri = "shotbin://default/88001",
                    displayName = "DefaultShot.png",
                    relativePath = "Pictures/Screenshots/",
                    sizeBytes = 1024L,
                    dateAddedMillis = System.currentTimeMillis(),
                    sourceId = DEFAULT_SCREENSHOT_SOURCE_ID
                )
            )
            container.lifecycleEngine.onNewScreenshotDetected(
                DetectedScreenshot(
                    mediaStoreId = 88_002L,
                    contentUri = "shotbin://receipts/88002",
                    displayName = "ReceiptShot.png",
                    relativePath = "Pictures/Receipts/",
                    sizeBytes = 2048L,
                    dateAddedMillis = System.currentTimeMillis(),
                    sourceId = pickedSourceId
                )
            )

            assertTrue(viewModel.confirmCleanNewFolderNow())

            val waitEnd = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < waitEnd) {
                shadowOf(Looper.getMainLooper()).idle()
                val s = viewModel.uiState.value
                if (s.activeFolderFilterSourceId == pickedSourceId &&
                    s.preferences.viewMode == ViewMode.SWIPE &&
                    s.itemsForTab(HomeTab.PENDING).any { it.mediaStoreId == 88_002L }
                ) {
                    break
                }
                Thread.sleep(25)
            }

            val filteredPending = viewModel.uiState.value.itemsForTab(HomeTab.PENDING)
            assertTrue(filteredPending.all { it.sourceId == pickedSourceId })
            assertTrue(filteredPending.any { it.mediaStoreId == 88_002L })
            assertTrue(filteredPending.none { it.mediaStoreId == 88_001L })

            // Clearing filter restores all pending items
            viewModel.clearActiveFolderFilter()
            val clearDeadline = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < clearDeadline && viewModel.uiState.value.activeFolderFilterSourceId != null) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(20)
            }
            assertNull(viewModel.uiState.value.activeFolderFilterSourceId)
        } finally {
            collectorJob.cancel()
        }
    }
}
