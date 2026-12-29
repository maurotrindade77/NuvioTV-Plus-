package com.nuvio.tv.data.local

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.domain.model.*
import com.nuvio.tv.domain.repository.AddonRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*

internal fun channelType(type: String) = type.trim().lowercase() in setOf("channel", "live", "livetv", "tvchannel")

internal data class ChannelShelf(
    val scope: LiveScope? = null,
    val favorites: List<LiveChannel> = emptyList(),
    val origins: Map<String, Addon> = emptyMap(),
    val linked: Set<String> = emptySet(),
    val writable: Boolean = false,
) {
    fun resolve(base: String?, type: String, id: String, title: String): LiveChannel? {
        val origin = base?.takeIf(String::isNotBlank)?.let(::liveOrigin) ?: return null
        val addon = origins[origin] ?: return null
        return LiveChannel(origin, type, id, title, addon.displayName).takeIf { it.safeToSave() }
    }
}

internal fun LiveTvLists.withFavorite(item: LiveChannel, desired: Boolean): LiveTvLists =
    if (favorites.any { it.key == item.key } == desired) this else toggle(item)

internal val LiveScope.links get() =
    androidx.datastore.preferences.core.stringSetPreferencesKey("channel_links_v1_" + binding)

// UI projections never write a second list to the library or a tracking service.
@Singleton
class ChannelFavorites @Inject constructor(
    private val profiles: ProfileManager,
    private val factory: ProfileDataStoreFactory,
    private val addons: AddonRepository,
    private val servers: ServerCatalog,
) {
    internal fun current() = factory.liveSessions.state.value.scope(profiles.activeProfileId.value)

    private fun origins() = combine(addons.getInstalledAddons(), servers.searchAddons) { installed, server ->
        (installed + server).enabledAddons().associateBy { liveOrigin(it.baseUrl) }
    }.distinctUntilChanged()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    internal fun observe() = combine(profiles.activeProfileId, factory.liveSessions.state) { id, session ->
        session.scope(id)
    }.distinctUntilChanged().flatMapLatest { scope ->
        combine(factory.get(scope.profile, LiveTvLists.FEATURE).data.map { prefs ->
            val live = LiveLocal.read(prefs, scope, liveTime())
            ChannelShelf(scope, live.lists.favorites, linked = prefs[scope.links].orEmpty(), writable = live.writable)
        }.distinctUntilChanged(), origins()) { shelf, available -> shelf.copy(origins = available) }
            .onStart { emit(ChannelShelf()) }
            .catch { emit(ChannelShelf(scope)) }
            .flowOn(Dispatchers.Default)
    }.buffer(0).map { if (it.scope == current()) it else ChannelShelf() }

    internal suspend fun set(scope: LiveScope?, item: LiveChannel, desired: Boolean, link: String? = null): Boolean {
        if (scope == null || current() != scope || !item.safeToSave()) return false
        return try {
            if (desired && item.origin !in origins().first()) return false
            factory.editChannel(scope, item, desired, link) { current() == scope }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }
}
