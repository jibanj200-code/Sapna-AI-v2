package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.LanguagePreference
import com.example.model.SapnaPreferences
import com.example.model.SapnaThemeStyle
import com.example.model.SapnaUiLayout
import com.example.model.SapnaVoiceTone
import com.example.model.TaskContinuityState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.MessageDigest

private val Context.sapnaDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sapna_voice_prefs"
)

class SessionPreferencesRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE_PREF = stringPreferencesKey("language_pref")
        val VOICE_TONE = stringPreferencesKey("voice_tone")
        val SPEAKER_MUTED = booleanPreferencesKey("speaker_muted")
        val UI_LAYOUT = stringPreferencesKey("ui_layout")
        val THEME_STYLE = stringPreferencesKey("theme_style")
        val CUSTOM_BRAIN_DETAILS = stringPreferencesKey("custom_brain_details")
        val CUSTOM_UI_PHOTO_PATH = stringPreferencesKey("custom_ui_photo_path")
        val CUSTOM_BACKGROUND_PHOTO_PATH = stringPreferencesKey("custom_background_photo_path")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val FALLBACK_PIN_HASH = stringPreferencesKey("fallback_pin_hash")
        val CURRENT_TASK = stringPreferencesKey("current_task")
        val TASK_UPDATED_AT = stringPreferencesKey("task_updated_at")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val AUTO_LEARN_BRAIN = booleanPreferencesKey("auto_learn_brain")
    }

    val preferencesFlow: Flow<SapnaPreferences> = context.sapnaDataStore.data.map { prefs ->
        val language = prefs[Keys.LANGUAGE_PREF]
            ?.let { runCatching { LanguagePreference.valueOf(it) }.getOrNull() }
            ?: LanguagePreference.AUTO_MATCH
        val tone = prefs[Keys.VOICE_TONE]
            ?.let { runCatching { SapnaVoiceTone.valueOf(it) }.getOrNull() }
            ?: SapnaVoiceTone.WARM
        val layout = prefs[Keys.UI_LAYOUT]
            ?.let { runCatching { SapnaUiLayout.valueOf(it) }.getOrNull() }
            ?: SapnaUiLayout.AVATAR_VOICE
        val theme = prefs[Keys.THEME_STYLE]
            ?.let { runCatching { SapnaThemeStyle.valueOf(it) }.getOrNull() }
            ?: SapnaThemeStyle.TWILIGHT_DARK
        SapnaPreferences(
            languagePreference = language,
            voiceTone = tone,
            speakerMuted = prefs[Keys.SPEAKER_MUTED] ?: false,
            uiLayout = layout,
            themeStyle = theme,
            customBrainDetails = prefs[Keys.CUSTOM_BRAIN_DETAILS].orEmpty(),
            customUiPhotoPath = prefs[Keys.CUSTOM_UI_PHOTO_PATH].orEmpty(),
            customBackgroundPhotoPath = prefs[Keys.CUSTOM_BACKGROUND_PHOTO_PATH].orEmpty(),
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            fallbackPinHash = prefs[Keys.FALLBACK_PIN_HASH].orEmpty(),
            wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: true,
            autoLearnBrain = prefs[Keys.AUTO_LEARN_BRAIN] ?: true,
        )
    }

    val taskContinuityFlow: Flow<TaskContinuityState> = context.sapnaDataStore.data.map { prefs ->
        TaskContinuityState(
            currentTask = prefs[Keys.CURRENT_TASK].orEmpty(),
            updatedAtMs = prefs[Keys.TASK_UPDATED_AT]?.toLongOrNull() ?: 0L,
        )
    }

    suspend fun setLanguagePreference(preference: LanguagePreference) {
        context.sapnaDataStore.edit { it[Keys.LANGUAGE_PREF] = preference.name }
    }

    suspend fun setVoiceTone(tone: SapnaVoiceTone) {
        context.sapnaDataStore.edit { it[Keys.VOICE_TONE] = tone.name }
    }

    suspend fun setSpeakerMuted(muted: Boolean) {
        context.sapnaDataStore.edit { it[Keys.SPEAKER_MUTED] = muted }
    }

    suspend fun setUiLayout(layout: SapnaUiLayout) {
        context.sapnaDataStore.edit { it[Keys.UI_LAYOUT] = layout.name }
    }

    suspend fun setThemeStyle(style: SapnaThemeStyle) {
        context.sapnaDataStore.edit { it[Keys.THEME_STYLE] = style.name }
    }

    suspend fun setCustomBrainDetails(details: String) {
        context.sapnaDataStore.edit { it[Keys.CUSTOM_BRAIN_DETAILS] = details.trim() }
    }

    suspend fun setCustomUiPhotoPath(path: String) {
        context.sapnaDataStore.edit { prefs ->
            if (path.isBlank()) prefs.remove(Keys.CUSTOM_UI_PHOTO_PATH)
            else prefs[Keys.CUSTOM_UI_PHOTO_PATH] = path
        }
    }

    suspend fun setCustomBackgroundPhotoPath(path: String) {
        context.sapnaDataStore.edit { prefs ->
            if (path.isBlank()) prefs.remove(Keys.CUSTOM_BACKGROUND_PHOTO_PATH)
            else prefs[Keys.CUSTOM_BACKGROUND_PHOTO_PATH] = path
        }
    }

    suspend fun clearCustomPhotos() {
        context.sapnaDataStore.edit { prefs ->
            prefs.remove(Keys.CUSTOM_UI_PHOTO_PATH)
            prefs.remove(Keys.CUSTOM_BACKGROUND_PHOTO_PATH)
        }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.sapnaDataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.sapnaDataStore.edit { it[Keys.WAKE_WORD_ENABLED] = enabled }
    }

    suspend fun setAutoLearnBrain(enabled: Boolean) {
        context.sapnaDataStore.edit { it[Keys.AUTO_LEARN_BRAIN] = enabled }
    }

    suspend fun setFallbackPin(pin: String) {
        val hash = hashPin(pin)
        context.sapnaDataStore.edit { it[Keys.FALLBACK_PIN_HASH] = hash }
    }

    fun verifyFallbackPin(pin: String, storedHash: String): Boolean {
        if (storedHash.isBlank()) return false
        return hashPin(pin) == storedHash
    }

    suspend fun saveTaskContinuity(currentTask: String) {
        context.sapnaDataStore.edit { prefs ->
            prefs[Keys.CURRENT_TASK] = currentTask
            prefs[Keys.TASK_UPDATED_AT] = System.currentTimeMillis().toString()
        }
    }

    suspend fun clearTaskContinuity() {
        context.sapnaDataStore.edit { prefs ->
            prefs.remove(Keys.CURRENT_TASK)
            prefs.remove(Keys.TASK_UPDATED_AT)
        }
    }

    private fun hashPin(pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("sapna_lock_${pin.trim()}".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

object BrainMemoryMerger {
    private const val MAX_BRAIN_CHARS = 3_200

    fun apply(
        existingBrain: String,
        memoryNote: String,
        action: String,
    ): String {
        val normAction = action.trim().lowercase()
        if (normAction == "clear_all" || normAction == "clear") {
            return ""
        }

        val cleanedNote = memoryNote.trim().removePrefix("•").removePrefix("-").trim()
        val lines = existingBrain.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toMutableList()

        if (normAction == "remove" || normAction == "forget" || normAction == "delete") {
            if (cleanedNote.isBlank()) return existingBrain.trim()
            val needle = cleanedNote.lowercase()
            val remaining = lines.filterNot { line ->
                val raw = line.removePrefix("•").removePrefix("-").trim().lowercase()
                raw == needle || raw.contains(needle) || needle.contains(raw)
            }
            return remaining.joinToString("\n")
        }

        if (cleanedNote.isBlank()) return existingBrain.trim()

        val newNorm = cleanedNote.lowercase()
        val alreadyExists = lines.any { line ->
            val raw = line.removePrefix("•").removePrefix("-").trim().lowercase()
            raw == newNorm
        }
        if (!alreadyExists) {
            // If adding an updated single-key fact (e.g. "Name: ..."), replace older entry with same prefix.
            val colonIdx = cleanedNote.indexOf(':')
            if (colonIdx in 2..24) {
                val keyPrefix = cleanedNote.substring(0, colonIdx + 1).lowercase()
                lines.removeAll { line ->
                    line.removePrefix("•").removePrefix("-").trim().lowercase().startsWith(keyPrefix)
                }
            }
            lines.add("• $cleanedNote")
        }

        var merged = lines.joinToString("\n")
        while (merged.length > MAX_BRAIN_CHARS && lines.size > 1) {
            lines.removeAt(0)
            merged = lines.joinToString("\n")
        }
        return merged.take(MAX_BRAIN_CHARS)
    }
}

