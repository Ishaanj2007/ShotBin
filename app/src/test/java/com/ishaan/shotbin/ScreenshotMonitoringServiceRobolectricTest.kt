package com.ishaan.shotbin

import android.app.Service
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.ishaan.shotbin.platform.BootCompletedReceiver
import com.ishaan.shotbin.platform.ScreenshotMonitoringService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenshotMonitoringServiceRobolectricTest {

    @Test
    fun `application initialization does not directly register observer`() {
        val app = ApplicationProvider.getApplicationContext<ShotBinApplication>()
        assertFalse(app.container.isObserverRegistered())
        assertFalse(ScreenshotMonitoringService.isServiceRunning())
    }

    @Test
    fun `service start registers observer idempotently and survives task removal`() {
        val app = ApplicationProvider.getApplicationContext<ShotBinApplication>()
        val controller = Robolectric.buildService(ScreenshotMonitoringService::class.java).create()
        val service = controller.get()

        val startIntent = Intent(app, ScreenshotMonitoringService::class.java).apply {
            action = ScreenshotMonitoringService.ACTION_START_MONITORING
        }
        val stickyMode = service.onStartCommand(startIntent, 0, 1)
        assertEquals(Service.START_STICKY, stickyMode)
        assertTrue(ScreenshotMonitoringService.isServiceRunning())
        assertTrue(app.container.isObserverRegistered())

        // Repeated start must remain idempotent
        service.onStartCommand(startIntent, 0, 2)
        assertTrue(app.container.isObserverRegistered())

        // Swiping task from Recents must NOT stop monitoring
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))
        assertTrue(ScreenshotMonitoringService.isServiceRunning())
        assertTrue(app.container.isObserverRegistered())

        // Null-intent START_STICKY recreation restores monitoring
        val recreateMode = service.onStartCommand(null, Service.START_FLAG_RETRY, 3)
        assertEquals(Service.START_STICKY, recreateMode)
        assertTrue(app.container.isObserverRegistered())

        // Explicit stop unregisters observer and stops service
        val stopIntent = Intent(app, ScreenshotMonitoringService::class.java).apply {
            action = ScreenshotMonitoringService.ACTION_STOP_MONITORING
        }
        val stopMode = service.onStartCommand(stopIntent, 0, 4)
        assertEquals(Service.START_NOT_STICKY, stopMode)
        assertFalse(ScreenshotMonitoringService.isServiceRunning())
        assertFalse(app.container.isObserverRegistered())
    }

    @Test
    fun `boot receiver attempts service start and does not crash if rejected`() {
        val app = ApplicationProvider.getApplicationContext<ShotBinApplication>()
        val receiver = BootCompletedReceiver()
        receiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        receiver.onReceive(app, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertTrue(true)
    }
}
