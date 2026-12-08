package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ScreenShare
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.FindCameraMode
import com.example.model.FlashlightMode
import com.example.model.ScreenShareState
import com.example.model.TaskContinuityState
import com.example.model.VoiceOrbState
import kotlin.math.sin

@Composable
fun SapnaTopBar(
    taskContinuity: TaskContinuityState,
    speakerMuted: Boolean,
    onToggleSpeakerMuted: () -> Unit,
    onEnterBackgroundMode: () -> Unit,
    onOpenMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (taskContinuity.currentTask.isNotBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.testTag("active_task_pill"),
                    ) {
                        Text(
                            text = taskContinuity.currentTask,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = 160.dp)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Text(
                text = if (taskContinuity.currentTask.isNotBlank()) {
                    stringResource(R.string.task_tracked_subtitle)
                } else {
                    stringResource(R.string.sapna_subtitle)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onEnterBackgroundMode,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("background_mode_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PictureInPictureAlt,
                    contentDescription = stringResource(R.string.action_minimize_background),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = onToggleSpeakerMuted,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("voice_mute_toggle"),
            ) {
                Icon(
                    imageVector = if (!speakerMuted) {
                        Icons.AutoMirrored.Rounded.VolumeUp
                    } else {
                        Icons.AutoMirrored.Rounded.VolumeOff
                    },
                    contentDescription = if (speakerMuted) "Unmute Sapna voice" else "Mute Sapna voice",
                    tint = if (!speakerMuted) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            IconButton(
                onClick = onOpenMenu,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("settings_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = stringResource(R.string.action_menu),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
fun ScreenContinuityStrip(
    screenShareState: ScreenShareState,
    previewBitmap: Bitmap?,
    onStartScreenShare: () -> Unit,
    onPauseScreenShare: () -> Unit,
    onResumeScreenShare: () -> Unit,
    onStopScreenShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPreview by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val dotColor = when (screenShareState) {
                        ScreenShareState.ACTIVE -> MaterialTheme.colorScheme.secondary
                        ScreenShareState.PAUSED -> MaterialTheme.colorScheme.tertiary
                        ScreenShareState.OFF -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Icon(
                        imageVector = when (screenShareState) {
                            ScreenShareState.ACTIVE -> Icons.Rounded.CastConnected
                            ScreenShareState.PAUSED -> Icons.AutoMirrored.Rounded.ScreenShare
                            ScreenShareState.OFF -> Icons.AutoMirrored.Outlined.ScreenShare
                        },
                        contentDescription = null,
                        tint = when (screenShareState) {
                            ScreenShareState.ACTIVE -> MaterialTheme.colorScheme.secondary
                            ScreenShareState.PAUSED -> MaterialTheme.colorScheme.tertiary
                            ScreenShareState.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = when (screenShareState) {
                                ScreenShareState.ACTIVE -> stringResource(R.string.screen_share_live)
                                ScreenShareState.PAUSED -> stringResource(R.string.screen_share_paused)
                                ScreenShareState.OFF -> stringResource(R.string.screen_share_off)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = when (screenShareState) {
                                ScreenShareState.ACTIVE -> "AI sees live screen • Not recorded"
                                ScreenShareState.PAUSED -> "Switch apps freely; tap Resume anytime"
                                ScreenShareState.OFF -> "Optional • Live AI view only (not recorded)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when (screenShareState) {
                        ScreenShareState.OFF -> {
                            FilledTonalButton(
                                onClick = onStartScreenShare,
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("start_screen_share_button"),
                            ) {
                                Text(
                                    text = "Share",
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        ScreenShareState.ACTIVE -> {
                            if (previewBitmap != null) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .size(width = 34.dp, height = 46.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.outline,
                                            RoundedCornerShape(8.dp),
                                        )
                                        .clickable { showPreview = !showPreview }
                                        .testTag("toggle_screen_preview_button"),
                                ) {
                                    Image(
                                        bitmap = previewBitmap.asImageBitmap(),
                                        contentDescription = stringResource(R.string.cd_screen_preview),
                                        contentScale = ContentScale.Crop,
                                    )
                                }
                            }
                            IconButton(
                                onClick = onPauseScreenShare,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("pause_screen_share_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = stringResource(R.string.action_pause),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            IconButton(
                                onClick = onStopScreenShare,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("stop_screen_share_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = stringResource(R.string.action_stop),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }

                        ScreenShareState.PAUSED -> {
                            FilledTonalButton(
                                onClick = onResumeScreenShare,
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("resume_screen_share_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.action_resume))
                            }
                            IconButton(
                                onClick = onStopScreenShare,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("stop_screen_share_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = stringResource(R.string.action_stop),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showPreview && screenShareState == ScreenShareState.ACTIVE && previewBitmap != null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                previewBitmap?.let { bmp ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = stringResource(R.string.cd_screen_preview),
                            modifier = Modifier
                                .height(160.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(12.dp),
                                ),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun BottomControlDeck(
    screenShareState: ScreenShareState,
    orbState: VoiceOrbState,
    micLevel: Float,
    hasCustomBrainDetails: Boolean,
    onToggleScreenShare: () -> Unit,
    onMicControlClick: () -> Unit,
    onOpenBrainModal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val deckCardHeight = 148.dp

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. Left Box: Screen Share
            val screenActive = screenShareState == ScreenShareState.ACTIVE
            val screenPaused = screenShareState == ScreenShareState.PAUSED
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(deckCardHeight)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(role = Role.Switch, onClick = onToggleScreenShare)
                    .testTag("bottom_screen_share_card"),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (screenActive) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Icon(
                        imageVector = if (screenActive) {
                            Icons.Rounded.CastConnected
                        } else {
                            Icons.AutoMirrored.Outlined.ScreenShare
                        },
                        contentDescription = stringResource(R.string.deck_screen_share),
                        tint = if (screenActive) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(28.dp),
                    )

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.deck_screen_share),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = when {
                                screenActive -> "Active"
                                screenPaused -> "Paused"
                                else -> "Inactive"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (screenActive) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }

                    Switch(
                        checked = screenActive,
                        onCheckedChange = { onToggleScreenShare() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                            checkedTrackColor = MaterialTheme.colorScheme.secondary,
                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                        ),
                        modifier = Modifier
                            .scale(0.84f)
                            .testTag("bottom_screen_share_switch"),
                    )
                }
            }

            // 2. Center Box: Mic Control with waveform lines
            val micMuted = orbState == VoiceOrbState.PAUSED
            val micLive = orbState == VoiceOrbState.LISTENING || orbState == VoiceOrbState.SPEAKING
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(deckCardHeight)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(role = Role.Button, onClick = onMicControlClick)
                    .testTag("bottom_mic_control_card"),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (micLive) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    MicControlWaveformCluster(
                        orbState = orbState,
                        micLevel = micLevel,
                    )

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.deck_mic_control),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = when (orbState) {
                                VoiceOrbState.PAUSED -> "Muted"
                                VoiceOrbState.LISTENING, VoiceOrbState.SPEAKING -> "Active"
                                VoiceOrbState.CONNECTING -> "Connecting"
                                VoiceOrbState.IDLE -> "Ready"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                micMuted -> MaterialTheme.colorScheme.error
                                micLive -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                }
            }

            // 3. Right Box: Sapna's Brain
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(deckCardHeight)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(role = Role.Button, onClick = onOpenBrainModal)
                    .testTag("bottom_sapna_brain_card"),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (hasCustomBrainDetails) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        modifier = Modifier.height(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_brain),
                            contentDescription = stringResource(R.string.cd_brain_icon),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp),
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.deck_sapna_brain),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = if (hasCustomBrainDetails) {
                                stringResource(R.string.deck_sapna_brain_active)
                            } else {
                                stringResource(R.string.deck_sapna_brain_sub)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hasCustomBrainDetails) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            lineHeight = 14.sp,
                        )
                    }
                }
            }
        }

        Text(
            text = stringResource(R.string.voice_hint_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

@Composable
private fun MicControlWaveformCluster(
    orbState: VoiceOrbState,
    micLevel: Float,
) {
    val isLive = orbState == VoiceOrbState.LISTENING || orbState == VoiceOrbState.SPEAKING
    val isMuted = orbState == VoiceOrbState.PAUSED
    val transition = rememberInfiniteTransition(label = "deck_wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "deck_wave_phase",
    )

    val barColor = when {
        isMuted -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        isLive -> MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    }

    val barMultipliers = remember { listOf(0.45f, 0.9f, 0.6f) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Left waveform lines
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        ) {
            barMultipliers.forEachIndexed { idx, base ->
                val dynamicBoost = if (isLive) {
                    ((sin((phase * Math.PI * 2) + idx) + 1.0) / 2.0).toFloat() * (0.35f + micLevel * 0.8f)
                } else {
                    0f
                }
                val h = (6f + (base * 14f) + (dynamicBoost * 10f)).coerceAtMost(24f).dp
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(h)
                        .clip(RoundedCornerShape(1.dp))
                        .background(barColor),
                )
            }
        }

        // Round coral mic button inside outer halo
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(
                    if (isMuted) {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(
                        if (isMuted) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = if (isMuted) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onPrimary
                    },
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Right waveform lines
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        ) {
            barMultipliers.reversed().forEachIndexed { idx, base ->
                val dynamicBoost = if (isLive) {
                    ((sin((phase * Math.PI * 2) + idx + 1.4f) + 1.0) / 2.0).toFloat() * (0.35f + micLevel * 0.8f)
                } else {
                    0f
                }
                val h = (6f + (base * 14f) + (dynamicBoost * 10f)).coerceAtMost(24f).dp
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(h)
                        .clip(RoundedCornerShape(1.dp))
                        .background(barColor),
                )
            }
        }
    }
}

@Composable
fun NoticeBanner(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("dismiss_banner_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss",
                )
            }
        }
    }
}

@Composable
fun FindDeviceActiveStrip(
    flashlightMode: FlashlightMode,
    cameraMode: FindCameraMode,
    activeCameraSide: String,
    isFindRinging: Boolean,
    cameraPreviewBitmap: Bitmap?,
    onStopAllFind: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("find_device_active_strip"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (cameraPreviewBitmap != null && cameraMode != FindCameraMode.OFF) {
                Image(
                    bitmap = cameraPreviewBitmap.asImageBitmap(),
                    contentDescription = stringResource(R.string.cd_find_camera_preview),
                    modifier = Modifier
                        .size(width = 40.dp, height = 50.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline,
                            RoundedCornerShape(10.dp),
                        ),
                    contentScale = ContentScale.Crop,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val activeParts = buildList {
                    if (flashlightMode != FlashlightMode.OFF) add("Flash ${flashlightMode.label}")
                    if (cameraMode != FindCameraMode.OFF) {
                        val sideLabel = if (activeCameraSide == "front") "Front" else "Back"
                        add("Scanning $sideLabel camera")
                    }
                    if (isFindRinging) add("Chime active")
                }
                Text(
                    text = "Sapna Auto Find Active",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = activeParts.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FilledTonalButton(
                onClick = onStopAllFind,
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("find_device_stop_all_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.action_stop))
            }
        }
    }
}

