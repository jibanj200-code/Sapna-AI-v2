package com.example.control

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.model.FindCameraMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Coordinates front/back/alternating CameraX live analysis frames so Sapna can inspect
 * surroundings in real time to help locate a misplaced phone without saving or recording video.
 */
object SapnaCameraCoordinator {

    private const val TAG = "SapnaCameraCoord"
    private const val BOTH_CYCLE_INTERVAL_MS = 3_500L
    private const val MAX_LIVE_FRAME_PX = 768
    private const val PREVIEW_FRAME_PX = 240

    private val _cameraMode = MutableStateFlow(FindCameraMode.OFF)
    val cameraMode: StateFlow<FindCameraMode> = _cameraMode.asStateFlow()

    private val _activeSideLabel = MutableStateFlow("back")
    val activeSideLabel: StateFlow<String> = _activeSideLabel.asStateFlow()

    private val _cameraFrameSequence = MutableStateFlow(0L)
    val cameraFrameSequence: StateFlow<Long> = _cameraFrameSequence.asStateFlow()

    private val _previewBitmap = MutableStateFlow<Bitmap?>(null)
    val previewBitmap: StateFlow<Bitmap?> = _previewBitmap.asStateFlow()

    private val frameLock = Any()
    private var latestJpegBytes: ByteArray? = null
    private var latestSequence: Long = 0L

    private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var cycleJob: Job? = null
    private var analysisExecutor: ExecutorService? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null

    @Volatile
    private var boundSideIsBack: Boolean = false

    @Volatile
    private var desiredTorchOn: Boolean = false

    fun setMode(mode: FindCameraMode) {
        _cameraMode.value = mode
        if (mode == FindCameraMode.OFF) {
            clearFrames()
        }
    }

    fun isBackCameraBound(): Boolean = boundCamera != null && boundSideIsBack

    fun setDesiredTorchState(on: Boolean) {
        desiredTorchOn = on
        if (boundCamera != null && boundSideIsBack) {
            runCatching {
                boundCamera?.cameraControl?.enableTorch(on)
            }.onFailure { err ->
                Log.w(TAG, "Unable to toggle CameraX torch", err)
            }
        }
    }

    fun getLatestCameraJpegFrame(): Pair<Long, ByteArray>? {
        if (_cameraMode.value == FindCameraMode.OFF) return null
        return synchronized(frameLock) {
            val bytes = latestJpegBytes ?: return null
            latestSequence to bytes
        }
    }

    fun bindToLifecycle(
        context: Context,
        lifecycleOwner: LifecycleOwner,
        mode: FindCameraMode,
    ) {
        if (mode == FindCameraMode.OFF) {
            unbind()
            return
        }
        val hasCameraPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCameraPermission) {
            unbind()
            return
        }

        val appContext = context.applicationContext
        val providerFuture = ProcessCameraProvider.getInstance(appContext)
        providerFuture.addListener(
            {
                val provider = runCatching { providerFuture.get() }.getOrElse { err ->
                    Log.e(TAG, "ProcessCameraProvider unavailable", err)
                    return@addListener
                }
                cameraProvider = provider
                cycleJob?.cancel()

                when (mode) {
                    FindCameraMode.BACK -> {
                        bindSingleLens(appContext, lifecycleOwner, provider, useBack = true)
                    }

                    FindCameraMode.FRONT -> {
                        bindSingleLens(appContext, lifecycleOwner, provider, useBack = false)
                    }

                    FindCameraMode.BOTH_CYCLE -> {
                        cycleJob = coordinatorScope.launch {
                            var showBack = true
                            while (isActive && _cameraMode.value == FindCameraMode.BOTH_CYCLE) {
                                bindSingleLens(
                                    context = appContext,
                                    lifecycleOwner = lifecycleOwner,
                                    provider = provider,
                                    useBack = showBack,
                                )
                                delay(BOTH_CYCLE_INTERVAL_MS)
                                showBack = !showBack
                            }
                        }
                    }

                    FindCameraMode.OFF -> unbind()
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun unbind() {
        cycleJob?.cancel()
        cycleJob = null
        boundCamera = null
        boundSideIsBack = false
        runCatching {
            cameraProvider?.unbindAll()
        }
        clearFrames()
    }

    fun release() {
        unbind()
        analysisExecutor?.shutdownNow()
        analysisExecutor = null
        cameraProvider = null
    }

    private fun bindSingleLens(
        context: Context,
        lifecycleOwner: LifecycleOwner,
        provider: ProcessCameraProvider,
        useBack: Boolean,
    ) {
        val preferredSelector = if (useBack) {
            CameraSelector.DEFAULT_BACK_CAMERA
        } else {
            CameraSelector.DEFAULT_FRONT_CAMERA
        }
        val fallbackSelector = if (useBack) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }

        val actualUseBack: Boolean
        val selector: CameraSelector
        when {
            runCatching { provider.hasCamera(preferredSelector) }.getOrDefault(false) -> {
                selector = preferredSelector
                actualUseBack = useBack
            }
            runCatching { provider.hasCamera(fallbackSelector) }.getOrDefault(false) -> {
                selector = fallbackSelector
                actualUseBack = !useBack
            }
            else -> {
                Log.w(TAG, "No camera lens available to bind")
                return
            }
        }

        val executor = analysisExecutor ?: Executors.newSingleThreadExecutor().also {
            analysisExecutor = it
        }

        val imageAnalysis = ImageAnalysis.Builder()
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .apply {
                setAnalyzer(executor) { imageProxy ->
                    processImageProxy(imageProxy)
                }
            }

        runCatching {
            provider.unbindAll()
            val camera = provider.bindToLifecycle(lifecycleOwner, selector, imageAnalysis)
            boundCamera = camera
            boundSideIsBack = actualUseBack
            _activeSideLabel.value = if (actualUseBack) "back" else "front"
            if (actualUseBack && desiredTorchOn) {
                camera.cameraControl.enableTorch(true)
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed binding CameraX (${if (actualUseBack) "back" else "front"})", err)
            boundCamera = null
            boundSideIsBack = false
        }
    }

    private fun processImageProxy(imageProxy: ImageProxy) {
        try {
            if (_cameraMode.value == FindCameraMode.OFF) return
            val rawBitmap = imageProxy.toBitmap()
            val rotated = rotateBitmap(rawBitmap, imageProxy.imageInfo.rotationDegrees)
            if (rotated !== rawBitmap) {
                rawBitmap.recycle()
            }

            val liveScaled = scaleBitmap(rotated, MAX_LIVE_FRAME_PX)
            val stream = ByteArrayOutputStream()
            liveScaled.compress(Bitmap.CompressFormat.JPEG, 78, stream)
            val jpegBytes = stream.toByteArray()
            if (liveScaled !== rotated) {
                liveScaled.recycle()
            }

            val previewScaled = scaleBitmap(rotated, PREVIEW_FRAME_PX)
            if (rotated !== previewScaled) {
                rotated.recycle()
            }

            val nextSeq: Long
            synchronized(frameLock) {
                latestJpegBytes = jpegBytes
                latestSequence++
                nextSeq = latestSequence
            }
            _cameraFrameSequence.value = nextSeq
            _previewBitmap.value = previewScaled
        } catch (t: Throwable) {
            Log.w(TAG, "Failed processing CameraX frame", t)
        } finally {
            imageProxy.close()
        }
    }

    private fun clearFrames() {
        synchronized(frameLock) {
            latestJpegBytes = null
            latestSequence = 0L
        }
        _cameraFrameSequence.value = 0L
        _previewBitmap.value = null
    }

    private fun rotateBitmap(source: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees % 360 == 0) return source
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun scaleBitmap(source: Bitmap, maxDimension: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return source
        val longest = max(w, h)
        if (longest <= maxDimension) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }
        val ratio = maxDimension.toFloat() / longest.toFloat()
        val targetW = max(1, (w * ratio).toInt())
        val targetH = max(1, (h * ratio).toInt())
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }
}
