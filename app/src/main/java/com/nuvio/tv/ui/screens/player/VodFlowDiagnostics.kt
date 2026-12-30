package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.LogSample

/**
 * Evidence only, on the existing player thread and log clock. One instance per
 * attempt. No timer, stream identifiers, URLs or requests. A decoder counter
 * reports output buffers, not the picture actually seen by the viewer.
 */
internal class VodFlowDiagnostics(private val emit: (Long, String) -> Unit) {
    private enum class Kind { SHORT, DROPS, AUDIO, QUIET, VIDEO, SOUND }

    private val reported = LongArray(Kind.entries.size) { -1 }
    private var since = 0L
    private var pendingBuffer: Long? = null
    private var initialReserve: Long? = null
    private var previous: LogSample? = null
    private var previousDrops: Int? = null
    private var streak: Kind? = null
    private var streakAt = 0L

    // A listener can report many dropped frames at once, or a burst can
    // continue for minutes. Keep context at most once per type per 30 s.
    private inline fun report(at: Long, kind: Kind, detail: () -> String) {
        val last = reported[kind.ordinal]
        if (at < since || last >= 0 && at - last < 30_000L) return
        reported[kind.ordinal] = at
        emit(at, "FLOW ${kind.name} ${detail()}")
    }

    private fun clearSamples() {
        previous = null
        previousDrops = null
        streak = null
    }

    fun interrupt(at: Long) {
        clearSamples()
        pendingBuffer = null
        // Ignore delayed callbacks around seeks, pauses and track changes.
        since = at + 1_500L
    }

    fun buffer(at: Long, ahead: Long) {
        clearSamples()
        pendingBuffer = at.takeIf { it >= since }
        initialReserve = ahead.takeIf { it >= 0L }
    }

    fun ready(at: Long) {
        val start = pendingBuffer ?: return
        pendingBuffer = null
        val span = at - start
        if (span in 1L..3_000L) report(at, Kind.SHORT) {
            "ms=$span beforeMs=${initialReserve ?: "?"}"
        }
    }

    fun drops(at: Long, count: Int, span: Long) {
        if (count >= 3 && span in 1L..2_500L && at - span >= since) {
            report(at, Kind.DROPS) { "n=$count ms=$span" }
        }
    }

    fun underrun(at: Long) = report(at, Kind.AUDIO) { "UNDERRUN" }

    /** Supply only active, foreground VOD. Endpoints need comparable counters. */
    fun sample(row: LogSample, dropCount: Int?) {
        if (row.at < since || row.state != "PLAY" || pendingBuffer != null) {
            clearSamples()
            return
        }
        val old = previous
        val oldDrops = previousDrops
        previous = row
        previousDrops = dropCount
        if (old == null || row.attempt != old.attempt || row.at - old.at !in 1L..2_500L ||
            row.position < old.position || row.position - old.position > (row.at - old.at) * 4 + 250 ||
            oldDrops != null && dropCount != null && dropCount < oldDrops
        ) {
            streak = null
            return
        }
        // Decoder counts may expose shorter bursts than the batched listener.
        if (oldDrops != null && dropCount != null && oldDrops >= 0) {
            drops(row.at, dropCount - oldDrops, row.at - old.at)
        }
        val video = row.video
        val audio = row.audio
        val v0 = old.video
        val a0 = old.audio
        if (video == null || audio == null || v0 == null || a0 == null || video < v0 || audio < a0) {
            streak = null
            return
        }
        val kind = when {
            video == v0 && audio == a0 && row.position == old.position -> Kind.QUIET
            video == v0 && audio > a0 -> Kind.VIDEO
            audio == a0 && video > v0 -> Kind.SOUND
            else -> null
        }
        if (kind != streak) {
            streak = kind
            streakAt = old.at
        }
        if (kind != null && row.at - streakAt >= 2_000L) {
            report(row.at, kind) { "ms=${row.at - streakAt} video=$video audio=$audio" }
        }
    }
}
