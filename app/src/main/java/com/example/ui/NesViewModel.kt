package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.EmulatorSettings
import com.example.data.ExplorerNode
import com.example.data.GameAction
import com.example.data.LinkedFolder
import com.example.data.RomLibraryEntry
import com.example.data.RomRepository
import com.example.data.SaveSlotInfo
import com.example.data.ScreenScalingMode
import com.example.data.SettingsRepository
import com.example.nes.AudioOutputEngine
import com.example.nes.NesButton
import com.example.nes.NesConsole
import com.example.nes.NesRom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.locks.LockSupport
import kotlin.math.abs

data class LibraryUiState(
  val roms: List<RomLibraryEntry> = emptyList(),
  val isLoading: Boolean = true,
  val message: String? = null,
)

data class ExplorerUiState(
  val activeFolder: LinkedFolder? = null,
  val breadcrumbs: List<Pair<String?, String>> = emptyList(),
  val nodes: List<ExplorerNode> = emptyList(),
  val isLoading: Boolean = false,
  val error: String? = null,
)

data class PlayUiState(
  val isActive: Boolean = false,
  val romTitle: String = "",
  val romHash: String = "",
  val isPaused: Boolean = false,
  val fps: Int = 0,
  val saveSlots: List<SaveSlotInfo> = emptyList(),
  val statusToast: String? = null,
  val errorMessage: String? = null,
)

class NesViewModel(application: Application) : AndroidViewModel(application) {
  private val romRepo = RomRepository(application)
  private val settingsRepo = SettingsRepository(application)

  val settings: StateFlow<EmulatorSettings> =
    settingsRepo.settingsFlow.stateIn(
      viewModelScope,
      SharingStarted.WhileSubscribed(5000),
      EmulatorSettings(),
    )

  val linkedFolders: StateFlow<List<LinkedFolder>> =
    settingsRepo.linkedFoldersFlow
      .map { uris -> uris.map { romRepo.resolveFolderDisplayName(it) }.sortedBy { it.displayName.lowercase() } }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  private val _libraryState = MutableStateFlow(LibraryUiState())
  val libraryState: StateFlow<LibraryUiState> = _libraryState.asStateFlow()

  private val _explorerState = MutableStateFlow(ExplorerUiState())
  val explorerState: StateFlow<ExplorerUiState> = _explorerState.asStateFlow()

  private val _playState = MutableStateFlow(PlayUiState())
  val playState: StateFlow<PlayUiState> = _playState.asStateFlow()

  private val _hasExternalGamepad = MutableStateFlow(false)
  val hasExternalGamepad: StateFlow<Boolean> = _hasExternalGamepad.asStateFlow()

  private val inputManager =
    application.getSystemService(Context.INPUT_SERVICE) as InputManager

  private val deviceListener =
    object : InputManager.InputDeviceListener {
      override fun onInputDeviceAdded(deviceId: Int) = refreshConnectedGamepads()
      override fun onInputDeviceRemoved(deviceId: Int) = refreshConnectedGamepads()
      override fun onInputDeviceChanged(deviceId: Int) = refreshConnectedGamepads()
    }

  // Active emulator session
  private val consoleLock = Any()
  private var console: NesConsole? = null
  private var audioEngine: AudioOutputEngine? = null
  @Volatile private var emuThread: Thread? = null
  @Volatile private var emuRunning = false
  @Volatile private var emuPaused = false
  @Volatile private var surfaceHolder: SurfaceHolder? = null
  @Volatile private var surfaceWidth = 0
  @Volatile private var surfaceHeight = 0

  private val frameBitmap = Bitmap.createBitmap(256, 240, Bitmap.Config.ARGB_8888)
  private val srcRect = Rect(0, 0, 256, 240)
  private val dstRect = RectF()
  private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG)
  private val scanlinePaint =
    Paint().apply {
      color = Color.argb(46, 0, 0, 0)
      strokeWidth = 1f
    }

  private var touchMask = 0
  private var keyMask = 0
  private var hatMask = 0

  init {
    refreshRoms()
    refreshConnectedGamepads()
    inputManager.registerInputDeviceListener(deviceListener, null)
  }

  override fun onCleared() {
    super.onCleared()
    inputManager.unregisterInputDeviceListener(deviceListener)
    stopGame()
  }

  fun refreshConnectedGamepads() {
    val ids = InputDevice.getDeviceIds()
    var found = false
    for (id in ids) {
      val dev = InputDevice.getDevice(id) ?: continue
      val sources = dev.sources
      val isGamepad =
        (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
          (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
      if (isGamepad && !dev.isVirtual) {
        found = true
        break
      }
    }
    _hasExternalGamepad.value = found
  }

  // Library Actions
  fun refreshRoms() {
    viewModelScope.launch {
      _libraryState.update { it.copy(isLoading = true) }
      val list = romRepo.listImportedRoms()
      _libraryState.update { it.copy(roms = list, isLoading = false) }
    }
  }

  fun importRom(uri: Uri) {
    viewModelScope.launch {
      val result = romRepo.importRomFromUri(uri)
      result.fold(
        onSuccess = { entry ->
          refreshRoms()
          _libraryState.update { it.copy(message = "Imported ${entry.title}") }
        },
        onFailure = { err ->
          _libraryState.update { it.copy(message = err.message ?: "Failed to import ROM") }
        },
      )
    }
  }

  fun deleteRom(entry: RomLibraryEntry) {
    viewModelScope.launch {
      romRepo.deleteImportedRom(entry.filePath)
      refreshRoms()
      _libraryState.update { it.copy(message = "Removed ${entry.title}") }
    }
  }

  fun clearLibraryMessage() {
    _libraryState.update { it.copy(message = null) }
  }

  // Explorer Actions
  fun addExplorerFolder(uri: Uri) {
    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
    runCatching {
      getApplication<Application>().contentResolver.takePersistableUriPermission(uri, flags)
    }
    viewModelScope.launch {
      settingsRepo.addLinkedFolder(uri.toString())
      val folder = romRepo.resolveFolderDisplayName(uri.toString())
      openLinkedFolder(folder)
    }
  }

  fun removeLinkedFolder(folder: LinkedFolder) {
    viewModelScope.launch {
      settingsRepo.removeLinkedFolder(folder.uriString)
      if (_explorerState.value.activeFolder?.uriString == folder.uriString) {
        _explorerState.value = ExplorerUiState()
      }
    }
  }

  fun openLinkedFolder(folder: LinkedFolder) {
    _explorerState.update {
      it.copy(
        activeFolder = folder,
        breadcrumbs = listOf(null to folder.displayName),
        isLoading = true,
        error = null,
      )
    }
    loadFolderContents(Uri.parse(folder.uriString), null)
  }

  fun openSubfolder(node: ExplorerNode) {
    val folder = _explorerState.value.activeFolder ?: return
    if (!node.isDirectory) return
    val newCrumbs = _explorerState.value.breadcrumbs + (node.documentId to node.name)
    _explorerState.update { it.copy(breadcrumbs = newCrumbs, isLoading = true, error = null) }
    loadFolderContents(Uri.parse(folder.uriString), node.documentId)
  }

  fun navigateExplorerUp(): Boolean {
    val state = _explorerState.value
    val folder = state.activeFolder ?: return false
    if (state.breadcrumbs.size <= 1) {
      _explorerState.value = ExplorerUiState()
      return true
    }
    val popped = state.breadcrumbs.dropLast(1)
    _explorerState.update { it.copy(breadcrumbs = popped, isLoading = true, error = null) }
    loadFolderContents(Uri.parse(folder.uriString), popped.last().first)
    return true
  }

  fun closeActiveFolder() {
    _explorerState.value = ExplorerUiState()
  }

  private fun loadFolderContents(treeUri: Uri, docId: String?) {
    viewModelScope.launch {
      romRepo.browseTreeFolder(treeUri, docId).fold(
        onSuccess = { nodes ->
          _explorerState.update { it.copy(nodes = nodes, isLoading = false, error = null) }
        },
        onFailure = { err ->
          _explorerState.update {
            it.copy(isLoading = false, error = err.message ?: "Unable to read folder")
          }
        },
      )
    }
  }

  // Game Launch & Lifecycle
  fun launchRomFromLibrary(entry: RomLibraryEntry, onReady: () -> Unit) {
    viewModelScope.launch {
      romRepo.loadRomFromPath(entry.filePath).fold(
        onSuccess = { rom ->
          startConsole(rom)
          onReady()
        },
        onFailure = { err ->
          _libraryState.update { it.copy(message = err.message ?: "Unable to launch ROM") }
        },
      )
    }
  }

  fun launchRomFromExplorer(node: ExplorerNode, onReady: () -> Unit) {
    viewModelScope.launch {
      romRepo.loadRomFromUri(node.uri, node.name).fold(
        onSuccess = { rom ->
          startConsole(rom)
          onReady()
        },
        onFailure = { err ->
          _explorerState.update { it.copy(error = err.message ?: "Unable to launch ROM") }
        },
      )
    }
  }

  private suspend fun startConsole(rom: NesRom) {
    stopGameInternal()
    val newConsole = NesConsole(rom)
    if (rom.hasBatteryRam) {
      romRepo.loadSram(rom.romHash)?.let { sram ->
        newConsole.mapper.importSram(sram)
      }
    }
    val slots = romRepo.listSaveSlots(rom.romHash)
    synchronized(consoleLock) {
      console = newConsole
      touchMask = 0
      keyMask = 0
      hatMask = 0
    }
    _playState.value =
      PlayUiState(
        isActive = true,
        romTitle = rom.title,
        romHash = rom.romHash,
        isPaused = false,
        saveSlots = slots,
      )
    startLoop()
  }

  private fun startLoop() {
    val curSettings = settings.value
    if (curSettings.audioEnabled) {
      audioEngine?.release()
      audioEngine = AudioOutputEngine(curSettings.lowLatencyAudio).also { it.start() }
    }
    emuPaused = false
    emuRunning = true

    val thread =
      Thread(
        {
          Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
          val frameDurationNs = 16_639_266L // 60.0988 Hz NTSC
          var nextFrameTime = System.nanoTime()
          var fpsCounter = 0
          var fpsTimer = System.nanoTime()

          while (emuRunning) {
            if (emuPaused) {
              LockSupport.parkNanos(16_000_000L)
              nextFrameTime = System.nanoTime()
              continue
            }

            val activeConsole = console ?: break
            val pixels: IntArray
            val apuSamples: ShortArray
            val apuCount: Int
            synchronized(consoleLock) {
              activeConsole.controller1.setMask(touchMask or keyMask or hatMask)
              pixels = activeConsole.stepFrame()
              apuSamples = activeConsole.apu.sampleBuffer
              apuCount = activeConsole.apu.sampleCount
            }

            frameBitmap.setPixels(pixels, 0, 256, 0, 0, 256, 240)
            renderCurrentFrameToSurface()

            if (settings.value.audioEnabled) {
              audioEngine?.writeSamples(apuSamples, apuCount)
            }

            fpsCounter++
            val now = System.nanoTime()
            if (now - fpsTimer >= 1_000_000_000L) {
              _playState.update { it.copy(fps = fpsCounter) }
              fpsCounter = 0
              fpsTimer = now
            }

            nextFrameTime += frameDurationNs
            val remaining = nextFrameTime - System.nanoTime()
            if (remaining > 1_000_000L) {
              LockSupport.parkNanos(remaining - 500_000L)
            } else if (remaining < -frameDurationNs * 3) {
              nextFrameTime = System.nanoTime()
            }
          }
        },
        "NesEmulatorLoop",
      )
    emuThread = thread
    thread.start()
  }

  fun attachSurface(holder: SurfaceHolder, width: Int, height: Int) {
    surfaceHolder = holder
    surfaceWidth = width
    surfaceHeight = height
    renderCurrentFrameToSurface()
  }

  fun updateSurfaceSize(width: Int, height: Int) {
    surfaceWidth = width
    surfaceHeight = height
    renderCurrentFrameToSurface()
  }

  fun detachSurface(holder: SurfaceHolder) {
    if (surfaceHolder === holder) {
      surfaceHolder = null
    }
  }

  private fun renderCurrentFrameToSurface() {
    val holder = surfaceHolder ?: return
    val w = surfaceWidth
    val h = surfaceHeight
    if (w <= 0 || h <= 0) return

    val canvas: Canvas? =
      try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          holder.lockHardwareCanvas()
        } else {
          holder.lockCanvas()
        }
      } catch (_: Throwable) {
        null
      }
    if (canvas == null) return

    try {
      val curSettings = settings.value
      canvas.drawColor(Color.BLACK)
      computeTargetRect(w.toFloat(), h.toFloat(), curSettings.scalingMode, dstRect)
      drawPaint.isFilterBitmap = curSettings.smoothFilter
      canvas.drawBitmap(frameBitmap, srcRect, dstRect, drawPaint)

      if (curSettings.scanlines) {
        var y = dstRect.top
        val step = (dstRect.height() / 240f).coerceAtLeast(2f)
        while (y < dstRect.bottom) {
          canvas.drawLine(dstRect.left, y, dstRect.right, y, scanlinePaint)
          y += step
        }
      }
    } finally {
      runCatching { holder.unlockCanvasAndPost(canvas) }
    }
  }

  private fun computeTargetRect(
    viewW: Float,
    viewH: Float,
    mode: ScreenScalingMode,
    out: RectF,
  ) {
    when (mode) {
      ScreenScalingMode.STRETCH -> out.set(0f, 0f, viewW, viewH)
      ScreenScalingMode.FIT_4_3 -> fitAspect(viewW, viewH, 4f / 3f, out)
      ScreenScalingMode.PIXEL_8_7 -> fitAspect(viewW, viewH, 256f / 240f, out)
      ScreenScalingMode.INTEGER -> {
        val factor = minOf((viewW / 256f).toInt(), (viewH / 240f).toInt())
        if (factor >= 1) {
          val w = factor * 256f
          val h = factor * 240f
          val left = (viewW - w) * 0.5f
          val top = (viewH - h) * 0.5f
          out.set(left, top, left + w, top + h)
        } else {
          fitAspect(viewW, viewH, 256f / 240f, out)
        }
      }
    }
  }

  private fun fitAspect(viewW: Float, viewH: Float, targetAspect: Float, out: RectF) {
    val viewAspect = viewW / viewH
    if (viewAspect > targetAspect) {
      val w = viewH * targetAspect
      val left = (viewW - w) * 0.5f
      out.set(left, 0f, left + w, viewH)
    } else {
      val h = viewW / targetAspect
      val top = (viewH - h) * 0.5f
      out.set(0f, top, viewW, top + h)
    }
  }

  fun setPaused(paused: Boolean) {
    emuPaused = paused
    _playState.update { it.copy(isPaused = paused) }
    if (paused) {
      audioEngine?.pause()
      persistSramNow()
    } else {
      if (settings.value.audioEnabled) {
        if (audioEngine == null) {
          audioEngine = AudioOutputEngine(settings.value.lowLatencyAudio).also { it.start() }
        } else {
          audioEngine?.resume()
        }
      }
    }
  }

  fun resetGame() {
    synchronized(consoleLock) {
      console?.reset()
    }
    showPlayToast("Console reset")
  }

  fun stopGame() {
    stopGameInternal()
    _playState.value = PlayUiState()
  }

  private fun stopGameInternal() {
    emuRunning = false
    val t = emuThread
    emuThread = null
    if (t != null && t !== Thread.currentThread()) {
      runCatching { t.join(400) }
    }
    audioEngine?.release()
    audioEngine = null
    persistSramNow()
    synchronized(consoleLock) {
      console = null
    }
  }

  private fun persistSramNow() {
    val active = synchronized(consoleLock) { console } ?: return
    if (!active.rom.hasBatteryRam) return
    val hash = active.rom.romHash
    val data = synchronized(consoleLock) { active.mapper.exportSram() }
    viewModelScope.launch {
      romRepo.saveSram(hash, data)
    }
  }

  // Save & Load State
  fun saveState(slot: Int) {
    val active = synchronized(consoleLock) { console } ?: return
    val hash = active.rom.romHash
    viewModelScope.launch {
      val stateBytes: ByteArray
      val thumbCopy: Bitmap
      synchronized(consoleLock) {
        stateBytes = active.saveState()
        thumbCopy = frameBitmap.copy(Bitmap.Config.ARGB_8888, false)
      }
      romRepo.saveState(hash, slot, stateBytes, thumbCopy)
      thumbCopy.recycle()
      val updatedSlots = romRepo.listSaveSlots(hash)
      _playState.update { it.copy(saveSlots = updatedSlots) }
      showPlayToast(if (slot == 0) "Quick saved" else "Saved to Slot $slot")
    }
  }

  fun loadState(slot: Int) {
    val active = synchronized(consoleLock) { console } ?: return
    val hash = active.rom.romHash
    viewModelScope.launch {
      val bytes = romRepo.loadState(hash, slot)
      if (bytes == null) {
        showPlayToast(if (slot == 0) "No quick save yet" else "Slot $slot is empty")
        return@launch
      }
      val ok =
        withContext(Dispatchers.Default) {
          synchronized(consoleLock) { active.loadState(bytes) }
        }
      if (ok) {
        synchronized(consoleLock) {
          frameBitmap.setPixels(active.ppu.frameBuffer, 0, 256, 0, 0, 256, 240)
        }
        renderCurrentFrameToSurface()
        showPlayToast(if (slot == 0) "Quick loaded" else "Loaded Slot $slot")
      } else {
        showPlayToast("Incompatible save state")
      }
    }
  }

  fun clearPlayToast() {
    _playState.update { it.copy(statusToast = null) }
  }

  private fun showPlayToast(msg: String) {
    _playState.update { it.copy(statusToast = msg) }
  }

  // Virtual & Hardware Controller Input
  fun updateVirtualGamepadMask(mask: Int) {
    touchMask = mask and 0xFF
  }

  fun handleKeyEvent(event: KeyEvent): Boolean {
    if (!_playState.value.isActive) return false
    val keyCode = event.keyCode
    val bindings = settings.value.keyBindings
    val matchedAction = bindings.entries.firstOrNull { it.value == keyCode }?.key

    val action =
      matchedAction
        ?: when (keyCode) {
          KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_W -> GameAction.UP
          KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_S -> GameAction.DOWN
          KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_A -> GameAction.LEFT
          KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_D -> GameAction.RIGHT
          KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_BUTTON_B -> GameAction.B
          KeyEvent.KEYCODE_X, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_BUTTON_A -> GameAction.A
          KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_BUTTON_SELECT -> GameAction.SELECT
          KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_BUTTON_START -> GameAction.START
          else -> null
        }
        ?: return false

    val isDown = event.action == KeyEvent.ACTION_DOWN
    if (action == GameAction.QUICK_SAVE) {
      if (isDown && event.repeatCount == 0) saveState(0)
      return true
    }
    if (action == GameAction.QUICK_LOAD) {
      if (isDown && event.repeatCount == 0) loadState(0)
      return true
    }

    val nesBtn = action.nesButton ?: return false
    keyMask =
      if (isDown) {
        keyMask or nesBtn.mask
      } else {
        keyMask and nesBtn.mask.inv()
      }
    return true
  }

  fun handleMotionEvent(event: MotionEvent): Boolean {
    if (!_playState.value.isActive) return false
    if ((event.source and InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK &&
      (event.source and InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD
    ) {
      return false
    }

    val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
    val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
    val stickX = event.getAxisValue(MotionEvent.AXIS_X)
    val stickY = event.getAxisValue(MotionEvent.AXIS_Y)

    val xVal = if (abs(hatX) > 0.25f) hatX else stickX
    val yVal = if (abs(hatY) > 0.25f) hatY else stickY

    var mask = 0
    if (xVal < -0.35f) mask = mask or NesButton.LEFT.mask
    if (xVal > 0.35f) mask = mask or NesButton.RIGHT.mask
    if (yVal < -0.35f) mask = mask or NesButton.UP.mask
    if (yVal > 0.35f) mask = mask or NesButton.DOWN.mask
    hatMask = mask
    return true
  }

  // Settings Actions
  fun setScalingMode(mode: ScreenScalingMode) {
    viewModelScope.launch {
      settingsRepo.updateScalingMode(mode)
      renderCurrentFrameToSurface()
    }
  }

  fun setSmoothFilter(enabled: Boolean) {
    viewModelScope.launch {
      settingsRepo.updateSmoothFilter(enabled)
      renderCurrentFrameToSurface()
    }
  }

  fun setScanlines(enabled: Boolean) {
    viewModelScope.launch {
      settingsRepo.updateScanlines(enabled)
      renderCurrentFrameToSurface()
    }
  }

  fun setAudioEnabled(enabled: Boolean) {
    viewModelScope.launch {
      settingsRepo.updateAudioEnabled(enabled)
      if (!enabled) {
        audioEngine?.pause()
      } else if (_playState.value.isActive && !emuPaused) {
        if (audioEngine == null) {
          audioEngine = AudioOutputEngine(settings.value.lowLatencyAudio).also { it.start() }
        } else {
          audioEngine?.resume()
        }
      }
    }
  }

  fun setLowLatencyAudio(enabled: Boolean) {
    viewModelScope.launch {
      settingsRepo.updateLowLatencyAudio(enabled)
      if (_playState.value.isActive && settings.value.audioEnabled) {
        audioEngine?.release()
        audioEngine = AudioOutputEngine(enabled).also { it.start() }
      }
    }
  }

  fun setShowFps(enabled: Boolean) = viewModelScope.launch { settingsRepo.updateShowFps(enabled) }

  fun setShowVirtualGamepad(enabled: Boolean) =
    viewModelScope.launch { settingsRepo.updateShowVirtualGamepad(enabled) }

  fun setAutoHideGamepad(enabled: Boolean) =
    viewModelScope.launch { settingsRepo.updateAutoHideGamepad(enabled) }

  fun setGamepadOpacity(value: Float) =
    viewModelScope.launch { settingsRepo.updateGamepadOpacity(value) }

  fun setGamepadScale(value: Float) =
    viewModelScope.launch { settingsRepo.updateGamepadScale(value) }

  fun setHapticFeedback(enabled: Boolean) =
    viewModelScope.launch { settingsRepo.updateHapticFeedback(enabled) }

  fun setKeyBinding(action: GameAction, keyCode: Int) =
    viewModelScope.launch { settingsRepo.updateKeyBinding(action, keyCode) }

  fun resetKeyBindings() = viewModelScope.launch { settingsRepo.resetKeyBindings() }
}
