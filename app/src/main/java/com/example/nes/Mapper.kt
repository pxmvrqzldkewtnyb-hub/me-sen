package com.example.nes

import java.io.DataInputStream
import java.io.DataOutputStream

sealed class Mapper(protected val rom: NesRom) {
  var mirroring: MirroringMode = rom.initialMirroring
    protected set

  val prgRam = ByteArray(8192)
  protected val chrMem: ByteArray = rom.chrRom.copyOf()

  open val irqPending: Boolean = false

  open fun clearIrq() {}

  open fun onScanlineClock() {}

  abstract fun cpuRead(addr: Int): Int

  abstract fun cpuWrite(addr: Int, value: Int)

  abstract fun ppuRead(addr: Int): Int

  abstract fun ppuWrite(addr: Int, value: Int)

  open fun saveState(out: DataOutputStream) {
    out.writeInt(mirroring.ordinal)
    out.write(prgRam)
    if (rom.isChrRam) {
      out.write(chrMem)
    }
  }

  open fun loadState(input: DataInputStream) {
    mirroring = MirroringMode.entries[input.readInt().coerceIn(0, MirroringMode.entries.lastIndex)]
    input.readFully(prgRam)
    if (rom.isChrRam) {
      input.readFully(chrMem)
    }
  }

  fun exportSram(): ByteArray = prgRam.copyOf()

  fun importSram(data: ByteArray) {
    val len = minOf(data.size, prgRam.size)
    data.copyInto(prgRam, 0, 0, len)
  }

  companion object {
    fun create(rom: NesRom): Mapper =
      when (rom.mapperId) {
        0 -> Mapper0(rom)
        1 -> Mapper1(rom)
        2 -> Mapper2(rom)
        3 -> Mapper3(rom)
        4 -> Mapper4(rom)
        7 -> Mapper7(rom)
        else -> throw UnsupportedOperationException("Mapper ${rom.mapperId} is not supported yet.")
      }

    fun isSupported(mapperId: Int): Boolean = mapperId in setOf(0, 1, 2, 3, 4, 7)
  }
}

/** Mapper 0 (NROM) */
class Mapper0(rom: NesRom) : Mapper(rom) {
  private val prgMask = if (rom.prgRom.size <= 16384) 0x3FFF else 0x7FFF

  override fun cpuRead(addr: Int): Int {
    return when {
      addr in 0x6000..0x7FFF -> prgRam[addr and 0x1FFF].toInt() and 0xFF
      addr >= 0x8000 -> rom.prgRom[(addr - 0x8000) and prgMask].toInt() and 0xFF
      else -> 0
    }
  }

  override fun cpuWrite(addr: Int, value: Int) {
    if (addr in 0x6000..0x7FFF) {
      prgRam[addr and 0x1FFF] = value.toByte()
    }
  }

  override fun ppuRead(addr: Int): Int = chrMem[addr and 0x1FFF].toInt() and 0xFF

  override fun ppuWrite(addr: Int, value: Int) {
    if (rom.isChrRam) {
      chrMem[addr and 0x1FFF] = value.toByte()
    }
  }
}

/** Mapper 1 (MMC1 / SxROM) */
class Mapper1(rom: NesRom) : Mapper(rom) {
  private var shiftReg = 0x10
  private var control = 0x0C
  private var chrBank0 = 0
  private var chrBank1 = 0
  private var prgBank = 0
  private var prgRamEnabled = true

  private val prgBankCount16k = (rom.prgRom.size / 16384).coerceAtLeast(1)
  private val chrBankCount4k = (chrMem.size / 4096).coerceAtLeast(1)

  override fun cpuRead(addr: Int): Int {
    if (addr in 0x6000..0x7FFF) {
      return if (prgRamEnabled) prgRam[addr and 0x1FFF].toInt() and 0xFF else 0
    }
    if (addr >= 0x8000) {
      val prgMode = (control ushr 2) and 0x03
      val bankOffset: Int
      when (prgMode) {
        0, 1 -> {
          val bank32k = ((prgBank and 0x0E) % prgBankCount16k)
          bankOffset = bank32k * 16384 + (addr - 0x8000)
        }
        2 -> {
          bankOffset =
            if (addr < 0xC000) {
              addr - 0x8000
            } else {
              val b = (prgBank and 0x0F) % prgBankCount16k
              b * 16384 + (addr - 0xC000)
            }
        }
        else -> {
          bankOffset =
            if (addr < 0xC000) {
              val b = (prgBank and 0x0F) % prgBankCount16k
              b * 16384 + (addr - 0x8000)
            } else {
              (prgBankCount16k - 1) * 16384 + (addr - 0xC000)
            }
        }
      }
      return rom.prgRom[bankOffset % rom.prgRom.size].toInt() and 0xFF
    }
    return 0
  }

  override fun cpuWrite(addr: Int, value: Int) {
    if (addr in 0x6000..0x7FFF) {
      if (prgRamEnabled) {
        prgRam[addr and 0x1FFF] = value.toByte()
      }
      return
    }
    if (addr < 0x8000) return

    if ((value and 0x80) != 0) {
      shiftReg = 0x10
      control = control or 0x0C
      return
    }

    val complete = (shiftReg and 0x01) != 0
    shiftReg = (shiftReg ushr 1) or ((value and 0x01) shl 4)
    if (complete) {
      val regValue = shiftReg and 0x1F
      when (addr and 0xE000) {
        0x8000 -> {
          control = regValue
          mirroring =
            when (control and 0x03) {
              0 -> MirroringMode.SINGLE_SCREEN_LOW
              1 -> MirroringMode.SINGLE_SCREEN_HIGH
              2 -> MirroringMode.VERTICAL
              else -> MirroringMode.HORIZONTAL
            }
        }
        0xA000 -> chrBank0 = regValue
        0xC000 -> chrBank1 = regValue
        0xE000 -> {
          prgBank = regValue and 0x0F
          prgRamEnabled = (regValue and 0x10) == 0
        }
      }
      shiftReg = 0x10
    }
  }

  override fun ppuRead(addr: Int): Int {
    val idx = resolveChrIndex(addr)
    return chrMem[idx].toInt() and 0xFF
  }

  override fun ppuWrite(addr: Int, value: Int) {
    if (rom.isChrRam) {
      chrMem[resolveChrIndex(addr)] = value.toByte()
    }
  }

  private fun resolveChrIndex(addr: Int): Int {
    val a = addr and 0x1FFF
    return if ((control and 0x10) == 0) {
      val bank8k = ((chrBank0 and 0x1E) % chrBankCount4k)
      (bank8k * 4096 + a) % chrMem.size
    } else {
      val bank4k = if (a < 0x1000) chrBank0 % chrBankCount4k else chrBank1 % chrBankCount4k
      (bank4k * 4096 + (a and 0x0FFF)) % chrMem.size
    }
  }

  override fun saveState(out: DataOutputStream) {
    super.saveState(out)
    out.writeInt(shiftReg)
    out.writeInt(control)
    out.writeInt(chrBank0)
    out.writeInt(chrBank1)
    out.writeInt(prgBank)
    out.writeBoolean(prgRamEnabled)
  }

  override fun loadState(input: DataInputStream) {
    super.loadState(input)
    shiftReg = input.readInt()
    control = input.readInt()
    chrBank0 = input.readInt()
    chrBank1 = input.readInt()
    prgBank = input.readInt()
    prgRamEnabled = input.readBoolean()
  }
}

/** Mapper 2 (UxROM) */
class Mapper2(rom: NesRom) : Mapper(rom) {
  private var selectedBank = 0
  private val prgBankCount16k = (rom.prgRom.size / 16384).coerceAtLeast(1)

  override fun cpuRead(addr: Int): Int {
    if (addr in 0x6000..0x7FFF) return prgRam[addr and 0x1FFF].toInt() and 0xFF
    if (addr >= 0x8000) {
      val offset =
        if (addr < 0xC000) {
          (selectedBank % prgBankCount16k) * 16384 + (addr - 0x8000)
        } else {
          (prgBankCount16k - 1) * 16384 + (addr - 0xC000)
        }
      return rom.prgRom[offset % rom.prgRom.size].toInt() and 0xFF
    }
    return 0
  }

  override fun cpuWrite(addr: Int, value: Int) {
    if (addr in 0x6000..0x7FFF) {
      prgRam[addr and 0x1FFF] = value.toByte()
    } else if (addr >= 0x8000) {
      selectedBank = value and 0x0F
    }
  }

  override fun ppuRead(addr: Int): Int = chrMem[addr and 0x1FFF].toInt() and 0xFF

  override fun ppuWrite(addr: Int, value: Int) {
    if (rom.isChrRam) {
      chrMem[addr and 0x1FFF] = value.toByte()
    }
  }

  override fun saveState(out: DataOutputStream) {
    super.saveState(out)
    out.writeInt(selectedBank)
  }

  override fun loadState(input: DataInputStream) {
    super.loadState(input)
    selectedBank = input.readInt()
  }
}

/** Mapper 3 (CNROM) */
class Mapper3(rom: NesRom) : Mapper(rom) {
  private var chrBank = 0
  private val prgMask = if (rom.prgRom.size <= 16384) 0x3FFF else 0x7FFF
  private val chrBankCount8k = (chrMem.size / 8192).coerceAtLeast(1)

  override fun cpuRead(addr: Int): Int {
    return when {
      addr in 0x6000..0x7FFF -> prgRam[addr and 0x1FFF].toInt() and 0xFF
      addr >= 0x8000 -> rom.prgRom[(addr - 0x8000) and prgMask].toInt() and 0xFF
      else -> 0
    }
  }

  override fun cpuWrite(addr: Int, value: Int) {
    if (addr in 0x6000..0x7FFF) {
      prgRam[addr and 0x1FFF] = value.toByte()
    } else if (addr >= 0x8000) {
      chrBank = (value and 0x0F) % chrBankCount8k
    }
  }

  override fun ppuRead(addr: Int): Int {
    val idx = (chrBank * 8192 + (addr and 0x1FFF)) % chrMem.size
    return chrMem[idx].toInt() and 0xFF
  }

  override fun ppuWrite(addr: Int, value: Int) {
    if (rom.isChrRam) {
      val idx = (chrBank * 8192 + (addr and 0x1FFF)) % chrMem.size
      chrMem[idx] = value.toByte()
    }
  }

  override fun saveState(out: DataOutputStream) {
    super.saveState(out)
    out.writeInt(chrBank)
  }

  override fun loadState(input: DataInputStream) {
    super.loadState(input)
    chrBank = input.readInt()
  }
}

/** Mapper 4 (MMC3 / TxROM) */
class Mapper4(rom: NesRom) : Mapper(rom) {
  private var targetReg = 0
  private var prgMode = 0
  private var chrInversion = 0
  private val regs = IntArray(8)
  private var prgRamEnabled = true
  private var irqLatch = 0
  private var irqCounter = 0
  private var irqReload = false
  private var irqEnabled = false
  private var irqFlag = false

  private val prgBankCount8k = (rom.prgRom.size / 8192).coerceAtLeast(1)
  private val chrBankCount1k = (chrMem.size / 1024).coerceAtLeast(1)

  override val irqPending: Boolean
    get() = irqFlag

  override fun clearIrq() {
    irqFlag = false
  }

  override fun onScanlineClock() {
    if (irqCounter == 0 || irqReload) {
      irqCounter = irqLatch
      irqReload = false
    } else {
      irqCounter--
    }
    if (irqCounter == 0 && irqEnabled) {
      irqFlag = true
    }
  }

  override fun cpuRead(addr: Int): Int {
    if (addr in 0x6000..0x7FFF) {
      return if (prgRamEnabled) prgRam[addr and 0x1FFF].toInt() and 0xFF else 0
    }
    if (addr >= 0x8000) {
      val bank8k =
        when (addr and 0xE000) {
          0x8000 -> if (prgMode == 0) regs[6] else prgBankCount8k - 2
          0xA000 -> regs[7]
          0xC000 -> if (prgMode == 0) prgBankCount8k - 2 else regs[6]
          else -> prgBankCount8k - 1
        }
      val resolvedBank = ((bank8k % prgBankCount8k) + prgBankCount8k) % prgBankCount8k
      val offset = resolvedBank * 8192 + (addr and 0x1FFF)
      return rom.prgRom[offset].toInt() and 0xFF
    }
    return 0
  }

  override fun cpuWrite(addr: Int, value: Int) {
    if (addr in 0x6000..0x7FFF) {
      if (prgRamEnabled) prgRam[addr and 0x1FFF] = value.toByte()
      return
    }
    if (addr < 0x8000) return

    val even = (addr and 0x01) == 0
    when (addr and 0xE000) {
      0x8000 -> {
        if (even) {
          targetReg = value and 0x07
          prgMode = (value ushr 6) and 0x01
          chrInversion = (value ushr 7) and 0x01
        } else {
          regs[targetReg] =
            when (targetReg) {
              0, 1 -> value and 0xFE
              6, 7 -> value and 0x3F
              else -> value and 0xFF
            }
        }
      }
      0xA000 -> {
        if (even) {
          if (rom.initialMirroring != MirroringMode.FOUR_SCREEN) {
            mirroring = if ((value and 0x01) == 0) MirroringMode.VERTICAL else MirroringMode.HORIZONTAL
          }
        } else {
          prgRamEnabled = (value and 0x80) != 0
        }
      }
      0xC000 -> {
        if (even) {
          irqLatch = value and 0xFF
        } else {
          irqReload = true
        }
      }
      0xE000 -> {
        if (even) {
          irqEnabled = false
          irqFlag = false
        } else {
          irqEnabled = true
        }
      }
    }
  }

  override fun ppuRead(addr: Int): Int = chrMem[resolveChrIndex(addr)].toInt() and 0xFF

  override fun ppuWrite(addr: Int, value: Int) {
    if (rom.isChrRam) {
      chrMem[resolveChrIndex(addr)] = value.toByte()
    }
  }

  private fun resolveChrIndex(addr: Int): Int {
    val a = addr and 0x1FFF
    val slot = a ushr 10
    val bank1k =
      if (chrInversion == 0) {
        when (slot) {
          0 -> regs[0] and 0xFE
          1 -> (regs[0] and 0xFE) + 1
          2 -> regs[1] and 0xFE
          3 -> (regs[1] and 0xFE) + 1
          4 -> regs[2]
          5 -> regs[3]
          6 -> regs[4]
          else -> regs[5]
        }
      } else {
        when (slot) {
          0 -> regs[2]
          1 -> regs[3]
          2 -> regs[4]
          3 -> regs[5]
          4 -> regs[0] and 0xFE
          5 -> (regs[0] and 0xFE) + 1
          6 -> regs[1] and 0xFE
          else -> (regs[1] and 0xFE) + 1
        }
      }
    val resolved = ((bank1k % chrBankCount1k) + chrBankCount1k) % chrBankCount1k
    return (resolved * 1024 + (a and 0x03FF)) % chrMem.size
  }

  override fun saveState(out: DataOutputStream) {
    super.saveState(out)
    out.writeInt(targetReg)
    out.writeInt(prgMode)
    out.writeInt(chrInversion)
    regs.forEach { out.writeInt(it) }
    out.writeBoolean(prgRamEnabled)
    out.writeInt(irqLatch)
    out.writeInt(irqCounter)
    out.writeBoolean(irqReload)
    out.writeBoolean(irqEnabled)
    out.writeBoolean(irqFlag)
  }

  override fun loadState(input: DataInputStream) {
    super.loadState(input)
    targetReg = input.readInt()
    prgMode = input.readInt()
    chrInversion = input.readInt()
    for (i in regs.indices) regs[i] = input.readInt()
    prgRamEnabled = input.readBoolean()
    irqLatch = input.readInt()
    irqCounter = input.readInt()
    irqReload = input.readBoolean()
    irqEnabled = input.readBoolean()
    irqFlag = input.readBoolean()
  }
}

/** Mapper 7 (AxROM) */
class Mapper7(rom: NesRom) : Mapper(rom) {
  private var prgBank = 0
  private val prgBankCount32k = (rom.prgRom.size / 32768).coerceAtLeast(1)

  init {
    mirroring = MirroringMode.SINGLE_SCREEN_LOW
  }

  override fun cpuRead(addr: Int): Int {
    if (addr >= 0x8000) {
      val offset = (prgBank % prgBankCount32k) * 32768 + (addr - 0x8000)
      return rom.prgRom[offset % rom.prgRom.size].toInt() and 0xFF
    }
    return 0
  }

  override fun cpuWrite(addr: Int, value: Int) {
    if (addr >= 0x8000) {
      prgBank = value and 0x07
      mirroring =
        if ((value and 0x10) != 0) MirroringMode.SINGLE_SCREEN_HIGH
        else MirroringMode.SINGLE_SCREEN_LOW
    }
  }

  override fun ppuRead(addr: Int): Int = chrMem[addr and 0x1FFF].toInt() and 0xFF

  override fun ppuWrite(addr: Int, value: Int) {
    if (rom.isChrRam) {
      chrMem[addr and 0x1FFF] = value.toByte()
    }
  }

  override fun saveState(out: DataOutputStream) {
    super.saveState(out)
    out.writeInt(prgBank)
  }

  override fun loadState(input: DataInputStream) {
    super.loadState(input)
    prgBank = input.readInt()
  }
}
