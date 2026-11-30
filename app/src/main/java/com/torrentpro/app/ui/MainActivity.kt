package com.torrentpro.app.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.torrentpro.app.data.engine.StorageHelper
import com.torrentpro.app.data.model.AppSettings
import com.torrentpro.app.data.model.TorrentItem
import com.torrentpro.app.ui.player.VideoPlayerActivity
import java.io.File

// App Theme Palette
val DarkBg = Color(0xFF0F111A)
val CardBg = Color(0xFF181B28)
val CardBorder = Color(0xFF25293D)
val AccentCyan = Color(0xFF00E5FF)
val AccentGreen = Color(0xFF7EE8A0)
val AccentRed = Color(0xFFFF5370)
val AccentYellow = Color(0xFFFFD166)
val TextDim = Color(0xFF8E95AA)

private const val INVALID_MAGNET = "Could not add that magnet link"
private const val INVALID_TORRENT = "That is not a valid .torrent file"

class MainActivity : ComponentActivity() {

    private val viewModel: TorrentViewModel by viewModels()
    private var lastStreamLaunchTime = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark, so ask for light system bar icons on every Android version
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        requestNotificationPermission()
        // When the screen is merely recreated, the launching link has already been handled
        if (savedInstanceState == null) handleIncomingIntent(intent)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = DarkBg,
                    surface = CardBg,
                    primary = AccentCyan,
                    secondary = AccentGreen
                )
            ) {
                MainScreen(
                    viewModel = viewModel,
                    onOpenVideoPlayer = { url, title, hash ->
                        val now = System.currentTimeMillis()
                        // Debounce rapid clicks (within 1000ms) to prevent duplicate player activities
                        if (now - lastStreamLaunchTime > 1000) {
                            lastStreamLaunchTime = now
                            val pIntent = Intent(this, VideoPlayerActivity::class.java).apply {
                                putExtra(VideoPlayerActivity.EXTRA_VIDEO_URL, url)
                                putExtra(VideoPlayerActivity.EXTRA_VIDEO_TITLE, title)
                                putExtra(VideoPlayerActivity.EXTRA_INFO_HASH, hash)
                            }
                            startActivity(pIntent)
                        }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "magnet") {
            val added = viewModel.addMagnet(data.toString())
            Toast.makeText(this, if (added) "Magnet added from link" else INVALID_MAGNET, Toast.LENGTH_SHORT).show()
        } else if (data.scheme == "content" || data.scheme == "file") {
            try {
                contentResolver.openInputStream(data)?.use { stream ->
                    val bytes = StorageHelper.readTorrentFile(stream)
                    val added = bytes != null && viewModel.addTorrentFile(bytes)
                    Toast.makeText(this, if (added) "Torrent file added" else INVALID_TORRENT, Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Failed to read torrent: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                val launcher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: TorrentViewModel,
    onOpenVideoPlayer: (url: String, title: String, hash: String) -> Unit
) {
    val context = LocalContext.current
    val torrents by viewModel.torrents.collectAsState()
    val completedTorrents by viewModel.completedTorrents.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val dlSpeed by viewModel.totalDownloadSpeed.collectAsState()
    val ulSpeed by viewModel.totalUploadSpeed.collectAsState()
    val activeCount by viewModel.activeCount.collectAsState()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var showSettingsDialog by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        // safeDrawing also keeps content clear of camera cutouts in landscape
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(AccentCyan),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                tint = DarkBg,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "TorrentPro",
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "↓ ${TorrentItem.formatBytes(dlSpeed)}/s   ↑ ${TorrentItem.formatBytes(ulSpeed)}/s",
                                fontSize = 11.sp,
                                color = if (dlSpeed > 0) AccentCyan else TextDim,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (activeCount > 0) viewModel.pauseAll() else viewModel.resumeAll()
                    }) {
                        Icon(
                            imageVector = if (activeCount > 0) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Pause/Resume All",
                            tint = if (activeCount > 0) AccentYellow else AccentGreen
                        )
                    }
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkBg)
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = AccentCyan,
                contentColor = DarkBg
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Torrent")
            }
        },
        containerColor = DarkBg
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // Tabs: Downloading & Completed
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = DarkBg,
                contentColor = AccentCyan,
                divider = { HorizontalDivider(color = CardBorder) }
            ) {
                MainTab(
                    label = "Downloading (${torrents.size})",
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 }
                )
                MainTab(
                    label = "Completed (${completedTorrents.size})",
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 }
                )
            }

            if (selectedTab == 0) {
                if (torrents.isEmpty()) {
                    EmptyTorrentList(onAddClick = { showAddDialog = true })
                } else {
                    TorrentGrid {
                        items(torrents, key = { it.infoHash }) { item ->
                            DownloadingTorrentCard(
                                item = item,
                                onPause = { viewModel.pauseTorrent(item.infoHash) },
                                onResume = { viewModel.resumeTorrent(item.infoHash) },
                                onRemove = { deleteFiles ->
                                    viewModel.removeTorrent(item.infoHash, deleteFiles)
                                },
                                onPlayVideo = {
                                    val videoPath = item.videoFilePath ?: run {
                                        val potentialFile = File(item.savePath, item.name)
                                        if (potentialFile.exists()) potentialFile.absolutePath else null
                                    }
                                    if (videoPath == null) {
                                        Toast.makeText(context, "Preparing video pieces... please wait a moment", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val streamUrl = viewModel.getStreamUrl(videoPath)
                                        onOpenVideoPlayer(streamUrl, item.name, item.infoHash)
                                    }
                                },
                                onRestart = {
                                    viewModel.resumeTorrent(item.infoHash)
                                }
                            )
                        }
                    }
                }
            } else {
                if (completedTorrents.isEmpty()) {
                    EmptyCompletedList()
                } else {
                    TorrentGrid {
                        items(completedTorrents, key = { it.infoHash }) { item ->
                            CompletedTorrentCard(
                                item = item,
                                onRemove = { deleteFiles ->
                                    viewModel.removeCompletedTorrent(item.infoHash, deleteFiles)
                                },
                                onPlayVideo = {
                                    val localPath = item.videoFilePath ?: File(item.savePath, item.name).absolutePath
                                    onOpenVideoPlayer(localPath, item.name, item.infoHash)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddTorrentDialog(
            defaultDir = settings.downloadDirectory,
            onDismiss = { showAddDialog = false },
            onAddMagnet = { magnet, customDir ->
                if (!viewModel.addMagnet(magnet, customDir)) {
                    Toast.makeText(context, INVALID_MAGNET, Toast.LENGTH_SHORT).show()
                }
                showAddDialog = false
            },
            onAddTorrentFile = { bytes, customDir ->
                if (!viewModel.addTorrentFile(bytes, customDir)) {
                    Toast.makeText(context, INVALID_TORRENT, Toast.LENGTH_SHORT).show()
                }
                showAddDialog = false
            }
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(
            currentSettings = settings,
            onDismiss = { showSettingsDialog = false },
            onTestConnection = { cb -> viewModel.testConnection(cb) },
            onSave = { updated ->
                viewModel.updateSettings(updated)
                showSettingsDialog = false
            }
        )
    }
}

@Composable
private fun MainTab(label: String, selected: Boolean, onClick: () -> Unit) {
    // Less side padding than the stock text tab, so labels stay on one line on narrow phones
    Tab(selected = selected, onClick = onClick) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 14.dp)
        )
    }
}

/** One column on phones, two or more on tablets, foldables and wide landscape screens. */
@Composable
private fun TorrentGrid(content: LazyGridScope.() -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 340.dp),
        modifier = Modifier.fillMaxSize(),
        // The extra space at the bottom lets the last card scroll clear of the add button
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadingTorrentCard(
    item: TorrentItem,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRemove: (Boolean) -> Unit,
    onPlayVideo: () -> Unit,
    onRestart: () -> Unit
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(CardBorder))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Row 1: Name and Badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.name,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (item.isVideo) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        color = AccentCyan.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "VIDEO",
                            color = AccentCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Clearly visible destination folder
            Text(
                text = "📁 " + if (item.displayDestination.isNotBlank()) item.displayDestination else item.savePath,
                color = TextDim,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(8.dp))

            // State & Percentage
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    modifier = Modifier.weight(1f),
                    text = item.stateString,
                    color = when {
                        item.fileMissing -> AccentRed
                        item.isPaused -> AccentYellow
                        item.stateString.contains("metadata") -> Color(0xFFB388FF)
                        else -> AccentCyan
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = item.progressPercent,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Progress Bar
            LinearProgressIndicator(
                progress = { item.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = if (item.isFinished) AccentGreen else AccentCyan,
                trackColor = Color(0xFF0F111A)
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Stats info
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "↓ ${item.formattedDownloadSpeed}   ↑ ${item.formattedUploadSpeed}",
                    color = TextDim,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "${item.formattedDownloaded} / ${item.formattedTotal}",
                    color = TextDim,
                    fontSize = 11.sp
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "ETA: ${item.formattedEta}",
                    color = TextDim,
                    fontSize = 11.sp
                )
                Text(
                    text = "Peers: ${item.peers} (${item.seeds} seeds)",
                    color = TextDim,
                    fontSize = 11.sp
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Action buttons wrap onto a second line instead of being squeezed
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (item.fileMissing) {
                    Button(
                        onClick = onRestart,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentYellow, contentColor = Color.Black),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .heightIn(min = 36.dp)
                    ) {
                        Text("Restart Download", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Play Video Stream Button (If video file is detected)
                if (item.isVideo && !item.fileMissing) {
                    Button(
                        onClick = onPlayVideo,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentCyan.copy(alpha = 0.2f),
                            contentColor = AccentCyan
                        ),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .heightIn(min = 36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Stream Video", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Pause / Resume Button
                if (!item.fileMissing) {
                    OutlinedButton(
                        onClick = if (item.isPaused) onResume else onPause,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .heightIn(min = 36.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (item.isPaused) AccentGreen else Color.White
                        )
                    ) {
                        Icon(
                            imageVector = if (item.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (item.isPaused) "Resume" else "Pause", fontSize = 12.sp)
                    }
                }

                // Delete Button
                IconButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = AccentRed.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        var deleteDataChecked by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Remove Torrent?") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Are you sure you want to remove '${item.name}' from the list?")
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = deleteDataChecked,
                            onCheckedChange = { deleteDataChecked = it }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Also delete downloaded files from storage", fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onRemove(deleteDataChecked)
                    showDeleteConfirm = false
                }) {
                    Text("Remove", color = AccentRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun CompletedTorrentCard(
    item: TorrentItem,
    onRemove: (Boolean) -> Unit,
    onPlayVideo: () -> Unit
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(CardBorder))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (item.fileMissing) Icons.Default.Warning else Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = if (item.fileMissing) AccentYellow else AccentGreen,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = item.name,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Clear visible destination
            Text(
                text = "📁 " + if (item.displayDestination.isNotBlank()) item.displayDestination else item.savePath,
                color = TextDim,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = if (item.fileMissing) "Status: File was moved or deleted externally" else "Size: ${item.formattedTotal} • Seeding Stopped",
                color = if (item.fileMissing) AccentYellow else TextDim,
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.isVideo && !item.fileMissing) {
                    Button(
                        onClick = onPlayVideo,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentGreen.copy(alpha = 0.2f),
                            contentColor = AccentGreen
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.heightIn(min = 36.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Play Video", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }

                IconButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = AccentRed.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        var deleteDataChecked by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Remove from History?") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Remove '${item.name}' from completed list?")
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = deleteDataChecked,
                            onCheckedChange = { deleteDataChecked = it }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Also delete file from disk", fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onRemove(deleteDataChecked)
                    showDeleteConfirm = false
                }) {
                    Text("Delete", color = AccentRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun EmptyTorrentList(onAddClick: () -> Unit) {
    // Scrolls when there is little height, such as a phone in landscape
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
            Icon(
                imageVector = Icons.Default.Download,
                contentDescription = null,
                tint = TextDim.copy(alpha = 0.4f),
                modifier = Modifier.size(64.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "No active downloads",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Tap + to paste a magnet link or open a .torrent file",
                color = TextDim,
                fontSize = 13.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onAddClick,
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = DarkBg)
            ) {
                Text("Add Torrent")
            }
    }
}

@Composable
fun EmptyCompletedList() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = TextDim.copy(alpha = 0.4f),
                modifier = Modifier.size(64.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "No completed downloads yet",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Finished downloads stop seeding and appear here",
                color = TextDim,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
    }
}

@Composable
fun AddTorrentDialog(
    defaultDir: String,
    onDismiss: () -> Unit,
    onAddMagnet: (String, String) -> Unit,
    onAddTorrentFile: (ByteArray, String) -> Unit
) {
    val context = LocalContext.current
    var magnetText by rememberSaveable { mutableStateOf("") }
    // Per-download destination independent of global default
    var chosenDir by rememberSaveable { mutableStateOf(defaultDir) }

    val torrentFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val bytes = StorageHelper.readTorrentFile(stream)
                    if (bytes != null) {
                        onAddTorrentFile(bytes, chosenDir)
                    } else {
                        Toast.makeText(context, INVALID_TORRENT, Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Error opening file: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            StorageHelper.persistTreeUri(context, uri)
            chosenDir = uri.toString()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Torrent / Magnet", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Magnet input
                OutlinedTextField(
                    value = magnetText,
                    onValueChange = { magnetText = it },
                    label = { Text("Magnet link (magnet:?xt=...)") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                    trailingIcon = {
                        IconButton(onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
                            if (!clip.isNullOrBlank() && clip.startsWith("magnet:")) {
                                magnetText = clip
                            } else {
                                Toast.makeText(context, "No magnet link on clipboard", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "Paste")
                        }
                    }
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Individual Destination selection
                Text("Destination Folder for this file:", fontSize = 12.sp, color = TextDim)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = StorageHelper.getHumanReadablePath(context, chosenDir),
                        fontSize = 12.sp,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { folderLauncher.launch(null) }) {
                        Text("Choose Folder", color = AccentCyan)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = CardBorder)
                Spacer(modifier = Modifier.height(10.dp))

                // Select .torrent file button
                OutlinedButton(
                    onClick = { torrentFileLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Folder, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Select .torrent File From Storage")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val m = magnetText.trim()
                    if (m.startsWith("magnet:")) {
                        onAddMagnet(m, chosenDir)
                    } else {
                        Toast.makeText(context, "Please enter a valid magnet link", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = DarkBg)
            ) {
                Text("Start Download")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/** Two text fields side by side, or stacked when their labels would not fit. */
@Composable
private fun FieldPair(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    val stacked = LocalConfiguration.current.screenWidthDp < 480 * LocalDensity.current.fontScale
    if (stacked) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            first(Modifier.weight(1f))
            second(Modifier.weight(1f))
        }
    }
}

@Composable
fun SettingsDialog(
    currentSettings: AppSettings,
    onDismiss: () -> Unit,
    onTestConnection: ((Boolean, String) -> Unit) -> Unit,
    onSave: (AppSettings) -> Unit
) {
    val context = LocalContext.current
    var stopSeeding by rememberSaveable { mutableStateOf(currentSettings.stopSeedingOnComplete) }
    var autoRemove by rememberSaveable { mutableStateOf(currentSettings.autoRemoveOnComplete) }
    var sequentialVideo by rememberSaveable { mutableStateOf(currentSettings.enableSequentialVideo) }
    var maxConn by rememberSaveable { mutableStateOf(currentSettings.maxConnections.toString()) }
    var maxConnPerTorrent by rememberSaveable { mutableStateOf(currentSettings.maxConnectionsPerTorrent.toString()) }
    var listenPort by rememberSaveable { mutableStateOf(currentSettings.listenPort.toString()) }
    var maxDlSpeed by rememberSaveable { mutableStateOf(currentSettings.maxDownloadSpeedKbps.toString()) }
    var maxUlSpeed by rememberSaveable { mutableStateOf(currentSettings.maxUploadSpeedKbps.toString()) }
    var dhtNodes by rememberSaveable { mutableStateOf(currentSettings.dhtBootstrapNodes) }
    var enableDht by rememberSaveable { mutableStateOf(currentSettings.enableDht) }
    var enableLsd by rememberSaveable { mutableStateOf(currentSettings.enableLsd) }
    var onlyWifi by rememberSaveable { mutableStateOf(currentSettings.onlyOnWifi) }
    var downloadDir by rememberSaveable { mutableStateOf(currentSettings.downloadDirectory) }

    // Test connection feedback
    var testResultMsg by remember { mutableStateOf<String?>(null) }
    var isTestingConnection by remember { mutableStateOf(false) }

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            StorageHelper.persistTreeUri(context, uri)
            downloadDir = uri.toString()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings & Connections", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                // Section 1: Default Storage Location
                Text("GLOBAL DEFAULT DOWNLOAD FOLDER", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentCyan)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = StorageHelper.getHumanReadablePath(context, downloadDir),
                        fontSize = 12.sp,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { folderLauncher.launch(null) }) {
                        Text("Change", color = AccentCyan)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = CardBorder)
                Spacer(modifier = Modifier.height(10.dp))

                // Section 2: Download & Seeding Behaviors
                Text("DOWNLOAD & SEEDING BEHAVIOR", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentCyan)
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Stop Seeding When Complete", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("Cuts upload bandwidth to 0 to save battery & data", fontSize = 11.sp, color = TextDim)
                    }
                    Switch(checked = stopSeeding, onCheckedChange = { stopSeeding = it })
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Remove on Finish", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("Moves finished torrent to Completed tab", fontSize = 11.sp, color = TextDim)
                    }
                    Switch(checked = autoRemove, onCheckedChange = { autoRemove = it })
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Stream Video While Downloading", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("Sequential piece priority for smooth playback", fontSize = 11.sp, color = TextDim)
                    }
                    Switch(checked = sequentialVideo, onCheckedChange = { sequentialVideo = it })
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = CardBorder)
                Spacer(modifier = Modifier.height(10.dp))

                // Section 3: Network & Thermal Connection Settings
                Text("NETWORK & CONNECTION SETTINGS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentCyan)
                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = listenPort,
                    onValueChange = { listenPort = it },
                    label = { Text("Listen Port (1 - 65535)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(8.dp))

                FieldPair(
                    first = { fieldModifier ->
                        OutlinedTextField(
                            value = maxDlSpeed,
                            onValueChange = { maxDlSpeed = it },
                            label = { Text("Max DL (KB/s, 0=unlimited)") },
                            modifier = fieldModifier,
                            singleLine = true
                        )
                    },
                    second = { fieldModifier ->
                        OutlinedTextField(
                            value = maxUlSpeed,
                            onValueChange = { maxUlSpeed = it },
                            label = { Text("Max UL (KB/s)") },
                            modifier = fieldModifier,
                            singleLine = true
                        )
                    }
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Connection Limits (Custom text boxes)
                FieldPair(
                    first = { fieldModifier ->
                        OutlinedTextField(
                            value = maxConn,
                            onValueChange = { maxConn = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Global Max Conn") },
                            modifier = fieldModifier,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                    },
                    second = { fieldModifier ->
                        OutlinedTextField(
                            value = maxConnPerTorrent,
                            onValueChange = { maxConnPerTorrent = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Max Conn/Torrent") },
                            modifier = fieldModifier,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = dhtNodes,
                    onValueChange = { dhtNodes = it },
                    label = { Text("DHT Bootstrap Nodes") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Test Connection Button
                OutlinedButton(
                    onClick = {
                        isTestingConnection = true
                        testResultMsg = "Testing connection to bootstrap nodes..."
                        onTestConnection { success, message ->
                            isTestingConnection = false
                            testResultMsg = message
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isTestingConnection) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("Test Connection")
                }

                testResultMsg?.let { res ->
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = res,
                        fontSize = 11.sp,
                        color = if (res.contains("Successfully")) AccentGreen else AccentYellow
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val portNum = listenPort.toIntOrNull() ?: 6881
                    val dlNum = maxDlSpeed.toIntOrNull() ?: 0
                    val ulNum = maxUlSpeed.toIntOrNull() ?: 50
                    val connNum = maxConn.toIntOrNull() ?: 60
                    val connPerTorrentNum = maxConnPerTorrent.toIntOrNull() ?: 25

                    val updated = currentSettings.copy(
                        downloadDirectory = downloadDir,
                        stopSeedingOnComplete = stopSeeding,
                        autoRemoveOnComplete = autoRemove,
                        enableSequentialVideo = sequentialVideo,
                        listenPort = portNum.coerceIn(1, 65535),
                        maxConnections = connNum.coerceIn(1, 10000),
                        maxConnectionsPerTorrent = connPerTorrentNum.coerceIn(1, 5000),
                        maxDownloadSpeedKbps = dlNum.coerceAtLeast(0),
                        maxUploadSpeedKbps = ulNum.coerceAtLeast(0),
                        dhtBootstrapNodes = dhtNodes,
                        enableDht = enableDht,
                        enableLsd = enableLsd,
                        onlyOnWifi = onlyWifi
                    )
                    onSave(updated)
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = DarkBg)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
