package com.nuvio.tv.ui.screens.player

/** Mutated only under PlaybackAttemptRecord's monitor. Transfer events do not imply a stall. */
internal enum class AttemptPhase { PREPARING, PLAYING, PAUSED, SEEKING, WAITING, TRANSITION, UNKNOWN }
internal data class SeekSummary(
    val ordinal: Int, val origin: SeekOrigin, val at: Long, val from: Long, val to: Long,
    val outcome: SeekOutcome? = null, val position: Long? = null,
    val ready: AttemptTimelineEvent? = null, val held: AttemptTimelineEvent? = null,
    val recoveredRange: AttemptTimelineEvent? = null,
)
internal data class AttemptSummary(
    val emitted: Int, val omitted: Int, val counts: Map<AttemptEvent,Int>,
    val clocks: Map<AttemptPhase,Long>, val firstFailure: AttemptTimelineEvent?,
    val lastFailure: AttemptTimelineEvent?, val seeks: List<SeekSummary>,
    val firstResponse: Long?, val finalHeaders: Long?, val firstByte: Long?,
    val responses: Int, val misses: Int, val redirects: Int, val recentStatuses: List<Int>,
    val preparation: Int
)

internal class AttemptAccumulator {
    private val counts = IntArray(AttemptEvent.entries.size)
    private var emitted = 0
    private val totals = LongArray(AttemptPhase.entries.size)
    private var phase = AttemptPhase.PREPARING
    private var last = 0L
    private var hasPlayed = false
    private var firstFault: AttemptTimelineEvent? = null
    private var lastFault: AttemptTimelineEvent? = null
    private val seeks = ArrayDeque<SeekSummary>()
    private var responses = 0
    private var misses = 0
    private var redirects = 0
    private val statuses = ArrayDeque<Int>()
    private var first: Long? = null
    private var final: Long? = null
    private var byte: Long? = null

    fun seek(value: SeekSummary) {
        if (seeks.size == 4) seeks.removeFirst()
        seeks.addLast(value)
    }

    fun result(ordinal: Int, outcome: SeekOutcome, event: AttemptTimelineEvent) {
        val seek = seeks.lastOrNull()?.takeIf { it.ordinal == ordinal } ?: return
        val ready = outcome == SeekOutcome.READY || outcome == SeekOutcome.PAUSED_READY
        seeks[seeks.lastIndex] = seek.copy(outcome = outcome, position = event.value,
            ready = seek.ready ?: event.takeIf { ready })
        val at = event.atMs
        if (phase == AttemptPhase.SEEKING) change(at,when (outcome) {
            SeekOutcome.PAUSED_READY -> AttemptPhase.PAUSED
            SeekOutcome.ADVANCED -> AttemptPhase.PLAYING
            else -> AttemptPhase.UNKNOWN
        })
    }

    fun held(ordinal: Int, event: AttemptTimelineEvent) {
        val seek = seeks.lastOrNull()?.takeIf { it.ordinal == ordinal && it.held == null } ?: return
        seeks[seeks.lastIndex] = seek.copy(held = event)
    }

    fun recoveredRange(ordinal: Int, event: AttemptTimelineEvent) {
        val seek = seeks.lastOrNull()?.takeIf { it.ordinal == ordinal && it.recoveredRange == null } ?: return
        seeks[seeks.lastIndex] = seek.copy(recoveredRange = event)
    }

    fun headers(at: Long, code: Int) {
        responses++
        if (code == 404) misses++
        when (code) { 301, 302, 303, 307, 308 -> redirects++ }
        if (statuses.lastOrNull() != code) {
            if (statuses.size == 12) statuses.removeFirst()
            statuses.addLast(code)
        }
        if (first == null) first = at
        if (final == null && code >= 200 && code !in 300..399) final = at
    }

    fun body(at: Long) { if (byte == null && final != null && at>=checkNotNull(final)) byte = at }

    private fun change(at: Long, next: AttemptPhase) {
        if (at < last) return
        totals[phase.ordinal] += at-last
        phase = next
        last = at
    }

    fun add(e: AttemptTimelineEvent) {
        counts[e.kind.ordinal]++
        emitted++
        if (e.kind == AttemptEvent.PLAYER_ERROR || e.kind == AttemptEvent.LOAD_ERROR) {
            if (firstFault == null) firstFault = e
            lastFault = e
        }
        when (e.kind) {
            AttemptEvent.PLAYING -> { hasPlayed = true; change(e.atMs,AttemptPhase.PLAYING) }
            AttemptEvent.PAUSE -> change(e.atMs,AttemptPhase.PAUSED)
            AttemptEvent.SEEK -> if (e.metrics == null || e.metrics.endsWith("pending")) change(e.atMs,AttemptPhase.SEEKING)
            AttemptEvent.BUFFERING -> if (hasPlayed && phase != AttemptPhase.PAUSED && phase != AttemptPhase.SEEKING)
                change(e.atMs,AttemptPhase.WAITING)
            AttemptEvent.CONFIRM_SOURCE, AttemptEvent.REOPEN -> change(e.atMs,AttemptPhase.TRANSITION)
            // Confirmation is an observation within the current phase, not another reopen.
            AttemptEvent.RECOVERY -> if (e.recovery != TraceRecoveryAction.STABLE_PROGRESS)
                change(e.atMs,AttemptPhase.TRANSITION)
            AttemptEvent.PLAYER_ERROR, AttemptEvent.MPV_END, AttemptEvent.END_OF_MEDIA, AttemptEvent.TERMINAL,
            AttemptEvent.SESSION_EXIT, AttemptEvent.CLOSED -> change(e.atMs,AttemptPhase.UNKNOWN)
            else -> Unit
        }
    }

    fun snapshot(elapsed: Long, kept: Int, ordinal: Int): AttemptSummary = AttemptSummary(
        emitted, emitted-kept,
        AttemptEvent.entries.filter { counts[it.ordinal] != 0 }.associateWith { counts[it.ordinal] },
        AttemptPhase.entries.associateWith { totals[it.ordinal] + if (phase==it) (elapsed-last).coerceAtLeast(0) else 0L },
        firstFault,lastFault,seeks.toList(),first,final,byte,responses,misses,redirects,statuses.toList(),ordinal
    )
}
