package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class SavedLivePlaybackSession(
    val id: String,
    val startedAtEpochMs: Long?,
    val endedAtEpochMs: Long?,
    val durationMs: Long?,
    val closed: Boolean,
    val rebuffers: Int,
    val errors: Int,
    val trace: String,
    val dns: List<com.nuvio.tv.ui.screens.player.PlaybackDnsSummary> = emptyList(),
)

internal object LivePlaybackSessions {
    private const val LIMIT = 3
    private val historyKey = stringPreferencesKey("live_playback_sessions_v2")
    private val legacyKey = stringPreferencesKey("last_live_playback_trace_v1")
    private val duration = Regex("""\belapsedMs=(\d+)\b""")

    fun read(prefs: Preferences): List<SavedLivePlaybackSession> = read(prefs[historyKey], prefs[legacyKey])

    private fun read(saved: String?, legacy: String?): List<SavedLivePlaybackSession> {
        if (saved != null) {
            return runCatching { Json.decodeFromString<List<SavedLivePlaybackSession>>(saved) }
                .getOrDefault(emptyList()).take(LIMIT)
        }
        if (legacy.isNullOrBlank() || !legacy.startsWith("live-session ")) return emptyList()
        val header = legacy.lineSequence().first()
        return listOf(SavedLivePlaybackSession(
            "legacy-c13", null, null, duration.find(header)?.groupValues?.get(1)?.toLongOrNull(),
            "closed=true" in header,
            legacy.lineSequence().count { " rebuffer-start " in it },
            legacy.lineSequence().count { " player-error " in it },
            legacy,
        ))
    }

    fun clear(prefs: MutablePreferences) {
        prefs.remove(historyKey)
        prefs.remove(legacyKey)
    }

    fun save(prefs: MutablePreferences, completed: SavedLivePlaybackSession) {
        if (!completed.closed) return
        val current = read(prefs)
        if (current.any { it.id == completed.id }) return
        val next = (current + completed).sortedByDescending { it.endedAtEpochMs ?: Long.MIN_VALUE }.take(LIMIT)
        prefs[historyKey] = Json.encodeToString(next)
        prefs.remove(legacyKey)
    }
}
