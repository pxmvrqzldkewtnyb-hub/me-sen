package com.example.nes

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

enum class MirroringMode {
  HORIZONTAL,
  VERTICAL,
  SINGLE_SCREEN_LOW,
  SINGLE_SCREEN_HIGH,
  FOUR_SCREEN,
}

class NesRom(
  val title: String,
  val prgRom: ByteArray,
  val chrRom: ByteArray,
  val isChrRam: Boolean,
  val mapperId: Int,
  val initialMirroring: MirroringMode,
  val hasBatteryRam: Boolean,
  val romHash: String,
) {
  val prgBanks16k: Int
    get() = prgRom.size / 16384

  val chrBanks8k: Int
    get() = chrRom.size / 8192

  companion object {
    fun parse(rawBytes: ByteArray, fileName: String): NesRom {
      val romBytes = unwrapZipIfNeeded(rawBytes)
      require(romBytes.size >= 16) { "File is too small to be a valid NES ROM." }
      require(
        romBytes[0] == 0x4E.toByte() &&
          romBytes[1] == 0x45.toByte() &&
          romBytes[2] == 0x53.toByte() &&
          romBytes[3] == 0x1A.toByte()
      ) {
        "Invalid iNES header. Expected a .nes ROM file."
      }

      val prgBanks = romBytes[4].toInt() and 0xFF
      val chrBanks = romBytes[5].toInt() and 0xFF
      val flags6 = romBytes[6].toInt() and 0xFF
      val flags7 = romBytes[7].toInt() and 0xFF

      val isNes2 = (flags7 and 0x0C) == 0x08
      val prgHigh = if (isNes2) (romBytes[9].toInt() and 0x0F) shl 8 else 0
      val chrHigh = if (isNes2) (romBytes[9].toInt() and 0xF0) shl 4 else 0

      val totalPrgBanks = prgBanks or prgHigh
      val totalChrBanks = chrBanks or chrHigh

      val hasTrainer = (flags6 and 0x04) != 0
      val hasBattery = (flags6 and 0x02) != 0
      val fourScreen = (flags6 and 0x08) != 0
      val verticalMirror = (flags6 and 0x01) != 0

      val mirroring =
        when {
          fourScreen -> MirroringMode.FOUR_SCREEN
          verticalMirror -> MirroringMode.VERTICAL
          else -> MirroringMode.HORIZONTAL
        }

      // Clean header bytes 7..15 for legacy DiskDude! / archaic iNES dumps
      val cleanFlags7 =
        if (!isNes2 && (romBytes[12].toInt() != 0 || romBytes[13].toInt() != 0 || romBytes[14].toInt() != 0 || romBytes[15].toInt() != 0)) {
          0
        } else {
          flags7
        }
      val mapperId = ((flags6 ushr 4) and 0x0F) or (cleanFlags7 and 0xF0)

      val prgSize = totalPrgBanks * 16384
      val chrSize = totalChrBanks * 8192
      var offset = 16 + if (hasTrainer) 512 else 0

      require(prgSize > 0 && offset + prgSize <= romBytes.size) {
        "Corrupted ROM: PRG-ROM data truncated."
      }

      val prgRom = romBytes.copyOfRange(offset, offset + prgSize)
      offset += prgSize

      val isChrRam = chrSize == 0
      val chrRom =
        if (isChrRam) {
          ByteArray(8192)
        } else {
          val available = (romBytes.size - offset).coerceAtLeast(0)
          if (available >= chrSize) {
            romBytes.copyOfRange(offset, offset + chrSize)
          } else {
            ByteArray(chrSize).also { dst ->
              romBytes.copyOfRange(offset, offset + available).copyInto(dst)
            }
          }
        }

      val cleanTitle =
        fileName
          .substringBeforeLast('.')
          .replace('_', ' ')
          .trim()
          .ifEmpty { "NES Game" }

      val digest = MessageDigest.getInstance("SHA-256").digest(romBytes)
      val hash = digest.take(12).joinToString("") { "%02x".format(it) }

      return NesRom(
        title = cleanTitle,
        prgRom = prgRom,
        chrRom = chrRom,
        isChrRam = isChrRam,
        mapperId = mapperId,
        initialMirroring = mirroring,
        hasBatteryRam = hasBattery,
        romHash = hash,
      )
    }

    private fun unwrapZipIfNeeded(rawBytes: ByteArray): ByteArray {
      if (rawBytes.size >= 4 && rawBytes[0] == 0x50.toByte() && rawBytes[1] == 0x4B.toByte()) {
        ZipInputStream(ByteArrayInputStream(rawBytes)).use { zis ->
          var entry = zis.nextEntry
          while (entry != null) {
            if (!entry.isDirectory && entry.name.lowercase().endsWith(".nes")) {
              return zis.readBytes()
            }
            entry = zis.nextEntry
          }
        }
        throw IllegalArgumentException("ZIP archive does not contain a .nes ROM file.")
      }
      return rawBytes
    }
  }
}
