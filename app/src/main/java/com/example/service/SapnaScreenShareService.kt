package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.example.MainActivity
import com.example.R
import com.example.model.ScreenShareState
import com.example.screen.ScreenCaptureCoordinator
import kotlin.math.max

class SapnaScreenShareService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private var captureWidth: Int = 720
    private var captureHeight: Int = 1280
    private var captureDensityDpi: Int = 320
    private var lastFrameProcessedMs: Long = 0L
    private val trailingBitmapLock = Any()
    private var pendingTrailingBitmap: Bitmap? = null
    private val trailingCaptureRunnable = Runnable {
        val pending = synchronized(trailingBitmapLock) {
            pendingTrailingBitmap.also { pendingTrailingBitmap = null }
        }
        if (pending != null && !pending.isRecycled) {
            if (ScreenCaptureCoordinator.screenShareState.value == ScreenShareState.ACTIVE) {
                lastFrameProcessedMs = System.currentTimeMillis()
                ScreenCaptureCoordinator.updateFrame(pending)
            }
            pending.recycle()
        }
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.d(TAG, "MediaProjection stopped by system or user")
            releaseCaptureResources()
            ScreenCaptureCoordinator.markStopped("Screen sharing ended")
            stopForegroundCompat()
            stopSelf()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width > 0 && height > 0 && (width != captureWidth || height != captureHeight)) {
                val scaled = computeScaledDimensions(width, height)
                captureWidth = scaled.first
                captureHeight = scaled.second
                recreateVirtualDisplaySurface()
            }
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            ScreenCaptureCoordinator.updateCapturedVisibility(isVisible)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = IntentCompat.getParcelableExtra(
                    intent,
                    EXTRA_RESULT_DATA,
                    Intent::class.java
                )
                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    Log.w(TAG, "Invalid MediaProjection permission result")
                    stopSelf()
                    return START_NOT_STICKY
                }

                try {
                    startForegroundWithType(ScreenShareState.ACTIVE)
                } catch (e: Exception) {
                    Log.e(TAG, "Unable to start MediaProjection foreground service", e)
                    ScreenCaptureCoordinator.markStopped("Screen sharing permission expired. Please tap Share again.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startMediaProjection(resultCode, resultData)
            }

            ACTION_PAUSE -> {
                ScreenCaptureCoordinator.markPaused()
                updateNotification(ScreenShareState.PAUSED)
            }

            ACTION_RESUME -> {
                ScreenCaptureCoordinator.markResume()
                updateNotification(ScreenShareState.ACTIVE)
            }

            ACTION_STOP -> {
                releaseCaptureResources()
                ScreenCaptureCoordinator.markStopped()
                stopForegroundCompat()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseCaptureResources()
        if (ScreenCaptureCoordinator.screenShareState.value != ScreenShareState.OFF) {
            ScreenCaptureCoordinator.markStopped()
        }
        super.onDestroy()
    }

    private fun startForegroundWithType(state: ScreenShareState) {
        val notification = buildNotification(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun startMediaProjection(resultCode: Int, resultData: Intent) {
        releaseCaptureResources()

        val projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, resultData)
        if (projection == null) {
            ScreenCaptureCoordinator.markStopped("Could not start screen sharing")
            stopForegroundCompat()
            stopSelf()
            return
        }

        mediaProjection = projection
        projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))

        val thread = HandlerThread("SapnaScreenCapture").apply { start() }
        captureThread = thread
        captureHandler = Handler(thread.looper)

        val metrics = resolveDisplayBounds()
        val scaled = computeScaledDimensions(metrics.first, metrics.second)
        captureWidth = scaled.first
        captureHeight = scaled.second
        captureDensityDpi = metrics.third

        ScreenCaptureCoordinator.markActive()
        setupImageReaderAndVirtualDisplay()
        updateNotification(ScreenShareState.ACTIVE)
    }

    private fun resolveDisplayBounds(): Triple<Int, Int, Int> {
        val windowManager = getSystemService(WindowManager::class.java)
        val density = resources.displayMetrics.densityDpi.coerceAtLeast(160)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            Triple(bounds.width().coerceAtLeast(360), bounds.height().coerceAtLeast(640), density)
        } else {
            val dm = resources.displayMetrics
            Triple(dm.widthPixels.coerceAtLeast(360), dm.heightPixels.coerceAtLeast(640), density)
        }
    }

    private fun computeScaledDimensions(rawW: Int, rawH: Int): Pair<Int, Int> {
        val longest = max(rawW, rawH)
        val maxSide = 1080
        if (longest <= maxSide) {
            return rawW to rawH
        }
        val ratio = maxSide.toFloat() / longest.toFloat()
        val w = max(240, (rawW * ratio).toInt() and 0xFFFE)
        val h = max(240, (rawH * ratio).toInt() and 0xFFFE)
        return w to h
    }

    private fun setupImageReaderAndVirtualDisplay() {
        val projection = mediaProjection ?: return
        val handler = captureHandler ?: return

        val reader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ imgReader ->
            handleImageAvailable(imgReader, handler)
        }, handler)

        imageReader = reader
        virtualDisplay = projection.createVirtualDisplay(
            "SapnaScreenShare",
            captureWidth,
            captureHeight,
            captureDensityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
    }

    private fun recreateVirtualDisplaySurface() {
        val oldReader = imageReader
        val handler = captureHandler ?: return
        val newReader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        newReader.setOnImageAvailableListener({ imgReader ->
            handleImageAvailable(imgReader, handler)
        }, handler)

        imageReader = newReader
        virtualDisplay?.resize(captureWidth, captureHeight, captureDensityDpi)
        virtualDisplay?.surface = newReader.surface
        oldReader?.setOnImageAvailableListener(null, null)
        oldReader?.close()
    }

    private fun handleImageAvailable(imgReader: ImageReader, handler: Handler) {
        val image = try {
            imgReader.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return

        try {
            if (ScreenCaptureCoordinator.screenShareState.value != ScreenShareState.ACTIVE) {
                return
            }
            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val bitmapWidth = image.width + rowPadding / pixelStride
            val fullBitmap = Bitmap.createBitmap(
                bitmapWidth,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            fullBitmap.copyPixelsFromBuffer(buffer)
            val cropped = if (bitmapWidth != image.width) {
                Bitmap.createBitmap(fullBitmap, 0, 0, image.width, image.height).also {
                    fullBitmap.recycle()
                }
            } else {
                fullBitmap
            }

            val now = System.currentTimeMillis()
            val elapsed = now - lastFrameProcessedMs
            if (elapsed >= FRAME_INTERVAL_MS) {
                handler.removeCallbacks(trailingCaptureRunnable)
                synchronized(trailingBitmapLock) {
                    pendingTrailingBitmap?.recycle()
                    pendingTrailingBitmap = null
                }
                lastFrameProcessedMs = now
                ScreenCaptureCoordinator.updateFrame(cropped)
                cropped.recycle()
            } else {
                // Keep the latest throttled frame so the final resting screen after scrolling
                // or switching apps is guaranteed to be visited by Sapna AI.
                handler.removeCallbacks(trailingCaptureRunnable)
                synchronized(trailingBitmapLock) {
                    pendingTrailingBitmap?.recycle()
                    pendingTrailingBitmap = cropped
                }
                handler.postDelayed(
                    trailingCaptureRunnable,
                    (FRAME_INTERVAL_MS - elapsed).coerceAtLeast(60L)
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Frame capture skipped", e)
        } finally {
            image.close()
        }
    }

    private fun releaseCaptureResources() {
        captureHandler?.removeCallbacks(trailingCaptureRunnable)
        synchronized(trailingBitmapLock) {
            pendingTrailingBitmap?.recycle()
            pendingTrailingBitmap = null
        }

        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null

        try {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null

        try {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null

        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(state: ScreenShareState) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: ScreenShareState): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleAction = if (state == ScreenShareState.PAUSED) {
            val resumePending = PendingIntent.getService(
                this,
                101,
                Intent(this, SapnaScreenShareService::class.java).setAction(ACTION_RESUME),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            NotificationCompat.Action.Builder(
                0,
                getString(R.string.action_resume),
                resumePending
            ).build()
        } else {
            val pausePending = PendingIntent.getService(
                this,
                102,
                Intent(this, SapnaScreenShareService::class.java).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            NotificationCompat.Action.Builder(
                0,
                getString(R.string.action_pause),
                pausePending
            ).build()
        }

        val stopPending = PendingIntent.getService(
            this,
            103,
            Intent(this, SapnaScreenShareService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (state == ScreenShareState.PAUSED) {
            getString(R.string.notif_title_paused)
        } else {
            getString(R.string.notif_title_live)
        }
        val body = if (state == ScreenShareState.PAUSED) {
            getString(R.string.notif_body_paused)
        } else {
            getString(R.string.notif_body_live)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sapna_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .addAction(toggleAction)
            .addAction(0, getString(R.string.action_stop), stopPending)
            .build()
    }

    companion object {
        private const val TAG = "SapnaScreenService"
        private const val CHANNEL_ID = "sapna_screen_continuity"
        private const val NOTIFICATION_ID = 4041
        private const val FRAME_INTERVAL_MS = 700L

        const val ACTION_START = "com.example.action.SCREEN_START"
        const val ACTION_PAUSE = "com.example.action.SCREEN_PAUSE"
        const val ACTION_RESUME = "com.example.action.SCREEN_RESUME"
        const val ACTION_STOP = "com.example.action.SCREEN_STOP"

        private const val EXTRA_RESULT_CODE = "extra_result_code"
        private const val EXTRA_RESULT_DATA = "extra_result_data"

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, SapnaScreenShareService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pause(context: Context) {
            val intent = Intent(context, SapnaScreenShareService::class.java).setAction(ACTION_PAUSE)
            runCatching { context.startService(intent) }
        }

        fun resume(context: Context) {
            val intent = Intent(context, SapnaScreenShareService::class.java).setAction(ACTION_RESUME)
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SapnaScreenShareService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }
}
