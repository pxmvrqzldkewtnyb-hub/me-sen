package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.nes.Mapper
import com.example.nes.NesRom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class RomLibraryEntry(
  val id: String,
  val fileName: String,
  val title: String,
  val filePath: String,
  val sizeBytes: Long,
  val mapperId: Int,
  val mapperSupported: Boolean,
  val prgKb: Int,
  val chrKb: Int,
  val hasBattery: Boolean,
  val lastModified: Long,
)

data class ExplorerNode(
  val name: String,
  val documentId: String,
  val uri: Uri,
  val isDirectory: Boolean,
  val sizeBytes: Long,
  val isPlayableRom: Boolean,
)

data class LinkedFolder(
  val uriString: String,
  val displayName: String,
)

data class SaveSlotInfo(
  val slot: Int,
  val exists: Boolean,
  val updatedAt: Long,
  val thumbnail: Bitmap?,
)

class RomRepository(private val context: Context) {
  private val romsDir: File
    get() = File(context.filesDir, "roms").apply { mkdirs() }

  private val statesDir: File
    get() = File(context.filesDir, "states").apply { mkdirs() }

  private val sramDir: File
    get() = File(context.filesDir, "sram").apply { mkdirs() }

  suspend fun listImportedRoms(): List<RomLibraryEntry> =
    withContext(Dispatchers.IO) {
      val files = romsDir.listFiles().orEmpty()
      files
        .filter { it.isFile && isSupportedRomFileName(it.name) }
        .mapNotNull { file -> parseFileEntry(file) }
        .sortedBy { it.title.lowercase() }
    }

  private fun parseFileEntry(file: File): RomLibraryEntry? {
    return runCatching {
      val bytes = file.readBytes()
      val rom = NesRom.parse(bytes, file.name)
      RomLibraryEntry(
        id = rom.romHash,
        fileName = file.name,
        title = rom.title,
        filePath = file.absolutePath,
        sizeBytes = file.length(),
        mapperId = rom.mapperId,
        mapperSupported = Mapper.isSupported(rom.mapperId),
        prgKb = rom.prgRom.size / 1024,
        chrKb = if (rom.isChrRam) 0 else rom.chrRom.size / 1024,
        hasBattery = rom.hasBatteryRam,
        lastModified = file.lastModified(),
      )
    }.getOrNull()
  }

  suspend fun importRomFromUri(uri: Uri): Result<RomLibraryEntry> =
    withContext(Dispatchers.IO) {
      runCatching {
        val originalName = queryDisplayName(uri) ?: "game.nes"
        val bytes =
          context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Unable to read selected file.")

        // Validate ROM before saving locally
        val parsed = NesRom.parse(bytes, originalName)
        val safeName = sanitizeFileName(originalName)
        val targetFile = resolveUniqueTargetFile(safeName, parsed.romHash)
        targetFile.writeBytes(bytes)

        RomLibraryEntry(
          id = parsed.romHash,
          fileName = targetFile.name,
          title = parsed.title,
          filePath = targetFile.absolutePath,
          sizeBytes = targetFile.length(),
          mapperId = parsed.mapperId,
          mapperSupported = Mapper.isSupported(parsed.mapperId),
          prgKb = parsed.prgRom.size / 1024,
          chrKb = if (parsed.isChrRam) 0 else parsed.chrRom.size / 1024,
          hasBattery = parsed.hasBatteryRam,
          lastModified = targetFile.lastModified(),
        )
      }
    }

  private fun resolveUniqueTargetFile(safeName: String, romHash: String): File {
    val candidate = File(romsDir, safeName)
    if (!candidate.exists()) return candidate
    val existingHash = runCatching { NesRom.parse(candidate.readBytes(), candidate.name).romHash }.getOrNull()
    if (existingHash == romHash) return candidate
    val base = safeName.substringBeforeLast('.')
    val ext = safeName.substringAfterLast('.', "nes")
    var idx = 1
    while (true) {
      val next = File(romsDir, "${base}_$idx.$ext")
      if (!next.exists()) return next
      idx++
    }
  }

  suspend fun deleteImportedRom(filePath: String) =
    withContext(Dispatchers.IO) {
      val target = File(filePath)
      if (target.exists() && target.parentFile?.absolutePath == romsDir.absolutePath) {
        target.delete()
      }
    }

  suspend fun loadRomFromPath(filePath: String): Result<NesRom> =
    withContext(Dispatchers.IO) {
      runCatching {
        val file = File(filePath)
        val bytes = file.readBytes()
        val rom = NesRom.parse(bytes, file.name)
        require(Mapper.isSupported(rom.mapperId)) {
          "Mapper ${rom.mapperId} is not supported yet."
        }
        rom
      }
    }

  suspend fun loadRomFromUri(uri: Uri, fallbackName: String): Result<NesRom> =
    withContext(Dispatchers.IO) {
      runCatching {
        val name = queryDisplayName(uri) ?: fallbackName
        val bytes =
          context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Cannot open ROM stream.")
        val rom = NesRom.parse(bytes, name)
        require(Mapper.isSupported(rom.mapperId)) {
          "Mapper ${rom.mapperId} is not supported yet."
        }
        rom
      }
    }

  fun resolveFolderDisplayName(uriString: String): LinkedFolder {
    val uri = Uri.parse(uriString)
    val docId =
      runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        ?: uri.lastPathSegment
        ?: "Folder"
    val cleanName = docId.substringAfter(':').substringAfterLast('/').ifBlank { docId }
    return LinkedFolder(uriString = uriString, displayName = cleanName)
  }

  suspend fun browseTreeFolder(treeUri: Uri, documentId: String? = null): Result<List<ExplorerNode>> =
    withContext(Dispatchers.IO) {
      runCatching {
        val targetDocId = documentId ?: DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, targetDocId)
        val projection =
          arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
          )
        val nodes = mutableListOf<ExplorerNode>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
          val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
          val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
          val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
          val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

          while (cursor.moveToNext()) {
            val childId = if (idCol >= 0) cursor.getString(idCol) else continue
            val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "Unknown" else "Unknown"
            val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
            val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
            val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
            val isRom = !isDir && isSupportedRomFileName(name)
            if (isDir || isRom) {
              val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
              nodes.add(
                ExplorerNode(
                  name = name,
                  documentId = childId,
                  uri = docUri,
                  isDirectory = isDir,
                  sizeBytes = size,
                  isPlayableRom = isRom,
                )
              )
            }
          }
        }
        nodes.sortedWith(compareByDescending<ExplorerNode> { it.isDirectory }.thenBy { it.name.lowercase() })
      }
    }

  // Save States (Slot 0 = Quick Save, Slots 1..5 = Manual Slots)
  suspend fun listSaveSlots(romHash: String): List<SaveSlotInfo> =
    withContext(Dispatchers.IO) {
      val dir = File(statesDir, romHash)
      (0..5).map { slot ->
        val stateFile = File(dir, "slot_$slot.nst")
        val thumbFile = File(dir, "slot_$slot.png")
        val thumb =
          if (thumbFile.exists()) {
            runCatching { BitmapFactory.decodeFile(thumbFile.absolutePath) }.getOrNull()
          } else {
            null
          }
        SaveSlotInfo(
          slot = slot,
          exists = stateFile.exists(),
          updatedAt = if (stateFile.exists()) stateFile.lastModified() else 0L,
          thumbnail = thumb,
        )
      }
    }

  suspend fun saveState(romHash: String, slot: Int, stateBytes: ByteArray, screenshot: Bitmap?) =
    withContext(Dispatchers.IO) {
      val dir = File(statesDir, romHash).apply { mkdirs() }
      File(dir, "slot_$slot.nst").writeBytes(stateBytes)
      if (screenshot != null) {
        val scaled = Bitmap.createScaledBitmap(screenshot, 128, 120, false)
        FileOutputStream(File(dir, "slot_$slot.png")).use { out ->
          scaled.compress(Bitmap.CompressFormat.PNG, 90, out)
        }
        if (scaled !== screenshot) scaled.recycle()
      }
    }

  suspend fun loadState(romHash: String, slot: Int): ByteArray? =
    withContext(Dispatchers.IO) {
      val file = File(statesDir, "$romHash/slot_$slot.nst")
      if (file.exists()) file.readBytes() else null
    }

  suspend fun saveSram(romHash: String, data: ByteArray) =
    withContext(Dispatchers.IO) {
      File(sramDir, "$romHash.sav").writeBytes(data)
    }

  suspend fun loadSram(romHash: String): ByteArray? =
    withContext(Dispatchers.IO) {
      val file = File(sramDir, "$romHash.sav")
      if (file.exists()) file.readBytes() else null
    }

  private fun queryDisplayName(uri: Uri): String? {
    if (uri.scheme == "file") return uri.lastPathSegment
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
      if (c.moveToFirst()) {
        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0) return c.getString(idx)
      }
    }
    return uri.lastPathSegment
  }

  private fun sanitizeFileName(name: String): String {
    return name.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").ifBlank { "game.nes" }
  }

  companion object {
    fun isSupportedRomFileName(name: String): Boolean {
      val lower = name.lowercase()
      return lower.endsWith(".nes") || lower.endsWith(".zip")
    }
  }
}
