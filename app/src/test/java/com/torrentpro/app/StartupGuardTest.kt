package com.torrentpro.app

import com.torrentpro.app.data.engine.FlagStore
import com.torrentpro.app.data.engine.StartupGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupGuardTest {

    private class MemoryStore : FlagStore {
        private val longs = mutableMapOf<String, Long>()
        private val strings = mutableMapOf<String, String?>()
        override fun getLong(key: String) = longs[key] ?: 0L
        override fun putLong(key: String, value: Long) { longs[key] = value }
        override fun getString(key: String) = strings[key]
        override fun putString(key: String, value: String?) { strings[key] = value }
    }

    private val store = MemoryStore()
    private fun run() = StartupGuard(store) { 1_000L }

    @Test fun `the first run is a normal start`() {
        assertFalse(run().safeStart)
    }

    @Test fun `a run that dies while starting up makes the next one safe, and only that one`() {
        run() // never reaches onStartedWell
        val afterCrash = run()
        assertTrue(afterCrash.safeStart)

        afterCrash.onStartedWell()
        assertFalse(run().safeStart)
    }

    @Test fun `a run that proved itself leaves the next start normal`() {
        run().onStartedWell()
        assertFalse(run().safeStart)
    }

    @Test fun `a death while a video is open makes the next start safe, which a normal close does not`() {
        val first = run()
        first.onStartedWell()
        first.onPlayerShown()
        assertTrue(run().safeStart)

        val second = run()
        second.onStartedWell()
        second.onPlayerShown()
        second.onPlayerHidden()
        assertFalse(run().safeStart)
    }

    @Test fun `a safe start does not stay safe forever`() {
        val first = run()
        first.onStartedWell()
        first.onPlayerShown()
        val safe = run()
        assertTrue(safe.safeStart)
        safe.onStartedWell()
        assertFalse(run().safeStart)
    }

    @Test fun `the details of a crash are shown to the next run once`() {
        val first = run()
        first.onStartedWell()
        first.recordCrash("java.lang.IllegalStateException: boom")

        assertEquals("java.lang.IllegalStateException: boom", run().lastCrashDetails)
        assertNull(run().lastCrashDetails)
    }
}
