package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import com.nuvio.tv.core.util.findCause
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import com.nuvio.tv.R
import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.repository.AddonSourceRenewal
import com.nuvio.tv.domain.repository.RejectedAddonSource
import com.nuvio.tv.domain.repository.StreamRepository
import java.io.IOException
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal enum class RejectedMediaResource(val label: Int) {
    ENTRY(R.string.player_404_media),
    MANIFEST(R.string.player_404_manifest),
    INITIALIZATION(R.string.player_404_segment),
    SEGMENT(R.string.player_404_segment),
    KEY(R.string.player_404_key),
    UNKNOWN(R.string.player_404_unknown);

    val canRenewSource get() = this == ENTRY || this == MANIFEST
}

/** The same exception travels from the loader policy to the player's fatal error callback. */
internal class PlaybackLoadFailures {
    private val types = WeakHashMap<InvalidResponseCodeException, Int>()

    @Synchronized fun record(failure: InvalidResponseCodeException, dataType: Int) {
        if (types.size >= 32) types.clear()
        types[failure] = dataType
    }

    @Synchronized fun classify(failure: InvalidResponseCodeException, source: String, adaptive: Boolean): RejectedMediaResource {
        val type = types.remove(failure)
        return when {
            type == C.DATA_TYPE_MANIFEST -> RejectedMediaResource.MANIFEST
            type == C.DATA_TYPE_DRM -> RejectedMediaResource.KEY
            !adaptive && failure.dataSpec.uri.toString() == source -> RejectedMediaResource.ENTRY
            adaptive && type == C.DATA_TYPE_MEDIA_INITIALIZATION -> RejectedMediaResource.INITIALIZATION
            adaptive && type == C.DATA_TYPE_MEDIA -> RejectedMediaResource.SEGMENT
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
        if (hasStableProgress(mark, positionMs)) used = false
    }

    fun hasStableProgress(mark: Pair<Long, Long>, positionMs: Long): Boolean =
        seekGeneration == mark.second && positionMs - mark.first >= 2_000L

    fun reset() { used = false; retryAfter = 0L; seekGeneration++ }
}

internal data class RenewalResume(val position: Long?, val paused: Boolean)

private val recoveryIncidentIds = AtomicLong()

internal data class PlaybackRecoveryFailure(
    val message: String,
    val resource: RejectedMediaResource?,
    val status: Int?,
    val renew: Boolean,
    val renewBeforeReopening: Boolean,
    val canReopen: Boolean,
    val retryAfterMs: Long? = null,
)

internal class PlaybackRecoveryIncident(
    val policy: PlaybackHttpPolicy,
    val resume: RenewalResume,
    initialUrl: String,
    var failure: PlaybackRecoveryFailure,
) {
    val id = recoveryIncidentIds.incrementAndGet()
    var attempts = 0
        private set
    private var lastLookupMs: Long? = null
    private val attemptedUrls = hashSetOf(initialUrl.toHttpUrlOrNull()?.recoveryUrlKey() ?: initialUrl)
    var paused = resume.paused
    var preparing = false
    private var serverDeadlineMs = 0L

    fun deferForServer(now: Long, delayMs: Long?) {
        if (delayMs != null) {
            serverDeadlineMs = maxOf(serverDeadlineMs, now + delayMs.coerceIn(0L, Long.MAX_VALUE - now))
        }
    }

    fun serverWaitMs(now: Long): Long = (serverDeadlineMs - now).coerceAtLeast(0L)

    fun delayMs(now: Long): Long = maxOf(
        when (attempts) {
            0 -> 2_000L
            1 -> 5_000L
            2 -> 15_000L
            3 -> 30_000L
            else -> 60_000L
        },
        serverWaitMs(now)
    )

    fun nextAttempt(): Int {
        if (attempts < Int.MAX_VALUE) attempts++
        return attempts
    }

    fun reserveLookup(now: Long): Boolean {
        if (lastLookupMs?.let { now - it < 60_000L } == true) return false
        lastLookupMs = now
        return true
    }

    fun useReplacement(url: String): Boolean = attemptedUrls.add(url)
}

private fun HttpUrl.recoveryUrlKey(): String = newBuilder().username("").password("").fragment(null).build().toString()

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
            address.recoveryUrlKey() != request.url.toHttpUrlOrNull()?.recoveryUrlKey()
        }
    }
    return RenewedPlaybackSource(replacement, lookup)
}

internal fun PlayerRuntimeController.handleNetworkPlaybackFailure(
    error: PlaybackException,
    message: String,
    position: Long,
    live: Boolean,
    paused: Boolean,
    response: InvalidResponseCodeException?,
    resource: RejectedMediaResource?,
): Boolean {
    val http = currentStreamUrl.toHttpUrlOrNull()
    val rtsp = currentStreamUrl.startsWith("rtsp://", ignoreCase = true)
    if ((!rtsp && http == null) || PlayerMediaSourceFactory.isLoopbackUrl(currentStreamUrl)) return false
    val status = response?.responseCode
    val expiryHint = currentStreamUrl == linkCacheSourceUrl || currentStreamUrl.hasLikelyExpiringPlaybackCredentials()
    val renewable = http != null && !currentAddonSourceKey.isNullOrBlank() && resource != RejectedMediaResource.KEY &&
        when (status) {
            404 -> resource?.canRenewSource == true || resource == RejectedMediaResource.SEGMENT ||
                resource == RejectedMediaResource.INITIALIZATION || expiryHint
            401, 403, 410 -> shouldRefreshPlaybackLink(status, hasRenderedFirstFrame, expiryHint)
            null -> expiryHint && error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
            else -> false
        }
    val networkFailure = when (status) {
        404, 408, 429, in 500..504, in 506..599 -> status != 501
        null -> error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            error.findCause<java.net.SocketTimeoutException>() != null ||
            error.findCause<java.net.SocketException>() != null ||
            error.findCause<java.net.UnknownHostException>() != null
        else -> false
    }
    val canReopen = (networkFailure && error.findCause<javax.net.ssl.SSLException>() == null) ||
        LiveWindowPlaybackRecovery.isLiveWindowFailure(error, live)
    val renewFirst = renewable && (resource?.canRenewSource == true || status == 401 || status == 403 || status == 410 ||
        (status == null && !canReopen && error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
    if (!canReopen && !renewFirst) {
        if (playbackRecovery != null) cancelPlaybackSourceRenewal()
        return false
    }
    val retryAfter = response?.headerFields?.entries
        ?.firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }?.value?.firstOrNull()
        ?.let { com.nuvio.tv.core.network.sourceRetryAfterMs(it) }
    val failure = PlaybackRecoveryFailure(message, resource, status, renewable, renewFirst, canReopen, retryAfter)
    return startPlaybackRecovery(failure, RenewalResume(position.takeUnless { live }, paused))
}

internal fun PlayerRuntimeController.startPlaybackRecovery(
    failure: PlaybackRecoveryFailure,
    resume: RenewalResume,
): Boolean {
    val policy = deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy ?: return false
    val previous = playbackRecovery?.takeIf { it.policy === policy }
    if (previous != null && !previous.preparing && sourceRenewalJob?.isActive == true) {
        previous.deferForServer(SystemClock.elapsedRealtime(), failure.retryAfterMs)
        return true
    }
    val incident = previous ?: PlaybackRecoveryIncident(policy, resume, currentStreamUrl, failure)
    playbackRecovery = incident
    incident.failure = failure
    incident.deferForServer(SystemClock.elapsedRealtime(), failure.retryAfterMs)
    schedulePlaybackRecovery(incident)
    return true
}

private fun PlayerRuntimeController.isCurrent(incident: PlaybackRecoveryIncident): Boolean =
    playbackRecovery === incident && deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy === incident.policy

private fun PlayerRuntimeController.schedulePlaybackRecovery(incident: PlaybackRecoveryIncident) {
    sourceRenewalJob?.cancel()
    incident.preparing = false
    val generation = playbackHttpConsent.generation
    val failedUrl = currentStreamUrl
    val failure = incident.failure
    val now = SystemClock.elapsedRealtime()
    val wait = incident.delayMs(now)
    errorRetryJob?.cancel()
    cancelStableProgressReset()
    cancelStallWatchdog()
    cancelNextEpisodeAutoPlayOnFatalError()
    showRecoveryOverlay()
    _uiState.update { it.copy(canRetryPlaybackNotFound = false, isRenewingPlaybackSource = true) }
    recordLoadingDiagnosticEvent("network_recovery", "waiting",
        detail = "incident=${incident.id} attempt=${incident.attempts + 1L} delayMs=$wait " +
            "serverWaitMs=${incident.serverWaitMs(now)} resource=${failure.resource} status=${failure.status}")
    val job = scope.launch(start = CoroutineStart.LAZY) {
        delay(wait)
        val additionalWait = incident.serverWaitMs(SystemClock.elapsedRealtime())
        if (additionalWait > 0L) delay(additionalWait)
        awaitPlaybackNetwork(context, failedUrl.startsWith("rtsp://", ignoreCase = true))
        if (!isCurrent(incident) || playbackHttpConsent.generation != generation || currentStreamUrl != failedUrl) return@launch
        if (isInBackground) {
            sourceRenewalJob = null
            return@launch
        }
        val attempt = incident.nextAttempt()
        val lookup = if (failure.renew && (failure.renewBeforeReopening || attempt > 1)) {
            renewPlaybackRecoverySource(incident, failedUrl)
        } else {
            null
        }
        if (!isCurrent(incident) || playbackHttpConsent.generation != generation || currentStreamUrl != failedUrl) return@launch
        if (isInBackground) {
            sourceRenewalJob = null
            return@launch
        }
        if (lookup?.lookup?.retryAfterMs != null) {
            incident.deferForServer(SystemClock.elapsedRealtime(), lookup.lookup.retryAfterMs)
            sourceRenewalJob = null
            schedulePlaybackRecovery(incident)
            return@launch
        }
        val replacement = lookup?.replacement?.takeIf {
            val url = it.getStreamUrl()?.toHttpUrlOrNull() ?: return@takeIf false
            incident.useReplacement(url.recoveryUrlKey())
        }
        if (replacement == null && !failure.canReopen) {
            sourceRenewalJob = null
            recordLoadingDiagnosticEvent("network_recovery", "terminal",
                detail = "incident=${incident.id} status=${failure.status}")
            cancelPlaybackSourceRenewal()
            presentTerminalPlaybackError(failure.message)
            return@launch
        }

        incident.preparing = true
        sourceRenewalJob = null
        val resume = incident.resume.copy(paused = incident.paused)
        recordLoadingDiagnosticEvent("network_recovery", if (replacement == null) "reopen" else "renewed",
            detail = "incident=${incident.id} attempt=$attempt resource=${failure.resource} status=${failure.status}")
        if (replacement != null) {
            val autoSelected = autoSelectedSourceUrl == failedUrl
            linkCacheSourceUrl = null
            switchToSourceStream(replacement, renewalResume = resume)
            if (autoSelected) autoSelectedSourceUrl = currentStreamUrl
        } else {
            val player = _exoPlayer
            if (attempt == 1 && resume.position != null && player != null && !player.isCurrentMediaItemLive) {
                // Keep the player's existing media item, position and track overrides.
                player.playWhenReady = !resume.paused
                player.prepare()
            } else {
                releasePlayer(flushPlaybackState = false, keepPlaybackRecovery = true)
                pendingResumeProgress = null
                _uiState.update { it.copy(pendingSeekPosition = resume.position) }
                reinitializeCurrentStream(startPaused = resume.paused, keepPlaybackRecovery = true)
            }
        }
        if (isCurrent(incident) && incident.preparing && sourceRenewalJob == null) {
            sourceRenewalJob = scope.launch {
                delay(30_000L)
                if (!isCurrent(incident) || !incident.preparing) return@launch
                sourceRenewalJob = null
                releasePlayer(flushPlaybackState = false, keepPlaybackRecovery = true)
                schedulePlaybackRecovery(incident)
            }
        }
    }
    sourceRenewalJob = job
    job.start()
}

private suspend fun PlayerRuntimeController.renewPlaybackRecoverySource(
    incident: PlaybackRecoveryIncident,
    failedUrl: String,
): RenewedPlaybackSource? {
    val request = currentSourceStreamsRequest() ?: return null
    val addon = currentAddonName?.takeIf(String::isNotBlank) ?: return null
    val addonKey = currentAddonSourceKey?.takeIf(String::isNotBlank) ?: return null
    if (!incident.reserveLookup(SystemClock.elapsedRealtime())) return null
    val lookup = RejectedAddonSource(profileId, request.type, request.videoId, request.season, request.episode,
        addon, addonKey, failedUrl)
    val identity = currentCachedSourceIdentity(addon)
    val rejectedAt = System.currentTimeMillis()
    return try {
        withTimeoutOrNull(12_000L) {
            streamCacheKey?.let { key ->
                try { streamLinkCacheDataStore.removeRejected(profileId, key, failedUrl, rejectedAt) }
                catch (_: IOException) { /* A persistence failure does not prevent network renewal. */ }
            }
            if (!isCurrent(incident)) return@withTimeoutOrNull null
            renewEquivalentPlaybackSource(streamRepository, lookup, identity) { candidate ->
                val result = directDebridResolver.resolveToPlayableStream(candidate, request.season, request.episode, forceRefresh = true)
                (result as? DirectDebridPlayableResult.Success)?.stream
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        null
    }
}

internal fun PlayerRuntimeController.onPlaybackRecoveryReady() {
    val incident = playbackRecovery ?: return
    if (!incident.preparing) return
    incident.preparing = false
    sourceRenewalJob?.cancel()
    sourceRenewalJob = null
    userPausedManually = incident.paused
    _uiState.update {
        if (hasRenderedFirstFrame) {
            it.copy(isRenewingPlaybackSource = false, showLoadingOverlay = false, loadingMessage = null)
        } else {
            it.copy(isRenewingPlaybackSource = false)
        }
    }
}

private suspend fun awaitPlaybackNetwork(context: Context, localNetworkAllowed: Boolean) {
    if (localNetworkAllowed) return // An RTSP server can be on a LAN without the default internet route.
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
    try {
        if (manager.activeNetwork != null) return
        callbackFlow {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    trySend(Unit)
                }
            }
            manager.registerDefaultNetworkCallback(callback)
            if (manager.activeNetwork != null) trySend(Unit)
            awaitClose { manager.unregisterNetworkCallback(callback) }
        }.first()
    } catch (_: SecurityException) {
        // The Android permission/capability can be absent. The real load will report its own result.
    }
}

internal fun PlayerRuntimeController.retryPlaybackNotFound() {
    // An explicit retry shares the same schedule, including server cooldowns.
    val incident = playbackRecovery ?: return
    if (isCurrent(incident) && !isInBackground && sourceRenewalJob == null && !incident.preparing &&
        _uiState.value.isRenewingPlaybackSource
    ) schedulePlaybackRecovery(incident)
}

internal fun PlayerRuntimeController.cancelPlaybackSourceRenewal() {
    sourceRenewalJob?.cancel()
    sourceRenewalJob = null
    playbackRecovery = null
    _uiState.update { it.copy(isRenewingPlaybackSource = false) }
}
