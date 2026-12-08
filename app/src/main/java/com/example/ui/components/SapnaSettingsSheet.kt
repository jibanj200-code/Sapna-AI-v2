package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewCompact
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.FindCameraMode
import com.example.model.FlashlightMode
import com.example.model.LanguagePreference
import com.example.model.SapnaPreferences
import com.example.model.SapnaThemeStyle
import com.example.model.SapnaUiLayout
import com.example.model.SapnaVoiceTone

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SapnaMenuSheet(
    preferences: SapnaPreferences,
    isDeviceCredentialSupported: Boolean,
    hasOverlayPermission: Boolean,
    flashlightMode: FlashlightMode,
    cameraMode: FindCameraMode,
    isFindRinging: Boolean,
    customUiPhotoBitmap: ImageBitmap?,
    customBackgroundPhotoBitmap: ImageBitmap?,
    onSelectUiLayout: (SapnaUiLayout) -> Unit,
    onSelectThemeStyle: (SapnaThemeStyle) -> Unit,
    onPickUiPhoto: () -> Unit,
    onResetUiPhoto: () -> Unit,
    onPickBackgroundPhoto: () -> Unit,
    onResetBackgroundPhoto: () -> Unit,
    onResetAllPhotos: () -> Unit,
    onOpenOverlayPermission: () -> Unit,
    onToggleAppLock: (Boolean) -> Unit,
    onSaveFallbackPin: (String, Boolean) -> Unit,
    onLockNow: () -> Unit,
    onSelectLanguage: (LanguagePreference) -> Unit,
    onSelectVoiceTone: (SapnaVoiceTone) -> Unit,
    onToggleSpeakerMuted: (Boolean) -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onStopAllFindTools: () -> Unit,
    onClearSession: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showPinEditor by rememberSaveable { mutableStateOf(false) }
    var pinDraft by rememberSaveable { mutableStateOf("") }
    var pinError by rememberSaveable { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(
                text = stringResource(R.string.action_menu),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            // 1. Change UI Option (Layout + Theme Switcher)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Change UI Option",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Text(
                    text = "Layout",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SapnaUiLayout.entries.forEach { layout ->
                        FilterChip(
                            selected = preferences.uiLayout == layout,
                            onClick = { onSelectUiLayout(layout) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (layout == SapnaUiLayout.AVATAR_VOICE) {
                                        Icons.Rounded.ViewAgenda
                                    } else {
                                        Icons.Rounded.ViewCompact
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(layout.label) },
                            modifier = Modifier.testTag("layout_chip_${layout.name.lowercase()}"),
                        )
                    }
                }

                Text(
                    text = "Theme",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SapnaThemeStyle.entries.forEach { style ->
                        val swatch = when (style) {
                            SapnaThemeStyle.TWILIGHT_DARK -> Color(0xFFF2AA93)
                            SapnaThemeStyle.MIDNIGHT_SAGE -> Color(0xFF91D4A7)
                            SapnaThemeStyle.IVORY_DAWN -> Color(0xFFFBF7F2)
                        }
                        FilterChip(
                            selected = preferences.themeStyle == style,
                            onClick = { onSelectThemeStyle(style) },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(swatch),
                                )
                            },
                            label = { Text(style.label) },
                            modifier = Modifier.testTag("theme_chip_${style.name.lowercase()}"),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = stringResource(R.string.menu_photos_heading),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val hasCustomUiPhoto = preferences.customUiPhotoPath.isNotBlank() && customUiPhotoBitmap != null
                val hasCustomBgPhoto = preferences.customBackgroundPhotoPath.isNotBlank() && customBackgroundPhotoBitmap != null

                PhotoOptionCard(
                    title = stringResource(R.string.menu_ui_photo_title),
                    subtitle = if (hasCustomUiPhoto) {
                        stringResource(R.string.menu_photo_custom_active)
                    } else {
                        stringResource(R.string.menu_ui_photo_default)
                    },
                    isCustom = hasCustomUiPhoto,
                    changeTag = "change_ui_photo_button",
                    resetTag = "reset_ui_photo_button",
                    onPick = onPickUiPhoto,
                    onReset = onResetUiPhoto,
                    thumbnail = {
                        Surface(
                            modifier = Modifier.size(48.dp),
                            shape = CircleShape,
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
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
                    },
                )

                PhotoOptionCard(
                    title = stringResource(R.string.menu_bg_photo_title),
                    subtitle = if (hasCustomBgPhoto) {
                        stringResource(R.string.menu_photo_custom_active)
                    } else {
                        stringResource(R.string.menu_bg_photo_default)
                    },
                    isCustom = hasCustomBgPhoto,
                    changeTag = "change_background_photo_button",
                    resetTag = "reset_background_photo_button",
                    onPick = onPickBackgroundPhoto,
                    onReset = onResetBackgroundPhoto,
                    thumbnail = {
                        Surface(
                            modifier = Modifier.size(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            if (customBackgroundPhotoBitmap != null) {
                                Image(
                                    bitmap = customBackgroundPhotoBitmap,
                                    contentDescription = stringResource(R.string.cd_custom_background),
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    MaterialTheme.colorScheme.background,
                                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                                    MaterialTheme.colorScheme.surface,
                                                )
                                            )
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Wallpaper,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    },
                )

                if (hasCustomUiPhoto || hasCustomBgPhoto) {
                    OutlinedButton(
                        onClick = onResetAllPhotos,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("reset_all_photos_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_reset_photos_default))
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 2. Lock Controls (all lock controls managed inside the Menu)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Lock Controls",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                    ) {
                        Text(
                            text = "App Lock",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (isDeviceCredentialSupported) {
                                "Protect Sapna AI with your device lock or fallback PIN"
                            } else {
                                "Protect Sapna AI with a 4+ digit fallback PIN"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = preferences.appLockEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled && !isDeviceCredentialSupported && preferences.fallbackPinHash.isBlank()) {
                                showPinEditor = true
                            }
                            onToggleAppLock(enabled)
                        },
                        modifier = Modifier.testTag("switch_app_lock"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            showPinEditor = !showPinEditor
                            pinError = null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("configure_fallback_pin_button"),
                    ) {
                        Text(
                            text = if (preferences.fallbackPinHash.isBlank()) {
                                "Set fallback PIN"
                            } else {
                                "Change PIN"
                            },
                            maxLines = 1,
                        )
                    }

                    FilledTonalButton(
                        onClick = {
                            onDismiss()
                            onLockNow()
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("lock_now_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.lock_now_label))
                    }
                }

                AnimatedVisibility(visible = showPinEditor) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = pinDraft,
                                onValueChange = { input ->
                                    pinDraft = input.filter { it.isDigit() }.take(8)
                                    pinError = null
                                },
                                label = { Text("Enter 4-8 digit fallback PIN") },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.NumberPassword,
                                    imeAction = ImeAction.Done,
                                ),
                                singleLine = true,
                                isError = pinError != null,
                                supportingText = pinError?.let { err -> { Text(err) } },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("menu_fallback_pin_input"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(onClick = {
                                    showPinEditor = false
                                    pinDraft = ""
                                    pinError = null
                                }) {
                                    Text("Cancel")
                                }
                                Button(
                                    onClick = {
                                        if (pinDraft.length < 4) {
                                            pinError = "Use at least 4 digits"
                                        } else {
                                            onSaveFallbackPin(pinDraft, true)
                                            pinDraft = ""
                                            pinError = null
                                            showPinEditor = false
                                        }
                                    },
                                    modifier = Modifier.testTag("menu_save_pin_button"),
                                ) {
                                    Text("Save PIN")
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 3. Voice & Language
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Conversation language",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LanguagePreference.entries.forEach { option ->
                        FilterChip(
                            selected = preferences.languagePreference == option,
                            onClick = { onSelectLanguage(option) },
                            label = { Text(option.label) },
                            modifier = Modifier.testTag("lang_chip_${option.name.lowercase()}"),
                        )
                    }
                }
                Text(
                    text = preferences.languagePreference.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Sapna's voice tone",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SapnaVoiceTone.entries.forEach { tone ->
                        val toneIcon = when (tone) {
                            SapnaVoiceTone.WARM -> Icons.Rounded.WbSunny
                            SapnaVoiceTone.LOVELY -> Icons.Rounded.Favorite
                            SapnaVoiceTone.GENTLE -> Icons.Rounded.Spa
                            SapnaVoiceTone.SMOOTH -> Icons.Rounded.AutoAwesome
                        }
                        FilterChip(
                            selected = preferences.voiceTone == tone,
                            onClick = { onSelectVoiceTone(tone) },
                            leadingIcon = {
                                Icon(
                                    imageVector = toneIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(tone.label) },
                            modifier = Modifier.testTag("tone_chip_${tone.name.lowercase()}"),
                        )
                    }
                }
                Text(
                    text = preferences.voiceTone.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                ) {
                    Text(
                        text = "Mute Sapna's audio",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Temporarily silence spoken replies while staying connected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = preferences.speakerMuted,
                    onCheckedChange = onToggleSpeakerMuted,
                    modifier = Modifier.testTag("switch_speaker_muted"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.menu_floating_bubble_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (hasOverlayPermission) {
                            stringResource(R.string.menu_floating_bubble_enabled)
                        } else {
                            stringResource(R.string.menu_floating_bubble_disabled)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasOverlayPermission) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                FilledTonalButton(
                    onClick = onOpenOverlayPermission,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("menu_overlay_permission_button"),
                ) {
                    Text(if (hasOverlayPermission) "Manage" else "Allow")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 4. Phone Control & Find Device
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhoneAndroid,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.menu_phone_control_heading),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.menu_wake_word_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (preferences.wakeWordEnabled) {
                                stringResource(R.string.menu_wake_word_desc_on)
                            } else {
                                stringResource(R.string.menu_wake_word_desc_off)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (preferences.wakeWordEnabled) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Switch(
                        checked = preferences.wakeWordEnabled,
                        onCheckedChange = onToggleWakeWord,
                        modifier = Modifier.testTag("switch_wake_word"),
                    )
                }

                if (flashlightMode != FlashlightMode.OFF || cameraMode != FindCameraMode.OFF || isFindRinging) {
                    FilledTonalButton(
                        onClick = onStopAllFindTools,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("menu_stop_all_find_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_stop_all_find))
                    }
                }

                Text(
                    text = "Everything runs automatically from one voice command—say \"Sapna activate\", \"Sapna find my phone\", \"Open WhatsApp\", or \"Volume up\" anytime.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedButton(
                onClick = {
                    onClearSession()
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("clear_session_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_new_session))
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SapnaBrainSheet(
    currentDetails: String,
    autoLearnBrain: Boolean,
    onToggleAutoLearnBrain: (Boolean) -> Unit,
    onSaveDetails: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var detailsDraft by rememberSaveable(currentDetails) { mutableStateOf(currentDetails) }

    val quickSuggestions = remember {
        listOf(
            "Talk with deep human warmth & feelings",
            "Speak mostly in natural Hinglish",
            "Remember what I share in daily talks",
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_brain),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp),
                )
                Text(
                    text = stringResource(R.string.brain_sheet_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Text(
                text = stringResource(R.string.brain_sheet_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.brain_auto_learn_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.brain_auto_learn_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (autoLearnBrain) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Switch(
                        checked = autoLearnBrain,
                        onCheckedChange = onToggleAutoLearnBrain,
                        modifier = Modifier.testTag("switch_auto_learn_brain"),
                    )
                }
            }

            OutlinedTextField(
                value = detailsDraft,
                onValueChange = { detailsDraft = it },
                placeholder = { Text(stringResource(R.string.brain_sheet_placeholder)) },
                minLines = 4,
                maxLines = 7,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sapna_brain_input"),
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                quickSuggestions.forEach { tip ->
                    FilterChip(
                        selected = detailsDraft.contains(tip, ignoreCase = true),
                        onClick = {
                            if (!detailsDraft.contains(tip, ignoreCase = true)) {
                                detailsDraft = if (detailsDraft.isBlank()) {
                                    "• $tip"
                                } else {
                                    "${detailsDraft.trim()}\n• $tip"
                                }
                            }
                        },
                        label = { Text(tip) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        detailsDraft = ""
                        onSaveDetails("")
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("clear_sapna_brain_button"),
                ) {
                    Text(stringResource(R.string.action_clear))
                }
                Button(
                    onClick = {
                        onSaveDetails(detailsDraft.trim())
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1.4f)
                        .minimumInteractiveComponentSize()
                        .testTag("save_sapna_brain_button"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PhotoOptionCard(
    title: String,
    subtitle: String,
    isCustom: Boolean,
    changeTag: String,
    resetTag: String,
    onPick: () -> Unit,
    onReset: () -> Unit,
    thumbnail: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            thumbnail()

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isCustom) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isCustom) {
                    TextButton(
                        onClick = onReset,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag(resetTag),
                    ) {
                        Text(stringResource(R.string.action_reset_photo))
                    }
                }
                FilledTonalButton(
                    onClick = onPick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag(changeTag),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_change_photo))
                }
            }
        }
    }
}

@Composable
fun SapnaLockScreen(
    isDeviceCredentialSupported: Boolean,
    hasFallbackPin: Boolean,
    lockError: String?,
    customUiPhotoBitmap: ImageBitmap? = null,
    onRequestDeviceUnlock: () -> Unit,
    onUnlockWithPin: (String) -> Boolean,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = true) {
        // Prevent bypassing the lock screen via the system back button.
    }

    var pinInput by rememberSaveable { mutableStateOf("") }
    var showPinForm by rememberSaveable(isDeviceCredentialSupported) {
        mutableStateOf(!isDeviceCredentialSupported)
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Surface(
                    modifier = Modifier.size(104.dp),
                    shape = CircleShape,
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                    shadowElevation = 8.dp,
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

                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )

                Text(
                    text = stringResource(R.string.lock_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = stringResource(R.string.lock_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                if (!lockError.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = lockError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }

                if (isDeviceCredentialSupported) {
                    Button(
                        onClick = {
                            onClearError()
                            onRequestDeviceUnlock()
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("device_unlock_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LockOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.lock_device_button))
                    }
                }

                if (isDeviceCredentialSupported && !showPinForm) {
                    TextButton(
                        onClick = {
                            onClearError()
                            showPinForm = true
                        },
                        modifier = Modifier.testTag("show_pin_unlock_button"),
                    ) {
                        Text(
                            text = if (hasFallbackPin) {
                                "Use Sapna fallback PIN instead"
                            } else {
                                "Set & unlock with a 4-digit PIN"
                            }
                        )
                    }
                }

                AnimatedVisibility(visible = showPinForm) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { value ->
                                pinInput = value.filter { it.isDigit() }.take(8)
                                onClearError()
                            },
                            label = {
                                Text(
                                    text = if (hasFallbackPin) {
                                        "Enter Sapna PIN"
                                    } else {
                                        "Create a 4+ digit PIN to unlock"
                                    }
                                )
                            },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.NumberPassword,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (onUnlockWithPin(pinInput)) {
                                        pinInput = ""
                                    }
                                }
                            ),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("fallback_pin_input"),
                        )

                        FilledTonalButton(
                            onClick = {
                                if (onUnlockWithPin(pinInput)) {
                                    pinInput = ""
                                }
                            },
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("unlock_pin_button"),
                        ) {
                            Text(stringResource(R.string.lock_pin_button))
                        }
                    }
                }
            }
        }
    }
}
