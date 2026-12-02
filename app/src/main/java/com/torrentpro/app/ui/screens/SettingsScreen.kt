package com.torrentpro.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.torrentpro.app.BuildConfig
import com.torrentpro.app.data.engine.StorageHelper
import com.torrentpro.app.data.model.AppSettings
import com.torrentpro.app.data.model.ThemeMode
import com.torrentpro.app.ui.components.ScreenTopBar
import com.torrentpro.app.ui.components.cardRowColors
import com.torrentpro.app.ui.components.rememberDownloadFolderPicker
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onChange: (AppSettings) -> Unit,
    networkSummary: ((String) -> Unit) -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val chooseFolder = rememberDownloadFolderPicker { onChange(settings.copy(downloadDirectory = it)) }

    var status by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            networkSummary { status = it }
            delay(3000)
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            ScreenTopBar(title = "Settings", scrollBehavior = scrollBehavior)
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // A readable width, centred, on tablets and in landscape
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .padding(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
            ) {
                SectionTitle("Appearance")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        ToggleButton(
                            checked = settings.themeMode == mode,
                            onCheckedChange = { onChange(settings.copy(themeMode = mode)) }
                        ) {
                            Text(
                                when (mode) {
                                    ThemeMode.SYSTEM -> "System"
                                    ThemeMode.LIGHT -> "Light"
                                    ThemeMode.DARK -> "Dark"
                                }
                            )
                        }
                    }
                }

                SectionTitle("Downloads")
                SegmentedListItem(
                    onClick = chooseFolder,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 4),
                    colors = cardRowColors(),
                    leadingContent = { Icon(Icons.Rounded.Folder, contentDescription = null) },
                    supportingContent = { Text(StorageHelper.getHumanReadablePath(settings.downloadDirectory)) }
                ) { Text("Download folder") }
                SwitchRow(
                    index = 1, count = 4,
                    title = "Stop seeding when done",
                    description = "Stops uploading finished downloads, saving data and battery",
                    checked = settings.stopSeedingOnComplete,
                    onChange = { onChange(settings.copy(stopSeedingOnComplete = it)) }
                )
                SwitchRow(
                    index = 2, count = 4,
                    title = "Move finished to Completed",
                    description = "Takes finished downloads off the Downloads list",
                    checked = settings.autoRemoveOnComplete,
                    onChange = { onChange(settings.copy(autoRemoveOnComplete = it)) }
                )
                SwitchRow(
                    index = 3, count = 4,
                    title = "Download video in order",
                    description = "Lets you watch while it is still downloading",
                    checked = settings.enableSequentialVideo,
                    onChange = { onChange(settings.copy(enableSequentialVideo = it)) }
                )

                SectionTitle("Network")
                SwitchRow(
                    index = 0, count = 2,
                    title = "DHT",
                    description = "Finds peers without a tracker",
                    checked = settings.enableDht,
                    onChange = { onChange(settings.copy(enableDht = it)) }
                )
                SwitchRow(
                    index = 1, count = 2,
                    title = "Local peer discovery",
                    description = "Finds peers on the same network",
                    checked = settings.enableLsd,
                    onChange = { onChange(settings.copy(enableLsd = it)) }
                )
                NetworkFields(settings, onChange)
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )

                SectionTitle("About")
                Text(
                    "TorrentPro ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp)
    )
}

@Composable
private fun SwitchRow(
    index: Int,
    count: Int,
    title: String,
    description: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    // A plain row with a switch: the checkable row style fills every switched-on row with colour
    SegmentedListItem(
        onClick = { onChange(!checked) },
        modifier = Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = cardRowColors(),
        supportingContent = { Text(description) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) }
    ) { Text(title) }
}

/** Number and text settings, applied together so half-typed values never reach the engine. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkFields(settings: AppSettings, onChange: (AppSettings) -> Unit) {
    var maxDown by rememberSaveable(settings.maxDownloadSpeedKbps) { mutableStateOf(settings.maxDownloadSpeedKbps.toString()) }
    var maxUp by rememberSaveable(settings.maxUploadSpeedKbps) { mutableStateOf(settings.maxUploadSpeedKbps.toString()) }
    var connections by rememberSaveable(settings.maxConnections) { mutableStateOf(settings.maxConnections.toString()) }
    var perTorrent by rememberSaveable(settings.maxConnectionsPerTorrent) { mutableStateOf(settings.maxConnectionsPerTorrent.toString()) }
    var port by rememberSaveable(settings.listenPort) { mutableStateOf(settings.listenPort.toString()) }
    var nodes by rememberSaveable(settings.dhtBootstrapNodes) { mutableStateOf(settings.dhtBootstrapNodes) }

    val edited = settings.copy(
        maxDownloadSpeedKbps = maxDown.toIntOrNull()?.coerceIn(0, 1_000_000) ?: settings.maxDownloadSpeedKbps,
        maxUploadSpeedKbps = maxUp.toIntOrNull()?.coerceIn(0, 1_000_000) ?: settings.maxUploadSpeedKbps,
        maxConnections = connections.toIntOrNull()?.coerceIn(1, 10_000) ?: settings.maxConnections,
        maxConnectionsPerTorrent = perTorrent.toIntOrNull()?.coerceIn(2, 5_000) ?: settings.maxConnectionsPerTorrent,
        listenPort = port.toIntOrNull()?.coerceIn(1, 65_535) ?: settings.listenPort,
        dhtBootstrapNodes = nodes.trim()
    )

    // Two fields side by side where there is room, one per line where there is not
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        maxItemsInEachRow = 2
    ) {
        val field = Modifier
            .weight(1f)
            .widthIn(min = 160.dp)
        NumberField("Download limit (KB/s)", maxDown, "0 = no limit", field) { maxDown = it }
        NumberField("Upload limit (KB/s)", maxUp, "0 = no limit", field) { maxUp = it }
        NumberField("Connections", connections, null, field) { connections = it }
        NumberField("Per download", perTorrent, null, field) { perTorrent = it }
        NumberField("Listening port", port, null, field) { port = it }
    }
    OutlinedTextField(
        value = nodes,
        onValueChange = { nodes = it },
        label = { Text("DHT bootstrap nodes") },
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        shape = MaterialTheme.shapes.large,
        maxLines = 3
    )
    Button(
        onClick = { onChange(edited) },
        enabled = edited != settings,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.padding(top = 8.dp)
    ) { Text("Apply") }
}

@Composable
private fun NumberField(
    label: String,
    value: String,
    hint: String?,
    modifier: Modifier,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onValueChange(text.filter { it.isDigit() }.take(7)) },
        label = { Text(label, maxLines = 1) },
        supportingText = hint?.let { { Text(it) } },
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
    )
}
