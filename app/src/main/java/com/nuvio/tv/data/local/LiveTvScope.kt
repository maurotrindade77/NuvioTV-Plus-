package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json

/** The index selects a file, never the remote identity. No identifier is sent to a server. */
internal data class LiveScope(val profile: Int, val account: String, val binding: String, val generation: Long) {
    val routeKey get() = liveOrigin("$profile/$account/$binding/$generation")
    val key = stringPreferencesKey("channel_lists_v2_$binding")
    val unverified = stringPreferencesKey("channel_lists_v2_$account")
}

internal data class LiveSession(
    val account: String = "guest",
    val bindings: Map<Int, String> = emptyMap(),
    val generation: Long = 0,
) {
    fun scope(profile: Int) = LiveScope(profile, account, bindings[profile] ?: account, generation)
}

internal class LiveSessions {
    val state = MutableStateFlow(LiveSession())

    fun login(service: String, user: String) {
        val account = liveOrigin("$service\u0000$user")
        state.update { if (it.account == account) it else LiveSession(account, generation = it.generation + 1) }
    }

    fun bind(expected: LiveSession, profiles: Map<Int, Pair<String, String>>) {
        if (expected.account == "guest") return
        val ids = profiles.filterValues { (owner, uuid) -> owner.isNotBlank() && uuid.isNotBlank() }
            .mapValues { (_, ids) -> liveOrigin("${expected.account}\u0000${ids.first}\u0000${ids.second}") }
        state.compareAndSet(expected, expected.copy(bindings = ids))
    }

    fun invalidate(profile: Int? = null) {
        state.update {
            if (profile == null) LiveSession(generation = it.generation + 1)
            else it.copy(bindings = it.bindings - profile, generation = it.generation + 1)
        }
    }
}

internal enum class LiveImport { NONE, CONFIRM, UNREADABLE, RESTORED }
internal data class LiveShelf(val lists: LiveTvLists, val migration: LiveImport, val writable: Boolean)

/** Preserve the original bytes. Only an explicit confirmation can claim unbound data. */
internal object LiveLocal {
    private val legacy = stringPreferencesKey("channel_lists_v1")
    private val claimed = stringPreferencesKey("channel_lists_v1_claim")
    private val recovery = stringPreferencesKey("live_restored")
    fun recovered(old: Preferences?): Preferences =
        (old ?: androidx.datastore.preferences.core.emptyPreferences()).toMutablePreferences().apply {
            this[recovery] = if (old == null) "damaged" else "backup"
        }

    private val format = stringPreferencesKey("live_schema")
    private val migrationJson = Json { ignoreUnknownKeys = false }

    private fun decode(raw: String, now: Long): LiveTvLists? {
        if (raw.length > 4_000_000) return null
        return runCatching {
            val value = migrationJson.decodeFromString<LiveTvLists>(raw)
            require(value.favorites.size <= 5000 && value.recent.size <= 5000)
            require(value.favorites.all { it.safeToSave() } && value.recent.all { it.safeToSave() })
            value.copy(favorites = value.favorites.distinctBy { it.key },
                recent = LiveTvLists.ordered(value.recent.map { if (it.accessed > now) it.copy(accessed = 0) else it }))
        }.getOrNull()
    }

    private fun candidates(p: Preferences, scope: LiveScope) = buildList {
        if (p[claimed] == null && p[legacy] != null) add(legacy)
        if (scope.key != scope.unverified && p[scope.unverified] != null) add(scope.unverified)
    }

    fun read(p: Preferences, scope: LiveScope, now: Long): LiveShelf {
        val raw = p[scope.key]
        val current = if (raw == null) LiveTvLists() else decode(raw, now)
        if (current == null || (p[format] ?: "2") != "2") {
            return LiveShelf(LiveTvLists(), LiveImport.UNREADABLE, false)
        }
        val pending = candidates(p, scope).map { decode(checkNotNull(p[it]), now) }
        val status = when {
            pending.any { it != null && it != LiveTvLists() } -> LiveImport.CONFIRM
            pending.any { it == null } || p[recovery] == "damaged" -> LiveImport.UNREADABLE
            p[recovery] == "backup" -> LiveImport.RESTORED
            else -> LiveImport.NONE
        }
        return LiveShelf(current, status, true)
    }

    fun edit(p: MutablePreferences, scope: LiveScope, now: Long, claim: Boolean = false,
             transform: (LiveTvLists) -> LiveTvLists): Boolean {
        val before = read(p, scope, now)
        if (!before.writable) return false
        var value = before.lists
        val imported = mutableListOf<Preferences.Key<String>>()
        if (claim) for (key in candidates(p, scope)) {
            val old = decode(checkNotNull(p[key]), now) ?: continue
            value = LiveTvLists((value.favorites + old.favorites).distinctBy { it.key },
                LiveTvLists.ordered(value.recent + old.recent))
            imported.add(key)
        }
        val encoded = Json.encodeToString(transform(value))
        if (decode(encoded, now) == null) return false
        p[scope.key] = encoded
        p[format] = "2"
        for (key in imported) {
            if (key == legacy) p[claimed] = scope.binding
            else {
                p[stringPreferencesKey("archived_${scope.binding}_${liveOrigin(checkNotNull(p[key]))}")] = checkNotNull(p[key])
                p.remove(key)
            }
        }
        return true
    }
}

// Anchor once per process. Network time is read from Android's existing cache only.
private val clockBase by lazy {
    val now = if (android.os.Build.VERSION.SDK_INT >= 33) {
        runCatching { android.os.SystemClock.currentNetworkTimeClock().millis() }.getOrNull()
    } else null
    (now ?: System.currentTimeMillis()) - android.os.SystemClock.elapsedRealtime()
}
internal fun liveTime() = clockBase + android.os.SystemClock.elapsedRealtime()
