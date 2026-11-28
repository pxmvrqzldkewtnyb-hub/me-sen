package com.example.nes

import java.io.DataInputStream
import java.io.DataOutputStream

class NesController {
  @Volatile private var buttonMask: Int = 0
  private var strobe: Boolean = false
  private var shiftRegister: Int = 0

  fun setButton(button: NesButton, pressed: Boolean) {
    buttonMask =
      if (pressed) {
        buttonMask or button.mask
      } else {
        buttonMask and button.mask.inv()
      }
    if (strobe) {
      shiftRegister = buttonMask
    }
  }

  fun setMask(mask: Int) {
    buttonMask = mask and 0xFF
    if (strobe) {
      shiftRegister = buttonMask
    }
  }

  fun getMask(): Int = buttonMask

  fun clearAll() {
    buttonMask = 0
    if (strobe) {
      shiftRegister = 0
    }
  }

  fun writeStrobe(value: Int) {
    val newStrobe = (value and 0x01) != 0
    if (strobe && !newStrobe) {
      shiftRegister = sanitizeDpad(buttonMask)
    } else if (newStrobe) {
      shiftRegister = sanitizeDpad(buttonMask)
    }
    strobe = newStrobe
  }

  fun readSerial(): Int {
    if (strobe) {
      return sanitizeDpad(buttonMask) and 0x01
    }
    val bit = shiftRegister and 0x01
    shiftRegister = (shiftRegister ushr 1) or 0x80
    return bit
  }

  // Prevent impossible simultaneous Left+Right or Up+Down hardware glitches
  private fun sanitizeDpad(mask: Int): Int {
    var sanitized = mask
    val lr = NesButton.LEFT.mask or NesButton.RIGHT.mask
    if ((sanitized and lr) == lr) {
      sanitized = sanitized and lr.inv()
    }
    val ud = NesButton.UP.mask or NesButton.DOWN.mask
    if ((sanitized and ud) == ud) {
      sanitized = sanitized and ud.inv()
    }
    return sanitized
  }

  fun saveState(out: DataOutputStream) {
    out.writeBoolean(strobe)
    out.writeInt(shiftRegister)
  }

  fun loadState(input: DataInputStream) {
    strobe = input.readBoolean()
    shiftRegister = input.readInt()
  }
}
