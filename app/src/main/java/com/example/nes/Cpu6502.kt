package com.example.nes

import java.io.DataInputStream
import java.io.DataOutputStream

class Cpu6502(private val bus: NesBus) {
  companion object {
    private const val FLAG_C = 0x01
    private const val FLAG_Z = 0x02
    private const val FLAG_I = 0x04
    private const val FLAG_D = 0x08
    private const val FLAG_B = 0x10
    private const val FLAG_U = 0x20
    private const val FLAG_V = 0x40
    private const val FLAG_N = 0x80
  }

  var a = 0
  var x = 0
  var y = 0
  var sp = 0xFD
  var pc = 0x8000
  var status = FLAG_U or FLAG_I
  var totalCycles = 0L

  fun reset() {
    a = 0
    x = 0
    y = 0
    sp = 0xFD
    status = FLAG_U or FLAG_I
    pc = read16(0xFFFC)
    totalCycles = 7L
  }

  fun nmi(): Int {
    push16(pc)
    push((status and FLAG_B.inv()) or FLAG_U)
    setFlag(FLAG_I, true)
    pc = read16(0xFFFA)
    totalCycles += 7
    return 7
  }

  fun irq(): Int {
    if ((status and FLAG_I) != 0) return 0
    push16(pc)
    push((status and FLAG_B.inv()) or FLAG_U)
    setFlag(FLAG_I, true)
    pc = read16(0xFFFE)
    totalCycles += 7
    return 7
  }

  fun step(): Int {
    if (bus.dmaStallCycles > 0) {
      bus.dmaStallCycles--
      totalCycles++
      return 1
    }

    val opcode = read(pc++)
    pc = pc and 0xFFFF
    var cycles = executeOpcode(opcode)
    if (bus.dmaStallCycles > 0) {
      cycles += bus.dmaStallCycles
      bus.dmaStallCycles = 0
    }
    totalCycles += cycles
    return cycles
  }

  private fun read(addr: Int): Int = bus.read(addr)

  private fun write(addr: Int, value: Int) = bus.write(addr, value, totalCycles)

  private fun read16(addr: Int): Int {
    val lo = read(addr)
    val hi = read((addr + 1) and 0xFFFF)
    return lo or (hi shl 8)
  }

  private fun push(v: Int) {
    write(0x0100 or (sp and 0xFF), v and 0xFF)
    sp = (sp - 1) and 0xFF
  }

  private fun pull(): Int {
    sp = (sp + 1) and 0xFF
    return read(0x0100 or sp)
  }

  private fun push16(v: Int) {
    push((v ushr 8) and 0xFF)
    push(v and 0xFF)
  }

  private fun pull16(): Int {
    val lo = pull()
    val hi = pull()
    return lo or (hi shl 8)
  }

  private fun setFlag(flag: Int, cond: Boolean) {
    status = if (cond) (status or flag) else (status and flag.inv())
  }

  private fun updateZN(value: Int) {
    val v = value and 0xFF
    setFlag(FLAG_Z, v == 0)
    setFlag(FLAG_N, (v and 0x80) != 0)
  }

  // Addressing Mode Helpers
  private fun imm(): Int = pc.also { pc = (pc + 1) and 0xFFFF }

  private fun zp(): Int = read(imm())

  private fun zpx(): Int = (zp() + x) and 0xFF

  private fun zpy(): Int = (zp() + y) and 0xFF

  private fun abs(): Int {
    val lo = read(imm())
    val hi = read(imm())
    return lo or (hi shl 8)
  }

  private fun absX(checkPage: Boolean): Pair<Int, Int> {
    val base = abs()
    val addr = (base + x) and 0xFFFF
    val extra = if (checkPage && ((base and 0xFF00) != (addr and 0xFF00))) 1 else 0
    return addr to extra
  }

  private fun absY(checkPage: Boolean): Pair<Int, Int> {
    val base = abs()
    val addr = (base + y) and 0xFFFF
    val extra = if (checkPage && ((base and 0xFF00) != (addr and 0xFF00))) 1 else 0
    return addr to extra
  }

  private fun indX(): Int {
    val zpAddr = (read(imm()) + x) and 0xFF
    val lo = read(zpAddr)
    val hi = read((zpAddr + 1) and 0xFF)
    return lo or (hi shl 8)
  }

  private fun indY(checkPage: Boolean): Pair<Int, Int> {
    val zpAddr = read(imm())
    val lo = read(zpAddr)
    val hi = read((zpAddr + 1) and 0xFF)
    val base = lo or (hi shl 8)
    val addr = (base + y) and 0xFFFF
    val extra = if (checkPage && ((base and 0xFF00) != (addr and 0xFF00))) 1 else 0
    return addr to extra
  }

  private fun branch(condition: Boolean): Int {
    val offsetByte = read(imm())
    if (!condition) return 2
    val offset = if ((offsetByte and 0x80) != 0) offsetByte - 256 else offsetByte
    val nextPc = (pc + offset) and 0xFFFF
    val extra = if ((pc and 0xFF00) != (nextPc and 0xFF00)) 2 else 1
    pc = nextPc
    return 2 + extra
  }

  private fun adc(v: Int) {
    val carry = if ((status and FLAG_C) != 0) 1 else 0
    val sum = a + v + carry
    setFlag(FLAG_C, sum > 0xFF)
    setFlag(FLAG_V, ((a xor sum) and (v xor sum) and 0x80) != 0)
    a = sum and 0xFF
    updateZN(a)
  }

  private fun sbc(v: Int) = adc(v xor 0xFF)

  private fun cmp(reg: Int, v: Int) {
    val diff = reg - v
    setFlag(FLAG_C, reg >= v)
    updateZN(diff and 0xFF)
  }

  private fun asl(v: Int): Int {
    setFlag(FLAG_C, (v and 0x80) != 0)
    val res = (v shl 1) and 0xFF
    updateZN(res)
    return res
  }

  private fun lsr(v: Int): Int {
    setFlag(FLAG_C, (v and 0x01) != 0)
    val res = (v ushr 1) and 0xFF
    updateZN(res)
    return res
  }

  private fun rol(v: Int): Int {
    val c = if ((status and FLAG_C) != 0) 1 else 0
    setFlag(FLAG_C, (v and 0x80) != 0)
    val res = ((v shl 1) or c) and 0xFF
    updateZN(res)
    return res
  }

  private fun ror(v: Int): Int {
    val c = if ((status and FLAG_C) != 0) 0x80 else 0
    setFlag(FLAG_C, (v and 0x01) != 0)
    val res = ((v ushr 1) or c) and 0xFF
    updateZN(res)
    return res
  }

  private fun bit(v: Int) {
    setFlag(FLAG_Z, (a and v) == 0)
    setFlag(FLAG_V, (v and 0x40) != 0)
    setFlag(FLAG_N, (v and 0x80) != 0)
  }

  private fun executeOpcode(op: Int): Int {
    return when (op) {
      // LDA
      0xA9 -> { a = read(imm()); updateZN(a); 2 }
      0xA5 -> { a = read(zp()); updateZN(a); 3 }
      0xB5 -> { a = read(zpx()); updateZN(a); 4 }
      0xAD -> { a = read(abs()); updateZN(a); 4 }
      0xBD -> { val (ad, ex) = absX(true); a = read(ad); updateZN(a); 4 + ex }
      0xB9 -> { val (ad, ex) = absY(true); a = read(ad); updateZN(a); 4 + ex }
      0xA1 -> { a = read(indX()); updateZN(a); 6 }
      0xB1 -> { val (ad, ex) = indY(true); a = read(ad); updateZN(a); 5 + ex }

      // LDX
      0xA2 -> { x = read(imm()); updateZN(x); 2 }
      0xA6 -> { x = read(zp()); updateZN(x); 3 }
      0xB6 -> { x = read(zpy()); updateZN(x); 4 }
      0xAE -> { x = read(abs()); updateZN(x); 4 }
      0xBE -> { val (ad, ex) = absY(true); x = read(ad); updateZN(x); 4 + ex }

      // LDY
      0xA0 -> { y = read(imm()); updateZN(y); 2 }
      0xA4 -> { y = read(zp()); updateZN(y); 3 }
      0xB4 -> { y = read(zpx()); updateZN(y); 4 }
      0xAC -> { y = read(abs()); updateZN(y); 4 }
      0xBC -> { val (ad, ex) = absX(true); y = read(ad); updateZN(y); 4 + ex }

      // STA
      0x85 -> { write(zp(), a); 3 }
      0x95 -> { write(zpx(), a); 4 }
      0x8D -> { write(abs(), a); 4 }
      0x9D -> { val (ad, _) = absX(false); write(ad, a); 5 }
      0x99 -> { val (ad, _) = absY(false); write(ad, a); 5 }
      0x81 -> { write(indX(), a); 6 }
      0x91 -> { val (ad, _) = indY(false); write(ad, a); 6 }

      // STX
      0x86 -> { write(zp(), x); 3 }
      0x96 -> { write(zpy(), x); 4 }
      0x8E -> { write(abs(), x); 4 }

      // STY
      0x84 -> { write(zp(), y); 3 }
      0x94 -> { write(zpx(), y); 4 }
      0x8C -> { write(abs(), y); 4 }

      // Transfers
      0xAA -> { x = a; updateZN(x); 2 }
      0xA8 -> { y = a; updateZN(y); 2 }
      0x8A -> { a = x; updateZN(a); 2 }
      0x98 -> { a = y; updateZN(a); 2 }
      0xBA -> { x = sp; updateZN(x); 2 }
      0x9A -> { sp = x; 2 }

      // Stack
      0x48 -> { push(a); 3 }
      0x68 -> { a = pull(); updateZN(a); 4 }
      0x08 -> { push(status or FLAG_B or FLAG_U); 3 }
      0x28 -> { status = (pull() and FLAG_B.inv()) or FLAG_U; 4 }

      // Logical AND
      0x29 -> { a = a and read(imm()); updateZN(a); 2 }
      0x25 -> { a = a and read(zp()); updateZN(a); 3 }
      0x35 -> { a = a and read(zpx()); updateZN(a); 4 }
      0x2D -> { a = a and read(abs()); updateZN(a); 4 }
      0x3D -> { val (ad, ex) = absX(true); a = a and read(ad); updateZN(a); 4 + ex }
      0x39 -> { val (ad, ex) = absY(true); a = a and read(ad); updateZN(a); 4 + ex }
      0x21 -> { a = a and read(indX()); updateZN(a); 6 }
      0x31 -> { val (ad, ex) = indY(true); a = a and read(ad); updateZN(a); 5 + ex }

      // Logical ORA
      0x09 -> { a = a or read(imm()); updateZN(a); 2 }
      0x05 -> { a = a or read(zp()); updateZN(a); 3 }
      0x15 -> { a = a or read(zpx()); updateZN(a); 4 }
      0x0D -> { a = a or read(abs()); updateZN(a); 4 }
      0x1D -> { val (ad, ex) = absX(true); a = a or read(ad); updateZN(a); 4 + ex }
      0x19 -> { val (ad, ex) = absY(true); a = a or read(ad); updateZN(a); 4 + ex }
      0x01 -> { a = a or read(indX()); updateZN(a); 6 }
      0x11 -> { val (ad, ex) = indY(true); a = a or read(ad); updateZN(a); 5 + ex }

      // Logical EOR
      0x49 -> { a = a xor read(imm()); updateZN(a); 2 }
      0x45 -> { a = a xor read(zp()); updateZN(a); 3 }
      0x55 -> { a = a xor read(zpx()); updateZN(a); 4 }
      0x4D -> { a = a xor read(abs()); updateZN(a); 4 }
      0x5D -> { val (ad, ex) = absX(true); a = a xor read(ad); updateZN(a); 4 + ex }
      0x59 -> { val (ad, ex) = absY(true); a = a xor read(ad); updateZN(a); 4 + ex }
      0x41 -> { a = a xor read(indX()); updateZN(a); 6 }
      0x51 -> { val (ad, ex) = indY(true); a = a xor read(ad); updateZN(a); 5 + ex }

      // BIT
      0x24 -> { bit(read(zp())); 3 }
      0x2C -> { bit(read(abs())); 4 }

      // ADC
      0x69 -> { adc(read(imm())); 2 }
      0x65 -> { adc(read(zp())); 3 }
      0x75 -> { adc(read(zpx())); 4 }
      0x6D -> { adc(read(abs())); 4 }
      0x7D -> { val (ad, ex) = absX(true); adc(read(ad)); 4 + ex }
      0x79 -> { val (ad, ex) = absY(true); adc(read(ad)); 4 + ex }
      0x61 -> { adc(read(indX())); 6 }
      0x71 -> { val (ad, ex) = indY(true); adc(read(ad)); 5 + ex }

      // SBC
      0xE9, 0xEB -> { sbc(read(imm())); 2 }
      0xE5 -> { sbc(read(zp())); 3 }
      0xF5 -> { sbc(read(zpx())); 4 }
      0xED -> { sbc(read(abs())); 4 }
      0xFD -> { val (ad, ex) = absX(true); sbc(read(ad)); 4 + ex }
      0xF9 -> { val (ad, ex) = absY(true); sbc(read(ad)); 4 + ex }
      0xE1 -> { sbc(read(indX())); 6 }
      0xF1 -> { val (ad, ex) = indY(true); sbc(read(ad)); 5 + ex }

      // CMP
      0xC9 -> { cmp(a, read(imm())); 2 }
      0xC5 -> { cmp(a, read(zp())); 3 }
      0xD5 -> { cmp(a, read(zpx())); 4 }
      0xCD -> { cmp(a, read(abs())); 4 }
      0xDD -> { val (ad, ex) = absX(true); cmp(a, read(ad)); 4 + ex }
      0xD9 -> { val (ad, ex) = absY(true); cmp(a, read(ad)); 4 + ex }
      0xC1 -> { cmp(a, read(indX())); 6 }
      0xD1 -> { val (ad, ex) = indY(true); cmp(a, read(ad)); 5 + ex }

      // CPX
      0xE0 -> { cmp(x, read(imm())); 2 }
      0xE4 -> { cmp(x, read(zp())); 3 }
      0xEC -> { cmp(x, read(abs())); 4 }

      // CPY
      0xC0 -> { cmp(y, read(imm())); 2 }
      0xC4 -> { cmp(y, read(zp())); 3 }
      0xCC -> { cmp(y, read(abs())); 4 }

      // INC / DEC
      0xE6 -> { val ad = zp(); val r = (read(ad) + 1) and 0xFF; write(ad, r); updateZN(r); 5 }
      0xF6 -> { val ad = zpx(); val r = (read(ad) + 1) and 0xFF; write(ad, r); updateZN(r); 6 }
      0xEE -> { val ad = abs(); val r = (read(ad) + 1) and 0xFF; write(ad, r); updateZN(r); 6 }
      0xFE -> { val (ad, _) = absX(false); val r = (read(ad) + 1) and 0xFF; write(ad, r); updateZN(r); 7 }

      0xC6 -> { val ad = zp(); val r = (read(ad) - 1) and 0xFF; write(ad, r); updateZN(r); 5 }
      0xD6 -> { val ad = zpx(); val r = (read(ad) - 1) and 0xFF; write(ad, r); updateZN(r); 6 }
      0xCE -> { val ad = abs(); val r = (read(ad) - 1) and 0xFF; write(ad, r); updateZN(r); 6 }
      0xDE -> { val (ad, _) = absX(false); val r = (read(ad) - 1) and 0xFF; write(ad, r); updateZN(r); 7 }

      0xE8 -> { x = (x + 1) and 0xFF; updateZN(x); 2 }
      0xCA -> { x = (x - 1) and 0xFF; updateZN(x); 2 }
      0xC8 -> { y = (y + 1) and 0xFF; updateZN(y); 2 }
      0x88 -> { y = (y - 1) and 0xFF; updateZN(y); 2 }

      // Shifts & Rotates
      0x0A -> { a = asl(a); 2 }
      0x06 -> { val ad = zp(); write(ad, asl(read(ad))); 5 }
      0x16 -> { val ad = zpx(); write(ad, asl(read(ad))); 6 }
      0x0E -> { val ad = abs(); write(ad, asl(read(ad))); 6 }
      0x1E -> { val (ad, _) = absX(false); write(ad, asl(read(ad))); 7 }

      0x4A -> { a = lsr(a); 2 }
      0x46 -> { val ad = zp(); write(ad, lsr(read(ad))); 5 }
      0x56 -> { val ad = zpx(); write(ad, lsr(read(ad))); 6 }
      0x4E -> { val ad = abs(); write(ad, lsr(read(ad))); 6 }
      0x5E -> { val (ad, _) = absX(false); write(ad, lsr(read(ad))); 7 }

      0x2A -> { a = rol(a); 2 }
      0x26 -> { val ad = zp(); write(ad, rol(read(ad))); 5 }
      0x36 -> { val ad = zpx(); write(ad, rol(read(ad))); 6 }
      0x2E -> { val ad = abs(); write(ad, rol(read(ad))); 6 }
      0x3E -> { val (ad, _) = absX(false); write(ad, rol(read(ad))); 7 }

      0x6A -> { a = ror(a); 2 }
      0x66 -> { val ad = zp(); write(ad, ror(read(ad))); 5 }
      0x76 -> { val ad = zpx(); write(ad, ror(read(ad))); 6 }
      0x6E -> { val ad = abs(); write(ad, ror(read(ad))); 6 }
      0x7E -> { val (ad, _) = absX(false); write(ad, ror(read(ad))); 7 }

      // Jumps & Subroutines
      0x4C -> { pc = abs(); 3 }
      0x6C -> {
        val ptr = abs()
        val lo = read(ptr)
        // 6502 page-boundary indirect JMP bug
        val hiAddr = (ptr and 0xFF00) or ((ptr + 1) and 0x00FF)
        val hi = read(hiAddr)
        pc = lo or (hi shl 8)
        5
      }
      0x20 -> {
        val target = abs()
        val ret = (pc - 1) and 0xFFFF
        push16(ret)
        pc = target
        6
      }
      0x60 -> { pc = (pull16() + 1) and 0xFFFF; 6 }
      0x40 -> {
        status = (pull() and FLAG_B.inv()) or FLAG_U
        pc = pull16()
        6
      }

      // Branches
      0x90 -> branch((status and FLAG_C) == 0)
      0xB0 -> branch((status and FLAG_C) != 0)
      0xF0 -> branch((status and FLAG_Z) != 0)
      0xD0 -> branch((status and FLAG_Z) == 0)
      0x30 -> branch((status and FLAG_N) != 0)
      0x10 -> branch((status and FLAG_N) == 0)
      0x50 -> branch((status and FLAG_V) == 0)
      0x70 -> branch((status and FLAG_V) != 0)

      // Status Flags
      0x18 -> { setFlag(FLAG_C, false); 2 }
      0x38 -> { setFlag(FLAG_C, true); 2 }
      0x58 -> { setFlag(FLAG_I, false); 2 }
      0x78 -> { setFlag(FLAG_I, true); 2 }
      0xB8 -> { setFlag(FLAG_V, false); 2 }
      0xD8 -> { setFlag(FLAG_D, false); 2 }
      0xF8 -> { setFlag(FLAG_D, true); 2 }

      // BRK & NOP
      0x00 -> {
        pc = (pc + 1) and 0xFFFF
        push16(pc)
        push(status or FLAG_B or FLAG_U)
        setFlag(FLAG_I, true)
        pc = read16(0xFFFE)
        7
      }
      0xEA, 0x1A, 0x3A, 0x5A, 0x7A, 0xDA, 0xFA -> 2

      // Unofficial NOPs (encountered in some ROMs/test ROMs)
      0x80, 0x82, 0x89, 0xC2, 0xE2 -> { imm(); 2 }
      0x04, 0x44, 0x64 -> { zp(); 3 }
      0x14, 0x34, 0x54, 0x74, 0xD4, 0xF4 -> { zpx(); 4 }
      0x0C -> { abs(); 4 }
      0x1C, 0x3C, 0x5C, 0x7C, 0xDC, 0xFC -> { val (_, ex) = absX(true); 4 + ex }

      // Common Unofficial LAX / SAX
      0xA7 -> { val v = read(zp()); a = v; x = v; updateZN(v); 3 }
      0xB7 -> { val v = read(zpy()); a = v; x = v; updateZN(v); 4 }
      0xAF -> { val v = read(abs()); a = v; x = v; updateZN(v); 4 }
      0xBF -> { val (ad, ex) = absY(true); val v = read(ad); a = v; x = v; updateZN(v); 4 + ex }
      0xA3 -> { val v = read(indX()); a = v; x = v; updateZN(v); 6 }
      0xB3 -> { val (ad, ex) = indY(true); val v = read(ad); a = v; x = v; updateZN(v); 5 + ex }
      0x87 -> { write(zp(), a and x); 3 }
      0x97 -> { write(zpy(), a and x); 4 }
      0x8F -> { write(abs(), a and x); 4 }
      0x83 -> { write(indX(), a and x); 6 }

      else -> 2
    }
  }

  fun saveState(out: DataOutputStream) {
    out.writeInt(a)
    out.writeInt(x)
    out.writeInt(y)
    out.writeInt(sp)
    out.writeInt(pc)
    out.writeInt(status)
    out.writeLong(totalCycles)
  }

  fun loadState(input: DataInputStream) {
    a = input.readInt()
    x = input.readInt()
    y = input.readInt()
    sp = input.readInt()
    pc = input.readInt()
    status = input.readInt()
    totalCycles = input.readLong()
  }
}
