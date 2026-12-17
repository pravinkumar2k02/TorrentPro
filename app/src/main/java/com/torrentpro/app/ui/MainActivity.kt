package com.torrentpro.app.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.torrentpro.app.TorrentApplication
import com.torrentpro.app.data.engine.StorageHelper
import com.torrentpro.app.data.model.TorrentItem
import com.torrentpro.app.ui.player.VideoPlayerActivity
import com.torrentpro.app.ui.screens.AddDownloadSheet
import com.torrentpro.app.ui.screens.CompletedScreen
import com.torrentpro.app.ui.screens.DownloadActions
import com.torrentpro.app.ui.screens.DownloadsScreen
import com.torrentpro.app.ui.screens.INVALID_MAGNET
import com.torrentpro.app.ui.screens.INVALID_TORRENT
import com.torrentpro.app.ui.screens.SettingsScreen
import com.torrentpro.app.ui.theme.TorrentProTheme
import com.torrentpro.app.ui.theme.isDarkTheme
import java.io.File

private enum class Destination(val label: String, val icon: ImageVector) {
    DOWNLOADS("Downloads", Icons.Rounded.Download),
    COMPLETED("Completed", Icons.Rounded.CheckCircle),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {

    private val viewModel: TorrentViewModel by viewModels()
    private var lastStreamLaunchTime = 0L

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestMissingPermissions()
        // When the screen is merely recreated, the launching link has already been handled
        if (savedInstanceState == null) handleIncomingIntent(intent)
        viewModel.keepRunningDownloadsAlive()

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val dark = isDarkTheme(settings.themeMode)
            // Keeps the status and navigation bar icons readable when the theme is overridden
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark }
                )
                onDispose {}
            }
            val notice by viewModel.recoveryNotice.collectAsStateWithLifecycle()
            TorrentProTheme(settings.themeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppRoot(viewModel, onOpenVideoPlayer = ::openPlayer)
                }
                notice?.let { RecoveryDialog(it, onDismiss = viewModel::dismissRecoveryNotice) }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // The user left the app on their own, so this run did not die while starting up
        (application as TorrentApplication).startupGuard.onStartedWell()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun openPlayer(url: String, title: String, infoHash: String) {
        val now = System.currentTimeMillis()
        // Rapid taps would otherwise open several players
        if (now - lastStreamLaunchTime < 1000) return
        lastStreamLaunchTime = now
        startActivity(
            Intent(this, VideoPlayerActivity::class.java)
                .putExtra(VideoPlayerActivity.EXTRA_VIDEO_URL, url)
                .putExtra(VideoPlayerActivity.EXTRA_VIDEO_TITLE, title)
                .putExtra(VideoPlayerActivity.EXTRA_INFO_HASH, infoHash)
        )
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "magnet") {
            val added = viewModel.addMagnet(data.toString())
            toast(if (added) "Magnet link added" else INVALID_MAGNET)
        } else if (data.scheme == "content" || data.scheme == "file") {
            try {
                contentResolver.openInputStream(data)?.use { stream ->
                    val bytes = StorageHelper.readTorrentFile(stream)
                    val added = bytes != null && viewModel.addTorrentFile(bytes)
                    toast(if (added) "Torrent added" else INVALID_TORRENT)
                }
            } catch (e: Exception) {
                toast("Could not read that torrent: ${e.message}")
            }
        }
    }

    private fun requestMissingPermissions() {
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
            // Android 10 and older need this to write to the Download folder
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (wanted.isNotEmpty()) permissionRequest.launch(wanted.toTypedArray())
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private companion object {
        // The same translucent bars Android uses behind three-button navigation
        val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}

@Composable
private fun AppRoot(
    viewModel: TorrentViewModel,
    onOpenVideoPlayer: (url: String, title: String, infoHash: String) -> Unit
) {
    var destination by rememberSaveable { mutableStateOf(Destination.DOWNLOADS) }
    var showAdd by rememberSaveable { mutableStateOf(false) }
    val torrents by viewModel.torrents.collectAsStateWithLifecycle()

    BackHandler(enabled = destination != Destination.DOWNLOADS) { destination = Destination.DOWNLOADS }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // A side rail on tablets and in landscape, a bottom bar on phones held upright
        val useRail = maxWidth >= 600.dp
        Row(modifier = Modifier.fillMaxSize()) {
            if (useRail) {
                WideNavigationRail(
                    windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
                ) {
                    Destination.entries.forEach { item ->
                        WideNavigationRailItem(
                            selected = destination == item,
                            onClick = { destination = item },
                            icon = { DestinationIcon(item, torrents.size) },
                            label = { Text(item.label) },
                            railExpanded = false
                        )
                    }
                }
            }
            Scaffold(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        // The rail already keeps clear of a cutout on that side
                        if (useRail) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                        else Modifier
                    ),
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    if (!useRail) {
                        ShortNavigationBar {
                            Destination.entries.forEach { item ->
                                ShortNavigationBarItem(
                                    selected = destination == item,
                                    onClick = { destination = item },
                                    icon = { DestinationIcon(item, torrents.size) },
                                    label = { Text(item.label) }
                                )
                            }
                        }
                    }
                }
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        // Keeps content clear of a camera cutout in landscape
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                ) {
                    DestinationContent(destination, viewModel, onAdd = { showAdd = true }, onOpenVideoPlayer)
                }
            }
        }
    }

    if (showAdd) {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        val context = LocalContext.current
        AddDownloadSheet(
            defaultDir = settings.downloadDirectory,
            onDismiss = { showAdd = false },
            onAddMagnet = { magnet, directory ->
                if (!viewModel.addMagnet(magnet, directory)) {
                    Toast.makeText(context, INVALID_MAGNET, Toast.LENGTH_SHORT).show()
                } else {
                    destination = Destination.DOWNLOADS
                }
                showAdd = false
            },
            onAddTorrentFile = { bytes, directory ->
                if (!viewModel.addTorrentFile(bytes, directory)) {
                    Toast.makeText(context, INVALID_TORRENT, Toast.LENGTH_SHORT).show()
                } else {
                    destination = Destination.DOWNLOADS
                }
                showAdd = false
            }
        )
    }
}

@Composable
private fun RecoveryDialog(notice: RecoveryNotice, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("TorrentPro closed unexpectedly") },
        text = {
            Text(
                "Your downloads were put on pause so the app could open. Nothing was deleted. " +
                    "Tap Resume on a download when you want it to carry on. If the app closes again " +
                    "while you stream one video, remove that download and add it again."
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        dismissButton = notice.details?.let { details ->
            {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(ClipData.newPlainText("TorrentPro error details", details))
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy error details") }
            }
        }
    )
}

@Composable
private fun DestinationIcon(destination: Destination, downloadCount: Int) {
    if (destination == Destination.DOWNLOADS && downloadCount > 0) {
        BadgedBox(badge = { Badge { Text("$downloadCount") } }) {
            Icon(destination.icon, contentDescription = null)
        }
    } else {
        Icon(destination.icon, contentDescription = null)
    }
}

@Composable
private fun DestinationContent(
    destination: Destination,
    viewModel: TorrentViewModel,
    onAdd: () -> Unit,
    onOpenVideoPlayer: (url: String, title: String, infoHash: String) -> Unit
) {
    val context = LocalContext.current
    when (destination) {
        Destination.DOWNLOADS -> {
            val torrents by viewModel.torrents.collectAsStateWithLifecycle()
            val down by viewModel.totalDownloadSpeed.collectAsStateWithLifecycle()
            val up by viewModel.totalUploadSpeed.collectAsStateWithLifecycle()
            val active by viewModel.activeCount.collectAsStateWithLifecycle()
            DownloadsScreen(
                torrents = torrents,
                downloadSpeed = down,
                uploadSpeed = up,
                activeCount = active,
                onPauseAll = viewModel::pauseAll,
                onResumeAll = viewModel::resumeAll,
                onAdd = onAdd,
                actions = DownloadActions(
                    pause = { viewModel.pauseTorrent(it.infoHash) },
                    resume = { viewModel.resumeTorrent(it.infoHash) },
                    remove = { item, deleteFiles -> viewModel.removeTorrent(item.infoHash, deleteFiles) },
                    play = { item ->
                        val videoPath = item.videoFilePath
                            ?: File(item.savePath, item.name).takeIf { it.exists() }?.absolutePath
                        if (viewModel.isHeld(item.infoHash)) {
                            // Only listed after a crash: streaming it now would read blank data
                            viewModel.resumeTorrent(item.infoHash)
                            Toast.makeText(
                                context, "Resuming this download first. Tap Stream again in a moment.", Toast.LENGTH_LONG
                            ).show()
                        } else if (videoPath == null) {
                            Toast.makeText(context, "The video is not ready yet", Toast.LENGTH_SHORT).show()
                        } else {
                            onOpenVideoPlayer(viewModel.getStreamUrl(videoPath), item.name, item.infoHash)
                        }
                    }
                )
            )
        }

        Destination.COMPLETED -> {
            val completed by viewModel.completedTorrents.collectAsStateWithLifecycle()
            CompletedScreen(
                items = completed,
                onPlay = { item: TorrentItem ->
                    val path = item.videoFilePath ?: File(item.savePath, item.name).absolutePath
                    onOpenVideoPlayer(path, item.name, item.infoHash)
                },
                onRemove = { item, deleteFiles -> viewModel.removeCompletedTorrent(item.infoHash, deleteFiles) }
            )
        }

        Destination.SETTINGS -> {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            SettingsScreen(
                settings = settings,
                onChange = viewModel::updateSettings,
                networkSummary = viewModel::networkSummary
            )
        }
    }
}
