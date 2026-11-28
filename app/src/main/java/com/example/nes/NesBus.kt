package com.example.nes

import java.io.DataInputStream
import java.io.DataOutputStream

class NesBus(
  val mapper: Mapper,
  val ppu: Ppu2C02,
  val controller1: NesController,
  val controller2: NesController,
) {
  val ram = ByteArray(2048)
  lateinit var apu: Apu2A03
  var dmaStallCycles = 0

  fun reset() {
    ram.fill(0)
    dmaStallCycles = 0
  }

  fun read(addr: Int): Int {
    val a = addr and 0xFFFF
    return when {
      a < 0x2000 -> ram[a and 0x07FF].toInt() and 0xFF
      a < 0x4000 -> ppu.cpuRead(a)
      a == 0x4015 -> apu.readStatus()
      a == 0x4016 -> controller1.readSerial() or 0x40
      a == 0x4017 -> controller2.readSerial() or 0x40
      a < 0x4020 -> 0
      else -> mapper.cpuRead(a)
    }
  }

  fun write(addr: Int, value: Int, cpuTotalCycles: Long) {
    val a = addr and 0xFFFF
    val v = value and 0xFF
    when {
      a < 0x2000 -> ram[a and 0x07FF] = v.toByte()
      a < 0x4000 -> ppu.cpuWrite(a, v)
      a == 0x4014 -> {
        val base = v shl 8
        for (i in 0 until 256) {
          ppu.oam[i] = read(base + i).toByte()
        }
        dmaStallCycles += if ((cpuTotalCycles and 1L) == 1L) 514 else 513
      }
      a == 0x4016 -> {
        controller1.writeStrobe(v)
        controller2.writeStrobe(v)
      }
      a in 0x4000..0x4017 -> apu.writeRegister(a, v)
      a >= 0x4020 -> mapper.cpuWrite(a, v)
    }
  }

  fun saveState(out: DataOutputStream) {
    out.write(ram)
    out.writeInt(dmaStallCycles)
  }

  fun loadState(input: DataInputStream) {
    input.readFully(ram)
    dmaStallCycles = input.readInt()
  }
}
