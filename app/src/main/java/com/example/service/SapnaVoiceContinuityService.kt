package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

class SapnaVoiceContinuityService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var isForegroundStarted: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_OR_UPDATE -> {
                val hasMicPermission = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasMicPermission) {
                    stopSelfSafely()
                    return START_NOT_STICKY
                }

                val isMicPaused = intent.getBooleanExtra(EXTRA_MIC_PAUSED, false)
                val notification = buildNotification(isMicPaused)
                if (!isForegroundStarted) {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            ServiceCompat.startForeground(
                                this,
                                NOTIFICATION_ID,
                                notification,
                                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                            )
                        } else {
                            startForeground(NOTIFICATION_ID, notification)
                        }
                        isForegroundStarted = true
                    } catch (e: Exception) {
                        Log.w(TAG, "Unable to enter microphone foreground service", e)
                        stopSelfSafely()
                        return START_NOT_STICKY
                    }
                } else {
                    getSystemService(NotificationManager::class.java)
                        ?.notify(NOTIFICATION_ID, notification)
                }
                acquireWakeLock()
            }

            ACTION_TOGGLE_MIC -> {
                VoiceContinuityBridge.toggleMic()
            }

            ACTION_STOP_VOICE -> {
                VoiceContinuityBridge.stopVoice()
                stopSelfSafely()
            }

            ACTION_STOP_SERVICE_ONLY -> {
                stopSelfSafely()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        isForegroundStarted = false
        super.onDestroy()
    }

    private fun stopSelfSafely() {
        releaseWakeLock()
        isForegroundStarted = false
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "SapnaAI:VoiceContinuityServiceLock"
            )?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.voice_notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.voice_notif_channel_desc)
                setShowBadge(false)
            }
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(isMicPaused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            200,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleMicPending = PendingIntent.getService(
            this,
            201,
            Intent(this, SapnaVoiceContinuityService::class.java).setAction(ACTION_TOGGLE_MIC),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPending = PendingIntent.getService(
            this,
            202,
            Intent(this, SapnaVoiceContinuityService::class.java).setAction(ACTION_STOP_VOICE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isMicPaused) {
            getString(R.string.voice_notif_title_paused)
        } else {
            getString(R.string.voice_notif_title_active)
        }
        val toggleLabel = if (isMicPaused) {
            getString(R.string.action_unmute_mic)
        } else {
            getString(R.string.action_mute_mic)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sapna_notification)
            .setContentTitle(title)
            .setContentText(getString(R.string.voice_notif_body_active))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .addAction(0, toggleLabel, toggleMicPending)
            .addAction(0, getString(R.string.action_end_voice), stopPending)
            .build()
    }

    companion object {
        private const val TAG = "SapnaVoiceService"
        private const val CHANNEL_ID = "sapna_voice_continuity"
        private const val NOTIFICATION_ID = 4042
        private const val WAKE_LOCK_TIMEOUT_MS = 60 * 60 * 1000L

        const val ACTION_START_OR_UPDATE = "com.example.action.VOICE_START_OR_UPDATE"
        const val ACTION_TOGGLE_MIC = "com.example.action.VOICE_TOGGLE_MIC"
        const val ACTION_STOP_VOICE = "com.example.action.VOICE_STOP"
        const val ACTION_STOP_SERVICE_ONLY = "com.example.action.VOICE_STOP_SERVICE_ONLY"
        private const val EXTRA_MIC_PAUSED = "extra_mic_paused"

        fun syncActive(context: Context, active: Boolean, isMicPaused: Boolean) {
            if (active) {
                val hasMicPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasMicPermission) return
                val intent = Intent(context, SapnaVoiceContinuityService::class.java).apply {
                    action = ACTION_START_OR_UPDATE
                    putExtra(EXTRA_MIC_PAUSED, isMicPaused)
                }
                runCatching {
                    ContextCompat.startForegroundService(context, intent)
                }
            } else {
                val intent = Intent(context, SapnaVoiceContinuityService::class.java)
                    .setAction(ACTION_STOP_SERVICE_ONLY)
                runCatching {
                    context.startService(intent)
                }
            }
        }
    }
}
