package com.example.model

enum class VoiceOrbState {
    IDLE,
    CONNECTING,
    LISTENING,
    SPEAKING,
    PAUSED,
}

enum class SapnaMood(val label: String) {
    WARM("Warm"),
    AFFECTIONATE("Affectionate"),
    EMPATHETIC("Caring"),
    REASSURING("Reassuring"),
    CURIOUS("Curious"),
    CHEERFUL("Cheerful"),
    CALM("Calm"),
}

enum class ScreenShareState {
    OFF,
    ACTIVE,
    PAUSED,
}

enum class LanguagePreference(val label: String, val description: String) {
    AUTO_MATCH("Auto-match", "Hindi, Hinglish, or any language you speak"),
    HINDI_HINGLISH("Hindi / Hinglish", "Warm conversational Hinglish"),
    ENGLISH("English", "Calm, natural English"),
}

enum class SapnaVoiceTone(
    val label: String,
    val voiceName: String,
    val classicVoiceName: String,
    val description: String,
    val toneDirective: String,
) {
    WARM(
        label = "Warm",
        voiceName = "Sulafat",
        classicVoiceName = "Aoede",
        description = "Warm, natural, and heartfelt",
        toneDirective = "Speak with genuine human warmth, sincere feelings, soft smiles in your voice, and natural emotional closeness.",
    ),
    LOVELY(
        label = "Lovely",
        voiceName = "Achernar",
        classicVoiceName = "Aoede",
        description = "Romantic, emotional, and deeply human",
        toneDirective = "Speak like a real, loving woman in a heartfelt romantic conversation—soft, tender, deeply emotional, and genuinely affectionate, with natural human breaths, gentle pauses, warm smiles in your voice, and loving warmth.",
    ),
    GENTLE(
        label = "Gentle",
        voiceName = "Vindemiatrix",
        classicVoiceName = "Zephyr",
        description = "Soft, caring, and soothing",
        toneDirective = "Speak with a deeply caring, unhurried, soothing, and emotionally gentle human voice.",
    ),
    SMOOTH(
        label = "Smooth",
        voiceName = "Despina",
        classicVoiceName = "Kore",
        description = "Expressive, lively, and poised",
        toneDirective = "Speak with natural expressiveness, lively warmth, subtle humor, and an engaging human rhythm.",
    ),
}

enum class SapnaUiLayout(val label: String, val description: String) {
    AVATAR_VOICE("Avatar Voice Layout", "Centered portrait with quick bottom controls"),
    COMPACT_VOICE("Compact Voice Layout", "Minimal one-handed voice sanctuary"),
}

enum class SapnaThemeStyle(val label: String) {
    TWILIGHT_DARK("Twilight Dark"),
    MIDNIGHT_SAGE("Midnight Sage"),
    IVORY_DAWN("Ivory Dawn"),
}

enum class FindCameraMode(val label: String) {
    OFF("Off"),
    BACK("Back Camera"),
    FRONT("Front Camera"),
    BOTH_CYCLE("Front + Back"),
}

enum class FlashlightMode(val label: String) {
    OFF("Off"),
    ON("Torch On"),
    BLINK("Blinking"),
}

data class TaskContinuityState(
    val currentTask: String = "",
    val updatedAtMs: Long = 0L,
)

data class SapnaPreferences(
    val languagePreference: LanguagePreference = LanguagePreference.AUTO_MATCH,
    val voiceTone: SapnaVoiceTone = SapnaVoiceTone.WARM,
    val speakerMuted: Boolean = false,
    val uiLayout: SapnaUiLayout = SapnaUiLayout.AVATAR_VOICE,
    val themeStyle: SapnaThemeStyle = SapnaThemeStyle.TWILIGHT_DARK,
    val customBrainDetails: String = "",
    val customUiPhotoPath: String = "",
    val customBackgroundPhotoPath: String = "",
    val appLockEnabled: Boolean = false,
    val fallbackPinHash: String = "",
    val wakeWordEnabled: Boolean = true,
    val autoLearnBrain: Boolean = true,
)
