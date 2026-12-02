package com.torrentpro.app.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.torrentpro.app.data.engine.StorageHelper
import com.torrentpro.app.ui.components.rememberDownloadFolderPicker

const val INVALID_MAGNET = "Could not add that magnet link"
const val INVALID_TORRENT = "That is not a valid .torrent file"

@Composable
fun AddDownloadSheet(
    defaultDir: String,
    onDismiss: () -> Unit,
    onAddMagnet: (magnet: String, directory: String) -> Unit,
    onAddTorrentFile: (bytes: ByteArray, directory: String) -> Unit
) {
    val context = LocalContext.current
    var magnet by rememberSaveable { mutableStateOf("") }
    // Where this download goes, without changing the default folder
    var directory by rememberSaveable { mutableStateOf(defaultDir) }
    val chooseFolder = rememberDownloadFolderPicker { directory = it }

    fun tell(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    val torrentFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { StorageHelper.readTorrentFile(it) }
            if (bytes != null) onAddTorrentFile(bytes, directory) else tell(INVALID_TORRENT)
        } catch (e: Exception) {
            tell("Could not open that file: ${e.message}")
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Add download", style = MaterialTheme.typography.headlineSmall)

            OutlinedTextField(
                value = magnet,
                onValueChange = { magnet = it },
                label = { Text("Magnet link") },
                placeholder = { Text("magnet:?xt=…") },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                maxLines = 3,
                trailingIcon = {
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.trim()
                        if (text != null && text.startsWith("magnet:")) magnet = text else tell("No magnet link on the clipboard")
                    }) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste")
                    }
                }
            )

            Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.large) {
                Row(
                    modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Folder, contentDescription = null)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Save to", style = MaterialTheme.typography.labelMedium)
                        Text(
                            StorageHelper.getHumanReadablePath(directory),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = chooseFolder) { Text("Change") }
                }
            }

            Button(
                onClick = { onAddMagnet(magnet.trim(), directory) },
                enabled = magnet.trim().startsWith("magnet:"),
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth()
            ) {
                ButtonIcon(Icons.Rounded.Download)
                Text("Start download")
            }

            OutlinedButton(
                onClick = { torrentFilePicker.launch(arrayOf("*/*")) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth()
            ) {
                ButtonIcon(Icons.Rounded.FileOpen)
                Text("Open a .torrent file")
            }
        }
    }
}
