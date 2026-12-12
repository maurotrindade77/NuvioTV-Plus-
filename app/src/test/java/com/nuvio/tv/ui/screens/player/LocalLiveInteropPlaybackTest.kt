package com.nuvio.tv.ui.screens.player

import androidx.datastore.preferences.core.*
import com.nuvio.tv.data.local.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import io.mockk.*
import kotlinx.coroutines.test.*
import java.io.File
import java.nio.file.Files

class LocalLiveInteropPlaybackTest {
    private val scope = LiveSession().scope(2)
    private val a = LiveChannel(liveOrigin("one"), "tv", "s", "Sport", "One", 10)
    private val b = a.copy(origin = liveOrigin("two"), addon = "Two", accessed = 11)

    @Test fun corruptPrimaryRestoresLegacyBackupAndLogoutRemovesEveryCopy() = runBlocking {
        val dir = Files.createTempDirectory("live-restore").toFile()
        val context = io.mockk.mockk<android.content.Context>(relaxed = true) {
            io.mockk.every { applicationContext } returns this
            io.mockk.every { filesDir } returns dir
        }
        val seed = SupervisorJob()
        val factory = ProfileDataStoreFactory(context)
        val key = stringPreferencesKey("channel_lists_v1")
        val backup = File(dir, "datastore/live_tv_p2.preferences_pb.bak")
        val original = File(dir, "datastore/live_tv_p2.preferences_pb")
        val raw = Json.encodeToString(LiveTvLists(listOf(a), listOf(b)))
        val damage = byteArrayOf(0x12,0x02,0x41)
        try {
            PreferenceDataStoreFactory.create(scope = CoroutineScope(seed + Dispatchers.IO)) { original }
                .edit { it[key] = raw }
            seed.cancelAndJoin()
            original.copyTo(backup)
            original.writeBytes(damage)
            val store = factory.get(2, LiveTvLists.FEATURE)
            val before = store.data.first()
            assertEquals(LiveImport.CONFIRM, LiveLocal.read(before, scope, 100).migration)
            assertEquals(raw, before[key])
            assertTrue(dir.walk().any { it.name.contains(".damaged") && it.readBytes().contentEquals(damage) })
            store.edit { assertTrue(LiveLocal.edit(it, scope, 100, true) { it }) }
            val after = LiveLocal.read(store.data.first(), scope, 100)
            assertEquals(LiveImport.RESTORED, after.migration)
            assertEquals(listOf(a), after.lists.favorites)
            assertEquals(listOf(b), after.lists.recent)
            factory.clearProfileScopedData()
            assertTrue(dir.walk().none { it.name.startsWith("live_tv") })
        } finally {
            seed.cancelAndJoin()
            factory.clearProfileScopedData()
            dir.deleteRecursively()
        }
    }

    @Test fun oldProfileSettingsWriteCannotReplaceLocalLists() = runBlocking {
        val dir = Files.createTempDirectory("live-settings").toFile()
        val context = io.mockk.mockk<android.content.Context>(relaxed = true) {
            io.mockk.every { applicationContext } returns this
            io.mockk.every { filesDir } returns dir
        }
        val factory = ProfileDataStoreFactory(context)
        try {
            val local = factory.get(2, LiveTvLists.FEATURE)
            local.edit { assertTrue(LiveLocal.edit(it, scope, 100) { lists -> lists.toggle(a).watched(b) }) }
            val before = local.data.first()
            factory.get(2, "player_settings").edit { it.clear(); it[stringPreferencesKey("language")] = "pt" }
            assertEquals(before, local.data.first())
        } finally {
            factory.clearProfileScopedData()
            dir.deleteRecursively()
        }
    }

    private fun <T> orders(left: List<T>): Sequence<List<T>> = sequence {
        if (left.isEmpty()) yield(emptyList())
        else for (v in left) for (rest in orders(left - v)) yield(listOf(v) + rest)
    }

    @Test fun historyConvergesInAll120ArrivalOrdersAcrossIndependentOrigins() {
        val inputs = listOf(a, b, a.copy(accessed = 1), b.copy(id = "outside", accessed = 2), a.copy(accessed = 99))
        val existing = (1..13).map { a.copy(id = "id-$it", accessed = it + 20L) }
        var count = 0
        for (order in orders(inputs)) {
            val p = mutablePreferencesOf()
            LiveLocal.edit(p, scope, 100) { LiveTvLists(recent = LiveTvLists.ordered(existing)) }
            for (visit in order) assertTrue(LiveLocal.edit(p, scope, 100) { it.watched(visit) })
            val lists = LiveLocal.read(p, scope, 100).lists
            assertEquals(10, lists.visible(false, null).size)
            assertEquals(99L, lists.visible(false, null).first().accessed)
            assertEquals(listOf("s","outside"), lists.visible(false, b.origin).map { it.id })
            assertTrue(lists.visible(false, null).none { it.origin == b.origin })
            count++
        }
        assertEquals(120, count)
    }

    @Test fun lateConfirmationsCannotUndoANewerLocalEditIn720Orders() {
        // Simulated acknowledgements only. The local shelf and serialization are production code.
        data class Ack(val item: LiveChannel, val rev: Int, val selected: Boolean)
        val input = listOf(Ack(a, 1, true), Ack(a, 2, false), Ack(a, 3, true),
            Ack(b, 1, true), Ack(b, 2, true), Ack(b, 3, false))
        var count = 0
        for (order in orders(input)) {
            val p = mutablePreferencesOf()
            val seen = mutableMapOf<String,Int>()
            for ((item, rev, selected) in order) {
                if (rev <= (seen[item.key] ?: 0)) continue
                assertTrue(LiveLocal.edit(p, scope, 100) {
                    if (it.favorites.any { c -> c.key == item.key } == selected) it else it.toggle(item)
                })
                seen[item.key] = rev
            }
            assertEquals(a.key, LiveLocal.read(p, scope, 100).lists.favorites.single().key)
            count++
        }
        assertEquals(720, count)
    }

    @Test fun singleFrameThenFailureDoesNotRefundOrLaunchAnExtraPrepare() = runTest {
        val player = mockk<Player>(relaxed = true) { every { playbackState } returns Player.STATE_READY }
        val budget = LiveWindowRecoveryBudget()
        val policy = LiveWindowPlaybackRecovery(this, player, { true }, budget)
        val error = PlaybackException("fixture", null, PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW)
        val trace = LivePlaybackTrace()
        val renewal = SourceRenewalBudget()
        var failures = 0
        repeat(3) { i ->
            assertTrue(policy.handle(error, true, { true }, {}, { failures++ }))
            if (i < 2) {
                trace.beginAttempt(i * 2000L, i.toLong())
                assertTrue(policy.onPlaybackStateChanged(Player.STATE_READY))
                val mark = renewal.progressMark(0)
                trace.firstFrame(i * 2000L + 930)
                assertFalse(renewal.hasStableProgress(mark, 444))
            }
        }
        assertEquals(1, failures)
        verify(exactly = 2) { player.prepare() }
        assertEquals(2, trace.finish(4000)!!.lineSequence().count { "video-first-frame" in it })
        val beforeSeek = renewal.progressMark(0)
        renewal.seek()
        assertFalse(renewal.hasStableProgress(beforeSeek, 12000))
        assertTrue(renewal.hasStableProgress(renewal.progressMark(12000), 24000))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun earlyExitAfterAFrameCancelsWatchdogAndLateReady() = runTest {
        val player = mockk<Player>(relaxed = true)
        var current = true
        val policy = LiveWindowPlaybackRecovery(this, player, { current }, LiveWindowRecoveryBudget())
        val error = PlaybackException("fixture", null, PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW)
        assertTrue(policy.handle(error, true, { true }, {}, { fail("stale failure") }))
        val trace = LivePlaybackTrace()
        trace.beginAttempt(0,1)
        trace.firstFrame(930)
        val saved = trace.finish(1374)!!
        current = false
        policy.cancel()
        advanceTimeBy(31000)
        assertFalse(policy.onPlaybackStateChanged(Player.STATE_READY))
        assertTrue(saved.contains("video-first-frame"))
        assertFalse(saved.contains("audio-clock-start-or-resume"))
        verify(exactly = 1) { player.prepare() }
        verify(exactly = 0) { player.stop() }
    }
}
