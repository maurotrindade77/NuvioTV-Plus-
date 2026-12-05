package com.nuvio.tv.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackHttpModePreferenceTest {
    @Test fun `an absent or invalid key opens in ASK without deleting other player settings`() = runBlocking {
        PlaybackHttpModeFixture().use { fixture ->
            assertEquals(PlaybackHttpMode.ASK, fixture.preferences.awaitPolicy().mode)
            val original = preferencesOf(stringPreferencesKey("media_http_mode") to "legacy", stringPreferencesKey("aspect_mode") to "FIT")
            val store = PlaybackHttpModeStore(initial = original)
            val preference = PlaybackHttpModePreference(store, fixture.scope)
            assertEquals(PlaybackHttpMode.ASK, preference.awaitPolicy().mode)
            assertEquals("FIT", store.data.first()[stringPreferencesKey("aspect_mode")])
        }
    }

    @Test fun `read failures permit only ASK and a later successful read restores the saved mode`() = runTest {
        val store = PlaybackHttpModeStore(stored = "ALLOW", readFailed = true)
        val preferences = PlaybackHttpModePreference(store, backgroundScope)
        runCurrent()
        assertEquals(PlaybackHttpMode.ASK, preferences.awaitPolicy().mode)
        assertTrue(preferences.state.value.readFailed)
        store.readFailed = false
        preferences.retryRead()
        runCurrent()
        assertEquals(PlaybackHttpMode.ALLOW, preferences.awaitPolicy().mode)
        assertFalse(preferences.state.value.readFailed)
    }

    @Test fun `failed saves preserve the active policy and another tap cannot overtake a pending write`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = PlaybackHttpModeStore(writeGate = gate, writeFailed = true)
        val preferences = PlaybackHttpModePreference(store, backgroundScope)
        runCurrent()
        val original = preferences.awaitPolicy()
        preferences.save(PlaybackHttpMode.ALLOW)
        assertTrue(preferences.state.value.saving)
        preferences.save(PlaybackHttpMode.BLOCK)
        runCurrent()
        assertSame(original, preferences.state.value.policy)
        gate.complete(Unit)
        runCurrent()
        assertFalse(preferences.state.value.saving)
        assertTrue(preferences.state.value.saveFailed)
        assertSame(original, preferences.state.value.policy)
        assertEquals(1, store.writes)
        store.writeFailed = false
        preferences.save(PlaybackHttpMode.BLOCK)
        runCurrent()
        assertEquals(PlaybackHttpMode.BLOCK, preferences.awaitPolicy().mode)
        assertFalse(preferences.state.value.saveFailed)
        assertEquals(2, store.writes)
    }
}

internal class PlaybackHttpModeFixture : Closeable {
    private val directory = Files.createTempDirectory("local-http-mode").toFile()
    lateinit var scope: CoroutineScope
        private set
    lateinit var preferences: PlaybackHttpModePreference
        private set
    private lateinit var store: DataStore<Preferences>

    init { open() }

    private fun open() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        store = PreferenceDataStoreFactory.create(scope = scope) { File(directory, "local.preferences_pb") }
        preferences = PlaybackHttpModePreference(store, scope)
    }

    suspend fun save(mode: PlaybackHttpMode) {
        withTimeout(5_000) {
            preferences.awaitPolicy()
            preferences.save(mode)
            val applied = preferences.state.first { !it.saving }
            assertFalse(applied.saveFailed)
            assertEquals(mode, applied.policy?.mode)
        }
    }

    suspend fun reopen() {
        checkNotNull(scope.coroutineContext[Job]).cancelAndJoin()
        open()
    }

    suspend fun changeUnrelatedPreference() {
        store.edit { it[booleanPreferencesKey("transparent_letterbox")] = true }
    }

    override fun close() {
        runBlocking { checkNotNull(scope.coroutineContext[Job]).cancelAndJoin() }
        directory.deleteRecursively()
    }
}

internal class PlaybackHttpModeStore(
    stored: String? = null,
    initial: Preferences = stored?.let { preferencesOf(stringPreferencesKey("media_http_mode") to it) } ?: emptyPreferences(),
    private val readGate: CompletableDeferred<Unit>? = null,
    private val writeGate: CompletableDeferred<Unit>? = null,
    var readFailed: Boolean = false,
    var writeFailed: Boolean = false,
) : DataStore<Preferences> {
    private val values = MutableStateFlow(initial)
    var writes = 0
        private set
    override val data: Flow<Preferences> = flow {
        readGate?.await()
        if (readFailed) throw IOException("Read failed")
        emitAll(values)
    }

    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
        writes++
        writeGate?.await()
        if (writeFailed) throw IOException("Write failed")
        return transform(values.value).also { values.value = it }
    }
}
