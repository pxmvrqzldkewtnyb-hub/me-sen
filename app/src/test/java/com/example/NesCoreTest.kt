package com.example

import com.example.nes.Mapper
import com.example.nes.MirroringMode
import com.example.nes.NesButton
import com.example.nes.NesConsole
import com.example.nes.NesRom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NesCoreTest {
  private fun buildMinimalNromRom(
    program: ByteArray,
    mapperId: Int = 0,
    prgBanks: Int = 1,
    chrBytes: ByteArray? = null,
  ): ByteArray {
    val prgSize = prgBanks * 16384
    val prg = ByteArray(prgSize)
    program.copyInto(prg, destinationOffset = 0)
    // Reset vector $FFFC-$FFFD -> $8000 (last bank)
    prg[prgSize - 4] = 0x00
    prg[prgSize - 3] = 0x80.toByte()

    val header = ByteArray(16)
    header[0] = 0x4E
    header[1] = 0x45
    header[2] = 0x53
    header[3] = 0x1A
    header[4] = prgBanks.toByte()
    header[5] = if (chrBytes == null) 0 else (chrBytes.size / 8192).toByte()
    header[6] = ((mapperId and 0x0F) shl 4).toByte()
    header[7] = (mapperId and 0xF0).toByte()

    return if (chrBytes == null) header + prg else header + prg + chrBytes
  }

  @Test
  fun `cpu executes program writes palette and renders framebuffer`() {
    // Program:
    // Write $16 to palette $3F00, then reset PPUADDR to $0000 and enable BG rendering ($2001 = $08)
    val prog =
      byteArrayOf(
        0xA9.toByte(), 0x3F, // LDA #$3F
        0x8D.toByte(), 0x06, 0x20, // STA $2006
        0xA9.toByte(), 0x00, // LDA #$00
        0x8D.toByte(), 0x06, 0x20, // STA $2006
        0xA9.toByte(), 0x16, // LDA #$16
        0x8D.toByte(), 0x07, 0x20, // STA $2007
        0xA9.toByte(), 0x00, // LDA #$00
        0x8D.toByte(), 0x06, 0x20, // STA $2006
        0x8D.toByte(), 0x06, 0x20, // STA $2006
        0xA9.toByte(), 0x08, // LDA #$08 (show background)
        0x8D.toByte(), 0x01, 0x20, // STA $2001
        0x4C.toByte(), 0x1C, 0x80.toByte(), // JMP $801C
      )
    val romBytes = buildMinimalNromRom(prog)
    val rom = NesRom.parse(romBytes, "test_color.nes")
    assertEquals(0, rom.mapperId)
    assertEquals(MirroringMode.HORIZONTAL, rom.initialMirroring)

    val console = NesConsole(rom)
    val frame = console.stepFrame()
    assertEquals(256 * 240, frame.size)
    // Backdrop color should match NTSC palette index 0x16 (0xFF982220)
    assertEquals(0xFF982220.toInt(), frame[0])
  }

  @Test
  fun `apu produces audio samples when pulse channel enabled`() {
    val prog =
      byteArrayOf(
        0xA9.toByte(), 0x01, // LDA #$01
        0x8D.toByte(), 0x15, 0x40, // STA $4015 (enable pulse 1)
        0xA9.toByte(), 0x9F.toByte(), // LDA #$9F (duty 50%, const vol 15)
        0x8D.toByte(), 0x00, 0x40, // STA $4000
        0xA9.toByte(), 0xA0.toByte(), // LDA #$A0
        0x8D.toByte(), 0x02, 0x40, // STA $4002
        0xA9.toByte(), 0x08, // LDA #$08
        0x8D.toByte(), 0x03, 0x40, // STA $4003
        0x4C.toByte(), 0x14, 0x80.toByte(), // JMP $8014
      )
    val rom = NesRom.parse(buildMinimalNromRom(prog), "apu_test.nes")
    val console = NesConsole(rom)
    console.stepFrame() // initial partial frame from scanline 261
    console.stepFrame() // full 262-scanline frame
    assertTrue(console.apu.sampleCount in 700..760)
    val hasNonZero = (0 until console.apu.sampleCount).any { console.apu.sampleBuffer[it] != 0.toShort() }
    assertTrue(hasNonZero)
  }

  @Test
  fun `zipped nes rom is parsed cleanly`() {
    val romBytes = buildMinimalNromRom(byteArrayOf(0x4C.toByte(), 0x00, 0x80.toByte()))
    val baos = ByteArrayOutputStream()
    ZipOutputStream(baos).use { zos ->
      zos.putNextEntry(ZipEntry("homebrew_demo.nes"))
      zos.write(romBytes)
      zos.closeEntry()
    }
    val rom = NesRom.parse(baos.toByteArray(), "homebrew_demo.zip")
    assertEquals("homebrew demo", rom.title)
    assertTrue(rom.isChrRam)
  }

  @Test
  fun `controller serial read and save state round trip`() {
    val prog =
      byteArrayOf(
        0xE6.toByte(), 0x00, // INC $00
        0xA9.toByte(), 0x01, // LDA #$01
        0x8D.toByte(), 0x16, 0x40, // STA $4016
        0xA9.toByte(), 0x00, // LDA #$00
        0x8D.toByte(), 0x16, 0x40, // STA $4016
        0xAD.toByte(), 0x16, 0x40, // LDA $4016 (A)
        0x85.toByte(), 0x01, // STA $01
        0x4C.toByte(), 0x00, 0x80.toByte(), // JMP $8000
      )
    val rom = NesRom.parse(buildMinimalNromRom(prog), "state_test.nes")
    val console = NesConsole(rom)
    console.controller1.setButton(NesButton.A, true)
    console.stepFrame()

    val savedCounter = console.bus.ram[0].toInt() and 0xFF
    assertNotEquals(0, savedCounter)
    assertEquals(1, console.bus.ram[1].toInt() and 0x01)

    val state = console.saveState()
    console.controller1.setButton(NesButton.A, false)
    console.stepFrame()
    console.stepFrame()
    assertNotEquals(savedCounter, console.bus.ram[0].toInt() and 0xFF)

    assertTrue(console.loadState(state))
    assertEquals(savedCounter, console.bus.ram[0].toInt() and 0xFF)
  }

  @Test
  fun `supported mappers instantiate and switch banks`() {
    for (id in listOf(0, 1, 2, 3, 4, 7)) {
      assertTrue(Mapper.isSupported(id))
      val rom =
        NesRom.parse(
          buildMinimalNromRom(byteArrayOf(0xEA.toByte()), mapperId = id, prgBanks = 2, chrBytes = ByteArray(16384)),
          "mapper_$id.nes",
        )
      val mapper = Mapper.create(rom)
      assertEquals(0xEA, mapper.cpuRead(0x8000))
    }
  }
}
