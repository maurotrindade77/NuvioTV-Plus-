package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LivePlaybackSessionsTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun `only three closed sessions survive a store restart and remain isolated by profile`() = runTest {
        val legacy = stringPreferencesKey("last_live_playback_trace_v1")
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val file = File(files.root, "first.preferences_pb")
        val active = PreferenceDataStoreFactory.create(scope = scope) { file }
        active.edit { it[legacy] = "live-session elapsedMs=15420 closed=false attempts=2\nt+10ms #1 player-error code=2000" }
        val fromC13 = LivePlaybackSessions.read(active.data.first()).single()
        assertFalse(fromC13.closed)
        assertNull(fromC13.startedAtEpochMs)
        assertEquals(15_420L, fromC13.durationMs)
        active.edit { LivePlaybackSessions.save(it, session(1)) }
        assertFalse(LivePlaybackSessions.read(active.data.first()).last().closed)
        active.edit { LivePlaybackSessions.save(it, session(99).copy(closed = false)) }
        active.edit { LivePlaybackSessions.save(it, session(3)) }
        active.edit { LivePlaybackSessions.save(it, session(2)) }
        active.edit { LivePlaybackSessions.save(it, session(3).copy(trace = "duplicate")) }
        active.edit { LivePlaybackSessions.save(it, session(4)) }
        checkNotNull(scope.coroutineContext[Job]).cancelAndJoin()

        val reopened = PreferenceDataStoreFactory.create(scope = backgroundScope) { file }
        val second = PreferenceDataStoreFactory.create(scope = backgroundScope) { File(files.root, "second.preferences_pb") }
        val history = LivePlaybackSessions.read(reopened.data.first())
        assertEquals(listOf("4", "3", "2"), history.map { it.id })
        assertEquals("session 3", history[1].trace)
        assertTrue(history.all { it.closed })
        assertTrue(LivePlaybackSessions.read(second.data.first()).isEmpty())
    }

    private fun session(index: Int) =
        SavedLivePlaybackSession("$index", index.toLong(), index.toLong(), 1, true, 0, 0, "session $index")
}
