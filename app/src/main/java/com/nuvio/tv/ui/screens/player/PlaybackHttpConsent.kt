package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.network.MediaHttpPermit
import com.nuvio.tv.core.network.MediaRedirectStop
import kotlinx.coroutines.flow.update

/** Main-thread state. The transport grant itself is safe to revoke while loads are in flight. */
internal class PlaybackHttpConsent {
    var generation = 0L
        private set
    var permit: MediaHttpPermit? = null
        private set
    private var pending: Long? = null

    fun beginAttempt(): Long {
        pending = null
        generation++
        permit = permit?.let { previous ->
            previous.revoke()
            MediaHttpPermit()
        }
        return generation
    }

    fun offer(attempt: Long, reason: MediaRedirectStop): Long? {
        if (attempt != generation || permit != null) return null
        if (reason != MediaRedirectStop.DOWNGRADE && reason != MediaRedirectStop.INSECURE_RESOURCE) return null
        return attempt.also { pending = it }
    }

    fun confirm(offer: Long): Boolean {
        if (pending != offer) return false
        pending = null
        permit = MediaHttpPermit()
        return true
    }

    fun endSource() {
        pending = null
        generation++
        permit?.revoke()
        permit = null
    }
}

internal fun PlayerRuntimeController.endHttpPlaybackSource() {
    playbackHttpConsent.endSource()
    _uiState.update { it.copy(httpPlaybackOffer = null) }
}

internal fun PlayerRuntimeController.allowHttpForCurrentPlayback(offer: Long) {
    if (_uiState.value.httpPlaybackOffer != offer || _uiState.value.error == null ||
        !playbackHttpConsent.confirm(offer)
    ) return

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
