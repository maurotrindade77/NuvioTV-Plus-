package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistTracker
import com.nuvio.tv.core.util.findCause
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun PlayerRuntimeController.clearLiveWindowRecovery() {
    liveWindowRecovery?.cancel()
    liveWindowRecovery = null
}

/** Runs on the player application thread, with a budget owned by this player attempt. */
internal class LiveWindowPlaybackRecovery(
    private val scope: CoroutineScope,
    private val player: Player,
    private val isCurrent: () -> Boolean,
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
    private val beforePrepare: () -> Unit = {},
) {
    private var watchdog: Job? = null
    private var budgetStartedAt = 0L
    private var attempts = 0
    var failed = false
        private set
    var hasAttempted = false
        private set
    val isRecovering get() = watchdog != null

    fun handle(
        error: PlaybackException,
        knownLive: Boolean,
        isPolicyCurrent: () -> Boolean,
        onStart: () -> Unit,
        onFailure: () -> Unit,
    ): Boolean {
        if (!isLiveWindowFailure(error, knownLive)) {
            cancel()
            return false
        }
        if (failed || !isCurrent() || !isPolicyCurrent()) return true
        val now = clockMs()
        if (attempts == 0 || now - budgetStartedAt >= RETRY_WINDOW_MS) {
            budgetStartedAt = now
            attempts = 0
        }
        if (isRecovering || attempts >= MAX_ATTEMPTS) {
            fail(onFailure)
            return true
        }
        attempts++
        hasAttempted = true
        val timeout = scope.launch(start = CoroutineStart.LAZY) {
            delay(WATCHDOG_MS)
            watchdog = null
            if (isCurrent() && isPolicyCurrent() && player.playbackState != Player.STATE_READY) fail(onFailure)
        }
        watchdog = timeout
        timeout.start()
        onStart()
        if (!isCurrent() || !isPolicyCurrent() || watchdog !== timeout) {
            if (watchdog === timeout) cancel()
            return true
        }
        try {
            player.seekToDefaultPosition()
            if (watchdog === timeout && isCurrent() && isPolicyCurrent()) {
                beforePrepare()
                player.prepare()
            }
        } catch (_: IllegalStateException) {
            if (watchdog === timeout) fail(onFailure)
        }
        return true
    }

    fun cancel() {
        watchdog?.cancel()
        watchdog = null
    }

    fun onPlaybackStateChanged(state: Int): Boolean {
        if (failed || !isCurrent()) return false
        if (state == Player.STATE_READY && player.playbackState == Player.STATE_READY) cancel()
        return true
    }

    private fun fail(onFailure: () -> Unit) {
        cancel()
        failed = true
        try {
            player.stop()
        } catch (_: IllegalStateException) {
            // A renderer may already have been released after a fatal source error.
        } finally {
            if (isCurrent()) onFailure()
        }
    }

    companion object {
        private const val RETRY_WINDOW_MS = 60_000L
        private const val MAX_ATTEMPTS = 2
        // Give the source a full 15s connect and 15s read before giving up on prepare.
        internal const val WATCHDOG_MS = 30_000L

        fun isLiveWindowFailure(error: PlaybackException, knownLive: Boolean): Boolean =
            error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW ||
                (knownLive && error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED &&
                    (error.findCause<HlsPlaylistTracker.PlaylistResetException>() != null ||
                        error.findCause<HlsPlaylistTracker.PlaylistStuckException>() != null))
    }
}
