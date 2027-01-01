package com.ishaan.shotbin

import com.ishaan.shotbin.domain.updates.CheckForUpdateUseCase
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM regression tests for Phase 7 semantic version notification deduplication.
 */
class UpdateNotificationDeduplicationUnitTest {

    @Test
    fun `first discovered release is eligible for notification`() {
        assertTrue(CheckForUpdateUseCase.shouldNotifyForVersion("v1.3.0", lastNotifiedTag = null))
        assertTrue(CheckForUpdateUseCase.shouldNotifyForVersion("v1.3.0", lastNotifiedTag = ""))
        assertTrue(CheckForUpdateUseCase.shouldNotifyForVersion("v1.3.0", lastNotifiedTag = "   "))
    }

    @Test
    fun `same version suppresses duplicate notifications including tag format variants`() {
        assertFalse(CheckForUpdateUseCase.shouldNotifyForVersion("v1.3.0", lastNotifiedTag = "v1.3.0"))
        assertFalse(CheckForUpdateUseCase.shouldNotifyForVersion("1.3.0", lastNotifiedTag = "v1.3.0"))
        assertFalse(CheckForUpdateUseCase.shouldNotifyForVersion("v1.3.0", lastNotifiedTag = "1.3.0"))
    }

    @Test
    fun `older release never notifies after a newer version was already notified`() {
        assertFalse(CheckForUpdateUseCase.shouldNotifyForVersion("v1.2.9", lastNotifiedTag = "v1.3.0"))
        assertFalse(CheckForUpdateUseCase.shouldNotifyForVersion("v1.9.0", lastNotifiedTag = "v1.10.0"))
    }

    @Test
    fun `genuinely newer release is eligible after a previous notification`() {
        assertTrue(CheckForUpdateUseCase.shouldNotifyForVersion("v1.3.1", lastNotifiedTag = "v1.3.0"))
        assertTrue(CheckForUpdateUseCase.shouldNotifyForVersion("v1.10.0", lastNotifiedTag = "v1.9.0"))
        assertTrue(CheckForUpdateUseCase.shouldNotifyForVersion("v2.0.0", lastNotifiedTag = "v1.9.9"))
    }

    @Test
    fun `unparseable lastNotifiedTag falls back safely to exact inequality`() {
        assertTrue(CheckForUpdateUseCase.shouldNotifyForVersion("v1.3.0", lastNotifiedTag = "legacy-tag"))
        assertFalse(CheckForUpdateUseCase.shouldNotifyForVersion("legacy-tag", lastNotifiedTag = "legacy-tag"))
    }
}
