package com.torrentpro.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.torrentpro.app.data.model.TorrentItem
import com.torrentpro.app.ui.components.EmptyState
import com.torrentpro.app.ui.components.RemoveDialog
import com.torrentpro.app.ui.components.ScreenTopBar
import com.torrentpro.app.ui.components.ShapeBadge

/** Actions on one download. */
class DownloadActions(
    val pause: (TorrentItem) -> Unit,
    val resume: (TorrentItem) -> Unit,
    val remove: (TorrentItem, deleteFiles: Boolean) -> Unit,
    val play: (TorrentItem) -> Unit
)

@Composable
fun DownloadsScreen(
    torrents: List<TorrentItem>,
    downloadSpeed: Long,
    uploadSpeed: Long,
    activeCount: Int,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onAdd: () -> Unit,
    actions: DownloadActions
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val gridState = rememberLazyGridState()
    val atTop by remember { derivedStateOf { gridState.firstVisibleItemIndex == 0 } }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            ScreenTopBar(
                title = "Downloads",
                subtitle = "↓ ${TorrentItem.formatBytes(downloadSpeed)}/s  ·  ↑ ${TorrentItem.formatBytes(uploadSpeed)}/s",
                actions = {
                    if (torrents.isNotEmpty()) {
                        IconButton(onClick = { if (activeCount > 0) onPauseAll() else onResumeAll() }) {
                            Icon(
                                if (activeCount > 0) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (activeCount > 0) "Pause all" else "Resume all"
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                expanded = atTop,
                icon = { Icon(Icons.Rounded.Add, contentDescription = "Add download") },
                text = { Text("Add") }
            )
        }
    ) { padding ->
        if (torrents.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.Download,
                title = "Nothing downloading",
                message = "Add a magnet link or a .torrent file to get started.",
                actionLabel = "Add download",
                onAction = onAdd,
                modifier = Modifier.padding(padding)
            )
        } else {
            // One column on phones; two or more on tablets, foldables and wide landscape screens
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 340.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 4.dp,
                    // Lets the last card scroll clear of the add button
                    bottom = padding.calculateBottomPadding() + 96.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(torrents, key = { it.infoHash }) { item -> DownloadCard(item, actions) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadCard(item: TorrentItem, actions: DownloadActions) {
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val moving = !item.isPaused && !item.isFinished && !item.fileMissing

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ShapeBadge(
                    icon = when {
                        item.fileMissing -> Icons.Rounded.Warning
                        item.isVideo -> Icons.Rounded.Movie
                        else -> Icons.AutoMirrored.Rounded.InsertDriveFile
                    },
                    shape = (if (item.isVideo) MaterialShapes.Cookie6Sided else MaterialShapes.Square).toShape(),
                    container = if (item.fileMissing) colors.errorContainer else colors.primaryContainer,
                    content = if (item.fileMissing) colors.onErrorContainer else colors.onPrimaryContainer,
                    size = 44.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        item.displayDestination.ifBlank { item.savePath },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { confirmRemove = true }) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Remove", tint = colors.onSurfaceVariant)
                }
            }

            Spacer(Modifier.height(12.dp))
            val barModifier = Modifier
                .fillMaxWidth()
                .padding(end = 4.dp)
            if (moving) {
                LinearWavyProgressIndicator(progress = { item.progress }, modifier = barModifier)
            } else {
                LinearProgressIndicator(progress = { item.progress }, modifier = barModifier)
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 4.dp)) {
                StatusChip(item)
                Spacer(Modifier.weight(1f))
                Text(item.progressPercent, style = MaterialTheme.typography.titleSmall)
            }

            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Stat("${item.formattedDownloaded} of ${item.formattedTotal}")
                if (moving) {
                    Stat("↓ ${item.formattedDownloadSpeed}")
                    Stat("↑ ${item.formattedUploadSpeed}")
                    Stat("${item.formattedEta} left")
                    Stat("${item.peers} peers, ${item.seeds} seeds")
                }
            }

            Spacer(Modifier.height(8.dp))
            // Buttons wrap onto a second line instead of being squeezed
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (item.fileMissing) {
                    Button(onClick = { actions.resume(item) }, shapes = ButtonDefaults.shapes()) {
                        ButtonIcon(Icons.Rounded.Refresh)
                        Text("Download again")
                    }
                } else {
                    FilledTonalButton(
                        onClick = { if (item.isPaused) actions.resume(item) else actions.pause(item) },
                        shapes = ButtonDefaults.shapes()
                    ) {
                        ButtonIcon(if (item.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause)
                        Text(if (item.isPaused) "Resume" else "Pause")
                    }
                    if (item.isVideo) {
                        Button(onClick = { actions.play(item) }, shapes = ButtonDefaults.shapes()) {
                            ButtonIcon(Icons.Rounded.Movie)
                            Text("Stream")
                        }
                    }
                }
            }
        }
    }

    if (confirmRemove) {
        RemoveDialog(
            title = "Remove download?",
            message = "\"${item.name}\" will be removed from the list.",
            onDismiss = { confirmRemove = false },
            onConfirm = { deleteFiles ->
                confirmRemove = false
                actions.remove(item, deleteFiles)
            }
        )
    }
}

@Composable
internal fun ButtonIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
}

@Composable
private fun Stat(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun StatusChip(item: TorrentItem) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when {
        item.fileMissing -> colors.errorContainer to colors.onErrorContainer
        item.isPaused -> colors.surfaceContainerHighest to colors.onSurfaceVariant
        else -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.small) {
        Text(
            item.stateString,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
