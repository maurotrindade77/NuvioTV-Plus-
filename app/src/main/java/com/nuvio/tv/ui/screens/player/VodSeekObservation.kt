package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Player
import androidx.media3.exoplayer.SeekParameters

/** Player thread only. Positions reported while preparing a seek may just be a masked target. */
internal class VodSeekObservation(private val clock: () -> Long = { android.os.SystemClock.elapsedRealtime() }) {
    private class Rewind(val from: Long, val target: Long, val at: Long, val maxSpeed: Float) {
        // Before an ENTRY failure, use the normal command clock. Once it fails,
        // freeze that allowance until a fresh READY, even if the read position jitters.
        var elapsedBeforeFailure: Long? = null
        var resumedAt: Long? = null

        fun elapsed(now: Long): Long {
            val prior = elapsedBeforeFailure ?: return (now - at).coerceAtLeast(0L)
            return prior + (resumedAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L)
        }
    }
    private var rewind: Rewind? = null
    private var held: Long? = null
    val holding get() = held != null
    var command: AttemptCommand? = null
        private set
    private var owner: Any? = null
    private var pending = false
    private var checkpoint: Long? = null

    fun tracks(player: Any) = owner === player
    fun awaiting(player: Any) = pending && tracks(player)

    fun request(
        player: Any, position: Long, ready: Boolean, target: Long = position,
        sync: SeekSync = SeekSync.EXACT, speed: Float = 1f, source: AttemptCommand? = null,
    ) {
        if (!tracks(player)) checkpoint = position.takeIf { ready }
        else if (!pending && ready) checkpoint = confirmed(player, position)
        rewind = if (sync == SeekSync.PREVIOUS && target >= 0 && target < position)
            Rewind(position, target, clock(), maxOf(speed, PLAYBACK_SPEEDS.max()))
        else null
        held = null
        command = source
        owner = player
        pending = true
    }

    // PREVIOUS_SYNC can land earlier than requested. Even at the fastest supported
    // speed it cannot already have passed the starting point without enough time.
    // A stationary rejected sample cannot become evidence just because time passes.
    private fun contradictsRewind(position: Long): Boolean {
        val r = rewind ?: return false
        if (position < r.from) return false
        return position == held || position - r.target > (r.elapsed(clock()) + 1) * r.maxSpeed.toDouble()
    }

    // Enter recovery even if the first error still reports the requested target.
    // A later callback may be the first one with an impossible position.
    fun recordRejectedRewind(player: Any, position: Long): Long? {
        val r = rewind?.takeIf { tracks(player) } ?: return null
        r.elapsedBeforeFailure = r.elapsed(clock())
        r.resumedAt = null
        pending = true
        return rejectedRewindTarget(player, position)
    }

    fun rejectedRewindTarget(player: Any, position: Long): Long? =
        rewind?.target?.takeIf { tracks(player) && contradictsRewind(position) }

    fun observe(player: Any, position: Long, ready: Boolean, paused: Boolean): SeekOutcome? {
        if (owner !== player || !ready) return null
        if (contradictsRewind(position)) {
            held = position
            pending = true
            return null
        }
        val previous = checkpoint
        if (pending) {
            held = null
            pending = false
            checkpoint = position
            rewind?.takeIf { it.elapsedBeforeFailure != null }?.resumedAt = clock()
            if (paused) clear()
            return if (paused) SeekOutcome.PAUSED_READY else SeekOutcome.READY
        }
        if (previous != null && position > previous && !paused) {
            clear()
            return SeekOutcome.ADVANCED
        }
        return null
    }

    fun confirmed(player: Any?, position: Long): Long? =
        if (owner === player && (pending || rewind?.elapsedBeforeFailure != null || contradictsRewind(position)))
            checkpoint else position

    fun clear() {
        owner = null
        command = null
        rewind = null
        held = null
        pending = false
        checkpoint = null
    }
}

internal fun PlayerRuntimeController.observeVodSeek(player: Player) {
    if (!vodSeek.tracks(player) || _exoPlayer !== player) return
    val position = player.currentPosition
    val source = vodSeek.command
    val wasHeld = vodSeek.holding
    val outcome = vodSeek.observe(player, position, player.playbackState == Player.STATE_READY, !player.playWhenReady)
    if (outcome != null) exoHttpAttempt?.reads?.markRewind(false, 0)
    if (outcome == null && (wasHeld || !vodSeek.holding)) return
    val attempt = attemptDiagnostics.current(playbackHttpConsent.generation) ?: return
    val ahead = (player.bufferedPosition - position).coerceAtLeast(0L)
    if (outcome != null) attempt.seekResult(position, outcome, source, ahead)
    else attempt.heldSeek(source, position, ahead, vodSeek.confirmed(player, position))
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
        val adjustment = when (sync) {
            SeekParameters.EXACT -> SeekSync.EXACT
            SeekParameters.PREVIOUS_SYNC -> SeekSync.PREVIOUS
            SeekParameters.NEXT_SYNC -> SeekSync.NEXT
            else -> SeekSync.CLOSEST
        }
        val from = exo.currentPosition
        exoHttpAttempt?.reads?.markRewind(adjustment == SeekSync.PREVIOUS && target in 0 until from &&
            !exo.isCurrentMediaItemLive && !playbackRecoverySession.continuity.continuousLive,
            android.os.SystemClock.elapsedRealtime())
        val source = attemptDiagnostics.current(playbackHttpConsent.generation)?.requestSeek(origin, from,
            target, adjustment, !exo.playWhenReady)
        vodSeek.request(exo, from, exo.playbackState == Player.STATE_READY, target, adjustment,
            exo.playbackParameters.speed, source)
    }
    seekPlaybackTo(target, sync, exact)
    if (exo != null) {
        observeVodSeek(exo)
        maybeScheduleStallWatchdog()
    }
}
