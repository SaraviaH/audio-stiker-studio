package com.saraviah.audiostickerstudio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

class NativeAudioRecorder(
    private val context: Context,
    private val uploadsDir: File,
) {
    private val lock = Any()
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "NativeAudioRecorderTimer").apply { isDaemon = true }
    }

    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null
    private var lastCompletedFile: File? = null
    private val recordedFileNames = HashSet<String>()
    private var isRecording: Boolean = false

    fun isRecordedVoiceFile(fileName: String): Boolean = synchronized(lock) {
        recordedFileNames.contains(fileName)
    }
    private var completed: Boolean = false
    private var startMs: Long = 0L
    private var maxSec: Int = 20
    private var autoStopFuture: ScheduledFuture<*>? = null

    fun start(maxDurationSec: Int): JSONObject = synchronized(lock) {
        cleanupActiveLocked(deleteFile = true)
        lastCompletedFile?.delete()
        lastCompletedFile = null
        completed = false

        val safeMaxSec = maxDurationSec.coerceIn(1, 60)
        maxSec = safeMaxSec
        uploadsDir.mkdirs()

        val shortId = UUID.randomUUID().toString().replace("-", "").take(8)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(uploadsDir, "${shortId}_voz_${stamp}.m4a")

        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        try {
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioSamplingRate(48_000)
            mr.setAudioEncodingBitRate(96_000)
            mr.setAudioChannels(1)
            mr.setMaxDuration(safeMaxSec * 1000)
            mr.setOutputFile(outFile.absolutePath)
            mr.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                    finalizeAutoStop()
                }
            }
            mr.prepare()
            mr.start()
        } catch (e: Exception) {
            try {
                mr.release()
            } catch (_: Exception) {
            }
            outFile.delete()
            throw RuntimeException("No se pudo iniciar la grabación de audio: ${e.message}")
        }

        recorder = mr
        currentFile = outFile
        isRecording = true
        startMs = System.currentTimeMillis()

        autoStopFuture = scheduler.schedule({
            finalizeAutoStop()
        }, (safeMaxSec * 1000L) + 150L, TimeUnit.MILLISECONDS)

        return JSONObject().apply {
            put("recording", true)
            put("max_sec", maxSec)
        }
    }

    private fun finalizeAutoStop() {
        synchronized(lock) {
            if (!isRecording) return
            finishRecordingLocked()
        }
    }

    private fun finishRecordingLocked(): File? {
        autoStopFuture?.cancel(false)
        autoStopFuture = null

        val mr = recorder
        val file = currentFile
        recorder = null
        currentFile = null
        isRecording = false

        if (mr != null) {
            try {
                mr.stop()
            } catch (_: Exception) {
            }
            try {
                mr.release()
            } catch (_: Exception) {
            }
        }

        if (file != null && file.exists() && file.length() > 1024L) {
            lastCompletedFile = file
            recordedFileNames.add(file.name)
            completed = true
            return file
        }

        file?.delete()
        lastCompletedFile = null
        completed = false
        return null
    }

    fun stop(): File = synchronized(lock) {
        val result = if (isRecording) {
            finishRecordingLocked()
        } else {
            val prev = lastCompletedFile
            if (prev != null && prev.exists() && prev.length() > 1024L) prev else null
        }

        lastCompletedFile = null
        completed = false

        if (result == null) {
            throw IllegalStateException("La grabación fue demasiado corta. Habla al menos 1 segundo.")
        }
        return result
    }

    fun cancel() = synchronized(lock) {
        cleanupActiveLocked(deleteFile = true)
        lastCompletedFile?.delete()
        lastCompletedFile = null
        completed = false
    }

    private fun cleanupActiveLocked(deleteFile: Boolean) {
        autoStopFuture?.cancel(false)
        autoStopFuture = null

        val mr = recorder
        val file = currentFile
        recorder = null
        currentFile = null
        isRecording = false

        if (mr != null) {
            try {
                mr.stop()
            } catch (_: Exception) {
            }
            try {
                mr.release()
            } catch (_: Exception) {
            }
        }
        if (deleteFile) {
            file?.delete()
        }
    }

    fun status(): JSONObject = synchronized(lock) {
        val elapsedSec = if (isRecording) {
            ((System.currentTimeMillis() - startMs).coerceAtLeast(0L) / 1000.0).coerceAtMost(maxSec.toDouble())
        } else if (completed) {
            maxSec.toDouble()
        } else {
            0.0
        }

        val amp = if (isRecording) {
            try {
                recorder?.maxAmplitude ?: 0
            } catch (_: Exception) {
                0
            }
        } else {
            0
        }

        return JSONObject().apply {
            put("recording", isRecording)
            put("elapsed_sec", Math.round(elapsedSec * 10.0) / 10.0)
            put("max_sec", maxSec)
            put("completed", completed)
            put("stored_name", lastCompletedFile?.name ?: JSONObject.NULL)
            put("amplitude", amp)
        }
    }
}
