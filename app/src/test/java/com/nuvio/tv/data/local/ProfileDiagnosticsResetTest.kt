package com.nuvio.tv.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.ui.screens.player.AttemptDns
import com.nuvio.tv.ui.screens.player.AttemptEngine
import com.nuvio.tv.ui.screens.player.AttemptEvent
import com.nuvio.tv.ui.screens.player.PlaybackAttemptHistory
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfileDiagnosticsResetTest {
    @get:Rule val files = TemporaryFolder()

    @OptIn(kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi::class)
    @Test fun onlyTheActiveProfileIsClearedIncludingLegacyRowsAndLateAttempts() = runBlocking {
        val context = mockk<Context>(relaxed = true) {
            every { applicationContext } returns this
            every { filesDir } returns files.root
        }
        val profile = MutableStateFlow(1)
        val factory = ProfileDataStoreFactory(context)
        // The store collects activeProfileId and migrates each profile inline.
        // Signal after its real collector returns, without triggering a second migration.
        val secondProfileHandled = CompletableDeferred<Unit>()
        val observedProfile = object : StateFlow<Int> by profile {
            override suspend fun collect(collector: FlowCollector<Int>): Nothing = profile.collect { id ->
                collector.emit(id)
                if (id == 2) secondProfileHandled.complete(Unit)
            }
        }
        val manager = mockk<ProfileManager> { every { activeProfileId } returns observedProfile }
        val store = PlayerSettingsDataStore(factory, manager, context)
        val owner = store.captureLiveScope(1)
        val attempts = PlaybackAttemptHistory { 50L }
        val old = attempts.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
        attempts.open(2, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
        val playerKeys = listOf("live_playback_sessions_v2", "last_live_playback_trace_v1",
            "last_playback_diagnostics_json").map(::stringPreferencesKey)
        val journal = stringPreferencesKey("journal_" + owner.binding)
        val log = stringPreferencesKey("log_v1_" + owner.binding)
        val recording = booleanPreferencesKey("record_" + owner.binding)
        val unrelated = stringPreferencesKey("journal_other")
        val otherSetting = stringPreferencesKey("fixture_setting")
        for (id in 1..2) {
            factory.get(id, "player_settings").edit { prefs ->
                for (key in playerKeys) prefs[key] = "previous"
                prefs[otherSetting] = "keep"
            }
            factory.get(id, "tv_tools").edit {
                it[journal] = "previous"
                it[log] = "previous"
                it[recording] = false
                it[unrelated] = "keep"
            }
        }
        val revision = store.tvTools.revision
        val previousLogEpoch = store.tvTools.logRevision
        val playerEpoch = store.diagnosticEpoch(1)
        assertTrue(store.clearDiagnostics(owner, attempts::clear).await())
        val diagnostics = com.nuvio.tv.core.player.LastPlaybackDiagnostics(timestampMs = 1234L)
        store.setLastPlaybackDiagnostics(owner, playerEpoch, diagnostics)
        old.event(AttemptEvent.FIRST_FRAME)
        assertTrue(attempts.read(1).isEmpty())
        assertEquals(1, attempts.read(2).size)
        assertNotEquals(playerEpoch, store.diagnosticEpoch(1))
        assertNotEquals(revision, store.tvTools.revision)
        assertNotEquals(previousLogEpoch, store.tvTools.logRevision)
        val player = factory.get(1, "player_settings").data.first()
        assertTrue(playerKeys.all { player[it] == null })
        assertEquals("keep", player[otherSetting])
        val tools = factory.get(1, "tv_tools").data.first()
        assertNull(tools[journal])
        assertNull(tools[log])
        assertEquals(false, tools[recording])
        assertEquals("keep", tools[unrelated])
        assertEquals("previous", factory.get(2, "tv_tools").data.first()[log])
        val otherPlayer = factory.get(2, "player_settings").data.first()
        assertTrue(playerKeys.all { otherPlayer[it] == "previous" })
        attempts.open(1, AttemptEngine.MEDIA3, AttemptDns.SYSTEM)
        assertEquals(1, attempts.read(1).size)
        profile.value = 2
        assertFalse(store.clearDiagnostics(owner, attempts::clear).await())
        assertEquals(1, attempts.read(1).size)
        // Read the committed snapshot instead of racing a DataStore subscription
        // against the write or allowing JUnit to remove the directory mid-migration.
        val migrated = booleanPreferencesKey("migration_vod_cache_back_buffer_zeroed_done")
        val settings = withTimeout(10_000L) {
            secondProfileHandled.await()
            factory.get(2, "player_settings").data.first()
        }
        assertEquals(true, settings[migrated])
        assertTrue(playerKeys.all { settings[it] == "previous" })
        assertEquals("keep", settings[otherSetting])
    }
}
