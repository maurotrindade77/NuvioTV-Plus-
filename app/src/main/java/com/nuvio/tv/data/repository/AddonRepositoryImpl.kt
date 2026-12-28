package com.nuvio.tv.data.repository

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.network.safeApiCall
import com.nuvio.tv.data.local.AddonPreferences
import com.nuvio.tv.data.mapper.toDomain
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.repository.AddonRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import com.nuvio.tv.core.network.sourceRetryAfterMs
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.sync.AddonSyncService
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Scoped @Singleton on the class, not only on the @Binds in RepositoryModule. The binding scopes
 * the AddonRepository *interface*; anything injecting AddonRepositoryImpl directly would otherwise
 * get its own instance, with its own manifest cache, refresh clock and stateIn collector.
 */
@Singleton
class AddonRepositoryImpl(
    private val api: AddonApi,
    private val preferences: AddonPreferences,
    private val addonSyncService: AddonSyncService,
    private val authManager: AuthManager,
    private val context: Context,
    /**
     * The dispatcher backing syncScope, the manifest cache disk IO and installedAddonsFlow.
     * Injectable so tests can drive the flow and the background sweep on a test dispatcher
     * instead of racing real IO threads; production always gets Dispatchers.IO.
     */
    private val dispatcher: CoroutineDispatcher,
    /** Source of the refresh clock, injectable so the TTL policy can be tested without waiting. */
    private val clock: () -> Long,
    private val installations: Flow<AddonPreferences.Installations>? = null,
    private val activeOwner: (() -> Int)? = null,
    private val observe: ((String, Boolean, Boolean) -> com.nuvio.tv.core.network.ManifestDispatch?)? = null
) : AddonRepository {

    @Inject
    constructor(
        api: AddonApi,
        preferences: AddonPreferences,
        addonSyncService: AddonSyncService,
        authManager: AuthManager,
        @ApplicationContext context: Context
    ) : this(
        api = api,
        preferences = preferences,
        addonSyncService = addonSyncService,
        authManager = authManager,
        context = context,
        dispatcher = Dispatchers.IO,
        clock = { MANIFEST_CACHE_TTL_MS + 1 + android.os.SystemClock.elapsedRealtime() },
        installations = preferences.installations,
        activeOwner = preferences::currentOwner,
        observe = preferences::observeManifest
    )

    companion object {
        private const val TAG = "AddonRepository"
        private const val MANIFEST_CACHE_PREFS = "addon_manifest_cache"
        private const val MANIFEST_CACHE_KEY = "manifests_v2"
        private const val LEGACY_MANIFEST_CACHE_KEY = "manifests"
        private const val MANIFEST_SUFFIX = "/manifest.json"
        private const val MANIFEST_CACHE_TTL_MS = 6 * 60 * 60 * 1000L 
        private const val MAX_AUTOMATIC_MANIFEST_FETCHES = 3
    }

    private val syncScope = CoroutineScope(SupervisorJob() + dispatcher)
    private var syncJob: Job? = null
    var isSyncingFromRemote = false

    private fun canonicalizeUrl(url: String): String {
        val trimmed = url.trim()
        // Separate path from query string so we can detect /manifest.json
        // even when the URL carries query parameters (e.g. configurable addons).
        val queryStart = trimmed.indexOf('?')
        val path = if (queryStart >= 0) trimmed.substring(0, queryStart) else trimmed
        val query = if (queryStart >= 0) trimmed.substring(queryStart) else ""
        val cleanPath = if (path.endsWith(MANIFEST_SUFFIX, ignoreCase = true)) {
            path.dropLast(MANIFEST_SUFFIX.length).trimEnd('/')
        } else {
            path.trimEnd('/')
        }
        return cleanPath + query
    }

    private fun normalizeUrl(url: String): String = canonicalizeUrl(url)

    private fun triggerRemoteSync() {
        if (isSyncingFromRemote) {
            Log.d(TAG, "triggerRemoteSync: skipped (syncing from remote)")
            return
        }
        if (!authManager.isAuthenticated) {
            Log.d(TAG, "triggerRemoteSync: skipped (not authenticated)")
            return
        }
        Log.d(TAG, "triggerRemoteSync: scheduling push in 500ms")
        syncJob?.cancel()
        syncJob = syncScope.launch {
            delay(500)
            val result = addonSyncService.pushToRemote()
            Log.d(TAG, "triggerRemoteSync: push result=${result.isSuccess}")
        }
    }

    // The preference stream owns scheduling. A successful response only updates the projection.
    // Never feed a cache write back into a flatMapLatest that owns the other HTTP operations.
    private val gson = Gson()
    private val lock = Any()
    private val slots = Semaphore(MAX_AUTOMATIC_MANIFEST_FETCHES)
    private val installed = MutableStateFlow<List<Addon>>(emptyList())
    private val ready = CompletableDeferred<Unit>()
    private var current: AddonPreferences.Installations? = null
    private val cache = mutableMapOf<String, Addon>()
    private val attempted = mutableMapOf<String, Long>()
    private val validated = mutableMapOf<String, Long>()
    private val blockedUntil = mutableMapOf<String, Long>()
    private val memoryOnly = mutableSetOf<String>()
    private val missing = mutableSetOf<String>()
    private val inFlight = mutableMapOf<String, Fetch>()
    private val writes = Channel<Unit>(Channel.CONFLATED)

    private class Fetch(val owner: Int, var automatic: Boolean) {
        var readers = 0
        lateinit var result: Deferred<NetworkResult<Addon>>
    }

    private fun cacheKey(owner: Int) =
        if (owner == 1) MANIFEST_CACHE_KEY else "${MANIFEST_CACHE_KEY}_profile_$owner"

    private fun restore(owner: Int): Map<String, Addon> {
        return try {
            val prefs = context.getSharedPreferences(MANIFEST_CACHE_PREFS, Context.MODE_PRIVATE)
            if (prefs.contains(LEGACY_MANIFEST_CACHE_KEY)) prefs.edit().remove(LEGACY_MANIFEST_CACHE_KEY).apply()
            val json = prefs.getString(cacheKey(owner), null) ?: return emptyMap()
            gson.fromJson<Map<String, Addon>>(json, object : TypeToken<Map<String, Addon>>() {}.type)
                ?: emptyMap()
        } catch (_: Exception) {
            Log.w(TAG, "Ignoring unreadable manifest cache")
            emptyMap()
        }
    }

    // A single writer serializes snapshots. Never persist previews, no-store responses or
    // an earlier generation after removal. Old-format entries have unknown freshness.
    private fun writeCache() {
        val (snapshot, values) = synchronized(lock) {
            val state = current ?: return
            state to cache.filterKeys { it in state.urls && it !in memoryOnly }
        }
        try {
            val json = gson.toJson(values)
            val prefs = context.getSharedPreferences(MANIFEST_CACHE_PREFS, Context.MODE_PRIVATE)
            synchronized(lock) {
                if (snapshot === current) prefs.edit().putString(cacheKey(snapshot.owner), json).apply()
            }
        } catch (_: Exception) {
            Log.w(TAG, "Cannot persist manifest cache")
        }
    }

    init {
        syncScope.launch { for (signal in writes) writeCache() }
        syncScope.launch {
            val changes = installations ?: combine(
                preferences.installedAddonUrls, preferences.userSetNames, preferences.addonEnabledStates
            ) { urls, names, states -> AddonPreferences.Installations(1, urls, names, states) }
            changes.distinctUntilChanged().collect { state ->
                reconcile(state.copy(
                    urls = state.urls.map(::canonicalizeUrl),
                    enabled = state.enabled.mapKeys { canonicalizeUrl(it.key) }
                ))
                ready.complete(Unit)
            }
        }
    }

    private fun reconcile(state: AddonPreferences.Installations) {
        val previous = synchronized(lock) { current }
        val changed = previous?.owner != state.owner
        val obsolete = mutableListOf<Fetch>()
        val next = mutableListOf<Fetch>()
        val retryOrigins = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        if (changed) {
            synchronized(lock) {
                current = null
                installed.value = emptyList()
                obsolete.addAll(inFlight.values)
                inFlight.clear()
                cache.clear()
                attempted.clear()
                validated.clear()
                blockedUntil.clear()
                missing.clear()
                memoryOnly.clear()
            }
        }
        val restored = if (changed) restore(state.owner) else emptyMap()
        synchronized(lock) {
            current = state
            cache.putAll(restored.filterKeys { it in state.urls })
            for (url in previous?.urls.orEmpty()) {
                if (url !in state.urls || state.enabled[url] == false) {
                    inFlight.remove(url)?.let(obsolete::add)
                    missing.remove(url)
                    if (url !in state.urls) {
                        cache.remove(url)
                        attempted.remove(url)
                        validated.remove(url)
                        blockedUntil.remove(url)
                        memoryOnly.remove(url)
                    }
                }
            }
            // Missing installs can recover on the next external event even if a refresh failed.
            // Refresh attempts for usable manifests remain throttled even when every one fails.
            val now = clock()
            for (url in state.urls.distinct().sortedBy { if (it in cache) 1 else 0 }) {
                if (state.enabled[url] == false) continue
                if (url in cache && now - maxOf(attempted[url] ?: 0L, validated[url] ?: 0L) <= MANIFEST_CACHE_TTL_MS) continue
                if (now < (blockedUntil[url] ?: 0L)) {
                    missing.add(url)
                    continue
                }
                val fetch = inFlight[url]
                if (fetch == null) next += reserve(url, state.owner, true, retryOrigins)
                else fetch.automatic = true
            }
            // A rename can retry a failed install. Keep its previous visible placeholder
            // until this attempt publishes the resolved row or an updated placeholder.
            if (previous?.copy(names = state.names) != state || next.isEmpty() || missing.isEmpty()) {
                publishLocked()
            }
        }
        obsolete.forEach { it.result.cancel() }
        next.forEach { it.result.start() }
        if (previous != null || restored.isNotEmpty()) writes.trySend(Unit)
    }

    private fun publishLocked() {
        val state = current ?: return
        val rows = state.urls.mapNotNull { url ->
            val enabled = state.enabled[url] ?: true
            cache[url] ?: if (!enabled || url in missing) placeholderAddon(url, state.names, enabled) else null
        }
        installed.value = applyDisplayNames(rows, state.names, state.enabled)
    }

    override fun getInstalledAddons(): Flow<List<Addon>> = installed

    private fun applicable(url: String, fetch: Fetch) =
        inFlight[url] === fetch && current?.owner == fetch.owner &&
            (activeOwner == null || activeOwner.invoke() == fetch.owner)

    // Reserve before waiting for a permit, including explicit installs and approval previews.
    // The Fetch identity is the generation token. An old completion cannot evict a replacement.
    private fun reserve(url: String, owner: Int, automatic: Boolean, retries: MutableSet<String>): Fetch {
        val fetch = Fetch(owner, automatic)
        inFlight[url] = fetch
        fetch.result = syncScope.async(start = CoroutineStart.LAZY) {
            try {
                request(url, fetch, retries)
            } finally {
                synchronized(lock) { if (inFlight[url] === fetch) inFlight.remove(url) }
            }
        }
        return fetch
    }

    override suspend fun fetchAddon(baseUrl: String): NetworkResult<Addon> {
        ready.await()
        val url = canonicalizeUrl(baseUrl)
        val fetch = synchronized(lock) {
            val owner = current?.owner ?: return NetworkResult.Error("Profile changed")
            if (clock() < (blockedUntil[url] ?: 0L)) return NetworkResult.Error("Retry later", 502)
            (inFlight[url] ?: reserve(url, owner, false, mutableSetOf())).also { it.readers++ }
        }
        return try {
            fetch.result.await()
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            NetworkResult.Error("Manifest request superseded")
        } finally {
            synchronized(lock) {
                if (--fetch.readers == 0 && !fetch.automatic && inFlight[url] === fetch) {
                    inFlight.remove(url)
                    fetch.result.cancel()
                }
            }
        }
    }

    private suspend fun request(url: String, fetch: Fetch, retries: MutableSet<String>): NetworkResult<Addon> {
        val path = url.substringBefore('?')
        val target = path + MANIFEST_SUFFIX + url.removePrefix(path)
        var repeated = false
        while (true) {
            var serverDelay: Long? = null
            var noStore = false
            val dispatch = observe?.invoke(url, synchronized(lock) { fetch.automatic }, repeated)
            var status: Int? = null
            val response = try {
                slots.withPermit {
                    synchronized(lock) {
                        if (!applicable(url, fetch)) return NetworkResult.Error("Installation changed")
                        if (url in cache) attempted[url] = clock()
                    }
                    safeApiCall(context) {
                        val reply = if (dispatch == null) api.getManifest(target)
                            else api.getObservedManifest(target, dispatch)
                        noStore = reply.raw().cacheControl.noStore
                        if (reply.code() == 502) serverDelay = sourceRetryAfterMs(reply.headers()["Retry-After"])
                        reply
                    }.also { status = if (it is NetworkResult.Success) 200 else (it as? NetworkResult.Error)?.code ?: 0 }
                }
            } finally {
                dispatch?.finish?.invoke(status)
            }
            val result = if (response is NetworkResult.Success) {
                try {
                    NetworkResult.Success(response.data.toDomain(url))
                } catch (_: Exception) {
                    NetworkResult.Error("Invalid manifest")
                }
            } else if (response is NetworkResult.Error) response else NetworkResult.Loading
            val wait = serverDelay ?: 0L
            synchronized(lock) {
                if (!applicable(url, fetch)) return NetworkResult.Error("Installation changed")
                if (wait > 0) blockedUntil[url] = clock().let { it + minOf(wait, Long.MAX_VALUE - it) }
                val origin = target.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}:${it.port}" }
                // One transient recovery per origin and preference batch. Never occupy a slot
                // during the delay. Long server deadlines defer only this exact installation.
                val retry = result is NetworkResult.Error && result.code == 502 && !repeated &&
                    fetch.automatic && url !in cache && wait <= 5_000L && origin != null && retries.add(origin)
                if (!retry) {
                    inFlight.remove(url)
                    if (result is NetworkResult.Success) {
                        cache[url] = result.data
                        validated[url] = clock()
                        // Bound unconfirmed installation previews even when the user never installs.
                        val installs = current!!.urls
                        if (cache.size > installs.size + 16) {
                            val oldest = validated.keys.filter { it !in installs && it != url }.minByOrNull { validated.getValue(it) }
                            if (oldest != null) {
                                cache.remove(oldest)
                                validated.remove(oldest)
                                attempted.remove(oldest)
                                memoryOnly.remove(oldest)
                            }
                        }
                        missing.remove(url)
                        blockedUntil.remove(url)
                        if (noStore) memoryOnly.add(url) else memoryOnly.remove(url)
                        if (url in current!!.urls) writes.trySend(Unit)
                    } else if (fetch.automatic) {
                        missing.add(url)
                    }
                    publishLocked()
                    return result
                }
            }
            repeated = true
            delay(maxOf(1_000L, wait))
        }
    }

    override suspend fun addAddon(url: String) {
        val cleanUrl = canonicalizeUrl(url)
        if (!preferences.addAddon(cleanUrl)) return
        triggerRemoteSync()
    }

    override suspend fun removeAddon(url: String) {
        val cleanUrl = canonicalizeUrl(url)
        if (!preferences.removeAddon(cleanUrl)) return
        triggerRemoteSync()
    }

    override suspend fun setAddonOrder(urls: List<String>) {
        if (!preferences.setAddonOrder(urls)) return
        triggerRemoteSync()
    }

    override suspend fun setAddonEnabled(url: String, enabled: Boolean) {
        val cleanUrl = canonicalizeUrl(url)
        if (!preferences.setAddonEnabled(cleanUrl, enabled)) return
        triggerRemoteSync()
    }

    suspend fun reconcileWithRemoteAddonUrls(
        remoteUrls: List<String>,
        removeMissingLocal: Boolean = true
    ) {
        val normalizedRemote = remoteUrls
            .map { canonicalizeUrl(it) }
            .filter { it.isNotBlank() }
            .distinctBy { normalizeUrl(it) }
        val remoteSet = normalizedRemote.map { normalizeUrl(it) }.toSet()

        val initialLocalUrls = preferences.installedAddonUrls.first()
        val initialLocalSet = initialLocalUrls.map { normalizeUrl(it) }.toSet()
        val shouldRemoveMissingLocal = if (removeMissingLocal && normalizedRemote.isEmpty() && initialLocalUrls.isNotEmpty()) {
            Log.w(
                TAG,
                "reconcileWithRemoteAddonUrls: remote list empty while local has ${initialLocalUrls.size} entries; preserving local addons"
            )
            false
        } else {
            removeMissingLocal
        }

     
        val localByNormalized = linkedMapOf<String, String>()
        initialLocalUrls.forEach { url ->
            localByNormalized.putIfAbsent(normalizeUrl(url), canonicalizeUrl(url))
        }

        val remoteOrdered = normalizedRemote.map { remote ->
            localByNormalized[normalizeUrl(remote)] ?: remote
        }

        val finalList = if (shouldRemoveMissingLocal) {
            remoteOrdered
        } else {
            val extras = initialLocalUrls
                .map { canonicalizeUrl(it) }
                .filter { normalizeUrl(it) !in remoteSet }
            remoteOrdered + extras
        }

        val currentCanonical = initialLocalUrls.map { canonicalizeUrl(it) }
        if (finalList != currentCanonical) {
            preferences.setAddonOrder(finalList)
        }
    }

    private fun placeholderAddon(
        url: String,
        userSetNames: Map<String, String>,
        enabled: Boolean
    ): Addon {
        val canonical = canonicalizeUrl(url)
        val displayName = (userSetNames[canonical] ?: userSetNames[url])?.takeIf { it.isNotBlank() }
            ?: canonical.toHttpUrlOrNull()?.host.orEmpty().ifBlank { "Add-on" }
        return Addon(
            id = canonical,
            name = displayName,
            displayName = displayName,
            version = "",
            description = null,
            logo = null,
            baseUrl = canonical,
            catalogs = emptyList(),
            types = emptyList(),
            rawTypes = emptyList(),
            resources = emptyList(),
            enabled = enabled
        )
    }

    private fun applyDisplayNames(
        addons: List<Addon>,
        userSetNames: Map<String, String>,
        enabledStates: Map<String, Boolean>
    ): List<Addon> {
        val withUserNames = addons.map { addon ->
            val canonical = canonicalizeUrl(addon.baseUrl)
            val userSetName = userSetNames[canonical] ?: userSetNames[addon.baseUrl]
            val enabled = enabledStates[canonical] ?: addon.enabled
            if (!userSetName.isNullOrBlank() && userSetName != addon.name) {
                addon.copy(displayName = userSetName, enabled = enabled)
            } else {
                addon.copy(enabled = enabled)
            }
        }

        val unrenamed = withUserNames.filter { it.displayName == it.name }
        val nameCounts = mutableMapOf<String, Int>()
        for (addon in unrenamed) {
            nameCounts[addon.name] = (nameCounts[addon.name] ?: 0) + 1
        }

        val nameCounters = mutableMapOf<String, Int>()
        return withUserNames.map { addon ->
            if (addon.displayName != addon.name) {
                addon
            } else if ((nameCounts[addon.name] ?: 0) <= 1) {
                addon
            } else {
                val occurrence = (nameCounters[addon.name] ?: 0) + 1
                nameCounters[addon.name] = occurrence
                if (occurrence == 1) {
                    addon
                } else {
                    addon.copy(displayName = "${addon.name} ($occurrence)")
                }
            }
        }
    }
}
