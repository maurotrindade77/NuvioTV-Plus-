package com.nuvio.tv.data.repository

import android.content.Context
import com.nuvio.tv.domain.repository.ChannelMeta
import android.util.Log
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.mapper.toDomain
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.data.mediaserver.ServerItemRef
import com.nuvio.tv.data.mediaserver.messageRes
import com.nuvio.tv.data.mediaserver.serverFailure
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.model.needsEpisodes
import com.nuvio.tv.domain.model.withMissingEpisodesFrom
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.CacheControl
import com.nuvio.tv.data.remote.dto.MetaResponseDto
import retrofit2.Response
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MetaRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AddonApi,
    private val addonRepository: AddonRepository,
    private val serverCatalog: ServerCatalog
) : MetaRepository {
    companion object {
        private const val TAG = "MetaRepository"
        /** Default TTL when addon response has no Cache-Control header (6 hours). */
        private const val DEFAULT_TTL_MS = 6L * 60 * 60 * 1000
        /** Minimum TTL for meta responses even when server says no-cache/no-store (5 minutes).
         *  Prevents excessive re-fetching on every details screen visit for addons
         *  that don't set meaningful Cache-Control headers. */
        private const val MIN_META_TTL_MS = 5L * 60 * 1000
        private const val MAX_META_CACHE_ENTRIES = 32
        private const val MAX_PRIMARY_META_CACHE_ENTRIES = 16
        private const val SERVER_META_TTL_MS = 60_000L
        /**
         * How long a meta lookup waits for the installed addon list to populate.
         *
         * [AddonRepository.getInstalledAddons] is a StateFlow seeded with an empty
         * list, so a cold start reads the seed rather than the addons. Cached
         * manifests make that a few milliseconds. A first-ever launch has nothing
         * cached and waits on live fetches, usually longer than this, so that one
         * start falls back to the requested type and pays the wait as well.
         *
         * Without the wait a lookup resolves against an empty list and reports
         * "no addon supports this" for content that is fetchable a second later.
         * [getMeta] checks its cache first, so a hit never waits.
         */
        private const val INSTALLED_ADDONS_WAIT_MS = 750L
    }

    /**
     * Creates a thread-safe LRU map that evicts oldest entries when [maxSize] is exceeded.
     */
    private fun <K, V> createLruCacheMap(maxSize: Int): MutableMap<K, V> {
        val lru = object : LinkedHashMap<K, V>(maxSize, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
                size > maxSize
        }
        return java.util.Collections.synchronizedMap(lru)
    }

    /** Internal result type for the deferred meta lookup to distinguish
     *  "fetched meta", "nothing found", and "source addon already provides this data". */
    private sealed class MetaLookupResult {
        data class Found(val meta: Meta) : MetaLookupResult()
        /** Carries what was tried, so every caller can report it. The loop runs in a
         *  shared Deferred, so attempts held in one caller's flow would leave the
         *  others reporting nothing. */
        data class NotFound(
            val attemptedAddonNames: List<String> = emptyList(),
            val failures: List<MetaAttemptFailure> = emptyList(),
            /**
             * Every candidate was attempted and every one of them answered "no such item". Set by
             * the lookup loop, which is the only place that knows how many candidates there were,
             * rather than inferred from [failures] by a caller.
             */
            val allAttemptsMissing: Boolean = false
        ) : MetaLookupResult()
        /** The first viable candidate is the same addon that served the catalog,
         *  so the item already has its meta — no request needed. */
        data object SourceSufficient : MetaLookupResult()
    }

    private enum class MetaFailureKind {
        MISSING,
        REQUEST_FAILED
    }

    private data class MetaAttemptFailure(
        val addonName: String,
        val kind: MetaFailureKind,
        val detail: String
    )

    /** Wrapper for cached meta with an expiration timestamp. */
    private data class CachedMeta(
        val meta: Meta,
        val expiresAtMs: Long
    ) {
        fun isExpired(): Boolean = System.currentTimeMillis() >= expiresAtMs

        fun completeEpisodesFrom(other: CachedMeta): CachedMeta? =
            meta.withMissingEpisodesFrom(other.meta)?.let { CachedMeta(it, minOf(expiresAtMs, other.expiresAtMs)) }
    }

    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // In-memory cache: "addonBaseUrl|type:id" -> CachedMeta with TTL.
    // Respects Cache-Control max-age from addon responses.
    private val metaCache = createLruCacheMap<String, CachedMeta>(MAX_META_CACHE_ENTRIES)
    // Separate cache for full meta fetched from addons (bypasses catalog-level cache)
    private val addonMetaCache = createLruCacheMap<String, CachedMeta>(MAX_META_CACHE_ENTRIES)
    private val primaryAddonMetaCache = createLruCacheMap<String, CachedMeta>(MAX_PRIMARY_META_CACHE_ENTRIES)
    private val serverMetaCache = createLruCacheMap<String, CachedMeta>(MAX_META_CACHE_ENTRIES)

    // In-flight deduplication: prevents concurrent coroutines from firing duplicate requests
    private data class Lookup(
        val key: String,
        val source: String?,
        val candidates: List<Pair<String, String>>
    )

    private val inFlightAddonMeta = ConcurrentHashMap<Lookup, Deferred<MetaLookupResult>>()
    private val requests = ConcurrentHashMap<String, Deferred<Response<MetaResponseDto>>>()

    // Publish before starting. Concurrent misses and failures share the same result. An
    // obsolete completion after clearCache must never remove a newer request for this key.
    private suspend fun <K : Any, V> ConcurrentHashMap<K, Deferred<V>>.share(
        key: K,
        block: suspend () -> V
    ): V {
        val candidate = repositoryScope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) { block() }
        val existing = putIfAbsent(key, candidate)
        if (existing != null) {
            candidate.cancel()
            return existing.await()
        }
        candidate.invokeOnCompletion { remove(key, candidate) }
        return candidate.await()
    }

    private suspend fun fetchMeta(url: String) = requests.share(url) { api.getMeta(url) }

    private data class ChannelKey(val session: String, val url: String)
    private val channels = createLruCacheMap<ChannelKey, CachedMeta>(64)
    private val channelRequests = ConcurrentHashMap<ChannelKey, Deferred<ChannelMeta>>()
    private val channelRevision = java.util.concurrent.atomic.AtomicLong()

    override suspend fun channelMeta(addon: Addon, type: String, id: String, scope: String,
                                     cachedOnly: Boolean): ChannelMeta {
        if (!addon.enabled || !addon.supportsMeta(type, id) || scope.isBlank() ||
            type.lowercase() !in setOf("tv", "channel") || id.isBlank()) return ChannelMeta()
        val url = buildMetaUrl(addon.baseUrl, type, id)
        val key = ChannelKey(scope, url)
        fun cached() = channels[key]?.takeUnless { it.isExpired() }?.let { ChannelMeta(it.meta, cached = true) }
        cached()?.let { return it }
        if (cachedOnly) return ChannelMeta()
        val revision = channelRevision.get()
        return channelRequests.share(key) {
            cached()?.let { return@share it }
            try {
                val response = fetchMeta(url)
                if (!response.isSuccessful) return@share ChannelMeta(error = response.code())
                val dto = response.body()?.meta?.takeIf { it.id == id && it.type.lowercase() in setOf("tv", "channel") }
                    ?: return@share ChannelMeta()
                val meta = dto.toDomain(context.getString(R.string.episodes_episode), addon.baseUrl)
                val ttl = parseMaxAgeMs(response.headers()["Cache-Control"]).coerceAtMost(300000L)
                synchronized(channels) {
                    if (revision == channelRevision.get()) channels[key] = CachedMeta(meta, System.currentTimeMillis() + ttl)
                }
                ChannelMeta(meta)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: java.io.InterruptedIOException) {
                ChannelMeta(error = 408)
            } catch (_: Exception) {
                ChannelMeta(error = -1)
            }
        }
    }

    override fun getMeta(
        addonBaseUrl: String,
        type: String,
        id: String
    ): Flow<NetworkResult<Meta>> = flow {
        ServerItemRef.parse(id)?.let { ref ->
            emitAll(serverMeta(ref))
            return@flow
        }
        if (ServerCatalog.isServerAddon(addonBaseUrl)) {
            emitAll(getMetaFromAllAddons(type, id))
            return@flow
        }
        val requestedType = type.trim()
        val inferredType = inferCanonicalType(requestedType, id)

        // supportedCandidateType only ever returns one of these two, so every
        // metaCache entry written for this addon and title sits under one of two
        // keys. Check both, in the order it would pick them, before resolving
        // the addon, so a cache hit skips the cold-start wait below. Only metaCache
        // needs this: addonMetaCache is already canonical via metaLookupCacheKey.
        val probeTypes = listOf(requestedType, inferredType)
            .filter { it.isNotBlank() }
            .distinct()
        probeTypes.forEach { probeType ->
            val probeKey = addonMetaCacheKey(addonBaseUrl, probeType, id)
            metaCache[probeKey]?.let { cached ->
                if (!cached.isExpired()) {
                    emit(NetworkResult.Success(cached.meta))
                    return@flow
                }
                metaCache.remove(probeKey)
            }
        }

        // The caller names the addon but not necessarily a type it serves. Nuvio's
        // internal "tv" against a series-only addon is the usual case. Resolve it
        // like the multi-addon path does, so the request and the cached entry line
        // up with the other paths.
        val addon = findAddonByBaseUrl(addonBaseUrl)
        val advertisedType = addon?.supportedCandidateType(requestedType, inferredType, id)
        if (addon != null && advertisedType == null) {
            emit(unsupported(requestedType))
            return@flow
        }
        val effectiveType = advertisedType ?: requestedType

        val cacheKey = addonMetaCacheKey(addonBaseUrl, effectiveType, id)

        emit(NetworkResult.Loading)

        val url = buildMetaUrl(addonBaseUrl, effectiveType, id)
        val meta = try {
            val response = fetchMeta(url)
            if (response.isSuccessful) {
                response.body()?.meta?.let { metaDto ->
                    val meta = metaDto.toDomain(context.getString(R.string.episodes_episode), addonBaseUrl)
                    val ttlMs = parseMaxAgeMs(response.headers()["Cache-Control"])
                    val cached = CachedMeta(meta, System.currentTimeMillis() + ttlMs)
                    metaCache[cacheKey] = cached
                    if (!meta.needsEpisodes) addonMetaCache[metaLookupCacheKey(requestedType, id)] = cached
                    meta
                }
            } else {
                null
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "getMeta failed: ${e.javaClass.simpleName}")
            null
        }

        if (meta != null) {
            emit(NetworkResult.Success(meta))
        } else {
            emit(NetworkResult.Error(context.getString(R.string.error_meta_not_found)))
        }
    }

    override fun getMetaFromAllAddons(
        type: String,
        id: String,
        sourceAddonBaseUrl: String?
    ) = lookup(type, id, sourceAddonBaseUrl, null)

    override fun getMetaForDetails(type: String, id: String, preferredAddonBaseUrl: String?) =
        lookup(type, id, null, preferredAddonBaseUrl)

    private fun unsupported(type: String) = NetworkResult.Error(
        context.getString(R.string.error_meta_no_supported_addon, type),
        NetworkResult.META_NOT_FOUND_CODE
    )

    private fun lookup(
        type: String,
        id: String,
        sourceAddonBaseUrl: String?,
        preferredAddonBaseUrl: String?
    ): Flow<NetworkResult<Meta>> = flow {
        ServerItemRef.parse(id)?.let { ref ->
            emitAll(serverMeta(ref))
            return@flow
        }
        val cacheKey = metaLookupCacheKey(type, id)
        if (preferredAddonBaseUrl == null) addonMetaCache[cacheKey]?.let { cached ->
            if (!cached.isExpired()) {
                emit(NetworkResult.Success(cached.meta))
                return@flow
            }
            addonMetaCache.remove(cacheKey)
        }

        val addons = installedAddonsOrEmpty()

        val requestedType = type.trim()
        val inferredType = inferCanonicalType(requestedType, id)
        val preferredKey = preferredAddonBaseUrl?.let(::normalizedAddonKey)
        val prioritizedCandidates = candidates(addons, requestedType, inferredType, id)
            .sortedByDescending { normalizedAddonKey(it.first.baseUrl) == preferredKey }

        val topCandidateAddon = prioritizedCandidates.firstOrNull()?.first
        if (sourceAddonBaseUrl != null && topCandidateAddon != null &&
            normalizedAddonKey(topCandidateAddon.baseUrl) == normalizedAddonKey(sourceAddonBaseUrl)
        ) {
            emit(NetworkResult.Error("Source addon sufficient", NetworkResult.SOURCE_SUFFICIENT_CODE))
            return@flow
        }

        emit(NetworkResult.Loading)
        if (prioritizedCandidates.isEmpty()) {
            emit(unsupported(requestedType))
            return@flow
        }

        val lookup = Lookup(cacheKey, sourceAddonBaseUrl, prioritizedCandidates.map { (addon, type) ->
            normalizedAddonKey(addon.baseUrl) to type
        })
        val lookupResult = inFlightAddonMeta.share(lookup) {
            val loopAddonNames = linkedSetOf<String>()
            val loopFailures = mutableListOf<MetaAttemptFailure>()
            var attempted = 0
            var allMissing = true
            var partial: CachedMeta? = null
            val incompleteProviders = mutableSetOf<String>()

            // Normalize source addon URL for comparison so we can detect
            // when the candidate is the same addon that served the catalog.
            val normalizedSourceUrl = sourceAddonBaseUrl?.let(::normalizedAddonKey)

            for ((addon, candidateType) in prioritizedCandidates) {
                val addonIdentity = normalizedAddonKey(addon.baseUrl)
                if (addonIdentity in incompleteProviders) continue
                // If this candidate is the same addon that provided the catalog
                // data for this item, the item already carries its meta —
                // return immediately without making a request and without
                // trying further addons.
                if (partial == null && normalizedSourceUrl != null) {
                    if (addonIdentity == normalizedSourceUrl) {
                        Log.d(TAG, "Source addon matched, catalog meta is sufficient addon=${addon.name} type=$candidateType id=$id")
                        return@share MetaLookupResult.SourceSufficient
                    }
                }

                val url = buildMetaUrl(addon.baseUrl, candidateType, id)
                Log.d(TAG, "Trying meta ")
                loopAddonNames += addon.displayName
                attempted++
                try {
                    val addonKey = addonMetaCacheKey(addon.baseUrl, candidateType, id)
                    val remembered = metaCache[addonKey]?.takeUnless(CachedMeta::isExpired)
                    if (remembered != null) {
                        val preferred = partial
                        val complete = if (preferred == null) remembered.takeUnless { it.meta.needsEpisodes }
                            else preferred.completeEpisodesFrom(remembered)
                        if (complete != null) {
                            addonMetaCache[cacheKey] = complete
                            return@share MetaLookupResult.Found(complete.meta)
                        }
                        if (preferred == null) partial = remembered
                        incompleteProviders += addonIdentity
                        continue
                    }
                    val response = fetchMeta(url)
                    if (response.isSuccessful) {
                        val metaDto = response.body()?.meta
                        if (metaDto != null) {
                            val meta = metaDto.toDomain(context.getString(R.string.episodes_episode), addon.baseUrl)
                            val ttlMs = parseMaxAgeMs(response.headers()["Cache-Control"])
                            val cached = CachedMeta(meta, System.currentTimeMillis() + ttlMs)
                            metaCache[addonKey] = cached
                            Log.d(TAG, "Meta fetch success  ttl=${ttlMs}ms")
                            val preferred = partial
                            val complete = if (preferred == null) cached.takeUnless { meta.needsEpisodes }
                                else preferred.completeEpisodesFrom(cached)
                            if (complete != null) {
                                addonMetaCache[cacheKey] = complete
                                return@share MetaLookupResult.Found(complete.meta)
                            }
                            if (preferred == null) partial = cached
                            incompleteProviders += addonIdentity
                            continue
                        }
                        Log.d(TAG, "Meta response was null ")
                        loopFailures += buildMissingMetaFailure(addon)
                    } else {
                        loopFailures += MetaAttemptFailure(
                            addonName = addon.displayName,
                            kind = if (response.code() == 404) MetaFailureKind.MISSING else MetaFailureKind.REQUEST_FAILED,
                            detail = response.message() ?: "HTTP ${response.code()}"
                        )
                        if (response.code() != 404) allMissing = false
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, "Meta fetch failed : ${e.message}")
                    loopFailures += MetaAttemptFailure(
                        addonName = addon.displayName,
                        kind = MetaFailureKind.REQUEST_FAILED,
                        detail = e.message ?: context.getString(R.string.network_error_unknown)
                    )
                    allMissing = false
                    /* try next */
                }
            }
            partial?.let {
                if (allMissing) addonMetaCache[cacheKey] = it
                return@share MetaLookupResult.Found(it.meta)
            }
            // Comparing against the candidate list makes "every candidate was attempted"
            // explicit rather than implied by the loop never breaking early.
            MetaLookupResult.NotFound(
                attemptedAddonNames = loopAddonNames.toList(),
                failures = loopFailures,
                allAttemptsMissing = attempted > 0 &&
                    attempted == prioritizedCandidates.size &&
                    allMissing
            )
        }

        when (lookupResult) {
            is MetaLookupResult.Found -> {
                emit(NetworkResult.Success(lookupResult.meta))
            }
            is MetaLookupResult.SourceSufficient -> {
                emit(NetworkResult.Error("Source addon sufficient", NetworkResult.SOURCE_SUFFICIENT_CODE))
            }
            is MetaLookupResult.NotFound -> {
                // Every addon answering "no such item" is a final answer, not a failure. Flag it
                // so callers can cache the outcome instead of asking again on every focus. Only a
                // request failure stays retryable.
                val allMissing = lookupResult.allAttemptsMissing
                emit(
                    NetworkResult.Error(
                        buildAggregateFailureMessage(
                            type = requestedType,
                            id = id,
                            attemptedAddonNames = lookupResult.attemptedAddonNames,
                            failures = lookupResult.failures
                        ),
                        code = if (allMissing) NetworkResult.META_NOT_FOUND_CODE else null
                    )
                )
            }
        }
    }

    override fun getMetaFromPrimaryAddon(
        type: String,
        id: String
    ): Flow<NetworkResult<Meta>> = flow {
        ServerItemRef.parse(id)?.let { ref ->
            emitAll(serverMeta(ref))
            return@flow
        }
        val cacheKey = metaLookupCacheKey(type, id)
        primaryAddonMetaCache[cacheKey]?.let { cached ->
            if (!cached.isExpired()) {
                emit(NetworkResult.Success(cached.meta))
                return@flow
            }
            primaryAddonMetaCache.remove(cacheKey)
        }

        emit(NetworkResult.Loading)

        val addons = installedAddonsOrEmpty()
        val requestedType = type.trim()
        val inferredType = inferCanonicalType(requestedType, id)
        val candidate = candidates(addons, requestedType, inferredType, id).firstOrNull()

        if (candidate == null) {
            emit(NetworkResult.Error(context.getString(R.string.error_meta_no_supported_addon, requestedType)))
            return@flow
        }

        val (addon, candidateType) = candidate
        val url = buildMetaUrl(addon.baseUrl, candidateType, id)
        Log.d(
            TAG,
            "Trying primary meta "
        )

        val meta = try {
            val response = fetchMeta(url)
            if (response.isSuccessful) {
                response.body()?.meta?.let { metaDto ->
                    val meta = metaDto.toDomain(context.getString(R.string.episodes_episode), addon.baseUrl)
                    val ttlMs = parseMaxAgeMs(response.headers()["Cache-Control"])
                    val cached = CachedMeta(meta, System.currentTimeMillis() + ttlMs)
                    primaryAddonMetaCache[cacheKey] = cached
                    metaCache[addonMetaCacheKey(addon.baseUrl, candidateType, id)] = cached
                    meta
                }
            } else {
                null
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Primary meta fetch failed: ${e.javaClass.simpleName}")
            null
        }

        if (meta != null) {
            emit(NetworkResult.Success(meta))
        } else {
            emit(NetworkResult.Error(buildAggregateFailureMessage(
                type = requestedType,
                id = id,
                attemptedAddonNames = listOf(addon.displayName),
                failures = listOf(buildMissingMetaFailure(addon))
            )))
        }
    }

    /**
     * Splits an addon base URL into its path (trailing slashes trimmed) and
     * query portions. Shared by URL construction and cache keying so the two
     * always normalize equivalent base URLs identically.
     */
    private fun splitAddonBaseUrl(baseUrl: String): Pair<String, String> {
        val cleanBaseUrl = baseUrl.trimEnd('/')
        val queryStart = cleanBaseUrl.indexOf('?')
        val basePath = if (queryStart >= 0) cleanBaseUrl.substring(0, queryStart).trimEnd('/') else cleanBaseUrl
        val baseQuery = if (queryStart >= 0) cleanBaseUrl.substring(queryStart) else ""
        return basePath to baseQuery
    }

    private fun addonMetaCacheKey(addonBaseUrl: String, type: String, id: String): String {
        val (basePath, baseQuery) = splitAddonBaseUrl(addonBaseUrl)
        return "$basePath$baseQuery|$type:$id"
    }

    /** Normalized addon base URL, so two spellings of the same one compare equal. */
    private fun normalizedAddonKey(baseUrl: String): String =
        splitAddonBaseUrl(baseUrl).let { (basePath, baseQuery) -> "$basePath$baseQuery" }

    /**
     * Key for the caches that are not per addon. Canonicalized so one title asked
     * for as "tv" and as "series" shares an entry instead of taking two.
     */
    private fun metaLookupCacheKey(type: String, id: String): String =
        "${inferCanonicalType(type.trim(), id).lowercase()}:$id"

    /**
     * Installed, enabled addons. Waits up to [INSTALLED_ADDONS_WAIT_MS] for a real
     * list instead of taking the StateFlow's empty seed. Returns empty if nothing
     * arrives in time, leaving callers to use the type as given or raise their
     * own no-addon error.
     */
    private suspend fun installedAddonsOrEmpty(): List<Addon> =
        withTimeoutOrNull(INSTALLED_ADDONS_WAIT_MS) {
            addonRepository.getInstalledAddons().filter { it.isNotEmpty() }.firstOrNull()
        }.orEmpty().enabledAddons()

    /** The installed, enabled addon at [baseUrl], if it is still installed. */
    private suspend fun findAddonByBaseUrl(baseUrl: String): Addon? {
        val target = normalizedAddonKey(baseUrl)
        return installedAddonsOrEmpty().firstOrNull { normalizedAddonKey(it.baseUrl) == target }
    }

    private fun buildMetaUrl(baseUrl: String, type: String, id: String): String {
        val (basePath, baseQuery) = splitAddonBaseUrl(baseUrl)
        val encodedType = encodePathSegment(type)
        val encodedId = encodePathSegment(id)
        return "$basePath/meta/$encodedType/$encodedId.json$baseQuery"
    }

    // Type and prefix must match the SAME resource entry. An omitted restriction is a wildcard.
    private fun Addon.supportsMeta(type: String, id: String): Boolean =
        type.isNotBlank() && resources.any { resource ->
            val prefixes = resource.idPrefixes?.takeIf { it.isNotEmpty() } ?: idPrefixes
            resource.name == "meta" &&
                (resource.types.isEmpty() || resource.types.any { it.equals(type, ignoreCase = true) }) &&
                (prefixes.isEmpty() || prefixes.any { id.startsWith(it, ignoreCase = true) })
        }

    private fun inferCanonicalType(type: String, id: String): String {
        val normalizedType = type.trim()
        // "tv" is Nuvio's internal synonym for episodic content. Stremio metadata
        // addons advertise episodic content as "series", so fold it over here rather
        // than requesting a type nothing declares. Live TV is a separate type
        // ("channel") and is left alone.
        if (normalizedType.equals("tv", ignoreCase = true)) return "series"
        val known = setOf("movie", "series", "channel", "anime")
        if (normalizedType.lowercase() in known) return normalizedType

        val normalizedId = id.lowercase()
        return when {
            ":movie:" in normalizedId -> "movie"
            ":series:" in normalizedId -> "series"
            ":tv:" in normalizedId -> "series"
            ":anime:" in normalizedId -> "anime"
            else -> normalizedType
        }
    }

    /**
     * Picks a meta type this addon actually advertises, preferring the requested one.
     * Returns null when it supports neither, so a candidate is never built with a type
     * the addon has already rejected.
     */
    private fun Addon.supportedCandidateType(requestedType: String, inferredType: String, id: String): String? =
        when {
            supportsMeta(requestedType, id) -> requestedType
            supportsMeta(inferredType, id) -> inferredType
            else -> null
        }

    private fun candidates(addons: List<Addon>, requested: String, inferred: String, id: String) =
        addons.mapNotNull { addon ->
            addon.supportedCandidateType(requested, inferred, id)?.let { addon to it }
        }.sortedByDescending { it.second == requested }
            .distinctBy { normalizedAddonKey(it.first.baseUrl) }

    private fun encodePathSegment(value: String): String {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }

    private fun buildMissingMetaFailure(addon: Addon): MetaAttemptFailure {
        return MetaAttemptFailure(
            addonName = addon.displayName,
            kind = MetaFailureKind.MISSING,
            detail = context.getString(com.nuvio.tv.R.string.meta_error_detail_no_metadata_for_id)
        )
    }

    private fun buildAggregateFailureMessage(
        type: String,
        id: String,
        attemptedAddonNames: List<String>,
        failures: List<MetaAttemptFailure>
    ): String {
        if (attemptedAddonNames.isEmpty()) {
            return context.getString(R.string.error_meta_no_addon_for_id, id, type)
        }

        val triedAddons = attemptedAddonNames.joinToString(", ")
        val missingOnly = failures.isNotEmpty() && failures.all { it.kind == MetaFailureKind.MISSING }

        return if (missingOnly) {
            context.getString(R.string.error_meta_tried_none, triedAddons, id, type)
        } else {
            val issueSummary = failures
                .filter { it.kind == MetaFailureKind.REQUEST_FAILED }
                .distinctBy { it.addonName to it.detail }
                .take(3)
                .joinToString("; ") { "${it.addonName}: ${it.detail}" }
            if (issueSummary.isBlank()) {
                context.getString(R.string.error_meta_tried_generic, triedAddons, id, type)
            } else {
                context.getString(R.string.error_meta_tried_issues, triedAddons, id, type, issueSummary)
            }
        }
    }
    
    /**
     * Parses the max-age directive from a Cache-Control header value.
     * Returns the TTL in milliseconds, or [DEFAULT_TTL_MS] if the header is
     * missing or malformed. Applies [MIN_META_TTL_MS] as a floor so that
     * addons responding with no-cache/no-store/max-age=0 still get a short
     * grace period, preventing re-fetches on every details screen visit.
     */
    private fun parseMaxAgeMs(cacheControl: String?): Long {
        if (cacheControl == null) return DEFAULT_TTL_MS
        val parsed = CacheControl.parse(okhttp3.Headers.headersOf("Cache-Control", cacheControl))
        if (parsed.noStore || parsed.noCache) return MIN_META_TTL_MS
        val maxAgeSec = parsed.maxAgeSeconds
        val ttlMs = if (maxAgeSec >= 0) maxAgeSec * 1000L else DEFAULT_TTL_MS
        return maxOf(ttlMs, MIN_META_TTL_MS)
    }

    override fun clearCache() {
        synchronized(channels) {
            channelRevision.incrementAndGet()
            channels.clear()
            channelRequests.clear()
        }
        metaCache.clear()
        addonMetaCache.clear()
        primaryAddonMetaCache.clear()
        serverMetaCache.clear()
        requests.clear()
        inFlightAddonMeta.clear()
    }

    private fun serverMeta(ref: ServerItemRef): Flow<NetworkResult<Meta>> = flow {
        val key = ref.encode()
        serverMetaCache[key]?.takeIf { !it.isExpired() }?.let { cached ->
            emit(NetworkResult.Success(cached.meta))
            return@flow
        }
        emit(NetworkResult.Loading)
        val meta = try {
            serverCatalog.details(ref).meta
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            emit(NetworkResult.Error(context.getString(error.serverFailure().messageRes())))
            return@flow
        }
        serverMetaCache[key] = CachedMeta(meta, System.currentTimeMillis() + SERVER_META_TTL_MS)
        emit(NetworkResult.Success(meta))
    }

    override fun getCachedMeta(type: String, id: String): Meta? {
        if (ServerItemRef.isServerId(id)) return serverMetaCache[id]?.takeIf { !it.isExpired() }?.meta
        val cacheKey = metaLookupCacheKey(type, id)
        return addonMetaCache[cacheKey]?.takeIf { !it.isExpired() }?.meta
    }
}
