package com.torrentpro.app.data.engine

/** Where the guard keeps its few flags between runs of the app. */
interface FlagStore {
    fun getLong(key: String): Long
    fun putLong(key: String, value: Long)
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
}

/**
 * Notices when the app died while it was starting up or while a video was open, so the next run
 * can open safely instead of repeating whatever killed it.
 *
 * Without this, a crash while streaming could trap the app in a loop: every launch restored the
 * same download, and the same crash followed.
 */
class StartupGuard(private val store: FlagStore, private val now: () -> Long = System::currentTimeMillis) {

    /** True when the last run died; this run then lists downloads as paused instead of restarting them. */
    val safeStart: Boolean

    /** The Java stack trace of the last crash, if it was one; native crashes leave none. */
    val lastCrashDetails: String?

    init {
        safeStart = store.getLong(KEY_STARTING) > 0 || store.getLong(KEY_PLAYER_OPEN) > 0
        lastCrashDetails = store.getString(KEY_CRASH)
        store.putString(KEY_CRASH, null)
        store.putLong(KEY_PLAYER_OPEN, 0)
        // Cleared again once this run has proved itself, see onStartedWell
        store.putLong(KEY_STARTING, now())
    }

    /** This run has lasted long enough, or the user has left the app, so it did not die starting up. */
    fun onStartedWell() = store.putLong(KEY_STARTING, 0)

    /** The video screen is on show: a death from here until [onPlayerHidden] counts as a streaming crash. */
    fun onPlayerShown() = store.putLong(KEY_PLAYER_OPEN, now())

    fun onPlayerHidden() = store.putLong(KEY_PLAYER_OPEN, 0)

    /** Keeps the stack trace of a Java crash for the next run to show. */
    fun recordCrash(details: String) = store.putString(KEY_CRASH, details.take(MAX_DETAILS))

    companion object {
        /** A run that lasts this long without dying is not part of a crash loop. */
        const val STABLE_MS = 45_000L

        private const val KEY_STARTING = "starting_since"
        private const val KEY_PLAYER_OPEN = "player_open_since"
        private const val KEY_CRASH = "last_crash"
        private const val MAX_DETAILS = 6000
    }
}
