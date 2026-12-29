package com.nuvio.tv.ui.screens.livetv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nuvio.tv.data.local.LiveScope
import com.nuvio.tv.data.local.LiveLocal
import com.nuvio.tv.data.local.LiveImport
import com.nuvio.tv.data.local.liveTime
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.poster.CustomPosterScreen
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.LiveChannel
import com.nuvio.tv.data.local.LiveTvLists
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.local.liveOrigin
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.domain.model.*
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

internal data class TvCatalog(val origin: String, val addon: Addon, val descriptor: CatalogDescriptor) {
    val key = "$origin:${descriptor.apiType}:${descriptor.id}"
    private val genre = descriptor.extra.firstOrNull { it.name.equals("genre", true) }
    val required = genre?.isRequired == true || descriptor.extraRequired.any { it.equals("genre", true) }
    val categories = genre?.options.orEmpty().filter(String::isNotBlank).distinct()
    val initial = if (required) genre?.defaultValue?.takeIf { it in categories } ?: categories.firstOrNull() else null
    val label = "${descriptor.name} · ${addon.displayName}"
}

internal fun tvCatalogs(origins: Map<String, Addon>) = origins.flatMap { (origin, addon) ->
    addon.catalogs.filter {
        addon.enabled && it.apiType.lowercase() in setOf("tv", "channel") && !it.isSearchOnlyCatalog() &&
            (it.extraRequired + it.extra.filter { arg -> arg.isRequired }.map { arg -> arg.name })
                .all { name -> name.equals("genre", true) }
    }.map { TvCatalog(origin, addon, it) }
}.distinctBy { it.key }

internal data class TvGuide(
    val profile: Int,
    val origins: Map<String, Addon> = emptyMap(),
    val catalogs: List<TvCatalog> = emptyList(),
    val catalog: TvCatalog? = null,
    val category: String? = null,
    val row: CatalogRow? = null,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val lists: LiveTvLists = LiveTvLists(),
    val saveFailed: Boolean = false,
    val scope: LiveScope? = null,
    val migration: LiveImport = LiveImport.NONE,
    val visited: List<ChannelHit> = emptyList(),
    val searchable: List<TvCatalog> = emptyList(),
    val search: ChannelSearch = ChannelSearch(),
)

internal fun TvGuide.completeSearch(pending: ChannelSearch, result: CatalogRow?, hits: List<ChannelHit>?): TvGuide {
    val target = pending.catalog ?: return this
    if (search !== pending || !pending.loading || origins[target.origin] != target.addon || target !in searchable) return this
    return copy(search = pending.copy(results = result ?: pending.results, loading = false, failed = result == null),
        visited = if (result == null || hits == null) visited else rememberChannels(
            hits.filter { it.channel.origin == target.origin && it.channel.safeToSave() }, visited))
}

@HiltViewModel
internal class LiveTvViewModel @Inject constructor(
    private val profiles: ProfileManager,
    private val factory: ProfileDataStoreFactory,
    private val addons: AddonRepository,
    private val servers: ServerCatalog,
    private val repository: CatalogRepository,
) : ViewModel() {
    var guide by mutableStateOf(TvGuide(profiles.activeProfileId.value))
        private set
    private var fetch: Job? = null
    private var searchJob: Job? = null
    private var discovery: Job? = null
    private var generation = 0L

    init {
        viewModelScope.launch {
            combine(profiles.activeProfileId, factory.liveSessions.state) { id, session -> session.scope(id) }
                .distinctUntilChanged().collectLatest { scope ->
                val profile = scope.profile
                generation++
                fetch?.cancel()
                searchJob?.cancel()
                guide = TvGuide(profile, scope = scope)
                discover()
                factory.get(profile, LiveTvLists.FEATURE).data.map { LiveLocal.read(it, scope, liveTime()) }
                    .flowOn(kotlinx.coroutines.Dispatchers.Default)
                    .catch { guide = guide.copy(saveFailed = true) }
                    .collect { guide = guide.copy(lists = it.lists, migration = it.migration, saveFailed = !it.writable) }
            }
        }
    }

    private fun discover() {
        discovery?.cancel()
        discovery = viewModelScope.launch {
            combine(addons.getInstalledAddons(), servers.searchAddons) { installed, server ->
                (installed + server).enabledAddons().associateBy { liveOrigin(it.baseUrl) }
            }.distinctUntilChanged().catch { guide = guide.copy(loading = false, failed = true) }
                .collect { origins ->
                    val catalogs = tvCatalogs(origins)
                    val previous = guide.catalog
                    val current = catalogs.find { it.key == previous?.key } ?: catalogs.firstOrNull()
                    searchJob?.cancel()
                    val searchable = searchCatalogs(origins)
                    val target = searchable.find { it.key == guide.search.catalog?.key }
                        ?: searchable.find { it.key == current?.key } ?: searchable.firstOrNull()
                    guide = guide.copy(
                        origins = origins, catalogs = catalogs, searchable = searchable,
                        search = ChannelSearch(guide.search.query, target, target?.initial),
                        visited = guide.visited.filter { it.channel.origin in origins }
                    )
                    if (current == null || current.key != previous?.key || current.descriptor != previous.descriptor) {
                        select(current, current?.initial)
                    } else {
                        guide = guide.copy(catalog = current)
                    }
                }
        }
    }

    fun select(catalog: TvCatalog?, category: String?) {
        generation++
        fetch?.cancel()
        val previous = guide.catalog
        val visited = if (previous != null && previous.origin in guide.origins) {
            rememberChannels(previous.channelHits(guide.row), guide.visited)
        } else guide.visited
        guide = guide.copy(catalog = catalog, category = category, row = null, failed = false, loading = false,
            visited = visited)
        if (catalog != null && (!catalog.required || category != null)) load()
    }

    private suspend fun page(current: TvCatalog, previous: CatalogRow?, extra: Map<String, String>): CatalogRow? {
        val descriptor = current.descriptor
        return try {
            val result = repository.getCatalog(
                current.addon.baseUrl, current.addon.id, current.addon.displayName,
                descriptor.id, descriptor.name, descriptor.apiType,
                skip = previous?.nextCatalogSkip() ?: 0, skipStep = descriptor.skipStep(),
                extraArgs = extra, supportsSkip = descriptor.supportsExtra("skip"),
                posterScreen = CustomPosterScreen.SEARCH
            ).first { it !is NetworkResult.Loading }
            if (result !is NetworkResult.Success) return null
            val page = result.data.copy(items = result.data.items.distinctBy { it.apiType to it.id })
            previous?.mergeCatalogPage(page) ?: if (page.items.isEmpty()) page.copy(hasMore = false) else page
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    fun load() {
        if (guide.loading) return
        val current = guide.catalog ?: return discover()
        val previous = guide.row
        val request = ++generation
        val extra = guide.category?.let { mapOf("genre" to it) }.orEmpty()
        guide = guide.copy(loading = true, failed = false)
        fetch = viewModelScope.launch {
            val row = page(current, previous, extra)
            if (request == generation) {
                guide = guide.copy(row = row ?: previous, loading = false, failed = row == null)
            }
        }
    }

    fun editSearch(query: String, catalogKey: String?, category: String?) {
        val catalog = guide.searchable.find { it.key == catalogKey }
        val genre = if (catalog?.required == true) category?.takeIf { it in catalog.categories } ?: catalog.initial else null
        val next = ChannelSearch(query.take(128), catalog, genre)
        if (next == guide.search.copy(loading = false, failed = false, results = null)) return
        searchJob?.cancel()
        guide = guide.copy(search = next)
    }

    fun cancelSearch() {
        searchJob?.cancel()
        if (guide.search.loading) guide = guide.copy(search = guide.search.copy(loading = false))
    }

    // Separate from browsing: one explicit action per page. Never run this on a text change.
    fun searchPage(more: Boolean) {
        val search = guide.search
        if (guide.scope != stars.current()) return
        if (more && !search.canPage || !more && !search.canSubmit) return
        val target = search.catalog ?: return
        val extra = buildMap {
            put("search", search.query.trim())
            search.category?.let { put("genre", it) }
        }
        val pending = search.copy(loading = true, failed = false)
        guide = guide.copy(search = pending)
        searchJob = viewModelScope.launch {
            val result = page(target, search.results, extra)
            if (guide.search === pending && guide.scope == stars.current()) {
                val index = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    result?.let { target.channelHits(it) }
                }
                if (guide.scope == stars.current()) guide = guide.completeSearch(pending, result, index)
            }
        }
    }

    private val stars = com.nuvio.tv.data.local.ChannelFavorites(profiles, factory, addons, servers)

    fun toggle(channel: LiveChannel, expected: TvGuide = guide) {
        val scope = expected.scope ?: return
        if (scope != guide.scope) return
        val desired = expected.lists.favorites.none { it.key == channel.key }
        viewModelScope.launch {
            val ok = stars.set(scope, channel, desired)
            if (guide.scope == scope) guide = guide.copy(saveFailed = !ok)
        }
    }
    fun claim() {
        val scope = guide.scope ?: return
        viewModelScope.launch {
            val ok = try {
                stars.current() == scope && factory.editLive(scope, claim = true) { it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (guide.scope == scope) guide = guide.copy(saveFailed = !ok)
        }
    }
}
