package com.torrentpro.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.torrentpro.app.R
import com.torrentpro.app.TorrentApplication
import com.torrentpro.app.data.model.TorrentItem
import com.torrentpro.app.data.repository.TorrentRepository
import com.torrentpro.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class TorrentService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var repository: TorrentRepository
    private var wakeLock: PowerManager.WakeLock? = null
    private var isForeground = false
    private var isStopping = false
    private var observeJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        repository = TorrentRepository.getInstance(this)
        repository.engine.start()

        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TorrentPro::DownloadWakeLock")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isStopping = false

        // Every startForegroundService() call must be answered with startForeground(), even
        // when there is nothing to download. Otherwise Android crashes the app.
        if (!enterForeground(repository.engine.torrents.value)) {
            stopForegroundService(startId)
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_PAUSE_ALL -> repository.engine.pauseAll()
            ACTION_RESUME_ALL -> repository.engine.resumeAll()
            ACTION_STOP_SERVICE -> {
                stopForegroundService(startId)
                return START_NOT_STICKY
            }
        }

        if (repository.engine.torrents.value.isEmpty()) {
            stopForegroundService(startId)
            return START_NOT_STICKY
        }

        if (observeJob?.isActive != true) observeTorrents()
        return START_STICKY
    }

    /**
     * Called when Android ends a time-limited service. Android 14 and newer run downloads as
     * "special use", which has no daily limit, but the service must still stop cleanly if told to.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        isStopping = true
        observeJob?.cancel()
        stopForegroundService()
        repository.engine.pauseAll()
        showTimeLimitNotification()
    }

    private fun observeTorrents() {
        observeJob = serviceScope.launch {
            repository.engine.torrents.collect { list ->
                if (isStopping) return@collect
                if (list.isEmpty()) {
                    releaseWakeLock()
                    if (isForeground) stopForegroundService()
                    return@collect
                }
                if (list.any { !it.isPaused && !it.isFinished }) acquireWakeLock() else releaseWakeLock()
                updateNotification(list)
            }
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == false) {
            wakeLock?.acquire(3 * 60 * 60 * 1000L) // Max 3 hours safeguard
        }
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) {
            wakeLock?.release()
        }
    }

    private fun enterForeground(list: List<TorrentItem>): Boolean {
        return try {
            val notification = buildNotification(list)
            // Android 15 limits "data sync" services to a few hours a day, which cut downloads short
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                else -> startForeground(NOTIFICATION_ID, notification)
            }
            isForeground = true
            true
        } catch (e: Exception) {
            // For example ForegroundServiceStartNotAllowedException after a background restart
            android.util.Log.w(TAG, "startForeground failed: ${e.message}")
            false
        }
    }

    private fun updateNotification(list: List<TorrentItem>) {
        if (isForeground) {
            notificationManager().notify(NOTIFICATION_ID, buildNotification(list))
        } else {
            enterForeground(list)
        }
    }

    private fun buildNotification(list: List<TorrentItem>): Notification {
        val totalDlSpeed = list.sumOf { it.downloadSpeed }
        val totalUlSpeed = list.sumOf { it.uploadSpeed }
        val activeCount = list.count { !it.isPaused && !it.isFinished }

        val active = list.filter { !it.isPaused && !it.isFinished }
        val title = when {
            activeCount > 0 -> if (activeCount == 1) "Downloading 1 file" else "Downloading $activeCount files"
            list.isEmpty() -> "TorrentPro"
            else -> "Downloads paused"
        }

        val contentText = "↓ ${TorrentItem.formatBytes(totalDlSpeed)}/s   ↑ ${TorrentItem.formatBytes(totalUlSpeed)}/s"
        val totalBytes = active.sumOf { it.totalBytes }
        val percent = if (totalBytes > 0) (active.sumOf { it.downloadedBytes } * 100 / totalBytes).toInt() else 0

        val pauseAllIntent = PendingIntent.getService(
            this, 1,
            Intent(this, TorrentService::class.java).apply { action = ACTION_PAUSE_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val resumeAllIntent = PendingIntent.getService(
            this, 2,
            Intent(this, TorrentService::class.java).apply { action = ACTION_RESUME_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, TorrentApplication.CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_torrent)
            .setContentTitle(title)
            .setContentText(contentText)
            .apply { if (activeCount > 0) setProgress(100, percent.coerceIn(0, 100), totalBytes <= 0) }
            .setContentIntent(openAppIntent(0))
            .setOngoing(activeCount > 0)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "Pause all", pauseAllIntent)
            .addAction(android.R.drawable.ic_media_play, "Resume all", resumeAllIntent)
            .build()
    }

    private fun openAppIntent(requestCode: Int): PendingIntent = PendingIntent.getActivity(
        this, requestCode,
        Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun showTimeLimitNotification() {
        val message = "Android ended the background time limit. Open TorrentPro and tap Resume to continue."
        val notification = NotificationCompat.Builder(this, TorrentApplication.CHANNEL_COMPLETED)
            .setSmallIcon(R.drawable.ic_stat_torrent)
            .setContentTitle("Downloads paused")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openAppIntent(0))
            .setAutoCancel(true)
            .build()

        notificationManager().notify(TIME_LIMIT_NOTIFICATION_ID, notification)
    }

    private fun notificationManager() =
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /** With a [startId], the service stays alive if a newer start request is already queued. */
    private fun stopForegroundService(startId: Int? = null) {
        releaseWakeLock()
        isForeground = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (startId == null) stopSelf() else stopSelf(startId)
    }

    override fun onDestroy() {
        super.onDestroy()
        releaseWakeLock()
        serviceScope.cancel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_PAUSE_ALL = "com.torrentpro.app.ACTION_PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.torrentpro.app.ACTION_RESUME_ALL"
        const val ACTION_STOP_SERVICE = "com.torrentpro.app.ACTION_STOP_SERVICE"
        private const val TAG = "TorrentService"
        private const val NOTIFICATION_ID = 1001
        private const val TIME_LIMIT_NOTIFICATION_ID = 1002

        fun start(context: Context) {
            val intent = Intent(context, TorrentService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: IllegalStateException) {
                // Android 12+ refuses this while the app is in the background
                android.util.Log.w(TAG, "Could not start the download service: ${e.message}")
            }
        }
    }
}
