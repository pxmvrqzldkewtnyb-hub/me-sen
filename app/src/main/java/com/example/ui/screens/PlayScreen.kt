package com.example.ui.screens

import android.view.SurfaceHolder
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.EmulatorSettings
import com.example.data.SaveSlotInfo
import com.example.data.ScreenScalingMode
import com.example.ui.PlayUiState
import com.example.ui.player.NesSurfaceView
import com.example.ui.player.VirtualGamepad
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayScreen(
  playState: PlayUiState,
  settings: EmulatorSettings,
  hasExternalGamepad: Boolean,
  onSurfaceReady: (SurfaceHolder, Int, Int) -> Unit,
  onSurfaceResized: (Int, Int) -> Unit,
  onSurfaceDestroyed: (SurfaceHolder) -> Unit,
  onVirtualMaskChange: (Int) -> Unit,
  onSetPaused: (Boolean) -> Unit,
  onReset: () -> Unit,
  onSaveSlot: (Int) -> Unit,
  onLoadSlot: (Int) -> Unit,
  onScalingModeChange: (ScreenScalingMode) -> Unit,
  onAudioToggle: (Boolean) -> Unit,
  onClearToast: () -> Unit,
  onExitGame: () -> Unit,
) {
  var showMenuSheet by remember { mutableStateOf(false) }

  BackHandler {
    if (showMenuSheet) {
      showMenuSheet = false
      onSetPaused(false)
    } else {
      onSetPaused(true)
      showMenuSheet = true
    }
  }

  LaunchedEffect(playState.statusToast) {
    if (playState.statusToast != null) {
      delay(1600)
      onClearToast()
    }
  }

  val showTouchPad =
    settings.showVirtualGamepad && !(settings.autoHideGamepadOnController && hasExternalGamepad)

  BoxWithConstraints(
    modifier = Modifier.fillMaxSize().background(Color.Black),
  ) {
    val isLandscape = maxWidth > maxHeight

    if (isLandscape) {
      // Landscape: Fullscreen surface with translucent controls overlaid
      NesSurfaceView(
        modifier = Modifier.fillMaxSize(),
        contentDescriptionText = stringResource(R.string.cd_game_screen),
        onSurfaceReady = onSurfaceReady,
        onSurfaceResized = onSurfaceResized,
        onSurfaceDestroyed = onSurfaceDestroyed,
      )

      if (showTouchPad) {
        VirtualGamepad(
          opacity = settings.gamepadOpacity,
          scale = settings.gamepadScale,
          hapticEnabled = settings.hapticFeedback,
          isLandscape = true,
          onMaskChanged = onVirtualMaskChange,
          modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        )
      }
    } else {
      // Portrait: Top NES screen, bottom controller deck
      Column(
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
      ) {
        Spacer(modifier = Modifier.height(48.dp))
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .weight(if (showTouchPad) 0.54f else 1f),
          contentAlignment = Alignment.Center,
        ) {
          NesSurfaceView(
            modifier = Modifier.fillMaxSize(),
            contentDescriptionText = stringResource(R.string.cd_game_screen),
            onSurfaceReady = onSurfaceReady,
            onSurfaceResized = onSurfaceResized,
            onSurfaceDestroyed = onSurfaceDestroyed,
          )
        }
        if (showTouchPad) {
          Box(
            modifier = Modifier.fillMaxWidth().weight(0.46f),
          ) {
            VirtualGamepad(
              opacity = settings.gamepadOpacity,
              scale = settings.gamepadScale,
              hapticEnabled = settings.hapticFeedback,
              isLandscape = false,
              onMaskChanged = onVirtualMaskChange,
              modifier = Modifier.fillMaxSize(),
            )
          }
        }
      }
    }

    // Minimalist Top Controls Strip
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .statusBarsPadding()
          .padding(horizontal = 8.dp, vertical = 4.dp)
          .align(Alignment.TopCenter),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        IconButton(
          onClick = onExitGame,
          modifier = Modifier.size(48.dp).testTag("play_back_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = stringResource(R.string.action_back),
            tint = Color.White.copy(alpha = 0.85f),
          )
        }
        Text(
          text = playState.romTitle,
          style = MaterialTheme.typography.titleMedium,
          color = Color.White.copy(alpha = 0.85f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(verticalAlignment = Alignment.CenterVertically) {
        if (settings.showFps) {
          Surface(
            color = Color.Black.copy(alpha = 0.6f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.padding(end = 4.dp),
          ) {
            Text(
              text = "${playState.fps} FPS",
              style = MaterialTheme.typography.labelMedium,
              color = Color(0xFF8BE89B),
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        }
        IconButton(
          onClick = { onSaveSlot(0) },
          modifier = Modifier.size(48.dp).testTag("quick_save_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Save,
            contentDescription = stringResource(R.string.action_save_state),
            tint = Color.White.copy(alpha = 0.85f),
          )
        }
        IconButton(
          onClick = { onLoadSlot(0) },
          modifier = Modifier.size(48.dp).testTag("quick_load_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Restore,
            contentDescription = stringResource(R.string.action_load_state),
            tint = Color.White.copy(alpha = 0.85f),
          )
        }
        IconButton(
          onClick = {
            onSetPaused(true)
            showMenuSheet = true
          },
          modifier = Modifier.size(48.dp).testTag("play_menu_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = stringResource(R.string.action_pause),
            tint = Color.White.copy(alpha = 0.85f),
          )
        }
      }
    }

    // Subtle transient status pill (e.g. "Quick saved")
    playState.statusToast?.let { toast ->
      Surface(
        color = Color(0xFF1E2128).copy(alpha = 0.92f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp),
      ) {
        Text(
          text = toast,
          style = MaterialTheme.typography.bodyMedium,
          color = Color.White,
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
      }
    }
  }

  if (showMenuSheet) {
    ModalBottomSheet(
      onDismissRequest = {
        showMenuSheet = false
        onSetPaused(false)
      },
      contentWindowInsets = { WindowInsets(0) },
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = playState.romTitle,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          IconButton(onClick = { onAudioToggle(!settings.audioEnabled) }) {
            Icon(
              imageVector =
                if (settings.audioEnabled) Icons.Outlined.VolumeUp else Icons.Outlined.VolumeOff,
              contentDescription = "Toggle audio",
            )
          }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = {
              showMenuSheet = false
              onSetPaused(false)
            },
            modifier = Modifier.weight(1f).testTag("menu_resume_button"),
          ) {
            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(stringResource(R.string.action_resume))
          }
          OutlinedButton(
            onClick = {
              onReset()
              showMenuSheet = false
              onSetPaused(false)
            },
            modifier = Modifier.weight(1f).testTag("menu_reset_button"),
          ) {
            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(stringResource(R.string.action_reset))
          }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(
          text = "Screen Scaling",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          ScreenScalingMode.entries.forEach { mode ->
            FilterChip(
              selected = settings.scalingMode == mode,
              onClick = { onScalingModeChange(mode) },
              label = { Text(mode.label) },
            )
          }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(
          text = "Save States (Local Storage)",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))

        LazyColumn(
          modifier = Modifier.fillMaxWidth().height(250.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(playState.saveSlots, key = { it.slot }) { slotInfo ->
            SaveSlotRow(
              slotInfo = slotInfo,
              onSave = { onSaveSlot(slotInfo.slot) },
              onLoad = {
                onLoadSlot(slotInfo.slot)
                showMenuSheet = false
                onSetPaused(false)
              },
            )
          }
        }

        HorizontalDivider(
          modifier = Modifier.padding(vertical = 8.dp),
          color = MaterialTheme.colorScheme.outlineVariant,
        )
        TextButton(
          onClick = {
            showMenuSheet = false
            onExitGame()
          },
          modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("menu_exit_button"),
        ) {
          Text("Exit to ROM Library", color = MaterialTheme.colorScheme.primary)
        }
      }
    }
  }
}

@Composable
private fun SaveSlotRow(
  slotInfo: SaveSlotInfo,
  onSave: () -> Unit,
  onLoad: () -> Unit,
) {
  val formatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
  val slotLabel = if (slotInfo.slot == 0) "Quick Slot" else "Slot ${slotInfo.slot}"

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceVariant,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (slotInfo.thumbnail != null) {
        Image(
          bitmap = slotInfo.thumbnail.asImageBitmap(),
          contentDescription = "$slotLabel preview",
          contentScale = ContentScale.Crop,
          modifier = Modifier.size(width = 56.dp, height = 52.dp).clip(RoundedCornerShape(6.dp)),
        )
      } else {
        Box(
          modifier =
            Modifier.size(width = 56.dp, height = 52.dp)
              .clip(RoundedCornerShape(6.dp))
              .background(MaterialTheme.colorScheme.surface),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Outlined.BookmarkAdded,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      Spacer(modifier = Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(text = slotLabel, style = MaterialTheme.typography.titleMedium)
        Text(
          text =
            if (slotInfo.exists) formatter.format(Date(slotInfo.updatedAt))
            else "Empty",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      TextButton(
        onClick = onSave,
        modifier = Modifier.testTag("save_slot_${slotInfo.slot}"),
      ) {
        Text("Save")
      }
      TextButton(
        onClick = onLoad,
        enabled = slotInfo.exists,
        modifier = Modifier.testTag("load_slot_${slotInfo.slot}"),
      ) {
        Text("Load")
      }
    }
  }
}
