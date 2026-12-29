package com.nuvio.tv.ui.screens.player

import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist

/** Application-thread timestamps, captured only while the local playback log is enabled. */
internal class SourceTiming(val from: Long, val start: Long) {
    enum class Phase { RELEASE, MANIFEST, MEDIA, VIDEO, AUDIO, FRAME, CLOCK, READY, ALIGN, OUTPUT, PLAY, UNCOVER, EXPIRE, SETTINGS, PREPARE, PAIR }
    private val elapsed = LongArray(Phase.entries.size) { -1 }
    private var to: Long? = null

    fun attach(id: Long): Boolean {
        if (id == from) return false
        if (to == null) to = id
        return to == id
    }

    fun mark(id: Long, phase: Phase, now: Long) {
        if (phase != Phase.RELEASE && id != to) return
        if (phase == Phase.RELEASE && id != from) return
        if (now >= start && elapsed[phase.ordinal] < 0) elapsed[phase.ordinal] = now - start
    }

    fun rows(): List<String> = Phase.entries.chunked(5).mapIndexed { i, phases ->
        "SOURCE ms " + (i + 1) + " " + phases.joinToString(" ") { phase ->
            phase.name + "=" + elapsed[phase.ordinal].takeIf { it >= 0 }?.toString().orEmpty().ifEmpty { "—" }
        }
    }

    fun summary() = "SOURCE ms " + Phase.entries.joinToString(" ") {
        val value = elapsed[it.ordinal]
        "${it.name}=" + if (value < 0) "—" else value.toString()
    }
}

/** Observation only. A publication is neither a successful GET nor evidence of the same scene. */
internal class PublicationClock {
    private var route: Int? = null
    private var sequence = -1L
    private var disc = -1
    private var count = 0
    private var changed = -1L
    private var interval = 0L
    private var period = 0L

    fun applied(p: HlsMediaPlaylist, now: Long) {
        val duration = p.segments.lastOrNull()?.durationUs?.div(1000) ?: 0
        if (p.hasEndTag || p.trailingParts.isNotEmpty() || p.segments.size !in 2..256 ||
            p.targetDurationUs !in 1..60_000_000 || duration !in 1..60_000 ||
            p.segments.last().hasGapTag || p.segments.last().relativeDiscontinuitySequence != 0) {
            route = null
            return
        }
        // A local route fingerprint only disqualifies samples. Never emit the URL or fingerprint.
        val same = route == p.baseUri.hashCode() && disc == p.discontinuitySequence &&
            p.segments.size == count && period == duration
        if (same && sequence == p.mediaSequence) return
        interval = if (same && p.mediaSequence == sequence + 1) now - changed else 0
        changed = now
        period = duration
        count = p.segments.size
        route = p.baseUri.hashCode()
        disc = p.discontinuitySequence
        sequence = p.mediaSequence
    }

    // Keep only the numbers required to compare with the first later observation.
    // A re-prepare can suspend playlist refresh. This is an upper bound on publication time.
    class Pending(private val route: Int, private val sequence: Long, private val disc: Int,
                  private val started: Long, private val expected: Long) {
        fun result(p: HlsMediaPlaylist, now: Long): String? {
            if (route != p.baseUri.hashCode() || disc != p.discontinuitySequence ||
                p.hasEndTag || p.mediaSequence < sequence || now - started !in 0..60_000) return "UNRELATED"
            if (p.mediaSequence == sequence) return null
            return "OBSERVED afterMs=${now-started} vsEstimateMs=${now-expected} steps=${p.mediaSequence-sequence}"
        }
    }

    fun predict(now: Long): Pending? = estimate(now)?.let {
        Pending(route ?: return null, sequence, disc, now, now + it)
    }

    fun estimate(now: Long): Long? {
        if (route == null || interval <= 0 || kotlin.math.abs(interval - period) > 500 ||
            now - changed !in 0 until period) return null
        return period - (now - changed)
    }
}

// Keep the device-specific cooldown after any previous attempt, including a failed build.
internal fun needsDecoderSettle(attempt: Long, hadPlayer: Boolean, handoff: Boolean) =
    attempt != 1L || hadPlayer || handoff

// Driven by the existing incident samples, no new timer. Skip missed slots rather than backfill them.
internal class OpeningSamples(private val start: Long) {
    private var slot = 0
    fun elapsed(now: Long) = now - start
    fun due(now: Long): Boolean {
        val age = elapsed(now)
        if (age !in 0L..30000L || slot >= 6 || age < (1000L shl slot)) return false
        do { slot++ } while (slot < 6 && age >= (1000L shl slot))
        return true
    }
}
