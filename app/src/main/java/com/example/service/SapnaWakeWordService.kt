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
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

data class WakePhraseMatch(
    val matched: Boolean,
    val findDeviceIntent: Boolean = false,
)

object WakePhraseMatcher {
    private val findPhrases = listOf(
        "sapna find",
        "find sapna",
        "find my phone",
        "find my mobile",
        "find phone",
        "find mobile",
        "where is my phone",
        "where is my mobile",
        "where are you sapna",
        "where are you",
        "sapna flash",
        "sapna flashlight",
        "sapna light",
        "sapna camera",
        "sapna ring",
        "sapna kahan hai",
        "phone kahan hai",
        "mobile kahan hai",
        "mera phone",
        "mera mobile",
        "sapna dhundo",
        "sapna bachao",
    )

    private val wakePhrases = listOf(
        "sapna activate",
        "activate sapna",
        "sapna active",
        "sapna on",
        "sapna start",
        "sapna talk",
        "hey sapna",
        "ok sapna",
        "okay sapna",
        "hello sapna",
        "sapna chalu",
        "sapna utho",
        "sapna suno",
        "sapna baat karo",
        "sapna wake up",
        "wake up sapna",
    )

    fun match(transcript: String): WakePhraseMatch {
        val normalized = transcript.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isBlank()) return WakePhraseMatch(matched = false)

        if (findPhrases.any { normalized.contains(it) }) {
            return WakePhraseMatch(matched = true, findDeviceIntent = true)
        }
        if (wakePhrases.any { normalized.contains(it) }) {
            return WakePhraseMatch(matched = true, findDeviceIntent = false)
        }
        return WakePhraseMatch(matched = false)
    }
}

/**
 * Foreground microphone service that keeps listening gently for "Sapna activate" (even when
 * the screen is off/locked) and pauses automatically whenever a Gemini Live call owns the mic.
 */
class SapnaWakeWordService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var wakeLock: PowerManager.WakeLock? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var liveStateJob: Job? = null
    private var isForegroundStarted: Boolean = false
    private var isServiceEnabled: Boolean = false
    private var isListeningActive: Boolean = false
    private var lastTriggerAtMs: Long = 0L

    private val restartRunnable = Runnable {
        if (isServiceEnabled && !VoiceContinuityBridge.isLiveCallActive.value) {
            startRecognitionLoop()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        liveStateJob = serviceScope.launch {
            VoiceContinuityBridge.isLiveCallActive.collectLatest { liveActive ->
                if (!isServiceEnabled) return@collectLatest
                if (liveActive) {
                    stopRecognizerImmediately()
                } else {
                    scheduleRestart(delayMs = 450L)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_WAKE_LISTENER -> {
                val hasMic = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasMic) {
                    stopSelfSafely()
                    return START_NOT_STICKY
                }
                isServiceEnabled = true
                if (!enterForeground()) {
                    stopSelfSafely()
                    return START_NOT_STICKY
                }
                acquirePartialWakeLock()
                if (!VoiceContinuityBridge.isLiveCallActive.value) {
                    scheduleRestart(delayMs = 150L)
                } else {
                    stopRecognizerImmediately()
                }
            }

            ACTION_STOP_WAKE_LISTENER -> {
                isServiceEnabled = false
                stopSelfSafely()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isServiceEnabled = false
        mainHandler.removeCallbacks(restartRunnable)
        liveStateJob?.cancel()
        stopRecognizerImmediately()
        releasePartialWakeLock()
        isForegroundStarted = false
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun enterForeground(): Boolean {
        val notification = buildNotification()
        if (!isForegroundStarted) {
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                isForegroundStarted = true
                true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to enter microphone foreground service for wake word", e)
                false
            }
        } else {
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, notification)
            return true
        }
    }

    private fun startRecognitionLoop() {
        if (!isServiceEnabled || VoiceContinuityBridge.isLiveCallActive.value || isListeningActive) {
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            stopSelfSafely()
            return
        }

        stopRecognizerImmediately()
        val recognizer = createBestSpeechRecognizer()
        if (recognizer == null) {
            Log.w(TAG, "SpeechRecognizer is unavailable on this device")
            return
        }
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListeningActive = true
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    isListeningActive = false
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    handleTranscriptBundle(partialResults)
                }

                override fun onResults(results: Bundle?) {
                    isListeningActive = false
                    val handled = handleTranscriptBundle(results)
                    if (!handled && isServiceEnabled && !VoiceContinuityBridge.isLiveCallActive.value) {
                        scheduleRestart(delayMs = 250L)
                    }
                }

                override fun onError(error: Int) {
                    isListeningActive = false
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        stopSelfSafely()
                        return
                    }
                    if (!isServiceEnabled || VoiceContinuityBridge.isLiveCallActive.value) {
                        return
                    }
                    val backoffMs = when (error) {
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 900L
                        SpeechRecognizer.ERROR_CLIENT -> 1_000L
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 1_600L
                        else -> 320L
                    }
                    scheduleRestart(delayMs = backoffMs)
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            }
        )

        val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
        }

        runCatching {
            recognizer.startListening(recognizerIntent)
        }.onFailure { err ->
            Log.w(TAG, "SpeechRecognizer startListening failed", err)
            isListeningActive = false
            scheduleRestart(delayMs = 1_200L)
        }
    }

    private fun handleTranscriptBundle(bundle: Bundle?): Boolean {
        val matches = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        for (candidate in matches) {
            val result = WakePhraseMatcher.match(candidate)
            if (result.matched) {
                triggerWakeActivation(findModeRequested = result.findDeviceIntent)
                return true
            }
        }
        return false
    }

    private fun triggerWakeActivation(findModeRequested: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastTriggerAtMs < WAKE_DEBOUNCE_MS) return
        lastTriggerAtMs = now

        Log.i(TAG, "Wake phrase detected (findModeRequested=$findModeRequested)")
        stopRecognizerImmediately()
        wakeDeviceScreenBriefly()

        VoiceContinuityBridge.setLiveCallActive(true)
        VoiceContinuityBridge.emitWakeActivation(findModeRequested = findModeRequested)

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_WAKE_LAUNCH
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
            putExtra(EXTRA_WAKE_ACTIVATED, true)
            putExtra(EXTRA_AUTO_FIND_MODE, findModeRequested)
        }
        runCatching {
            startActivity(launchIntent)
        }.onFailure { err ->
            Log.w(TAG, "Unable to launch MainActivity on wake phrase", err)
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeDeviceScreenBriefly() {
        runCatching {
            val pm = getSystemService(PowerManager::class.java) ?: return
            if (!pm.isInteractive) {
                val screenLock = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                    "SapnaAI:WakeScreenLock"
                )
                screenLock.acquire(5_000L)
            }
        }
    }

    private fun createBestSpeechRecognizer(): SpeechRecognizer? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        ) {
            return runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(this) }.getOrNull()
        }
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            return runCatching { SpeechRecognizer.createSpeechRecognizer(this) }.getOrNull()
        }
        return null
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun stopRecognizerImmediately() {
        mainHandler.removeCallbacks(restartRunnable)
        isListeningActive = false
        val rec = speechRecognizer
        speechRecognizer = null
        if (rec != null) {
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
    }

    private fun stopSelfSafely() {
        stopRecognizerImmediately()
        releasePartialWakeLock()
        isForegroundStarted = false
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun acquirePartialWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "SapnaAI:WakeWordCpuLock"
            )?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }
    }

    private fun releasePartialWakeLock() {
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
                getString(R.string.wake_notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.wake_notif_channel_desc)
                setShowBadge(false)
            }
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            300,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            301,
            Intent(this, SapnaWakeWordService::class.java).setAction(ACTION_STOP_WAKE_LISTENER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sapna_notification)
            .setContentTitle(getString(R.string.wake_notif_title))
            .setContentText(getString(R.string.wake_notif_body))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.action_stop), stopIntent)
            .build()
    }

    companion object {
        private const val TAG = "SapnaWakeWordService"
        private const val CHANNEL_ID = "sapna_wake_continuity"
        private const val NOTIFICATION_ID = 4043
        private const val WAKE_LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L
        private const val WAKE_DEBOUNCE_MS = 2_500L

        const val ACTION_START_WAKE_LISTENER = "com.example.action.WAKE_START"
        const val ACTION_STOP_WAKE_LISTENER = "com.example.action.WAKE_STOP"
        const val ACTION_WAKE_LAUNCH = "com.example.action.WAKE_LAUNCH"
        const val EXTRA_WAKE_ACTIVATED = "extra_wake_activated"
        const val EXTRA_AUTO_FIND_MODE = "extra_auto_find_mode"

        fun syncEnabled(context: Context, enabled: Boolean) {
            if (enabled) {
                val hasMic = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasMic) return
                val intent = Intent(context, SapnaWakeWordService::class.java)
                    .setAction(ACTION_START_WAKE_LISTENER)
                runCatching {
                    ContextCompat.startForegroundService(context, intent)
                }
            } else {
                val intent = Intent(context, SapnaWakeWordService::class.java)
                    .setAction(ACTION_STOP_WAKE_LISTENER)
                runCatching {
                    context.startService(intent)
                }
            }
        }
    }
}
