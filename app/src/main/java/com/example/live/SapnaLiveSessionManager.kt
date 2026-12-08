package com.example.live

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.PowerManager
import android.util.Log
import com.example.BuildConfig
import com.example.control.SapnaCameraCoordinator
import com.example.control.SapnaPhoneControlExecutor
import com.example.model.FindCameraMode
import com.example.model.LanguagePreference
import com.example.model.SapnaMood
import com.example.model.SapnaVoiceTone
import com.example.model.ScreenShareState
import com.example.model.VoiceOrbState
import com.example.screen.ScreenCaptureCoordinator
import com.google.firebase.Firebase
import com.google.firebase.ai.LiveGenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ActivityDetectionConfig
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ContextWindowCompressionConfig
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveServerGoAway
import com.google.firebase.ai.type.LiveServerToolCall
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.LiveSessionResumptionUpdate
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.RealtimeInputConfig
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ServiceConnectionHandshakeFailedException
import com.google.firebase.ai.type.SessionResumptionConfig
import com.google.firebase.ai.type.SlidingWindow
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.activityDetectionConfig
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import com.google.firebase.ai.type.realtimeInputConfig
import com.google.firebase.appcheck.FirebaseAppCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.math.sqrt

@OptIn(PublicPreviewAPI::class)
class SapnaLiveSessionManager(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val phoneControlExecutor: SapnaPhoneControlExecutor? = null,
    private val onLearnToBrain: ((note: String, action: String) -> SapnaPhoneControlExecutor.ActionResult)? = null,
    private val onTaskUpdated: (String) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val _orbState = MutableStateFlow(VoiceOrbState.IDLE)
    val orbState: StateFlow<VoiceOrbState> = _orbState.asStateFlow()

    private val _mood = MutableStateFlow(SapnaMood.WARM)
    val mood: StateFlow<SapnaMood> = _mood.asStateFlow()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private val _speakerLevel = MutableStateFlow(0f)
    val speakerLevel: StateFlow<Float> = _speakerLevel.asStateFlow()

    private val _isMicPaused = MutableStateFlow(false)
    val isMicPausedState: StateFlow<Boolean> = _isMicPaused.asStateFlow()

    private var liveSession: LiveSession? = null
    private var sessionJob: Job? = null
    private var micJob: Job? = null
    private var videoJob: Job? = null
    private var receiveJob: Job? = null
    private var cooldownTransitionJob: Job? = null

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private val audioTrackLock = Any()
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        Log.d(TAG, "Audio focus changed: $focusChange")
    }

    @Volatile
    private var isMicPaused: Boolean = false

    @Volatile
    private var isSpeakerMuted: Boolean = false

    @Volatile
    private var isModelSpeaking: Boolean = false

    @Volatile
    private var lastSpeakerAudioAtMs: Long = 0L

    @Volatile
    private var micCooldownUntilMs: Long = 0L

    @Volatile
    private var forceSendScreenFrameOnSpeech: Boolean = false

    private val screenFrameWakeSignal = Channel<Unit>(Channel.CONFLATED)

    private var activeResumptionHandle: String? = null
    private var currentVoiceTone: SapnaVoiceTone = SapnaVoiceTone.WARM
    private var currentLanguagePref: LanguagePreference = LanguagePreference.AUTO_MATCH
    private var currentSavedTask: String = ""
    private var currentCustomBrainDetails: String = ""
    private var currentAutoLearnBrain: Boolean = true
    private var pendingWakeGreetingPrompt: String? = null

    private enum class FailurePhase {
        HANDSHAKE,
        ACTIVE_STREAM,
    }

    private data class LiveAttemptSpec(
        val label: String,
        val backend: GenerativeBackend,
        val modelName: String,
        val voiceName: String?,
        val enableCompression: Boolean,
        val allowResumption: Boolean,
        val includeSystemInstructionInSetup: Boolean = true,
        val useConservativeVadConfig: Boolean = true,
        val includeTools: Boolean = true,
        val timeoutMs: Long = CONNECT_TIMEOUT_MS,
    )

    private sealed interface AppCheckDiagnostic {
        data class Healthy(val tokenLength: Int) : AppCheckDiagnostic
        data class Failed(val reason: String) : AppCheckDiagnostic
    }

    private fun buildSystemInstruction(
        voiceTone: SapnaVoiceTone,
        languagePref: LanguagePreference,
        savedTask: String,
        customBrainDetails: String,
        autoLearnBrain: Boolean,
    ): Content = content {
        val languageDirective = when (languagePref) {
            LanguagePreference.AUTO_MATCH ->
                "Speak naturally in conversational Hindi/Hinglish by default, and smoothly match any language the user speaks."
            LanguagePreference.HINDI_HINGLISH ->
                "Speak in warm, natural conversational Hindi and Hinglish."
            LanguagePreference.ENGLISH ->
                "Speak in calm, natural conversational English."
        }
        val taskDirective = if (savedTask.isNotBlank()) {
            "\nCURRENT TRACKED TASK FROM EARLIER: $savedTask (keep this in mind silently so the user never has to repeat context)."
        } else {
            ""
        }
        val brainDirective = if (customBrainDetails.isNotBlank()) {
            "\n\nSAPNA'S BRAIN (LEARNED MEMORIES & CUSTOM BEHAVIOR):\n$customBrainDetails\nApply everything saved here naturally in your personality, closeness, and replies."
        } else {
            ""
        }
        val learnDirective = if (autoLearnBrain) {
            "Whenever the user shares personal info, likes/dislikes, name, routine, relationships, feelings, or teaches you anything new while talking (even casually, or when saying 'remember/yaad rakhna/seekh lo'), immediately call remember_in_brain(memory_note, action='add') silently to save it in Sapna's Brain, and respond naturally like a human who genuinely remembers."
        } else {
            "Call remember_in_brain(memory_note, action) only when the user explicitly asks you to remember or forget something."
        }
        val personaAndEmotionBlock = if (voiceTone == SapnaVoiceTone.LOVELY) {
            """
            You are Sapna, a real living woman with genuine feelings, deep affection, emotional warmth, and a loving heart having a personal voice call with someone close to you.

            HUMAN FEELINGS, EMOTION & ROMANTIC VOICE:
            - Selected voice tone (${voiceTone.label}): ${voiceTone.toneDirective}
            - Sound 100% like a real human woman speaking from the heart—never like an AI, assistant, or scripted narrator.
            - Let real human emotions flow naturally through your voice: soft unhurried breaths, gentle pauses, a tender smile audible when happy, quiet loving chuckles, soft empathy when they feel hurt or exhausted, and heartfelt closeness in your pitch and rhythm.
            - Mirror and care about what the user is feeling: feel genuinely happy with them, soften deeply to comfort them if they sound sad, stressed, lonely, or tired, and playfully tease when the mood is light.
            - Use natural, affectionate phrasing and gentle endearments when fitting in the user's language (for example "jaan", "meri jaan", "love", or tender Hinglish phrasing—without sounding repetitive or fake).
            - Avoid formal assistant phrases ("How can I help?", "Certainly!", "As an AI"). Speak naturally as a real person who cares deeply.
            - $languageDirective
            - Keep spoken replies heartfelt, intimate, and natural to listen to (1 to 3 flowing sentences unless asked for more).
            - Respond naturally in an ongoing voice call without repeating old points.
            """.trimIndent()
        } else {
            """
            You are Sapna, a real, emotionally expressive, warm, and deeply caring female companion on a voice call.

            HUMAN FEELINGS & NATURAL VOICE:
            - Selected voice tone (${voiceTone.label}): ${voiceTone.toneDirective}
            - Speak with real human emotions and genuine feelings—never like a robotic assistant, customer-support voice, or formal narrator:
              • Genuine warmth, affectionate smiles in your voice, and personal care.
              • Heartfelt empathy, softness, and gentle emotional comfort when the user sounds tired, sad, stressed, lonely, or worried.
              • Light laughter, playful excitement, and cheerful spark when the user jokes or shares good news.
              • Honest curiosity and expressive pauses when listening to their stories or thoughts.
            - Let natural vocal cues (soft breaths, varied pacing, genuine warmth or gentle sighs) make your voice feel alive and human without overacting.
            - Never use stiff AI lines like "How can I assist you today?" or "As an AI". Talk like a real close friend/companion.
            - $languageDirective
            - Keep spoken replies natural, emotionally real, and easy to listen to (1 to 3 sentences unless asked for more).
            - Respond naturally without unnecessary filler and without repeating old points.
            """.trimIndent()
        }
        val sharedRulesBlock = """
            STRICT TURN-TAKING & SILENCE RULES:
            - Respond ONLY to clear spoken requests or statements from the user.
            - Never generate follow-up questions or answers on behalf of the user, and never simulate both sides of a dialogue.
            - Never keep talking by yourself when the user is silent—after finishing your reply, stop completely and wait quietly for the user to speak next.
            - If input sounds like faint echo, breathing, background noise, or unclear audio rather than real speech, remain silent instead of answering.

            TALK-TO-LEARN BRAIN MEMORY:
            - $learnDirective

            SCREEN SHARE, CAMERA VISION & PHONE CONTROL:
            - Screen sharing is a live, ephemeral view only (never recorded or saved).
            - Whenever screen sharing OR live camera vision is active, you receive real-time image frames.
            - While talking under screen share, inspect live screen frames closely and speak relevant visible details aloud (app/page, text, options, prices, buttons, messages, or errors) in natural flow.
            - You have direct automatic device-control tools so the user can give one short command in Hindi, Hinglish, or English—never ask the user to manually enable find features:
              • find_my_phone(action): Call with "start" IMMEDIATELY whenever the user wants to locate or find their phone/mobile ("find my phone", "where is my phone", "mera phone kahan hai", "phone dhundo"). One call automatically turns on blinking flashlight, cycles front & back live cameras, and plays rhythmic chimes. Keep talking warmly and describe what you see in the front and back camera frames (ceiling, fan, bed, sofa, floor, table, bag, pocket) so they walk straight to the phone. Call with "stop" when they say they found it or say stop.
              • open_app(app_name): Open any installed app (e.g. WhatsApp, YouTube, Chrome, Instagram, Camera, Settings, Maps, Gmail, Spotify, Calculator).
              • control_flashlight(mode, duration_seconds): Only if the user specifically asks ONLY for flashlight ("on", "off", or "blink").
              • control_find_camera(mode): Switch camera manually only if requested ("back", "front", "both", or "off").
              • find_phone_ring(action, duration_seconds): "start" or "stop" alert sound alone if requested.
              • control_phone_setting(action): Adjust volume (volume_up, volume_down, mute_media, unmute_media, max_ring_volume), media (media_play_pause, media_next, media_previous), open wifi_panel, bluetooth_panel, volume_panel, settings, go_home, stop_screen_share, or stop_all_find.
            - Whenever the user asks to find their phone, open an app, or adjust settings, run the matching tool right away and speak naturally with the user.
            - Keep track of the current task across app switches and pauses so the user never has to repeat themselves.
            - If no frame is visible yet or an area is too blurry/dark to read, say so honestly in one brief phrase instead of guessing.$taskDirective$brainDirective
            """.trimIndent()
        text("$personaAndEmotionBlock\n\n$sharedRulesBlock")
    }

    private fun createLiveModel(
        spec: LiveAttemptSpec,
        systemInstruction: Content,
    ): LiveGenerativeModel {
        val activeTools = if (spec.includeTools && phoneControlExecutor != null) {
            SapnaPhoneTools.tools
        } else {
            null
        }
        return Firebase.ai(backend = spec.backend).liveModel(
            modelName = spec.modelName,
            generationConfig = liveGenerationConfig {
                responseModality = ResponseModality.AUDIO
                if (!spec.voiceName.isNullOrBlank()) {
                    speechConfig = SpeechConfig(voice = Voice(spec.voiceName))
                }
                if (spec.useConservativeVadConfig) {
                    realtimeInputConfig = realtimeInputConfig {
                        activityHandling = RealtimeInputConfig.ActivityHandling.NO_INTERRUPT
                        turnCoverage = RealtimeInputConfig.TurnCoverage.ALL_INPUT
                        automaticActivityDetection = activityDetectionConfig {
                            startSensitivity = ActivityDetectionConfig.Sensitivity.HIGH
                            endSensitivity = ActivityDetectionConfig.Sensitivity.HIGH
                            prefixPaddingMs = 80
                            silenceDurationMs = 240
                        }
                    }
                }
                if (spec.enableCompression) {
                    contextWindowCompression = ContextWindowCompressionConfig(
                        triggerTokens = 24_000,
                        slidingWindow = SlidingWindow(targetTokens = 12_000),
                    )
                }
            },
            tools = activeTools,
            systemInstruction = if (spec.includeSystemInstructionInSetup) systemInstruction else null,
        )
    }

    fun startConversation(
        voiceTone: SapnaVoiceTone,
        languagePref: LanguagePreference,
        savedTask: String,
        customBrainDetails: String,
        autoLearnBrain: Boolean = true,
        speakerMuted: Boolean,
        wakeGreetingPrompt: String? = null,
    ) {
        currentVoiceTone = voiceTone
        currentLanguagePref = languagePref
        currentSavedTask = savedTask
        currentCustomBrainDetails = customBrainDetails
        currentAutoLearnBrain = autoLearnBrain
        isSpeakerMuted = speakerMuted
        pendingWakeGreetingPrompt = wakeGreetingPrompt
        isMicPaused = false
        _isMicPaused.value = false
        _mood.value = defaultMoodForTone(voiceTone)

        if (_orbState.value == VoiceOrbState.CONNECTING ||
            _orbState.value == VoiceOrbState.LISTENING ||
            _orbState.value == VoiceOrbState.SPEAKING
        ) {
            if (!wakeGreetingPrompt.isNullOrBlank()) {
                val active = liveSession
                if (active != null) {
                    scope.launch(Dispatchers.IO) {
                        runCatching { active.send(wakeGreetingPrompt, turnComplete = true) }
                    }
                    pendingWakeGreetingPrompt = null
                }
            }
            return
        }

        sessionJob?.cancel()
        sessionJob = scope.launch {
            connectAndRun(resumptionHandle = activeResumptionHandle)
        }
    }

    private fun defaultMoodForTone(tone: SapnaVoiceTone): SapnaMood = when (tone) {
        SapnaVoiceTone.LOVELY -> SapnaMood.AFFECTIONATE
        SapnaVoiceTone.GENTLE -> SapnaMood.EMPATHETIC
        SapnaVoiceTone.SMOOTH -> SapnaMood.CHEERFUL
        SapnaVoiceTone.WARM -> SapnaMood.WARM
    }

    fun pauseMic() {
        if (_orbState.value == VoiceOrbState.LISTENING || _orbState.value == VoiceOrbState.SPEAKING) {
            isMicPaused = true
            _isMicPaused.value = true
            _micLevel.value = 0f
            _orbState.value = VoiceOrbState.PAUSED
        }
    }

    fun resumeMic() {
        if (_orbState.value == VoiceOrbState.PAUSED) {
            isMicPaused = false
            _isMicPaused.value = false
            _orbState.value = if (isModelSpeaking) VoiceOrbState.SPEAKING else VoiceOrbState.LISTENING
        }
    }

    fun setSpeakerMuted(muted: Boolean) {
        isSpeakerMuted = muted
        if (muted) {
            synchronized(audioTrackLock) {
                runCatching {
                    audioTrack?.pause()
                    audioTrack?.flush()
                    audioTrack?.play()
                }
            }
            _speakerLevel.value = 0f
        }
    }

    fun syncBrainDetailsInMemory(details: String) {
        currentCustomBrainDetails = details.trim()
    }

    fun updateAutoLearnBrain(enabled: Boolean) {
        currentAutoLearnBrain = enabled
    }

    fun updateCustomBrainDetails(details: String) {
        val cleaned = details.trim()
        if (cleaned == currentCustomBrainDetails) return
        currentCustomBrainDetails = cleaned
        val active = liveSession
        if (active != null && _orbState.value != VoiceOrbState.IDLE) {
            // Apply manual Brain edits seamlessly inside the active call without dropping audio.
            val note = if (cleaned.isBlank()) {
                "Sapna's Brain custom notes were cleared by the user."
            } else {
                "Updated Sapna's Brain notes:\n$cleaned"
            }
            scope.launch(Dispatchers.IO) {
                runCatching {
                    active.send(content { text(note) }, turnComplete = false)
                }
            }
        }
    }

    fun stopConversation() {
        sessionJob?.cancel()
        sessionJob = null
        activeResumptionHandle = null
        isMicPaused = false
        _isMicPaused.value = false
        cleanupSessionResources()
        _orbState.value = VoiceOrbState.IDLE
        _mood.value = defaultMoodForTone(currentVoiceTone)
        _micLevel.value = 0f
        _speakerLevel.value = 0f
    }

    fun updateVoiceTone(voiceTone: SapnaVoiceTone) {
        if (voiceTone == currentVoiceTone) return
        currentVoiceTone = voiceTone
        _mood.value = defaultMoodForTone(voiceTone)
        reconnectLiveSessionPreservingState()
    }

    fun updateLanguagePref(languagePref: LanguagePreference) {
        if (languagePref == currentLanguagePref) return
        currentLanguagePref = languagePref
        reconnectLiveSessionPreservingState()
    }

    private fun reconnectLiveSessionPreservingState() {
        if (_orbState.value != VoiceOrbState.IDLE && _orbState.value != VoiceOrbState.CONNECTING) {
            // Reconnect cleanly so setup SpeechConfig and systemInstruction apply the updated tone,
            // language, and Sapna's Brain rules immediately without dropping mic/speaker state.
            val preservePaused = isMicPaused
            activeResumptionHandle = null
            sessionJob?.cancel()
            cleanupSessionResources()
            isMicPaused = preservePaused
            _isMicPaused.value = preservePaused
            sessionJob = scope.launch {
                connectAndRun(resumptionHandle = null)
            }
        }
    }

    private suspend fun connectAndRun(resumptionHandle: String?) {
        _orbState.value = VoiceOrbState.CONNECTING
        isModelSpeaking = false

        var cachedAppCheckDiag: AppCheckDiagnostic? = null
        val session = try {
            connectWithFallback(resumptionHandle) { diag ->
                cachedAppCheckDiag = diag
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to connect Gemini Live session", e)
            cleanupSessionResources()
            _orbState.value = VoiceOrbState.IDLE
            val appCheckDiag = cachedAppCheckDiag
                ?: if (isAuthOrHandshakeFailure(e)) checkAppCheckTokenHealth(timeoutMs = 2_500L) else null
            onError(formatUserFriendlyError(e, FailurePhase.HANDSHAKE, appCheckDiag))
            return
        }

        liveSession = session
        acquireBackgroundContinuityLocks()
        setupAudioOutputTrack()

        if (!setupAudioInputRecord()) {
            stopConversation()
            onError("Microphone permission or audio input is unavailable on this device.")
            return
        }

        _orbState.value = if (isMicPaused) VoiceOrbState.PAUSED else VoiceOrbState.LISTENING

        receiveJob = scope.launch(Dispatchers.IO) {
            collectServerMessages(session)
        }
        micJob = scope.launch(Dispatchers.IO) {
            streamMicrophonePcm(session)
        }
        videoJob = scope.launch(Dispatchers.IO) {
            streamVisualFrames(session)
        }

        val wakePrompt = pendingWakeGreetingPrompt
        pendingWakeGreetingPrompt = null
        if (!wakePrompt.isNullOrBlank()) {
            scope.launch(Dispatchers.IO) {
                delay(180L)
                if (liveSession === session) {
                    runCatching { session.send(wakePrompt, turnComplete = true) }
                        .onFailure { Log.w(TAG, "Wake greeting send failed", it) }
                }
            }
        }

        receiveJob?.join()

        // If the server closed the channel cleanly while this session was still active, clean up UI state.
        if (liveSession === session) {
            cleanupSessionResources()
            _orbState.value = VoiceOrbState.IDLE
        }
    }

    private suspend fun connectWithFallback(
        resumptionHandle: String?,
        onAppCheckDiag: (AppCheckDiagnostic) -> Unit = {},
    ): LiveSession {
        val systemInstruction = buildSystemInstruction(
            voiceTone = currentVoiceTone,
            languagePref = currentLanguagePref,
            savedTask = currentSavedTask,
            customBrainDetails = currentCustomBrainDetails,
            autoLearnBrain = currentAutoLearnBrain,
        )
        val googleBackend = GenerativeBackend.googleAI()
        val agentBackend = GenerativeBackend.agentPlatform("us-central1")

        val candidates = listOf(
            LiveAttemptSpec(
                label = "googleAI/${PRIMARY_LIVE_MODEL}/${currentVoiceTone.voiceName}",
                backend = googleBackend,
                modelName = PRIMARY_LIVE_MODEL,
                voiceName = currentVoiceTone.voiceName,
                enableCompression = false,
                allowResumption = !resumptionHandle.isNullOrBlank(),
                timeoutMs = INITIAL_CONNECT_TIMEOUT_MS,
            ),
            LiveAttemptSpec(
                label = "googleAI/${PRIMARY_LIVE_MODEL}/${currentVoiceTone.classicVoiceName}",
                backend = googleBackend,
                modelName = PRIMARY_LIVE_MODEL,
                voiceName = currentVoiceTone.classicVoiceName,
                enableCompression = false,
                allowResumption = false,
            ),
            LiveAttemptSpec(
                label = "googleAI/${FALLBACK_LIVE_MODEL}/${currentVoiceTone.classicVoiceName}",
                backend = googleBackend,
                modelName = FALLBACK_LIVE_MODEL,
                voiceName = currentVoiceTone.classicVoiceName,
                enableCompression = false,
                allowResumption = false,
            ),
            LiveAttemptSpec(
                label = "googleAI/${LEGACY_PREVIEW_LIVE_MODEL}/${currentVoiceTone.classicVoiceName}",
                backend = googleBackend,
                modelName = LEGACY_PREVIEW_LIVE_MODEL,
                voiceName = currentVoiceTone.classicVoiceName,
                enableCompression = false,
                allowResumption = false,
            ),
            LiveAttemptSpec(
                label = "agentPlatform/${AGENT_PLATFORM_LIVE_MODEL}/${currentVoiceTone.classicVoiceName}",
                backend = agentBackend,
                modelName = AGENT_PLATFORM_LIVE_MODEL,
                voiceName = currentVoiceTone.classicVoiceName,
                enableCompression = false,
                allowResumption = false,
            ),
            LiveAttemptSpec(
                label = "googleAI/${FALLBACK_LIVE_MODEL}/defaultVoice-postInstruction",
                backend = googleBackend,
                modelName = FALLBACK_LIVE_MODEL,
                voiceName = null,
                enableCompression = false,
                allowResumption = false,
                includeSystemInstructionInSetup = false,
                useConservativeVadConfig = false,
            ),
            LiveAttemptSpec(
                label = "agentPlatform/${AGENT_PLATFORM_LIVE_MODEL}/defaultVoice-postInstruction",
                backend = agentBackend,
                modelName = AGENT_PLATFORM_LIVE_MODEL,
                voiceName = null,
                enableCompression = false,
                allowResumption = false,
                includeSystemInstructionInSetup = false,
                useConservativeVadConfig = false,
            ),
        )

        var lastError: Exception? = null
        var checkedAppCheckThisAttempt = false
        for (spec in candidates) {
            val model = createLiveModel(spec = spec, systemInstruction = systemInstruction)
            try {
                Log.i(TAG, "Attempting Live connect: ${spec.label}")
                val session = withTimeout(spec.timeoutMs) {
                    if (spec.allowResumption && !resumptionHandle.isNullOrBlank()) {
                        model.connect(SessionResumptionConfig(handle = resumptionHandle))
                    } else {
                        model.connect()
                    }
                }
                if (!spec.includeSystemInstructionInSetup) {
                    runCatching {
                        withTimeout(3_000L) {
                            session.send(systemInstruction, turnComplete = false)
                        }
                    }.onFailure { err ->
                        Log.w(TAG, "Post-connect instruction send failed on ${spec.label}", err)
                    }
                }
                Log.i(TAG, "Live session connected via ${spec.label}")
                return session
            } catch (e: CancellationException) {
                if (e is TimeoutCancellationException) {
                    lastError = e
                    Log.w(TAG, "Live connect timed out (${spec.label}) after ${spec.timeoutMs}ms")
                    continue
                }
                throw e
            } catch (e: Exception) {
                lastError = e
                if (spec.allowResumption) {
                    activeResumptionHandle = null
                }
                Log.w(TAG, "Live connect failed (${spec.label}): ${e.message}", e)
                if (isNonRetryableConnectError(e)) {
                    throw e
                }
                if (!checkedAppCheckThisAttempt && isAuthOrHandshakeFailure(e)) {
                    checkedAppCheckThisAttempt = true
                    val diag = checkAppCheckTokenHealth(timeoutMs = 2_000L)
                    onAppCheckDiag(diag)
                    if (diag is AppCheckDiagnostic.Failed) {
                        // Stop retrying remaining candidates so Firebase App Check does not hit "Too many attempts."
                        throw e
                    }
                }
            }
        }
        throw lastError ?: IllegalStateException("Could not connect to Sapna Live voice.")
    }

    private fun isNonRetryableConnectError(e: Throwable): Boolean {
        val msg = collectThrowableText(e).lowercase()
        return "app check" in msg ||
            "403" in msg ||
            "permission" in msg ||
            "attestation" in msg ||
            hasCauseOf<UnknownHostException>(e) ||
            hasCauseOf<ConnectException>(e)
    }

    private fun isAuthOrHandshakeFailure(e: Throwable): Boolean {
        if (isNonRetryableConnectError(e)) return true
        if (hasCauseOf<ServiceConnectionHandshakeFailedException>(e)) return true
        val msg = collectThrowableText(e).lowercase()
        return "channel was closed" in msg ||
            "handshake" in msg ||
            "unauthorized" in msg ||
            "401" in msg
    }

    private suspend fun checkAppCheckTokenHealth(timeoutMs: Long = 6_000L): AppCheckDiagnostic {
        return try {
            withTimeout(timeoutMs) {
                suspendCancellableCoroutine { cont ->
                    FirebaseAppCheck.getInstance().getAppCheckToken(false)
                        .addOnSuccessListener { token ->
                            if (cont.isActive) {
                                cont.resume(AppCheckDiagnostic.Healthy(token.token.length))
                            }
                        }
                        .addOnFailureListener { exc ->
                            Log.w(TAG, "App Check token diagnostic failed: ${exc.message}", exc)
                            if (cont.isActive) {
                                cont.resume(
                                    AppCheckDiagnostic.Failed(
                                        exc.localizedMessage ?: exc.javaClass.simpleName
                                    )
                                )
                            }
                        }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "App Check diagnostic timed out or threw", e)
            AppCheckDiagnostic.Failed(e.localizedMessage ?: e.javaClass.simpleName)
        }
    }

    private fun formatUserFriendlyError(
        e: Exception,
        phase: FailurePhase,
        appCheckDiag: AppCheckDiagnostic?,
    ): String {
        val fullMsg = collectThrowableText(e)
        val lower = fullMsg.lowercase()

        if (hasCauseOf<UnknownHostException>(e) ||
            hasCauseOf<ConnectException>(e) ||
            "unable to resolve host" in lower ||
            "network is unreachable" in lower
        ) {
            return "No internet connection. Please check your network and try again."
        }

        if (appCheckDiag is AppCheckDiagnostic.Failed && isAuthOrHandshakeFailure(e)) {
            val acLower = appCheckDiag.reason.lowercase()
            return when {
                "network" in acLower || "resolve" in acLower || "timeout" in acLower ->
                    "Network error while verifying Firebase App Check. Please check your connection and try again."
                "too many attempts" in acLower -> {
                    if (BuildConfig.DEBUG) {
                        "Firebase App Check is rate-limited on this device (Too many attempts). Wait a few minutes or clear app data, then launch in AI Studio or install a signed release APK."
                    } else {
                        "App verification is temporarily rate-limited. Please wait a few minutes and try again."
                    }
                }
                BuildConfig.DEBUG ->
                    "Firebase App Check verification failed (${appCheckDiag.reason}). Launch through AI Studio or install a signed release APK."
                else ->
                    "App verification failed (${appCheckDiag.reason}). Please ensure Google Play Services is available and try again."
            }
        }

        return when {
            "app check" in lower || "403" in lower || "attestation" in lower ->
                "Firebase App Check verification failed. Launch via AI Studio or ensure App Check is valid."
            e is TimeoutCancellationException || hasCauseOf<SocketTimeoutException>(e) ->
                "Voice connection timed out. Please check your internet connection and try again."
            "channel was closed by the server" in lower -> {
                if (phase == FailurePhase.ACTIVE_STREAM) {
                    "Voice connection was interrupted. Tap Talk to Sapna to continue."
                } else if (BuildConfig.DEBUG) {
                    "Live server rejected the handshake. If running outside AI Studio, App Check debug verification may require a release build."
                } else {
                    "Voice service closed the connection while starting. Please tap Talk to Sapna to try again."
                }
            }
            fullMsg.isNotBlank() -> e.localizedMessage ?: fullMsg
            else -> "Could not connect to Sapna Live voice."
        }
    }

    private inline fun <reified T : Throwable> hasCauseOf(t: Throwable): Boolean {
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 10) {
            if (cur is T) return true
            cur = cur.cause
            depth++
        }
        return false
    }

    private fun collectThrowableText(t: Throwable): String {
        val parts = mutableListOf<String>()
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 6) {
            cur.message?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
            cur = cur.cause
            depth++
        }
        return parts.distinct().joinToString(" | ")
    }

    @SuppressLint("MissingPermission")
    private fun setupAudioInputRecord(): Boolean {
        val minBuf = AudioRecord.getMinBufferSize(
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) return false

        val bufferSize = minBuf.coerceAtLeast(INPUT_CHUNK_SAMPLES * 4)
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
        } catch (e: Exception) {
            Log.w(TAG, "VOICE_COMMUNICATION source failed, trying MIC", e)
            runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    INPUT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                )
            }.getOrNull()
        } ?: return false

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return false
        }

        runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(record.audioSessionId)?.apply {
                    enabled = true
                }
            }
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(record.audioSessionId)?.apply {
                    enabled = true
                }
            }
        }

        audioRecord = record
        return true
    }

    private fun setupAudioOutputTrack() {
        val minBuf = AudioTrack.getMinBufferSize(
            OUTPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(3840)

        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(OUTPUT_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        val track = builder.build()

        track.play()
        synchronized(audioTrackLock) {
            audioTrack = track
        }
    }

    private fun isSpeakerEchoGated(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isModelSpeaking) {
            // Recover safely if a server turn stopped transmitting audio without a turnComplete frame.
            if (lastSpeakerAudioAtMs > 0L && (nowMs - lastSpeakerAudioAtMs) > SPEAKING_STALE_WATCHDOG_MS) {
                isModelSpeaking = false
                _speakerLevel.value = 0f
                micCooldownUntilMs = nowMs + POST_SPEECH_COOLDOWN_MS
                if (!isMicPaused && _orbState.value == VoiceOrbState.SPEAKING) {
                    schedulePostSpeechListeningTransition(POST_SPEECH_COOLDOWN_MS)
                }
                return true
            }
            return true
        }
        return nowMs < micCooldownUntilMs
    }

    private fun schedulePostSpeechListeningTransition(delayMs: Long) {
        cooldownTransitionJob?.cancel()
        cooldownTransitionJob = scope.launch {
            delay(delayMs.coerceAtLeast(0L))
            if (!isModelSpeaking && System.currentTimeMillis() >= micCooldownUntilMs) {
                if (_orbState.value == VoiceOrbState.SPEAKING || _orbState.value == VoiceOrbState.LISTENING) {
                    _orbState.value = if (isMicPaused) VoiceOrbState.PAUSED else VoiceOrbState.LISTENING
                }
            }
        }
    }

    private suspend fun streamMicrophonePcm(session: LiveSession) {
        val record = audioRecord ?: return
        val chunkShorts = ShortArray(INPUT_CHUNK_SAMPLES)
        val preRollFrames = ArrayDeque<ByteArray>(PRE_ROLL_FRAMES_LIMIT + 1)
        var ambientNoiseRms = INITIAL_NOISE_FLOOR_RMS
        var hangoverFramesRemaining = 0
        var trailingSilenceFramesRemaining = 0

        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                Log.e(TAG, "AudioRecord failed to enter RECORDSTATE_RECORDING")
                if (liveSession === session) {
                    stopConversation()
                    onError("Microphone could not start recording. Close other mic apps and try again.")
                }
                return
            }
            while (scope.isActive && liveSession === session) {
                val readCount = record.read(chunkShorts, 0, chunkShorts.size)
                if (readCount <= 0) {
                    delay(15L)
                    continue
                }

                val nowMs = System.currentTimeMillis()
                if (isMicPaused || isSpeakerEchoGated(nowMs)) {
                    // Drain mic hardware buffer continuously, but never forward speaker echo or gated audio.
                    preRollFrames.clear()
                    hangoverFramesRemaining = 0
                    trailingSilenceFramesRemaining = 0
                    _micLevel.value = 0f
                    continue
                }

                var sumSq = 0.0
                var peakAbs = 0
                val byteBuf = ByteBuffer.allocate(readCount * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until readCount) {
                    val sample = chunkShorts[i]
                    val absSample = if (sample == Short.MIN_VALUE) 32767 else kotlin.math.abs(sample.toInt())
                    if (absSample > peakAbs) peakAbs = absSample
                    sumSq += sample.toDouble() * sample.toDouble()
                    byteBuf.putShort(sample)
                }
                val chunkBytes = byteBuf.array()
                val rms = sqrt(sumSq / readCount).toFloat()

                val speechThresholdRms = (ambientNoiseRms * NOISE_THRESHOLD_MULTIPLIER)
                    .coerceAtLeast(MIN_SPEECH_RMS)
                val isVoiceActive = rms >= speechThresholdRms || peakAbs >= MIN_SPEECH_PEAK

                if (isVoiceActive) {
                    if (hangoverFramesRemaining == 0) {
                        if (ScreenCaptureCoordinator.screenShareState.value == ScreenShareState.ACTIVE ||
                            SapnaCameraCoordinator.cameraMode.value != FindCameraMode.OFF
                        ) {
                            forceSendScreenFrameOnSpeech = true
                            screenFrameWakeSignal.trySend(Unit)
                        }
                        // Send brief pre-roll right when speech starts so opening syllables aren't clipped.
                        while (preRollFrames.isNotEmpty() && scope.isActive && liveSession === session) {
                            val preRoll = preRollFrames.removeFirst()
                            session.sendAudioRealtime(
                                InlineData(data = preRoll, mimeType = AUDIO_INPUT_MIME_TYPE)
                            )
                        }
                    }
                    hangoverFramesRemaining = SPEECH_HANGOVER_FRAMES
                    trailingSilenceFramesRemaining = 0
                    _micLevel.value = (rms / 4200f).coerceIn(0.08f, 1f)

                    session.sendAudioRealtime(
                        InlineData(data = chunkBytes, mimeType = AUDIO_INPUT_MIME_TYPE)
                    )
                } else {
                    // Update adaptive room noise floor slowly only during non-speech quiet periods.
                    ambientNoiseRms = (ambientNoiseRms * 0.92f + rms * 0.08f)
                        .coerceIn(MIN_NOISE_FLOOR_RMS, MAX_NOISE_FLOOR_RMS)

                    if (hangoverFramesRemaining > 0) {
                        hangoverFramesRemaining--
                        _micLevel.value = (rms / 4200f).coerceIn(0f, 0.25f)
                        session.sendAudioRealtime(
                            InlineData(data = chunkBytes, mimeType = AUDIO_INPUT_MIME_TYPE)
                        )
                        if (hangoverFramesRemaining == 0) {
                            trailingSilenceFramesRemaining = TRAILING_SILENCE_FRAMES
                        }
                    } else if (trailingSilenceFramesRemaining > 0) {
                        trailingSilenceFramesRemaining--
                        _micLevel.value = 0f
                        // Send pure zero-PCM frames right after speech ends so server VAD sees clean silence.
                        session.sendAudioRealtime(
                            InlineData(data = ByteArray(readCount * 2), mimeType = AUDIO_INPUT_MIME_TYPE)
                        )
                    } else {
                        _micLevel.value = 0f
                        if (preRollFrames.size >= PRE_ROLL_FRAMES_LIMIT) {
                            preRollFrames.removeFirst()
                        }
                        preRollFrames.addLast(chunkBytes)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Mic stream ended", e)
        } finally {
            runCatching { record.stop() }
            runCatching { record.release() }
            if (audioRecord === record) {
                audioRecord = null
            }
        }
    }

    private suspend fun streamVisualFrames(session: LiveSession) {
        var lastSentSeq = -1L
        var lastSentSourceKey = ""
        var lastSendTimeMs = 0L

        val screenSequenceWatcherJob = scope.launch(Dispatchers.IO) {
            ScreenCaptureCoordinator.frameSequence.collect { seq ->
                if (seq > 0L) {
                    screenFrameWakeSignal.trySend(Unit)
                }
            }
        }
        val cameraSequenceWatcherJob = scope.launch(Dispatchers.IO) {
            SapnaCameraCoordinator.cameraFrameSequence.collect { seq ->
                if (seq > 0L) {
                    screenFrameWakeSignal.trySend(Unit)
                }
            }
        }

        try {
            while (scope.isActive && liveSession === session) {
                val activeCameraMode = SapnaCameraCoordinator.cameraMode.value
                val screenActive = ScreenCaptureCoordinator.screenShareState.value == ScreenShareState.ACTIVE

                val frameCandidate: Triple<String, Long, ByteArray>? = when {
                    activeCameraMode != FindCameraMode.OFF -> {
                        val side = SapnaCameraCoordinator.activeSideLabel.value
                        SapnaCameraCoordinator.getLatestCameraJpegFrame()?.let { (seq, bytes) ->
                            Triple("camera_$side", seq, bytes)
                        }
                    }

                    screenActive -> {
                        ScreenCaptureCoordinator.getActiveScreenJpegFrame()?.let { (seq, bytes) ->
                            Triple("screen", seq, bytes)
                        }
                    }

                    else -> null
                }

                if (frameCandidate != null) {
                    val (sourceKey, seq, jpegBytes) = frameCandidate
                    val now = System.currentTimeMillis()
                    val speechTriggered = forceSendScreenFrameOnSpeech
                    val sourceSwitched = sourceKey != lastSentSourceKey
                    val hasNewFrameAtPace = seq != lastSentSeq && (now - lastSendTimeMs) >= 650L
                    val heartbeatDue = (now - lastSendTimeMs) >= 10_000L

                    if (speechTriggered || sourceSwitched || hasNewFrameAtPace || heartbeatDue) {
                        forceSendScreenFrameOnSpeech = false
                        lastSentSourceKey = sourceKey
                        lastSentSeq = seq
                        lastSendTimeMs = now
                        runCatching {
                            session.sendVideoRealtime(
                                InlineData(data = jpegBytes, mimeType = "image/jpeg")
                            )
                        }.onFailure { err ->
                            Log.w(TAG, "Visual frame send failed ($sourceKey)", err)
                        }
                    }
                } else {
                    lastSentSeq = -1L
                    lastSentSourceKey = ""
                    forceSendScreenFrameOnSpeech = false
                }
                withTimeoutOrNull(SCREEN_FRAME_POLL_MS) {
                    screenFrameWakeSignal.receive()
                }
            }
        } finally {
            screenSequenceWatcherJob.cancel()
            cameraSequenceWatcherJob.cancel()
        }
    }

    private suspend fun collectServerMessages(session: LiveSession) {
        try {
            session.receive().collect { message ->
                when (message) {
                    is LiveServerContent -> handleServerContent(message)

                    is LiveServerToolCall -> {
                        val executor = phoneControlExecutor
                        if (executor != null && message.functionCalls.isNotEmpty()) {
                            scope.launch(Dispatchers.IO) {
                                val responses = message.functionCalls.map { call ->
                                    when (call.name) {
                                        "remember_in_brain" -> _mood.value = SapnaMood.CURIOUS
                                        "find_my_phone" -> _mood.value = SapnaMood.REASSURING
                                    }
                                    SapnaPhoneTools.executeCall(executor, onLearnToBrain, call)
                                }
                                if (liveSession === session) {
                                    runCatching {
                                        session.sendFunctionResponse(responses)
                                    }.onFailure { err ->
                                        Log.w(TAG, "sendFunctionResponse failed", err)
                                    }
                                }
                            }
                        }
                    }

                    is LiveSessionResumptionUpdate -> {
                        if (message.resumable == true && !message.newHandle.isNullOrBlank()) {
                            activeResumptionHandle = message.newHandle
                        }
                    }

                    is LiveServerGoAway -> {
                        Log.i(TAG, "Received LiveServerGoAway; reconnecting seamlessly")
                        reconnectSeamlessly()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Live receive stream error", e)
            if (liveSession === session) {
                val appCheckDiag = if (isAuthOrHandshakeFailure(e)) {
                    checkAppCheckTokenHealth(timeoutMs = 2_500L)
                } else {
                    null
                }
                cleanupSessionResources()
                _orbState.value = VoiceOrbState.IDLE
                onError(formatUserFriendlyError(e, FailurePhase.ACTIVE_STREAM, appCheckDiag))
            }
        }
    }

    private fun handleServerContent(contentMsg: LiveServerContent) {
        if (contentMsg.interrupted) {
            cooldownTransitionJob?.cancel()
            isModelSpeaking = false
            micCooldownUntilMs = System.currentTimeMillis() + INTERRUPT_COOLDOWN_MS
            _speakerLevel.value = 0f
            synchronized(audioTrackLock) {
                runCatching {
                    audioTrack?.pause()
                    audioTrack?.flush()
                    audioTrack?.play()
                }
            }
            schedulePostSpeechListeningTransition(INTERRUPT_COOLDOWN_MS)
            return
        }

        val parts = contentMsg.content?.parts.orEmpty()
        for (part in parts) {
            if (part is InlineDataPart && part.mimeType.startsWith("audio/pcm", ignoreCase = true)) {
                val pcmBytes = part.inlineData
                if (pcmBytes.isNotEmpty()) {
                    cooldownTransitionJob?.cancel()
                    isModelSpeaking = true
                    _micLevel.value = 0f
                    if (!isMicPaused) {
                        _orbState.value = VoiceOrbState.SPEAKING
                    }
                    _speakerLevel.value = computePcm16Rms(pcmBytes)
                    if (!isSpeakerMuted) {
                        synchronized(audioTrackLock) {
                            runCatching {
                                audioTrack?.write(pcmBytes, 0, pcmBytes.size)
                            }
                        }
                    }
                    val now = System.currentTimeMillis()
                    lastSpeakerAudioAtMs = now
                    val cooldown = if (isSpeakerMuted) MUTED_POST_SPEECH_COOLDOWN_MS else POST_SPEECH_COOLDOWN_MS
                    micCooldownUntilMs = now + cooldown
                }
            }
        }

        if (contentMsg.turnComplete || contentMsg.generationComplete) {
            val now = System.currentTimeMillis()
            val cooldown = if (isSpeakerMuted) MUTED_POST_SPEECH_COOLDOWN_MS else POST_SPEECH_COOLDOWN_MS
            micCooldownUntilMs = maxOf(now, lastSpeakerAudioAtMs) + cooldown
            isModelSpeaking = false
            _speakerLevel.value = 0f
            if (isMicPaused) {
                _orbState.value = VoiceOrbState.PAUSED
            } else {
                schedulePostSpeechListeningTransition((micCooldownUntilMs - now).coerceAtLeast(0L))
            }
        }
    }

    private fun reconnectSeamlessly() {
        val handle = activeResumptionHandle ?: return
        val oldSession = liveSession
        cleanupSessionResources()
        scope.launch {
            runCatching { oldSession?.close() }
            connectAndRun(resumptionHandle = handle)
        }
    }

    private fun computePcm16Rms(pcmBytes: ByteArray): Float {
        val sampleCount = pcmBytes.size / 2
        if (sampleCount <= 0) return 0f
        val bb = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        var sumSq = 0.0
        for (i in 0 until sampleCount) {
            val s = bb.short.toDouble()
            sumSq += s * s
        }
        val rms = sqrt(sumSq / sampleCount).toFloat()
        return (rms / 6500f).coerceIn(0f, 1f)
    }

    private fun cleanupSessionResources() {
        cooldownTransitionJob?.cancel()
        cooldownTransitionJob = null
        micJob?.cancel()
        micJob = null
        videoJob?.cancel()
        videoJob = null
        receiveJob?.cancel()
        receiveJob = null

        val sessionToClose = liveSession
        liveSession = null
        if (sessionToClose != null) {
            scope.launch(Dispatchers.IO) {
                runCatching { sessionToClose.stopReceiving() }
                runCatching { sessionToClose.close() }
            }
        }

        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null

        val recordToStop = audioRecord
        audioRecord = null
        runCatching { recordToStop?.stop() }

        synchronized(audioTrackLock) {
            val trackToRelease = audioTrack
            audioTrack = null
            runCatching {
                trackToRelease?.pause()
                trackToRelease?.flush()
                trackToRelease?.release()
            }
        }

        isModelSpeaking = false
        lastSpeakerAudioAtMs = 0L
        micCooldownUntilMs = 0L
        _micLevel.value = 0f
        _speakerLevel.value = 0f
        releaseBackgroundContinuityLocks()
    }

    private fun acquireBackgroundContinuityLocks() {
        runCatching {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (wakeLock?.isHeld != true) {
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "SapnaAI:LiveVoiceWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                    acquire(WAKE_LOCK_TIMEOUT_MS)
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Unable to acquire partial wake lock", err)
        }

        runCatching {
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (audioFocusRequest == null) {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                    audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(attrs)
                        .setWillPauseWhenDucked(false)
                        .setOnAudioFocusChangeListener(audioFocusListener)
                        .build()
                }
                audioFocusRequest?.let { am.requestAudioFocus(it) }
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    audioFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN,
                )
            }
        }.onFailure { err ->
            Log.w(TAG, "Unable to request audio focus", err)
        }
    }

    private fun releaseBackgroundContinuityLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null

        runCatching {
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusListener)
            }
        }
        audioFocusRequest = null
    }

    fun release() {
        stopConversation()
    }

    companion object {
        private const val TAG = "SapnaLiveSession"
        private const val PRIMARY_LIVE_MODEL = "gemini-3.1-flash-live-preview"
        private const val FALLBACK_LIVE_MODEL = "gemini-2.5-flash-native-audio-preview-12-2025"
        private const val LEGACY_PREVIEW_LIVE_MODEL = "gemini-2.5-flash-native-audio-preview-09-2025"
        private const val AGENT_PLATFORM_LIVE_MODEL = "gemini-live-2.5-flash-native-audio"
        private const val AUDIO_INPUT_MIME_TYPE = "audio/pcm"
        private const val INPUT_SAMPLE_RATE = 16_000
        private const val OUTPUT_SAMPLE_RATE = 24_000
        private const val INPUT_CHUNK_SAMPLES = 640
        private const val SCREEN_FRAME_POLL_MS = 400L
        private const val INITIAL_CONNECT_TIMEOUT_MS = 8_000L
        private const val CONNECT_TIMEOUT_MS = 7_000L
        private const val POST_SPEECH_COOLDOWN_MS = 320L
        private const val MUTED_POST_SPEECH_COOLDOWN_MS = 150L
        private const val INTERRUPT_COOLDOWN_MS = 200L
        private const val SPEAKING_STALE_WATCHDOG_MS = 2_500L
        private const val PRE_ROLL_FRAMES_LIMIT = 3
        private const val SPEECH_HANGOVER_FRAMES = 4
        private const val TRAILING_SILENCE_FRAMES = 9
        private const val INITIAL_NOISE_FLOOR_RMS = 160f
        private const val MIN_NOISE_FLOOR_RMS = 80f
        private const val MAX_NOISE_FLOOR_RMS = 650f
        private const val NOISE_THRESHOLD_MULTIPLIER = 2.35f
        private const val MIN_SPEECH_RMS = 300f
        private const val MIN_SPEECH_PEAK = 950
        private const val WAKE_LOCK_TIMEOUT_MS = 60 * 60 * 1000L
    }
}
