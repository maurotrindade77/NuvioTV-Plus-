package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.OriginProgress
import com.nuvio.tv.core.network.OriginStatus
import kotlinx.coroutines.flow.update

import android.content.Context
import android.util.Log
import com.nuvio.tv.R
import com.nuvio.tv.core.network.sourceRetryAfterMs
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.network.safeApiCall
import com.nuvio.tv.core.debrid.DebridStreamPresentation
import com.nuvio.tv.core.debrid.LocalDebridAvailabilityService
import com.nuvio.tv.core.plugin.PluginManager
import com.nuvio.tv.domain.model.pluginBingeGroup
import com.nuvio.tv.core.plugin.resolvePluginSeasonEpisode
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.usenet.BuiltInUsenetService
import com.nuvio.tv.core.usenet.UnplayableReleases
import com.nuvio.tv.core.usenet.UsenetSourceConfiguration
import com.nuvio.tv.core.usenet.UsenetSourceSettings
import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import com.nuvio.tv.data.mapper.toDomain
import com.nuvio.tv.data.mediaserver.ServerStreamSource
import com.nuvio.tv.data.mediaserver.ServerStreams
import com.nuvio.tv.data.mediaserver.messageRes
import com.nuvio.tv.data.mediaserver.serverFailure
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.api.PlaybackAddonStreams
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.DebridSettings
import com.nuvio.tv.domain.model.LocalScraperResult
import com.nuvio.tv.domain.model.PluginRepository
import com.nuvio.tv.domain.model.ProxyHeaders
import com.nuvio.tv.domain.model.ScraperInfo
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.core.streams.supportsResource
import com.nuvio.tv.core.streams.supportsStreamResource
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.StreamRepository
import com.nuvio.tv.domain.repository.AddonSourceRenewal
import com.nuvio.tv.domain.repository.RejectedAddonSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject

private const val TAG = "StreamRepositoryImpl"

class StreamRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AddonApi,
    private val playbackAddonStreams: PlaybackAddonStreams,
    private val addonRepository: AddonRepository,
    private val pluginManager: PluginManager,
    private val profileManager: ProfileManager,
    private val debridSettingsDataStore: DebridSettingsDataStore,
    private val tmdbService: TmdbService,
    private val debridStreamPresentation: DebridStreamPresentation,
    private val localDebridAvailabilityService: LocalDebridAvailabilityService,
    private val usenetSourceSettings: UsenetSourceSettings,
    private val builtInUsenetService: BuiltInUsenetService,
    private val serverStreams: ServerStreams
) : StreamRepository {
    private val httpMode = playbackAddonStreams.httpMode
    private val streamSearchSessions = StreamSearchSessionCache(httpMode.state, activeProfile = profileManager.activeProfileId)
    private val localPluginSearchPaused = MutableStateFlow(false)

    override fun setLocalPluginSearchPaused(paused: Boolean) {
        localPluginSearchPaused.value = paused
    }

    private enum class StreamFailureKind {
        MISSING,
        REQUEST_FAILED
    }

    private data class StreamAttemptFailure(
        val addonName: String,
        val kind: StreamFailureKind,
        val detail: String
    )

    private data class StreamSourceConfigurationSnapshot(
        val profileId: Int,
        val addons: List<Addon>,
        val pluginsEnabled: Boolean,
        val enabledScrapers: List<ScraperInfo>,
        val groupPluginsByRepository: Boolean,
        val pluginRepositories: List<PluginRepository>,
        val debridSettings: DebridSettings,
        val usenetSources: UsenetSourceConfiguration
    )

    override fun getStreamsFromAllAddons(
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        forceRefresh: Boolean,
        priorityBingeGroup: String?,
        preferredPluginOnly: Boolean,
        continuePluginOnly: Boolean,
        contentId: String?,
        onlyOrigin: String?,
    ): Flow<NetworkResult<List<AddonStreams>>> = flow {
        val initialProfile = profileManager.activeProfileId.value
        do {
            val sourceConfiguration = captureSourceConfiguration()
            if (sourceConfiguration.profileId != initialProfile) return@flow
            val isNativeServerRequest = serverStreams.isNativeRequest(videoId)
            val streamAddons = if (isNativeServerRequest || continuePluginOnly) emptyList()
                else sourceConfiguration.addons.filter {
                    (onlyOrigin == null || it.baseUrl.sha256() == onlyOrigin) && it.supportsStreamResource(type, videoId)
                }.let { if (onlyOrigin == null) it else it.take(1) }
            val baseKey = buildStreamSearchRequestKey(sourceConfiguration, type, videoId, season, episode,
                preferredPluginOnly, continuePluginOnly, priorityBingeGroup)
            val policy = if (streamAddons.isEmpty()) null else httpMode.awaitPolicy()
            val refreshThisSearch = forceRefresh
            emitAll(
                streamSearchSessions.observe(baseKey.copy(httpPolicy = policy, onlyOrigin = onlyOrigin), refreshThisSearch) { addonJobs ->
                    fetchStreamsFromAllSources(
                        type = type,
                        videoId = videoId,
                        season = season,
                        episode = episode,
                        streamAddons = streamAddons,
                        addonJobs = addonJobs,
                        httpPolicy = policy,
                        forceRefresh = refreshThisSearch,
                        debridSettings = sourceConfiguration.debridSettings,
                        usenetSources = if (onlyOrigin != null || isNativeServerRequest) UsenetSourceConfiguration() else sourceConfiguration.usenetSources,
                        hasCompatiblePlugins = onlyOrigin == null && !isNativeServerRequest &&
                            sourceConfiguration.pluginsEnabled &&
                            sourceConfiguration.enabledScrapers.any { scraper -> scraper.supportsType(type) },
                        serverSources = if (onlyOrigin != null || continuePluginOnly) emptyList()
                            else serverStreams.sources(type, videoId, season, episode, refreshThisSearch),
                        priorityBingeGroup = priorityBingeGroup,
                        preferredPluginOnly = preferredPluginOnly,
                        continuePluginOnly = continuePluginOnly,
                        contentId = contentId
                    )
                }.map { result ->
                    // Cached results predate releases tried since: label and arrange them on every delivery.
                    if (result !is NetworkResult.Success) result
                    else NetworkResult.Success(BuiltInUsenetService.arrangeOutcomes(result.data, unplayable::contains, unplayable::played,
                        sourceConfiguration.usenetSources.availableFirst, unplayable::sibling))
                }
            )
            // Rejoin a search under the current saved policy. Other collectors can already have started it.
        } while (profileManager.activeProfileId.value == initialProfile && policy != null && httpMode.state.value.policy !== policy)
    }

    private val unplayable by lazy { UnplayableReleases.get(context) }
    override suspend fun getCachedStreamsFromAllAddons(
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        onlyOrigin: String?,
    ): List<AddonStreams>? {
        val key = buildStreamSearchRequestKey(captureSourceConfiguration(), type, videoId, season, episode)
        return streamSearchSessions.peek(key.copy(httpPolicy = httpMode.state.value.policy, onlyOrigin = onlyOrigin))
    }

    private fun buildStreamSearchRequestKey(
        sourceConfiguration: StreamSourceConfigurationSnapshot,
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        preferredPluginOnly: Boolean = false,
        continuePluginOnly: Boolean = false,
        priorityBingeGroup: String? = null
    ): StreamSearchRequestKey = StreamSearchRequestKey(
        profileId = sourceConfiguration.profileId,
        type = type.lowercase(),
        videoId = videoId,
        season = season,
        episode = episode,
        sourceConfiguration = buildSourceConfigurationKey(
            addons = sourceConfiguration.addons,
            pluginsEnabled = sourceConfiguration.pluginsEnabled,
            enabledScrapers = sourceConfiguration.enabledScrapers,
            groupPluginsByRepository = sourceConfiguration.groupPluginsByRepository,
            pluginRepositories = sourceConfiguration.pluginRepositories,
            debridPresentationConfiguration = sourceConfiguration.debridSettings
                .withoutRawCredentials()
                .toString(),
            usenetConfiguration = Json.encodeToString(sourceConfiguration.usenetSources).sha256(),
            serverRevision = serverStreams.revision
        ),
        searchMode = when {
            continuePluginOnly -> "continuePluginOnly"
            preferredPluginOnly -> "preferredPluginOnly"
            else -> ""
        },
        // A full search returns every source; the priority only changes which scraper
        // starts first. Keying on it would make the player's source list search again
        // instead of reusing the stream screen's results.
        priorityBingeGroup = if (continuePluginOnly || preferredPluginOnly) {
            priorityBingeGroup?.trim().orEmpty()
        } else {
            ""
        }
    )

    private suspend fun captureSourceConfiguration(): StreamSourceConfigurationSnapshot {
        while (true) {
            val profileId = profileManager.activeProfileId.value
            val addons = addonRepository.getInstalledAddons().first().enabledAddons()
            val pluginsEnabled = pluginManager.pluginsEnabled.first()
            val enabledScrapers = if (pluginsEnabled) pluginManager.enabledScrapers.first() else emptyList()
            val groupPluginsByRepository = pluginsEnabled && pluginManager.groupStreamsByRepository.first()
            val pluginRepositories = if (groupPluginsByRepository) pluginManager.repositories.first() else emptyList()
            val debridSettings = debridSettingsDataStore.settings.first()
            // Reading the sources decrypts them with the keystore: keep it off the collector's thread.
            val usenetSources = withContext(Dispatchers.IO) { runCatching { usenetSourceSettings.read(profileId) } }
                .getOrDefault(UsenetSourceConfiguration())

            if (profileManager.activeProfileId.value != profileId) continue

            return StreamSourceConfigurationSnapshot(
                profileId = profileId,
                addons = addons,
                pluginsEnabled = pluginsEnabled,
                enabledScrapers = enabledScrapers,
                groupPluginsByRepository = groupPluginsByRepository,
                pluginRepositories = pluginRepositories,
                debridSettings = debridSettings,
                usenetSources = usenetSources
            )
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun fetchStreamsFromAllSources(
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        streamAddons: List<Addon>,
        addonJobs: StreamSearchSessionCache.AddonJobs,
        httpPolicy: PlaybackHttpPolicy?,
        forceRefresh: Boolean,
        debridSettings: DebridSettings,
        usenetSources: UsenetSourceConfiguration,
        hasCompatiblePlugins: Boolean,
        serverSources: List<ServerStreamSource>,
        priorityBingeGroup: String?,
        preferredPluginOnly: Boolean,
        continuePluginOnly: Boolean,
        contentId: String? = null
    ): Flow<NetworkResult<List<AddonStreams>>> = flow {
        emit(NetworkResult.Loading)

        try {
            val attemptedAddonNames = streamAddons.map { it.displayName } + serverSources.map { it.name } +
                if (usenetSources.ready) listOf(BuiltInUsenetService.GROUP_NAME) else emptyList()
            val attemptedFailures = java.util.Collections.synchronizedList(
                mutableListOf<StreamAttemptFailure>()
            )

            val progress = kotlinx.coroutines.flow.MutableStateFlow(
                streamAddons.map { OriginProgress(it.baseUrl.sha256(), it.displayName, OriginStatus.SEARCHING) } +
                    serverSources.map { OriginProgress(it.origin, it.name, OriginStatus.SEARCHING) }
            )
            fun complete(key: String, status: OriginStatus) {
                progress.update { rows -> rows.map { if (it.key == key) it.copy(status = status) else it } }
            }

            // Accumulate results as they arrive
            val accumulatedResults = mutableListOf<AddonStreams>()

            coroutineScope {
                // Channel to receive results as they complete
                val resultChannel = Channel<AddonStreams>(Channel.UNLIMITED)
                
                // Track number of pending jobs
                val totalJobs = streamAddons.size + 2 + serverSources.size
                val completedJobs = java.util.concurrent.atomic.AtomicInteger(0)

                launch {
                    try {
                        if (!usenetSources.ready) return@launch
                        builtInUsenetService.search(usenetSources, type, videoId, season, episode, contentId).collect { result ->
                            result.group?.let { resultChannel.send(it) }
                            result.failure?.let {
                                attemptedFailures += StreamAttemptFailure(BuiltInUsenetService.GROUP_NAME,
                                    StreamFailureKind.REQUEST_FAILED, it)
                            }
                        }
                    } catch (e: Exception) {
                        // Like addon jobs: a failure here must not cancel the sibling searches.
                        if (e is CancellationException) throw e
                        Log.e(TAG, "Built-in Usenet search failed: ${e.javaClass.simpleName}")
                        attemptedFailures += StreamAttemptFailure(BuiltInUsenetService.GROUP_NAME,
                            StreamFailureKind.REQUEST_FAILED,
                            context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_request_failed))
                    } finally {
                        if (completedJobs.incrementAndGet() >= totalJobs) resultChannel.close()
                    }
                }

                // Launch addon jobs
                streamAddons.forEach { addon ->
                    launch {
                        val addonKey = addon.baseUrl.sha256()
                        val job = currentCoroutineContext().job
                        try {
                            if (!addonJobs.register(addonKey, job)) return@launch
                            val streamsResult = getStreamsFromAddon(addon, type, videoId, httpPolicy, forceRefresh)
                            when (streamsResult) {
                                is NetworkResult.Success -> {
                                    if (streamsResult.data.isNotEmpty()) {
                                        complete(addonKey, OriginStatus.READY)
                                        val namedStreams = streamsResult.data.mapIndexed { index, stream ->
                                            stream.copy(addonName = addon.displayName, addonLogo = addon.logo,
                                                addonSourceKey = addonKey, responseIndex = index)
                                        }
                                        resultChannel.send(
                                            AddonStreams(
                                                addonName = addon.displayName,
                                                addonLogo = addon.logo,
                                                streams = namedStreams
                                            )
                                        )
                                    } else {
                                        // Stream endpoint returned empty - try inline
                                        // streams from meta response as fallback.
                                        val inlineStreams = fetchInlineStreamsFromMeta(
                                            addon, type, videoId
                                        )
                                        if (inlineStreams.isNotEmpty()) {
                                            complete(addonKey, OriginStatus.READY)
                                            resultChannel.send(
                                                AddonStreams(
                                                    addonName = addon.displayName,
                                                    addonLogo = addon.logo,
                                                    streams = inlineStreams.mapIndexed { index, stream ->
                                                        stream.copy(addonSourceKey = addonKey, responseIndex = index)
                                                    }
                                                )
                                            )
                                        } else {
                                            complete(addonKey, OriginStatus.EMPTY)
                                            attemptedFailures += buildMissingStreamFailure(addon)
                                        }
                                    }
                                }
                                is NetworkResult.Error -> {
                                    complete(addonKey, if (streamsResult.code in listOf(408,504) ||
                                        streamsResult.message.contains("timeout",true) || streamsResult.message.contains("tempo esgotado",true))
                                        OriginStatus.TIMEOUT else OriginStatus.FAILED)
                                    attemptedFailures += buildAddonFailure(addon, streamsResult)
                                }
                                NetworkResult.Loading -> Unit
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            complete(addonKey, if (e is java.net.SocketTimeoutException) OriginStatus.TIMEOUT else OriginStatus.FAILED)
                            Log.e(TAG, "Addon ${addon.name} failed: ${e.javaClass.simpleName}")
                            attemptedFailures += StreamAttemptFailure(
                                addonName = addon.displayName,
                                kind = StreamFailureKind.REQUEST_FAILED,
                                detail = e.message ?: context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_request_failed)
                            )
                        } finally {
                            addonJobs.unregister(addonKey, job)
                            if (completedJobs.incrementAndGet() >= totalJobs) {
                                resultChannel.close()
                            }
                        }
                    }
                }

                serverSources.forEach { source ->
                    launch {
                        try {
                            val streams = source.load()
                            complete(source.origin, if (streams.isEmpty()) OriginStatus.EMPTY else OriginStatus.READY)
                            if (streams.isNotEmpty()) {
                                resultChannel.send(AddonStreams(addonName = source.name, addonLogo = null, streams = streams))
                            } else {
                                attemptedFailures += StreamAttemptFailure(
                                    addonName = source.name,
                                    kind = StreamFailureKind.MISSING,
                                    detail = context.getString(R.string.stream_error_detail_no_streams_for_id)
                                )
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            complete(source.origin, if (e is java.net.SocketTimeoutException) OriginStatus.TIMEOUT else OriginStatus.FAILED)
                            attemptedFailures += StreamAttemptFailure(
                                addonName = source.name,
                                kind = StreamFailureKind.REQUEST_FAILED,
                                detail = context.getString(e.serverFailure().messageRes())
                            )
                        } finally {
                            if (completedJobs.incrementAndGet() >= totalJobs) {
                                resultChannel.close()
                            }
                        }
                    }
                }

                launch {
                    try {
                        if (!hasCompatiblePlugins) return@launch

                        val tmdbId = tmdbService.ensureTmdbId(videoId, type)
                        Log.d(TAG, "Video ID: $videoId -> TMDB ID: $tmdbId (type: $type)")
                        val pluginRequest = buildPluginRequest(tmdbId, type, videoId)
                            ?: return@launch
                        val (pluginSeason, pluginEpisode) = resolvePluginSeasonEpisode(
                            videoId = videoId,
                            season = season,
                            episode = episode
                        )
                        val runPlugins: suspend () -> Unit = {
                            streamLocalPlugins(
                                pluginId = pluginRequest.id,
                                mediaType = pluginRequest.mediaType,
                                pluginSource = pluginRequest.source,
                                season = pluginSeason,
                                episode = pluginEpisode,
                                priorityBingeGroup = priorityBingeGroup,
                                preferredPluginOnly = preferredPluginOnly,
                                resultChannel = resultChannel
                            )
                        }
                        if (continuePluginOnly) {
                            // Playback pause and closing the episode list suspend ordinary
                            // plugin work. The next-episode scraper has to keep running.
                            runPlugins()
                        } else {
                            localPluginSearchPaused
                                .transformLatest { paused ->
                                    if (!paused) {
                                        runPlugins()
                                        emit(Unit)
                                    }
                                }
                                .first()
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.e(TAG, "Plugin execution failed: ${e.javaClass.simpleName}")
                    } finally {
                        if (completedJobs.incrementAndGet() >= totalJobs) {
                            resultChannel.close()
                        }
                    }
                }

                // Emit results as they arrive
                for (result in resultChannel) {
                    val checkingResult = localDebridAvailabilityService.markChecking(listOf(result)).firstOrNull() ?: result
                    val checkedResult = localDebridAvailabilityService.annotateCachedAvailability(listOf(checkingResult)).firstOrNull() ?: checkingResult
                    mergePresentedResult(accumulatedResults, checkedResult, debridSettings)
                    emit(NetworkResult.Success(accumulatedResults.toList()).also { it.searchProgress = progress })
                    Log.d(TAG, "Emitted ${accumulatedResults.size} addon(s), latest: ${checkedResult.addonName} with ${checkedResult.streams.size} streams")
                }
            }

            // Emit final result (even if empty)
            if (accumulatedResults.isEmpty()) {
                val errorMessage = buildAggregateFailureMessage(
                    type = type,
                    id = videoId,
                    attemptedAddonNames = attemptedAddonNames,
                    failures = attemptedFailures.toList()
                )
                if (errorMessage != null) {
                    emit(NetworkResult.Error(errorMessage).also { it.searchProgress = progress })
                } else {
                    emit(NetworkResult.Success(emptyList<AddonStreams>()).also { it.searchProgress = progress })
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Failed to fetch streams: ${e.javaClass.simpleName}")
            emit(NetworkResult.Error(e.message ?: context.getString(com.nuvio.tv.R.string.stream_error_fetch_failed)))
        }
    }

    private fun buildSourceConfigurationKey(
        addons: List<Addon>,
        pluginsEnabled: Boolean,
        enabledScrapers: List<ScraperInfo>,
        groupPluginsByRepository: Boolean,
        pluginRepositories: List<PluginRepository>,
        debridPresentationConfiguration: String,
        usenetConfiguration: String,
        serverRevision: Int
    ): String = buildString {
        append("addons:")
        addons.forEach { addon ->
            append("|addon:").append(addon)
        }
        append("plugins:").append(pluginsEnabled)
        append("|grouped:").append(groupPluginsByRepository)
        enabledScrapers.forEach { scraper ->
            append("|scraper:").append(scraper)
        }
        if (groupPluginsByRepository) {
            pluginRepositories.forEach { repository ->
                append("|repo:").append(repository)
            }
        }
        append("|debrid:").append(debridPresentationConfiguration)
        append("|usenet:").append(usenetConfiguration)
        append("|servers:").append(serverRevision)
    }.sha256()

    private fun DebridSettings.withoutRawCredentials(): DebridSettings = copy(
        torboxApiKey = torboxApiKey.sha256(),
        premiumizeApiKey = premiumizeApiKey.sha256(),
        realDebridApiKey = realDebridApiKey.sha256()
    )

    private fun String.sha256(): String = sourceInstallationKey(this)

    private data class PluginRequest(
        val id: String,
        val mediaType: String,
        val source: String
    )

    private fun buildPluginRequest(tmdbId: String?, type: String, videoId: String): PluginRequest? {
        if (tmdbId != null) {
            return PluginRequest(
                id = tmdbId,
                mediaType = normalizeTmdbPluginType(type),
                source = "TMDB"
            )
        }

        if (!videoId.canRunLocalPlugins()) return null

        return PluginRequest(
            id = if (videoId.startsWith("kitsu:", ignoreCase = true)) {
                cleanKitsuPluginId(videoId)
            } else {
                videoId
            },
            mediaType = type.lowercase(),
            source = videoId.substringBefore(":").uppercase()
        )
    }

    private fun normalizeTmdbPluginType(type: String): String {
        return when (type.lowercase()) {
            "series", "tv", "show" -> "tv"
            else -> type.lowercase()
        }
    }

    private fun cleanKitsuPluginId(videoId: String): String {
        val parts = videoId.split(":")
        return if (parts.size > 2 && parts.last().toIntOrNull() != null) {
            parts.dropLast(1).joinToString(":")
        } else {
            videoId
        }
    }

    private suspend fun mergePresentedResult(
        accumulatedResults: MutableList<AddonStreams>,
        result: AddonStreams,
        debridSettings: DebridSettings
    ) {
        val existingIndex = accumulatedResults.indexOfFirst { it.addonName == result.addonName }
        if (existingIndex >= 0) {
            val existing = accumulatedResults[existingIndex]
            val merged = existing.copy(
                streams = if (result.addonName == BuiltInUsenetService.GROUP_NAME && result.streams.all { it.isUsenet() }) result.streams
                    else mergeStreams(existing.streams, result.streams)
            )
            accumulatedResults[existingIndex] = presentStreams(merged, debridSettings)
        } else {
            accumulatedResults.add(presentStreams(result, debridSettings))
        }
    }

    private fun presentStreams(result: AddonStreams, debridSettings: DebridSettings): AddonStreams {
        return debridStreamPresentation.apply(
            groups = listOf(result),
            settings = debridSettings,
            includeBadgeMatches = false
        ).firstOrNull() ?: result
    }

    private fun mergeStreams(existing: List<Stream>, incoming: List<Stream>): List<Stream> {
        val streamsByKey = LinkedHashMap<String, Stream>()
        existing.forEach { stream -> streamsByKey[stream.dedupKey()] = stream }
        incoming.forEach { stream -> streamsByKey[stream.dedupKey()] = stream }
        return streamsByKey.values.toList()
    }

    /**
     * Stream local plugin results - each scraper sends results individually
     */
    private fun String.canRunLocalPlugins(): Boolean {
        return startsWith("kitsu:", ignoreCase = true) ||
            startsWith("anilist:", ignoreCase = true) ||
            startsWith("mal:", ignoreCase = true)
    }

    private suspend fun streamLocalPlugins(
        pluginId: String,
        mediaType: String,
        pluginSource: String,
        season: Int?,
        episode: Int?,
        priorityBingeGroup: String?,
        preferredPluginOnly: Boolean,
        resultChannel: Channel<AddonStreams>
    ) {
        // Check if plugins are enabled
        if (!pluginManager.pluginsEnabled.first()) {
            Log.d(TAG, "Plugins are disabled")
            return
        }

        Log.d(TAG, "Streaming plugins for $pluginSource: $pluginId, type: $mediaType")

        try {
            val groupByRepository = pluginManager.groupStreamsByRepository.first()
            val repositoriesById = if (groupByRepository) {
                pluginManager.repositories.first().associateBy { it.id }
            } else {
                emptyMap()
            }

            // Collect streaming results from each scraper
            pluginManager.executeScrapersStreaming(
                tmdbId = pluginId,
                mediaType = mediaType,
                season = season,
                episode = episode,
                priorityBingeGroup = priorityBingeGroup,
                preferredPluginOnly = preferredPluginOnly
            ).collect { (scraper, results) ->
                if (results.isNotEmpty()) {
                    val addonName = scraper.pluginAddonName(groupByRepository, repositoriesById)
                    val addonStreams = AddonStreams(
                        addonName = addonName,
                        addonLogo = null,
                        streams = results.mapIndexed { index, result ->
                            result.toPluginStream(scraper, addonName).copy(responseIndex = index)
                        }
                    )
                    resultChannel.send(addonStreams)
                    Log.d(TAG, "Streamed ${results.size} results from ${scraper.name}")
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "Failed to stream plugins: ${e.javaClass.simpleName}")
        }
    }

    private fun ScraperInfo.pluginAddonName(
        groupByRepository: Boolean,
        repositoriesById: Map<String, PluginRepository>
    ): String {
        if (!groupByRepository) return name
        return repositoriesById[repositoryId]?.name?.takeIf { it.isNotBlank() } ?: name
    }

    private fun LocalScraperResult.toPluginStream(scraper: ScraperInfo, addonName: String): Stream {
        val baseTitle = title.takeIf { it.isNotBlank() }
        val baseName = name?.takeIf { it.isNotBlank() }
        val quality = quality?.takeIf { it.isNotBlank() }
        val qualityLabel = quality ?: context.getString(com.nuvio.tv.R.string.stream_quality_unknown)
        val displayName = buildString {
            append(baseName ?: baseTitle ?: scraper.name)
            if (!toString().contains(qualityLabel)) {
                append(" - ").append(qualityLabel)
            }
        }.takeIf { it.isNotBlank() }
        val displayTitle = (baseTitle ?: baseName ?: scraper.name).takeIf { it.isNotBlank() }

        return Stream(
            name = displayName,
            title = displayTitle,
            url = url,
            addonName = addonName,
            pluginSourceName = scraper.name,
            addonSourceKey = "plugin:" + ("${scraper.repositoryId}:" +
                (if (addonName == scraper.name) scraper.id else addonName)).sha256(),
            addonLogo = null,
            description = buildDescription(this),
            behaviorHints = StreamBehaviorHints(
                notWebReady = null,
                bingeGroup = pluginBingeGroup(scraperId = scraper.id, url = url, name = name, title = title, language = language, quality = quality),
                countryWhitelist = null,
                proxyHeaders = headers?.let { ProxyHeaders(request = it, response = null) },
                audioDelayMs = audioDelayMs,
                audioDelayLanguage = audioDelayLanguage,
                clearKeys = clearKeys
            ),
            infoHash = infoHash,
            fileIdx = null,
            ytId = null,
            externalUrl = null,
            quality = quality,
            qualityValue = parseQualityValue(quality),
            subtitles = subtitles,
            declaredType = type
        )
    }

    private fun Stream.dedupKey(): String {
        val base = infoHash?.lowercase()?.let { hash -> "$hash:${fileIdx ?: ""}" }
            ?: clientResolve?.infoHash?.lowercase()?.let { hash -> "$hash:${clientResolve.fileIdx}" }
            ?: url
            ?: externalUrl
            ?: ytId
            ?: serverTarget?.key()
            ?: "${addonName}:${name}:${title}"
        val nameSuffix = if (base == url) {
            val discriminator = name?.takeIf { it.isNotBlank() }
            if (discriminator != null) "|$discriminator" else ""
        } else ""
        return "$addonSourceKey|$pluginSourceName|$base$nameSuffix"
    }

    /**
     * Build a description string from scraper result
     */
    private fun buildDescription(result: com.nuvio.tv.domain.model.LocalScraperResult): String? {
        // Quality is shown in the stream name — only show size/language in description
        val parts = mutableListOf<String>()
        result.size?.let { parts.add(it) }
        result.language?.let { parts.add(it) }
        return if (parts.isNotEmpty()) parts.joinToString(" • ") else null
    }

    private fun parseQualityValue(quality: String?): Int {
        if (quality == null) return -1
        val lower = quality.lowercase()
        return when {
            lower.contains("4k") || lower.contains("2160") -> 2160
            lower.contains("1080") -> 1080
            lower.contains("800") -> 800
            lower.contains("720") -> 720
            lower.contains("480") -> 480
            lower.contains("360") -> 360
            else -> -1
        }
    }

    override suspend fun getStreamsFromAddon(
        addon: Addon,
        type: String,
        videoId: String
    ): NetworkResult<List<Stream>> = getStreamsFromAddon(addon, type, videoId, httpPolicy = null)

    private fun StreamSourceConfigurationSnapshot.findRejectedAddon(source: RejectedAddonSource): Addon? =
        addons.singleOrNull {
            it.supportsStreamResource(source.type, source.videoId) &&
                if (source.addonSourceKey == null) it.displayName == source.addonName
                else it.baseUrl.sha256() == source.addonSourceKey
        }

    override suspend fun invalidateRejectedSource(source: RejectedAddonSource) {
        val config = captureSourceConfiguration()
        if (config.profileId != source.profileId) return
        val addon = config.findRejectedAddon(source) ?: return
        val policy = httpMode.state.value.policy ?: return
        val key = buildStreamSearchRequestKey(config, source.type, source.videoId, source.season, source.episode)
            .copy(httpPolicy = policy)
        streamSearchSessions.rejectLink(key, addon.baseUrl.sha256(), source.url, refreshing = false)
    }

    override suspend fun renewRejectedSource(source: RejectedAddonSource): AddonSourceRenewal = coroutineScope {
        val config = captureSourceConfiguration()
        if (config.profileId != source.profileId) return@coroutineScope AddonSourceRenewal()
        val addon = config.findRejectedAddon(source) ?: return@coroutineScope AddonSourceRenewal()
        val policy = httpMode.awaitPolicy()
        fun current() = httpMode.state.value.policy === policy && profileManager.activeProfileId.value == source.profileId
        if (!current()) return@coroutineScope AddonSourceRenewal()
        val key = buildStreamSearchRequestKey(config, source.type, source.videoId, source.season, source.episode)
            .copy(httpPolicy = policy)
        val addonKey = addon.baseUrl.sha256()
        val renewal = streamSearchSessions.rejectLink(key, addonKey, source.url)

        val lookup = async(start = CoroutineStart.LAZY) {
            observeResponse({ profileManager.addonObservation(addonKey, com.nuvio.tv.data.local.ToolStage.LINK) },
                { it.streams.isNullOrEmpty() }) {
                playbackAddonStreams.getStreams(addonStreamUrl(addon, source.type, source.videoId), policy, forceRefresh = true)
            }
        }
        val watch = launch(start = CoroutineStart.UNDISPATCHED) {
            combine(httpMode.state, profileManager.activeProfileId) { mode, profile ->
                mode.policy === policy && profile == source.profileId
            }.first { !it }
            lookup.cancel()
        }
        try {
            if (!current()) return@coroutineScope AddonSourceRenewal()
            val response = lookup.await()
            response.errorBody()?.close()
            if (!current()) return@coroutineScope AddonSourceRenewal()
            val networkResponse = response.raw().networkResponse
            val fresh = networkResponse != null && networkResponse.code != 304
            val sources = response.body()?.streams.orEmpty().takeIf { fresh }.orEmpty().mapIndexed { index, dto ->
                dto.toDomain(addon.displayName, addon.logo).copy(addonSourceKey = addonKey, responseIndex = index)
            }
            if (sources.isNotEmpty()) {
                val group = AddonStreams(addon.displayName, addon.logo, sources)
                val checking = localDebridAvailabilityService.markChecking(listOf(group)).firstOrNull() ?: group
                val available = localDebridAvailabilityService.annotateCachedAvailability(listOf(checking)).firstOrNull() ?: checking
                if (!current()) return@coroutineScope AddonSourceRenewal()
                streamSearchSessions.publishRenewedAddon(renewal, presentStreams(available, config.debridSettings))
            }
            AddonSourceRenewal(
                streams = sources,
                httpStatus = response.code(),
                retryAfterMs = if (response.code() in setOf(429, 502, 503)) sourceRetryAfterMs(response.headers()["Retry-After"]) else null,
                networkResponse = fresh,
                retryable = response.code() in setOf(408, 429) ||
                    (response.code() in 500..599 && response.code() !in setOf(501, 505)),
            )
        } catch (error: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (current()) throw error
            AddonSourceRenewal()
        } catch (_: com.nuvio.tv.core.network.MediaRedirectFailure) {
            AddonSourceRenewal()
        } catch (_: javax.net.ssl.SSLException) {
            AddonSourceRenewal()
        } catch (_: java.io.IOException) {
            AddonSourceRenewal(retryable = true)
        } catch (_: Exception) {
            AddonSourceRenewal()
        } finally {
            watch.cancel()
            lookup.cancel()
            withContext(NonCancellable) { streamSearchSessions.finishRenewal(renewal) }
        }
    }

    private suspend fun getStreamsFromAddon(
        addon: Addon,
        type: String,
        videoId: String,
        httpPolicy: PlaybackHttpPolicy?,
        forceRefresh: Boolean = false,
    ): NetworkResult<List<Stream>> {
        val streamUrl = addonStreamUrl(addon, type, videoId)

        // Display info comes from the installed addon the caller already holds. Calling
        // addonRepository.fetchAddon() here caused an unconditional manifest GET ahead of every
        // queried addon's stream request: fetchAddon is the low-level fetch that does not consult
        // the cache, so this sidestepped the manifest-cache policy in AddonRepositoryImpl.
        val addonName = addon.displayName
        val addonLogo = addon.logo
        val addonKey = addon.baseUrl.sha256()

        return when (val result = safeApiCall(context) {
            observeResponse({ profileManager.addonObservation(addonKey, com.nuvio.tv.data.local.ToolStage.SOURCES) },
                { it.streams.isNullOrEmpty() }) {
                playbackAddonStreams.getStreams(streamUrl, httpPolicy, forceRefresh)
            }
        }) {
            is NetworkResult.Success -> {
                val streams = result.data.streams?.map { 
                    it.toDomain(addonName, addonLogo).copy(addonSourceKey = addonKey)
                } ?: emptyList()
                Log.d(TAG, "Streams success addon=$addonName count=${streams.size}")
                NetworkResult.Success(streams)
            }
            is NetworkResult.Error -> {
                Log.w(
                    TAG,
                    "Streams failed addon=$addonName code=${result.code}"
                )
                result
            }
            NetworkResult.Loading -> NetworkResult.Loading
        }
    }

    private fun addonStreamUrl(addon: Addon, type: String, videoId: String): String {
        val cleanBaseUrl = addon.baseUrl
        val basePath = cleanBaseUrl.substringBefore('?').trimEnd('/')
        val query = cleanBaseUrl.substringAfter('?', "").takeIf(String::isNotEmpty)?.let { "?$it" }.orEmpty()
        return "$basePath/stream/${encodePathSegment(type)}/${encodePathSegment(videoId)}.json$query"
    }

    /**
     * Fetch meta for the given content and extract inline streams from the
     * matching video entry.  Returns an empty list when the addon doesn't
     * support meta or the video has no inline streams.
     */
    private suspend fun fetchInlineStreamsFromMeta(
        addon: Addon,
        type: String,
        videoId: String
    ): List<Stream> {
        // For inline streams the meta is fetched using the content-level ID
        // (everything before the video-specific suffix).  For "other" type
        // the videoId IS the content ID; for series it is contentId:S:E.
        // Video ID formats:
        //   tt1234567:1:5      → metaId = tt1234567
        //   mal:63375:1:5      → metaId = mal:63375
        //   kitsu:12345:2      → metaId = kitsu:12345
        // Strategy: drop up to 2 trailing numeric segments (season, episode)
        // but never reduce below 2 segments for prefixed IDs (mal:X, kitsu:X).
        val metaId = run {
            val parts = videoId.split(":")
            if (parts.size <= 1) return@run videoId
            // Count trailing numeric segments
            val trailingNumericCount = parts.reversed().takeWhile { it.toIntOrNull() != null }.size
            // Keep at least 2 segments for prefixed IDs (e.g. "mal:63375"),
            // or 1 segment for IMDB-style IDs (e.g. "tt1234567")
            val firstSegment = parts.first()
            val minSegments = if (firstSegment.startsWith("tt") || firstSegment.toIntOrNull() != null) 1 else 2
            val segmentsToDrop = trailingNumericCount.coerceAtMost((parts.size - minSegments).coerceAtLeast(0))
            if (segmentsToDrop > 0) {
                parts.dropLast(segmentsToDrop).joinToString(":")
            } else {
                videoId
            }
        }
        val cleanBaseUrl = addon.baseUrl.trimEnd('/')
        val queryStart = cleanBaseUrl.indexOf('?')
        val basePath = if (queryStart >= 0) cleanBaseUrl.substring(0, queryStart).trimEnd('/') else cleanBaseUrl
        val baseQuery = if (queryStart >= 0) cleanBaseUrl.substring(queryStart) else ""
        val encodedType = encodePathSegment(type)
        if (!addon.supportsResource("meta", type, metaId)) return emptyList()
        val encodedMetaId = encodePathSegment(metaId)
        val metaUrl = "$basePath/meta/$encodedType/$encodedMetaId.json$baseQuery"
        Log.d(TAG, "Fetching inline streams via metadata")
        return try {
            when (val result = safeApiCall(context) { api.getMeta(metaUrl) }) {
                is NetworkResult.Success -> {
                    val metaDto = result.data.meta ?: return emptyList()
                    val matchingVideo = metaDto.videos?.firstOrNull { it.id == videoId }
                    val streams = matchingVideo?.streams
                        ?.mapNotNull { it.toDomain(addon.displayName, addon.logo) }
                        ?: emptyList()
                    Log.d(TAG, "Inline streams from meta: found=${streams.size}")
                    streams
                }
                else -> emptyList()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Failed to fetch inline streams from meta : ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    private fun buildMissingStreamFailure(addon: Addon): StreamAttemptFailure {
        return StreamAttemptFailure(
            addonName = addon.displayName,
            kind = StreamFailureKind.MISSING,
            detail = context.getString(com.nuvio.tv.R.string.stream_error_detail_no_streams_for_id)
        )
    }

    private fun buildAddonFailure(addon: Addon, error: NetworkResult.Error): StreamAttemptFailure {
        if (error.code == 404 || error.message.equals("Not Found", ignoreCase = true)) {
            return buildMissingStreamFailure(addon)
        }
        val normalizedReason = when {
            error.message.contains("Unable to resolve host", ignoreCase = true) ->
                context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_unreachable)
            error.message.contains("Failed to connect", ignoreCase = true) ->
                context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_connection_failed)
            error.message.contains("timeout", ignoreCase = true) ->
                context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_timeout)
            error.message.contains("CLEARTEXT communication", ignoreCase = true) ->
                context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_cleartext_blocked)
            error.message.isBlank() ->
                context.getString(com.nuvio.tv.R.string.stream_error_detail_addon_request_failed)
            else -> error.message.replaceFirstChar { char ->
                if (char.isLowerCase()) char.titlecase() else char.toString()
            }
        }
        val httpSuffix = error.code?.let { " (HTTP $it)" } ?: ""
        return StreamAttemptFailure(
            addonName = addon.displayName,
            kind = StreamFailureKind.REQUEST_FAILED,
            detail = "$normalizedReason$httpSuffix"
        )
    }

    private fun buildAggregateFailureMessage(
        type: String,
        id: String,
        attemptedAddonNames: List<String>,
        failures: List<StreamAttemptFailure>
    ): String? {
        if (attemptedAddonNames.isEmpty()) {
            return context.getString(R.string.error_stream_no_supported_addon, type)
        }

        val triedAddons = attemptedAddonNames.joinToString(", ")
        val missingOnly = failures.isNotEmpty() && failures.all { it.kind == StreamFailureKind.MISSING }
        if (failures.isEmpty() || missingOnly) {
            return context.getString(R.string.error_stream_tried_none, triedAddons, id, type)
        }

        val issueSummary = failures
            .filter { it.kind == StreamFailureKind.REQUEST_FAILED }
            .distinctBy { it.addonName to it.detail }
            .take(3)
            .joinToString("; ") { "${it.addonName}: ${it.detail}" }

        return if (issueSummary.isBlank()) {
            context.getString(R.string.error_stream_tried_generic, triedAddons, id, type)
        } else {
            context.getString(R.string.error_stream_tried_issues, triedAddons, id, type, issueSummary)
        }
    }

    private fun encodePathSegment(value: String): String {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}

internal fun sourceInstallationKey(value: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }
