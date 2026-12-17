package com.torrentpro.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.torrentpro.app.data.engine.FlagStore
import com.torrentpro.app.data.engine.StartupGuard

class TorrentApplication : Application() {

    lateinit var startupGuard: StartupGuard
        private set

    override fun onCreate() {
        super.onCreate()
        startupGuard = StartupGuard(PrefsFlagStore(getSharedPreferences(GUARD_PREFS, MODE_PRIVATE)))
        keepCrashDetails()
        // A run that lasts this long is not part of a crash loop
        Handler(Looper.getMainLooper()).postDelayed({ startupGuard.onStartedWell() }, StartupGuard.STABLE_MS)
        createNotificationChannels()
    }

    /** Remembers a Java crash for the next run to show, then lets Android handle it as usual. */
    private fun keepCrashDetails() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { startupGuard.recordCrash("Thread ${thread.name}\n${error.stackTraceToString()}") }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val downloadChannel = NotificationChannel(
                CHANNEL_DOWNLOADS,
                "Torrent Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows ongoing torrent download progress and speeds"
                setShowBadge(false)
            }

            val completedChannel = NotificationChannel(
                CHANNEL_COMPLETED,
                "Download Completed",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifies when a torrent download finishes"
                enableVibration(true)
            }

            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(downloadChannel)
            manager.createNotificationChannel(completedChannel)
        }
    }

    /** Written at once (commit), because the app may die a moment later. */
    private class PrefsFlagStore(private val prefs: SharedPreferences) : FlagStore {
        override fun getLong(key: String) = prefs.getLong(key, 0L)
        override fun putLong(key: String, value: Long) { prefs.edit().putLong(key, value).commit() }
        override fun getString(key: String): String? = prefs.getString(key, null)
        override fun putString(key: String, value: String?) { prefs.edit().putString(key, value).commit() }
    }

    companion object {
        const val CHANNEL_DOWNLOADS = "torrent_downloads"
        const val CHANNEL_COMPLETED = "torrent_completed"
        private const val GUARD_PREFS = "startup_guard"
    }
}
