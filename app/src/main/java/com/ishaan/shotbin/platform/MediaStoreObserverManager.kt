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
    private val context: Context?,
    private val diagnostics: DetectionDiagnostics,
    private val onSignal: (volumeName: String?, uri: Uri?) -> Unit
) {
    private val registered = AtomicBoolean(false)
    private var handlerThread: HandlerThread? = null
    private val observers = mutableListOf<ContentObserver>()

    fun isRegistered(): Boolean = registered.get()

    fun start() {
        val ctx = context ?: return
        if (!registered.compareAndSet(false, true)) return

        val thread = HandlerThread("ShotBinMediaObserver").apply { start() }
        handlerThread = thread
        val handler = Handler(thread.looper)

        val urisToObserve = linkedSetOf<Pair<String?, Uri>>()
        runCatching {
            MediaStore.getExternalVolumeNames(ctx).forEach { volume ->
                urisToObserve.add(volume to MediaStore.Images.Media.getContentUri(volume))
            }
        }
        // Always include EXTERNAL_CONTENT_URI as a fallback/union so devices that notify on
        // content://media/external/images/media instead of external_primary are also covered.
        if (urisToObserve.none { it.second == MediaStore.Images.Media.EXTERNAL_CONTENT_URI }) {
            urisToObserve.add(null to MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        }

        var anyRegistered = false
        val registeredVolumes = mutableListOf<String>()
        for ((volumeName, uri) in urisToObserve) {
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean, changedUri: Uri?) {
                    onSignal(volumeName, changedUri)
                }
            }
            val result = runCatching {
                ctx.contentResolver.registerContentObserver(uri, true, observer)
            }
            if (result.isSuccess) {
                observers.add(observer)
                registeredVolumes.add(volumeName ?: "external")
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
            val pid = runCatching { android.os.Process.myPid() }.getOrDefault(-1)
            val startElapsedMs = runCatching { android.os.Process.getStartElapsedRealtime() }.getOrDefault(-1L)
            diagnostics.record(
                type = DetectionEventType.OBSERVER_REGISTERED,
                detail = "MediaStoreObserverManager registered ${observers.size} observer(s) [volumes=${registeredVolumes.joinToString(",")}, descendants=true, thread=ShotBinMediaObserver, pid=$pid, processStartElapsedMs=$startElapsedMs]"
            )
        } else {
            stop()
        }
    }

    fun stop() {
        if (!registered.compareAndSet(true, false)) return
        for (observer in observers) {
            runCatching { context?.contentResolver?.unregisterContentObserver(observer) }
        }
        observers.clear()
        handlerThread?.quitSafely()
        handlerThread = null
    }
}
