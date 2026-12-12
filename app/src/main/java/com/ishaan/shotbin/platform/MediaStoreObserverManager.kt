package com.ishaan.shotbin.platform

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dedicated, lifecycle-safe ContentObserver manager that observes external MediaStore image
 * volumes on a single background [HandlerThread] without leaking threads or registering
 * duplicate observers.
 */
class MediaStoreObserverManager(
    private val context: Context,
    private val diagnostics: DetectionDiagnostics,
    private val onSignal: (volumeName: String?, uri: Uri?) -> Unit
) {
    private val registered = AtomicBoolean(false)
    private var handlerThread: HandlerThread? = null
    private val observers = mutableListOf<ContentObserver>()

    fun isRegistered(): Boolean = registered.get()

    fun start() {
        if (!registered.compareAndSet(false, true)) return

        val thread = HandlerThread("ShotBinMediaObserver").apply { start() }
        handlerThread = thread
        val handler = Handler(thread.looper)

        val urisToObserve = linkedSetOf<Pair<String?, Uri>>()
        runCatching {
            MediaStore.getExternalVolumeNames(context).forEach { volume ->
                urisToObserve.add(volume to MediaStore.Images.Media.getContentUri(volume))
            }
        }
        if (urisToObserve.isEmpty()) {
            urisToObserve.add(null to MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        }

        var anyRegistered = false
        for ((volumeName, uri) in urisToObserve) {
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean, changedUri: Uri?) {
                    diagnostics.record(
                        type = DetectionEventType.OBSERVER_EVENT_RECEIVED,
                        detail = "MediaStore onChange (volume=${volumeName ?: "external"}, hasUri=${changedUri != null})"
                    )
                    onSignal(volumeName, changedUri)
                }
            }
            val result = runCatching {
                context.contentResolver.registerContentObserver(uri, true, observer)
            }
            if (result.isSuccess) {
                observers.add(observer)
                anyRegistered = true
            } else {
                diagnostics.record(
                    type = DetectionEventType.QUERY_FAILURE,
                    detail = "Failed to register observer for volume=${volumeName ?: "external"} (${result.exceptionOrNull()?.javaClass?.simpleName})",
                    isError = true
                )
            }
        }

        if (anyRegistered) {
            diagnostics.record(
                type = DetectionEventType.OBSERVER_REGISTERED,
                detail = "MediaStoreObserverManager registered ${observers.size} volume observer(s)"
            )
        } else {
            stop()
        }
    }

    fun stop() {
        if (!registered.compareAndSet(true, false)) return
        for (observer in observers) {
            runCatching { context.contentResolver.unregisterContentObserver(observer) }
        }
        observers.clear()
        handlerThread?.quitSafely()
        handlerThread = null
    }
}
