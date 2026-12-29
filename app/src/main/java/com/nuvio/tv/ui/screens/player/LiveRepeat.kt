package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.hls.HlsManifest
import com.nuvio.tv.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A one-shot action, never an automatic correction. No URLs or content in saved UI state. */
internal class LiveRepeat(
    private val owner: PlayerRuntimeController,
    private val transfer: HlsSourceHandoff,
    private val attempt: PlaybackHttpAttempt
) {
    private val intent = RecoveryIntent(owner)
    private val profile = owner._uiState.value.selectorProfile
    private val started = SystemClock.elapsedRealtime()
    private val until = started + 60_000L

    // One immutable snapshot per decision. Window-relative positions can
    // change between the offer and the click. Neither proves rendered gain.
    class Point(val targetMs: Long, private val currentMs: Long, private val windowMs: Long,
                private val elapsedMs: Long) {
        fun summary() = "targetMs=$targetMs plannedMs=${targetMs - currentMs}" +
            " tailMs=${windowMs - targetMs} elapsedMs=$elapsedMs"
    }

    fun valid() = SystemClock.elapsedRealtime() < until && intent.valid() &&
        owner._uiState.value.selectorProfile == profile && owner.playbackHttpConsent.isCurrent(attempt) &&
        !owner.isReleasingPlayer && !attempt.transportCancelled && owner.playbackRecovery == null &&
        transfer.returnOption === owner._uiState.value.liveSourceReturn

    fun target(): Point? {
        if (!valid()) return null
        val player = owner._exoPlayer ?: return null
        if (!player.isPlaying || !player.isCurrentMediaItemLive || !player.isCurrentMediaItemDynamic ||
            !player.isCurrentMediaItemSeekable || player.playerError != null) return null
        val manifest = player.currentManifest as? HlsManifest ?: return null
        val overlap = attempt.hls?.repair?.overlap ?: return null
        if (!overlap.currentSingle(manifest) || owner.isInBackground || owner.userPausedManually) return null
        val current = player.currentPosition
        val target = transfer.repeatedTarget(manifest, overlap, current) ?: return null
        if (!valid() || !overlap.currentSingle(manifest) || player !== owner._exoPlayer ||
            player.currentPosition > target - 2000L) return null
        return Point(target, current, manifest.mediaPlaylist.durationUs / 1000, SystemClock.elapsedRealtime() - started)
    }
}

internal fun PlayerRuntimeController.clearLiveRepeat() {
    liveRepeat = null
    if (_uiState.value.canSkipLiveRepeat) _uiState.update { it.copy(canSkipLiveRepeat = false) }
}

internal fun PlayerRuntimeController.watchLiveRepeat(transfer: HlsSourceHandoff, attempt: PlaybackHttpAttempt) {
    val option = LiveRepeat(this,transfer,attempt)
    liveRepeat = option
    scope.launch {
        var shown = false
        var announced = false
        try {
            while (liveRepeat === option && option.valid()) {
                delay(if (shown) 250 else 750)
                if (liveRepeat !== option) break
                val target = option.target()
                if (target == null) {
                    if (shown) {
                        shown = false
                        _uiState.update { it.copy(canSkipLiveRepeat = false) }
                        currentLog()?.observation("REPEAT WITHDRAWN")
                    }
                    continue
                }
                if (shown) continue
                shown = true
                currentLog()?.observation("REPEAT AVAILABLE ${target.summary()}")
                if (announced) {
                    _uiState.update { it.copy(canSkipLiveRepeat = true) }
                    continue
                }
                announced = true
                hideStreamSourceIndicatorJob?.cancel()
                _uiState.update { it.copy(canSkipLiveRepeat = true, showStreamSourceIndicator = true,
                    streamSourceIndicatorText = context.getString(R.string.live_skip_repeat_hint)) }
                hideStreamSourceIndicatorJob = scope.launch {
                    delay(4000)
                    _uiState.update { it.copy(showStreamSourceIndicator = false) }
                }
            }
        } finally {
            if (liveRepeat === option) clearLiveRepeat()
        }
    }
}

internal fun PlayerRuntimeController.skipLiveRepeat() {
    if (!_uiState.value.showSourcesPanel || !_uiState.value.canSkipLiveRepeat) return
    val target = liveRepeat?.target()?.takeIf { !isInBackground && !isReleasingPlayer }
    clearLiveRepeat()
    if (target == null) {
        currentLog()?.observation("REPEAT REJECTED")
        return
    }
    currentLog()?.observation("REPEAT USER ${target.summary()}")
    dismissSourcesPanel()
    commandSeek(target.targetMs, SeekParameters.EXACT, SeekOrigin.ABSOLUTE, exact = true)
}
