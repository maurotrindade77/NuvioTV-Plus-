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
    private val until = SystemClock.elapsedRealtime() + 60_000L

    fun valid() = SystemClock.elapsedRealtime() < until && intent.valid() &&
        owner._uiState.value.selectorProfile == profile && owner.playbackHttpConsent.isCurrent(attempt) &&
        !owner.isReleasingPlayer && !attempt.transportCancelled && owner.playbackRecovery == null &&
        transfer.returnOption === owner._uiState.value.liveSourceReturn

    fun target(): Long? {
        if (!valid()) return null
        val player = owner._exoPlayer ?: return null
        if (!player.isPlaying || !player.isCurrentMediaItemLive || !player.isCurrentMediaItemDynamic ||
            !player.isCurrentMediaItemSeekable || player.playerError != null) return null
        val manifest = player.currentManifest as? HlsManifest ?: return null
        val overlap = attempt.hls?.repair?.overlap ?: return null
        return transfer.repeatedTarget(manifest,overlap,player.currentPosition)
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
        try {
            while (liveRepeat === option && option.valid()) {
                delay(if (shown) 250 else 750)
                if (liveRepeat !== option) break
                val target = option.target()
                if (target == null) {
                    if (shown) break
                    continue
                }
                if (shown) continue
                shown = true
                currentLog()?.observation("REPEAT AVAILABLE targetMs=$target")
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
    val target = liveRepeat?.target()
    clearLiveRepeat()
    if (target == null) {
        currentLog()?.observation("REPEAT REJECTED")
        return
    }
    currentLog()?.observation("REPEAT USER targetMs=$target")
    dismissSourcesPanel()
    commandSeek(target,SeekParameters.EXACT,SeekOrigin.ABSOLUTE,exact = true)
}
