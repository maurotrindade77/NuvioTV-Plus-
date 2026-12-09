package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/** Bounded local history. Periodic samples cannot evict rebuffer or recovery events. */
internal class LivePlaybackTrace {
    private data class Entry(val elapsedMs: Long, val order: Long, val attempt: Int, val detail: String)

    private val incidents = ArrayDeque<Entry>()
    private val observations = ArrayDeque<Entry>()
    private var sessionStartMs: Long? = null
    private var generation: Long? = null
    private var attempt = 0
    private var order = 0L
    private var lastSampleMs: Long? = null
    private var lastLoadSampleMs: Long? = null
    private var lastLoad: String? = null
    private var lastRenderedFrames: Int? = null
    private var audioClockAtMs: Long? = null
    private var lastTracks: String? = null
    private var state: Int? = null
    private var readyToPlay: Boolean? = null
    private var everReady = false
    private var rebufferAtMs: Long? = null
    private var pausedAtMs: Long? = null

    fun beginAttempt(now: Long, generation: Long, addonName: String?) {
        if (this.generation == generation) return
        endAttempt(now)
        if (sessionStartMs == null) sessionStartMs = now
        this.generation = generation
        attempt++
        lastSampleMs = null
        lastLoadSampleMs = null
        lastLoad = null
        lastRenderedFrames = null
        audioClockAtMs = null
        lastTracks = null
        state = null
        readyToPlay = null
        everReady = false
        val addon = addonName?.trim()?.takeIf { SAFE_ADDON_NAME.matches(it) } ?: UNKNOWN
        record(now, "attempt-start addon=$addon")
    }

    fun state(now: Long, value: Int, playWhenReady: Boolean, position: Long, ahead: Long) {
        if (generation == null) return
        if (state != value) {
            if (value == Player.STATE_BUFFERING && everReady && playWhenReady) {
                rebufferAtMs = now
                record(now, "rebuffer-start posMs=${position.measure()} aheadMs=${ahead.measure()} ${lastLoad.orEmpty()}")
            } else if (value != Player.STATE_BUFFERING) {
                closeInterval(now, rebufferAtMs, "rebuffer-end", value.playbackStateName())
                rebufferAtMs = null
            }
            state = value
            everReady = everReady || (value == Player.STATE_READY && playWhenReady)
            record(now, "state=${value.playbackStateName()} posMs=${position.measure()} aheadMs=${ahead.measure()}")
        }
        playIntent(now, playWhenReady)
    }

    fun playIntent(now: Long, playWhenReady: Boolean) {
        if (generation == null || readyToPlay == playWhenReady) return
        if (playWhenReady) {
            if (state == Player.STATE_READY) everReady = true
            closeInterval(now, pausedAtMs, "pause-end")
            pausedAtMs = null
        } else if (readyToPlay == true) {
            pausedAtMs = now
            record(now, "pause-start")
        }
        readyToPlay = playWhenReady
    }

    fun firstFrame(now: Long) = record(now, "video-first-frame")

    fun audioClockAdvanced(now: Long) {
        if (generation == null) return
        audioClockAtMs = now
        record(now, "audio-sink-clock-advanced")
    }

    fun audioUnderrun(now: Long) = record(now, "audio-underrun")

    fun tracks(now: Long, signature: String) {
        if (generation == null || lastTracks == signature) return
        lastTracks = signature
        record(now, "selected-tracks=$signature")
    }

    fun load(now: Long, type: Int, durationMs: Long, error: Boolean = false, canceled: Boolean = false) {
        if (generation == null) return
        val result = when {
            error -> "error"
            canceled -> "canceled"
            else -> "completed"
        }
        val detail = "load=$result kind=${type.dataTypeName()} elapsedMs=${durationMs.measure()}"
        lastLoad = detail
        if (error || canceled) record(now, detail)
        else if (intervalElapsed(now, lastLoadSampleMs)) {
            lastLoadSampleMs = now
            record(now, detail, sample = true)
        }
    }

    fun playerError(now: Long, code: Int) = record(now, "player-error code=$code")

    fun recovery(now: Long, action: String) {
        // The diagnostic must never include arbitrary recovery details or network metadata.
        if (action in RECOVERY_ACTIONS) record(now, "recovery=$action")
    }

    fun sample(
        now: Long,
        position: Long,
        ahead: Long,
        playing: Boolean,
        renderedFrames: () -> Int?,
    ) {
        if (generation == null || !intervalElapsed(now, lastSampleMs)) return
        lastSampleMs = now
        val frames = renderedFrames()
        val delta = frames?.let { count -> lastRenderedFrames?.let { count - it } }?.takeIf { it >= 0 }
        lastRenderedFrames = frames
        record(
            now, "sample state=${state?.playbackStateName() ?: UNKNOWN} isPlaying=$playing " +
                "posMs=${position.measure()} aheadMs=${ahead.measure()} " +
                "videoFrames=${frames ?: UNKNOWN} videoDelta=${delta ?: UNKNOWN} " +
                "audioClockAgeMs=${audioClockAtMs?.let { now - it } ?: UNKNOWN}",
            sample = true,
        )
    }

    fun endAttempt(now: Long): Boolean {
        if (generation == null) return false
        closeInterval(now, pausedAtMs, "pause-end", "attempt-ended")
        closeInterval(now, rebufferAtMs, "rebuffer-end", "attempt-ended")
        pausedAtMs = null
        rebufferAtMs = null
        record(now, "attempt-end")
        generation = null
        return true
    }

    fun finish(now: Long): String? {
        if (sessionStartMs == null) return null
        endAttempt(now)
        val snapshot = snapshot(now, closed = true)
        sessionStartMs = null
        incidents.clear()
        observations.clear()
        order = 0L
        attempt = 0
        return snapshot
    }

    fun snapshot(now: Long, closed: Boolean = false): String? {
        val start = sessionStartMs ?: return null
        return buildString {
            appendLine("live-session elapsedMs=${(now - start).coerceAtLeast(0)} closed=$closed attempts=$attempt")
            (incidents + observations).sortedBy { it.order }.forEach { entry ->
                appendLine("t+${entry.elapsedMs}ms #${entry.attempt} ${entry.detail}")
            }
        }.trimEnd()
    }

    private fun closeInterval(now: Long, start: Long?, label: String, reason: String = "") {
        if (start != null) record(now, "$label durationMs=${now - start} $reason".trimEnd())
    }

    private fun record(now: Long, detail: String, sample: Boolean = false) {
        val start = sessionStartMs ?: return
        if (generation == null) return
        val history = if (sample) observations else incidents
        val limit = if (sample) 96 else 128
        if (history.size == limit) history.removeFirst()
        history.addLast(Entry((now - start).coerceAtLeast(0), ++order, attempt, detail))
    }

    private fun intervalElapsed(now: Long, last: Long?) = last == null || now - last >= 30_000L
    private fun Long.measure() = if (this >= 0) toString() else UNKNOWN

    private companion object {
        const val UNKNOWN = "unknown"
        val SAFE_ADDON_NAME = Regex("[\\p{L}\\p{M}0-9 ._()+-]{1,48}")
        val RECOVERY_ACTIONS = setOf("waiting", "reopen", "renewed", "terminal", "stable_progress")
    }
}

@OptIn(UnstableApi::class)
internal fun PlayerRuntimeController.observeLiveAttempt(player: ExoPlayer, generation: Long): LivePlaybackTrace? {
    if (isReleasingPlayer || _exoPlayer !== player || generation != playbackHttpConsent.generation ||
        !LivePlaybackUiPolicy.isLivePlayback(player.isCurrentMediaItemLive, contentType, livePlaybackLatched)
    ) return null
    livePlaybackTrace.beginAttempt(SystemClock.elapsedRealtime(), generation, _uiState.value.currentStreamAddonName)
    return livePlaybackTrace
}

internal fun Tracks.liveTraceSelection(): String = groups.flatMapIndexed { groupIndex, group ->
    (0 until group.length).filter(group::isTrackSelected).map { index -> "${group.type}.$groupIndex.$index" }
}.take(12).joinToString(",").ifEmpty { "unknown" }
