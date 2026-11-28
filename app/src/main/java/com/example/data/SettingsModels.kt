package com.example.data

import android.view.KeyEvent
import com.example.nes.NesButton

enum class ScreenScalingMode(val label: String, val description: String) {
  FIT_4_3("4:3 Classic", "Standard CRT television ratio"),
  PIXEL_8_7("8:7 Pixel", "Exact 256:240 NES pixel ratio"),
  INTEGER("Integer", "Crisp whole-number pixel scale"),
  STRETCH("Fill", "Stretch to fill available area"),
}

enum class GameAction(val label: String, val nesButton: NesButton?, val defaultKeyCode: Int) {
  UP("D-Pad Up", NesButton.UP, KeyEvent.KEYCODE_DPAD_UP),
  DOWN("D-Pad Down", NesButton.DOWN, KeyEvent.KEYCODE_DPAD_DOWN),
  LEFT("D-Pad Left", NesButton.LEFT, KeyEvent.KEYCODE_DPAD_LEFT),
  RIGHT("D-Pad Right", NesButton.RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT),
  B("Button B", NesButton.B, KeyEvent.KEYCODE_BUTTON_B),
  A("Button A", NesButton.A, KeyEvent.KEYCODE_BUTTON_A),
  SELECT("Select", NesButton.SELECT, KeyEvent.KEYCODE_BUTTON_SELECT),
  START("Start", NesButton.START, KeyEvent.KEYCODE_BUTTON_START),
  QUICK_SAVE("Quick Save", null, KeyEvent.KEYCODE_BUTTON_L1),
  QUICK_LOAD("Quick Load", null, KeyEvent.KEYCODE_BUTTON_R1);

  companion object {
    fun defaultBindings(): Map<GameAction, Int> = entries.associateWith { it.defaultKeyCode }

    fun formatKeyCode(keyCode: Int): String {
      if (keyCode == KeyEvent.KEYCODE_UNKNOWN) return "Unbound"
      return KeyEvent.keyCodeToString(keyCode)
        .removePrefix("KEYCODE_")
        .replace('_', ' ')
        .lowercase()
        .split(' ')
        .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
    }
  }
}

data class EmulatorSettings(
  val scalingMode: ScreenScalingMode = ScreenScalingMode.FIT_4_3,
  val smoothFilter: Boolean = false,
  val scanlines: Boolean = false,
  val audioEnabled: Boolean = true,
  val lowLatencyAudio: Boolean = true,
  val showFps: Boolean = false,
  val showVirtualGamepad: Boolean = true,
  val autoHideGamepadOnController: Boolean = true,
  val gamepadOpacity: Float = 0.78f,
  val gamepadScale: Float = 1.0f,
  val hapticFeedback: Boolean = true,
  val keyBindings: Map<GameAction, Int> = GameAction.defaultBindings(),
)
