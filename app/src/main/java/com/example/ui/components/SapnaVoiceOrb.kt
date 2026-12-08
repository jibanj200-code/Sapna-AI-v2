package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.SapnaMood
import com.example.model.VoiceOrbState
import kotlin.math.sin

@Composable
fun SapnaVoiceOrb(
    orbState: VoiceOrbState,
    mood: SapnaMood,
    micLevel: Float,
    speakerLevel: Float,
    onOrbClick: () -> Unit,
    onEndSession: () -> Unit,
    modifier: Modifier = Modifier,
    orbSize: Dp = 200.dp,
    compactMode: Boolean = false,
    customUiPhotoBitmap: ImageBitmap? = null,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "sapna_avatar_anim")

    val breathScale by infiniteTransition.animateFloat(
        initialValue = 0.99f,
        targetValue = 1.015f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breath_scale",
    )

    val waveProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wave_progress",
    )

    val connectAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "connect_angle",
    )

    val activeLevelTarget = when (orbState) {
        VoiceOrbState.LISTENING -> micLevel.coerceIn(0f, 1f)
        VoiceOrbState.SPEAKING -> speakerLevel.coerceIn(0f, 1f)
        else -> 0f
    }

    val smoothedEnergy by animateFloatAsState(
        targetValue = activeLevelTarget,
        animationSpec = spring(stiffness = 340f, dampingRatio = 0.74f),
        label = "audio_energy",
    )

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val outline = MaterialTheme.colorScheme.outline

    val moodTargetColor = when (mood) {
        SapnaMood.WARM, SapnaMood.AFFECTIONATE -> primary
        SapnaMood.EMPATHETIC, SapnaMood.REASSURING -> secondary
        SapnaMood.CURIOUS, SapnaMood.CHEERFUL -> tertiary
        SapnaMood.CALM -> secondary.copy(alpha = 0.85f)
    }

    val animatedMoodColor by animateColorAsState(
        targetValue = moodTargetColor,
        animationSpec = tween(durationMillis = 650),
        label = "mood_color",
    )

    val ringColor = when (orbState) {
        VoiceOrbState.LISTENING -> secondary
        VoiceOrbState.SPEAKING -> animatedMoodColor
        VoiceOrbState.CONNECTING -> tertiary
        VoiceOrbState.PAUSED -> outline
        VoiceOrbState.IDLE -> primary.copy(alpha = 0.85f)
    }

    val dotColor = when (orbState) {
        VoiceOrbState.IDLE -> primary.copy(alpha = 0.45f)
        VoiceOrbState.PAUSED -> outline
        VoiceOrbState.LISTENING -> secondary
        VoiceOrbState.SPEAKING -> animatedMoodColor
        VoiceOrbState.CONNECTING -> tertiary
    }

    val avatarScale = when (orbState) {
        VoiceOrbState.LISTENING -> 1f + smoothedEnergy * 0.025f
        VoiceOrbState.SPEAKING -> 1f + 0.006f + smoothedEnergy * 0.026f
        VoiceOrbState.IDLE -> breathScale
        VoiceOrbState.CONNECTING -> 0.99f
        VoiceOrbState.PAUSED -> 0.985f
    }

    val statusText = when (orbState) {
        VoiceOrbState.IDLE -> stringResource(R.string.status_ready)
        VoiceOrbState.CONNECTING -> stringResource(R.string.status_connecting)
        VoiceOrbState.LISTENING -> stringResource(R.string.status_listening)
        VoiceOrbState.SPEAKING -> "${stringResource(R.string.status_speaking)} • ${mood.label}"
        VoiceOrbState.PAUSED -> stringResource(R.string.status_paused_mic)
    }

    if (compactMode) {
        CompactVoiceLayout(
            orbState = orbState,
            statusText = statusText,
            ringColor = ringColor,
            dotColor = dotColor,
            smoothedEnergy = smoothedEnergy,
            waveProgress = waveProgress,
            onOrbClick = onOrbClick,
            onEndSession = onEndSession,
            customUiPhotoBitmap = customUiPhotoBitmap,
            modifier = modifier,
        )
        return
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(orbSize + 58.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Warm glowing double ring + subtle acoustic feedback around the portrait
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = orbSize.toPx() / 2f

                // Ambient warm glow behind portrait
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ringColor.copy(alpha = if (orbState == VoiceOrbState.IDLE) 0.24f else 0.36f),
                            ringColor.copy(alpha = 0.09f),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = size.minDimension * 0.54f,
                    ),
                    radius = size.minDimension * 0.54f,
                    center = center,
                )

                // Outer double-ring halo matching reference portrait frame
                drawCircle(
                    color = ringColor.copy(alpha = 0.45f),
                    radius = baseRadius + 9.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.4.dp.toPx()),
                )

                when (orbState) {
                    VoiceOrbState.LISTENING -> {
                        val pulseRadius = baseRadius + 14.dp.toPx() + smoothedEnergy * 20.dp.toPx()
                        drawCircle(
                            color = ringColor.copy(alpha = 0.6f),
                            radius = pulseRadius,
                            center = center,
                            style = Stroke(width = 2.2.dp.toPx()),
                        )
                        val rippleRadius = baseRadius + 10.dp.toPx() + (waveProgress * 22.dp.toPx())
                        drawCircle(
                            color = ringColor.copy(alpha = (1f - waveProgress) * 0.4f),
                            radius = rippleRadius,
                            center = center,
                            style = Stroke(width = 1.5.dp.toPx()),
                        )
                    }

                    VoiceOrbState.SPEAKING -> {
                        val voicePulse = baseRadius + 14.dp.toPx() + smoothedEnergy * 22.dp.toPx()
                        drawCircle(
                            color = animatedMoodColor.copy(alpha = 0.65f),
                            radius = voicePulse,
                            center = center,
                            style = Stroke(width = 2.5.dp.toPx()),
                        )
                        val ring1 = baseRadius + 10.dp.toPx() + (waveProgress * 24.dp.toPx())
                        val ring2Progress = (waveProgress + 0.5f) % 1f
                        val ring2 = baseRadius + 10.dp.toPx() + (ring2Progress * 24.dp.toPx())
                        drawCircle(
                            color = animatedMoodColor.copy(alpha = (1f - waveProgress) * 0.45f),
                            radius = ring1,
                            center = center,
                            style = Stroke(width = 1.8.dp.toPx()),
                        )
                        drawCircle(
                            color = animatedMoodColor.copy(alpha = (1f - ring2Progress) * 0.32f),
                            radius = ring2,
                            center = center,
                            style = Stroke(width = 1.4.dp.toPx()),
                        )
                    }

                    VoiceOrbState.CONNECTING -> {
                        val arcRadius = baseRadius + 12.dp.toPx()
                        drawArc(
                            brush = Brush.sweepGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    tertiary,
                                    primary,
                                    Color.Transparent,
                                ),
                                center = center,
                            ),
                            startAngle = connectAngle,
                            sweepAngle = 210f,
                            useCenter = false,
                            topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                            size = Size(arcRadius * 2f, arcRadius * 2f),
                            style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }

                    VoiceOrbState.IDLE, VoiceOrbState.PAUSED -> Unit
                }
            }

            // Clean unobstructed circular portrait
            val interactionSource = remember { MutableInteractionSource() }
            Surface(
                modifier = Modifier
                    .size(orbSize)
                    .graphicsLayer {
                        scaleX = avatarScale
                        scaleY = avatarScale
                    }
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = ripple(bounded = true),
                        role = Role.Button,
                        onClick = onOrbClick,
                    )
                    .testTag("voice_orb_button"),
                shape = CircleShape,
                border = BorderStroke(2.2.dp, ringColor),
                shadowElevation = 10.dp,
            ) {
                if (customUiPhotoBitmap != null) {
                    Image(
                        bitmap = customUiPhotoBitmap,
                        contentDescription = stringResource(R.string.cd_sapna_orb),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Image(
                        painter = painterResource(id = R.drawable.img_sapna_avatar),
                        contentDescription = stringResource(R.string.cd_sapna_orb),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Side-by-side status badge ("Ready to talk") and "Talk to Sapna" pill row
        VoiceActionPillRow(
            orbState = orbState,
            statusText = statusText,
            dotColor = dotColor,
            ringColor = ringColor,
            smoothedEnergy = smoothedEnergy,
            waveProgress = waveProgress,
            onOrbClick = onOrbClick,
            onEndSession = onEndSession,
        )
    }
}

@Composable
private fun CompactVoiceLayout(
    orbState: VoiceOrbState,
    statusText: String,
    ringColor: Color,
    dotColor: Color,
    smoothedEnergy: Float,
    waveProgress: Float,
    onOrbClick: () -> Unit,
    onEndSession: () -> Unit,
    customUiPhotoBitmap: ImageBitmap? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Surface(
                    modifier = Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onOrbClick)
                        .testTag("voice_orb_button"),
                    shape = CircleShape,
                    border = BorderStroke(2.dp, ringColor),
                ) {
                    if (customUiPhotoBitmap != null) {
                        Image(
                            bitmap = customUiPhotoBitmap,
                            contentDescription = stringResource(R.string.cd_sapna_orb),
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.img_sapna_avatar),
                            contentDescription = stringResource(R.string.cd_sapna_orb),
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    AudioEqualizerBars(
                        energy = if (orbState == VoiceOrbState.LISTENING || orbState == VoiceOrbState.SPEAKING) {
                            smoothedEnergy.coerceAtLeast(0.25f)
                        } else {
                            0.12f
                        },
                        phase = waveProgress,
                        barColor = ringColor,
                        barCount = 12,
                    )
                }
            }

            VoiceActionPillRow(
                orbState = orbState,
                statusText = statusText,
                dotColor = dotColor,
                ringColor = ringColor,
                smoothedEnergy = smoothedEnergy,
                waveProgress = waveProgress,
                onOrbClick = onOrbClick,
                onEndSession = onEndSession,
            )
        }
    }
}

@Composable
private fun VoiceActionPillRow(
    orbState: VoiceOrbState,
    statusText: String,
    dotColor: Color,
    ringColor: Color,
    smoothedEnergy: Float,
    waveProgress: Float,
    onOrbClick: () -> Unit,
    onEndSession: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Status badge pill
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.testTag("voice_status_pill"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (orbState == VoiceOrbState.LISTENING || orbState == VoiceOrbState.SPEAKING) {
                    AudioEqualizerBars(
                        energy = smoothedEnergy,
                        phase = waveProgress,
                        barColor = ringColor,
                        barCount = 4,
                    )
                }
            }
        }

        // Primary Talk / Mic pause / End control pill(s)
        if (orbState == VoiceOrbState.IDLE) {
            Button(
                onClick = onOrbClick,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("start_voice_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_start_talking),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                )
            }
        } else {
            if (orbState != VoiceOrbState.CONNECTING) {
                FilledTonalButton(
                    onClick = onOrbClick,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("toggle_mic_button"),
                ) {
                    Icon(
                        imageVector = if (orbState == VoiceOrbState.PAUSED) {
                            Icons.Rounded.Mic
                        } else {
                            Icons.Rounded.MicOff
                        },
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (orbState == VoiceOrbState.PAUSED) {
                            stringResource(R.string.action_resume_mic)
                        } else {
                            stringResource(R.string.action_pause_mic)
                        },
                        maxLines = 1,
                    )
                }
            }

            FilledTonalIconButton(
                onClick = onEndSession,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("end_voice_session_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CallEnd,
                    contentDescription = stringResource(R.string.action_end_voice),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun AudioEqualizerBars(
    energy: Float,
    phase: Float,
    barColor: Color,
    barCount: Int = 4,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        for (i in 0 until barCount) {
            val offset = i * 0.85f
            val wave = ((sin((phase * Math.PI * 2) + offset) + 1.0) / 2.0).toFloat()
            val barHeight = (5f + (energy * 14f * (0.38f + 0.62f * wave))).dp
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(barHeight)
                    .clip(RoundedCornerShape(2.dp))
                    .background(barColor),
            )
        }
    }
}
