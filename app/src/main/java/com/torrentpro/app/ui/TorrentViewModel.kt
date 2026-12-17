package com.torrentpro.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.torrentpro.app.TorrentApplication
import com.torrentpro.app.data.model.AppSettings
import com.torrentpro.app.data.model.TorrentItem
import com.torrentpro.app.data.repository.TorrentRepository
import com.torrentpro.app.service.TorrentService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shown once when the app died last time; [details] is the Java stack trace, if there was one. */
data class RecoveryNotice(val details: String?)

class TorrentViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = TorrentRepository.getInstance(application)

    private val _recoveryNotice = MutableStateFlow(
        if (repository.startedSafely) {
            RecoveryNotice((application as? TorrentApplication)?.startupGuard?.lastCrashDetails)
        } else {
            null
        }
    )
    val recoveryNotice: StateFlow<RecoveryNotice?> = _recoveryNotice.asStateFlow()

    fun dismissRecoveryNotice() {
        _recoveryNotice.value = null
    }

    /** A download that is only listed after a crash; it has to be resumed before it can be streamed. */
    fun isHeld(infoHash: String): Boolean = repository.engine.isHeld(infoHash)

    val torrents: StateFlow<List<TorrentItem>> = repository.engine.torrents
    val completedTorrents: StateFlow<List<TorrentItem>> = repository.engine.completedTorrents
    val settings: StateFlow<AppSettings> = repository.settings

    val totalDownloadSpeed: StateFlow<Long> = torrents.map { list ->
        list.sumOf { it.downloadSpeed }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val totalUploadSpeed: StateFlow<Long> = torrents.map { list ->
        list.sumOf { it.uploadSpeed }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val activeCount: StateFlow<Int> = torrents.map { list ->
        list.count { !it.isPaused && !it.isFinished }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** Downloads restored after a restart need the service to keep going in the background. */
    fun keepRunningDownloadsAlive() {
        if (torrents.value.any { !it.isPaused && !it.isFinished }) {
            TorrentService.start(getApplication())
        }
    }

    /** Returns false when the link could not be added. */
    fun addMagnet(magnetUri: String, destinationPath: String? = null): Boolean {
        if (!repository.addMagnet(magnetUri, destinationPath ?: settings.value.downloadDirectory)) return false
        TorrentService.start(getApplication())
        return true
    }

    /** Returns false when the bytes are not a usable .torrent file. */
    fun addTorrentFile(bytes: ByteArray, destinationPath: String? = null): Boolean {
        if (!repository.addTorrentFile(bytes, destinationPath ?: settings.value.downloadDirectory)) return false
        TorrentService.start(getApplication())
        return true
    }

    fun pauseTorrent(infoHash: String) {
        repository.engine.pauseTorrent(infoHash)
    }

    fun resumeTorrent(infoHash: String) {
        repository.engine.resumeTorrent(infoHash)
        TorrentService.start(getApplication())
    }

    fun pauseAll() {
        repository.engine.pauseAll()
    }

    fun resumeAll() {
        repository.engine.resumeAll()
        if (repository.engine.torrents.value.isNotEmpty()) {
            TorrentService.start(getApplication())
        }
    }

    fun removeTorrent(infoHash: String, deleteFiles: Boolean) {
        repository.removeTorrent(infoHash, deleteFiles)
    }

    fun removeCompletedTorrent(infoHash: String, deleteFiles: Boolean) {
        repository.removeCompletedTorrent(infoHash, deleteFiles)
    }

    fun updateSettings(newSettings: AppSettings) {
        repository.updateSettings(newSettings)
    }

    fun networkSummary(onResult: (String) -> Unit) {
        viewModelScope.launch {
            onResult(withContext(Dispatchers.IO) { repository.engine.networkSummary() })
        }
    }

    fun getStreamUrl(filePath: String): String {
        return repository.engine.streamServer.getStreamUrl(filePath)
    }
}
