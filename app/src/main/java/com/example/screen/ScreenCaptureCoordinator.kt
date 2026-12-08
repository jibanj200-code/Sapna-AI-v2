package com.example.screen

import android.graphics.Bitmap
import com.example.model.ScreenShareState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Shared coordinator bridging the MediaProjection foreground service and Sapna's Live API session.
 * Preserves ongoing screen-share state across app switches and temporary pauses.
 */
object ScreenCaptureCoordinator {

    private val _screenShareState = MutableStateFlow(ScreenShareState.OFF)
    val screenShareState: StateFlow<ScreenShareState> = _screenShareState.asStateFlow()

    private val _latestPreviewBitmap = MutableStateFlow<Bitmap?>(null)
    val latestPreviewBitmap: StateFlow<Bitmap?> = _latestPreviewBitmap.asStateFlow()

    private val _isContentVisibleToUser = MutableStateFlow(true)
    val isContentVisibleToUser: StateFlow<Boolean> = _isContentVisibleToUser.asStateFlow()

    private val _statusNote = MutableStateFlow<String?>(null)
    val statusNote: StateFlow<String?> = _statusNote.asStateFlow()

    private val frameLock = Any()
    private var latestLiveJpegBytes: ByteArray? = null
    private var latestFrameSequence: Long = 0L

    private val _frameSequence = MutableStateFlow(0L)
    val frameSequence: StateFlow<Long> = _frameSequence.asStateFlow()

    fun markActive() {
        _screenShareState.value = ScreenShareState.ACTIVE
        _statusNote.value = null
    }

    fun markPaused() {
        if (_screenShareState.value != ScreenShareState.OFF) {
            _screenShareState.value = ScreenShareState.PAUSED
        }
    }

    fun markResume() {
        if (_screenShareState.value == ScreenShareState.PAUSED) {
            _screenShareState.value = ScreenShareState.ACTIVE
            _statusNote.value = null
        }
    }

    fun markStopped(note: String? = null) {
        _screenShareState.value = ScreenShareState.OFF
        _statusNote.value = note
        synchronized(frameLock) {
            latestLiveJpegBytes = null
            latestFrameSequence = 0L
        }
        _frameSequence.value = 0L
        _latestPreviewBitmap.value = null
    }

    fun clearStatusNote() {
        _statusNote.value = null
    }

    fun updateCapturedVisibility(visible: Boolean) {
        _isContentVisibleToUser.value = visible
    }

    fun updateFrame(rawBitmap: Bitmap) {
        if (_screenShareState.value != ScreenShareState.ACTIVE) {
            return
        }
        val liveScaled = scaleBitmap(rawBitmap, maxDimension = 1024)
        val jpegStream = ByteArrayOutputStream()
        liveScaled.compress(Bitmap.CompressFormat.JPEG, 80, jpegStream)
        val jpegBytes = jpegStream.toByteArray()
        if (liveScaled !== rawBitmap) {
            liveScaled.recycle()
        }

        val previewScaled = scaleBitmap(rawBitmap, maxDimension = 420)
        val seq: Long
        synchronized(frameLock) {
            latestLiveJpegBytes = jpegBytes
            latestFrameSequence++
            seq = latestFrameSequence
        }
        _frameSequence.value = seq
        _latestPreviewBitmap.value = previewScaled
    }

    /**
     * Returns the latest JPEG-encoded screen frame (1024px max side) and its sequence id
     * ONLY when screen sharing is ACTIVE. Returns null when paused or off.
     */
    fun getActiveScreenJpegFrame(): Pair<Long, ByteArray>? {
        if (_screenShareState.value != ScreenShareState.ACTIVE) {
            return null
        }
        return synchronized(frameLock) {
            val bytes = latestLiveJpegBytes ?: return null
            latestFrameSequence to bytes
        }
    }

    private fun scaleBitmap(source: Bitmap, maxDimension: Int): Bitmap {
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) return source
        val longest = max(width, height)
        if (longest <= maxDimension) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }
        val ratio = maxDimension.toFloat() / longest.toFloat()
        val targetWidth = max(1, (width * ratio).toInt())
        val targetHeight = max(1, (height * ratio).toInt())
        return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
    }
}
