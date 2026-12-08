package com.example.ui

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.control.SapnaCameraCoordinator
import com.example.data.CustomPhotoStorage
import com.example.model.FindCameraMode
import com.example.model.FlashlightMode
import com.example.model.SapnaUiLayout
import com.example.model.ScreenShareState
import com.example.ui.components.BottomControlDeck
import com.example.ui.components.FindDeviceActiveStrip
import com.example.ui.components.NoticeBanner
import com.example.ui.components.SapnaBrainSheet
import com.example.ui.components.SapnaLockScreen
import com.example.ui.components.SapnaMenuSheet
import com.example.ui.components.SapnaTopBar
import com.example.ui.components.SapnaVoiceOrb
import com.example.ui.components.ScreenContinuityStrip
import com.example.viewmodel.SapnaViewModel

@Composable
fun SapnaScreen(
    viewModel: SapnaViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val orbState by viewModel.orbState.collectAsStateWithLifecycle()
    val mood by viewModel.mood.collectAsStateWithLifecycle()
    val micLevel by viewModel.micLevel.collectAsStateWithLifecycle()
    val speakerLevel by viewModel.speakerLevel.collectAsStateWithLifecycle()
    val screenShareState by viewModel.screenShareState.collectAsStateWithLifecycle()
    val screenPreview by viewModel.screenPreviewBitmap.collectAsStateWithLifecycle()
    val screenStatusNote by viewModel.screenStatusNote.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val taskContinuity by viewModel.taskContinuity.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()
    val isAppLocked by viewModel.isAppLocked.collectAsStateWithLifecycle()
    val lockError by viewModel.lockError.collectAsStateWithLifecycle()
    val cameraMode by viewModel.cameraMode.collectAsStateWithLifecycle()
    val activeCameraSide by viewModel.activeCameraSide.collectAsStateWithLifecycle()
    val cameraPreviewBitmap by viewModel.cameraPreviewBitmap.collectAsStateWithLifecycle()
    val flashlightMode by viewModel.flashlightMode.collectAsStateWithLifecycle()
    val isFindRinging by viewModel.isFindRinging.collectAsStateWithLifecycle()

    var showMenuSheet by remember { mutableStateOf(false) }
    var showBrainSheet by remember { mutableStateOf(false) }
    var showOverlayPermissionDialog by remember { mutableStateOf(false) }
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPermission = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val openOverlaySettings = {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        runCatching { context.startActivity(intent) }
        Unit
    }

    val voicePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        viewModel.onVoicePermissionsResult(results)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.onMicPermissionResult(granted)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.onCameraPermissionResult(granted)
    }

    LaunchedEffect(Unit) {
        viewModel.cameraPermissionRequests.collect {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(cameraMode, lifecycleOwner) {
        if (cameraMode != FindCameraMode.OFF && viewModel.hasCameraPermission()) {
            SapnaCameraCoordinator.bindToLifecycle(
                context = context,
                lifecycleOwner = lifecycleOwner,
                mode = cameraMode,
            )
        } else {
            SapnaCameraCoordinator.unbind()
        }
        onDispose {
            if (SapnaCameraCoordinator.cameraMode.value == FindCameraMode.OFF) {
                SapnaCameraCoordinator.unbind()
            }
        }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.onScreenSharePermissionResult(result.resultCode, result.data)
        if (result.data != null && !viewModel.hasMicPermission() && orbState == com.example.model.VoiceOrbState.IDLE) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val launchScreenSharePrompt = {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        launchScreenSharePrompt()
    }

    val startScreenShareFlow = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchScreenSharePrompt()
        }
    }

    val toggleScreenShare = {
        when (screenShareState) {
            ScreenShareState.OFF -> startScreenShareFlow()
            ScreenShareState.PAUSED -> viewModel.resumeScreenShare()
            ScreenShareState.ACTIVE -> viewModel.stopScreenShare()
        }
    }

    val deviceCredentialLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.onDeviceCredentialUnlockResult(result.resultCode == Activity.RESULT_OK)
    }

    val isDeviceCredentialSupported = remember(context) {
        viewModel.isDeviceCredentialSupported()
    }

    val launchDeviceCredentialFlow = {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        @Suppress("DEPRECATION")
        val intent = keyguard?.createConfirmDeviceCredentialIntent(
            "Unlock Sapna AI",
            "Verify your screen lock to continue",
        )
        if (intent != null) {
            deviceCredentialLauncher.launch(intent)
        } else {
            viewModel.onDeviceCredentialUnlockResult(false)
        }
    }

    val uiPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.updateCustomUiPhoto(uri)
        }
    }

    val backgroundPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.updateCustomBackgroundPhoto(uri)
        }
    }

    val customUiPhotoBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = preferences.customUiPhotoPath,
    ) {
        value = CustomPhotoStorage.loadImageBitmap(preferences.customUiPhotoPath)
    }

    val customBackgroundPhotoBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = preferences.customBackgroundPhotoPath,
    ) {
        value = CustomPhotoStorage.loadImageBitmap(preferences.customBackgroundPhotoPath)
    }

    val onVoiceTap = {
        viewModel.onOrbTapped {
            val perms = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (!viewModel.hasCameraPermission()) {
                    add(Manifest.permission.CAMERA)
                }
            }.toTypedArray()
            voicePermissionsLauncher.launch(perms)
        }
    }

    val activeNoticeText = when {
        !bannerMessage.isNullOrBlank() -> bannerMessage
        !screenStatusNote.isNullOrBlank() -> screenStatusNote
        else -> null
    }
    val activeNoticeIsError = !bannerMessage.isNullOrBlank()
    val isCompactVoiceLayout = preferences.uiLayout == SapnaUiLayout.COMPACT_VOICE

    val ambientGradient = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.background,
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.background,
        )
    )
    val backgroundScrim = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.background.copy(alpha = 0.64f),
            MaterialTheme.colorScheme.background.copy(alpha = 0.42f),
            MaterialTheme.colorScheme.background.copy(alpha = 0.72f),
        )
    )

    Box(modifier = modifier.fillMaxSize()) {
        val bgBitmap = customBackgroundPhotoBitmap
        if (bgBitmap != null) {
            Image(
                bitmap = bgBitmap,
                contentDescription = stringResource(R.string.cd_custom_background),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(backgroundScrim),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ambientGradient),
            )
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing.only(
                WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
            ),
            containerColor = Color.Transparent,
            topBar = {
                SapnaTopBar(
                    taskContinuity = taskContinuity,
                    speakerMuted = preferences.speakerMuted,
                    onToggleSpeakerMuted = { viewModel.toggleSpeakerMuted() },
                    onEnterBackgroundMode = {
                        if (!viewModel.minimizeToBackgroundOverlay(context as? Activity)) {
                            showOverlayPermissionDialog = true
                        }
                    },
                    onOpenMenu = { showMenuSheet = true },
                )
            },
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                val isWideLayout = maxWidth >= 700.dp

                if (isWideLayout) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(0.46f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (activeNoticeText != null) {
                                    NoticeBanner(
                                        message = activeNoticeText,
                                        isError = activeNoticeIsError,
                                        onDismiss = { viewModel.dismissBanner() },
                                    )
                                }
                                ScreenContinuityStrip(
                                    screenShareState = screenShareState,
                                    previewBitmap = screenPreview,
                                    onStartScreenShare = startScreenShareFlow,
                                    onPauseScreenShare = { viewModel.pauseScreenShare() },
                                    onResumeScreenShare = { viewModel.resumeScreenShare() },
                                    onStopScreenShare = { viewModel.stopScreenShare() },
                                )
                                if (flashlightMode != FlashlightMode.OFF ||
                                    cameraMode != FindCameraMode.OFF ||
                                    isFindRinging
                                ) {
                                    FindDeviceActiveStrip(
                                        flashlightMode = flashlightMode,
                                        cameraMode = cameraMode,
                                        activeCameraSide = activeCameraSide,
                                        isFindRinging = isFindRinging,
                                        cameraPreviewBitmap = cameraPreviewBitmap,
                                        onStopAllFind = { viewModel.stopAllFindTools() },
                                    )
                                }
                            }

                            BottomControlDeck(
                                screenShareState = screenShareState,
                                orbState = orbState,
                                micLevel = micLevel,
                                hasCustomBrainDetails = preferences.customBrainDetails.isNotBlank(),
                                onToggleScreenShare = toggleScreenShare,
                                onMicControlClick = onVoiceTap,
                                onOpenBrainModal = { showBrainSheet = true },
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(0.54f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center,
                        ) {
                            SapnaVoiceOrb(
                                orbState = orbState,
                                mood = mood,
                                micLevel = micLevel,
                                speakerLevel = speakerLevel,
                                onOrbClick = onVoiceTap,
                                onEndSession = { viewModel.endVoiceSession() },
                                orbSize = 220.dp,
                                compactMode = isCompactVoiceLayout,
                                customUiPhotoBitmap = customUiPhotoBitmap,
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 600.dp)
                                .padding(horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (activeNoticeText != null) {
                                NoticeBanner(
                                    message = activeNoticeText,
                                    isError = activeNoticeIsError,
                                    onDismiss = { viewModel.dismissBanner() },
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }

                            ScreenContinuityStrip(
                                screenShareState = screenShareState,
                                previewBitmap = screenPreview,
                                onStartScreenShare = startScreenShareFlow,
                                onPauseScreenShare = { viewModel.pauseScreenShare() },
                                onResumeScreenShare = { viewModel.resumeScreenShare() },
                                onStopScreenShare = { viewModel.stopScreenShare() },
                            )

                            if (flashlightMode != FlashlightMode.OFF ||
                                cameraMode != FindCameraMode.OFF ||
                                isFindRinging
                            ) {
                                Spacer(modifier = Modifier.height(8.dp))
                                FindDeviceActiveStrip(
                                    flashlightMode = flashlightMode,
                                    cameraMode = cameraMode,
                                    activeCameraSide = activeCameraSide,
                                    isFindRinging = isFindRinging,
                                    cameraPreviewBitmap = cameraPreviewBitmap,
                                    onStopAllFind = { viewModel.stopAllFindTools() },
                                )
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            SapnaVoiceOrb(
                                orbState = orbState,
                                mood = mood,
                                micLevel = micLevel,
                                speakerLevel = speakerLevel,
                                onOrbClick = onVoiceTap,
                                onEndSession = { viewModel.endVoiceSession() },
                                orbSize = 198.dp,
                                compactMode = isCompactVoiceLayout,
                                customUiPhotoBitmap = customUiPhotoBitmap,
                            )

                            Spacer(modifier = Modifier.weight(1f))

                            BottomControlDeck(
                                screenShareState = screenShareState,
                                orbState = orbState,
                                micLevel = micLevel,
                                hasCustomBrainDetails = preferences.customBrainDetails.isNotBlank(),
                                onToggleScreenShare = toggleScreenShare,
                                onMicControlClick = onVoiceTap,
                                onOpenBrainModal = { showBrainSheet = true },
                            )

                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    }
                }
            }
        }

        if (showOverlayPermissionDialog && !isAppLocked) {
            AlertDialog(
                onDismissRequest = { showOverlayPermissionDialog = false },
                title = { Text(stringResource(R.string.overlay_perm_title)) },
                text = { Text(stringResource(R.string.overlay_perm_desc)) },
                confirmButton = {
                    Button(
                        onClick = {
                            showOverlayPermissionDialog = false
                            openOverlaySettings()
                        },
                    ) {
                        Text(stringResource(R.string.overlay_perm_grant))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showOverlayPermissionDialog = false }) {
                        Text("Cancel")
                    }
                },
            )
        }

        if (showMenuSheet && !isAppLocked) {
            SapnaMenuSheet(
                preferences = preferences,
                isDeviceCredentialSupported = isDeviceCredentialSupported,
                hasOverlayPermission = hasOverlayPermission,
                flashlightMode = flashlightMode,
                cameraMode = cameraMode,
                isFindRinging = isFindRinging,
                customUiPhotoBitmap = customUiPhotoBitmap,
                customBackgroundPhotoBitmap = customBackgroundPhotoBitmap,
                onSelectUiLayout = { viewModel.setUiLayout(it) },
                onSelectThemeStyle = { viewModel.setThemeStyle(it) },
                onPickUiPhoto = {
                    uiPhotoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onResetUiPhoto = { viewModel.resetCustomUiPhoto() },
                onPickBackgroundPhoto = {
                    backgroundPhotoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onResetBackgroundPhoto = { viewModel.resetCustomBackgroundPhoto() },
                onResetAllPhotos = { viewModel.resetAllCustomPhotos() },
                onOpenOverlayPermission = { openOverlaySettings() },
                onToggleAppLock = { viewModel.setAppLockEnabled(it) },
                onSaveFallbackPin = { pin, enableLock ->
                    viewModel.saveFallbackPinAndEnableLock(pin, enableLock)
                },
                onLockNow = {
                    showMenuSheet = false
                    viewModel.lockNow()
                },
                onSelectLanguage = { viewModel.setLanguagePreference(it) },
                onSelectVoiceTone = { viewModel.setVoiceTone(it) },
                onToggleSpeakerMuted = { viewModel.toggleSpeakerMuted() },
                onToggleWakeWord = { enabled ->
                    viewModel.setWakeWordEnabled(enabled) {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onStopAllFindTools = { viewModel.stopAllFindTools() },
                onClearSession = { viewModel.clearSessionAndTask() },
                onDismiss = { showMenuSheet = false },
            )
        }

        if (showBrainSheet && !isAppLocked) {
            SapnaBrainSheet(
                currentDetails = preferences.customBrainDetails,
                autoLearnBrain = preferences.autoLearnBrain,
                onToggleAutoLearnBrain = { viewModel.setAutoLearnBrain(it) },
                onSaveDetails = { viewModel.saveCustomBrainDetails(it) },
                onDismiss = { showBrainSheet = false },
            )
        }

        if (isAppLocked) {
            SapnaLockScreen(
                isDeviceCredentialSupported = isDeviceCredentialSupported,
                hasFallbackPin = preferences.fallbackPinHash.isNotBlank(),
                lockError = lockError,
                customUiPhotoBitmap = customUiPhotoBitmap,
                onRequestDeviceUnlock = launchDeviceCredentialFlow,
                onUnlockWithPin = { pin -> viewModel.unlockWithFallbackPin(pin) },
                onClearError = { viewModel.clearLockError() },
            )
        }
    }
}
