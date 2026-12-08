package com.example.control

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.example.model.FindCameraMode
import com.example.model.FlashlightMode
import com.example.service.VoiceContinuityBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Executes voice-triggered Android device actions safely:
 * - Opening installed apps by natural voice name
 * - Find My Device tools (flashlight ON/OFF/BLINK, front/back/both camera vision, loud alert ring)
 * - Quick phone settings & media controls (volume, mute, play/pause/next, Wi-Fi/Bluetooth panels, Home)
 */
class SapnaPhoneControlExecutor(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val onStopScreenShare: () -> Unit,
    private val onStatusNotice: (String) -> Unit,
) {
    data class ActionResult(
        val status: String,
        val detail: String,
    )

    private val _flashlightMode = MutableStateFlow(FlashlightMode.OFF)
    val flashlightMode: StateFlow<FlashlightMode> = _flashlightMode.asStateFlow()

    private val _isFindRinging = MutableStateFlow(false)
    val isFindRinging: StateFlow<Boolean> = _isFindRinging.asStateFlow()

    @Volatile
    private var pendingCameraModeAfterGrant: FindCameraMode? = null

    private var blinkJob: Job? = null
    private var ringTimeoutJob: Job? = null
    private var ringMediaPlayer: MediaPlayer? = null
    private val ringLock = Any()

    private val cameraManager: CameraManager? by lazy {
        appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    }

    private val torchCameraId: String? by lazy {
        findTorchCameraId()
    }

    fun openApp(requestedName: String): ActionResult {
        val raw = requestedName.trim()
        if (raw.isBlank()) {
            return ActionResult("error", "No app name was specified.")
        }
        val queryNorm = normalizeText(raw)
        val resolveInfos = queryLaunchableApps()

        // 1. Exact label match
        val exactMatch = resolveInfos.firstOrNull { info ->
            val label = normalizeText(info.loadLabel(appContext.packageManager)?.toString().orEmpty())
            label == queryNorm
        }
        if (exactMatch != null && launchResolveInfo(exactMatch)) {
            val label = exactMatch.loadLabel(appContext.packageManager)?.toString() ?: raw
            return ActionResult("ok", "Opened $label.")
        }

        // 2. Check common known package aliases first
        val matchedAliases = APP_ALIASES.filter { (keywords, _) ->
            keywords.any { kw -> queryNorm == kw || queryNorm.contains(kw) || kw.contains(queryNorm) }
        }
        for ((_, packages) in matchedAliases) {
            val pkgMatch = resolveInfos.firstOrNull { it.activityInfo.packageName in packages }
            if (pkgMatch != null && launchResolveInfo(pkgMatch)) {
                val label = pkgMatch.loadLabel(appContext.packageManager)?.toString() ?: raw
                return ActionResult("ok", "Opened $label.")
            }
        }

        // 3. Fuzzy label or package substring / token match
        val queryTokens = raw.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 }

        var bestCandidate: ResolveInfo? = null
        var bestScore = 0
        for (info in resolveInfos) {
            if (info.activityInfo.packageName == appContext.packageName && !queryNorm.contains("sapna")) {
                continue
            }
            val labelRaw = info.loadLabel(appContext.packageManager)?.toString().orEmpty()
            val labelNorm = normalizeText(labelRaw)
            val pkgNorm = info.activityInfo.packageName.lowercase()
            var score = 0
            if (labelNorm.contains(queryNorm) || queryNorm.contains(labelNorm)) {
                score += 60
            }
            if (pkgNorm.contains(queryNorm)) {
                score += 45
            }
            for (token in queryTokens) {
                if (labelRaw.lowercase().contains(token)) score += 25
                if (pkgNorm.contains(token)) score += 15
            }
            if (score > bestScore) {
                bestScore = score
                bestCandidate = info
            }
        }

        if (bestCandidate != null && bestScore >= 25 && launchResolveInfo(bestCandidate)) {
            val label = bestCandidate.loadLabel(appContext.packageManager)?.toString() ?: raw
            return ActionResult("ok", "Opened $label.")
        }

        // 4. Fallback system intents for built-in phone utilities
        if (tryLaunchSystemUtilityFallback(queryNorm)) {
            return ActionResult("ok", "Opened $raw.")
        }

        return ActionResult("not_found", "I couldn't find an installed app matching '$raw'.")
    }

    fun controlFlashlight(modeStr: String, durationSeconds: Int? = null): ActionResult {
        val norm = modeStr.trim().lowercase()
        val targetMode = when {
            norm == "on" || norm == "start" || norm == "torch" -> FlashlightMode.ON
            norm == "blink" || norm == "flash" || norm == "strobe" || norm == "pulse" -> FlashlightMode.BLINK
            norm == "off" || norm == "stop" -> FlashlightMode.OFF
            else -> FlashlightMode.ON
        }

        blinkJob?.cancel()
        blinkJob = null

        return when (targetMode) {
            FlashlightMode.OFF -> {
                _flashlightMode.value = FlashlightMode.OFF
                applyTorchHardware(false)
                ActionResult("ok", "Flashlight turned off.")
            }

            FlashlightMode.ON -> {
                _flashlightMode.value = FlashlightMode.ON
                val ok = applyTorchHardware(true)
                if (!ok) {
                    _flashlightMode.value = FlashlightMode.OFF
                    return ActionResult("unavailable", "Device flashlight is unavailable right now.")
                }
                if (durationSeconds != null && durationSeconds > 0) {
                    val ms = durationSeconds.coerceIn(2, 180) * 1000L
                    blinkJob = scope.launch {
                        delay(ms)
                        _flashlightMode.value = FlashlightMode.OFF
                        applyTorchHardware(false)
                    }
                }
                ActionResult("ok", "Flashlight turned on.")
            }

            FlashlightMode.BLINK -> {
                if (torchCameraId == null && !SapnaCameraCoordinator.isBackCameraBound()) {
                    return ActionResult("unavailable", "Device flashlight is unavailable right now.")
                }
                _flashlightMode.value = FlashlightMode.BLINK
                val totalMs = (durationSeconds ?: DEFAULT_BLINK_SECONDS).coerceIn(3, 120) * 1000L
                blinkJob = scope.launch {
                    val startMs = System.currentTimeMillis()
                    var onState = true
                    try {
                        while (isActive &&
                            _flashlightMode.value == FlashlightMode.BLINK &&
                            (System.currentTimeMillis() - startMs) < totalMs
                        ) {
                            applyTorchHardware(onState)
                            onState = !onState
                            delay(BLINK_INTERVAL_MS)
                        }
                    } finally {
                        applyTorchHardware(false)
                        if (_flashlightMode.value == FlashlightMode.BLINK) {
                            _flashlightMode.value = FlashlightMode.OFF
                        }
                    }
                }
                ActionResult("ok", "Flashlight is blinking to help find your phone.")
            }
        }
    }

    fun findMyPhone(actionStr: String): ActionResult {
        val norm = actionStr.trim().lowercase()
        val shouldStop = norm == "stop" || norm == "off" || norm == "cancel" || norm == "end"
        if (shouldStop) {
            stopAllFindTools()
            return ActionResult("ok", "Stopped Find Mode (flashlight, cameras, and alert chime turned off).")
        }

        val flashResult = controlFlashlight("blink", durationSeconds = 45)
        val cameraResult = controlFindCamera("both")
        val ringResult = findPhoneRing("start", durationSeconds = 20)

        val summary = buildList {
            if (flashResult.status == "ok") add("flashlight blinking")
            if (cameraResult.status == "ok") {
                add("front & back cameras scanning live")
            } else if (cameraResult.status == "permission_needed") {
                add("requested camera access so both sides can be scanned")
            }
            if (ringResult.status == "ok") add("rhythmic alert chime playing between voice replies")
        }.joinToString(", ")

        val detail = if (summary.isNotBlank()) {
            "Automatic Find Mode active: $summary."
        } else {
            "Find Mode started, though hardware sensors could not activate."
        }
        return ActionResult("ok", detail)
    }

    fun controlFindCamera(modeStr: String): ActionResult {
        val norm = modeStr.trim().lowercase()
        val targetMode = when (norm) {
            "back", "rear" -> FindCameraMode.BACK
            "front", "selfie" -> FindCameraMode.FRONT
            "both", "all", "cycle", "front_back", "front_and_back" -> FindCameraMode.BOTH_CYCLE
            "off", "stop", "close" -> FindCameraMode.OFF
            else -> FindCameraMode.BOTH_CYCLE
        }

        if (targetMode == FindCameraMode.OFF) {
            pendingCameraModeAfterGrant = null
            SapnaCameraCoordinator.setMode(FindCameraMode.OFF)
            SapnaCameraCoordinator.unbind()
            return ActionResult("ok", "Find-device camera stopped.")
        }

        val hasCamera = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasCamera) {
            pendingCameraModeAfterGrant = targetMode
            VoiceContinuityBridge.requestCameraPermission()
            onStatusNotice("Allow Camera permission so Sapna can see front & back sides.")
            return ActionResult(
                status = "permission_needed",
                detail = "Asked the user to allow Camera permission so Sapna can inspect the ${targetMode.label}.",
            )
        }

        pendingCameraModeAfterGrant = null
        SapnaCameraCoordinator.setMode(targetMode)
        return ActionResult("ok", "Camera vision active (${targetMode.label}).")
    }

    fun onCameraPermissionResult(granted: Boolean) {
        val pending = pendingCameraModeAfterGrant
        pendingCameraModeAfterGrant = null
        if (granted) {
            if (pending != null) {
                SapnaCameraCoordinator.setMode(pending)
            }
        } else {
            onStatusNotice("Camera permission was denied; flashlight and alert ring are still available.")
        }
    }

    fun findPhoneRing(actionStr: String, durationSeconds: Int? = null): ActionResult {
        val norm = actionStr.trim().lowercase()
        val shouldStop = norm == "stop" || norm == "off" || norm == "quiet" || norm == "silence"
        if (shouldStop) {
            stopFindRing()
            return ActionResult("ok", "Find-phone ring stopped.")
        }

        stopFindRing()
        val ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: return ActionResult("unavailable", "No ringtone sound available on this device.")

        val started = runCatching {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(appContext, ringUri)
                isLooping = true
                prepare()
                start()
            }
            synchronized(ringLock) {
                ringMediaPlayer = player
            }
        }.isSuccess

        if (!started) {
            return ActionResult("error", "Unable to play alert sound.")
        }

        _isFindRinging.value = true
        val totalCycles = ((durationSeconds ?: DEFAULT_RING_SECONDS) / 6).coerceIn(1, 8)
        ringTimeoutJob = scope.launch {
            try {
                for (cycle in 0 until totalCycles) {
                    if (!isActive || !_isFindRinging.value) break
                    // Play a clear ~2.2s alert pulse, then pause ~3.6s so Sapna's spoken guidance is crisp.
                    runCatching {
                        synchronized(ringLock) {
                            ringMediaPlayer?.takeIf { !it.isPlaying }?.start()
                        }
                    }
                    delay(RING_PULSE_MS)
                    if (!isActive || !_isFindRinging.value) break
                    runCatching {
                        synchronized(ringLock) {
                            ringMediaPlayer?.takeIf { it.isPlaying }?.pause()
                        }
                    }
                    if (cycle < totalCycles - 1) {
                        delay(RING_QUIET_GAP_MS)
                    }
                }
            } finally {
                stopFindRing()
            }
        }
        return ActionResult("ok", "Playing rhythmic find chime between spoken guidance.")
    }

    fun stopFindRing() {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = null
        synchronized(ringLock) {
            runCatching { ringMediaPlayer?.stop() }
            runCatching { ringMediaPlayer?.release() }
            ringMediaPlayer = null
        }
        _isFindRinging.value = false
    }

    fun controlPhoneSetting(actionStr: String): ActionResult {
        val norm = actionStr.trim().lowercase()
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        return when (norm) {
            "volume_up", "increase_volume" -> {
                audioManager?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_RAISE,
                    AudioManager.FLAG_SHOW_UI,
                )
                ActionResult("ok", "Raised media volume.")
            }

            "volume_down", "decrease_volume" -> {
                audioManager?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI,
                )
                ActionResult("ok", "Lowered media volume.")
            }

            "mute_media", "mute_volume" -> {
                audioManager?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_MUTE,
                    AudioManager.FLAG_SHOW_UI,
                )
                ActionResult("ok", "Muted media audio.")
            }

            "unmute_media", "unmute_volume" -> {
                audioManager?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    AudioManager.ADJUST_UNMUTE,
                    AudioManager.FLAG_SHOW_UI,
                )
                ActionResult("ok", "Unmuted media audio.")
            }

            "max_ring_volume", "max_volume" -> {
                if (audioManager != null) {
                    runCatching {
                        val maxAlarm = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxAlarm, 0)
                    }
                    runCatching {
                        val maxMusic = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxMusic, 0)
                    }
                }
                ActionResult("ok", "Increased alarm and media volume to maximum.")
            }

            "media_play_pause", "play_pause", "pause_media", "play_media" -> {
                dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                ActionResult("ok", "Toggled media playback.")
            }

            "media_next", "next_track" -> {
                dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_NEXT)
                ActionResult("ok", "Skipped to next track.")
            }

            "media_previous", "previous_track" -> {
                dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                ActionResult("ok", "Went back to previous track.")
            }

            "wifi_panel", "wifi" -> {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_WIFI)
                } else {
                    Intent(Settings.ACTION_WIFI_SETTINGS)
                }
                startActivitySafe(intent)
                ActionResult("ok", "Opened Wi-Fi controls.")
            }

            "bluetooth_panel", "bluetooth" -> {
                startActivitySafe(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                ActionResult("ok", "Opened Bluetooth settings.")
            }

            "volume_panel" -> {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_VOLUME)
                } else {
                    Intent(Settings.ACTION_SOUND_SETTINGS)
                }
                startActivitySafe(intent)
                ActionResult("ok", "Opened volume panel.")
            }

            "settings", "device_settings" -> {
                startActivitySafe(Intent(Settings.ACTION_SETTINGS))
                ActionResult("ok", "Opened Android Settings.")
            }

            "go_home", "home" -> {
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivitySafe(homeIntent)
                ActionResult("ok", "Went to the Home screen.")
            }

            "stop_screen_share" -> {
                onStopScreenShare()
                ActionResult("ok", "Stopped screen sharing.")
            }

            "stop_all_find" -> {
                stopAllFindTools()
                ActionResult("ok", "Stopped flashlight, find camera, and ring alert.")
            }

            else -> ActionResult("unsupported", "Phone setting action '$actionStr' is not supported.")
        }
    }

    fun stopAllFindTools() {
        blinkJob?.cancel()
        blinkJob = null
        _flashlightMode.value = FlashlightMode.OFF
        applyTorchHardware(false)
        pendingCameraModeAfterGrant = null
        SapnaCameraCoordinator.setMode(FindCameraMode.OFF)
        SapnaCameraCoordinator.unbind()
        stopFindRing()
    }

    fun release() {
        stopAllFindTools()
    }

    private fun applyTorchHardware(on: Boolean): Boolean {
        SapnaCameraCoordinator.setDesiredTorchState(on)
        if (SapnaCameraCoordinator.isBackCameraBound()) {
            return true
        }
        val camId = torchCameraId ?: return false
        return runCatching {
            cameraManager?.setTorchMode(camId, on)
            true
        }.getOrElse { err ->
            Log.w(TAG, "setTorchMode($on) failed", err)
            false
        }
    }

    private fun findTorchCameraId(): String? {
        val manager = cameraManager ?: return null
        val ids = runCatching { manager.cameraIdList }.getOrNull() ?: return null
        var fallbackId: String? = null
        for (id in ids) {
            val chars = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            if (!hasFlash) continue
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                return id
            }
            if (fallbackId == null) {
                fallbackId = id
            }
        }
        return fallbackId
    }

    private fun queryLaunchableApps(): List<ResolveInfo> {
        val pm = appContext.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        }.getOrDefault(emptyList())
    }

    private fun launchResolveInfo(info: ResolveInfo): Boolean {
        val pm = appContext.packageManager
        val pkg = info.activityInfo.packageName
        val launchIntent = pm.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setClassName(pkg, info.activityInfo.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        return startActivitySafe(launchIntent)
    }

    private fun tryLaunchSystemUtilityFallback(queryNorm: String): Boolean {
        val intent = when {
            queryNorm in listOf("settings", "setting") -> Intent(Settings.ACTION_SETTINGS)
            queryNorm in listOf("camera", "photo") -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            queryNorm in listOf("phone", "dialer", "call") -> Intent(Intent.ACTION_DIAL)
            queryNorm in listOf("clock", "alarm", "timer") -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
            queryNorm in listOf("calculator", "calc") -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)
            queryNorm in listOf("messages", "sms", "message") -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
            queryNorm in listOf("browser", "internet") -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
            queryNorm in listOf("music") -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)
            queryNorm in listOf("gallery", "photos") -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY)
            else -> null
        } ?: return false
        return startActivitySafe(intent)
    }

    private fun startActivitySafe(intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            appContext.startActivity(intent)
            true
        }.getOrElse { err ->
            Log.w(TAG, "Unable to start activity $intent", err)
            false
        }
    }

    private fun dispatchMediaKey(audioManager: AudioManager?, keyCode: Int) {
        audioManager ?: return
        runCatching {
            audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    private fun normalizeText(input: String): String {
        return input.lowercase().replace(Regex("[^a-z0-9]"), "")
    }

    companion object {
        private const val TAG = "SapnaPhoneControl"
        private const val BLINK_INTERVAL_MS = 320L
        private const val DEFAULT_BLINK_SECONDS = 45
        private const val DEFAULT_RING_SECONDS = 20
        private const val RING_PULSE_MS = 2_200L
        private const val RING_QUIET_GAP_MS = 3_600L

        private val APP_ALIASES: List<Pair<List<String>, List<String>>> = listOf(
            listOf("whatsapp", "watsapp") to listOf("com.whatsapp", "com.whatsapp.w4b"),
            listOf("youtube", "utube") to listOf("com.google.android.youtube"),
            listOf("chrome", "browser") to listOf("com.android.chrome"),
            listOf("instagram", "insta") to listOf("com.instagram.android"),
            listOf("maps", "googlemaps", "navigation") to listOf("com.google.android.apps.maps"),
            listOf("gmail", "email", "mail") to listOf("com.google.android.gm"),
            listOf("spotify") to listOf("com.spotify.music"),
            listOf("playstore", "googleplay") to listOf("com.android.vending"),
            listOf("photos", "googlephotos") to listOf("com.google.android.apps.photos"),
            listOf("files", "filemanager") to listOf("com.google.android.apps.nbu.files", "com.google.android.documentsui"),
            listOf("telegram") to listOf("org.telegram.messenger"),
            listOf("snapchat", "snap") to listOf("com.snapchat.android"),
            listOf("facebook", "fb") to listOf("com.facebook.katana"),
            listOf("phone", "dialer") to listOf("com.google.android.dialer", "com.samsung.android.dialer", "com.android.dialer"),
            listOf("messages", "sms") to listOf("com.google.android.apps.messaging", "com.samsung.android.messaging"),
            listOf("calculator", "calc") to listOf("com.google.android.calculator", "com.sec.android.app.popupcalculator", "com.android.calculator2"),
            listOf("clock", "alarm") to listOf("com.google.android.deskclock", "com.sec.android.app.clockpackage"),
            listOf("settings", "setting") to listOf("com.android.settings"),
        )
    }
}
