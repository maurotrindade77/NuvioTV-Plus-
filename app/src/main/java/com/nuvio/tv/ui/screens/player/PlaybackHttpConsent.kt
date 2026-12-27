package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import com.nuvio.tv.core.network.MediaConnectionTrace
import com.nuvio.tv.core.network.MediaRedirectFailure
import com.nuvio.tv.core.network.MediaRedirectStop
import com.nuvio.tv.core.network.isHttpAuthorizationBlock
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModePreference
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class PlaybackHttpAttempt(
    val generation: Long,
    val policy: PlaybackHttpPolicy,
    val permit: MediaHttpPermit?,
    connectionTrace: (() -> MediaConnectionTrace?)? = null,
) {
    val reads = VodReadProgress()
    internal var sceneProbe: HlsSceneProbe? = null
    var hls: HlsRepairObserver? = null
    private val transportOwner = permit ?: MediaHttpPermit()
    var access = MediaHttpAccess(
        permit, generation, policy.mode.name, transportOwner = transportOwner, connectionTrace = connectionTrace,
    )

        private set

    fun observeTransfers(listener: androidx.media3.datasource.TransferListener?) {
        access = access.copy(usage = listener)
    }

    @Volatile var transportCancelled = false
        private set

    fun cancelTransport() {
        transportCancelled = true
        sceneProbe?.cancel()
        sceneProbe = null
        hls?.repair?.overlap?.cancelStart()
        hls?.repair?.invalidate()
        transportOwner.revoke()
    }
}

/** Main-thread state. The transport grant itself is safe to revoke while loads are in flight. */
internal class PlaybackHttpConsent {
    var generation = 0L
        private set
    private var activeAttempt: PlaybackHttpAttempt? = null
    val permit: MediaHttpPermit? get() = activeAttempt?.permit
    var policy: PlaybackHttpPolicy? = null
        private set
    var blockedByHttp = false
        private set
    private var temporaryPermission = false
    private var offerVersion = 0L
    private var recoveredHttpContext = false

    fun beginAttempt(): Long {
        blockedByHttp = false
        generation++
        offerVersion++
        activeAttempt?.cancelTransport()
        activeAttempt = null
        return generation
    }

    /** Returns true if active media calls need to be restarted under the new policy. */
    fun updatePolicy(next: PlaybackHttpPolicy): Boolean {
        if (policy === next) return false
        activeAttempt?.hls?.repair?.invalidate()
        policy = next
        temporaryPermission = false
        offerVersion++
        return permit?.revokeHttpAccess() == true
    }

    suspend fun openAttempt(
        attempt: Long,
        preferences: PlaybackHttpModePreference,
        connectionTrace: (() -> MediaConnectionTrace?)? = null,
        isCurrentSource: () -> Boolean,
    ): PlaybackHttpAttempt? {
        val next = preferences.awaitPolicy()
        if (attempt != generation || !isCurrentSource()) return null
        activeAttempt?.let { return it }
        updatePolicy(next)
        val allowsHttp = next.mode == PlaybackHttpMode.ALLOW ||
            (next.mode == PlaybackHttpMode.ASK && temporaryPermission)
        val grant = if (allowsHttp) MediaHttpPermit { preferences.state.value.policy === next } else null
        return PlaybackHttpAttempt(attempt, next, grant, connectionTrace).also { activeAttempt = it }
    }

    fun isCurrent(attempt: PlaybackHttpAttempt): Boolean = activeAttempt === attempt && !attempt.transportCancelled

    /** One fallback per source, even if the replacement factory also reports a lost context. */
    fun reserveHttpContextRecovery(
        attempt: PlaybackHttpAttempt,
        failure: MediaRedirectFailure,
        effectivePolicy: PlaybackHttpPolicy?,
    ): Boolean {
        if (!isCurrent(attempt) || effectivePolicy?.mode != PlaybackHttpMode.ALLOW ||
            !failure.reason.isHttpAuthorizationBlock || recoveredHttpContext
        ) return false
        val failedGeneration = failure.httpAccess?.generation
        if (failedGeneration != null && failedGeneration != attempt.generation) return false
        recoveredHttpContext = true
        return true
    }

    fun recordHttpBlock(attempt: Long, reason: MediaRedirectStop) {
        if (attempt != generation) return
        val blocked = reason.isHttpAuthorizationBlock
        if (blocked != blockedByHttp) offerVersion++
        blockedByHttp = blocked
    }

    fun currentOffer(): Long? = offerVersion.takeIf {
        blockedByHttp && policy?.mode == PlaybackHttpMode.ASK && !temporaryPermission
    }

    fun confirm(offer: Long, effectivePolicy: PlaybackHttpPolicy?): Boolean {
        if (policy !== effectivePolicy || currentOffer() != offer) return false
        temporaryPermission = true
        return true
    }

    fun endSource() {
        temporaryPermission = false
        recoveredHttpContext = false
        beginAttempt()
    }
}

internal fun PlayerRuntimeController.observePlaybackHttpMode() {
    scope.launch {
        com.nuvio.tv.core.network.AppDns.defaultNetworkChanges.collect { time ->
            if (time != null) exoHttpAttempt?.hls?.repair?.invalidate()
            if (time != null) attemptDiagnostics.current(playbackHttpConsent.generation)
                ?.event(AttemptEvent.NETWORK_CHANGED, now = time)
        }
    }
    scope.launch {
        deviceLocalPlayerPreferences.playbackHttpMode.state.collect { state ->
            val policy = state.policy ?: return@collect
            if (playbackHttpConsent.policy === policy) return@collect
            liveWindowRecovery?.cancel()
            val wasRecovering = _uiState.value.isRenewingPlaybackSource
            cancelPlaybackSourceRenewal()
            val interrupted = playbackHttpConsent.updatePolicy(policy)
            if (wasRecovering || interrupted || (playbackHttpConsent.blockedByHttp && policy.mode == PlaybackHttpMode.ALLOW)) {
                restartForHttpPolicy()
            } else {
                _uiState.update { it.copy(httpPlaybackOffer = playbackHttpConsent.currentOffer()) }
            }
        }
    }
}

internal fun PlayerRuntimeController.endHttpPlaybackSource() {
    attemptDiagnostics.close()
    playbackHttpConsent.endSource()
    clearLiveWindowRecovery()
    cancelPlaybackSourceRenewal()
    sourceRenewalBudget.reset()
    playbackRecoverySession.reset()
    livePlaybackLatched = false
    lastExoSeekAtMs = null
    _uiState.update { it.copy(httpPlaybackOffer = null, canRetryPlaybackNotFound = false, canRetryLiveWindow = false) }
}

internal fun PlayerRuntimeController.allowHttpForCurrentPlayback(offer: Long) {
    if (_uiState.value.httpPlaybackOffer != offer || _uiState.value.error == null ||
        !playbackHttpConsent.confirm(offer, deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy)
    ) return

    restartForHttpPolicy()
}

internal fun PlayerRuntimeController.restartForHttpPolicy() {
    val live = _playbackTimeline.value.isLive || _exoPlayer?.isCurrentMediaItemLive == true
    val position = if (live) null else
        currentPlaybackPositionMs()?.takeIf { it > 0L } ?: _uiState.value.pendingSeekPosition
    val paused = userPausedManually
    _uiState.update { it.copy(error = null, httpPlaybackOffer = null) }
    releasePlayer(flushPlaybackState = false)
    if (live || (position != null && position > 0L)) {
        pendingResumeProgress = null
        _uiState.update { it.copy(pendingSeekPosition = position) }
    }
    reinitializeCurrentStream(startPaused = paused)
}
