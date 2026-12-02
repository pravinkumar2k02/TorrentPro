package com.torrentpro.app.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.torrentpro.app.data.engine.StorageHelper

/**
 * Returns a function that opens the folder picker and reports a folder that downloads can
 * really be written to, asking for "All files access" when Android requires it.
 */
// The settings screen is only opened when canAskForAllFilesAccess() says Android 11 or newer
@SuppressLint("InlinedApi")
@Composable
fun rememberDownloadFolderPicker(onPicked: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val currentOnPicked by rememberUpdatedState(onPicked)
    var askFor by rememberSaveable { mutableStateOf<String?>(null) }
    var waitingFor by rememberSaveable { mutableStateOf<String?>(null) }

    fun tell(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    val accessSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        waitingFor?.let { path ->
            if (StorageHelper.canWriteTo(path)) currentOnPicked(path) else tell("TorrentPro still cannot save to that folder")
        }
        waitingFor = null
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val path = StorageHelper.resolveTreeUri(uri)
        when {
            path == null -> tell("Choose a folder on internal storage or an SD card")
            StorageHelper.canWriteTo(path) -> currentOnPicked(path)
            StorageHelper.canAskForAllFilesAccess() -> askFor = path
            else -> tell("TorrentPro cannot save to that folder")
        }
    }

    askFor?.let { path ->
        AlertDialog(
            onDismissRequest = { askFor = null },
            title = { Text("Allow access to this folder?") },
            text = {
                Text(
                    "Android only lets TorrentPro save to ${StorageHelper.getHumanReadablePath(path)} " +
                        "after you turn on \"All files access\" for it."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askFor = null
                    waitingFor = path
                    try {
                        accessSettings.launch(
                            Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    } catch (e: Exception) {
                        accessSettings.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                }) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = { askFor = null }) { Text("Cancel") } }
        )
    }

    return { picker.launch(null) }
}
