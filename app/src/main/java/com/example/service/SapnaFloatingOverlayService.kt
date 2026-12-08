package com.example.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import com.example.MainActivity
import com.example.R
import com.example.model.SapnaMood
import com.example.model.ScreenShareState
import com.example.model.VoiceOrbState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Small (~62dp) circular draggable floating mini-logo shown ONLY when Sapna AI
 * is in the background with an active voice call or screen share.
 */
class SapnaFloatingOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleContainer: FrameLayout? = null
    private var bubbleRingView: BubbleRingView? = null
    private var avatarImageView: ImageView? = null
    private var statusDotView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var controlsContainer: LinearLayout? = null
    private var controlsParams: WindowManager.LayoutParams? = null
    private var micButton: ImageButton? = null
    private var stopShareButton: ImageButton? = null
    private var endCallButton: ImageButton? = null

    private var snapAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null
    private var controlsExpanded: Boolean = false
    private var loadedPhotoPath: String = ""
    private var customAvatarBitmap: Bitmap? = null

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var bubbleSizePx: Int = 0
    private var edgeMarginPx: Int = 0
    private var topSafePx: Int = 0
    private var bottomSafePx: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        windowManager = getSystemService(WindowManager::class.java)
        bubbleSizePx = dp(62)
        edgeMarginPx = dp(10)
        topSafePx = dp(48)
        bottomSafePx = dp(72)

        createBubbleOverlay()
        createQuickControlsOverlay()
        startPulseLoop()

        serviceScope.launch {
            VoiceContinuityBridge.overlaySnapshot.collectLatest { snapshot ->
                applySnapshot(snapshot)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        snapAnimator?.cancel()
        snapAnimator = null
        pulseAnimator?.cancel()
        pulseAnimator = null
        serviceScope.cancel()
        removeViewsSafely()
        customAvatarBitmap?.recycle()
        customAvatarBitmap = null
        super.onDestroy()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBubbleOverlay() {
        val wm = windowManager ?: return
        val avatarSizePx = dp(50)
        val dotSizePx = dp(11)

        val root = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }

        val ringView = BubbleRingView(this).also {
            bubbleRingView = it
        }
        root.addView(
            ringView,
            FrameLayout.LayoutParams(bubbleSizePx, bubbleSizePx)
        )

        val avatar = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.img_sapna_avatar)
            contentDescription = getString(R.string.cd_floating_mini_logo)
            elevation = dp(4).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            clipToOutline = true
        }.also {
            avatarImageView = it
        }
        root.addView(
            avatar,
            FrameLayout.LayoutParams(avatarSizePx, avatarSizePx, Gravity.CENTER)
        )

        val dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF7AD296"))
                setStroke(dp(2), Color.parseColor("#FF1B1520"))
            }
            elevation = dp(6).toFloat()
        }.also {
            statusDotView = it
        }
        root.addView(
            dot,
            FrameLayout.LayoutParams(dotSizePx, dotSizePx, Gravity.BOTTOM or Gravity.END).apply {
                marginEnd = dp(6)
                bottomMargin = dp(6)
            }
        )

        val (screenW, screenH) = currentScreenBounds()
        val initialX = (screenW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        val initialY = (screenH * 0.34f).roundToInt().coerceIn(
            topSafePx,
            (screenH - bubbleSizePx - bottomSafePx).coerceAtLeast(topSafePx)
        )

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            bubbleSizePx,
            bubbleSizePx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var startRawX = 0f
        var startRawY = 0f
        var startParamX = 0
        var startParamY = 0
        var hasMoved = false

        root.setOnTouchListener { _, event ->
            val currentParams = bubbleParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    startRawX = event.rawX
                    startRawY = event.rawY
                    startParamX = currentParams.x
                    startParamY = currentParams.y
                    hasMoved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - startRawX).roundToInt()
                    val dy = (event.rawY - startRawY).roundToInt()
                    if (!hasMoved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        hasMoved = true
                        if (controlsExpanded) {
                            setControlsVisible(false)
                        }
                    }
                    if (hasMoved) {
                        val (w, h) = currentScreenBounds()
                        val minX = edgeMarginPx
                        val maxX = (w - bubbleSizePx - edgeMarginPx).coerceAtLeast(minX)
                        val minY = topSafePx
                        val maxY = (h - bubbleSizePx - bottomSafePx).coerceAtLeast(minY)
                        currentParams.x = (startParamX + dx).coerceIn(minX, maxX)
                        currentParams.y = (startParamY + dy).coerceIn(minY, maxY)
                        runCatching { wm.updateViewLayout(root, currentParams) }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!hasMoved && event.actionMasked == MotionEvent.ACTION_UP) {
                        setControlsVisible(!controlsExpanded)
                    } else {
                        snapBubbleToNearestEdge()
                    }
                    true
                }

                else -> false
            }
        }

        bubbleContainer = root
        bubbleParams = params
        runCatching { wm.addView(root, params) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createQuickControlsOverlay() {
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.parseColor("#EB1B1520"))
                setStroke(dp(1), Color.parseColor("#44F2AA93"))
            }
            elevation = dp(8).toFloat()
        }

        val btnSize = dp(38)
        val btnMargin = dp(4)

        val micBtn = buildCompactActionButton(
            iconRes = R.drawable.ic_overlay_mic_off,
            tintBg = Color.parseColor("#33F2AA93"),
            contentDesc = getString(R.string.action_mute_mic),
        ) {
            VoiceContinuityBridge.toggleMic()
            setControlsVisible(false)
        }.also { micButton = it }

        val shareStopBtn = buildCompactActionButton(
            iconRes = R.drawable.ic_overlay_stop_share,
            tintBg = Color.parseColor("#33F28B82"),
            contentDesc = getString(R.string.action_stop_screen_share),
        ) {
            VoiceContinuityBridge.stopScreenShare()
            setControlsVisible(false)
        }.also { stopShareButton = it }

        val endBtn = buildCompactActionButton(
            iconRes = R.drawable.ic_overlay_call_end,
            tintBg = Color.parseColor("#44EF5350"),
            contentDesc = getString(R.string.action_end_voice),
        ) {
            VoiceContinuityBridge.stopVoice()
            setControlsVisible(false)
        }.also { endCallButton = it }

        val expandBtn = buildCompactActionButton(
            iconRes = R.drawable.ic_overlay_expand,
            tintBg = Color.parseColor("#337AD296"),
            contentDesc = getString(R.string.action_open_sapna),
        ) {
            setControlsVisible(false)
            openMainApp()
        }

        listOf(micBtn, shareStopBtn, endBtn, expandBtn).forEachIndexed { index, button ->
            val lp = LinearLayout.LayoutParams(btnSize, btnSize).apply {
                if (index > 0) marginStart = btnMargin
            }
            pill.addView(button, lp)
        }

        pill.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                setControlsVisible(false)
                true
            } else {
                false
            }
        }

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        controlsParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        controlsContainer = pill
    }

    private fun buildCompactActionButton(
        iconRes: Int,
        tintBg: Int,
        contentDesc: String,
        onClick: () -> Unit,
    ): ImageButton {
        return ImageButton(this).apply {
            setImageResource(iconRes)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = contentDesc
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(tintBg)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun setControlsVisible(visible: Boolean) {
        val wm = windowManager ?: return
        val controls = controlsContainer ?: return
        val cParams = controlsParams ?: return
        val bParams = bubbleParams ?: return

        if (visible == controlsExpanded) return
        controlsExpanded = visible

        if (visible) {
            controls.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            val pillW = controls.measuredWidth.coerceAtLeast(dp(88))
            val pillH = controls.measuredHeight.coerceAtLeast(dp(48))
            val (screenW, screenH) = currentScreenBounds()
            val gap = dp(8)
            val isRightEdge = (bParams.x + bubbleSizePx / 2) >= (screenW / 2)

            cParams.x = if (isRightEdge) {
                (bParams.x - pillW - gap).coerceAtLeast(edgeMarginPx)
            } else {
                (bParams.x + bubbleSizePx + gap).coerceAtMost((screenW - pillW - edgeMarginPx).coerceAtLeast(edgeMarginPx))
            }
            cParams.y = (bParams.y + (bubbleSizePx - pillH) / 2).coerceIn(
                topSafePx,
                (screenH - pillH - bottomSafePx).coerceAtLeast(topSafePx)
            )
            runCatching { wm.addView(controls, cParams) }
        } else {
            runCatching { wm.removeViewImmediate(controls) }
        }
    }

    private fun snapBubbleToNearestEdge() {
        val wm = windowManager ?: return
        val root = bubbleContainer ?: return
        val params = bubbleParams ?: return
        val (screenW, _) = currentScreenBounds()
        val minX = edgeMarginPx
        val maxX = (screenW - bubbleSizePx - edgeMarginPx).coerceAtLeast(minX)
        val targetX = if ((params.x + bubbleSizePx / 2) < (screenW / 2)) minX else maxX

        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 210L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                runCatching { wm.updateViewLayout(root, params) }
            }
            start()
        }
    }

    private fun applySnapshot(snapshot: FloatingOverlaySnapshot) {
        val ringColor = when (snapshot.orbState) {
            VoiceOrbState.LISTENING -> Color.parseColor("#FF7AD296")
            VoiceOrbState.SPEAKING -> when (snapshot.mood) {
                SapnaMood.CHEERFUL -> Color.parseColor("#FFF0B86E")
                SapnaMood.REASSURING, SapnaMood.CALM -> Color.parseColor("#FF91D4A7")
                else -> Color.parseColor("#FFF2AA93")
            }
            VoiceOrbState.CONNECTING -> Color.parseColor("#FFF3C677")
            VoiceOrbState.PAUSED -> Color.parseColor("#FF8F8488")
            VoiceOrbState.IDLE -> if (snapshot.screenShareState == ScreenShareState.ACTIVE) {
                Color.parseColor("#FF7AD296")
            } else {
                Color.parseColor("#FFF2AA93")
            }
        }

        val energy = when (snapshot.orbState) {
            VoiceOrbState.LISTENING -> snapshot.micLevel
            VoiceOrbState.SPEAKING -> snapshot.speakerLevel
            else -> 0f
        }.coerceIn(0f, 1f)

        val isAnimated = snapshot.orbState == VoiceOrbState.LISTENING ||
            snapshot.orbState == VoiceOrbState.SPEAKING ||
            snapshot.orbState == VoiceOrbState.CONNECTING
        bubbleRingView?.updateVisuals(ringColor, energy, isAnimated)

        val dotColor = when {
            snapshot.orbState == VoiceOrbState.PAUSED -> Color.parseColor("#FFEF9A9A")
            snapshot.orbState == VoiceOrbState.LISTENING || snapshot.orbState == VoiceOrbState.SPEAKING -> ringColor
            snapshot.screenShareState == ScreenShareState.ACTIVE -> Color.parseColor("#FF7AD296")
            else -> Color.parseColor("#FFF2AA93")
        }
        (statusDotView?.background as? GradientDrawable)?.setColor(dotColor)

        // Update compact quick control buttons
        val isVoiceIdle = snapshot.orbState == VoiceOrbState.IDLE
        val isMicPaused = snapshot.orbState == VoiceOrbState.PAUSED
        micButton?.apply {
            setImageResource(
                if (isVoiceIdle || isMicPaused) R.drawable.ic_overlay_mic else R.drawable.ic_overlay_mic_off
            )
            contentDescription = when {
                isVoiceIdle -> getString(R.string.action_start_talking)
                isMicPaused -> getString(R.string.action_unmute_mic)
                else -> getString(R.string.action_mute_mic)
            }
        }
        stopShareButton?.visibility = if (snapshot.screenShareState != ScreenShareState.OFF) {
            View.VISIBLE
        } else {
            View.GONE
        }
        endCallButton?.visibility = if (snapshot.orbState != VoiceOrbState.IDLE) {
            View.VISIBLE
        } else {
            View.GONE
        }

        if (snapshot.customUiPhotoPath != loadedPhotoPath) {
            loadedPhotoPath = snapshot.customUiPhotoPath
            refreshAvatarBitmap(snapshot.customUiPhotoPath)
        }
    }

    private fun refreshAvatarBitmap(path: String) {
        serviceScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                if (path.isBlank()) return@withContext null
                val file = File(path)
                if (!file.exists() || !file.isFile) return@withContext null
                runCatching {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                    val largest = max(opts.outWidth, opts.outHeight)
                    var sample = 1
                    while (largest / sample > 256) sample *= 2
                    BitmapFactory.decodeFile(
                        file.absolutePath,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                }.getOrNull()
            }
            val old = customAvatarBitmap
            customAvatarBitmap = loaded
            if (loaded != null) {
                avatarImageView?.setImageBitmap(loaded)
            } else {
                avatarImageView?.setImageResource(R.drawable.img_sapna_avatar)
            }
            if (old != null && old !== loaded) {
                old.recycle()
            }
        }
    }

    private fun startPulseLoop() {
        pulseAnimator?.cancel()
        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { anim ->
                bubbleRingView?.setPulseFraction(anim.animatedFraction)
            }
            start()
        }
    }

    private fun openMainApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        startActivity(intent)
        stopSelf()
    }

    private fun removeViewsSafely() {
        val wm = windowManager ?: return
        controlsExpanded = false
        controlsContainer?.let { view ->
            runCatching { wm.removeViewImmediate(view) }
        }
        controlsContainer = null
        bubbleContainer?.let { view ->
            runCatching { wm.removeViewImmediate(view) }
        }
        bubbleContainer = null
    }

    private fun currentScreenBounds(): Pair<Int, Int> {
        val wm = windowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val bounds = wm.maximumWindowMetrics.bounds
            bounds.width().coerceAtLeast(360) to bounds.height().coerceAtLeast(640)
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels.coerceAtLeast(360) to dm.heightPixels.coerceAtLeast(640)
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).roundToInt()
    }

    private class BubbleRingView(context: Context) : View(context) {
        private var ringColor: Int = Color.parseColor("#FFF2AA93")
        private var energy: Float = 0f
        private var animated: Boolean = false
        private var pulseFraction: Float = 0f

        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }

        fun updateVisuals(color: Int, audioEnergy: Float, isAnimated: Boolean) {
            ringColor = color
            energy = audioEnergy
            animated = isAnimated
            invalidate()
        }

        fun setPulseFraction(fraction: Float) {
            if (!animated && energy <= 0.02f) return
            pulseFraction = fraction
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val density = resources.displayMetrics.density
            val baseRadius = (minOf(width, height) / 2f) - (5f * density)

            if (animated) {
                val haloRadius = baseRadius + (1.5f + pulseFraction * 2.5f + energy * 2.5f) * density
                glowPaint.color = ringColor
                glowPaint.alpha = ((0.42f - pulseFraction * 0.25f) * 255).roundToInt().coerceIn(20, 140)
                glowPaint.strokeWidth = 2.5f * density
                canvas.drawCircle(cx, cy, haloRadius, glowPaint)
            }

            ringPaint.color = ringColor
            ringPaint.alpha = 225
            ringPaint.strokeWidth = 2.4f * density
            canvas.drawCircle(cx, cy, baseRadius, ringPaint)
        }
    }

    companion object {
        fun setVisible(context: Context, visible: Boolean) {
            val intent = Intent(context, SapnaFloatingOverlayService::class.java)
            if (visible) {
                if (!Settings.canDrawOverlays(context)) return
                runCatching { context.startService(intent) }
            } else {
                runCatching { context.stopService(intent) }
            }
        }
    }
}
