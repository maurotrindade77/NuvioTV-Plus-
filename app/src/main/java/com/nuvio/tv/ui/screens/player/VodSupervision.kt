package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.flow.update

enum class PlaybackWait { SLOW, CHOICE, FAILED }

/** No media identifiers, wall clock, traffic counters or history. Main thread only. */
internal data class VodSample(
    val position: Long, val buffered: Long, val total: Long, val duration: Long,
    val period: Int, val item: Int, val readEdge: Long,
    val video: Int?, val audio: Int?
) {
    val ahead: Long? get() = if (position < 0 || buffered < position) null else buffered - position
    val empty get() = ahead == 0L && total == 0L

    fun changedFrom(old: VodSample) = item != old.item || period != old.period ||
        position != old.position || duration != old.duration || buffered != old.buffered ||
        total != old.total || readEdge != old.readEdge || video != old.video || audio != old.audio
}

internal fun PlayerRuntimeController.vodSample(): VodSample? {
    val p = _exoPlayer ?: return null
    return VodSample(p.currentPosition, p.bufferedPosition, p.totalBufferedDuration, p.duration,
        p.currentPeriodIndex, p.currentMediaItemIndex, exoHttpAttempt?.reads?.edge ?: -1,
        p.videoDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount },
        p.audioDecoderCounters?.run { ensureUpdated(); renderedOutputBufferCount })
}

internal class VodSupervision(private val start: Long, first: VodSample) {
    private val threshold = PlayerRuntimeController.STALL_WATCHDOG_THRESHOLD_MS
    private val poll = PlayerRuntimeController.STALL_WATCHDOG_POLL_INTERVAL_MS
    private var previous = first
    private val checkpoint = first.position
    private var quietSince = start
    private var reported = false
    private var ambiguous = first.ahead == null || first.total < 0
    private var hadReserve = !first.empty
    enum class Action { WAIT, NOTICE, REASSESS, REFER, ASK }

    fun step(now: Long, sample: VodSample): Action {
        val last = previous
        previous = sample
        if (now < start || sample.item != last.item || sample.period != last.period ||
            (sample.position >= 0 && checkpoint >= 0 && checkpoint - sample.position >= 250L) ||
            (sample.position >= 0 && checkpoint >= 0 && sample.position - checkpoint >= 250L)
        ) return Action.REASSESS
        if (sample.changedFrom(last)) quietSince = now
        if (sample.ahead == null || sample.total < 0 || sample.duration != last.duration) ambiguous = true
        if (!sample.empty) hadReserve = true
        val elapsed = now - start
        if (elapsed < threshold) return Action.WAIT
        // Preserve the established no-duration, no-reserve policy, including its grace delay.
        val originalEmpty = !hadReserve && sample.duration == C.TIME_UNSET
        val knownVod = sample.duration > sample.position && sample.duration - sample.position > threshold
        // Allow a full quiet observation window after the first post-notice poll.
        val settled = elapsed >= threshold * 2 + poll
        if (!ambiguous && sample.empty && now - quietSince >= threshold &&
            (originalEmpty || knownVod && settled)
        ) return Action.REFER
        // Even tiny changes can veto an automatic intervention. They never postpone a choice.
        if (elapsed >= 3 * threshold) return Action.ASK
        if (!reported) { reported = true; return Action.NOTICE }
        return Action.WAIT
    }
}

internal fun PlayerRuntimeController.offerVodChoice(reason: String) {
    incidents.signal("BUFFER $reason", true)
    vodChoiceIntent = RecoveryIntent(this)
    _uiState.update { it.copy(playbackWait = PlaybackWait.CHOICE, showControls = true) }
}

internal fun PlayerRuntimeController.chooseVodWait(intent: RecoveryIntent?, retry: Boolean, sources: Boolean) {
    if (intent == null || intent !== vodChoiceIntent || !intent.valid()) return
    if (intent === playbackRecoverySession.episode.choice) {
        chooseEpisodeWait(intent, retry, sources)
        return
    }
    val p = _exoPlayer ?: return
    if (p.playbackState != Player.STATE_BUFFERING || p.playerError != null ||
        p.playbackSuppressionReason != 0 || !p.playWhenReady || pendingPreviewSeekPosition != null) return
    cancelStallWatchdog()
    when {
        sources -> showSourcesPanel()
        retry -> {
            if (!handleStalledPlayback(p.currentPosition, false)) {
                incidents.signal("BUFFER DECLINED",true)
                showSourcesPanel()
            }
        }
        else -> maybeScheduleStallWatchdog()
    }
}

internal fun PlayerRuntimeController.finishSpontaneousRefill() {
    val incident = playbackRecovery ?: return
    if (incident.failure.stalledAtPosition == null || incident.preparing || incident.ready) return
    incidents.signal("SPONTANEOUS")
    cancelPlaybackSourceRenewal()
    _uiState.update { it.copy(showLoadingOverlay = false, isBuffering = false, playbackWait = null) }
}

internal fun PlayerRuntimeController.invalidateVodIntervention() {
    val pending = playbackRecovery
    val stalled = pending?.failure?.stalledAtPosition != null && pending.resumePosition != null &&
        !pending.preparing && !pending.ready
    if (!stalled && stallWatchdogJob?.isActive != true && vodChoiceIntent == null) return
    if (playbackRecoverySession.continuity.continuousLive || _exoPlayer?.isCurrentMediaItemLive == true) return
    if (stalled) {
        cancelPlaybackSourceRenewal()
        _uiState.update { it.copy(showLoadingOverlay = false) }
    }
    commandSerial++
    cancelStallWatchdog()
    maybeScheduleStallWatchdog()
}

internal class FailedVod(val intent: RecoveryIntent, val incident: PlaybackRecoveryIncident)

internal fun PlayerRuntimeController.endMediaRecovery(incident: PlaybackRecoveryIncident) {
    cancelPlaybackSourceRenewal()
    presentTerminalPlaybackError(incident.failure.message)
    if (incident.resumePosition == null || incident.session.continuity.continuousLive) return
    failedVod = FailedVod(RecoveryIntent(this), incident)
    _uiState.update { it.copy(playbackWait = PlaybackWait.FAILED) }
}

internal fun PlayerRuntimeController.chooseFailedVod(choice: FailedVod?, sources: Boolean) {
    if (choice == null || choice !== failedVod || !choice.intent.current()) return
    val incident = choice.incident
    if (deviceLocalPlayerPreferences.playbackHttpMode.state.value.policy !== incident.policy ||
        _uiState.value.playbackWait != PlaybackWait.FAILED) return
    if (sources) {
        showSourcesPanel()
        return
    }
    // Only a deliberate retry gets a fresh incident. The session retains server and lookup deadlines.
    incidents.invalidate("USER RETRY")
    failedVod = null
    _uiState.update { it.copy(playbackWait = null) }
    startPlaybackRecovery(incident.failure.copy(retryAfterMs = null, stalledAtPosition = null, retainedVod = null),
        RenewalResume(incident.resumePosition, paused = false))
}
