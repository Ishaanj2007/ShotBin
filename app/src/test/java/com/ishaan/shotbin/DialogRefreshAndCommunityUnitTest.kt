package com.ishaan.shotbin

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.data.updates.UpdateDownloadState
import com.ishaan.shotbin.ui.UpdateRefreshStatus
import com.ishaan.shotbin.ui.UpdateUiState
import com.ishaan.shotbin.ui.canStartUpdateRefresh
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for Phase 2 dialog refresh guards, independent refresh/download state,
 * and community prompt persistence.
 */
class DialogRefreshAndCommunityUnitTest {

    private class InMemoryPreferencesDataStore(
        initial: Preferences = emptyPreferences()
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }

    @Test
    fun `canStartUpdateRefresh allows initial request and blocks overlapping refreshes`() {
        assertTrue(
            canStartUpdateRefresh(
                isRefreshing = false,
                lastRefreshCompletedAtMillis = 0L,
                nowMillis = 10_000L
            )
        )
        assertFalse(
            canStartUpdateRefresh(
                isRefreshing = true,
                lastRefreshCompletedAtMillis = 0L,
                nowMillis = 10_000L
            )
        )
    }

    @Test
    fun `canStartUpdateRefresh debounces rapid repeated clicks and allows retry after cooldown`() {
        val lastDone = 50_000L
        assertFalse(
            canStartUpdateRefresh(
                isRefreshing = false,
                lastRefreshCompletedAtMillis = lastDone,
                nowMillis = lastDone + 500L,
                minIntervalMillis = 2_000L
            )
        )
        assertFalse(
            canStartUpdateRefresh(
                isRefreshing = false,
                lastRefreshCompletedAtMillis = lastDone,
                nowMillis = lastDone + 1_999L,
                minIntervalMillis = 2_000L
            )
        )
        assertTrue(
            canStartUpdateRefresh(
                isRefreshing = false,
                lastRefreshCompletedAtMillis = lastDone,
                nowMillis = lastDone + 2_000L,
                minIntervalMillis = 2_000L
            )
        )
    }

    @Test
    fun `UpdateUiState keeps refresh status independent from download state`() {
        val initial = UpdateUiState()
        assertEquals(UpdateRefreshStatus.Idle, initial.refreshStatus)
        assertEquals(UpdateDownloadState.Idle, initial.downloadState)

        val downloading = initial.copy(
            downloadState = UpdateDownloadState.Downloading(
                progressFraction = 0.5f,
                bytesDownloaded = 5L,
                totalBytes = 10L
            )
        )
        val refreshed = downloading.copy(
            refreshStatus = UpdateRefreshStatus.Failed("Network unavailable")
        )
        assertTrue(refreshed.downloadState is UpdateDownloadState.Downloading)
        assertTrue(refreshed.refreshStatus is UpdateRefreshStatus.Failed)
    }

    @Test
    fun `community prompt Dont show again persists in PreferencesRepository`() = runTest {
        val repo = PreferencesRepository(InMemoryPreferencesDataStore())
        assertFalse(repo.preferencesFlow.first().communityPromptDismissed)

        repo.setCommunityPromptDismissed(true)
        assertTrue(repo.preferencesFlow.first().communityPromptDismissed)

        repo.setCommunityPromptDismissed(false)
        assertFalse(repo.preferencesFlow.first().communityPromptDismissed)
    }
}
