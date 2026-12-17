package com.torrentpro.app.data.engine

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import com.torrentpro.app.data.model.AppSettings
import com.torrentpro.app.data.model.TorrentItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.TorrentFinishedAlert
import org.libtorrent4j.swig.add_torrent_params
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.session_handle
import org.libtorrent4j.swig.torrent_flags_t
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class TorrentEngine(context: Context) {

    private val sessionManager = SessionManager()
    val streamServer = LocalStreamServer(8828, UrlSigner.forApp(context)) { streamSourceFor(it) }
    private val backgroundExecutor = Executors.newSingleThreadExecutor()

    private val _torrents = MutableStateFlow<List<TorrentItem>>(emptyList())
    val torrents: StateFlow<List<TorrentItem>> = _torrents.asStateFlow()

    private val _completedTorrents = MutableStateFlow<List<TorrentItem>>(emptyList())
    val completedTorrents: StateFlow<List<TorrentItem>> = _completedTorrents.asStateFlow()

    private val torrentItemMap = ConcurrentHashMap<String, TorrentItem>()

    // Downloads listed after the app died, which libtorrent has not been given yet. Resuming one
    // hands it over, so whatever went wrong with it cannot stop the app from opening.
    private val held = ConcurrentHashMap<String, Pair<TorrentItem, ByteArray?>>()

    // The UI, the libtorrent alert thread, the status loop and the stream server all touch
    // torrent handles. Everything that reads or changes a handle or the lists holds this lock,
    // so a torrent cannot be removed while another thread is still using its native handle.
    private val lock = Any()

    // libtorrent calls block until its network thread answers, so poll away from the UI thread.
    private val statusThread = HandlerThread("torrent-status").apply { start() }
    private val statusHandler = Handler(statusThread.looper)

    private var appSettings = AppSettings(
        downloadDirectory = StorageHelper.getDefaultDownloadDir()
    )

    private var alertListener: AlertListener? = null

    private val loopRunnable = object : Runnable {
        override fun run() {
            try {
                updateTorrentStatuses()
            } catch (e: Throwable) {
                // Also errors: one bad status read must not end the loop, or kill the app
                Log.e(TAG, "Status update failed", e)
            }
            statusHandler.postDelayed(this, 1000)
        }
    }

    var onTorrentFinishedListener: ((TorrentItem) -> Unit)? = null
    var onCompletionNotification: ((TorrentItem) -> Unit)? = null
    var onActiveTorrentsChangedListener: ((List<TorrentItem>) -> Unit)? = null

    /** Called with the .torrent data of a magnet link once peers have supplied it. */
    var onMetadataReceived: ((infoHash: String, torrentFile: ByteArray) -> Unit)? = null

    fun updateSettings(newSettings: AppSettings) = synchronized(lock) {
        this.appSettings = newSettings
        applySettingsPack()
        if (sessionManager.isRunning) {
            torrentItemMap.keys.toList().forEach { hash -> safeFindHandle(hash)?.let { applyLimits(it) } }
        }
    }

    fun start(): Unit = synchronized(lock) {
        if (sessionManager.isRunning) return

        val params = SessionParams()
        // Plain file reads and writes instead of memory-mapped files. A mapped file that shrinks or
        // fails to write on phone storage ends the whole app with a native crash (SIGBUS), and the
        // video player reads the same file while it downloads.
        params.setPosixDiskIO()
        val settings = params.settings

        // Apply connection and thermal optimization settings
        settings.connectionsLimit(appSettings.maxConnections)
        settings.activeDownloads(4)
        settings.activeSeeds(if (appSettings.stopSeedingOnComplete) 0 else 2)
        settings.activeLimit(8)
        settings.setEnableDht(appSettings.enableDht)
        settings.setEnableLsd(appSettings.enableLsd)
        settings.listenInterfaces("0.0.0.0:${appSettings.listenPort}")

        if (appSettings.maxDownloadSpeedKbps > 0) {
            settings.downloadRateLimit(appSettings.maxDownloadSpeedKbps * 1024)
        }
        if (appSettings.maxUploadSpeedKbps > 0) {
            settings.uploadRateLimit(appSettings.maxUploadSpeedKbps * 1024)
        }

        settings.setDhtBootstrapNodes(appSettings.dhtBootstrapNodes)

        alertListener?.let { sessionManager.removeListener(it) }
        val listener = object : AlertListener {
            override fun types(): IntArray? = null

            override fun alert(alert: Alert<*>) {
                try {
                    when (alert.type()) {
                        AlertType.ADD_TORRENT -> {
                            val handle = (alert as AddTorrentAlert).handle()
                            if (handle.isValid) handleAdded(handle.infoHash().toHex())
                        }
                        AlertType.TORRENT_FINISHED -> {
                            val handle = (alert as TorrentFinishedAlert).handle()
                            if (handle.isValid) handleTorrentFinished(handle.infoHash().toHex())
                        }
                        AlertType.METADATA_RECEIVED -> {
                            handleMetadataReceived((alert as MetadataReceivedAlert).handle())
                        }
                        else -> {}
                    }
                } catch (e: Throwable) {
                    Log.e(TAG, "Alert handling failed", e)
                }
            }
        }
        alertListener = listener
        sessionManager.addListener(listener)

        sessionManager.start(params)
        streamServer.start()
        statusHandler.post(loopRunnable)
        Log.i(TAG, "TorrentEngine started on port ${appSettings.listenPort}")
    }

    private fun applySettingsPack() {
        if (!sessionManager.isRunning) return
        val pack = SettingsPack()
        pack.connectionsLimit(appSettings.maxConnections)
        pack.listenInterfaces("0.0.0.0:${appSettings.listenPort}")
        // 0 means unlimited, and has to be sent to lift an earlier limit
        pack.downloadRateLimit(appSettings.maxDownloadSpeedKbps.coerceAtLeast(0) * 1024)
        pack.uploadRateLimit(appSettings.maxUploadSpeedKbps.coerceAtLeast(0) * 1024)
        pack.activeSeeds(if (appSettings.stopSeedingOnComplete) 0 else 2)
        pack.setEnableDht(appSettings.enableDht)
        pack.setEnableLsd(appSettings.enableLsd)
        pack.setDhtBootstrapNodes(appSettings.dhtBootstrapNodes)
        sessionManager.applySettings(pack)
    }

    /** A short line about the network for the settings screen. */
    fun networkSummary(): String = synchronized(lock) {
        if (!sessionManager.isRunning) return "The engine starts with your first download"
        val nodes = sessionManager.stats().dhtNodes()
        if (!appSettings.enableDht) "Running · DHT is off" else "Running · $nodes DHT nodes found"
    }

    /** Returns the info hash, or null when the link cannot be used. */
    fun downloadMagnet(magnetUri: String, destinationPath: String? = null): String? = synchronized(lock) {
        try {
            // libtorrent reads hex, base32 and version 2 hashes, in the same form its alerts use
            val parsed = AddTorrentParams.parseMagnetUri(magnetUri)
            val infoHash = parsed.infoHashes.best.toHex()
            if (torrentItemMap.containsKey(infoHash)) {
                resumeTorrent(infoHash)
                return infoHash
            }
            if (!sessionManager.isRunning) start()
            val dest = destinationPath ?: appSettings.downloadDirectory
            val saveDir = File(dest)
            if (!saveDir.exists()) saveDir.mkdirs()

            torrentItemMap[infoHash] = TorrentItem(
                id = infoHash,
                infoHash = infoHash,
                name = parsed.name.ifBlank { UNKNOWN_NAME },
                savePath = dest,
                displayDestination = StorageHelper.getHumanReadablePath(dest),
                stateString = "Fetching metadata",
                isSequential = appSettings.enableSequentialVideo,
                magnetUri = magnetUri
            )
            sessionManager.download(magnetUri, saveDir, torrent_flags_t())
            syncLists()
            return infoHash
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download magnet", e)
            return null
        }
    }

    /** Returns the info hash, or null when the bytes are not a usable .torrent file. */
    fun downloadTorrentFile(torrentFileBytes: ByteArray, destinationPath: String? = null): String? = synchronized(lock) {
        try {
            val ti = TorrentInfo(torrentFileBytes)
            val infoHash = ti.infoHash().toHex()
            if (torrentItemMap.containsKey(infoHash)) {
                resumeTorrent(infoHash)
                return infoHash
            }
            if (!sessionManager.isRunning) start()
            val dest = destinationPath ?: appSettings.downloadDirectory
            val saveDir = File(dest)
            if (!saveDir.exists()) saveDir.mkdirs()

            val videoPath = firstVideo(ti, dest)
            torrentItemMap[infoHash] = TorrentItem(
                id = infoHash,
                infoHash = infoHash,
                name = ti.name(),
                totalBytes = ti.totalSize(),
                savePath = dest,
                displayDestination = StorageHelper.getHumanReadablePath(dest),
                isVideo = videoPath != null,
                videoFilePath = videoPath,
                isSequential = appSettings.enableSequentialVideo,
                stateString = "Downloading"
            )
            sessionManager.download(ti, saveDir)
            syncLists()
            return infoHash
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download torrent file", e)
            return null
        }
    }

    // Older versions could save an upper-case hash, which never matched libtorrent's alerts
    // and a made-up ID for base32 links, so the link itself is the better source
    private fun keyFor(saved: TorrentItem): String = saved.magnetUri
        ?.let { runCatching { AddTorrentParams.parseMagnetUri(it).infoHashes.best.toHex() }.getOrNull() }
        ?: saved.infoHash.lowercase()

    /**
     * Lists a saved download as paused without handing it to libtorrent, for when the app died
     * last time. Resume hands it over then, and not before.
     */
    fun restoreHeld(saved: TorrentItem, torrentFile: ByteArray?): Unit = synchronized(lock) {
        if (torrentFile == null && saved.magnetUri == null) return
        val key = keyFor(saved)
        held[key] = saved to torrentFile
        torrentItemMap[key] = saved.copy(
            id = key,
            infoHash = key,
            isPaused = true,
            stateString = "Paused: the app closed unexpectedly"
        )
        syncLists()
    }

    /** True for a download that is only listed, so streaming it would read blank data. */
    fun isHeld(infoHash: String): Boolean = held.containsKey(infoHash)

    /** Puts back a download saved before the app closed, paused if it was paused. */
    fun restore(saved: TorrentItem, torrentFile: ByteArray?): Unit = synchronized(lock) {
        if (torrentFile == null && saved.magnetUri == null) return
        try {
            if (!sessionManager.isRunning) start()
            val saveDir = File(saved.savePath)
            if (!saveDir.exists()) saveDir.mkdirs()
            val key = keyFor(saved)

            torrentItemMap[key] = saved.copy(
                id = key,
                infoHash = key,
                stateString = if (saved.isPaused) "Paused" else "Resuming"
            )

            if (torrentFile == null) {
                sessionManager.download(saved.magnetUri!!, saveDir, torrent_flags_t())
            } else if (saved.magnetUri != null) {
                // The magnet link still carries the trackers; the saved file carries the contents
                val params = AddTorrentParams.parseMagnetUri(saved.magnetUri)
                params.torrentInfo = TorrentInfo(torrentFile)
                params.savePath = saveDir.absolutePath
                sessionManager.swig().async_add_torrent(params.swig())
            } else {
                sessionManager.download(TorrentInfo(torrentFile), saveDir)
            }
            syncLists()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to restore ${saved.infoHash}", e)
        }
    }

    fun pauseTorrent(infoHash: String): Unit = synchronized(lock) {
        val item = torrentItemMap[infoHash] ?: return
        torrentItemMap[infoHash] = item.copy(isPaused = true, stateString = "Paused", downloadSpeed = 0, uploadSpeed = 0)
        safeFindHandle(infoHash)?.let { pauseHandle(it) }
        syncLists()
    }

    fun resumeTorrent(infoHash: String): Unit = synchronized(lock) {
        held.remove(infoHash)?.let { (saved, torrentFile) ->
            restore(saved.copy(isPaused = false), torrentFile)
            return
        }
        val item = torrentItemMap[infoHash] ?: return
        // Verify target directory still exists before resuming
        val dir = File(item.savePath)
        if (!dir.exists()) dir.mkdirs()
        torrentItemMap[infoHash] = item.copy(
            isPaused = false,
            fileMissing = false,
            stateString = if (item.isFinished) "Seeding" else "Downloading"
        )
        safeFindHandle(infoHash)?.let { resumeHandle(it) }
        syncLists()
    }

    fun pauseAll(): Unit = synchronized(lock) {
        torrentItemMap.keys.toList().forEach { pauseTorrent(it) }
    }

    fun resumeAll(): Unit = synchronized(lock) {
        torrentItemMap.values.filter { !it.isFinished }.forEach { resumeTorrent(it.infoHash) }
    }

    // Torrents are "auto managed" by default, and libtorrent's queue restarts those by itself,
    // so a pause only lasts once that flag is cleared.
    private fun pauseHandle(handle: TorrentHandle) {
        try {
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.pause()
            // Flush disk cache to release active file locks for external file managers
            handle.saveResumeData(TorrentHandle.FLUSH_DISK_CACHE)
        } catch (e: Exception) {
            Log.w(TAG, "Pause failed", e)
        }
    }

    private fun resumeHandle(handle: TorrentHandle) {
        try {
            handle.setFlags(TorrentFlags.AUTO_MANAGED)
            handle.resume()
        } catch (e: Exception) {
            Log.w(TAG, "Resume failed", e)
        }
    }

    private fun applyLimits(handle: TorrentHandle) {
        try {
            handle.swig().set_max_connections(appSettings.maxConnectionsPerTorrent)
        } catch (e: Exception) {
            Log.w(TAG, "Could not set the connection limit", e)
        }
    }

    fun removeTorrent(infoHash: String, deleteFiles: Boolean = false): Unit = synchronized(lock) {
        held.remove(infoHash)
        val handle = safeFindHandle(infoHash)
        if (handle != null) {
            try {
                if (deleteFiles) {
                    sessionManager.remove(handle, session_handle.delete_files)
                } else {
                    sessionManager.remove(handle)
                }
            } catch (_: Exception) {}
        }

        val item = torrentItemMap.remove(infoHash)
        if (deleteFiles && item != null) {
            StorageHelper.deleteInside(item.savePath, item.name)
        }
        syncLists()
    }

    fun restoreCompleted(items: List<TorrentItem>): Unit = synchronized(lock) {
        _completedTorrents.value = (_completedTorrents.value + items).distinctBy { it.infoHash }
    }

    fun removeCompleted(infoHash: String): Unit = synchronized(lock) {
        _completedTorrents.value = _completedTorrents.value.filterNot { it.infoHash == infoHash }
    }

    fun prioritizeForStreaming(infoHash: String) {
        backgroundExecutor.execute {
            synchronized(lock) { prioritizeLocked(infoHash) }
        }
    }

    private fun prioritizeLocked(infoHash: String) {
        if (!torrentItemMap.containsKey(infoHash)) return
        val handle = safeFindHandle(infoHash) ?: return
        if (!handle.isValid) return
        try {
            handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)

            val ti = handle.torrentFile() ?: return
            val numPieces = ti.numPieces()
            if (numPieces > 0) {
                val firstCount = minOf(15, numPieces)
                for (i in 0 until firstCount) {
                    if (handle.isValid) {
                        handle.piecePriority(i, Priority.TOP_PRIORITY)
                    }
                }
                val lastStart = maxOf(0, numPieces - 6)
                for (i in lastStart until numPieces) {
                    if (handle.isValid) {
                        handle.piecePriority(i, Priority.TOP_PRIORITY)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error prioritizing video pieces", e)
        }
    }

    /** Null when [file] is not part of an unfinished download, so can be read as it is. */
    private fun streamSourceFor(file: File): StreamSource? = synchronized(lock) {
        val path = file.absolutePath
        for ((infoHash, item) in torrentItemMap) {
            if (item.isFinished) continue
            val handle = safeFindHandle(infoHash) ?: continue
            if (!handle.isValid) continue
            val ti = handle.torrentFile() ?: continue
            val files = ti.files()
            for (i in 0 until ti.numFiles()) {
                if (File(item.savePath, files.filePath(i)).absolutePath == path) {
                    return TorrentFileSource(infoHash, files.fileOffset(i), files.fileSize(i), ti.pieceLength(), ti.numPieces())
                }
            }
        }
        null
    }

    private inner class TorrentFileSource(
        private val infoHash: String,
        private val fileOffset: Long,
        override val totalBytes: Long,
        private val pieceLength: Int,
        private val pieceCount: Int
    ) : StreamSource {

        override fun availableBytes(position: Long, max: Long): Long = synchronized(lock) {
            // A finished torrent leaves the session, and then the whole file is on disk
            if (torrentItemMap[infoHash]?.isFinished != false) return max
            val handle = safeFindHandle(infoHash)?.takeIf { it.isValid } ?: return 0
            PieceMath.availableBytes(fileOffset, totalBytes, pieceLength, position, max) { handle.havePiece(it) }
        }

        override fun prioritize(position: Long): Unit = synchronized(lock) {
            val handle = safeFindHandle(infoHash)?.takeIf { it.isValid } ?: return
            val first = PieceMath.pieceAt(fileOffset, pieceLength, position)
            try {
                for (i in 0 until 8) {
                    val piece = first + i
                    if (piece >= pieceCount) break
                    if (!handle.havePiece(piece)) {
                        handle.piecePriority(piece, Priority.TOP_PRIORITY)
                        handle.setPieceDeadline(piece, 1000 + i * 250)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not prioritize pieces", e)
            }
        }
    }

    private fun firstVideo(ti: TorrentInfo, savePath: String): String? {
        val files = ti.files()
        for (i in 0 until ti.numFiles()) {
            val path = files.filePath(i)
            if (TorrentItem.isVideoFile(path)) return File(savePath, path).absolutePath
        }
        return null
    }

    /** libtorrent adds torrents in the background; settings that need the handle go here. */
    private fun handleAdded(infoHash: String): Unit = synchronized(lock) {
        val item = torrentItemMap[infoHash] ?: return
        val handle = safeFindHandle(infoHash) ?: return
        applyLimits(handle)
        if (item.isPaused) pauseHandle(handle)
        if (item.isVideo && item.isSequential) prioritizeForStreaming(infoHash)
    }

    private fun handleMetadataReceived(handle: TorrentHandle): Unit = synchronized(lock) {
        val ti = handle.torrentFile() ?: return
        val infoHash = handle.infoHash().toHex()
        val existing = torrentItemMap[infoHash] ?: return

        val videoPath = firstVideo(ti, existing.savePath)
        if (videoPath != null && existing.isSequential) {
            prioritizeForStreaming(infoHash)
        }

        torrentItemMap[infoHash] = existing.copy(
            name = ti.name(),
            totalBytes = ti.totalSize(),
            isVideo = videoPath != null,
            videoFilePath = videoPath,
            stateString = if (existing.isPaused) "Paused" else "Downloading"
        )
        exportTorrentFile(ti)?.let { onMetadataReceived?.invoke(infoHash, it) }
        syncLists()
    }

    private fun exportTorrentFile(ti: TorrentInfo): ByteArray? = try {
        val params = add_torrent_params()
        params.set_ti(ti.swig())
        Vectors.byte_vector2bytes(libtorrent.write_torrent_file_buf_ex(params))
    } catch (e: Exception) {
        Log.w(TAG, "Could not keep the torrent's metadata", e)
        null
    }

    private fun handleTorrentFinished(infoHash: String): Unit = synchronized(lock) {
        // Both the alert thread and the status loop report completion; only handle it once.
        // A torrent that is no longer listed has been removed, so its handle must not be used.
        val existing = torrentItemMap[infoHash] ?: return
        if (existing.isFinished) return
        val handle = safeFindHandle(infoHash) ?: return
        if (!handle.isValid) return

        val st = handle.status()
        // Guard against false alerts before metadata is fetched or before all bytes are downloaded
        if (st.totalWanted() <= 0 || st.totalDone() < st.totalWanted()) {
            Log.w(TAG, "Ignoring premature finished alert for $infoHash (wanted=${st.totalWanted()}, done=${st.totalDone()})")
            return
        }
        Log.i(TAG, "Torrent finished: $infoHash")

        val stopSeeding = appSettings.stopSeedingOnComplete
        if (stopSeeding) {
            pauseHandle(handle)
            runCatching { handle.setUploadLimit(0) }
        }

        val finishedItem = existing.copy(
            progress = 1.0f,
            totalBytes = st.totalWanted(),
            downloadedBytes = st.totalWanted(),
            downloadSpeed = 0,
            uploadSpeed = 0,
            isFinished = true,
            isPaused = stopSeeding,
            etaSeconds = 0,
            stateString = if (stopSeeding) "Completed" else "Seeding",
            completedTime = System.currentTimeMillis()
        )

        if (appSettings.autoRemoveOnComplete) {
            torrentItemMap.remove(infoHash)
            try {
                sessionManager.remove(handle)
            } catch (_: Exception) {}
        } else {
            torrentItemMap[infoHash] = finishedItem
        }

        val completed = finishedItem.copy(isPaused = true, stateString = "Completed")
        if (_completedTorrents.value.none { it.infoHash == infoHash }) {
            _completedTorrents.value = listOf(completed) + _completedTorrents.value
        }

        onTorrentFinishedListener?.invoke(completed)
        onCompletionNotification?.invoke(completed)
        syncLists()
    }

    private fun updateTorrentStatuses(): Unit = synchronized(lock) {
        if (!sessionManager.isRunning) return

        var updated = false
        // Snapshot keys to prevent ConcurrentModificationException
        val keyList = torrentItemMap.keys.toList()

        for (infoHash in keyList) {
            val handle = safeFindHandle(infoHash) ?: continue
            if (!handle.isValid) continue

            val status = handle.status()
            val existing = torrentItemMap[infoHash] ?: continue

            val totalBytes = status.totalWanted()
            val doneBytes = status.totalDone()

            val isFinished = totalBytes > 0 && doneBytes >= totalBytes &&
                    (status.isFinished || status.state() == TorrentStatus.State.FINISHED || status.state() == TorrentStatus.State.SEEDING)
            if (isFinished && !existing.isFinished) {
                handleTorrentFinished(infoHash)
                updated = true
                continue
            }

            if (existing.isPaused) {
                val flags = status.flags()
                if (flags.and_(TorrentFlags.AUTO_MANAGED).non_zero() || !flags.and_(TorrentFlags.PAUSED).non_zero()) {
                    pauseHandle(handle)
                }
            }

            val dlSpeed = status.downloadRate().toLong()
            val ulSpeed = status.uploadRate().toLong()

            val remainingBytes = maxOf(0L, totalBytes - doneBytes)
            val eta = if (dlSpeed > 0 && remainingBytes > 0) remainingBytes / dlSpeed else -1L

            // Check if file was moved or deleted externally while in progress
            val fileMissing = existing.videoFilePath != null && doneBytes > 1024 * 1024 &&
                    !File(existing.videoFilePath).exists()

            val stateStr = when {
                fileMissing -> "Partial file removed externally"
                existing.isPaused -> if (existing.isFinished) "Completed" else "Paused"
                status.state() == TorrentStatus.State.CHECKING_FILES ||
                        status.state() == TorrentStatus.State.CHECKING_RESUME_DATA -> "Checking files"
                status.state() == TorrentStatus.State.DOWNLOADING_METADATA -> "Fetching metadata"
                status.state() == TorrentStatus.State.DOWNLOADING -> "Downloading"
                status.state() == TorrentStatus.State.FINISHED ||
                        status.state() == TorrentStatus.State.SEEDING -> "Seeding"
                else -> "Active"
            }

            // Read the metadata once: a second call can return null after the first succeeded
            val metadata = if (existing.videoFilePath == null || existing.name == UNKNOWN_NAME) handle.torrentFile() else null
            val videoPath = existing.videoFilePath ?: metadata?.let { firstVideo(it, existing.savePath) }

            // A paused torrent is not re-checked, so keep the progress saved before it was paused
            val keepSaved = existing.isPaused && doneBytes < existing.downloadedBytes

            torrentItemMap[infoHash] = existing.copy(
                name = if (existing.name == UNKNOWN_NAME) metadata?.name() ?: existing.name else existing.name,
                progress = if (keepSaved) existing.progress else status.progress(),
                downloadedBytes = if (keepSaved) existing.downloadedBytes else doneBytes,
                totalBytes = if (totalBytes > 0) totalBytes else existing.totalBytes,
                downloadSpeed = if (existing.isPaused) 0 else dlSpeed,
                uploadSpeed = if (existing.isPaused) 0 else ulSpeed,
                peers = status.numPeers(),
                seeds = status.numSeeds(),
                etaSeconds = eta,
                stateString = stateStr,
                fileMissing = fileMissing,
                isVideo = videoPath != null,
                videoFilePath = videoPath
            )
            updated = true
        }

        if (updated) {
            syncLists()
        }
    }

    private fun syncLists() {
        val list = torrentItemMap.values.toList().sortedByDescending { it.addedTime }
        _torrents.value = list
        onActiveTorrentsChangedListener?.invoke(list)
    }

    private fun safeFindHandle(infoHash: String): TorrentHandle? {
        if (!sessionManager.isRunning) return null
        if (infoHash.length != 40 || !infoHash.all { it in "0123456789abcdefABCDEF" }) {
            return null
        }
        return try {
            sessionManager.find(Sha1Hash.parseHex(infoHash))
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val TAG = "TorrentEngine"
        const val UNKNOWN_NAME = "Fetching metadata..."
    }
}
