package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Player
import androidx.media3.exoplayer.SeekParameters

/** Player thread only. Positions reported while preparing a seek may just be a masked target. */
internal class VodSeekObservation {
    private var owner: Any? = null
    private var pending = false
    private var readyPosition: Long? = null
    private var checkpoint: Long? = null

    fun tracks(player: Any) = owner === player
    fun awaiting(player: Any) = pending && tracks(player)

    fun request(player: Any, position: Long, ready: Boolean) {
        if (owner !== player || !pending) checkpoint = position.takeIf { ready }
        owner = player
        readyPosition = null
        pending = true
    }

    fun observe(player: Any, position: Long, ready: Boolean, paused: Boolean): SeekOutcome? {
        if (owner !== player || !ready) return null
        val previous = readyPosition
        if (pending) {
            pending = false
            readyPosition = position
            if (paused) owner = null
            return if (paused) SeekOutcome.PAUSED_READY else SeekOutcome.READY
        }
        if (previous != null && position > previous && !paused) {
            clear()
            return SeekOutcome.ADVANCED
        }
        return null
    }

    fun confirmed(player: Any?, position: Long): Long? =
        if (pending && owner === player) checkpoint else position

    fun clear() {
        owner = null
        pending = false
        readyPosition = null
        checkpoint = null
    }
}

internal fun PlayerRuntimeController.observeVodSeek(player: Player) {
    if (!vodSeek.tracks(player) || _exoPlayer !== player) return
    val outcome = vodSeek.observe(player, player.currentPosition, player.playbackState == Player.STATE_READY,
        !player.playWhenReady) ?: return
    attemptDiagnostics.current(playbackHttpConsent.generation)?.seekResult(player.currentPosition, outcome)
}

// Player discontinuities also cover automatic recovery and audio track refreshes.
// Only a controller or media session seek expresses a new viewing preference.
internal fun PlayerRuntimeController.recordLiveSeekIntent(player: Player, target: Long) {
    if (player !== _exoPlayer || !player.isCurrentMediaItemLive || !player.isCurrentMediaItemDynamic) return
    val start = HlsSourceHandoff.defaultPosition(player)
    playbackRecoverySession.userLiveDelay = target >= 0 && (start < 0 || target < start)
    // The loader can open the first short segment before the seek callback on the UI thread.
    if (playbackRecoverySession.userLiveDelay) exoHttpAttempt?.hls?.repair?.overlap?.timeShifted()
}

internal fun PlayerRuntimeController.commandSeek(
    target: Long, sync: SeekParameters, origin: SeekOrigin, exact: Boolean = false
) {
    newPlaybackCommand(seek = target)
    val active = _exoPlayer?.takeUnless { isUsingMpvEngine() }
    if (active != null) recordLiveSeekIntent(active, target)
    val exo = active?.takeUnless { _playbackTimeline.value.isLive }
    if (exo != null) {
        observeVodSeek(exo)
        vodSeek.request(exo, exo.currentPosition, exo.playbackState == Player.STATE_READY)
        val adjustment = when (sync) {
            SeekParameters.EXACT -> SeekSync.EXACT
            SeekParameters.PREVIOUS_SYNC -> SeekSync.PREVIOUS
            SeekParameters.NEXT_SYNC -> SeekSync.NEXT
            else -> SeekSync.CLOSEST
        }
        attemptDiagnostics.current(playbackHttpConsent.generation)?.requestSeek(origin, exo.currentPosition,
            target, adjustment, !exo.playWhenReady)
    }
    seekPlaybackTo(target, sync, exact)
    if (exo != null) {
        observeVodSeek(exo)
        maybeScheduleStallWatchdog()
    }
}
