package com.ishaan.shotbin

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.ishaan.shotbin.data.preferences.OverlayLayoutStyle
import com.ishaan.shotbin.data.preferences.PreferencesRepository
import com.ishaan.shotbin.data.preferences.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies that [OverlayLayoutStyle.QUICK_RING] behaves as an independent fifth style whose
 * preference persistence and dragged position never interfere with the original four presets.
 *
 * Uses an in-memory [DataStore] to exercise [PreferencesRepository] directly without Windows
 * NTFS `File.renameTo` flakiness from `FileStorage`.
 */
class QuickRingStyleAndPositionUnitTest {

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

    private fun createRepo(): PreferencesRepository =
        PreferencesRepository(InMemoryPreferencesDataStore())

    @Test
    fun `switching between original four styles and Quick Ring persists accurately`() = runTest {
        val repo = createRepo()

        // Default remains PREVIEW_FOCUS for existing/new installations
        assertEquals(OverlayLayoutStyle.PREVIEW_FOCUS, repo.preferencesFlow.first().overlayLayoutStyle)

        OverlayLayoutStyle.entries.forEach { style ->
            repo.setOverlayLayoutStyle(style)
            assertEquals(style, repo.preferencesFlow.first().overlayLayoutStyle)
        }

        // Switching from QUICK_RING back to original style preserves exact identity
        repo.setOverlayLayoutStyle(OverlayLayoutStyle.QUICK_RING)
        assertEquals(OverlayLayoutStyle.QUICK_RING, repo.preferencesFlow.first().overlayLayoutStyle)
        repo.setOverlayLayoutStyle(OverlayLayoutStyle.SPLIT_VIEW)
        assertEquals(OverlayLayoutStyle.SPLIT_VIEW, repo.preferencesFlow.first().overlayLayoutStyle)
    }

    @Test
    fun `Quick Ring position persistence is isolated from the original four styles`() = runTest {
        val repo = createRepo()

        repo.setPopupPosition(0.25f, 0.75f)
        repo.setQuickRingPosition(0.8f, 0.35f)

        val prefs = repo.preferencesFlow.first()
        assertTrue(prefs.hasSavedPopupPosition)
        assertTrue(prefs.hasSavedQuickRingPosition)

        // Original four styles share their existing saved position untouched
        listOf(
            OverlayLayoutStyle.MINIMAL,
            OverlayLayoutStyle.SPLIT_VIEW,
            OverlayLayoutStyle.PREVIEW_FOCUS,
            OverlayLayoutStyle.BOTTOM_DOCK
        ).forEach { originalStyle ->
            val (x, y) = prefs.popupPositionFor(originalStyle)
            assertEquals(0.25f, x)
            assertEquals(0.75f, y)
        }

        // Quick Ring uses its own independent position
        val (qrX, qrY) = prefs.popupPositionFor(OverlayLayoutStyle.QUICK_RING)
        assertEquals(0.8f, qrX)
        assertEquals(0.35f, qrY)

        // Reset clears both cleanly
        repo.resetPopupPosition()
        val afterReset = repo.preferencesFlow.first()
        assertFalse(afterReset.hasSavedPopupPosition)
        assertFalse(afterReset.hasSavedQuickRingPosition)
        assertNull(afterReset.popupCenterXFraction)
        assertNull(afterReset.quickRingCenterXFraction)
    }

    @Test
    fun `updating Quick Ring position clamps out-of-range coordinates without altering standard position`() = runTest {
        val repo = createRepo()

        repo.setPopupPosition(0.4f, 0.6f)
        repo.setQuickRingPosition(-0.2f, 1.5f)

        val prefs = repo.preferencesFlow.first()
        assertEquals(0.4f to 0.6f, prefs.popupPositionFor(OverlayLayoutStyle.PREVIEW_FOCUS))
        assertEquals(0f to 1f, prefs.popupPositionFor(OverlayLayoutStyle.QUICK_RING))
    }

    @Test
    fun `existing four style identities and default remain unchanged`() {
        val defaults = UserPreferences()
        assertEquals(OverlayLayoutStyle.PREVIEW_FOCUS, defaults.overlayLayoutStyle)
        assertEquals("minimal", OverlayLayoutStyle.MINIMAL.id)
        assertEquals("split_view", OverlayLayoutStyle.SPLIT_VIEW.id)
        assertEquals("preview_focus", OverlayLayoutStyle.PREVIEW_FOCUS.id)
        assertEquals("bottom_dock", OverlayLayoutStyle.BOTTOM_DOCK.id)
        assertEquals("quick_ring", OverlayLayoutStyle.QUICK_RING.id)
        assertEquals("Quick Ring", OverlayLayoutStyle.QUICK_RING.displayName)
    }
}
