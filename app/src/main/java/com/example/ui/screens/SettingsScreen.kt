package com.example.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.EmulatorSettings
import com.example.data.GameAction
import com.example.data.ScreenScalingMode
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
  settings: EmulatorSettings,
  onScalingModeChange: (ScreenScalingMode) -> Unit,
  onSmoothFilterChange: (Boolean) -> Unit,
  onScanlinesChange: (Boolean) -> Unit,
  onAudioEnabledChange: (Boolean) -> Unit,
  onLowLatencyAudioChange: (Boolean) -> Unit,
  onShowFpsChange: (Boolean) -> Unit,
  onShowVirtualGamepadChange: (Boolean) -> Unit,
  onAutoHideGamepadChange: (Boolean) -> Unit,
  onGamepadOpacityChange: (Float) -> Unit,
  onGamepadScaleChange: (Float) -> Unit,
  onHapticFeedbackChange: (Boolean) -> Unit,
  onKeyBindingChange: (GameAction, Int) -> Unit,
  onResetBindings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var mappingTarget by remember { mutableStateOf<GameAction?>(null) }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(modifier = Modifier.widthIn(max = 640.dp).fillMaxSize()) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(text = "Settings", style = MaterialTheme.typography.titleLarge)
      }
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

      LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("settings_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // Screen Scaling & Video
        item {
          SectionTitle("Screen Scaling & Display")
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
              Text(
                text = "Aspect Ratio",
                style = MaterialTheme.typography.titleMedium,
              )
              Spacer(modifier = Modifier.height(8.dp))
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                ScreenScalingMode.entries.forEach { mode ->
                  FilterChip(
                    selected = settings.scalingMode == mode,
                    onClick = { onScalingModeChange(mode) },
                    label = { Text(mode.label) },
                    modifier = Modifier.testTag("scaling_${mode.name.lowercase()}"),
                  )
                }
              }
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                text = settings.scalingMode.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
              )
              ToggleRow(
                title = "Smooth Pixel Filter",
                subtitle = "Bilinear smoothing instead of sharp pixels",
                checked = settings.smoothFilter,
                onCheckedChange = onSmoothFilterChange,
                testTag = "toggle_smooth_filter",
              )
              ToggleRow(
                title = "CRT Scanlines",
                subtitle = "Subtle horizontal scanline overlay",
                checked = settings.scanlines,
                onCheckedChange = onScanlinesChange,
                testTag = "toggle_scanlines",
              )
              ToggleRow(
                title = "Show FPS Counter",
                subtitle = "Display live frame rate in corner",
                checked = settings.showFps,
                onCheckedChange = onShowFpsChange,
                testTag = "toggle_show_fps",
              )
            }
          }
        }

        // Performance & Audio
        item {
          SectionTitle("Audio & Low Latency")
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
              ToggleRow(
                title = "Sound Output",
                subtitle = "Enable 2A03 NES audio synthesis",
                checked = settings.audioEnabled,
                onCheckedChange = onAudioEnabledChange,
                testTag = "toggle_audio",
              )
              ToggleRow(
                title = "Low-Latency Audio Buffer",
                subtitle = "Minimize audio delay using compact hardware buffers",
                checked = settings.lowLatencyAudio,
                onCheckedChange = onLowLatencyAudioChange,
                testTag = "toggle_low_latency_audio",
              )
            }
          }
        }

        // On-Screen Gamepad
        item {
          SectionTitle("On-Screen Gamepad")
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
              ToggleRow(
                title = "Show Virtual Gamepad",
                subtitle = "Display touch controls during play",
                checked = settings.showVirtualGamepad,
                onCheckedChange = onShowVirtualGamepadChange,
                testTag = "toggle_virtual_gamepad",
              )
              ToggleRow(
                title = "Auto-Hide for Controller",
                subtitle = "Hide touch controls when a physical gamepad is connected",
                checked = settings.autoHideGamepadOnController,
                onCheckedChange = onAutoHideGamepadChange,
                testTag = "toggle_auto_hide_gamepad",
              )
              ToggleRow(
                title = "Button Haptic Feedback",
                subtitle = "Subtle vibration click on touch button press",
                checked = settings.hapticFeedback,
                onCheckedChange = onHapticFeedbackChange,
                testTag = "toggle_haptics",
              )
              Spacer(modifier = Modifier.height(6.dp))
              Text(
                text = "Opacity: ${(settings.gamepadOpacity * 100).roundToInt()}%",
                style = MaterialTheme.typography.bodyMedium,
              )
              Slider(
                value = settings.gamepadOpacity,
                onValueChange = onGamepadOpacityChange,
                valueRange = 0.25f..1.0f,
                modifier = Modifier.testTag("slider_gamepad_opacity"),
              )
              Text(
                text = "Button Scale: ${(settings.gamepadScale * 100).roundToInt()}%",
                style = MaterialTheme.typography.bodyMedium,
              )
              Slider(
                value = settings.gamepadScale,
                onValueChange = onGamepadScaleChange,
                valueRange = 0.75f..1.30f,
                modifier = Modifier.testTag("slider_gamepad_scale"),
              )
            }
          }
        }

        // Input Mapping
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            SectionTitle("Controller & Key Mapping")
            TextButton(
              onClick = onResetBindings,
              modifier = Modifier.testTag("reset_bindings_button"),
            ) {
              Text("Reset Defaults")
            }
          }
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
          ) {
            Column(modifier = Modifier.fillMaxWidth()) {
              GameAction.entries.forEachIndexed { index, action ->
                val code = settings.keyBindings[action] ?: action.defaultKeyCode
                Row(
                  modifier =
                    Modifier.fillMaxWidth()
                      .clickable { mappingTarget = action }
                      .padding(horizontal = 14.dp, vertical = 14.dp)
                      .testTag("keymap_row_${action.name.lowercase()}"),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Text(text = action.label, style = MaterialTheme.typography.bodyLarge)
                  Text(
                    text = GameAction.formatKeyCode(code),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
                if (index < GameAction.entries.lastIndex) {
                  HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
              }
            }
          }
        }
      }
    }
  }

  mappingTarget?.let { action ->
    KeyCaptureDialog(
      action = action,
      onKeyCaptured = { keyCode ->
        onKeyBindingChange(action, keyCode)
        mappingTarget = null
      },
      onDismiss = { mappingTarget = null },
    )
  }
}

@Composable
private fun SectionTitle(title: String) {
  Text(
    text = title,
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(bottom = 6.dp, start = 2.dp),
  )
}

@Composable
private fun ToggleRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(text = title, style = MaterialTheme.typography.bodyLarge)
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(testTag),
    )
  }
}

@Composable
private fun KeyCaptureDialog(
  action: GameAction,
  onKeyCaptured: (Int) -> Unit,
  onDismiss: () -> Unit,
) {
  val focusRequester = remember { FocusRequester() }

  LaunchedEffect(Unit) {
    focusRequester.requestFocus()
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Map ${action.label}") },
    text = {
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
              if (event.type == KeyEventType.KeyDown) {
                val nativeCode = event.nativeKeyEvent.keyCode
                if (nativeCode != KeyEvent.KEYCODE_BACK && nativeCode != KeyEvent.KEYCODE_UNKNOWN) {
                  onKeyCaptured(nativeCode)
                  return@onPreviewKeyEvent true
                }
              }
              false
            },
      ) {
        Text(
          text = "Press any gamepad button or keyboard key to assign it to ${action.label}.",
          style = MaterialTheme.typography.bodyLarge,
        )
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}
