package com.nuvio.tv.ui.screens.player

import androidx.datastore.preferences.core.*
import com.nuvio.tv.data.local.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LiveListsPlaybackTest {
    private val a = LiveChannel(liveOrigin("a"), "channel", "sport", "Sport", "Alpha", 90)
    private val b = a.copy(origin = liveOrigin("b"), addon = "Beta")
    private val scope = LiveSession().scope(2)
    private val legacy = stringPreferencesKey("channel_lists_v1")

    @Test fun confirmationMergesLocalEditsExactlyOnceAndKeepsOriginal() {
        val raw = Json.encodeToString(LiveTvLists(listOf(a), listOf(b)))
        val saved = mutablePreferencesOf(legacy to raw)
        assertEquals(LiveImport.CONFIRM, LiveLocal.read(saved, scope, 100).migration)
        LiveLocal.edit(saved, scope, 100) { it.toggle(b) }
        val interrupted = saved.toMutablePreferences()
        assertTrue(LiveLocal.edit(interrupted, scope, 100, true) { it })
        assertEquals(LiveImport.CONFIRM, LiveLocal.read(saved, scope, 100).migration)
        assertTrue(LiveLocal.edit(saved, scope, 100, true) { it })
        assertEquals(interrupted, saved)
        assertEquals(listOf(b.key,a.key), LiveLocal.read(saved, scope, 100).lists.favorites.map { it.key })
        LiveLocal.edit(saved, scope, 100) { it.toggle(a) }
        LiveLocal.edit(saved, scope, 100, true) { it }
        assertEquals(listOf(b.key), LiveLocal.read(saved, scope, 100).lists.favorites.map { it.key })
        assertEquals(raw, saved[legacy])
        val foreign = scope.copy(account = "other", binding = "other")
        assertEquals(LiveShelf(LiveTvLists(), LiveImport.NONE, true), LiveLocal.read(saved, foreign, 100))
    }

    @Test fun corruptedFutureAndPrivateDocumentsCannotReplaceTheOriginal() {
        for (value in listOf("?", """{"version":42}""", """{"recent":[null]}""")) {
            val saved = mutablePreferencesOf(scope.key to value)
            assertFalse(LiveLocal.edit(saved, scope, 100) { it.toggle(a) })
            assertEquals(value, saved[scope.key])
        }
        for (secret in listOf("https://localhost/file", "cookie: abc", "authorization=b", "127.0.0.1",
            "2001:db8::1", "Bearer private", "secret=private", "bad\nname", "x".repeat(513))) {
            val rejected = a.copy(title = secret)
            val saved = mutablePreferencesOf(legacy to Json.encodeToString(LiveTvLists(listOf(rejected))))
            assertFalse(rejected.safeToSave())
            assertEquals(LiveImport.UNREADABLE, LiveLocal.read(saved, scope, 100).migration)
            assertTrue(LiveLocal.edit(saved, scope, 100) { it.toggle(b) })
            assertEquals(listOf(b.key), LiveLocal.read(saved, scope, 100).lists.favorites.map { it.key })
        }
        val unknown = mutablePreferencesOf(stringPreferencesKey("live_schema") to "3")
        assertFalse(LiveLocal.edit(unknown, scope, 100) { it.toggle(a) })
    }

    @Test fun sameIndexRecreatedAndOldSessionCannotReadOrReplaceData() {
        val sessions = LiveSessions()
        sessions.login("official", "user")
        sessions.bind(sessions.state.value, mapOf(2 to ("parent" to "uuid1")))
        val old = sessions.state.value
        val saved = mutablePreferencesOf()
        LiveLocal.edit(saved, old.scope(2), 100) { it.toggle(a) }
        sessions.bind(old, mapOf(2 to ("parent" to "uuid2")))
        sessions.bind(old, old.bindings.mapValues { "parent" to "uuid1" })
        assertTrue(LiveLocal.read(saved, sessions.state.value.scope(2), 100).lists.favorites.isEmpty())
        sessions.invalidate()
        sessions.login("official", "user")
        sessions.bind(old, mapOf(2 to ("parent" to "uuid1")))
        assertTrue(sessions.state.value.bindings.isEmpty())
        assertNotEquals(old.scope(2), sessions.state.value.scope(2))
        sessions.login("other-service", "user")
        assertNotEquals(old.account, sessions.state.value.account)
        assertNotEquals(a.origin, liveOrigin("a?config=other"))
    }

    @Test fun restoredBackupRequiresLegacyConfirmationAndKeepsAccountIsolation() {
        val backup = mutablePreferencesOf(legacy to Json.encodeToString(LiveTvLists(listOf(a))))
        val restored = LiveLocal.recovered(backup).toMutablePreferences()
        assertEquals(LiveImport.CONFIRM, LiveLocal.read(restored, scope, 100).migration)
        assertTrue(LiveLocal.edit(restored, scope, 100, claim = true) { it })
        val old = LiveLocal.recovered(restored)
        assertEquals(LiveImport.RESTORED, LiveLocal.read(old, scope, 100).migration)
        assertEquals(a, LiveLocal.read(old, scope, 100).lists.favorites.single())
        assertTrue(LiveLocal.read(old, scope.copy(binding = "other"), 100).lists.favorites.isEmpty())
        assertEquals(LiveImport.UNREADABLE, LiveLocal.read(LiveLocal.recovered(null), scope, 100).migration)
        assertEquals(LiveImport.NONE, LiveLocal.read(emptyPreferences(), scope, 100).migration)
    }

    @Test fun logoutDrainsBackupsAndRejectsLatePlayerEdits() = runBlocking {
        val dir = Files.createTempDirectory("live-logout").toFile()
        val context = io.mockk.mockk<android.content.Context>(relaxed = true) {
            io.mockk.every { applicationContext } returns this
            io.mockk.every { filesDir } returns dir
        }
        val factory = ProfileDataStoreFactory(context)
        factory.liveSessions.login("official", "one")
        val account = factory.liveSessions.state.value
        val original = account.scope(2)
        val store = factory.get(2, LiveTvLists.FEATURE)
        store.edit { check(LiveLocal.edit(it, original, 101) { lists -> lists.toggle(a) }) }
        withTimeout(5000) { while (dir.walk().none { it.name.endsWith(".bak") }) delay(10) }
        factory.clearProfileScopedData()
        factory.liveSessions.login("official", "two")
        assertFalse(factory.editLive(original) { it.watched(a) })
        assertTrue(dir.walk().none { it.name.startsWith("live_tv") })
        dir.deleteRecursively()
        Unit
    }

    @Test fun automaticReturnDoesNotPromoteAndFutureClockCannotWin() {
        val visit = LiveVisit(a)
        val first = visit.confirm(a.origin, a.addon, true, true, 25)!!
        val second = visit.confirm(b.origin, b.addon, true, true, 26)!!
        assertNull(visit.confirm(a.origin, a.addon, true, true, 27))
        assertNotNull(LiveVisit(a).confirm(a.origin, a.addon, true, true, 28))
        val data = mutablePreferencesOf(scope.key to Json.encodeToString(
            LiveTvLists(recent = listOf(first.copy(accessed = Long.MAX_VALUE), second))))
        assertEquals(second, LiveLocal.read(data, scope, 100).lists.recent.first())
        assertEquals(listOf(second,first), LiveTvLists.ordered(listOf(second,first,first.copy(accessed=1))))
    }

    // Isolated contract. No production RPC or credentials. The same local merge and storage are exercised.
    @Serializable private data class Change(val id: String, val channel: LiveChannel, val save: Boolean, val base: Long)
    private data class Version(val change: Change, val revision: Long)
    private class Service {
        var authorized = "owner/profile"
        val state = mutableMapOf<String, Version>()
        private val replies = mutableMapOf<String, Pair<Change, Version>>()
        fun send(actor: String, change: Change): Version {
            require(actor == authorized && change.channel.safeToSave())
            val token = "$actor/${change.id}"
            replies[token]?.let { require(it.first == change); return it.second }
            val prior = state[change.channel.key]
            val revision = prior?.revision ?: 0
            val accepted = revision == change.base || (!change.save && prior?.change?.save == true &&
                prior.change.base == change.base)
            val result = if (accepted) Version(change, revision + 1).also { state[change.channel.key] = it }
                else checkNotNull(prior)
            replies[token] = change to result
            return result
        }
    }

    @Test fun twoIndependentStoresReplayLostConfirmationAndKeepTombstones() = runBlocking {
        val server = Service()
        val actor = server.authorized
        val dir = Files.createTempDirectory("live-contract").toFile()
        val pending = stringPreferencesKey("operation")
        val job = SupervisorJob()
        fun device(name: String, parent: Job) = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(parent + Dispatchers.IO)) { File(dir, "$name.preferences_pb") }
        val oldJob = SupervisorJob()
        try {
            val room = device("room", oldJob)
            val other = device("other", job)
            val add = Change("a", a, true, 0)
            room.edit {
                assertTrue(LiveLocal.edit(it, scope, 100) { lists -> lists.toggle(a) })
                it[pending] = Json.encodeToString(add)
            }
            val lost = server.send(actor, add)
            oldJob.cancelAndJoin()
            val resumed = device("room", job)
            val operation = Json.decodeFromString<Change>(checkNotNull(resumed.data.first()[pending]))
            assertEquals(lost, server.send(actor, operation))
            assertTrue(runCatching { server.send(actor, operation.copy(save=false)) }.isFailure)
            other.edit { LiveLocal.edit(it, scope, 100) { lists -> lists.toggle(lost.change.channel) } }
            assertEquals(a.key, LiveLocal.read(other.data.first(), scope, 100).lists.favorites.single().key)
            val removed = server.send(actor, Change("b", a, false, lost.revision))
            assertFalse(removed.change.save)
            assertFalse(server.send(actor, Change("offline", a, true, 1)).change.save)
            resumed.edit {
                LiveLocal.edit(it, scope, 100) { lists -> lists.copy(favorites = lists.favorites.filterNot { c -> c.key == removed.change.channel.key }) }
                it.remove(pending)
            }
            assertTrue(LiveLocal.read(resumed.data.first(), scope, 100).lists.favorites.isEmpty())
            val restored = server.send(actor, Change("new", a, true, removed.revision))
            assertTrue(restored.change.save)
            assertTrue(server.send(actor, Change("late", a, false, 1)).change.save)
            assertTrue(runCatching { server.send("other/profile", add) }.isFailure)
            server.authorized = "owner/recreated"
            assertTrue(runCatching { server.send(actor, operation) }.isFailure)
        } finally {
            oldJob.cancelAndJoin()
            job.cancelAndJoin()
            dir.deleteRecursively()
        }
    }

    @Test fun concurrentRemovalWinsRegardlessOfDeliveryOrderAndOtherOriginsSurvive() {
        val operations = listOf(Change("1", a, true, 0), Change("2", a, false, 0), Change("3", b, true, 0))
        for (first in operations) for (second in operations - first) {
            val server = Service()
            (listOf(first,second) + (operations - first - second)).forEach { server.send(server.authorized, it) }
            assertFalse(server.state.getValue(a.key).change.save)
            assertTrue(server.state.getValue(b.key).change.save)
        }
    }
}
