package com.example.service

import com.example.model.SapnaMood
import com.example.model.ScreenShareState
import com.example.model.VoiceOrbState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class FloatingOverlaySnapshot(
    val orbState: VoiceOrbState = VoiceOrbState.IDLE,
    val mood: SapnaMood = SapnaMood.WARM,
    val micLevel: Float = 0f,
    val speakerLevel: Float = 0f,
    val screenShareState: ScreenShareState = ScreenShareState.OFF,
    val customUiPhotoPath: String = "",
)

data class WakeActivationEvent(
    val findModeRequested: Boolean,
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Lightweight bridge allowing foreground service notifications, background wake-word listening,
 * and the floating mini-logo overlay to coordinate cleanly with SapnaViewModel.
 */
object VoiceContinuityBridge {

    private val _overlaySnapshot = MutableStateFlow(FloatingOverlaySnapshot())
    val overlaySnapshot: StateFlow<FloatingOverlaySnapshot> = _overlaySnapshot.asStateFlow()

    private val _isLiveCallActive = MutableStateFlow(false)
    val isLiveCallActive: StateFlow<Boolean> = _isLiveCallActive.asStateFlow()

    private val _wakeActivationEvents = MutableSharedFlow<WakeActivationEvent>(extraBufferCapacity = 4)
    val wakeActivationEvents: SharedFlow<WakeActivationEvent> = _wakeActivationEvents.asSharedFlow()

    private val _cameraPermissionRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val cameraPermissionRequests: SharedFlow<Unit> = _cameraPermissionRequests.asSharedFlow()

    @Volatile
    private var toggleMicAction: (() -> Unit)? = null

    @Volatile
    private var stopVoiceAction: (() -> Unit)? = null

    @Volatile
    private var stopScreenShareAction: (() -> Unit)? = null

    fun registerHandlers(
        onToggleMic: () -> Unit,
        onStopVoice: () -> Unit,
        onStopScreenShare: () -> Unit,
    ) {
        toggleMicAction = onToggleMic
        stopVoiceAction = onStopVoice
        stopScreenShareAction = onStopScreenShare
    }

    fun clearHandlers() {
        toggleMicAction = null
        stopVoiceAction = null
        stopScreenShareAction = null
    }

    fun updateSnapshot(snapshot: FloatingOverlaySnapshot) {
        _overlaySnapshot.value = snapshot
    }

    fun setLiveCallActive(active: Boolean) {
        _isLiveCallActive.value = active
    }

    fun emitWakeActivation(findModeRequested: Boolean) {
        _wakeActivationEvents.tryEmit(WakeActivationEvent(findModeRequested = findModeRequested))
    }

    fun requestCameraPermission() {
        _cameraPermissionRequests.tryEmit(Unit)
    }

    fun toggleMic() {
        toggleMicAction?.invoke()
    }

    fun stopVoice() {
        stopVoiceAction?.invoke()
    }

    fun stopScreenShare() {
        stopScreenShareAction?.invoke()
    }
}
