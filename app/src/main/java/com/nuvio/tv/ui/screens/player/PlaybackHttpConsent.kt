package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.network.MediaHttpPermit
import com.nuvio.tv.core.network.MediaRedirectStop
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModePreference
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class PlaybackHttpAttempt(val policy: PlaybackHttpPolicy, val permit: MediaHttpPermit?)

/** Main-thread state. The transport grant itself is safe to revoke while loads are in flight. */
internal class PlaybackHttpConsent {
    var generation = 0L
        private set
    var permit: MediaHttpPermit? = null
        private set
    var policy: PlaybackHttpPolicy? = null
        private set
    var blockedByHttp = false
        private set
    private var temporaryPermission = false
    private var offerVersion = 0L

    fun beginAttempt(): Long {
        blockedByHttp = false
        generation++
        offerVersion++
        permit?.revoke()
        permit = null
        return generation
    }

    /** Returns true if active media calls need to be restarted under the new policy. */
    fun updatePolicy(next: PlaybackHttpPolicy): Boolean {
        if (policy === next) return false
        policy = next
        temporaryPermission = false
        offerVersion++
        return permit?.revokeHttpAccess() == true
    }

    suspend fun openAttempt(
        attempt: Long,
        preferences: PlaybackHttpModePreference,
        isCurrentSource: () -> Boolean,
    ): PlaybackHttpAttempt? {
        val next = preferences.awaitPolicy()
        if (attempt != generation || !isCurrentSource()) return null
        updatePolicy(next)
        val allowsHttp = next.mode == PlaybackHttpMode.ALLOW ||
            (next.mode == PlaybackHttpMode.ASK && temporaryPermission)
        val grant = if (allowsHttp) MediaHttpPermit { preferences.state.value.policy === next } else null
        permit = grant
        return PlaybackHttpAttempt(next, grant)
    }

    fun recordHttpBlock(attempt: Long, reason: MediaRedirectStop) {
        if (attempt != generation) return
        val blocked = reason == MediaRedirectStop.DOWNGRADE || reason == MediaRedirectStop.INSECURE_RESOURCE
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
        beginAttempt()
    }
}

internal fun PlayerRuntimeController.observePlaybackHttpMode() {
    scope.launch {
        deviceLocalPlayerPreferences.playbackHttpMode.state.collect { state ->
            val policy = state.policy ?: return@collect
            if (playbackHttpConsent.policy === policy) return@collect
            val interrupted = playbackHttpConsent.updatePolicy(policy)
            if (interrupted || (playbackHttpConsent.blockedByHttp && policy.mode == PlaybackHttpMode.ALLOW)) {
                restartForHttpPolicy()
            } else {
                _uiState.update { it.copy(httpPlaybackOffer = playbackHttpConsent.currentOffer()) }
            }
        }
    }
}

internal fun PlayerRuntimeController.endHttpPlaybackSource() {
    playbackHttpConsent.endSource()
    _uiState.update { it.copy(httpPlaybackOffer = null) }
}

internal fun PlayerRuntimeController.allowHttpForCurrentPlayback(offer: Long) {
    if (_uiState.value.httpPlaybackOffer != offer || _uiState.value.error == null ||
        !playbackHttpConsent.confirm(offer, deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy)
    ) return

    restartForHttpPolicy()
}

internal fun PlayerRuntimeController.restartForHttpPolicy() {
    val position = if (_playbackTimeline.value.isLive) null else
        currentPlaybackPositionMs()?.takeIf { it > 0L } ?: _uiState.value.pendingSeekPosition
    val paused = userPausedManually
    _uiState.update { it.copy(error = null, httpPlaybackOffer = null) }
    releasePlayer(flushPlaybackState = false)
    if (position != null && position > 0L) {
        pendingResumeProgress = null
        _uiState.update { it.copy(pendingSeekPosition = position) }
    }
    reinitializeCurrentStream(startPaused = paused)
}
