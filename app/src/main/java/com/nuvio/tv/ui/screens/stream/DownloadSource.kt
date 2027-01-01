package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamDebridCacheState
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Custom add-on types can contain finite recordings. Leave the in-player panels and
// live channel routes alone. The download transport still has to verify the media.
internal fun StreamScreenUiState.useInitialSourceBrowser(): Boolean =
    BuildConfig.FLAVOR == "full" && !channelRoute && (isEpisode || when (contentType.trim().lowercase()) {
        "tv", "channel", "live", "livetv" -> false
        else -> true
    })

internal fun StreamScreenUiState.downloadTitle(inParty: Boolean): String? {
    if (inParty || selectorProfile <= 0 || !useInitialSourceBrowser()) return null
    return title + if (isEpisode) " · T$season E$episode" else ""
}

/** A direct URL, including a previously prepared debrid link, needs no provider request. */
internal fun Stream.needsDownloadResolve(): Boolean {
    if (serverTarget != null || !nzbUrl.isNullOrBlank() || !ytId.isNullOrBlank() ||
        !behaviorHints?.clearKeys.isNullOrBlank() || getStreamUrl() != null ||
        debridCacheStatus?.state == StreamDebridCacheState.NOT_CACHED) return false
    return isDirectDebrid() || (clientResolve == null && needsLocalDebridResolve())
}

// Called only on confirmation. No playback handoff, last-link write, P2P or source fallback.
internal suspend fun resolveDownloadSource(
    stream: Stream,
    season: Int?,
    episode: Int?,
    current: () -> Boolean,
    resolve: suspend (Stream, Int?, Int?) -> DirectDebridPlayableResult
): Stream? {
    currentCoroutineContext().ensureActive()
    if (!current() || !stream.needsDownloadResolve()) return null
    val result = resolve(stream, season, episode)
    currentCoroutineContext().ensureActive()
    val ready = (result as? DirectDebridPlayableResult.Success)?.stream ?: return null
    // The resolver also returns the original stream when that provider isn't configured.
    if (!current() || !ready.debridResolved || ready.url.isNullOrBlank()) return null
    return ready.copy(clientResolve = null, behaviorHints = ready.behaviorHints?.copy(proxyHeaders = null))
}
