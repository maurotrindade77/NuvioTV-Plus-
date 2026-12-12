package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest

internal fun liveOrigin(baseUrl: String): String = MessageDigest.getInstance("SHA-256")
    .digest(baseUrl.toByteArray()).joinToString("") { "%02x".format(it) }

@Serializable
internal data class LiveChannel(
    val origin: String,
    val type: String,
    val id: String,
    val title: String,
    val addon: String,
    val accessed: Long = 0,
) {
    val key get() = "$origin:${type.length}:$type:$id"

    fun safeToSave() = origin.matches(Regex("[a-f0-9]{64}")) &&
        listOf(type, id, title, addon).all { it.isNotBlank() && it.length <= 512 && !privateValue.containsMatchIn(it) }

    companion object {
        private val privateValue = Regex("""(?i)://|[?&][^ ]+=|(?:token|secret|password|authorization|api[_-]?key)\s*[:=]|bearer\s""")
    }
}

@Serializable
internal data class LiveTvLists(
    val favorites: List<LiveChannel> = emptyList(),
    val recent: List<LiveChannel> = emptyList(),
) {
    fun toggle(item: LiveChannel): LiveTvLists {
        if (!item.safeToSave()) return this
        val rest = favorites.filterNot { it.key == item.key }
        return copy(favorites = if (rest.size < favorites.size) rest else listOf(item.copy(accessed = 0)) + rest)
    }

    fun watched(item: LiveChannel): LiveTvLists {
        if (!item.safeToSave()) return this
        val counts = mutableMapOf<String, Int>()
        val sorted = (listOf(item) + recent).sortedByDescending { it.accessed }.distinctBy { it.key }
        return copy(recent = sorted.filter { counts.merge(it.origin, 1, Int::plus)!! <= 10 })
    }

    fun visible(favorite: Boolean, filter: String?): List<LiveChannel> {
        val items = if (favorite) favorites else recent
        val matching = items.filter { filter == null || it.origin == filter }
        return if (favorite) matching else matching.take(10)
    }

    companion object {
        const val FEATURE = "live_tv"
        private val key = stringPreferencesKey("channel_lists_v1")

        fun read(data: Preferences): LiveTvLists =
            data[key]?.let { runCatching { Json.decodeFromString<LiveTvLists>(it) }.getOrNull() } ?: LiveTvLists()

        fun update(data: MutablePreferences, change: (LiveTvLists) -> LiveTvLists) {
            data[key] = Json.encodeToString(change(read(data)))
        }
    }
}

/** One entry per explicit opening and confirmed origin, even across automatic prepares. */
internal class LiveVisit(private val channel: LiveChannel) {
    private var confirmed: String? = null

    fun confirm(origin: String?, addon: String?, active: Boolean, live: Boolean, now: Long): LiveChannel? {
        if (!active || !live || origin == null || confirmed == origin) return null
        val name = addon?.takeIf { it.isNotBlank() } ?: channel.addon.takeIf { channel.origin == origin } ?: return null
        confirmed = origin
        return channel.copy(origin = origin, addon = name, accessed = now)
    }
}
