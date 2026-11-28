package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideogameAsset
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ui.screens.FileExplorerScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PlayScreen
import com.example.ui.screens.SettingsScreen

const val ROUTE_LIBRARY = "library"
const val ROUTE_EXPLORER = "explorer"
const val ROUTE_SETTINGS = "settings"
const val ROUTE_PLAY = "play"

private data class TopTab(
  val route: String,
  val labelRes: Int,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String,
)

private val TOP_TABS =
  listOf(
    TopTab(
      route = ROUTE_LIBRARY,
      labelRes = R.string.tab_library,
      selectedIcon = Icons.Filled.VideogameAsset,
      unselectedIcon = Icons.Outlined.VideogameAsset,
      testTag = "nav_library",
    ),
    TopTab(
      route = ROUTE_EXPLORER,
      labelRes = R.string.tab_explorer,
      selectedIcon = Icons.Filled.FolderOpen,
      unselectedIcon = Icons.Outlined.FolderOpen,
      testTag = "nav_explorer",
    ),
    TopTab(
      route = ROUTE_SETTINGS,
      labelRes = R.string.tab_settings,
      selectedIcon = Icons.Filled.Settings,
      unselectedIcon = Icons.Outlined.Settings,
      testTag = "nav_settings",
    ),
  )

@Composable
fun NesLiteApp(viewModel: NesViewModel) {
  val navController = rememberNavController()
  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = backStackEntry?.destination?.route ?: ROUTE_LIBRARY

  val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
  val explorerState by viewModel.explorerState.collectAsStateWithLifecycle()
  val linkedFolders by viewModel.linkedFolders.collectAsStateWithLifecycle()
  val settings by viewModel.settings.collectAsStateWithLifecycle()
  val playState by viewModel.playState.collectAsStateWithLifecycle()
  val hasGamepad by viewModel.hasExternalGamepad.collectAsStateWithLifecycle()

  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(libraryState.message) {
    val msg = libraryState.message
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      viewModel.clearLibraryMessage()
    }
  }

  val importRomLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        viewModel.importRom(uri)
      }
    }

  val openFolderLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) {
        viewModel.addExplorerFolder(uri)
      }
    }

  fun navigateTab(route: String) {
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) { saveState = true }
      launchSingleTop = true
      restoreState = true
    }
  }

  val isPlaying = currentRoute == ROUTE_PLAY

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useRail = maxWidth >= 600.dp && !isPlaying

    Scaffold(
      containerColor = MaterialTheme.colorScheme.background,
      contentWindowInsets = if (isPlaying) WindowInsets(0) else WindowInsets.safeDrawing,
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      bottomBar = {
        if (!isPlaying && !useRail) {
          NavigationBar {
            TOP_TABS.forEach { tab ->
              val selected = currentRoute == tab.route
              val label = stringResource(tab.labelRes)
              NavigationBarItem(
                selected = selected,
                onClick = { navigateTab(tab.route) },
                icon = {
                  Icon(
                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                    contentDescription = label,
                  )
                },
                label = { Text(label) },
                modifier = Modifier.testTag(tab.testTag),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (useRail) {
          NavigationRail {
            TOP_TABS.forEach { tab ->
              val selected = currentRoute == tab.route
              val label = stringResource(tab.labelRes)
              NavigationRailItem(
                selected = selected,
                onClick = { navigateTab(tab.route) },
                icon = {
                  Icon(
                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                    contentDescription = label,
                  )
                },
                label = { Text(label) },
                modifier = Modifier.testTag(tab.testTag),
              )
            }
          }
        }

        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
          NavHost(
            navController = navController,
            startDestination = ROUTE_LIBRARY,
          ) {
            composable(ROUTE_LIBRARY) {
              LibraryScreen(
                state = libraryState,
                onImportClick = { importRomLauncher.launch(arrayOf("*/*")) },
                onOpenExplorerClick = { navigateTab(ROUTE_EXPLORER) },
                onLaunchRom = { entry ->
                  viewModel.launchRomFromLibrary(entry) {
                    navController.navigate(ROUTE_PLAY) { launchSingleTop = true }
                  }
                },
                onDeleteRom = { entry -> viewModel.deleteRom(entry) },
              )
            }

            composable(ROUTE_EXPLORER) {
              FileExplorerScreen(
                linkedFolders = linkedFolders,
                state = explorerState,
                onAddFolderClick = { openFolderLauncher.launch(null) },
                onOpenFolder = { folder -> viewModel.openLinkedFolder(folder) },
                onRemoveFolder = { folder -> viewModel.removeLinkedFolder(folder) },
                onOpenSubfolder = { node -> viewModel.openSubfolder(node) },
                onNavigateUp = { viewModel.navigateExplorerUp() },
                onLaunchRomNode = { node ->
                  viewModel.launchRomFromExplorer(node) {
                    navController.navigate(ROUTE_PLAY) { launchSingleTop = true }
                  }
                },
                onImportRomUri = { uri -> viewModel.importRom(uri) },
              )
            }

            composable(ROUTE_SETTINGS) {
              SettingsScreen(
                settings = settings,
                onScalingModeChange = viewModel::setScalingMode,
                onSmoothFilterChange = viewModel::setSmoothFilter,
                onScanlinesChange = viewModel::setScanlines,
                onAudioEnabledChange = viewModel::setAudioEnabled,
                onLowLatencyAudioChange = viewModel::setLowLatencyAudio,
                onShowFpsChange = viewModel::setShowFps,
                onShowVirtualGamepadChange = viewModel::setShowVirtualGamepad,
                onAutoHideGamepadChange = viewModel::setAutoHideGamepad,
                onGamepadOpacityChange = viewModel::setGamepadOpacity,
                onGamepadScaleChange = viewModel::setGamepadScale,
                onHapticFeedbackChange = viewModel::setHapticFeedback,
                onKeyBindingChange = viewModel::setKeyBinding,
                onResetBindings = viewModel::resetKeyBindings,
              )
            }

            composable(ROUTE_PLAY) {
              PlayScreen(
                playState = playState,
                settings = settings,
                hasExternalGamepad = hasGamepad,
                onSurfaceReady = viewModel::attachSurface,
                onSurfaceResized = viewModel::updateSurfaceSize,
                onSurfaceDestroyed = viewModel::detachSurface,
                onVirtualMaskChange = viewModel::updateVirtualGamepadMask,
                onSetPaused = viewModel::setPaused,
                onReset = viewModel::resetGame,
                onSaveSlot = viewModel::saveState,
                onLoadSlot = viewModel::loadState,
                onScalingModeChange = viewModel::setScalingMode,
                onAudioToggle = viewModel::setAudioEnabled,
                onClearToast = viewModel::clearPlayToast,
                onExitGame = {
                  viewModel.stopGame()
                  navController.popBackStack()
                },
              )
            }
          }
        }
      }
    }
  }
}
