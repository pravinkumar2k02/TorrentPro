package com.torrentpro.app.data.engine

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

object StorageHelper {
    private const val TAG = "StorageHelper"

    fun getDefaultDownloadDir(): String {
        val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = File(publicDownloads, "TorrentPro")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir.absolutePath
    }

    fun getHumanReadablePath(path: String): String {
        if (path.isBlank()) return "Not selected"
        val internalPrefix = Environment.getExternalStorageDirectory().absolutePath
        return when {
            path.startsWith(internalPrefix) -> {
                val rel = path.removePrefix(internalPrefix).trim('/')
                if (rel.isEmpty()) "Internal storage" else "Internal storage › " + rel.replace("/", " › ")
            }
            path.startsWith("/storage/") -> "SD card › " + path.removePrefix("/storage/").substringAfter('/', "").replace("/", " › ")
            else -> path.trim('/').replace("/", " › ")
        }
    }

    /** The real path of a folder chosen in the folder picker, or null if it has none. */
    fun resolveTreeUri(uri: Uri): String? = try {
        FolderPaths.fromTree(
            uri.authority,
            DocumentsContract.getTreeDocumentId(uri),
            Environment.getExternalStorageDirectory().absolutePath,
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
        )
    } catch (e: Exception) {
        Log.w(TAG, "Could not read the chosen folder: ${e.message}")
        null
    }

    /**
     * A usable download folder for a saved setting. Version 1 saved `content://` addresses,
     * which downloads could never be written to; those are converted, or replaced.
     */
    fun usableDirectory(saved: String): String = when {
        saved.isBlank() -> getDefaultDownloadDir()
        saved.startsWith("content://") -> resolveTreeUri(Uri.parse(saved))?.takeIf { canWriteTo(it) }
            ?: getDefaultDownloadDir()
        else -> saved
    }

    /** Tries a real write, because permission checks alone do not tell whether one will work. */
    fun canWriteTo(path: String): Boolean = try {
        val dir = File(path)
        (dir.isDirectory || dir.mkdirs()) && File.createTempFile(".torrentpro", null, dir).delete()
    } catch (e: Exception) {
        false
    }

    /** True when granting "All files access" could make more folders writable. */
    fun canAskForAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()

    fun getSharableUri(context: Context, file: File): Uri {
        return try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (e: Exception) {
            Log.e(TAG, "FileProvider error: ${e.message}, falling back to Uri.fromFile")
            Uri.fromFile(file)
        }
    }

    private const val MAX_TORRENT_FILE_BYTES = 20 * 1024 * 1024

    /**
     * Reads a .torrent file. Returns null when the input is too large to be one, so that
     * picking a movie by mistake cannot exhaust memory and crash the app.
     */
    fun readTorrentFile(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) return out.toByteArray()
            if (out.size() + read > MAX_TORRENT_FILE_BYTES) return null
            out.write(buffer, 0, read)
        }
    }

    /**
     * Deletes a torrent's data only when it sits inside [saveDir]. A blank or ".." torrent
     * name would otherwise delete the whole download folder, or its parent.
     */
    fun deleteInside(saveDir: String, name: String) {
        try {
            val root = File(saveDir)
            if (saveDir.isBlank() || !root.isAbsolute) return
            val rootPath = root.canonicalPath + File.separator
            val target = File(root, name).canonicalFile
            if (target.path.startsWith(rootPath) && target.exists()) {
                target.deleteRecursively()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not delete torrent data: ${e.message}")
        }
    }

    fun checkFileExists(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return try {
            val f = File(path)
            f.exists() && f.length() > 0
        } catch (_: Exception) {
            false
        }
    }
}
