package com.maxos.app.storage

import android.content.Context
import com.maxos.app.audio.AudioEngine

/** How Max handles actions that SafetyGuard would normally hold for approval. */
enum class ControlMode {
    /** Sensitive actions are held until the user says an explicit yes (payments also need a tap). */
    APPROVAL,

    /** The user chose full control: holds run immediately; hard blocks still apply. */
    AUTONOMOUS
}

/** User-facing agent configuration. Plain preferences: no secrets are stored here. */
class AgentSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var controlMode: ControlMode
        get() = ControlMode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) } ?: ControlMode.APPROVAL
        set(value) {
            prefs.edit().putString(KEY_MODE, value.name).apply()
        }

    val approvalRequired: Boolean get() = controlMode == ControlMode.APPROVAL

    /** Listen for "Hey Max" while no session is running. Off until the user turns it on. */
    var wakeWord: Boolean
        get() = prefs.getBoolean(KEY_WAKE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_WAKE, value).apply()
        }

    /** Packages whose notifications Max must not read. */
    var hiddenApps: Set<String>
        get() = prefs.getStringSet(KEY_HIDDEN, null).orEmpty().toSet()
        set(value) {
            prefs.edit().putStringSet(KEY_HIDDEN, value).apply()
        }

    /** Playback boost: 1 is the model's original level. Applies immediately, also mid-session. */
    var voiceGain: Float
        get() = prefs.getFloat(KEY_GAIN, AudioEngine.DEFAULT_GAIN).coerceIn(1f, AudioEngine.MAX_GAIN)
        set(value) {
            prefs.edit().putFloat(KEY_GAIN, value).apply()
        }

    private companion object {
        const val FILE = "agent_settings"
        const val KEY_WAKE = "wake_word"
        const val KEY_HIDDEN = "hidden_apps"
        const val KEY_GAIN = "voice_gain"
        const val KEY_MODE = "control_mode"
    }
}
