package com.example.transfer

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
import com.example.MainActivity
import com.example.R
import com.example.data.AppLanguageHelper
import com.example.data.FileStorageHelper

class TransferForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "shetab_transfer_channel"
        const val NOTIFICATION_ID = 4091
        const val ACTION_START = "com.example.transfer.START"
        const val ACTION_UPDATE = "com.example.transfer.UPDATE"
        const val ACTION_STOP = "com.example.transfer.STOP"
        const val ACTION_CANCEL_FROM_NOTIFICATION = "com.example.transfer.CANCEL_NOTIF"

        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_PROGRESS = "extra_progress"

        @Volatile
        private var isRunning = false

        var onCancelRequested: (() -> Unit)? = null

        fun startOrUpdate(
            context: Context,
            isSending: Boolean,
            fileName: String,
            progressPercent: Int,
            speedBytesPerSec: Double
        ) {
            val localized = AppLanguageHelper.createLocalizedContext(context)
            val title = if (isSending) {
                localized.getString(R.string.notif_title_sending, fileName)
            } else {
                localized.getString(R.string.notif_title_receiving, fileName)
            }
            val speedText = FileStorageHelper.formatSpeed(speedBytesPerSec)
            val intent = Intent(context, TransferForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, "$progressPercent%  •  $speedText")
                putExtra(EXTRA_PROGRESS, progressPercent)
            }
            runCatching {
                isRunning = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure {
                isRunning = false
            }
        }

        fun stop(context: Context) {
            if (!isRunning) return
            isRunning = false
            runCatching {
                context.stopService(Intent(context, TransferForegroundService::class.java))
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL_FROM_NOTIFICATION -> {
                onCancelRequested?.invoke()
                stopSelfClean()
            }

            ACTION_STOP -> {
                stopSelfClean()
            }

            else -> {
                isRunning = true
                val localized = AppLanguageHelper.createLocalizedContext(this)
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: localized.getString(R.string.notif_waiting)
                val text = intent?.getStringExtra(EXTRA_TEXT) ?: ""
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0
                val notification = buildNotification(title, text, progress)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopSelfClean() {
        isRunning = false
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val localized = AppLanguageHelper.createLocalizedContext(this)
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                localized.getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = localized.getString(R.string.notif_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, text: String, progress: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, TransferForegroundService::class.java).apply {
            action = ACTION_CANCEL_FROM_NOTIFICATION
        }
        val cancelPending = PendingIntent.getService(
            this,
            1,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val localized = AppLanguageHelper.createLocalizedContext(this)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
            .setContentIntent(openPending)
            .addAction(0, localized.getString(R.string.transfer_cancel_btn), cancelPending)
            .build()
    }
}
