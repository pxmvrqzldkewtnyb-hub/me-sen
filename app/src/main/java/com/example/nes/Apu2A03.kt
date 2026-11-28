package com.example.nes

import java.io.DataInputStream
import java.io.DataOutputStream

class Apu2A03(private val prgRead: (Int) -> Int) {
  companion object {
    const val SAMPLE_RATE = 44100
    private const val CPU_CLOCK_HZ = 1789773.0
    private const val CYCLES_PER_SAMPLE = CPU_CLOCK_HZ / SAMPLE_RATE

    private val LENGTH_TABLE =
      intArrayOf(
        10, 254, 20, 2, 40, 4, 80, 6, 160, 8, 60, 10, 14, 12, 26, 14,
        12, 16, 24, 18, 48, 20, 96, 22, 192, 24, 72, 26, 16, 28, 32, 30,
      )

    private val DUTY_TABLE =
      arrayOf(
        intArrayOf(0, 1, 0, 0, 0, 0, 0, 0),
        intArrayOf(0, 1, 1, 0, 0, 0, 0, 0),
        intArrayOf(0, 1, 1, 1, 1, 0, 0, 0),
        intArrayOf(1, 0, 0, 1, 1, 1, 1, 1),
      )

    private val TRIANGLE_SEQ =
      intArrayOf(
        15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0,
        0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15,
      )

    private val NOISE_PERIOD_TABLE =
      intArrayOf(4, 8, 16, 32, 64, 96, 128, 160, 202, 254, 380, 508, 762, 1016, 2034, 4068)

    private val DMC_RATE_TABLE =
      intArrayOf(428, 380, 340, 320, 286, 254, 226, 214, 190, 160, 142, 128, 106, 84, 72, 54)
  }

  private val pulse1 = PulseChannel(isChannel1 = true)
  private val pulse2 = PulseChannel(isChannel1 = false)
  private val triangle = TriangleChannel()
  private val noise = NoiseChannel()
  private val dmc = DmcChannel()

  private var frameMode = 0
  private var irqInhibit = false
  private var frameIrq = false
  private var frameStep = 0
  private var cycleAccum = 0.0
  private var apuCycleCount = 0L
  private var nextFrameQuarter = 3729L
  private var prevSampleFilter = 0.0f
  private var highPassState = 0.0f

  val sampleBuffer = ShortArray(1024)
  var sampleCount = 0
    private set

  val irqPending: Boolean
    get() = frameIrq || dmc.irqFlag

  fun reset() {
    pulse1.reset()
    pulse2.reset()
    triangle.reset()
    noise.reset()
    dmc.reset()
    frameMode = 0
    irqInhibit = false
    frameIrq = false
    frameStep = 0
    cycleAccum = 0.0
    apuCycleCount = 0L
    nextFrameQuarter = 3729L
    sampleCount = 0
    prevSampleFilter = 0.0f
    highPassState = 0.0f
  }

  fun beginFrame() {
    sampleCount = 0
  }

  fun readStatus(): Int {
    var status = 0
    if (pulse1.lengthCounter > 0) status = status or 0x01
    if (pulse2.lengthCounter > 0) status = status or 0x02
    if (triangle.lengthCounter > 0) status = status or 0x04
    if (noise.lengthCounter > 0) status = status or 0x08
    if (dmc.bytesRemaining > 0) status = status or 0x10
    if (frameIrq) status = status or 0x40
    if (dmc.irqFlag) status = status or 0x80
    frameIrq = false
    return status
  }

  fun writeRegister(addr: Int, value: Int) {
    val v = value and 0xFF
    when (addr) {
      0x4000 -> pulse1.writeCtrl(v)
      0x4001 -> pulse1.writeSweep(v)
      0x4002 -> pulse1.writeTimerLow(v)
      0x4003 -> pulse1.writeTimerHigh(v)
      0x4004 -> pulse2.writeCtrl(v)
      0x4005 -> pulse2.writeSweep(v)
      0x4006 -> pulse2.writeTimerLow(v)
      0x4007 -> pulse2.writeTimerHigh(v)
      0x4008 -> triangle.writeLinear(v)
      0x400A -> triangle.writeTimerLow(v)
      0x400B -> triangle.writeTimerHigh(v)
      0x400C -> noise.writeCtrl(v)
      0x400E -> noise.writePeriod(v)
      0x400F -> noise.writeLength(v)
      0x4010 -> dmc.writeCtrl(v)
      0x4011 -> dmc.writeDirect(v)
      0x4012 -> dmc.writeAddr(v)
      0x4013 -> dmc.writeLength(v)
      0x4015 -> {
        pulse1.setChannelEnabled((v and 0x01) != 0)
        pulse2.setChannelEnabled((v and 0x02) != 0)
        triangle.setChannelEnabled((v and 0x04) != 0)
        noise.setChannelEnabled((v and 0x08) != 0)
        dmc.setChannelEnabled((v and 0x10) != 0)
        dmc.irqFlag = false
      }
      0x4017 -> {
        frameMode = if ((v and 0x80) != 0) 1 else 0
        irqInhibit = (v and 0x40) != 0
        if (irqInhibit) frameIrq = false
        frameStep = 0
        if (frameMode == 1) {
          clockQuarterFrame()
          clockHalfFrame()
        }
        nextFrameQuarter = apuCycleCount + 7457L
      }
    }
  }

  fun stepCpuCycles(cycles: Int) {
    for (i in 0 until cycles) {
      apuCycleCount++
      triangle.stepTimer()
      if ((apuCycleCount and 1L) == 0L) {
        pulse1.stepTimer()
        pulse2.stepTimer()
        noise.stepTimer()
        dmc.stepTimer()
      }

      if (apuCycleCount >= nextFrameQuarter) {
        clockFrameSequencer()
      }

      cycleAccum += 1.0
      if (cycleAccum >= CYCLES_PER_SAMPLE) {
        cycleAccum -= CYCLES_PER_SAMPLE
        if (sampleCount < sampleBuffer.size) {
          sampleBuffer[sampleCount++] = mixSample()
        }
      }
    }
  }

  private fun clockFrameSequencer() {
    if (frameMode == 0) {
      when (frameStep) {
        0 -> {
          clockQuarterFrame()
          nextFrameQuarter += 3728L
        }
        1 -> {
          clockQuarterFrame()
          clockHalfFrame()
          nextFrameQuarter += 3728L
        }
        2 -> {
          clockQuarterFrame()
          nextFrameQuarter += 3729L
        }
        3 -> {
          clockQuarterFrame()
          clockHalfFrame()
          if (!irqInhibit) frameIrq = true
          nextFrameQuarter += 3729L
        }
      }
      frameStep = (frameStep + 1) and 3
    } else {
      when (frameStep) {
        0 -> {
          clockQuarterFrame()
          nextFrameQuarter += 3728L
        }
        1 -> {
          clockQuarterFrame()
          clockHalfFrame()
          nextFrameQuarter += 3728L
        }
        2 -> {
          clockQuarterFrame()
          nextFrameQuarter += 3729L
        }
        3 -> nextFrameQuarter += 3729L
        4 -> {
          clockQuarterFrame()
          clockHalfFrame()
          nextFrameQuarter += 3729L
        }
      }
      frameStep = (frameStep + 1) % 5
    }
  }

  private fun clockQuarterFrame() {
    pulse1.clockEnvelope()
    pulse2.clockEnvelope()
    triangle.clockLinearCounter()
    noise.clockEnvelope()
  }

  private fun clockHalfFrame() {
    pulse1.clockLengthAndSweep()
    pulse2.clockLengthAndSweep()
    triangle.clockLength()
    noise.clockLength()
  }

  private fun mixSample(): Short {
    val p1 = pulse1.output()
    val p2 = pulse2.output()
    val tri = triangle.output()
    val noi = noise.output()
    val d = dmc.outputLevel

    val pulseSum = p1 + p2
    val pulseOut =
      if (pulseSum == 0) 0.0f else 95.88f / ((8128.0f / pulseSum.toFloat()) + 100.0f)

    val tndSum = (tri / 8227.0f) + (noi / 12241.0f) + (d / 22638.0f)
    val tndOut = if (tndSum == 0.0f) 0.0f else 159.79f / ((1.0f / tndSum) + 100.0f)

    val raw = pulseOut + tndOut
    // Simple DC blocker high-pass + gentle low-pass smoothing
    val hp = raw - highPassState
    highPassState += hp * 0.005f
    prevSampleFilter += (hp - prevSampleFilter) * 0.65f
    val scaled = (prevSampleFilter * 28000.0f).toInt().coerceIn(-32767, 32767)
    return scaled.toShort()
  }

  fun saveState(out: DataOutputStream) {
    out.writeInt(frameMode)
    out.writeBoolean(irqInhibit)
    out.writeBoolean(frameIrq)
    out.writeInt(frameStep)
    out.writeDouble(cycleAccum)
    out.writeLong(apuCycleCount)
    out.writeLong(nextFrameQuarter)
    pulse1.saveState(out)
    pulse2.saveState(out)
    triangle.saveState(out)
    noise.saveState(out)
    dmc.saveState(out)
  }

  fun loadState(input: DataInputStream) {
    frameMode = input.readInt()
    irqInhibit = input.readBoolean()
    frameIrq = input.readBoolean()
    frameStep = input.readInt()
    cycleAccum = input.readDouble()
    apuCycleCount = input.readLong()
    nextFrameQuarter = input.readLong()
    pulse1.loadState(input)
    pulse2.loadState(input)
    triangle.loadState(input)
    noise.loadState(input)
    dmc.loadState(input)
  }

  private class Envelope {
    var startFlag = false
    var loop = false
    var constantVolume = false
    var period = 0
    var divider = 0
    var decayLevel = 0

    fun reset() {
      startFlag = false
      loop = false
      constantVolume = false
      period = 0
      divider = 0
      decayLevel = 0
    }

    fun write(v: Int) {
      loop = (v and 0x20) != 0
      constantVolume = (v and 0x10) != 0
      period = v and 0x0F
    }

    fun clock() {
      if (!startFlag) {
        if (divider == 0) {
          divider = period
          if (decayLevel > 0) {
            decayLevel--
          } else if (loop) {
            decayLevel = 15
          }
        } else {
          divider--
        }
      } else {
        startFlag = false
        decayLevel = 15
        divider = period
      }
    }

    fun volume(): Int = if (constantVolume) period else decayLevel

    fun saveState(out: DataOutputStream) {
      out.writeBoolean(startFlag)
      out.writeBoolean(loop)
      out.writeBoolean(constantVolume)
      out.writeInt(period)
      out.writeInt(divider)
      out.writeInt(decayLevel)
    }

    fun loadState(input: DataInputStream) {
      startFlag = input.readBoolean()
      loop = input.readBoolean()
      constantVolume = input.readBoolean()
      period = input.readInt()
      divider = input.readInt()
      decayLevel = input.readInt()
    }
  }

  private class PulseChannel(private val isChannel1: Boolean) {
    var enabled = false
    var duty = 0
    var dutyPos = 0
    var lengthCounter = 0
    var timerPeriod = 0
    var timerValue = 0
    val envelope = Envelope()

    var sweepEnabled = false
    var sweepPeriod = 0
    var sweepNegate = false
    var sweepShift = 0
    var sweepReload = false
    var sweepDivider = 0

    fun reset() {
      enabled = false
      duty = 0
      dutyPos = 0
      lengthCounter = 0
      timerPeriod = 0
      timerValue = 0
      envelope.reset()
      sweepEnabled = false
      sweepPeriod = 0
      sweepNegate = false
      sweepShift = 0
      sweepReload = false
      sweepDivider = 0
    }

    fun setChannelEnabled(e: Boolean) {
      enabled = e
      if (!e) lengthCounter = 0
    }

    fun writeCtrl(v: Int) {
      duty = (v ushr 6) and 0x03
      envelope.write(v)
    }

    fun writeSweep(v: Int) {
      sweepEnabled = (v and 0x80) != 0
      sweepPeriod = (v ushr 4) and 0x07
      sweepNegate = (v and 0x08) != 0
      sweepShift = v and 0x07
      sweepReload = true
    }

    fun writeTimerLow(v: Int) {
      timerPeriod = (timerPeriod and 0x700) or v
    }

    fun writeTimerHigh(v: Int) {
      timerPeriod = (timerPeriod and 0x0FF) or ((v and 0x07) shl 8)
      if (enabled) {
        lengthCounter = LENGTH_TABLE[(v ushr 3) and 0x1F]
      }
      dutyPos = 0
      envelope.startFlag = true
    }

    fun stepTimer() {
      if (timerValue == 0) {
        timerValue = timerPeriod
        dutyPos = (dutyPos + 1) and 0x07
      } else {
        timerValue--
      }
    }

    fun clockEnvelope() = envelope.clock()

    fun clockLengthAndSweep() {
      if (!envelope.loop && lengthCounter > 0) {
        lengthCounter--
      }
      val change = timerPeriod ushr sweepShift
      val target =
        if (sweepNegate) {
          timerPeriod - change - (if (isChannel1) 1 else 0)
        } else {
          timerPeriod + change
        }
      if (sweepDivider == 0 && sweepEnabled && sweepShift > 0 && timerPeriod >= 8 && target <= 0x7FF) {
        timerPeriod = target
      }
      if (sweepDivider == 0 || sweepReload) {
        sweepDivider = sweepPeriod
        sweepReload = false
      } else {
        sweepDivider--
      }
    }

    fun output(): Int {
      if (!enabled || lengthCounter == 0 || timerPeriod < 8 || timerPeriod > 0x7FF) return 0
      if (DUTY_TABLE[duty][dutyPos] == 0) return 0
      return envelope.volume()
    }

    fun saveState(out: DataOutputStream) {
      out.writeBoolean(enabled)
      out.writeInt(duty)
      out.writeInt(dutyPos)
      out.writeInt(lengthCounter)
      out.writeInt(timerPeriod)
      out.writeInt(timerValue)
      envelope.saveState(out)
      out.writeBoolean(sweepEnabled)
      out.writeInt(sweepPeriod)
      out.writeBoolean(sweepNegate)
      out.writeInt(sweepShift)
      out.writeBoolean(sweepReload)
      out.writeInt(sweepDivider)
    }

    fun loadState(input: DataInputStream) {
      enabled = input.readBoolean()
      duty = input.readInt()
      dutyPos = input.readInt()
      lengthCounter = input.readInt()
      timerPeriod = input.readInt()
      timerValue = input.readInt()
      envelope.loadState(input)
      sweepEnabled = input.readBoolean()
      sweepPeriod = input.readInt()
      sweepNegate = input.readBoolean()
      sweepShift = input.readInt()
      sweepReload = input.readBoolean()
      sweepDivider = input.readInt()
    }
  }

  private class TriangleChannel {
    var enabled = false
    var controlFlag = false
    var linearReload = 0
    var linearCounter = 0
    var linearReloadFlag = false
    var lengthCounter = 0
    var timerPeriod = 0
    var timerValue = 0
    var seqPos = 0

    fun reset() {
      enabled = false
      controlFlag = false
      linearReload = 0
      linearCounter = 0
      linearReloadFlag = false
      lengthCounter = 0
      timerPeriod = 0
      timerValue = 0
      seqPos = 0
    }

    fun setChannelEnabled(e: Boolean) {
      enabled = e
      if (!e) lengthCounter = 0
    }

    fun writeLinear(v: Int) {
      controlFlag = (v and 0x80) != 0
      linearReload = v and 0x7F
    }

    fun writeTimerLow(v: Int) {
      timerPeriod = (timerPeriod and 0x700) or v
    }

    fun writeTimerHigh(v: Int) {
      timerPeriod = (timerPeriod and 0x0FF) or ((v and 0x07) shl 8)
      if (enabled) {
        lengthCounter = LENGTH_TABLE[(v ushr 3) and 0x1F]
      }
      linearReloadFlag = true
    }

    fun stepTimer() {
      if (timerValue == 0) {
        timerValue = timerPeriod
        if (lengthCounter > 0 && linearCounter > 0 && timerPeriod >= 2) {
          seqPos = (seqPos + 1) and 0x1F
        }
      } else {
        timerValue--
      }
    }

    fun clockLinearCounter() {
      if (linearReloadFlag) {
        linearCounter = linearReload
      } else if (linearCounter > 0) {
        linearCounter--
      }
      if (!controlFlag) {
        linearReloadFlag = false
      }
    }

    fun clockLength() {
      if (!controlFlag && lengthCounter > 0) {
        lengthCounter--
      }
    }

    fun output(): Int {
      if (!enabled || lengthCounter == 0 || linearCounter == 0) return 0
      return TRIANGLE_SEQ[seqPos]
    }

    fun saveState(out: DataOutputStream) {
      out.writeBoolean(enabled)
      out.writeBoolean(controlFlag)
      out.writeInt(linearReload)
      out.writeInt(linearCounter)
      out.writeBoolean(linearReloadFlag)
      out.writeInt(lengthCounter)
      out.writeInt(timerPeriod)
      out.writeInt(timerValue)
      out.writeInt(seqPos)
    }

    fun loadState(input: DataInputStream) {
      enabled = input.readBoolean()
      controlFlag = input.readBoolean()
      linearReload = input.readInt()
      linearCounter = input.readInt()
      linearReloadFlag = input.readBoolean()
      lengthCounter = input.readInt()
      timerPeriod = input.readInt()
      timerValue = input.readInt()
      seqPos = input.readInt()
    }
  }

  private class NoiseChannel {
    var enabled = false
    var mode = false
    var period = NOISE_PERIOD_TABLE[0]
    var timerValue = 0
    var lengthCounter = 0
    var shiftReg = 1
    val envelope = Envelope()

    fun reset() {
      enabled = false
      mode = false
      period = NOISE_PERIOD_TABLE[0]
      timerValue = 0
      lengthCounter = 0
      shiftReg = 1
      envelope.reset()
    }

    fun setChannelEnabled(e: Boolean) {
      enabled = e
      if (!e) lengthCounter = 0
    }

    fun writeCtrl(v: Int) = envelope.write(v)

    fun writePeriod(v: Int) {
      mode = (v and 0x80) != 0
      period = NOISE_PERIOD_TABLE[v and 0x0F]
    }

    fun writeLength(v: Int) {
      if (enabled) {
        lengthCounter = LENGTH_TABLE[(v ushr 3) and 0x1F]
      }
      envelope.startFlag = true
    }

    fun stepTimer() {
      if (timerValue == 0) {
        timerValue = period / 2
        val tapBit = if (mode) 6 else 1
        val feedback = (shiftReg and 1) xor ((shiftReg ushr tapBit) and 1)
        shiftReg = (shiftReg ushr 1) or (feedback shl 14)
      } else {
        timerValue--
      }
    }

    fun clockEnvelope() = envelope.clock()

    fun clockLength() {
      if (!envelope.loop && lengthCounter > 0) {
        lengthCounter--
      }
    }

    fun output(): Int {
      if (!enabled || lengthCounter == 0 || (shiftReg and 1) != 0) return 0
      return envelope.volume()
    }

    fun saveState(out: DataOutputStream) {
      out.writeBoolean(enabled)
      out.writeBoolean(mode)
      out.writeInt(period)
      out.writeInt(timerValue)
      out.writeInt(lengthCounter)
      out.writeInt(shiftReg)
      envelope.saveState(out)
    }

    fun loadState(input: DataInputStream) {
      enabled = input.readBoolean()
      mode = input.readBoolean()
      period = input.readInt()
      timerValue = input.readInt()
      lengthCounter = input.readInt()
      shiftReg = input.readInt()
      envelope.loadState(input)
    }
  }

  private inner class DmcChannel {
    var irqEnabled = false
    var irqFlag = false
    var loop = false
    var rate = DMC_RATE_TABLE[0] / 2
    var timerValue = 0
    var outputLevel = 0
    var sampleAddr = 0xC000
    var sampleLength = 1
    var currentAddr = 0xC000
    var bytesRemaining = 0
    var shiftReg = 0
    var bitsRemaining = 0
    var silence = true

    fun reset() {
      irqEnabled = false
      irqFlag = false
      loop = false
      rate = DMC_RATE_TABLE[0] / 2
      timerValue = 0
      outputLevel = 0
      sampleAddr = 0xC000
      sampleLength = 1
      currentAddr = 0xC000
      bytesRemaining = 0
      shiftReg = 0
      bitsRemaining = 0
      silence = true
    }

    fun writeCtrl(v: Int) {
      irqEnabled = (v and 0x80) != 0
      if (!irqEnabled) irqFlag = false
      loop = (v and 0x40) != 0
      rate = DMC_RATE_TABLE[v and 0x0F] / 2
    }

    fun writeDirect(v: Int) {
      outputLevel = v and 0x7F
    }

    fun writeAddr(v: Int) {
      sampleAddr = 0xC000 or (v shl 6)
    }

    fun writeLength(v: Int) {
      sampleLength = (v shl 4) or 1
    }

    fun setChannelEnabled(e: Boolean) {
      if (!e) {
        bytesRemaining = 0
      } else if (bytesRemaining == 0) {
        currentAddr = sampleAddr
        bytesRemaining = sampleLength
      }
    }

    fun stepTimer() {
      if (timerValue == 0) {
        timerValue = rate
        if (!silence) {
          if ((shiftReg and 1) != 0) {
            if (outputLevel <= 125) outputLevel += 2
          } else {
            if (outputLevel >= 2) outputLevel -= 2
          }
          shiftReg = shiftReg ushr 1
        }
        if (bitsRemaining > 0) {
          bitsRemaining--
        }
        if (bitsRemaining == 0) {
          bitsRemaining = 8
          if (bytesRemaining > 0) {
            silence = false
            shiftReg = prgRead(currentAddr)
            currentAddr = if (currentAddr == 0xFFFF) 0x8000 else currentAddr + 1
            bytesRemaining--
            if (bytesRemaining == 0) {
              if (loop) {
                currentAddr = sampleAddr
                bytesRemaining = sampleLength
              } else if (irqEnabled) {
                irqFlag = true
              }
            }
          } else {
            silence = true
          }
        }
      } else {
        timerValue--
      }
    }

    fun saveState(out: DataOutputStream) {
      out.writeBoolean(irqEnabled)
      out.writeBoolean(irqFlag)
      out.writeBoolean(loop)
      out.writeInt(rate)
      out.writeInt(timerValue)
      out.writeInt(outputLevel)
      out.writeInt(sampleAddr)
      out.writeInt(sampleLength)
      out.writeInt(currentAddr)
      out.writeInt(bytesRemaining)
      out.writeInt(shiftReg)
      out.writeInt(bitsRemaining)
      out.writeBoolean(silence)
    }

    fun loadState(input: DataInputStream) {
      irqEnabled = input.readBoolean()
      irqFlag = input.readBoolean()
      loop = input.readBoolean()
      rate = input.readInt()
      timerValue = input.readInt()
      outputLevel = input.readInt()
      sampleAddr = input.readInt()
      sampleLength = input.readInt()
      currentAddr = input.readInt()
      bytesRemaining = input.readInt()
      shiftReg = input.readInt()
      bitsRemaining = input.readInt()
      silence = input.readBoolean()
    }
  }
}
