package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection

/**
 * A single admission decision on the playback thread. Only the ordinary TS
 * loader can arm it, after identifying a plausible block with a safe tail.
 * No waits in the loader/UI, additional reads, retained payload or late seek.
 */
internal class HlsProofStart(private val limitMs: Long = 4200L, private val stallMs: Long = 2050L) {
    internal class Transfer {
        @Volatile var bytes = 0L
        @Volatile var finished = false
    }

    @Volatile private var transfer: Transfer? = null
    @Volatile private var released = false

    fun watch(): Transfer? {
        if (released || transfer != null) return null
        return Transfer().also { transfer = it }
    }

    fun release() { released = true }

    // These counters belong exclusively to the playback thread. Never reset
    // the total budget when bytes arrive, the playlist changes or B rebuffers.
    private var since = -1L
    private var progressAt = 0L
    private var observed = 0L
    fun defer(now: Long): Boolean {
        if (released) return false
        val active = transfer
        if (active != null && !active.finished) {
            val bytes = active.bytes
            if (since < 0L) {
                since = now
                progressAt = now
                observed = bytes
            }
            if (now - since < limitMs && now - progressAt < stallMs) {
                if (bytes - observed >= 64 * 1024L) {
                    progressAt = now
                    observed = bytes
                }
                return true
            }
        }
        release()
        return false
    }
}

// Kotlin delegation alone does not forward Media3's Java default methods.
// Keep every loading, track, allocation and back buffer decision with C26.
internal class HlsStartControl(
    private val original: LoadControl,
    private val start: HlsProofStart,
) : LoadControl by original {
    override fun onPrepared(playerId: PlayerId) = original.onPrepared(playerId)
    override fun onStopped(playerId: PlayerId) {
        start.release()
        original.onStopped(playerId)
    }
    override fun onReleased(playerId: PlayerId) {
        start.release()
        original.onReleased(playerId)
    }
    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>
    ) = original.onTracksSelected(parameters, trackGroups, trackSelections)
    override fun getBackBufferDurationUs(playerId: PlayerId) = original.getBackBufferDurationUs(playerId)
    override fun retainBackBufferFromKeyframe(playerId: PlayerId) = original.retainBackBufferFromKeyframe(playerId)
    override fun shouldContinueLoading(parameters: LoadControl.Parameters) = original.shouldContinueLoading(parameters)
    override fun shouldContinuePreloading(
        timeline: Timeline, mediaPeriodId: MediaSource.MediaPeriodId, bufferedPositionUs: Long,
    ) = original.shouldContinuePreloading(timeline, mediaPeriodId, bufferedPositionUs)

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean =
        original.shouldStartPlayback(parameters) && !start.defer(SystemClock.elapsedRealtime())
}
