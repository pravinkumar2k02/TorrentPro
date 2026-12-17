package com.torrentpro.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.torrentpro.app.TorrentApplication
import com.torrentpro.app.data.engine.StorageHelper
import com.torrentpro.app.data.engine.TorrentEngine
import com.torrentpro.app.data.model.AppSettings
import com.torrentpro.app.data.model.ThemeMode
import com.torrentpro.app.data.model.TorrentItem
import com.torrentpro.app.service.showCompletionNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class TorrentRepository private constructor(private val context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val torrentFileDir = File(context.filesDir, "torrents")
    val engine: TorrentEngine = TorrentEngine(context)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private var lastSavedActive: String? = null

    /** The app died last time: downloads come back paused, and nothing is handed to the engine yet. */
    val startedSafely: Boolean = (context as? TorrentApplication)?.startupGuard?.safeStart == true

    init {
        engine.updateSettings(_settings.value)

        engine.onTorrentFinishedListener = { finishedItem ->
            saveCompletedTorrent(finishedItem)
            removeActiveTorrent(finishedItem.infoHash)
            if (_settings.value.autoRemoveOnComplete) torrentFile(finishedItem.infoHash).delete()
        }
        engine.onMetadataReceived = { infoHash, bytes -> saveTorrentFile(infoHash, bytes) }
        engine.onCompletionNotification = { showCompletionNotification(context, it) }

        loadSavedCompletedTorrents()
        loadSavedActiveTorrents()

        // Set after restoring, so a half-restored list is never written over the saved one
        engine.onActiveTorrentsChangedListener = { activeList ->
            saveActiveTorrents(activeList)
        }
    }

    private fun loadSettings(): AppSettings {
        val defaults = AppSettings(downloadDirectory = StorageHelper.getDefaultDownloadDir())
        val savedDir = prefs.getString(KEY_DOWNLOAD_DIR, defaults.downloadDirectory) ?: defaults.downloadDirectory

        return defaults.copy(
            downloadDirectory = StorageHelper.usableDirectory(savedDir),
            stopSeedingOnComplete = prefs.getBoolean(KEY_STOP_SEEDING, defaults.stopSeedingOnComplete),
            autoRemoveOnComplete = prefs.getBoolean(KEY_AUTO_REMOVE, defaults.autoRemoveOnComplete),
            enableSequentialVideo = prefs.getBoolean(KEY_SEQUENTIAL, defaults.enableSequentialVideo),
            listenPort = prefs.getInt(KEY_LISTEN_PORT, defaults.listenPort),
            maxConnections = prefs.getInt(KEY_MAX_CONN, defaults.maxConnections),
            maxConnectionsPerTorrent = prefs.getInt(KEY_MAX_CONN_PER_TORRENT, defaults.maxConnectionsPerTorrent),
            maxDownloadSpeedKbps = prefs.getInt(KEY_MAX_DL_SPEED, defaults.maxDownloadSpeedKbps),
            maxUploadSpeedKbps = prefs.getInt(KEY_MAX_UL_SPEED, defaults.maxUploadSpeedKbps),
            dhtBootstrapNodes = prefs.getString(KEY_DHT_NODES, defaults.dhtBootstrapNodes) ?: defaults.dhtBootstrapNodes,
            enableDht = prefs.getBoolean(KEY_ENABLE_DHT, defaults.enableDht),
            enableLsd = prefs.getBoolean(KEY_ENABLE_LSD, defaults.enableLsd),
            themeMode = ThemeMode.entries.firstOrNull { it.name == prefs.getString(KEY_THEME, null) } ?: defaults.themeMode
        )
    }

    fun updateSettings(newSettings: AppSettings) {
        val old = _settings.value
        _settings.value = newSettings
        if (newSettings.copy(themeMode = old.themeMode) != old) engine.updateSettings(newSettings)

        prefs.edit().apply {
            putString(KEY_DOWNLOAD_DIR, newSettings.downloadDirectory)
            putBoolean(KEY_STOP_SEEDING, newSettings.stopSeedingOnComplete)
            putBoolean(KEY_AUTO_REMOVE, newSettings.autoRemoveOnComplete)
            putBoolean(KEY_SEQUENTIAL, newSettings.enableSequentialVideo)
            putInt(KEY_LISTEN_PORT, newSettings.listenPort)
            putInt(KEY_MAX_CONN, newSettings.maxConnections)
            putInt(KEY_MAX_CONN_PER_TORRENT, newSettings.maxConnectionsPerTorrent)
            putInt(KEY_MAX_DL_SPEED, newSettings.maxDownloadSpeedKbps)
            putInt(KEY_MAX_UL_SPEED, newSettings.maxUploadSpeedKbps)
            putString(KEY_DHT_NODES, newSettings.dhtBootstrapNodes)
            putBoolean(KEY_ENABLE_DHT, newSettings.enableDht)
            putBoolean(KEY_ENABLE_LSD, newSettings.enableLsd)
            putString(KEY_THEME, newSettings.themeMode.name)
            apply()
        }
    }

    /** Returns false when the link could not be added. */
    fun addMagnet(magnetUri: String, destinationPath: String): Boolean =
        engine.downloadMagnet(magnetUri, destinationPath) != null

    /** Returns false when the bytes are not a usable .torrent file. */
    fun addTorrentFile(bytes: ByteArray, destinationPath: String): Boolean {
        val infoHash = engine.downloadTorrentFile(bytes, destinationPath) ?: return false
        // Kept so the download can be picked up again after the app restarts
        saveTorrentFile(infoHash, bytes)
        return true
    }

    fun removeTorrent(infoHash: String, deleteFiles: Boolean) {
        engine.removeTorrent(infoHash, deleteFiles)
        torrentFile(infoHash).delete()
    }

    private fun torrentFile(infoHash: String) = File(torrentFileDir, "$infoHash.torrent")

    private fun saveTorrentFile(infoHash: String, bytes: ByteArray) {
        try {
            torrentFileDir.mkdirs()
            torrentFile(infoHash).writeBytes(bytes)
        } catch (e: Exception) {
            Log.w(TAG, "Could not keep the torrent file: ${e.message}")
        }
    }

    private fun saveCompletedTorrent(item: TorrentItem) {
        try {
            val array = JSONArray(prefs.getString(KEY_COMPLETED_LIST, "[]") ?: "[]")

            for (i in 0 until array.length()) {
                if (array.getJSONObject(i).optString("infoHash") == item.infoHash) return
            }

            val obj = JSONObject().apply {
                put("id", item.id)
                put("infoHash", item.infoHash)
                put("name", item.name)
                put("totalBytes", item.totalBytes)
                put("downloadedBytes", item.totalBytes)
                put("savePath", item.savePath)
                put("displayDestination", item.displayDestination)
                put("isVideo", item.isVideo)
                put("videoFilePath", item.videoFilePath ?: "")
                put("completedTime", item.completedTime ?: System.currentTimeMillis())
            }
            // Newest first
            val updated = JSONArray().put(obj)
            for (i in 0 until array.length()) updated.put(array.getJSONObject(i))
            prefs.edit().putString(KEY_COMPLETED_LIST, updated.toString()).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Could not save the completed list: ${e.message}")
        }
    }

    private fun loadSavedCompletedTorrents() {
        try {
            val array = JSONArray(prefs.getString(KEY_COMPLETED_LIST, "[]") ?: "[]")
            val list = mutableListOf<TorrentItem>()

            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val sPath = obj.optString("savePath")
                val name = obj.getString("name")
                val missing = !File(sPath, name).exists()

                list.add(
                    TorrentItem(
                        id = obj.getString("id"),
                        infoHash = obj.getString("infoHash"),
                        name = name,
                        totalBytes = obj.optLong("totalBytes"),
                        downloadedBytes = obj.optLong("downloadedBytes"),
                        progress = 1.0f,
                        isFinished = true,
                        isPaused = true,
                        savePath = sPath,
                        displayDestination = StorageHelper.getHumanReadablePath(sPath),
                        isVideo = obj.optBoolean("isVideo"),
                        videoFilePath = obj.optString("videoFilePath").ifEmpty { null },
                        stateString = if (missing) "File moved or deleted" else "Completed",
                        fileMissing = missing,
                        completedTime = obj.optLong("completedTime")
                    )
                )
            }

            engine.restoreCompleted(list)
        } catch (e: Exception) {
            Log.w(TAG, "Could not load the completed list: ${e.message}")
        }
    }

    fun removeCompletedTorrent(infoHash: String, deleteFiles: Boolean = false) {
        try {
            val array = JSONArray(prefs.getString(KEY_COMPLETED_LIST, "[]") ?: "[]")
            val newArray = JSONArray()

            var itemToDelete: JSONObject? = null
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                if (obj.optString("infoHash") == infoHash) {
                    itemToDelete = obj
                } else {
                    newArray.put(obj)
                }
            }

            prefs.edit().putString(KEY_COMPLETED_LIST, newArray.toString()).apply()
            engine.removeCompleted(infoHash)

            if (deleteFiles && itemToDelete != null) {
                StorageHelper.deleteInside(
                    itemToDelete.optString("savePath"),
                    itemToDelete.optString("name")
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not remove a completed entry: ${e.message}")
        }
    }

    private fun saveActiveTorrents(list: List<TorrentItem>) {
        try {
            val array = JSONArray()
            for (item in list) {
                if (item.isFinished) continue
                val obj = JSONObject().apply {
                    put("infoHash", item.infoHash)
                    put("name", item.name)
                    put("savePath", item.savePath)
                    put("isSequential", item.isSequential)
                    put("magnetUri", item.magnetUri ?: "")
                    put("isVideo", item.isVideo)
                    put("videoFilePath", item.videoFilePath ?: "")
                    put("totalBytes", item.totalBytes)
                    put("addedTime", item.addedTime)
                    put("isPaused", item.isPaused)
                    // Progress is only kept for paused items; saving it live would write every second
                    if (item.isPaused) {
                        put("progress", item.progress.toDouble())
                        put("downloadedBytes", item.downloadedBytes)
                    }
                }
                array.put(obj)
            }
            // Called every second; many queued writes can stall the UI thread, so skip no-ops
            val json = array.toString()
            if (json != lastSavedActive) {
                lastSavedActive = json
                prefs.edit().putString(KEY_ACTIVE_TORRENTS, json).apply()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not save the download list: ${e.message}")
        }
    }

    private fun removeActiveTorrent(infoHash: String) {
        try {
            val array = JSONArray(prefs.getString(KEY_ACTIVE_TORRENTS, "[]") ?: "[]")
            val newArray = JSONArray()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                if (obj.optString("infoHash") != infoHash) {
                    newArray.put(obj)
                }
            }
            prefs.edit().putString(KEY_ACTIVE_TORRENTS, newArray.toString()).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Could not update the download list: ${e.message}")
        }
    }

    private fun loadSavedActiveTorrents() {
        val array = try {
            JSONArray(prefs.getString(KEY_ACTIVE_TORRENTS, "[]") ?: "[]")
        } catch (e: Exception) {
            Log.w(TAG, "Could not load the download list: ${e.message}")
            return
        }
        for (i in 0 until array.length()) {
            // One damaged entry must not stop the others coming back
            try {
                val obj = array.getJSONObject(i)
                val infoHash = obj.getString("infoHash").lowercase()
                val savePath = StorageHelper.usableDirectory(obj.optString("savePath"))
                val file = torrentFile(infoHash)
                val restoreOne = if (startedSafely) engine::restoreHeld else engine::restore
                restoreOne(
                    TorrentItem(
                        id = infoHash,
                        infoHash = infoHash,
                        name = obj.optString("name", "Torrent"),
                        savePath = savePath,
                        displayDestination = StorageHelper.getHumanReadablePath(savePath),
                        isSequential = obj.optBoolean("isSequential", true),
                        magnetUri = obj.optString("magnetUri").ifBlank { null },
                        isVideo = obj.optBoolean("isVideo"),
                        videoFilePath = obj.optString("videoFilePath").ifBlank { null },
                        totalBytes = obj.optLong("totalBytes"),
                        addedTime = obj.optLong("addedTime", System.currentTimeMillis()),
                        isPaused = obj.optBoolean("isPaused"),
                        progress = obj.optDouble("progress", 0.0).toFloat(),
                        downloadedBytes = obj.optLong("downloadedBytes")
                    ),
                    if (file.isFile) file.readBytes() else null
                )
            } catch (e: Exception) {
                Log.w(TAG, "Could not restore a download: ${e.message}")
            }
        }
    }

    companion object {
        private const val TAG = "TorrentRepository"
        private const val PREFS_NAME = "torrent_pro_prefs"
        private const val KEY_DOWNLOAD_DIR = "download_dir"
        private const val KEY_STOP_SEEDING = "stop_seeding"
        private const val KEY_AUTO_REMOVE = "auto_remove"
        private const val KEY_SEQUENTIAL = "sequential"
        private const val KEY_LISTEN_PORT = "listen_port"
        private const val KEY_MAX_CONN = "max_connections"
        private const val KEY_MAX_CONN_PER_TORRENT = "max_conn_per_torrent"
        private const val KEY_MAX_DL_SPEED = "max_dl_speed"
        private const val KEY_MAX_UL_SPEED = "max_ul_speed"
        private const val KEY_DHT_NODES = "dht_nodes"
        private const val KEY_ENABLE_DHT = "enable_dht"
        private const val KEY_ENABLE_LSD = "enable_lsd"
        private const val KEY_THEME = "theme"
        private const val KEY_COMPLETED_LIST = "completed_list"
        private const val KEY_ACTIVE_TORRENTS = "active_torrents"

        @Volatile
        private var INSTANCE: TorrentRepository? = null

        fun getInstance(context: Context): TorrentRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TorrentRepository(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
