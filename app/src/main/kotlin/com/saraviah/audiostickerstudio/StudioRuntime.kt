package com.saraviah.audiostickerstudio

import android.content.Context
import java.lang.ref.WeakReference

/**
 * Runtime persistente a nivel de proceso para que el servidor local y el motor
 * embebido de WhatsApp (libwabridge.so) no se cancelen ni se destruyan cuando
 * el usuario cambia a WhatsApp o cierra la ventana principal.
 */
class StudioRuntime private constructor(private val appContext: Context) {

    val storage: StickerStorage = StickerStorage(appContext)
    val audioRecorder: NativeAudioRecorder = NativeAudioRecorder(appContext, storage.uploadsDir)
    val waBridge: EmbeddedWaBridge = EmbeddedWaBridge(appContext, storage, port = BuildConfig.WA_BRIDGE_PORT)

    @Volatile
    private var activityRef: WeakReference<MainActivity>? = null

    val server: LocalStudioServer = LocalStudioServer(
        context = appContext,
        mainActivityProvider = { activityRef?.get() },
        storage = storage,
        audioRecorder = audioRecorder,
        waBridge = waBridge,
        port = BuildConfig.LOCAL_HTTP_PORT,
    )

    @Volatile
    private var started: Boolean = false

    fun attachActivity(activity: MainActivity) {
        activityRef = WeakReference(activity)
    }

    fun detachActivity(activity: MainActivity) {
        if (activityRef?.get() === activity) {
            activityRef = null
        }
    }

    @Synchronized
    fun ensureStarted() {
        server.start()
        if (!started) {
            started = true
            Thread({ cleanStaleUploads() }, "StudioUploadsGc").start()
            Thread({ waBridge.ensureRunning() }, "StudioWaBoot").start()
        } else {
            Thread({ waBridge.ensureRunning() }, "StudioWaEnsure").start()
        }
    }

    private fun cleanStaleUploads() {
        try {
            val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
            storage.uploadsDir.listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() < cutoff) {
                    f.delete()
                }
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        @Volatile
        private var instance: StudioRuntime? = null

        fun get(context: Context): StudioRuntime {
            return instance ?: synchronized(this) {
                instance ?: StudioRuntime(context.applicationContext).also { instance = it }
            }
        }
    }
}
