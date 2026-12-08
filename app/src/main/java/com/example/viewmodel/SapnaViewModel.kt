package com.example.viewmodel

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.control.SapnaCameraCoordinator
import com.example.control.SapnaPhoneControlExecutor
import com.example.data.BrainMemoryMerger
import com.example.data.CustomPhotoStorage
import com.example.data.SessionPreferencesRepository
import com.example.live.SapnaLiveSessionManager
import com.example.model.FindCameraMode
import com.example.model.FlashlightMode
import com.example.model.LanguagePreference
import com.example.model.SapnaMood
import com.example.model.SapnaPreferences
import com.example.model.SapnaThemeStyle
import com.example.model.SapnaUiLayout
import com.example.model.SapnaVoiceTone
import com.example.model.ScreenShareState
import com.example.model.TaskContinuityState
import com.example.model.VoiceOrbState
import com.example.screen.ScreenCaptureCoordinator
import com.example.service.FloatingOverlaySnapshot
import com.example.service.SapnaFloatingOverlayService
import com.example.service.SapnaScreenShareService
import com.example.service.SapnaVoiceContinuityService
import com.example.service.SapnaWakeWordService
import com.example.service.VoiceContinuityBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SapnaViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val prefsRepo = SessionPreferencesRepository(appContext)

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _isAppLocked = MutableStateFlow(false)
    val isAppLocked: StateFlow<Boolean> = _isAppLocked.asStateFlow()

    private val _lockError = MutableStateFlow<String?>(null)
    val lockError: StateFlow<String?> = _lockError.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(true)
    private val _explicitBackgroundBubbleRequested = MutableStateFlow(false)

    @Volatile
    private var pendingWakeEnableAfterMicGrant: Boolean = false

    @Volatile
    private var lastWakeHandleAtMs: Long = 0L

    private val brainWriteLock = Any()

    @Volatile
    private var latestBrainDetailsCache: String = ""

    val preferences: StateFlow<SapnaPreferences> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SapnaPreferences(),
    )

    val taskContinuity: StateFlow<TaskContinuityState> = prefsRepo.taskContinuityFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TaskContinuityState(),
    )

    val screenShareState: StateFlow<ScreenShareState> = ScreenCaptureCoordinator.screenShareState
    val screenPreviewBitmap = ScreenCaptureCoordinator.latestPreviewBitmap
    val screenStatusNote = ScreenCaptureCoordinator.statusNote

    private val phoneControlExecutor = SapnaPhoneControlExecutor(
        appContext = appContext,
        scope = viewModelScope,
        onStopScreenShare = { stopScreenShare() },
        onStatusNotice = { notice -> _bannerMessage.value = notice },
    )

    val cameraMode: StateFlow<FindCameraMode> = SapnaCameraCoordinator.cameraMode
    val activeCameraSide: StateFlow<String> = SapnaCameraCoordinator.activeSideLabel
    val cameraPreviewBitmap = SapnaCameraCoordinator.previewBitmap
    val flashlightMode: StateFlow<FlashlightMode> = phoneControlExecutor.flashlightMode
    val isFindRinging: StateFlow<Boolean> = phoneControlExecutor.isFindRinging
    val cameraPermissionRequests: SharedFlow<Unit> = VoiceContinuityBridge.cameraPermissionRequests

    private val liveManager: SapnaLiveSessionManager = SapnaLiveSessionManager(
        appContext = appContext,
        scope = viewModelScope,
        phoneControlExecutor = phoneControlExecutor,
        onLearnToBrain = { note, action -> learnToBrainFromVoice(note, action) },
        onTaskUpdated = { summary ->
            viewModelScope.launch {
                prefsRepo.saveTaskContinuity(summary)
            }
        },
        onError = { errorMsg ->
            _bannerMessage.value = errorMsg
        },
    )

    val orbState: StateFlow<VoiceOrbState> = liveManager.orbState
    val mood: StateFlow<SapnaMood> = liveManager.mood
    val micLevel: StateFlow<Float> = liveManager.micLevel
    val speakerLevel: StateFlow<Float> = liveManager.speakerLevel
    val isMicPaused: StateFlow<Boolean> = liveManager.isMicPausedState

    init {
        VoiceContinuityBridge.registerHandlers(
            onToggleMic = { toggleMicFromContinuity() },
            onStopVoice = { endVoiceSession() },
            onStopScreenShare = { stopScreenShare() },
        )
        viewModelScope.launch {
            val initialPrefs = prefsRepo.preferencesFlow.first()
            if (initialPrefs.appLockEnabled) {
                _isAppLocked.value = true
            }
        }
        viewModelScope.launch {
            preferences.collect { prefs ->
                synchronized(brainWriteLock) {
                    latestBrainDetailsCache = prefs.customBrainDetails
                }
                liveManager.setSpeakerMuted(prefs.speakerMuted)
                liveManager.updateVoiceTone(prefs.voiceTone)
                liveManager.updateLanguagePref(prefs.languagePreference)
                liveManager.updateAutoLearnBrain(prefs.autoLearnBrain)
            }
        }
        viewModelScope.launch {
            preferences
                .map { it.wakeWordEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    SapnaWakeWordService.syncEnabled(appContext, enabled)
                }
        }
        viewModelScope.launch {
            orbState.collect { state ->
                val isLive = state != VoiceOrbState.IDLE
                VoiceContinuityBridge.setLiveCallActive(isLive)
                SapnaVoiceContinuityService.syncActive(
                    context = appContext,
                    active = isLive,
                    isMicPaused = state == VoiceOrbState.PAUSED,
                )
            }
        }
        viewModelScope.launch {
            VoiceContinuityBridge.wakeActivationEvents.collect { event ->
                handleWakeActivation(findMode = event.findModeRequested)
            }
        }
        viewModelScope.launch {
            val voiceVisualFlow = combine(
                orbState,
                mood,
                micLevel,
                speakerLevel,
            ) { orb, currentMood, mic, speaker ->
                FloatingOverlaySnapshot(
                    orbState = orb,
                    mood = currentMood,
                    micLevel = mic,
                    speakerLevel = speaker,
                )
            }
            combine(
                voiceVisualFlow,
                screenShareState,
                preferences.map { it.customUiPhotoPath }.distinctUntilChanged(),
            ) { voiceVisual, share, photoPath ->
                voiceVisual.copy(
                    screenShareState = share,
                    customUiPhotoPath = photoPath,
                )
            }.collect { snapshot ->
                VoiceContinuityBridge.updateSnapshot(snapshot)
            }
        }
        viewModelScope.launch {
            combine(
                _isAppInForeground,
                _isAppLocked,
                orbState,
                screenShareState,
                _explicitBackgroundBubbleRequested,
            ) { inForeground, locked, orb, share, explicitBg ->
                !inForeground && !locked && (orb != VoiceOrbState.IDLE || share != ScreenShareState.OFF || explicitBg)
            }.distinctUntilChanged().collect { shouldShowOverlay ->
                SapnaFloatingOverlayService.setVisible(appContext, shouldShowOverlay)
            }
        }
    }

    fun isDeviceCredentialSupported(): Boolean {
        val keyguard = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return keyguard?.isDeviceSecure == true
    }

    fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun onOrbTapped(requestMicPermission: () -> Unit) {
        _bannerMessage.value = null
        when (orbState.value) {
            VoiceOrbState.IDLE -> {
                if (hasMicPermission()) {
                    startLiveVoice()
                } else {
                    requestMicPermission()
                }
            }

            VoiceOrbState.LISTENING, VoiceOrbState.SPEAKING -> {
                liveManager.pauseMic()
            }

            VoiceOrbState.PAUSED -> {
                liveManager.resumeMic()
            }

            VoiceOrbState.CONNECTING -> {
                liveManager.stopConversation()
            }
        }
    }

    fun onWakeActivatedFromIntent(findMode: Boolean) {
        handleWakeActivation(findMode = findMode)
    }

    private fun handleWakeActivation(findMode: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastWakeHandleAtMs < WAKE_HANDOFF_DEBOUNCE_MS) {
            return
        }
        lastWakeHandleAtMs = now

        if (!hasMicPermission()) {
            _bannerMessage.value = "Grant microphone access so 'Sapna activate' can start voice."
            return
        }

        if (findMode) {
            phoneControlExecutor.findMyPhone("start")
            startLiveVoice(
                wakeGreetingPrompt = "The user just called 'Sapna find' to locate their misplaced mobile. Automatic Find Mode is active (blinking flashlight, alternating front and back cameras, and rhythmic chimes). Speak one warm, reassuring line right now confirming you're helping them find the phone, and describe whatever you see in the live camera frames."
            )
        } else {
            startLiveVoice(
                wakeGreetingPrompt = "The user just woke you hands-free by saying 'Sapna activate'. Say one super short, warm greeting aloud confirming you are awake and listening, then wait quietly."
            )
        }
    }

    fun endVoiceSession() {
        liveManager.stopConversation()
    }

    fun onAppForegroundChanged(inForeground: Boolean) {
        _isAppInForeground.value = inForeground
        if (inForeground) {
            _explicitBackgroundBubbleRequested.value = false
        }
    }

    fun minimizeToBackgroundOverlay(activity: Activity?): Boolean {
        if (!Settings.canDrawOverlays(appContext)) {
            return false
        }
        _explicitBackgroundBubbleRequested.value = true
        SapnaFloatingOverlayService.setVisible(appContext, true)
        activity?.moveTaskToBack(true)
        return true
    }

    private fun toggleMicFromContinuity() {
        when (orbState.value) {
            VoiceOrbState.IDLE -> {
                if (hasMicPermission()) {
                    startLiveVoice()
                }
            }
            VoiceOrbState.LISTENING, VoiceOrbState.SPEAKING -> liveManager.pauseMic()
            VoiceOrbState.PAUSED -> liveManager.resumeMic()
            VoiceOrbState.CONNECTING -> liveManager.stopConversation()
        }
    }

    fun onMicPermissionResult(granted: Boolean) {
        val shouldEnableWake = pendingWakeEnableAfterMicGrant
        pendingWakeEnableAfterMicGrant = false
        if (granted) {
            _bannerMessage.value = null
            if (shouldEnableWake) {
                viewModelScope.launch { prefsRepo.setWakeWordEnabled(true) }
            }
            if (shouldEnableWake || preferences.value.wakeWordEnabled) {
                SapnaWakeWordService.syncEnabled(appContext, true)
            }
            if (!shouldEnableWake) {
                startLiveVoice()
            }
        } else {
            _bannerMessage.value =
                "Microphone access is needed for live voice conversation and 'Sapna activate'."
        }
    }

    fun onVoicePermissionsResult(permissions: Map<String, Boolean>) {
        val micGranted = permissions[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission()
        onMicPermissionResult(micGranted)
    }

    fun onCameraPermissionResult(granted: Boolean) {
        phoneControlExecutor.onCameraPermissionResult(granted)
    }

    fun setWakeWordEnabled(enabled: Boolean, requestMicPermission: () -> Unit) {
        if (enabled && !hasMicPermission()) {
            pendingWakeEnableAfterMicGrant = true
            requestMicPermission()
            return
        }
        pendingWakeEnableAfterMicGrant = false
        viewModelScope.launch {
            prefsRepo.setWakeWordEnabled(enabled)
        }
        SapnaWakeWordService.syncEnabled(appContext, enabled)
    }

    fun toggleBlinkFlashlight() {
        val next = if (flashlightMode.value == FlashlightMode.OFF) "blink" else "off"
        phoneControlExecutor.controlFlashlight(next, durationSeconds = 30)
    }

    fun toggleFindCameraMode(modeStr: String) {
        val current = cameraMode.value
        val target = when (modeStr.lowercase()) {
            "both" -> if (current == FindCameraMode.BOTH_CYCLE) "off" else "both"
            "back" -> if (current == FindCameraMode.BACK) "off" else "back"
            "front" -> if (current == FindCameraMode.FRONT) "off" else "front"
            else -> "off"
        }
        phoneControlExecutor.controlFindCamera(target)
    }

    fun toggleFindRing() {
        val next = if (isFindRinging.value) "stop" else "start"
        phoneControlExecutor.findPhoneRing(next, durationSeconds = 20)
    }

    fun stopAllFindTools() {
        phoneControlExecutor.stopAllFindTools()
    }

    private fun startLiveVoice(wakeGreetingPrompt: String? = null) {
        val prefs = preferences.value
        liveManager.startConversation(
            voiceTone = prefs.voiceTone,
            languagePref = prefs.languagePreference,
            savedTask = taskContinuity.value.currentTask,
            customBrainDetails = prefs.customBrainDetails,
            autoLearnBrain = prefs.autoLearnBrain,
            speakerMuted = prefs.speakerMuted,
            wakeGreetingPrompt = wakeGreetingPrompt,
        )
    }

    private fun learnToBrainFromVoice(
        note: String,
        action: String,
    ): SapnaPhoneControlExecutor.ActionResult {
        val updated = synchronized(brainWriteLock) {
            val base = latestBrainDetailsCache.ifBlank { preferences.value.customBrainDetails }
            val merged = BrainMemoryMerger.apply(base, note, action)
            latestBrainDetailsCache = merged
            merged
        }
        liveManager.syncBrainDetailsInMemory(updated)
        viewModelScope.launch {
            prefsRepo.setCustomBrainDetails(updated)
        }
        return when (action.trim().lowercase()) {
            "clear_all", "clear" ->
                SapnaPhoneControlExecutor.ActionResult("ok", "Cleared Sapna's Brain memory.")
            "remove", "forget", "delete" ->
                SapnaPhoneControlExecutor.ActionResult("ok", "Removed '$note' from Sapna's Brain.")
            else ->
                SapnaPhoneControlExecutor.ActionResult("ok", "Saved to Sapna's Brain: $note")
        }
    }

    fun onScreenSharePermissionResult(resultCode: Int, data: Intent?) {
        if (data != null) {
            ScreenCaptureCoordinator.clearStatusNote()
            SapnaScreenShareService.start(appContext, resultCode, data)
            if (orbState.value == VoiceOrbState.IDLE && hasMicPermission()) {
                startLiveVoice()
            }
        } else {
            _bannerMessage.value =
                "Screen share permission wasn't granted. Sapna can still talk with you anytime."
        }
    }

    fun pauseScreenShare() {
        SapnaScreenShareService.pause(appContext)
    }

    fun resumeScreenShare() {
        SapnaScreenShareService.resume(appContext)
    }

    fun stopScreenShare() {
        SapnaScreenShareService.stop(appContext)
    }

    fun toggleSpeakerMuted() {
        viewModelScope.launch {
            prefsRepo.setSpeakerMuted(!preferences.value.speakerMuted)
        }
    }

    fun setLanguagePreference(pref: LanguagePreference) {
        viewModelScope.launch { prefsRepo.setLanguagePreference(pref) }
    }

    fun setVoiceTone(tone: SapnaVoiceTone) {
        viewModelScope.launch { prefsRepo.setVoiceTone(tone) }
    }

    fun setUiLayout(layout: SapnaUiLayout) {
        viewModelScope.launch { prefsRepo.setUiLayout(layout) }
    }

    fun setThemeStyle(style: SapnaThemeStyle) {
        viewModelScope.launch { prefsRepo.setThemeStyle(style) }
    }

    fun saveCustomBrainDetails(details: String) {
        synchronized(brainWriteLock) {
            latestBrainDetailsCache = details.trim()
        }
        viewModelScope.launch {
            prefsRepo.setCustomBrainDetails(details)
            liveManager.updateCustomBrainDetails(details)
        }
    }

    fun setAutoLearnBrain(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAutoLearnBrain(enabled)
        }
    }

    fun updateCustomUiPhoto(uri: Uri) {
        viewModelScope.launch {
            val prevPath = preferences.value.customUiPhotoPath
            val savedPath = CustomPhotoStorage.savePhotoFromUri(
                context = appContext,
                uri = uri,
                prefix = "ui_photo",
                maxDimensionPx = 1024,
                previousPath = prevPath,
            )
            if (savedPath != null) {
                prefsRepo.setCustomUiPhotoPath(savedPath)
            } else {
                _bannerMessage.value = "Could not load the selected UI photo. Please try another image."
            }
        }
    }

    fun resetCustomUiPhoto() {
        viewModelScope.launch {
            val prevPath = preferences.value.customUiPhotoPath
            prefsRepo.setCustomUiPhotoPath("")
            CustomPhotoStorage.deletePhotoFile(appContext, prevPath)
        }
    }

    fun updateCustomBackgroundPhoto(uri: Uri) {
        viewModelScope.launch {
            val prevPath = preferences.value.customBackgroundPhotoPath
            val savedPath = CustomPhotoStorage.savePhotoFromUri(
                context = appContext,
                uri = uri,
                prefix = "bg_photo",
                maxDimensionPx = 1920,
                previousPath = prevPath,
            )
            if (savedPath != null) {
                prefsRepo.setCustomBackgroundPhotoPath(savedPath)
            } else {
                _bannerMessage.value = "Could not load the selected background photo. Please try another image."
            }
        }
    }

    fun resetCustomBackgroundPhoto() {
        viewModelScope.launch {
            val prevPath = preferences.value.customBackgroundPhotoPath
            prefsRepo.setCustomBackgroundPhotoPath("")
            CustomPhotoStorage.deletePhotoFile(appContext, prevPath)
        }
    }

    fun resetAllCustomPhotos() {
        viewModelScope.launch {
            val uiPath = preferences.value.customUiPhotoPath
            val bgPath = preferences.value.customBackgroundPhotoPath
            prefsRepo.clearCustomPhotos()
            CustomPhotoStorage.deletePhotoFile(appContext, uiPath)
            CustomPhotoStorage.deletePhotoFile(appContext, bgPath)
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAppLockEnabled(enabled)
        }
    }

    fun saveFallbackPinAndEnableLock(pin: String, enableLock: Boolean) {
        viewModelScope.launch {
            prefsRepo.setFallbackPin(pin)
            if (enableLock) {
                prefsRepo.setAppLockEnabled(true)
            }
        }
    }

    fun lockNow() {
        if (orbState.value == VoiceOrbState.LISTENING || orbState.value == VoiceOrbState.SPEAKING) {
            liveManager.pauseMic()
        }
        _lockError.value = null
        viewModelScope.launch {
            if (!preferences.value.appLockEnabled) {
                prefsRepo.setAppLockEnabled(true)
            }
            _isAppLocked.value = true
        }
    }

    fun onDeviceCredentialUnlockResult(succeeded: Boolean) {
        if (succeeded) {
            _lockError.value = null
            _isAppLocked.value = false
        } else {
            _lockError.value = "Device verification was cancelled. Try again or use your Sapna PIN."
        }
    }

    fun unlockWithFallbackPin(pin: String): Boolean {
        val storedHash = preferences.value.fallbackPinHash
        return if (storedHash.isBlank()) {
            if (pin.trim().length >= 4) {
                viewModelScope.launch { prefsRepo.setFallbackPin(pin) }
                _lockError.value = null
                _isAppLocked.value = false
                true
            } else {
                _lockError.value = "Enter at least 4 digits."
                false
            }
        } else if (prefsRepo.verifyFallbackPin(pin, storedHash)) {
            _lockError.value = null
            _isAppLocked.value = false
            true
        } else {
            _lockError.value = "Incorrect PIN. Please try again."
            false
        }
    }

    fun clearLockError() {
        _lockError.value = null
    }

    fun clearSessionAndTask() {
        liveManager.stopConversation()
        viewModelScope.launch {
            prefsRepo.clearTaskContinuity()
        }
    }

    fun dismissBanner() {
        _bannerMessage.value = null
        ScreenCaptureCoordinator.clearStatusNote()
    }

    override fun onCleared() {
        VoiceContinuityBridge.clearHandlers()
        VoiceContinuityBridge.setLiveCallActive(false)
        SapnaFloatingOverlayService.setVisible(appContext, false)
        SapnaVoiceContinuityService.syncActive(
            context = appContext,
            active = false,
            isMicPaused = false,
        )
        phoneControlExecutor.release()
        liveManager.release()
        super.onCleared()
    }

    companion object {
        private const val WAKE_HANDOFF_DEBOUNCE_MS = 2_000L
    }
}
