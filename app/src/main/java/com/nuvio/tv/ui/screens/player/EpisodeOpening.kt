package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** One budget per selected source. Rebuilding the decoder must not refill it. */
internal class EpisodeOpening {
    var transition = false
    var reopened = false
    var choice: RecoveryIntent? = null
}

/** Samples media time, not the preview position or the length of the download. */
internal class EpisodeProgress(private val openingMs: Long) {
    enum class Decision { WAIT, NOTICE, STARTED, RETRY, ASK }
    private var last: VodSample? = null
    private var lastAt = 0L
    private var since = 0L
    private var readySince: Long? = null
    private var quietSince = 0L
    private var notified = false
    private var advances = 0
    private var advanceMs = 0L
    private var partial = false

    fun reset() { last = null }

    fun step(now: Long, sample: VodSample, ready: Boolean, frame: Boolean): Decision {
        val old = last
        last = sample
        val elapsed = now - lastAt
        lastAt = now
        if (old == null || elapsed !in 1L..2500L || old.item != sample.item || old.period != sample.period ||
            sample.position < old.position || sample.position - old.position > elapsed * 4 + 250 ||
            (old.video != null && sample.video != null && sample.video < old.video) ||
            (old.audio != null && sample.audio != null && sample.audio < old.audio)) {
            since = now
            quietSince = now
            readySince = if (ready) now else null
            advances = 0
            advanceMs = 0L
            notified = false
            partial = false
            return Decision.WAIT
        }
        if (!ready) readySince = null else if (readySince == null) readySince = now
        val clock = sample.position > old.position
        val video = sample.video != null && old.video != null && sample.video > old.video
        val audio = sample.audio != null && old.audio != null && sample.audio > old.audio
        // A lone frame or an initial seek is not sustained playback. Audio by
        // itself is a veto against an automatic rebuild, not evidence of video.
        if (ready && frame && clock) {
            advances++
            advanceMs += sample.position - old.position
            if (advances >= 2 && advanceMs >= 250L) return Decision.STARTED
        } else {
            advances = 0
            advanceMs = 0L
        }
        if (clock || video || audio) {
            partial = true
            quietSince = now
        }
        if (!ready && sample.changedFrom(old)) quietSince = now
        val age = now - since
        val readyAge = readySince?.let { now - it } ?: 0L
        if (readyAge >= 12_000L && now - quietSince >= 12_000L) return Decision.RETRY
        if (!ready && age >= openingMs && now - quietSince >= openingMs && !partial) return Decision.RETRY
        if (age >= maxOf(24_000L, openingMs * 2) && advances != 1) return Decision.ASK
        if (!notified && age >= 5_000L) {
            notified = true
            return Decision.NOTICE
        }
        return Decision.WAIT
    }
}

private fun PlayerRuntimeController.episodeFact(event: String, issue: Boolean = false) {
    val p = _exoPlayer
    val label = "EPISODE $event posMs=${p?.currentPosition} bufferMs=${p?.totalBufferedDuration}"
    incidents.signal(label, issue)
    currentLog()?.observation(label)
}

private fun PlayerRuntimeController.canObserveEpisode(p: ExoPlayer): Boolean {
    val ui = _uiState.value
    return !userPausedManually && !isInBackground && !isReleasingPlayer && !isPartySynced &&
        !p.isPlayingAd && p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
        pendingPreviewSeekPosition == null && !vodSeek.awaiting(p) &&
        !ui.showSourcesPanel && !ui.showEpisodesPanel && !ui.showMoreDialog &&
        !ui.isRenewingPlaybackSource && !ui.waitingForNetwork && playbackRecovery == null &&
        sourceRenewalJob?.isActive != true && sourceFallbackJob?.isActive != true &&
        !currentVideoTrackIsLikelyVc1 && !isManualDv81Mode2ActiveForCurrentPlayback
}

private fun PlayerRuntimeController.reopenEpisode(p: ExoPlayer, opening: EpisodeOpening, manual: Boolean) {
    val position = p.currentPosition.coerceAtLeast(0L)
    opening.reopened = true
    episodeFact(if (manual) "USER_REOPEN" else "SAME_SOURCE", true)
    markPlaybackAttempt(AttemptEvent.REOPEN)
    releasePlayer(flushPlaybackState = false, keepPlaybackRecovery = true)
    // A resume point from the new episode may not have been applied yet.
    _uiState.update { it.copy(pendingSeekPosition = it.pendingSeekPosition ?: position.takeIf { ms -> ms > 0 }) }
    reinitializeCurrentStream()
}

/** Runs on the player's dispatcher only during an episode opening. The normal
 * network, error, live and post-start buffering policies retain ownership. */
internal fun PlayerRuntimeController.watchEpisodeOpening(p: ExoPlayer, http: PlaybackHttpAttempt) {
    if (currentEpisode == null || LivePlaybackUiPolicy.isLiveContentType(contentType) ||
        currentStreamUrl.toHttpUrlOrNull() == null || PlayerMediaSourceFactory.isLoopbackUrl(currentStreamUrl) ||
        isPlayingDiscExtra() || isPartySynced) return
    val opening = playbackRecoverySession.episode
    val generation = playbackHttpConsent.generation
    val episode = currentVideoId
    val timeout = maxOf(12_000L, streamAutoPlayFallbackStartupTimeoutSeconds * 1000L)
    val detector = EpisodeProgress(timeout)
    var intent = RecoveryIntent(this)
    var readyReported = false
    var frameReported = false
    fun owns() = _exoPlayer === p && !isReleasingPlayer && playbackHttpConsent.generation == generation &&
        playbackHttpConsent.isCurrent(http) && currentVideoId == episode && playbackRecoverySession.episode === opening
    fun dismiss() {
        if (opening.choice !== intent) return
        if (intent === vodChoiceIntent) cancelStallWatchdog()
        opening.choice = null
    }
    // Only take over this attempt's generic startup timer, never a later one.
    val startup = sourceStartupTimeoutJob
    episodeFact(if (opening.transition) "NEXT_SELECTED" else "SELECTED")
    scope.launch {
        try {
            while (isActive) {
                delay(500)
                if (!owns() || p.playerError != null || _uiState.value.error != null ||
                    p.isCurrentMediaItemLive || p.isCurrentMediaItemDynamic || livePlaybackLatched ||
                    p.playbackState == Player.STATE_ENDED || p.playbackState == Player.STATE_IDLE) return@launch
                if (currentVideoTrackIsLikelyVc1 || isManualDv81Mode2ActiveForCurrentPlayback || isPartySynced)
                    return@launch
                if (startup?.isActive == true) startup.cancel()
                val ready = p.playbackState == Player.STATE_READY
                val now = SystemClock.elapsedRealtime()
                if (ready && !readyReported) {
                    readyReported = true
                    episodeFact("MEDIA_READY")
                }
                if (hasRenderedFirstFrame && !frameReported) {
                    frameReported = true
                    episodeFact(if (tunneledFirstFrameAssumed) "FRAME_ASSUMED" else "FRAME")
                }
                // Never transfer elapsed time across a command, seek or manual pause.
                if (!intent.valid() || !canObserveEpisode(p) ||
                    (ready && (!p.playWhenReady || !p.isPlaying || _uiState.value.pendingSeekPosition != null)) ||
                    (!ready && hasRenderedFirstFrame)) {
                    dismiss()
                    detector.reset()
                    intent = RecoveryIntent(this@watchEpisodeOpening)
                    continue
                }
                val sample = vodSample() ?: return@launch
                val decision = detector.step(now, sample, ready, hasRenderedFirstFrame)
                if (decision == EpisodeProgress.Decision.STARTED) {
                    episodeFact("PROGRESS")
                    return@launch
                }
                if (opening.choice != null) {
                    if (opening.choice !== vodChoiceIntent) {
                        opening.choice = null
                        detector.reset()
                    }
                    continue
                }
                when (decision) {
                    EpisodeProgress.Decision.WAIT -> continue
                    EpisodeProgress.Decision.NOTICE -> {
                        episodeFact(if (ready) "CLOCK_WAIT" else "LOADING", ready)
                        continue
                    }
                    else -> Unit
                }
                if (!intent.valid() || !owns() || !canObserveEpisode(p)) return@launch
                val quiet = decision == EpisodeProgress.Decision.RETRY
                val allowed = playbackRecoverySession.serverWaitMs(now) == 0L
                if (quiet && allowed && !opening.reopened) {
                    reopenEpisode(p, opening, manual = false)
                    return@launch
                }
                // Preserve manual selection and the original fallback limits. Never
                // discard a READY source that still claims to be playing.
                if (quiet && allowed && opening.reopened && !ready && !hasRenderedFirstFrame &&
                    tryFallbackToNextSourceAfterError(context.getString(R.string.player_source_stalled))) {
                    episodeFact("FALLBACK_REQUESTED", true)
                    return@launch
                }
                episodeFact("CHOICE", true)
                opening.choice = intent
                vodChoiceIntent = intent
                _uiState.update { it.copy(playbackWait = PlaybackWait.CHOICE) }
            }
        } finally {
            dismiss()
        }
    }
}

internal fun PlayerRuntimeController.chooseEpisodeWait(intent: RecoveryIntent, retry: Boolean, sources: Boolean) {
    val opening = playbackRecoverySession.episode
    if (intent !== opening.choice || intent !== vodChoiceIntent) return
    cancelStallWatchdog()
    val p = _exoPlayer ?: return
    if (!intent.valid() || !canObserveEpisode(p) || p.playerError != null || _uiState.value.error != null ||
        (p.playbackState != Player.STATE_READY && p.playbackState != Player.STATE_BUFFERING) ||
        p.isCurrentMediaItemDynamic || p.isCurrentMediaItemLive || livePlaybackLatched ||
        exoHttpAttempt?.let { playbackHttpConsent.isCurrent(it) } != true) return
    when {
        sources -> {
            _uiState.update { it.copy(showLoadingOverlay = false) }
            showSourcesPanel()
        }
        retry && playbackRecoverySession.serverWaitMs(SystemClock.elapsedRealtime()) == 0L ->
            reopenEpisode(p, opening, manual = true)
        else -> episodeFact("WAIT")
    }
}
