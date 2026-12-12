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
        it.apiType.equals("tv", true) && !it.isSearchOnlyCatalog() &&
            it.extraRequired.none { name -> name.equals("search", true) }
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
)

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
    private var discovery: Job? = null
    private var generation = 0L

    init {
        viewModelScope.launch {
            combine(profiles.activeProfileId, factory.liveSessions.state) { id, session -> session.scope(id) }
                .distinctUntilChanged().collectLatest { scope ->
                val profile = scope.profile
                generation++
                fetch?.cancel()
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
                    guide = guide.copy(origins = origins, catalogs = catalogs)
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
        guide = guide.copy(catalog = catalog, category = category, row = null, failed = false, loading = false)
        if (catalog != null && (!catalog.required || category != null)) load()
    }

    fun load() {
        if (guide.loading) return
        val current = guide.catalog ?: return discover()
        val previous = guide.row
        val request = ++generation
        val descriptor = current.descriptor
        val extra = guide.category?.let { mapOf("genre" to it) }.orEmpty()
        guide = guide.copy(loading = true, failed = false)
        fetch = viewModelScope.launch {
            try {
                val result = repository.getCatalog(
                    current.addon.baseUrl, current.addon.id, current.addon.displayName,
                    descriptor.id, descriptor.name, descriptor.apiType,
                    skip = previous?.nextCatalogSkip() ?: 0, skipStep = descriptor.skipStep(),
                    extraArgs = extra, supportsSkip = descriptor.supportsExtra("skip"),
                    posterScreen = CustomPosterScreen.SEARCH
                ).first { it !is NetworkResult.Loading }
                if (request != generation) return@launch
                if (result is NetworkResult.Success) {
                    val page = result.data.copy(items = result.data.items.distinctBy { it.apiType to it.id })
                    guide = guide.copy(row = previous?.mergeCatalogPage(page) ?: page, loading = false)
                } else guide = guide.copy(loading = false, failed = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (request == generation) guide = guide.copy(loading = false, failed = true)
            }
        }
    }

    fun toggle(channel: LiveChannel) = save(channel)
    fun claim() = save(null)

    private fun save(channel: LiveChannel?) {
        val scope = guide.scope ?: return
        viewModelScope.launch {
            val ok = try {
                channel?.safeToSave() != false && factory.editLive(scope, claim = channel == null) {
                    if (channel == null) it else it.toggle(channel)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (guide.scope == scope) guide = guide.copy(saveFailed = !ok)
        }
    }
}
