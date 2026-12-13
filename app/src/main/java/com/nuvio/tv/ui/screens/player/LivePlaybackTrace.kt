package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.data.local.SavedLivePlaybackSession

/** Bounded local history. Periodic samples cannot evict rebuffer or recovery events. */
internal class LivePlaybackTrace {
    private data class Entry(val elapsedMs: Long, val order: Long, val attempt: Int, val detail: String, val sample: Boolean)

    private val dnsHistory = ArrayDeque<PlaybackDnsSummary>()
    private var currentDns: PlaybackDnsEvidence? = null
    private val incidents = ArrayDeque<Entry>()
    private val observations = ArrayDeque<Entry>()
    private var sessionStartMs: Long? = null
    private var startedAtEpochMs: Long? = null
    private var sessionId: String? = null
    private var generation: Long? = null
    private var attempt = 0
    private var order = 0L
    private var lastSampleMs: Long? = null
    private var lastLoadSampleMs: Long? = null
    private var lastLoad: String? = null
    private var lastRenderedFrames: Int? = null
    private var audioClockStartAtMs: Long? = null
    private var audioTrackSelected: Boolean? = null
    private var lastTracks: String? = null
    private var incidentSamplesRemaining = 0
    private var state: Int? = null
    private var readyToPlay: Boolean? = null
    private var everReady = false
    private var rebufferAtMs: Long? = null
    private var pausedAtMs: Long? = null
    private var rebufferCount = 0
    private var errorCount = 0
    private var playlist: TraceHlsPlaylist? = null
    private var variantFingerprint: Int? = null
    private var variant = 0
    private data class ActiveLoad(val kind: String, val started: Long, var bytes: Long? = null)
    private val activeLoads = linkedMapOf<Long, ActiveLoad>()
    private var lastSegment: Pair<Long, Long>? = null

    private var completedBytes: Long? = null
    private var loading: Boolean? = null
    private var frameAt: Long? = null
    private var lastAhead: Long? = null
    private var firstFault: Long? = null

    fun started(id: Long, type: Int, now: Long, track: Int = -1) {
        if (generation == null) return
        if (activeLoads.size >= 16) activeLoads.remove(activeLoads.keys.first())
        val trackName = when (track) {
            androidx.media3.common.C.TRACK_TYPE_VIDEO -> "/video"
            androidx.media3.common.C.TRACK_TYPE_AUDIO -> "/audio"
            else -> ""
        }
        activeLoads[id] = ActiveLoad(type.dataTypeName() + trackName, now)
    }

    fun finished(id: Long, now: Long, segment: Boolean, bytes: Long? = null) {
        if (activeLoads.remove(id) != null && segment) {
            lastSegment = id to now
            completedBytes = bytes
        }
    }

    fun observedBytes(id: Long, bytes: Long) {
        activeLoads[id]?.bytes = bytes.takeIf { it >= 0 }
    }

    fun beginAttempt(now: Long, generation: Long, sessionId: String? = null, attemptId: Long? = null,
        dns: PlaybackDnsEvidence? = null) {
        if (this.generation == generation && (dns == null || currentDns === dns)) return
        endAttempt(now)
        if (sessionStartMs == null) {
            sessionStartMs = now
            startedAtEpochMs = System.currentTimeMillis()
            this.sessionId = sessionId
        }
        this.generation = generation
        attempt++
        currentDns = dns?.also { it.number(attempt) }
        lastSampleMs = null
        lastLoadSampleMs = null
        lastLoad = null
        activeLoads.clear()
        lastSegment = null
        completedBytes = null
        loading = null
        frameAt = null
        lastAhead = null
        lastRenderedFrames = null
        audioClockStartAtMs = null
        audioTrackSelected = null
        lastTracks = null
        state = null
        readyToPlay = null
        everReady = false
        playlist = null
        record(now, if (attemptId == null) "attempt-start" else "attempt-start id=$attemptId elapsedClockMs=$now")
    }

    fun appliedPlaylist(now: Long, fingerprint: Int, sequence: Long, discontinuity: Int, segments: Int, windowMs: Long? = null): TraceHlsPlaylist? {
        if (generation == null) return null
        if (variantFingerprint != fingerprint) {
            variantFingerprint = fingerprint
            variant++
        }
        val applied = TraceHlsPlaylist(variant, sequence, discontinuity, segments, windowMs)
        if (playlist == applied) return null
        playlist = applied
        record(now, "playlist-applied ${applied.describe()}", sample = true)
        return applied
    }

    fun state(now: Long, value: Int, playWhenReady: Boolean, position: Long, ahead: Long, liveOffset: Long? = null) {
        if (generation == null) return
        if (state != value) {
            if (value == Player.STATE_BUFFERING && everReady && playWhenReady) {
                rebufferAtMs = now
                rebufferCount++
                markIncident(now, "rebuffer-start ${point(position, ahead, liveOffset, now).describe()} ${lastLoad.orEmpty()}")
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

    fun firstFrame(now: Long) {
        if (frameAt == null) frameAt = now
        record(now, "video-first-frame")
    }

    // Sample only crossings, from the existing progress tick. No transport polling.
    fun reserve(now: Long, ahead: Long, isLoading: Boolean) {
        if (generation == null) return
        loading = isLoading
        val before = lastAhead
        lastAhead = ahead
        if (before == null || !everReady || readyToPlay != true) return
        if ((before > 15000 && ahead <= 15000) || (before > 5000 && ahead <= 5000)) {
            record(now, "reserve $before->$ahead " + point(-1, ahead, null, now).describe(), sample = true)
        }
    }

    fun audioClockAdvanced(now: Long) {
        if (generation == null) return
        audioClockStartAtMs = now
        record(now, "audio-clock-start-or-resume")
    }

    fun audioUnderrun(now: Long) = record(now, "audio-underrun")

    fun tracks(now: Long, signature: String, audioSelected: Boolean) {
        audioTrackSelected = audioSelected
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

    fun point(position: Long, ahead: Long, liveOffset: Long?, now: Long? = null): TraceLivePoint {
        val details = now?.let {
            val oldest = activeLoads.entries.firstOrNull()
            val current = oldest?.let { "${it.value.kind}#${it.key} ageMs=${(now - it.value.started).measure()} lastObservedBytes=${it.value.bytes ?: UNKNOWN}" }
            val segment = lastSegment?.let { "#${it.first} ageMs=${(now - it.second).measure()} bytes=${completedBytes ?: UNKNOWN}" }
            "lastSegment=${segment ?: UNKNOWN} inFlight=${activeLoads.size} oldest=${current ?: UNKNOWN} loading=${loading ?: UNKNOWN}"
        }
        return TraceLivePoint(position, ahead, liveOffset, playlist, details)
    }

    fun playerError(now: Long, code: Int, evidence: PlaybackTraceFailure, point: TraceLivePoint) {
        if (generation == null) return
        errorCount++
        if (firstFault == null) firstFault = order + 1
        markIncident(now, "player-error code=$code ${evidence.describe()} ${point.describe()}")
    }

    fun loadFault(now: Long, evidence: PlaybackTraceFailure, durationMs: Long, canceled: Boolean, point: TraceLivePoint) {
        if (generation == null) return
        val result = if (canceled) "canceled" else "error"
        val detail = "load=$result elapsedMs=${durationMs.measure()} ${evidence.describe()}"
        lastLoad = detail
        if (!canceled && firstFault == null) firstFault = order + 1
        markIncident(now, "$detail ${point.describe()}")
    }

    fun mark(now: Long, event: AttemptEvent) {
        val label = when (event) {
            AttemptEvent.RELOAD_SOURCES -> "source-list-reload"
            AttemptEvent.CONFIRM_SOURCE -> "source-confirmed"
            AttemptEvent.REOPEN -> "same-source-reopen"
            AttemptEvent.SESSION_EXIT -> "session-exit"
            else -> return
        }
        markIncident(now, label)
    }

    fun recovery(now: Long, action: String, waitMs: Long? = null) {
        // The diagnostic must never include arbitrary recovery details or network metadata.
        if (TraceRecoveryAction.fromLabel(action) != null) {
            val wait = waitMs?.let { " waitMs=$it" }.orEmpty()
            record(now, "recovery=$action$wait")
        }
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
                "audioClockStartAgeMs=${audioClockStartAtMs?.let { now - it } ?: UNKNOWN} " +
                "audioTrack=${audioTrackSelected ?: UNKNOWN}",
            sample = true,
        )
    }

    fun endAttempt(now: Long): Boolean {
        if (generation == null) return false
        closeInterval(now, pausedAtMs, "pause-end", "attempt-ended")
        closeInterval(now, rebufferAtMs, "rebuffer-end", "attempt-ended")
        pausedAtMs = null
        rebufferAtMs = null
        val observed = frameAt?.let { now - it }
        record(now, "attempt-end sinceFrameMs=${observed ?: UNKNOWN} observation=" +
            if (observed == null || observed < 30000) "incomplete" else "30s-elapsed")
        currentDns?.let {
            if (dnsHistory.size == 128) dnsHistory.removeAt(1)
            dnsHistory.addLast(it.close())
        }
        currentDns = null
        generation = null
        return true
    }

    fun finish(now: Long): String? {
        if (sessionStartMs == null) return null
        endAttempt(now)
        val snapshot = snapshot(now, closed = true)
        sessionStartMs = null
        dnsHistory.clear()
        incidents.clear()
        firstFault = null
        observations.clear()
        order = 0L
        attempt = 0
        incidentSamplesRemaining = 0
        rebufferCount = 0
        errorCount = 0
        variant = 0
        variantFingerprint = null
        return snapshot
    }

    @Synchronized
    fun finishSession(now: Long): SavedLivePlaybackSession? {
        val start = sessionStartMs ?: return null
        val id = checkNotNull(sessionId)
        val started = startedAtEpochMs
        val rebuffers = rebufferCount
        val errors = errorCount
        endAttempt(now)
        val summaries = dnsHistory.toList()
        val trace = finish(now) ?: return null
        return SavedLivePlaybackSession(id, started, System.currentTimeMillis(),
            (now - start).coerceAtLeast(0), true, rebuffers, errors, trace, summaries)
    }

    fun snapshot(now: Long, closed: Boolean = false): String? {
        val start = sessionStartMs ?: return null
        return buildString {
            append("live-session elapsedMs=${(now - start).coerceAtLeast(0)} closed=$closed attempts=$attempt")
            sessionId?.let { append(" session=$it elapsedClockMs=$start") }
            appendLine()
            (incidents + observations).distinctBy { it.order }.sortedBy { it.order }.forEach { entry ->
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
        val entry = Entry((now - start).coerceAtLeast(0), ++order, attempt, detail, sample)
        if (sample) {
            if (observations.size == 96) observations.removeFirst()
            observations.addLast(entry)
            if (incidentSamplesRemaining <= 0) return
            incidentSamplesRemaining--
        }
        retain(entry)
    }

    private fun retain(entry: Entry) {
        if (incidents.size == 128) {
            val oldSample = incidents.indexOfFirst { it.sample }
            if (oldSample >= 0) incidents.removeAt(oldSample)
            else if (entry.sample) return
            else incidents.removeAt(if (incidents.first().order == firstFault) 1 else 0)
        }
        incidents.addLast(entry)
    }

    private fun markIncident(now: Long, detail: String) {
        if (generation == null) return
        observations.takeLast(2).filter { it.attempt == attempt && it !in incidents }.forEach(::retain)
        incidentSamplesRemaining = 2
        record(now, detail)
    }

    private fun intervalElapsed(now: Long, last: Long?) = last == null || now - last >= 30_000L
    private fun Long.measure() = if (this >= 0) toString() else UNKNOWN

    private companion object {
        const val UNKNOWN = "unknown"
    }
}

@OptIn(UnstableApi::class)
internal fun PlayerRuntimeController.observeLiveAttempt(player: ExoPlayer, generation: Long): LivePlaybackTrace? {
    if (isReleasingPlayer || _exoPlayer !== player || generation != playbackHttpConsent.generation ||
        !LivePlaybackUiPolicy.isLivePlayback(player.isCurrentMediaItemLive, contentType, livePlaybackLatched)
    ) return null
    val record = attemptDiagnostics.current(generation)
    livePlaybackTrace.beginAttempt(SystemClock.elapsedRealtime(), generation, attemptDiagnostics.sessionId,
        record?.id, record?.dnsEvidence)
    return livePlaybackTrace
}

internal fun Tracks.liveTraceSelection(): String = groups.flatMapIndexed { groupIndex, group ->
    (0 until group.length).filter(group::isTrackSelected).map { index -> "${group.type}.$groupIndex.$index" }
}.take(12).joinToString(",").ifEmpty { "unknown" }
