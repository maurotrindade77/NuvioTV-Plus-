package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import com.nuvio.tv.R
import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.AddonSourceRenewal
import com.nuvio.tv.domain.repository.RejectedAddonSource
import com.nuvio.tv.domain.repository.StreamRepository
import java.io.IOException
import java.util.WeakHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal enum class RejectedMediaResource(val label: Int) {
    ENTRY(R.string.player_404_media), MANIFEST(R.string.player_404_manifest),
    SEGMENT(R.string.player_404_segment), KEY(R.string.player_404_key), UNKNOWN(R.string.player_404_unknown);

    val canRenewSource get() = this == ENTRY || this == MANIFEST
}

/** The same exception travels from the loader policy to the player's fatal error callback. */
internal class PlaybackLoadFailures {
    private val types = WeakHashMap<InvalidResponseCodeException, Int>()

    @Synchronized fun record(failure: InvalidResponseCodeException, dataType: Int) {
        if (failure.responseCode != 404) return
        if (types.size >= 32) types.clear()
        types[failure] = dataType
    }

    @Synchronized fun classify(failure: InvalidResponseCodeException, source: String, adaptive: Boolean): RejectedMediaResource {
        val type = types.remove(failure)
        return when {
            type == C.DATA_TYPE_MANIFEST -> RejectedMediaResource.MANIFEST
            type == C.DATA_TYPE_DRM -> RejectedMediaResource.KEY
            !adaptive && failure.dataSpec.uri.toString() == source -> RejectedMediaResource.ENTRY
            adaptive && (type == C.DATA_TYPE_MEDIA || type == C.DATA_TYPE_MEDIA_INITIALIZATION) -> RejectedMediaResource.SEGMENT
            failure.dataSpec.uri.toString() == source && type == null -> RejectedMediaResource.ENTRY
            else -> RejectedMediaResource.UNKNOWN
        }
    }
}

internal class SourceRenewalBudget {
    private var used = false
    private var retryAfter = 0L
    private var seekGeneration = 0L

    fun canRetry(now: Long) = now >= retryAfter

    fun reserve(manual: Boolean, now: Long): Boolean {
        if (!canRetry(now) || (used && !manual)) return false
        used = true
        return true
    }

    fun defer(now: Long, delayMs: Long) {
        retryAfter = maxOf(retryAfter, now + delayMs.coerceIn(0, Long.MAX_VALUE - now))
    }

    fun seek() { seekGeneration++ }

    fun progressMark(positionMs: Long) = positionMs to seekGeneration

    fun observeStableProgress(mark: Pair<Long, Long>, positionMs: Long) {
        if (seekGeneration == mark.second && positionMs - mark.first >= 2_000L) used = false
    }

    fun reset() { used = false; retryAfter = 0L; seekGeneration++ }
}

internal data class RenewalResume(val position: Long?, val paused: Boolean)

internal data class PlaybackNotFound(
    val url: String, val generation: Long, val resource: RejectedMediaResource,
    val resume: RenewalResume, val rejectedAtMs: Long,
)

internal data class RenewedPlaybackSource(val replacement: Stream?, val lookup: AddonSourceRenewal)

internal suspend fun renewEquivalentPlaybackSource(
    repository: StreamRepository,
    request: RejectedAddonSource,
    identity: CachedSourceIdentity,
    resolve: suspend (Stream) -> Stream?,
): RenewedPlaybackSource {
    val lookup = repository.renewRejectedSource(request)
    val found = findCachedSourceRefreshCandidate(lookup.streams, request.url, identity)
    val replacement = found?.let { candidate ->
        val unresolved = if (candidate.debridResolved) candidate.copy(url = null, externalUrl = null, debridResolved = false) else candidate
        resolve(unresolved)?.takeIf { stream ->
            val address = stream.getStreamUrl()?.toHttpUrlOrNull() ?: return@takeIf false
            address.newBuilder().username("").password("").build().toString() != request.url
        }
    }
    return RenewedPlaybackSource(replacement, lookup)
}

internal fun PlayerRuntimeController.handlePlaybackNotFound(resource: RejectedMediaResource, paused: Boolean, position: Long, live: Boolean): Boolean {
    if (currentStreamUrl.toHttpUrlOrNull() == null || PlayerMediaSourceFactory.isLoopbackUrl(currentStreamUrl)) return false
    if (sourceRenewalJob?.isActive == true && playbackNotFound?.generation == playbackHttpConsent.generation) return true
    val failure = PlaybackNotFound(currentStreamUrl, playbackHttpConsent.generation, resource,
        RenewalResume(position.takeIf { !live && it > 0 }, paused), System.currentTimeMillis())
    playbackNotFound = failure
    recordLoadingDiagnosticEvent("http_404", context.getString(resource.label), detail = resource.name)
    if (resource.canRenewSource && startPlaybackNotFoundRenewal(failure, manual = false)) return true
    if (resource.canRenewSource) {
        val lookup = currentSourceStreamsRequest()?.let { rejectedSource(it, failure.url) }
        val contentKey = streamCacheKey
        sourceRenewalJob = scope.launch {
            if (!isCurrent(failure)) return@launch
            removeRejectedLastLink(contentKey, failure)
            if (lookup != null && isCurrent(failure)) {
                try { streamRepository.invalidateRejectedSource(lookup) }
                catch (e: CancellationException) { throw e }
                catch (_: IOException) { /* The error and manual retry remain available. */ }
            }
        }
    }
    presentPlaybackNotFound(failure)
    return true
}

internal fun PlayerRuntimeController.retryPlaybackNotFound() {
    val failure = playbackNotFound ?: return
    if (!_uiState.value.canRetryPlaybackNotFound || sourceRenewalJob?.isActive == true || !isCurrent(failure)) return
    if (!sourceRenewalBudget.canRetry(SystemClock.elapsedRealtime())) {
        presentPlaybackNotFound(failure, wait = true)
    } else if (!failure.resource.canRenewSource || !startPlaybackNotFoundRenewal(failure, manual = true)) {
        // A segment, key or unidentified error can be reopened explicitly without requerying /stream.
        playbackNotFound = null
        sourceRenewalBudget.reserve(manual = true, now = SystemClock.elapsedRealtime())
        showRecoveryOverlay()
        releasePlayer(flushPlaybackState = false)
        pendingResumeProgress = null
        _uiState.update { it.copy(pendingSeekPosition = failure.resume.position, canRetryPlaybackNotFound = false) }
        reinitializeCurrentStream(startPaused = failure.resume.paused)
    }
}

private fun PlayerRuntimeController.isCurrent(failure: PlaybackNotFound) =
    playbackNotFound === failure && playbackHttpConsent.generation == failure.generation && currentStreamUrl == failure.url

private fun PlayerRuntimeController.presentPlaybackNotFound(failure: PlaybackNotFound, wait: Boolean = false) {
    if (!isCurrent(failure)) return
    val message = context.getString(failure.resource.label) +
        if (wait) "\n" + context.getString(R.string.player_404_retry_after) else ""
    presentTerminalPlaybackError(message, retryPlaybackNotFound = true)
}

private fun PlayerRuntimeController.startPlaybackNotFoundRenewal(failure: PlaybackNotFound, manual: Boolean): Boolean {
    if (sourceRenewalJob?.isActive == true) return true
    val request = currentSourceStreamsRequest() ?: return false
    val lookup = rejectedSource(request, failure.url) ?: return false
    val policy = deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy ?: return false
    if (!sourceRenewalBudget.reserve(manual, SystemClock.elapsedRealtime())) return false
    val selected = currentCachedSourceIdentity(lookup.addonName)
    val contentKey = streamCacheKey
    errorRetryJob?.cancel()
    cancelNextEpisodeAutoPlayOnFatalError()
    showRecoveryOverlay()
    _uiState.update { it.copy(canRetryPlaybackNotFound = false, isRenewingPlaybackSource = true) }
    sourceRenewalJob = scope.launch {
        val renewed = try {
            withTimeoutOrNull(12_000L) {
                removeRejectedLastLink(contentKey, failure)
                if (!isCurrent(failure)) return@withTimeoutOrNull null
                renewEquivalentPlaybackSource(streamRepository, lookup, selected) { candidate ->
                    val result = directDebridResolver.resolveToPlayableStream(candidate, request.season, request.episode, forceRefresh = true)
                    (result as? DirectDebridPlayableResult.Success)?.stream
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            null
        }
        if (!isCurrent(failure)) return@launch
        if (deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy !== policy) {
            presentPlaybackNotFound(failure)
            return@launch
        }
        renewed?.lookup?.retryAfterMs?.let { sourceRenewalBudget.defer(SystemClock.elapsedRealtime(), it) }
        val replacement = renewed?.replacement
        val stage = if (replacement != null) "renewed" else "exhausted"
        recordLoadingDiagnosticEvent("source_renewal", context.getString(failure.resource.label),
            detail = "$stage resource=${failure.resource.name} status=${renewed?.lookup?.httpStatus} network=${renewed?.lookup?.networkResponse}")
        if (replacement == null) {
            presentPlaybackNotFound(failure, wait = !sourceRenewalBudget.canRetry(SystemClock.elapsedRealtime()))
            return@launch
        }
        val autoSelected = autoSelectedSourceUrl == failure.url
        sourceRenewalJob = null
        playbackNotFound = null
        linkCacheSourceUrl = null
        switchToSourceStream(replacement, renewalResume = failure.resume)
        if (autoSelected) autoSelectedSourceUrl = currentStreamUrl
    }
    return true
}

private fun PlayerRuntimeController.rejectedSource(request: SourceStreamsRequest, url: String): RejectedAddonSource? {
    val addon = currentAddonName?.takeIf(String::isNotBlank) ?: return null
    return RejectedAddonSource(profileId, request.type, request.videoId, request.season, request.episode,
        addon, currentAddonSourceKey, url)
}

private suspend fun PlayerRuntimeController.removeRejectedLastLink(contentKey: String?, failure: PlaybackNotFound) {
    if (contentKey == null) return
    try { streamLinkCacheDataStore.removeRejected(profileId, contentKey, failure.url, failure.rejectedAtMs) }
    catch (_: IOException) { /* A persistence failure does not prevent network renewal. */ }
}

internal fun PlayerRuntimeController.cancelPlaybackSourceRenewal() {
    sourceRenewalJob?.cancel()
    sourceRenewalJob = null
    playbackNotFound = null
    _uiState.update { it.copy(isRenewingPlaybackSource = false) }
}
