package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ExplorerNode
import com.example.data.LinkedFolder
import com.example.ui.ExplorerUiState

@Composable
fun FileExplorerScreen(
  linkedFolders: List<LinkedFolder>,
  state: ExplorerUiState,
  onAddFolderClick: () -> Unit,
  onOpenFolder: (LinkedFolder) -> Unit,
  onRemoveFolder: (LinkedFolder) -> Unit,
  onOpenSubfolder: (ExplorerNode) -> Unit,
  onNavigateUp: () -> Boolean,
  onLaunchRomNode: (ExplorerNode) -> Unit,
  onImportRomUri: (Uri) -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(enabled = state.activeFolder != null) {
    onNavigateUp()
  }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(modifier = Modifier.widthIn(max = 640.dp).fillMaxSize()) {
      // Header bar
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        if (state.activeFolder == null) {
          Text(
            text = "File Explorer",
            style = MaterialTheme.typography.titleLarge,
          )
          Button(
            onClick = onAddFolderClick,
            modifier = Modifier.testTag("add_folder_button"),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.CreateNewFolder,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.action_open_folder))
          }
        } else {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            IconButton(
              onClick = { onNavigateUp() },
              modifier = Modifier.size(48.dp).testTag("explorer_up_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.action_back),
              )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text = state.breadcrumbs.joinToString(" / ") { it.second },
              style = MaterialTheme.typography.titleMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

      if (state.activeFolder == null) {
        if (linkedFolders.isEmpty()) {
          Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Icon(
              imageVector = Icons.Outlined.FolderOpen,
              contentDescription = null,
              modifier = Modifier.size(48.dp),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
              text = stringResource(R.string.empty_explorer_title),
              style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
              text = stringResource(R.string.empty_explorer_subtitle),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
              onClick = onAddFolderClick,
              modifier = Modifier.testTag("empty_add_folder_button"),
            ) {
              Icon(
                Icons.Outlined.CreateNewFolder,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(stringResource(R.string.action_open_folder))
            }
          }
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("linked_folders_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            items(linkedFolders, key = { it.uriString }) { folder ->
              Surface(
                modifier =
                  Modifier.fillMaxWidth()
                    .clickable { onOpenFolder(folder) }
                    .testTag("linked_folder_${folder.displayName}"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                  )
                  Spacer(modifier = Modifier.width(12.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = folder.displayName,
                      style = MaterialTheme.typography.titleMedium,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = "Tap to browse .nes / .zip files",
                      style = MaterialTheme.typography.bodyMedium,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  IconButton(
                    onClick = { onRemoveFolder(folder) },
                    modifier = Modifier.size(48.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Outlined.DeleteOutline,
                      contentDescription = "Unlink folder",
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }
        }
      } else {
        when {
          state.isLoading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
              CircularProgressIndicator(strokeWidth = 2.5.dp)
            }
          }
          state.error != null -> {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
              Text(
                text = state.error,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.error,
              )
            }
          }
          state.nodes.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
              Text(
                text = "No folders or .nes / .zip files found here.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          else -> {
            LazyColumn(
              modifier = Modifier.fillMaxSize().testTag("explorer_nodes_list"),
              contentPadding = PaddingValues(16.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              items(state.nodes, key = { it.documentId }) { node ->
                ExplorerNodeRow(
                  node = node,
                  onClick = {
                    if (node.isDirectory) onOpenSubfolder(node) else onLaunchRomNode(node)
                  },
                  onImport = { onImportRomUri(node.uri) },
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ExplorerNodeRow(
  node: ExplorerNode,
  onClick: () -> Unit,
  onImport: () -> Unit,
) {
  Surface(
    modifier =
      Modifier.fillMaxWidth()
        .clickable(onClick = onClick)
        .testTag("explorer_node_${node.name}"),
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 1.dp,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector =
          if (node.isDirectory) Icons.Outlined.Folder else Icons.Outlined.SportsEsports,
        contentDescription = null,
        tint =
          if (node.isDirectory) MaterialTheme.colorScheme.secondary
          else MaterialTheme.colorScheme.primary,
      )
      Spacer(modifier = Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = node.name,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val subtitle =
          if (node.isDirectory) "Folder"
          else "${(node.sizeBytes / 1024).coerceAtLeast(1)} KB • Tap to play"
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (!node.isDirectory) {
        IconButton(
          onClick = onImport,
          modifier = Modifier.size(48.dp).testTag("import_node_${node.name}"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Download,
            contentDescription = "Import to library",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
