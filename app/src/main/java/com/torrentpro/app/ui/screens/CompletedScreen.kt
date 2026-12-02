package com.torrentpro.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

@Composable
fun CompletedScreen(
    items: List<TorrentItem>,
    onPlay: (TorrentItem) -> Unit,
    onRemove: (TorrentItem, deleteFiles: Boolean) -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            ScreenTopBar(
                title = "Completed",
                subtitle = if (items.size == 1) "1 download" else "${items.size} downloads",
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        if (items.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.CheckCircle,
                title = "Nothing finished yet",
                message = "Finished downloads appear here.",
                modifier = Modifier.padding(padding)
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 340.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 4.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items, key = { it.infoHash }) { item -> CompletedCard(item, onPlay, onRemove) }
            }
        }
    }
}

@Composable
private fun CompletedCard(
    item: TorrentItem,
    onPlay: (TorrentItem) -> Unit,
    onRemove: (TorrentItem, Boolean) -> Unit
) {
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShapeBadge(
                icon = if (item.fileMissing) Icons.Rounded.Warning else Icons.Rounded.CheckCircle,
                shape = MaterialShapes.Cookie9Sided.toShape(),
                container = if (item.fileMissing) colors.errorContainer else colors.tertiaryContainer,
                content = if (item.fileMissing) colors.onErrorContainer else colors.onTertiaryContainer,
                size = 44.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    if (item.fileMissing) "File was moved or deleted" else "${item.formattedTotal} · ${item.displayDestination}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.fileMissing) colors.error else colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.isVideo && !item.fileMissing) {
                FilledTonalIconButton(onClick = { onPlay(item) }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play video")
                }
            }
            IconButton(onClick = { confirmRemove = true }) {
                Icon(Icons.Rounded.Delete, contentDescription = "Remove", tint = colors.onSurfaceVariant)
            }
        }
    }

    if (confirmRemove) {
        RemoveDialog(
            title = "Remove from this list?",
            message = "\"${item.name}\" will be removed from completed downloads.",
            onDismiss = { confirmRemove = false },
            onConfirm = { deleteFiles ->
                confirmRemove = false
                onRemove(item, deleteFiles)
            }
        )
    }
}
