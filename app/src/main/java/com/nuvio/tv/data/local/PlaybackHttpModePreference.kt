package com.nuvio.tv.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch

internal enum class PlaybackHttpMode { BLOCK, ASK, ALLOW }

/** Identity changes on every saved change, even across ALLOW → BLOCK → ALLOW. */
internal class PlaybackHttpPolicy(val mode: PlaybackHttpMode)

internal data class PlaybackHttpModeState(
    val policy: PlaybackHttpPolicy? = null,
    val reading: Boolean = true,
    val saving: Boolean = false,
    val readFailed: Boolean = false,
    val saveFailed: Boolean = false,
)

/** One writer for the device-local key. Writes outlive the settings surface that starts them. */
internal class PlaybackHttpModePreference(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
) {
    private val key = stringPreferencesKey("media_http_mode")
    private val mutableState = MutableStateFlow(PlaybackHttpModeState())
    val state = mutableState.asStateFlow()

    init {
        scope.launch { read() }
    }

    suspend fun awaitPolicy(): PlaybackHttpPolicy {
        state.mapNotNull { it.policy }.first()
        return checkNotNull(state.value.policy)
    }

    fun retryRead() {
        val previous = state.value
        if (!previous.readFailed || !mutableState.compareAndSet(previous, previous.copy(reading = true, readFailed = false))) return
        scope.launch { read() }
    }

    private suspend fun read() {
        mutableState.value = try {
            val stored = store.data.first()[key]
            val mode = PlaybackHttpMode.entries.firstOrNull { it.name == stored } ?: PlaybackHttpMode.ASK
            PlaybackHttpModeState(policy = PlaybackHttpPolicy(mode), reading = false)
        } catch (_: IOException) {
            val fallback = state.value.policy ?: PlaybackHttpPolicy(PlaybackHttpMode.ASK)
            PlaybackHttpModeState(policy = fallback, reading = false, readFailed = true)
        }
    }

    fun save(mode: PlaybackHttpMode) {
        val previous = state.value
        if (previous.policy == null || previous.reading || previous.saving || previous.readFailed || previous.policy.mode == mode) return
        if (!mutableState.compareAndSet(previous, previous.copy(saving = true, saveFailed = false))) return
        scope.launch {
            mutableState.value = try {
                store.edit { it[key] = mode.name }
                PlaybackHttpModeState(policy = PlaybackHttpPolicy(mode), reading = false)
            } catch (_: IOException) {
                previous.copy(saveFailed = true)
            }
        }
    }
}
