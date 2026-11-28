package com.example.nes

import java.io.DataInputStream
import java.io.DataOutputStream

class Ppu2C02(private val mapper: Mapper) {
  companion object {
    const val SCREEN_WIDTH = 256
    const val SCREEN_HEIGHT = 240

    private const val CTRL_NAMETABLE = 0x03
    private const val CTRL_INCREMENT = 0x04
    private const val CTRL_SPRITE_TABLE = 0x08
    private const val CTRL_BG_TABLE = 0x10
    private const val CTRL_SPRITE_SIZE = 0x20
    private const val CTRL_NMI_ENABLE = 0x80

    private const val MASK_GRAYSCALE = 0x01
    private const val MASK_BG_LEFT = 0x02
    private const val MASK_SPRITE_LEFT = 0x04
    private const val MASK_SHOW_BG = 0x08
    private const val MASK_SHOW_SPRITES = 0x10

    private const val STATUS_OVERFLOW = 0x20
    private const val STATUS_SPRITE0_HIT = 0x40
    private const val STATUS_VBLANK = 0x80

    // Authentic 2C02 NTSC master palette (ARGB_8888)
    val NTSC_PALETTE =
      intArrayOf(
        0xFF545454.toInt(), 0xFF001E74.toInt(), 0xFF081090.toInt(), 0xFF300088.toInt(),
        0xFF440064.toInt(), 0xFF5C0030.toInt(), 0xFF540400.toInt(), 0xFF3C1800.toInt(),
        0xFF202A00.toInt(), 0xFF083A00.toInt(), 0xFF004000.toInt(), 0xFF003C00.toInt(),
        0xFF00323C.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(),
        0xFF989698.toInt(), 0xFF084CC4.toInt(), 0xFF3032EC.toInt(), 0xFF5C1EE4.toInt(),
        0xFF8814B0.toInt(), 0xFFA01464.toInt(), 0xFF982220.toInt(), 0xFF783C00.toInt(),
        0xFF545A00.toInt(), 0xFF287200.toInt(), 0xFF087C00.toInt(), 0xFF007628.toInt(),
        0xFF006678.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(),
        0xFFECEEEC.toInt(), 0xFF4C9AEC.toInt(), 0xFF787CEC.toInt(), 0xFFB062EC.toInt(),
        0xFFE454EC.toInt(), 0xFFEC58B4.toInt(), 0xFFEC6A64.toInt(), 0xFFD48820.toInt(),
        0xFFA0AA00.toInt(), 0xFF74C400.toInt(), 0xFF4CD020.toInt(), 0xFF38CC6C.toInt(),
        0xFF38B4CC.toInt(), 0xFF3C3C3C.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(),
        0xFFECEEEC.toInt(), 0xFFA8CCEC.toInt(), 0xFFBCBCEC.toInt(), 0xFFD4B2EC.toInt(),
        0xFFECAEEC.toInt(), 0xFFECAED4.toInt(), 0xFFECB4B0.toInt(), 0xFFE4C490.toInt(),
        0xFFCCD278.toInt(), 0xFFB4DE78.toInt(), 0xFFA8E290.toInt(), 0xFF98E2B4.toInt(),
        0xFFA0D6E4.toInt(), 0xFFA0A2A0.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(),
      )
  }

  val frameBuffer = IntArray(SCREEN_WIDTH * SCREEN_HEIGHT)
  val oam = ByteArray(256)
  private val nametableRam = ByteArray(4096)
  private val paletteRam = ByteArray(32)

  private var ctrl = 0
  private var mask = 0
  private var status = 0
  private var oamAddr = 0
  private var dataBuffer = 0
  private var openBus = 0

  // Loopy scrolling registers
  private var v = 0
  private var t = 0
  private var fineX = 0
  private var writeLatch = false

  var scanline = 261
    private set
  var dot = 0
    private set
  var frameComplete = false
  var nmiPending = false
  private var oddFrame = false

  // Per-scanline scratch buffers (zero heap allocation during gameplay)
  private val bgOpaque = BooleanArray(SCREEN_WIDTH)
  private val scanlineSpriteIndices = IntArray(8)
  private var scanlineSpriteCount = 0
  private var sprite0HitDot = -1

  fun reset() {
    ctrl = 0
    mask = 0
    status = 0
    oamAddr = 0
    dataBuffer = 0
    openBus = 0
    v = 0
    t = 0
    fineX = 0
    writeLatch = false
    scanline = 261
    dot = 0
    frameComplete = false
    nmiPending = false
    oddFrame = false
    sprite0HitDot = -1
  }

  fun cpuRead(addr: Int): Int {
    val reg = addr and 0x07
    val result =
      when (reg) {
        2 -> {
          val value = (status and 0xE0) or (openBus and 0x1F)
          status = status and STATUS_VBLANK.inv()
          writeLatch = false
          value
        }
        4 -> oam[oamAddr and 0xFF].toInt() and 0xFF
        7 -> {
          val addrV = v and 0x3FFF
          val res =
            if (addrV >= 0x3F00) {
              dataBuffer = readPpuMemory(addrV - 0x1000)
              readPalette(addrV)
            } else {
              val prev = dataBuffer
              dataBuffer = readPpuMemory(addrV)
              prev
            }
          v = (v + if ((ctrl and CTRL_INCREMENT) != 0) 32 else 1) and 0x7FFF
          res
        }
        else -> openBus
      }
    openBus = result
    return result
  }

  fun cpuWrite(addr: Int, value: Int) {
    val v8 = value and 0xFF
    openBus = v8
    when (addr and 0x07) {
      0 -> {
        val prevNmi = (ctrl and CTRL_NMI_ENABLE) != 0
        ctrl = v8
        t = (t and 0x73FF) or ((v8 and CTRL_NAMETABLE) shl 10)
        val nowNmi = (ctrl and CTRL_NMI_ENABLE) != 0
        if (!prevNmi && nowNmi && (status and STATUS_VBLANK) != 0) {
          nmiPending = true
        }
      }
      1 -> mask = v8
      3 -> oamAddr = v8
      4 -> {
        oam[oamAddr and 0xFF] = v8.toByte()
        oamAddr = (oamAddr + 1) and 0xFF
      }
      5 -> {
        if (!writeLatch) {
          fineX = v8 and 0x07
          t = (t and 0x7FE0) or (v8 ushr 3)
          writeLatch = true
        } else {
          t = (t and 0x0C1F) or ((v8 and 0x07) shl 12) or ((v8 and 0xF8) shl 2)
          writeLatch = false
        }
      }
      6 -> {
        if (!writeLatch) {
          t = (t and 0x00FF) or ((v8 and 0x3F) shl 8)
          writeLatch = true
        } else {
          t = (t and 0x7F00) or v8
          v = t
          writeLatch = false
        }
      }
      7 -> {
        writePpuMemory(v and 0x3FFF, v8)
        v = (v + if ((ctrl and CTRL_INCREMENT) != 0) 32 else 1) and 0x7FFF
      }
    }
  }

  private fun isRenderingEnabled(): Boolean = (mask and (MASK_SHOW_BG or MASK_SHOW_SPRITES)) != 0

  fun stepCycles(ppuCycles: Int) {
    var remaining = ppuCycles
    while (remaining > 0) {
      // Fast-forward within non-event dots of the current scanline
      val nextEventDot =
        when {
          scanline < 240 -> {
            when {
              dot < 1 -> 1
              sprite0HitDot in (dot + 1)..256 -> sprite0HitDot
              dot < 256 -> 256
              dot < 257 -> 257
              dot < 260 -> 260
              else -> 341
            }
          }
          scanline == 241 && dot < 1 -> 1
          scanline == 261 -> {
            when {
              dot < 1 -> 1
              dot < 257 -> 257
              dot < 260 -> 260
              dot < 280 -> 280
              dot < 304 -> 304
              else -> 341
            }
          }
          else -> 341
        }

      val step = minOf(remaining, nextEventDot - dot)
      dot += step
      remaining -= step

      if (scanline < 240) {
        if (dot == 1) {
          renderScanline(scanline)
        } else if (dot == sprite0HitDot) {
          status = status or STATUS_SPRITE0_HIT
          sprite0HitDot = -1
        } else if (dot == 256) {
          if (isRenderingEnabled()) {
            incrementY()
          }
        } else if (dot == 257) {
          if (isRenderingEnabled()) {
            copyHorizontalBits()
          }
        } else if (dot == 260) {
          if (isRenderingEnabled()) {
            mapper.onScanlineClock()
          }
        }
      } else if (scanline == 241 && dot == 1) {
        status = status or STATUS_VBLANK
        if ((ctrl and CTRL_NMI_ENABLE) != 0) {
          nmiPending = true
        }
        frameComplete = true
      } else if (scanline == 261) {
        if (dot == 1) {
          status = status and (STATUS_VBLANK or STATUS_SPRITE0_HIT or STATUS_OVERFLOW).inv()
          sprite0HitDot = -1
        } else if (dot == 257) {
          if (isRenderingEnabled()) {
            copyHorizontalBits()
          }
        } else if (dot == 260) {
          if (isRenderingEnabled()) {
            mapper.onScanlineClock()
          }
        } else if (dot in 280..304) {
          if (isRenderingEnabled()) {
            copyVerticalBits()
          }
        }
      }

      val maxDot = if (scanline == 261 && oddFrame && isRenderingEnabled()) 340 else 341
      if (dot >= maxDot) {
        dot = 0
        scanline++
        if (scanline > 261) {
          scanline = 0
          oddFrame = !oddFrame
        }
      }
    }
  }

  private fun copyHorizontalBits() {
    v = (v and 0x7BE0) or (t and 0x041F)
  }

  private fun copyVerticalBits() {
    v = (v and 0x041F) or (t and 0x7BE0)
  }

  private fun incrementY() {
    if ((v and 0x7000) != 0x7000) {
      v += 0x1000
    } else {
      v = v and 0x0FFF
      var y = (v and 0x03E0) ushr 5
      if (y == 29) {
        y = 0
        v = v xor 0x0800
      } else if (y == 31) {
        y = 0
      } else {
        y++
      }
      v = (v and 0x7C1F) or (y shl 5)
    }
  }

  private fun renderScanline(y: Int) {
    sprite0HitDot = -1
    val showBg = (mask and MASK_SHOW_BG) != 0
    val showSprites = (mask and MASK_SHOW_SPRITES) != 0
    val showBgLeft = (mask and MASK_BG_LEFT) != 0
    val showSpriteLeft = (mask and MASK_SPRITE_LEFT) != 0
    val grayscaleMask = if ((mask and MASK_GRAYSCALE) != 0) 0x30 else 0x3F
    val bgColorIdx = readPalette(0x3F00) and grayscaleMask
    val backdropColor = NTSC_PALETTE[bgColorIdx]
    val rowOffset = y * SCREEN_WIDTH

    if (!showBg && !showSprites) {
      val fill =
        if ((v and 0x3FFF) in 0x3F00..0x3FFF) {
          NTSC_PALETTE[readPalette(v and 0x3FFF) and grayscaleMask]
        } else {
          backdropColor
        }
      for (x in 0 until SCREEN_WIDTH) {
        frameBuffer[rowOffset + x] = fill
      }
      return
    }

    // 1. Render Background
    if (showBg) {
      val bgPatternBase = if ((ctrl and CTRL_BG_TABLE) != 0) 0x1000 else 0x0000
      var curV = v
      val fineY = (curV ushr 12) and 0x07
      var tileX = curV and 0x1F
      val tileY = (curV ushr 5) and 0x1F
      var ntSelect = (curV ushr 10) and 0x03

      var screenX = 0
      var xBit = fineX

      while (screenX < SCREEN_WIDTH) {
        val ntAddr = 0x2000 or (ntSelect shl 10) or (tileY shl 5) or tileX
        val tileId = readNametable(ntAddr)
        val attrAddr = 0x23C0 or (ntSelect shl 10) or ((tileY ushr 2) shl 3) or (tileX ushr 2)
        val attrByte = readNametable(attrAddr)
        val attrShift = ((tileY and 0x02) shl 1) or (tileX and 0x02)
        val paletteGroup = (attrByte ushr attrShift) and 0x03

        val patternAddr = bgPatternBase + (tileId shl 4) + fineY
        val planeLow = mapper.ppuRead(patternAddr)
        val planeHigh = mapper.ppuRead(patternAddr + 8)

        while (xBit < 8 && screenX < SCREEN_WIDTH) {
          val bit = 7 - xBit
          val colorBits = (((planeHigh ushr bit) and 1) shl 1) or ((planeLow ushr bit) and 1)
          val visible = colorBits != 0 && (showBgLeft || screenX >= 8)
          bgOpaque[screenX] = visible
          frameBuffer[rowOffset + screenX] =
            if (visible) {
              val palIdx = readPalette(0x3F00 + (paletteGroup shl 2) + colorBits) and grayscaleMask
              NTSC_PALETTE[palIdx]
            } else {
              backdropColor
            }
          xBit++
          screenX++
        }

        xBit = 0
        tileX++
        if (tileX == 32) {
          tileX = 0
          ntSelect = ntSelect xor 0x01
        }
      }
    } else {
      for (x in 0 until SCREEN_WIDTH) {
        bgOpaque[x] = false
        frameBuffer[rowOffset + x] = backdropColor
      }
    }

    // 2. Evaluate and Render Sprites
    if (!showSprites) return

    val spriteHeight = if ((ctrl and CTRL_SPRITE_SIZE) != 0) 16 else 8
    scanlineSpriteCount = 0
    for (i in 0 until 64) {
      val base = i shl 2
      val sprY = (oam[base].toInt() and 0xFF) + 1
      val diff = y - sprY
      if (diff in 0 until spriteHeight) {
        if (scanlineSpriteCount < 8) {
          scanlineSpriteIndices[scanlineSpriteCount++] = i
        } else {
          status = status or STATUS_OVERFLOW
          break
        }
      }
    }

    val spriteTableBase = if ((ctrl and CTRL_SPRITE_TABLE) != 0) 0x1000 else 0x0000
    // Draw in reverse priority order (lower index wins)
    for (idx in scanlineSpriteCount - 1 downTo 0) {
      val sprIdx = scanlineSpriteIndices[idx]
      val base = sprIdx shl 2
      val sprY = (oam[base].toInt() and 0xFF) + 1
      val tile = oam[base + 1].toInt() and 0xFF
      val attr = oam[base + 2].toInt() and 0xFF
      val sprX = oam[base + 3].toInt() and 0xFF

      val flipH = (attr and 0x40) != 0
      val flipV = (attr and 0x80) != 0
      val behindBg = (attr and 0x20) != 0
      val palGroup = attr and 0x03

      var rowInSprite = y - sprY
      if (flipV) {
        rowInSprite = spriteHeight - 1 - rowInSprite
      }

      val patternAddr =
        if (spriteHeight == 8) {
          spriteTableBase + (tile shl 4) + rowInSprite
        } else {
          val bank = (tile and 0x01) * 0x1000
          var tileNum = tile and 0xFE
          if (rowInSprite >= 8) {
            tileNum++
            rowInSprite -= 8
          }
          bank + (tileNum shl 4) + rowInSprite
        }

      val planeLow = mapper.ppuRead(patternAddr)
      val planeHigh = mapper.ppuRead(patternAddr + 8)

      for (px in 0 until 8) {
        val screenX = sprX + px
        if (screenX >= SCREEN_WIDTH) continue
        if (!showSpriteLeft && screenX < 8) continue

        val bit = if (flipH) px else (7 - px)
        val colorBits = (((planeHigh ushr bit) and 1) shl 1) or ((planeLow ushr bit) and 1)
        if (colorBits == 0) continue

        if (sprIdx == 0 && showBg && bgOpaque[screenX] && screenX < 255) {
          val hitDot = screenX + 2
          if (sprite0HitDot == -1 || hitDot < sprite0HitDot) {
            sprite0HitDot = hitDot
          }
        }

        if (!behindBg || !bgOpaque[screenX]) {
          val palIdx = readPalette(0x3F10 + (palGroup shl 2) + colorBits) and grayscaleMask
          frameBuffer[rowOffset + screenX] = NTSC_PALETTE[palIdx]
        }
      }
    }
  }

  private fun readPpuMemory(addr: Int): Int {
    val a = addr and 0x3FFF
    return when {
      a < 0x2000 -> mapper.ppuRead(a)
      a < 0x3F00 -> readNametable(a)
      else -> readPalette(a)
    }
  }

  private fun writePpuMemory(addr: Int, value: Int) {
    val a = addr and 0x3FFF
    when {
      a < 0x2000 -> mapper.ppuWrite(a, value)
      a < 0x3F00 -> writeNametable(a, value)
      else -> writePalette(a, value)
    }
  }

  private fun resolveNametableIndex(addr: Int): Int {
    val a = (addr - 0x2000) and 0x0FFF
    val table = a ushr 10
    val offset = a and 0x03FF
    return when (mapper.mirroring) {
      MirroringMode.HORIZONTAL -> ((table ushr 1) shl 10) or offset
      MirroringMode.VERTICAL -> ((table and 0x01) shl 10) or offset
      MirroringMode.SINGLE_SCREEN_LOW -> offset
      MirroringMode.SINGLE_SCREEN_HIGH -> 0x0400 or offset
      MirroringMode.FOUR_SCREEN -> (table shl 10) or offset
    }
  }

  private fun readNametable(addr: Int): Int {
    return nametableRam[resolveNametableIndex(addr)].toInt() and 0xFF
  }

  private fun writeNametable(addr: Int, value: Int) {
    nametableRam[resolveNametableIndex(addr)] = value.toByte()
  }

  private fun resolvePaletteIndex(addr: Int): Int {
    var idx = addr and 0x1F
    if (idx == 0x10 || idx == 0x14 || idx == 0x18 || idx == 0x1C) {
      idx -= 0x10
    }
    return idx
  }

  private fun readPalette(addr: Int): Int {
    return paletteRam[resolvePaletteIndex(addr)].toInt() and 0x3F
  }

  private fun writePalette(addr: Int, value: Int) {
    paletteRam[resolvePaletteIndex(addr)] = (value and 0x3F).toByte()
  }

  fun saveState(out: DataOutputStream) {
    out.write(oam)
    out.write(nametableRam)
    out.write(paletteRam)
    out.writeInt(ctrl)
    out.writeInt(mask)
    out.writeInt(status)
    out.writeInt(oamAddr)
    out.writeInt(dataBuffer)
    out.writeInt(openBus)
    out.writeInt(v)
    out.writeInt(t)
    out.writeInt(fineX)
    out.writeBoolean(writeLatch)
    out.writeInt(scanline)
    out.writeInt(dot)
    out.writeBoolean(oddFrame)
    out.writeBoolean(nmiPending)
    out.writeInt(sprite0HitDot)
  }

  fun loadState(input: DataInputStream) {
    input.readFully(oam)
    input.readFully(nametableRam)
    input.readFully(paletteRam)
    ctrl = input.readInt()
    mask = input.readInt()
    status = input.readInt()
    oamAddr = input.readInt()
    dataBuffer = input.readInt()
    openBus = input.readInt()
    v = input.readInt()
    t = input.readInt()
    fineX = input.readInt()
    writeLatch = input.readBoolean()
    scanline = input.readInt()
    dot = input.readInt()
    oddFrame = input.readBoolean()
    nmiPending = input.readBoolean()
    sprite0HitDot = input.readInt()
  }
}
