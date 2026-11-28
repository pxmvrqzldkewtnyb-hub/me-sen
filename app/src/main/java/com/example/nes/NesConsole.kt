package com.example.nes

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

class NesConsole(val rom: NesRom) {
  companion object {
    private const val STATE_MAGIC = 0x4E4C5354 // "NLST"
    private const val STATE_VERSION = 1
  }

  val mapper: Mapper = Mapper.create(rom)
  val ppu = Ppu2C02(mapper)
  val controller1 = NesController()
  val controller2 = NesController()
  val bus = NesBus(mapper, ppu, controller1, controller2)
  val apu = Apu2A03 { addr -> bus.read(addr) }
  val cpu = Cpu6502(bus)

  init {
    bus.apu = apu
    reset()
  }

  fun reset() {
    bus.reset()
    ppu.reset()
    apu.reset()
    cpu.reset()
  }

  fun stepFrame(): IntArray {
    ppu.frameComplete = false
    apu.beginFrame()
    var safetyCycles = 0
    while (!ppu.frameComplete && safetyCycles < 40000) {
      val cpuCycles =
        when {
          ppu.nmiPending -> {
            ppu.nmiPending = false
            cpu.nmi()
          }
          mapper.irqPending || apu.irqPending -> {
            val irqCycles = cpu.irq()
            if (irqCycles > 0) irqCycles else cpu.step()
          }
          else -> cpu.step()
        }
      ppu.stepCycles(cpuCycles * 3)
      apu.stepCpuCycles(cpuCycles)
      safetyCycles += cpuCycles
    }
    return ppu.frameBuffer
  }

  fun saveState(): ByteArray {
    val baos = ByteArrayOutputStream(32768)
    DataOutputStream(baos).use { out ->
      out.writeInt(STATE_MAGIC)
      out.writeInt(STATE_VERSION)
      out.writeUTF(rom.romHash)
      cpu.saveState(out)
      bus.saveState(out)
      ppu.saveState(out)
      apu.saveState(out)
      mapper.saveState(out)
      controller1.saveState(out)
      controller2.saveState(out)
    }
    return baos.toByteArray()
  }

  fun loadState(bytes: ByteArray): Boolean {
    return runCatching {
      DataInputStream(ByteArrayInputStream(bytes)).use { input ->
        val magic = input.readInt()
        val version = input.readInt()
        val hash = input.readUTF()
        if (magic != STATE_MAGIC || version != STATE_VERSION || hash != rom.romHash) {
          return false
        }
        cpu.loadState(input)
        bus.loadState(input)
        ppu.loadState(input)
        apu.loadState(input)
        mapper.loadState(input)
        controller1.loadState(input)
        controller2.loadState(input)
        true
      }
    }.getOrDefault(false)
  }
}
