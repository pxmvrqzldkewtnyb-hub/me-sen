package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.nesDataStore: DataStore<Preferences> by preferencesDataStore(name = "neslite_prefs")

class SettingsRepository(private val context: Context) {
  private object Keys {
    val SCALING_MODE = stringPreferencesKey("scaling_mode")
    val SMOOTH_FILTER = booleanPreferencesKey("smooth_filter")
    val SCANLINES = booleanPreferencesKey("scanlines")
    val AUDIO_ENABLED = booleanPreferencesKey("audio_enabled")
    val LOW_LATENCY_AUDIO = booleanPreferencesKey("low_latency_audio")
    val SHOW_FPS = booleanPreferencesKey("show_fps")
    val SHOW_VIRTUAL_GAMEPAD = booleanPreferencesKey("show_virtual_gamepad")
    val AUTO_HIDE_GAMEPAD = booleanPreferencesKey("auto_hide_gamepad")
    val GAMEPAD_OPACITY = floatPreferencesKey("gamepad_opacity")
    val GAMEPAD_SCALE = floatPreferencesKey("gamepad_scale")
    val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
    val LINKED_FOLDERS = stringSetPreferencesKey("linked_folders")

    fun bindingKey(action: GameAction) = intPreferencesKey("bind_${action.name.lowercase()}")
  }

  val settingsFlow: Flow<EmulatorSettings> =
    context.nesDataStore.data.map { prefs ->
      val scaling =
        prefs[Keys.SCALING_MODE]?.let { raw ->
          ScreenScalingMode.entries.firstOrNull { it.name == raw }
        } ?: ScreenScalingMode.FIT_4_3

      val bindings =
        GameAction.entries.associateWith { action ->
          prefs[Keys.bindingKey(action)] ?: action.defaultKeyCode
        }

      EmulatorSettings(
        scalingMode = scaling,
        smoothFilter = prefs[Keys.SMOOTH_FILTER] ?: false,
        scanlines = prefs[Keys.SCANLINES] ?: false,
        audioEnabled = prefs[Keys.AUDIO_ENABLED] ?: true,
        lowLatencyAudio = prefs[Keys.LOW_LATENCY_AUDIO] ?: true,
        showFps = prefs[Keys.SHOW_FPS] ?: false,
        showVirtualGamepad = prefs[Keys.SHOW_VIRTUAL_GAMEPAD] ?: true,
        autoHideGamepadOnController = prefs[Keys.AUTO_HIDE_GAMEPAD] ?: true,
        gamepadOpacity = (prefs[Keys.GAMEPAD_OPACITY] ?: 0.78f).coerceIn(0.25f, 1.0f),
        gamepadScale = (prefs[Keys.GAMEPAD_SCALE] ?: 1.0f).coerceIn(0.75f, 1.30f),
        hapticFeedback = prefs[Keys.HAPTIC_FEEDBACK] ?: true,
        keyBindings = bindings,
      )
    }

  val linkedFoldersFlow: Flow<Set<String>> =
    context.nesDataStore.data.map { prefs -> prefs[Keys.LINKED_FOLDERS] ?: emptySet() }

  suspend fun updateScalingMode(mode: ScreenScalingMode) {
    context.nesDataStore.edit { it[Keys.SCALING_MODE] = mode.name }
  }

  suspend fun updateSmoothFilter(enabled: Boolean) {
    context.nesDataStore.edit { it[Keys.SMOOTH_FILTER] = enabled }
  }

  suspend fun updateScanlines(enabled: Boolean) {
    context.nesDataStore.edit { it[Keys.SCANLINES] = enabled }
  }

  suspend fun updateAudioEnabled(enabled: Boolean) {
    context.nesDataStore.edit { it[Keys.AUDIO_ENABLED] = enabled }
  }

  suspend fun updateLowLatencyAudio(enabled: Boolean) {
    context.nesDataStore.edit { it[Keys.LOW_LATENCY_AUDIO] = enabled }
  }

  suspend fun updateShowFps(enabled: Boolean) {
    context.nesDataStore.edit { it[Keys.SHOW_FPS] = enabled }
  }

  suspend fun updateShowVirtualGamepad(enabled: Boolean) {
    context.nesDataStore.edit { it[Keys.SHOW_VIRTUAL_GAMEPAD] = enabled }
  }

  suspend fun updateAutoHideGamepad(enabled: Boolean) {
    context.nesDataStore.edit { it[Keys.AUTO_HIDE_GAMEPAD] = enabled }
  }

  suspend fun updateGamepadOpacity(value: Float) {
    context.nesDataStore.edit { it[Keys.GAMEPAD_OPACITY] = value.coerceIn(0.25f, 1.0f) }
  }

  suspend fun updateGamepadScale(value: Float) {
    context.nesDataStore.edit { it[Keys.GAMEPAD_SCALE] = value.coerceIn(0.75f, 1.30f) }
  }

  suspend fun updateHapticFeedback(enabled: Boolean) {
    context.nesDataStore.edit { it[Keys.HAPTIC_FEEDBACK] = enabled }
  }

  suspend fun updateKeyBinding(action: GameAction, keyCode: Int) {
    context.nesDataStore.edit { it[Keys.bindingKey(action)] = keyCode }
  }

  suspend fun resetKeyBindings() {
    context.nesDataStore.edit { prefs ->
      GameAction.entries.forEach { action ->
        prefs[Keys.bindingKey(action)] = action.defaultKeyCode
      }
    }
  }

  suspend fun addLinkedFolder(uriString: String) {
    context.nesDataStore.edit { prefs ->
      val current = prefs[Keys.LINKED_FOLDERS] ?: emptySet()
      prefs[Keys.LINKED_FOLDERS] = current + uriString
    }
  }

  suspend fun removeLinkedFolder(uriString: String) {
    context.nesDataStore.edit { prefs ->
      val current = prefs[Keys.LINKED_FOLDERS] ?: emptySet()
      prefs[Keys.LINKED_FOLDERS] = current - uriString
    }
  }
}
