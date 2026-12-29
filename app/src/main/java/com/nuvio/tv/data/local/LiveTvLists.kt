package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import kotlinx.serialization.Serializable
import java.security.MessageDigest

internal fun liveOrigin(baseUrl: String): String = MessageDigest.getInstance("SHA-256")
    .digest(baseUrl.toByteArray()).toHexString()

@Serializable
internal data class LiveChannel(
    val origin: String,
    val type: String,
    val id: String,
    val title: String,
    val addon: String,
    val accessed: Long = 0,
    val shortcutProfile: Int? = null, // navigation only, stripped before recording a visit
    val routeScope: String? = null,
    val openedAt: Long = 0,
) {
    fun navigate(scope: LiveScope, now: Long) = copy(routeScope = scope.routeKey, openedAt = now)
    fun stored() = copy(shortcutProfile = null, routeScope = null, openedAt = 0)
    val key get() = "$origin:${type.length}:$type:$id"

    fun safeToSave() = accessed >= 0 && validOrigin.matches(origin) &&
        listOf(type, id, title, addon).all { it.isNotBlank() && it.length <= 512 && !privateValue.containsMatchIn(it) }

    companion object {
        private val validOrigin = Regex("[a-f0-9]{64}")
        private val privateValue = Regex("""(?i)://|%3a%2f%2f|[?&][^ ]+=|(?:token|secret|password|authorization|cookie|referer|api[_-]?key)\s*[:=]|bearer\s|\b(?:\d{1,3}\.){3}\d{1,3}\b|(?:[\da-f]{0,4}:){3,}|::[\da-f]+|\p{Cc}|eyJ[\w-]+\.[\w-]+\.""")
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
        return copy(favorites = if (rest.size < favorites.size) rest else listOf(item.stored().copy(accessed = 0)) + rest)
    }

    fun watched(item: LiveChannel): LiveTvLists {
        if (!item.safeToSave()) return this
        return copy(recent = ordered(listOf(item.stored()) + recent))
    }

    fun visible(favorite: Boolean, filter: String?): List<LiveChannel> {
        val items = if (favorite) favorites else recent
        val matching = items.filter { filter == null || it.origin == filter }
        return if (favorite) matching else matching.take(10)
    }

    companion object {
        const val FEATURE = "live_tv"
        fun ordered(items: List<LiveChannel>): List<LiveChannel> {
            val counts = mutableMapOf<String, Int>()
            return items.sortedWith(compareByDescending<LiveChannel> { it.accessed }.thenBy { it.key })
                .distinctBy { it.key }.filter { counts.merge(it.origin, 1, Int::plus)!! <= 10 }
        }

        // A device without an account has a separate, local namespace.
        fun read(data: Preferences) = LiveLocal.read(data, LiveSession().scope(1), liveTime()).lists

        fun update(data: MutablePreferences, change: (LiveTvLists) -> LiveTvLists) =
            LiveLocal.edit(data, LiveSession().scope(1), liveTime(), transform = change)
    }
}

/** One entry per explicit opening and confirmed origin, even across automatic prepares. */
internal class LiveVisit(private val channel: LiveChannel) {
    val safeTitle get() = channel.title.takeIf { channel.safeToSave() }
    private val confirmed = mutableSetOf<String>()

    fun confirm(origin: String?, addon: String?, active: Boolean, live: Boolean, now: Long): LiveChannel? {
        if (!active || !live || origin == null || origin in confirmed) return null
        val name = addon?.takeIf { it.isNotBlank() } ?: channel.addon.takeIf { channel.origin == origin } ?: return null
        confirmed.add(origin)
        return channel.copy(origin = origin, addon = name, accessed = now)
    }
}
