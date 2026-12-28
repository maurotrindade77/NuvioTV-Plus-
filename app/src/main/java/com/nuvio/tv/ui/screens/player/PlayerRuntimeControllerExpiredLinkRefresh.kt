package com.nuvio.tv.ui.screens.player

import android.util.Log
import android.os.SystemClock
import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.RejectedAddonSource
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val CACHED_LINK_REFRESH_POLL_COUNT = 30
private const val CACHED_LINK_REFRESH_POLL_INTERVAL_MS = 500L

/** What is known about the selected source, used to find it again among fresh streams. */
internal data class CachedSourceIdentity(
    val addonName: String?,
    val streamName: String?,
    val infoHash: String?,
    val filename: String?,
    val bingeGroup: String?,
    val fileIdx: Int? = null,
    val addonKey: String? = null,
    val description: String? = null,
)

internal fun PlayerRuntimeController.currentCachedSourceIdentity(addonName: String): CachedSourceIdentity {
    val state = _uiState.value
    return CachedSourceIdentity(addonName, state.currentStreamName ?: streamName,
        state.currentStreamInfoHash ?: navigationArgs.infoHash, currentFilename, currentStreamBingeGroup,
        state.currentStreamFileIdx, currentAddonSourceKey, currentStreamDescription)
}

internal fun shouldRefreshPlaybackLink(
    httpStatus: Int?,
    playbackStarted: Boolean,
    hasExpiryHint: Boolean
): Boolean = when (httpStatus) {
    null -> hasExpiryHint
    401, 403, 404, 410 -> !playbackStarted || hasExpiryHint
    else -> false
}

/**
 * Refreshes a selected link rejected at startup, or a reused or signed link that may have expired.
 * One replacement link is tried per recovery, without changing the selected release.
 */
internal fun PlayerRuntimeController.tryRefreshExpiredLinkAfterError(
    errorMessage: String,
    httpStatus: Int?
): Boolean {
    val failedUrl = currentStreamUrl
    if (failedUrl.toHttpUrlOrNull() == null || PlayerMediaSourceFactory.isLoopbackUrl(failedUrl)) return false
    val hasExpiryHint = failedUrl == linkCacheSourceUrl || failedUrl.hasLikelyExpiringPlaybackCredentials()
    if (!shouldRefreshPlaybackLink(httpStatus, hasRenderedFirstFrame, hasExpiryHint)) return false
    val request = currentSourceStreamsRequest() ?: return false
    val addonName = currentAddonName?.takeIf(String::isNotBlank) ?: return false
    val httpGeneration = playbackHttpConsent.generation
    val serial = commandSerial
    fun isCurrent() = serial == commandSerial && playbackHttpConsent.generation == httpGeneration && currentStreamUrl == failedUrl &&
        currentSourceStreamsRequest() == request

    if (!sourceRenewalBudget.reserve(manual = false, now = SystemClock.elapsedRealtime())) return false
    val expected = currentCachedSourceIdentity(addonName)
    val resume = RenewalResume(currentPlaybackPositionMs()?.takeUnless { _playbackTimeline.value.isLive }, userPausedManually)
    val rejectedAt = System.currentTimeMillis()
    linkCacheSourceUrl = null
    Log.i(PlayerRuntimeController.TAG, "Refreshing rejected playback link (HTTP status=$httpStatus)")

    errorRetryJob?.cancel()
    errorRetryJob = scope.launch {
        showRecoveryOverlay()
        streamCacheKey?.let { streamLinkCacheDataStore.removeRejected(profileId, it, failedUrl, rejectedAt) }
        if (!isCurrent()) return@launch
        // Prefer the known installation on MPV too. Preserve the general path for
        // older links without installation identity and leave manual reload alone.
        val key = expected.addonKey
        var candidate: Stream? = null
        if (!key.isNullOrBlank()) {
            val rejected = RejectedAddonSource(profileId, request.type, request.videoId, request.season,
                request.episode, addonName, key, failedUrl)
            val renewed = withTimeoutOrNull(12_000L) { renewSelectedAddon(rejected) }
            if (!isCurrent()) return@launch
            if (renewed?.networkResponse == true) {
                candidate = findCachedSourceRefreshCandidate(renewed.streams, failedUrl, expected)
            }
        } else {
            loadSourceStreams(forceRefresh = true)
            for (poll in 0 until CACHED_LINK_REFRESH_POLL_COUNT) {
                if (!isCurrent()) return@launch
                candidate = findCachedSourceRefreshCandidate(_uiState.value.sourceAllStreams, failedUrl, expected)
                if (candidate != null || sourceStreamsFetchCompleted) break
                delay(CACHED_LINK_REFRESH_POLL_INTERVAL_MS)
            }
        }

        val refreshed = candidate?.let { found ->
            // Prepared debrid results can still hold the rejected URL.
            val unresolved = if (found.debridResolved) {
                found.copy(url = null, externalUrl = null, debridResolved = false)
            } else {
                found
            }
            val result = directDebridResolver.resolveToPlayableStream(
                stream = unresolved,
                season = request.season,
                episode = request.episode,
                forceRefresh = true
            )
            (result as? DirectDebridPlayableResult.Success)?.stream
        }
        val refreshedUrl = refreshed?.getStreamUrl()?.let { url ->
            PlayerMediaSourceFactory.normalizePlaybackRequest(url, emptyMap()).url
        }
        if (!isCurrent()) return@launch

        if (refreshed == null || refreshedUrl.isNullOrBlank() || refreshedUrl == failedUrl) {
            Log.w(PlayerRuntimeController.TAG, "No fresh link was found for the selected source")
            showErrorUnlessSourceFallback(errorMessage)
            return@launch
        }
        val wasAutoSelected = failedUrl == autoSelectedSourceUrl
        switchToSourceStream(refreshed, renewalResume = resume)
        if (wasAutoSelected) autoSelectedSourceUrl = currentStreamUrl
    }
    return true
}

internal fun findCachedSourceRefreshCandidate(
    streams: List<Stream>,
    failedUrl: String,
    expected: CachedSourceIdentity
): Stream? {
    val addonName = expected.addonName?.takeIf(String::isNotBlank) ?: return null
    val knownHash = expected.infoHash?.takeIf(String::isNotBlank)
    val candidates = streams.asSequence()
        .filter { !it.isExternal() && if (expected.addonKey == null) it.addonName == addonName else it.addonSourceKey == expected.addonKey }
        .mapNotNull { stream ->
            val url = stream.getStreamUrl()
            val hasFreshUrl = !url.isNullOrBlank() && url != failedUrl
            val canResolve = stream.debridResolved ||
                (url.isNullOrBlank() && (stream.isDirectDebrid() || stream.needsLocalDebridResolve()))
            if (!hasFreshUrl && !canResolve) return@mapNotNull null

            val hash = stream.getEffectiveInfoHash()?.takeIf(String::isNotBlank)
            val hashMatches = knownHash != null && knownHash.equals(hash, ignoreCase = true)
            if (knownHash != null && hash != null && !hashMatches) return@mapNotNull null
            val fileIdx = stream.getEffectiveFileIdx()
            if (hashMatches && expected.fileIdx != null && fileIdx != null && fileIdx != expected.fileIdx) {
                return@mapNotNull null
            }
            val nameMatches = !expected.streamName.isNullOrBlank() &&
                stream.name == expected.streamName && stream.name != addonName
            val filename = stream.behaviorHints?.filename?.takeIf(String::isNotBlank)
            val knownFilename = expected.filename?.takeIf(String::isNotBlank)
            val filenameMatches = knownFilename != null && filename == knownFilename
            if (knownFilename != null && filename != null && !filenameMatches && !hashMatches) {
                return@mapNotNull null
            }
            if (!hashMatches && !filenameMatches && !nameMatches) return@mapNotNull null
            if (expected.description != null && stream.description != null && stream.description != expected.description &&
                !hashMatches && !filenameMatches) return@mapNotNull null

            var score = 0
            if (hashMatches) score += 60
            if (hashMatches && expected.fileIdx != null && fileIdx == expected.fileIdx) score += 40
            if (nameMatches) score += 20
            if (filenameMatches) score += 30
            if (!expected.bingeGroup.isNullOrBlank() && stream.behaviorHints?.bingeGroup == expected.bingeGroup) {
                score += 10
            }
            score to stream
        }
        .distinct()
        .toList()
    val best = candidates.maxOfOrNull { it.first } ?: return null
    return candidates.singleOrNull { it.first == best }?.second
}
