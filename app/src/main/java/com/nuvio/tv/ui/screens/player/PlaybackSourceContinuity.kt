package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Player

/** Timeline evidence belongs to the selected content/source, including across player rebuilds. */
internal class PlaybackSourceContinuity {
    enum class UnexpectedEnd { LIVE, VOD_REPLACEMENT }

    private var observedAttempt = Long.MIN_VALUE
    private var attemptWasDynamic = false
    private var liveWindowDurationMs = 0L
    var continuousLive = false
        private set
    private var vodDurationMs = 0L
    var vodPositionMs: Long? = null
        private set

    fun observeWindow(attempt: Long, channel: Boolean, live: Boolean, dynamic: Boolean, durationMs: Long) {
        if (observedAttempt != attempt) {
            observedAttempt = attempt
            attemptWasDynamic = false
        }
        if (channel && live && dynamic) {
            continuousLive = true
            attemptWasDynamic = true
            liveWindowDurationMs = maxOf(liveWindowDurationMs, durationMs)
        }
    }

    fun observeVod(durationMs: Long, positionMs: Long) {
        if (continuousLive || durationMs < 121_000L || positionMs < 0L) return
        if (vodDurationMs == 0L || durationMs >= vodDurationMs / 2L) {
            vodDurationMs = durationMs
            vodPositionMs = positionMs.coerceAtMost(durationMs)
        }
    }

    fun isReplacedVod(durationMs: Long): Boolean =
        isShortPlaceholderDuration(durationMs) && durationMs < vodDurationMs / 4L &&
            (vodPositionMs ?: 0L) > durationMs

    fun unexpectedEnd(channel: Boolean, live: Boolean, dynamic: Boolean, durationMs: Long): UnexpectedEnd? {
        if (channel && continuousLive) {
            // A live window that becomes a finite event can finish normally. A static
            // substitute on the next attempt, or a collapsed non-live window, cannot.
            if (dynamic || (!live && (!attemptWasDynamic || durationMs in 1L until liveWindowDurationMs / 2))) {
                return UnexpectedEnd.LIVE
            }
            return null
        }
        return UnexpectedEnd.VOD_REPLACEMENT.takeIf { !channel && !live && isReplacedVod(durationMs) }
    }

    fun dispatchEnd(
        playbackState: Int,
        channel: Boolean,
        knownVod: Boolean,
        live: Boolean,
        dynamic: Boolean,
        durationMs: Long,
        onUnexpected: (UnexpectedEnd) -> Unit,
    ): Boolean {
        if (playbackState != Player.STATE_ENDED || (!channel && !knownVod)) return false
        val reason = unexpectedEnd(channel, live, dynamic, durationMs) ?: return false
        onUnexpected(reason)
        return true
    }

    fun confirmsPlayback(live: Boolean, dynamic: Boolean, durationMs: Long): Boolean =
        if (continuousLive) live && dynamic else !isReplacedVod(durationMs)
}
