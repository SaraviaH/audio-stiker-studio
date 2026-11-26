package com.saraviah.audiostickerstudio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Servicio en primer plano ligero que mantiene vivo el motor embebido de WhatsApp
 * cuando el usuario cambia a WhatsApp para ingresar el código de 8 dígitos o
 * minimiza/cierra la ventana principal.
 */
class WaBridgeService : Service() {

    companion object {
        private const val CHANNEL_ID = "wa_bridge_channel"
        private const val NOTIFICATION_ID = 8776
        private const val ACTION_START = "com.saraviah.audiostickerstudio.WA_START"
        private const val ACTION_STOP = "com.saraviah.audiostickerstudio.WA_STOP"
        private const val EXTRA_STATUS_TEXT = "status_text"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context, statusText: String = "Conexión con WhatsApp activa") {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, WaBridgeService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_STATUS_TEXT, statusText)
            }
            try {
                ContextCompat.startForegroundService(appCtx, intent)
            } catch (_: Exception) {
                try {
                    appCtx.startService(intent)
                } catch (_: Exception) {
                }
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            if (!isRunning) return
            val intent = Intent(appCtx, WaBridgeService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                appCtx.startService(intent)
            } catch (_: Exception) {
                try {
                    appCtx.stopService(Intent(appCtx, WaBridgeService::class.java))
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            isRunning = false
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (_: Exception) {
            }
            stopSelf()
            return START_NOT_STICKY
        }

        val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT)
            ?.takeIf { it.isNotBlank() }
            ?: "Conexión con WhatsApp activa"

        ensureNotificationChannel()
        val notification = buildNotification(statusText)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isRunning = true
        } catch (_: Exception) {
            isRunning = false
        }

        StudioRuntime.get(applicationContext).ensureStarted()
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Conexión con WhatsApp",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Mantiene activa la vinculación y envío de stickers con audio."
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, openIntent, piFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Audio Sticker Studio")
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_brand_logo)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .build()
    }
}
