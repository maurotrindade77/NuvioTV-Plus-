package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Player
import kotlinx.coroutines.flow.update

/** Opaque token held only for the lifetime of a pending operation. */
internal class RecoveryIntent(private val controller: PlayerRuntimeController) {
    private val command = controller.commandSerial
    private val player = controller._exoPlayer
    private val item = controller.currentVideoId
    private val episode = controller.currentEpisode
    private val season = controller.currentSeason
    private val source = controller.currentStreamUrl
    private val addon = controller.currentAddonSourceKey
    private val generation = controller.playbackHttpConsent.generation
    private val attempt = controller.attemptDiagnostics.current(generation)?.id

    fun valid() = current() && !controller.userPausedManually

    fun current() = with(controller) {
        !isInBackground && command == commandSerial &&
            player === _exoPlayer && item == currentVideoId && episode == currentEpisode &&
            season == currentSeason && source == currentStreamUrl && addon == currentAddonSourceKey &&
            generation == playbackHttpConsent.generation && attemptDiagnostics.current(generation)?.id == attempt &&
            playerSettingsDataStore.currentUsageOwner(usageScope)
    }
}

internal fun PlayerRuntimeController.newPlaybackCommand(seek: Long? = null, replace: Boolean = false) {
    exoHttpAttempt?.hls?.repair?.invalidate()
    exoHttpAttempt?.sceneProbe?.cancel()
    liveSceneOffer = null
    clearLiveRepeat()
    exoHttpAttempt?.hls?.repair?.overlap?.cancelStart()
    cancelLiveLookup()
    playbackRecovery?.apply {
        preparedEquivalent = false
        livePlan.clearCandidate()
    }
    commandSerial++
    sourceFallbackJob?.cancel()
    sourceStartupTimeoutJob?.cancel()
    cancelStallWatchdog()
    if (replace) {
        errorRetryJob?.cancel()
        cancelPlaybackSourceRenewal()
        return
    }
    val incident = playbackRecovery ?: return
    if (seek != null && incident.resumePosition != null) incident.resumePosition = seek
    if (incident.ready || incident.preparing) return
    if (incident.failure.stalledAtPosition != null && incident.resumePosition != null &&
        _exoPlayer?.playbackState == Player.STATE_BUFFERING) {
        cancelPlaybackSourceRenewal()
        _uiState.update { it.copy(showLoadingOverlay = false) }
        return
    }
    sourceRenewalJob?.cancel()
    sourceRenewalJob = null
    if (seek == null) return
    if (incident.failure.stalledAtPosition != null && _exoPlayer?.playbackState != Player.STATE_IDLE) {
        cancelPlaybackSourceRenewal()
    } else {
        retryPlaybackNotFound()
    }
}

internal fun canContinueRecovery(sameIntent: Boolean, originalPlaying: Boolean, firstFrame: Boolean,
                                openingFallback: Boolean): Boolean =
    sameIntent && !originalPlaying && !(openingFallback && firstFrame)

internal fun usefulProgress(position: Long, buffer: Long, reference: Long, buffered: Long) =
    position - reference >= 250L || buffer - buffered >= 250L
